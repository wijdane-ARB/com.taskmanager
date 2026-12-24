package com.taskmanager.core.service.impl;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.taskmanager.core.dto.request.*;
import com.taskmanager.core.dto.response.AuthResponse;
import com.taskmanager.core.dto.response.RegisterResponse;
import com.taskmanager.core.entity.RefreshToken;
import com.taskmanager.core.entity.SignupAttempt;
import com.taskmanager.core.entity.User;
import com.taskmanager.core.entity.VerificationCode;
import com.taskmanager.core.enums.VerificationCodeType;
import com.taskmanager.core.event.AccessSessionsRevoked;
import com.taskmanager.core.event.SendEmailEvent;
import com.taskmanager.core.event.PasswordResetRequested;
import com.taskmanager.core.service.EmailService;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.event.TransactionalEventListener;
import com.taskmanager.core.exception.InvalidCodeException;
import com.taskmanager.core.exception.UnauthorizedAccessException;
import com.taskmanager.core.repository.RefreshTokenRepository;
import com.taskmanager.core.repository.SignupAttemptRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.repository.VerificationCodeRepository;
import com.taskmanager.core.security.JwtService;
import com.taskmanager.core.service.AuthService;
import com.taskmanager.core.service.TeamService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

@Service
@Transactional(readOnly = true)
public class AuthServiceImpl implements AuthService {

    private static final Logger log = LoggerFactory.getLogger(AuthServiceImpl.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final Duration SIGNUP_LIFETIME = Duration.ofHours(24);

    @Value("${jwt.refresh-token-expiry-days:30}")
    private long refreshTokenExpiryDays;

    @Value("${app.mail.code-expiry-minutes:15}")
    private int codeExpiryMinutes;

    @Value("${app.google.client-id}")
    private String googleClientId;

    @Value("${app.security.code-hmac-secret}")
    private String codeHmacSecret;

    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final VerificationCodeRepository verificationCodeRepository;
    private final SignupAttemptRepository signupAttemptRepository;
    private final JwtService jwtService;
    private final PasswordEncoder passwordEncoder;
    private final TeamService teamService;
    private final EmailService emailService;
    private final GoogleIdTokenVerifier googleIdTokenVerifier;
    private final org.springframework.context.ApplicationEventPublisher eventPublisher;
    private final String dummyHash;

    public AuthServiceImpl(
            UserRepository userRepository,
            RefreshTokenRepository refreshTokenRepository,
            VerificationCodeRepository verificationCodeRepository,
            SignupAttemptRepository signupAttemptRepository,
            JwtService jwtService,
            PasswordEncoder passwordEncoder,
            TeamService teamService,
            EmailService emailService,
            GoogleIdTokenVerifier googleIdTokenVerifier,
            org.springframework.context.ApplicationEventPublisher eventPublisher
    ) {
        this.userRepository             = userRepository;
        this.refreshTokenRepository     = refreshTokenRepository;
        this.verificationCodeRepository = verificationCodeRepository;
        this.signupAttemptRepository = signupAttemptRepository;
        this.jwtService                 = jwtService;
        this.passwordEncoder            = passwordEncoder;
        this.teamService                = teamService;
        this.emailService               = emailService;
        this.googleIdTokenVerifier      = googleIdTokenVerifier;
        this.eventPublisher             = eventPublisher;
        this.dummyHash                  = passwordEncoder.encode("dummy-password-for-timing");
    }

    // ── Register ────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public RegisterResponse register(RegisterRequest request) {
        if (request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must not exceed 72 bytes");
        }
        
        String email = normalizeEmail(request.email());
        UUID attemptId = UUID.randomUUID();
        String passwordHash = passwordEncoder.encode(request.password());
        if (userRepository.findByEmail(email).filter(User::isEmailVerified).isEmpty()) {
            String displayName = request.displayName().trim();
            String code = generateSixDigitCode();
            Instant now = Instant.now();
            signupAttemptRepository.save(new SignupAttempt(attemptId, email, displayName, passwordHash,
                    hashSignupCode(attemptId, code), codeExpiry(now), now.plus(SIGNUP_LIFETIME)));
            sendSignupCode(email, displayName, code);
        }
        return new RegisterResponse(attemptId, email);
    }

    // ── Login ────────────────────────────────────────────────────────────────

    @Override
    @Transactional
    public AuthResponse login(LoginRequest request, String deviceInfo) {
        if (request.password() == null || request.password().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new UnauthorizedAccessException("Invalid email or password.");
        }
        String normalizedEmail = normalizeEmail(request.email());
        log.debug("Login attempt");

        Optional<User> userOpt = userRepository.findByEmailForUpdate(normalizedEmail);

        if (userOpt.isEmpty()) {
            // Timing oracle mitigation: run BCrypt anyway to take identical duration
            passwordEncoder.matches(request.password(), dummyHash);
            throw new UnauthorizedAccessException("Invalid email or password.");
        }

        User user = userOpt.get();

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new UnauthorizedAccessException("Invalid email or password.");
        }

        if (!user.isEmailVerified()) {
            throw new UnauthorizedAccessException(
                    "Start signup again to verify your email.");
        }

        log.info("User {} logged in successfully", user.getId());

        return issueTokenPair(user, deviceInfo);
    }

    @Override
    @Transactional
    public AuthResponse loginWithGoogle(GoogleLoginRequest request, String deviceInfo) {
        log.debug("Google login attempt");

        GoogleIdToken idToken;
        try {
            idToken = googleIdTokenVerifier.verify(request.idToken());
        } catch (Exception e) {
            log.warn("Google ID token verification failed: {}", e.getMessage());
            throw new UnauthorizedAccessException("Google authentication failed.");
        }
        if (idToken == null) {
            throw new UnauthorizedAccessException("Invalid Google ID Token.");
        }

        GoogleIdToken.Payload payload = idToken.getPayload();

        Boolean emailVerified = payload.getEmailVerified();
        if (emailVerified == null || !emailVerified) {
            throw new UnauthorizedAccessException("Google account email is not verified.");
        }
        if (payload.getEmail() == null || payload.getEmail().isBlank()) {
            throw new UnauthorizedAccessException("Google account has no email.");
        }

        String subject = payload.getSubject();
        if (subject == null || subject.isBlank() || subject.length() > 255) {
            throw new UnauthorizedAccessException("Google authentication failed.");
        }
        Optional<User> linked = userRepository.findByGoogleSubject(subject);
        if (linked.isPresent()) return issueTokenPair(linked.get(), deviceInfo);

        String email = normalizeEmail(payload.getEmail());
        Object rawName = payload.get("name");
        String name = (rawName instanceof String value && !value.isBlank())
                ? value.trim()
                : email.substring(0, email.indexOf('@') > 0 ? email.indexOf('@') : email.length());
        if (name.length() > 100) name = name.substring(0, 100);

        User user = userRepository.findByEmailForUpdate(email).orElse(null);
        if (user == null) {
            var created = createVerifiedUser(email, name, passwordEncoder.encode(UUID.randomUUID().toString()));
            if (created.isPresent()) {
                user = created.get();
                user.linkGoogleSubject(subject);
                return issueTokenPair(user, deviceInfo);
            }
            user = userRepository.findByEmailForUpdate(email)
                    .orElseThrow(() -> new UnauthorizedAccessException("Google authentication failed."));
        }

        if (subject.equals(user.getGoogleSubject())) return issueTokenPair(user, deviceInfo);
        String proof = request.password();
        if (user.getGoogleSubject() != null || !user.isEmailVerified() || proof == null
                || proof.getBytes(StandardCharsets.UTF_8).length > 72
                || !passwordEncoder.matches(proof, user.getPasswordHash())) {
            throw new UnauthorizedAccessException("Sign in with your account password to link Google.");
        }
        user.linkGoogleSubject(subject);
        return issueTokenPair(user, deviceInfo);
    }

    // ── Refresh ──────────────────────────────────────────────────────────────

    @Override
    @Transactional(noRollbackFor = UnauthorizedAccessException.class)
    public AuthResponse refresh(RefreshRequest request, String deviceInfo) {
        String tokenHash = hashToken(request.refreshToken());
        User user = lockRefreshOwner(tokenHash)
                .orElseThrow(() -> new UnauthorizedAccessException("Invalid refresh token."));
        RefreshToken token = refreshTokenRepository.findByToken(tokenHash)
                .orElseThrow(() -> new UnauthorizedAccessException("Invalid refresh token."));

        if (!user.isEmailVerified() || token.isExpired()) {
            throw new UnauthorizedAccessException("Invalid or expired refresh token.");
        }
        Instant now = Instant.now();
        if (token.isRevoked()) {
            if (token.getRotatedAt() != null && !token.getRotatedAt().isAfter(now.minusSeconds(30))
                    && refreshTokenRepository.isSessionActive(user.getId(), token.getSessionId(), now)) {
                revokeAllSessions(user);
                throw new UnauthorizedAccessException(
                        "Security alert: this token was already used. All sessions have been ended. Please log in again.");
            }
            throw new UnauthorizedAccessException("Invalid refresh token.");
        }

        if (refreshTokenRepository.consume(token.getId(), now) != 1) {
            throw new UnauthorizedAccessException("Invalid or expired refresh token.");
        }
        return issueTokenPair(user, token.getSessionId(), deviceInfo);
    }

    @Override
    @Transactional
    public void logout(String refreshToken) {
        if (refreshToken == null || refreshToken.isBlank()) return;
        String tokenHash = hashToken(refreshToken);
        lockRefreshOwner(tokenHash).ifPresent(user ->
                refreshTokenRepository.findByToken(tokenHash)
                        .filter(token -> refreshTokenRepository.isSessionActive(
                                user.getId(), token.getSessionId(), Instant.now()))
                        .ifPresent(token -> revokeAllSessions(user)));
    }

    // Read only the owner ID before locking it. The token must be loaded after the lock,
    // so the persistence context cannot serve a pre-rotation copy.
    private Optional<User> lockRefreshOwner(String tokenHash) {
        return refreshTokenRepository.findUserIdByToken(tokenHash)
                .flatMap(userRepository::findByIdForUpdate);
    }


    private void revokeAllSessions(User user) {
        user.advanceAccessTokenVersion();
        refreshTokenRepository.revokeAllByUserId(user.getId());
        eventPublisher.publishEvent(new AccessSessionsRevoked(user.getId(), user.getAccessTokenVersion()));
    }

    // ── Email verification ─────────────────────────────────────────────────

    @Override
    @Transactional(noRollbackFor = InvalidCodeException.class)
    public AuthResponse verifyEmail(VerifyEmailRequest request, String deviceInfo) {
        String email = normalizeEmail(request.email());
        SignupAttempt attempt = findSignupAttempt(email, request.attemptId())
                .orElseThrow(AuthServiceImpl::invalidSignup);
        if (!attempt.canVerify(Instant.now())) {
            throw invalidSignup();
        }
        if (!attempt.matchesCode(hashSignupCode(request.attemptId(), request.code()))) {
            signupAttemptRepository.incrementFailedAttempts(request.attemptId());
            throw invalidSignup();
        }

        User user = userRepository.findByEmailForUpdate(email).orElse(null);
        if (user == null) {
            user = createVerifiedUser(email, attempt.getDisplayName(), attempt.getPasswordHash())
                    .orElseThrow(AuthServiceImpl::invalidSignup);
        } else {
            if (user.isEmailVerified()) {
                throw invalidSignup();
            }
            user.setDisplayName(attempt.getDisplayName());
            user.setPasswordHash(attempt.getPasswordHash());
            user.setEmailVerified(true);
            revokeAllSessions(user);
            verificationCodeRepository.invalidateAllForUser(user.getId(), VerificationCodeType.PASSWORD_RESET);
        }

        signupAttemptRepository.delete(attempt);
        log.info("Email verified for user {}", user.getId());
        return issueTokenPair(user, deviceInfo);
    }

    @Override
    @Transactional
    public void resendVerificationCode(ResendVerificationRequest request) {
        String email = normalizeEmail(request.email());
        SignupAttempt attempt = findSignupAttempt(email, request.attemptId()).orElse(null);
        Instant now = Instant.now();
        if (attempt == null || attempt.isExpired(now) ||
                userRepository.findByEmail(email).filter(User::isEmailVerified).isPresent()) {
            return;
        }

        String code;
        String hash;
        do {
            code = generateSixDigitCode();
            hash = hashSignupCode(request.attemptId(), code);
        } while (attempt.matchesCode(hash));
        if (emailService.sendVerificationCode(email, attempt.getDisplayName(), code)) {
            attempt.replaceCode(hash, codeExpiry(Instant.now()));
        }
    }

    private Optional<User> createVerifiedUser(String email, String displayName, String passwordHash) {
        UUID userId = UUID.randomUUID();
        if (userRepository.insertVerifiedUser(userId, email, displayName, passwordHash) == 0) {
            return Optional.empty();
        }
        User user = userRepository.findById(userId).orElseThrow();
        teamService.createTeam(userId, new CreateTeamRequest(displayName.substring(0, Math.min(displayName.length(), 93)) + "'s Team"));
        return Optional.of(user);
    }

    private Optional<SignupAttempt> findSignupAttempt(String email, UUID attemptId) {
        return attemptId == null ? Optional.empty() : signupAttemptRepository.findByIdAndEmail(attemptId, email);
    }

    private static InvalidCodeException invalidSignup() {
        return new InvalidCodeException("Invalid or expired signup code. Try again, resend, or restart signup.");
    }

    private Instant codeExpiry(Instant now) {
        return now.plusSeconds(codeExpiryMinutes * 60L);
    }

    private void sendSignupCode(String email, String displayName, String code) {
        eventPublisher.publishEvent(new SendEmailEvent(
                email, displayName, code, SendEmailEvent.EmailType.VERIFICATION_CODE));
    }

    // ── Password reset ─────────────────────────────────────────────────────

    @Override
    @Transactional
    public void forgotPassword(ForgotPasswordRequest request) {
        eventPublisher.publishEvent(new PasswordResetRequested(normalizeEmail(request.email())));
    }

    @Async("mailExecutor")
    @TransactionalEventListener
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void deliverPasswordReset(PasswordResetRequested request) {
        userRepository.findByEmailForUpdate(request.email()).filter(User::isEmailVerified)
                .ifPresent(user -> issuePasswordReset(user));
    }

    @Override
    @Transactional(noRollbackFor = InvalidCodeException.class)
    public void resetPassword(ResetPasswordRequest request) {
        if (request.newPassword().getBytes(StandardCharsets.UTF_8).length > 72) {
            throw new IllegalArgumentException("Password must not exceed 72 bytes");
        }
        String normalizedEmail = normalizeEmail(request.email());
        User user = userRepository.findByEmailForUpdate(normalizedEmail).filter(User::isEmailVerified)
                .orElseThrow(() -> new InvalidCodeException("Invalid or expired code."));

        VerificationCode vc = verificationCodeRepository
                .findTopByUserIdAndTypeAndUsedFalseOrderByCreatedAtDesc(
                        user.getId(), VerificationCodeType.PASSWORD_RESET)
                .orElseThrow(() -> new InvalidCodeException("Invalid or expired code."));

        Instant now = Instant.now();
        String hash = hashCode(user.getId(), VerificationCodeType.PASSWORD_RESET, request.code());
        if (verificationCodeRepository.consume(vc.getId(), hash, now) != 1) {
            verificationCodeRepository.incrementFailedAttempts(vc.getId(), now);
            throw new InvalidCodeException("Invalid or expired code.");
        }
        verificationCodeRepository.invalidateAllForUser(user.getId(), VerificationCodeType.PASSWORD_RESET);

        user.setPasswordHash(passwordEncoder.encode(request.newPassword()));
        userRepository.save(user);

        revokeAllSessions(user);

        log.info("Password reset completed for user {}", user.getId());
    }

    // ── Private Helpers ───────────────────────────────────────────────────────

    private AuthResponse issueTokenPair(User user, String deviceInfo) {
        return issueTokenPair(user, UUID.randomUUID(), deviceInfo);
    }

    private AuthResponse issueTokenPair(User user, UUID sessionId, String deviceInfo) {
        String accessToken = jwtService.generateAccessToken(user.getId(), user.getAccessTokenVersion());

        String rawRefreshToken = UUID.randomUUID().toString();
        String tokenHash       = hashToken(rawRefreshToken);
        Instant refreshExpiry  = Instant.now().plusSeconds(refreshTokenExpiryDays * 86_400);

        RefreshToken refreshToken = new RefreshToken(
                tokenHash,
                user,
                sessionId,
                refreshExpiry,
                deviceInfo
        );
        refreshTokenRepository.save(refreshToken);

        return new AuthResponse(
                accessToken,
                rawRefreshToken,
                jwtService.getAccessTokenExpirySeconds(),
                user.getId(),
                user.getDisplayName(),
                user.getEmail(),
                user.isProSubscriber()
        );
    }

    /** Plain SHA-256 hex — used only for high-entropy refresh tokens. */
    private String hashToken(String rawToken) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(rawToken.getBytes(StandardCharsets.UTF_8));
            return toHex(hash);
        } catch (Exception e) {
            throw new RuntimeException("SHA-256 algorithm not available", e);
        }
    }

    /**
     * Keyed hash for low-entropy 6-digit codes. Bound to user and code type
     * so a stolen hash cannot be replayed against another account or flow.
     */
    private String hashSignupCode(UUID attemptId, String rawCode) {
        return hashCode(attemptId, "SIGNUP", rawCode);
    }

    private String hashCode(UUID userId, VerificationCodeType type, String rawCode) {
        return hashCode(userId, type.name(), rawCode);
    }

    private String hashCode(UUID subjectId, String purpose, String rawCode) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(codeHmacSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            String message = subjectId + ":" + purpose + ":" + (rawCode == null ? "" : rawCode);
            return toHex(mac.doFinal(message.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new RuntimeException("HMAC-SHA256 not available", e);
        }
    }

    private static String toHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private void issuePasswordReset(User user) {
        VerificationCodeType type = VerificationCodeType.PASSWORD_RESET;
        String previous = verificationCodeRepository.findTopByUserIdAndTypeAndUsedFalseOrderByCreatedAtDesc(
                user.getId(), type).map(VerificationCode::getCode).orElse(null);
        String raw;
        String hash;
        do {
            raw = generateSixDigitCode();
            hash = hashCode(user.getId(), type, raw);
        } while (hash.equals(previous));

        if (emailService.sendPasswordResetCode(user.getEmail(), user.getDisplayName(), raw)) {
            verificationCodeRepository.invalidateAllForUser(user.getId(), type);
            verificationCodeRepository.save(new VerificationCode(user, hash, type, codeExpiry(Instant.now())));
        }
    }

    private static String normalizeEmail(String email) {
        return email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
    }

    private String generateSixDigitCode() {
        int number = RANDOM.nextInt(1_000_000); // 0 – 999999
        return String.format(Locale.ROOT, "%06d", number);
    }
}