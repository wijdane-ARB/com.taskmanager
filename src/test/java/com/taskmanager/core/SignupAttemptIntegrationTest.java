package com.taskmanager.core;

import com.google.api.client.googleapis.auth.oauth2.GoogleIdToken;
import com.google.api.client.googleapis.auth.oauth2.GoogleIdTokenVerifier;
import com.taskmanager.core.controller.AuthController;
import com.taskmanager.core.dto.request.GoogleLoginRequest;
import com.taskmanager.core.dto.response.AuthResponse;
import com.taskmanager.core.dto.request.ResetPasswordRequest;
import com.taskmanager.core.dto.request.RefreshRequest;
import com.taskmanager.core.dto.request.ForgotPasswordRequest;
import com.taskmanager.core.dto.request.LoginRequest;
import com.taskmanager.core.dto.request.RegisterRequest;
import com.taskmanager.core.dto.request.VerifyEmailRequest;
import com.taskmanager.core.event.SendEmailEvent;
import com.taskmanager.core.exception.GlobalExceptionHandler;
import com.taskmanager.core.exception.InvalidCodeException;
import com.taskmanager.core.exception.UnauthorizedAccessException;
import com.taskmanager.core.repository.SignupAttemptRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.security.JwtService;
import com.taskmanager.core.service.AuthService;
import com.taskmanager.core.service.EmailService;
import io.github.bucket4j.redis.lettuce.cas.LettuceBasedProxyManager;
import io.restassured.path.json.JsonPath;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.event.EventListener;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import tools.jackson.databind.ObjectMapper;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

@SpringBootTest
class SignupAttemptIntegrationTest extends DisposableInfrastructure {

    private static final String PASSWORD = "Original@Password123";
    private static final String NEW_PASSWORD = "New@Password456";
    private static final String REGISTER = "/api/v1/auth/register";
    private static final String VERIFY = "/api/v1/auth/verify-email";
    private static final String RESEND = "/api/v1/auth/resend-verification";

    @Autowired private AuthController controller;
    @Autowired private AuthService authService;
    @Autowired private UserRepository users;
    @Autowired private SignupAttemptRepository attempts;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PasswordEncoder passwords;
    @Autowired private MailCapture mail;
    @MockitoBean private EmailService emailService;
    @MockitoBean private GoogleIdTokenVerifier googleVerifier;
    @MockitoBean private LettuceBasedProxyManager<byte[]> proxyManager;
    @MockitoSpyBean private JwtService jwtService;

    private final ObjectMapper json = new ObjectMapper();
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        when(emailService.sendVerificationCode(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(call -> { mail.codes.put(call.getArgument(0), call.getArgument(2)); return true; });
        when(emailService.sendPasswordResetCode(org.mockito.ArgumentMatchers.anyString(),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(call -> { mail.codes.put(call.getArgument(0), call.getArgument(2)); return true; });
        mvc = standaloneSetup(controller).setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @Test
    void resendRotatesOnlyItsAttemptAndVerificationActivatesThatAttemptsCredentials() throws Exception {
        String email = newAddress();
        UUID first = register(email, "First Signup", PASSWORD);
        String oldCode = mail.code(email);
        UUID second = register(email, "Second Signup", NEW_PASSWORD);
        assertThat(second).isNotEqualTo(first);
        assertThat(users.findByEmail(email)).isEmpty();

        String secondCode = mail.code(email);
        if (secondCode.equals(oldCode)) {
            resend(email, second).andExpect(status().isOk());
            secondCode = mail.code(email);
        }
        resend(newAddress(), first).andExpect(status().isOk());
        assertThat(mail.code(email)).isEqualTo(secondCode);
        verify(email, second, oldCode).andExpect(status().isBadRequest());

        resend(email, first).andExpect(status().isOk());
        String replacement = mail.code(email);
        assertThat(replacement).isNotEqualTo(oldCode);
        verify(email, first, oldCode).andExpect(status().isBadRequest());
        verify(newAddress(), first, replacement).andExpect(status().isBadRequest());
        verify(email, first, replacement).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.displayName").value("First Signup"));

        var saved = users.findByEmail(email).orElseThrow();
        assertThat(saved.isEmailVerified()).isTrue();
        assertThat(passwords.matches(PASSWORD, saved.getPasswordHash())).isTrue();
        assertThat(passwords.matches(NEW_PASSWORD, saved.getPasswordHash())).isFalse();
        assertThat(attempts.findById(first)).isEmpty();
        verify(email, second, secondCode).andExpect(status().isBadRequest());
        assertThat(users.findByEmail(email).orElseThrow().getDisplayName()).isEqualTo("First Signup");
    }

    @Test
    void competingVerificationsOfTheSameAttemptIssueExactlyOneSession() throws Exception {
        String email = newAddress();
        UUID attempt = register(email, "Concurrent Signup", PASSWORD);
        var request = new VerifyEmailRequest(email, attempt, mail.code(email));
        assertThat(verifyConcurrently(request, request)).containsExactlyInAnyOrder(true, false);
        var user = users.findByEmail(email).orElseThrow();
        assertThat(sessionCount(user.getId())).isEqualTo(1);
        assertThat(attempts.findById(attempt)).isEmpty();
        verify(email, attempt, request.code()).andExpect(status().isBadRequest());
    }

    @Test
    void differentAttemptsForOneAddressCannotBothActivate() throws Exception {
        String email = newAddress();
        UUID first = register(email, "First Signup", PASSWORD);
        var firstRequest = new VerifyEmailRequest(email, first, mail.code(email));
        UUID second = register(email, "Second Signup", NEW_PASSWORD);
        var secondRequest = new VerifyEmailRequest(email, second, mail.code(email));

        var results = verifyConcurrently(firstRequest, secondRequest);
        assertThat(results).containsExactlyInAnyOrder(true, false);
        var user = users.findByEmail(email).orElseThrow();
        assertThat(passwords.matches(results.getFirst() ? PASSWORD : NEW_PASSWORD,
                user.getPasswordHash())).isTrue();
        assertThat(sessionCount(user.getId())).isEqualTo(1);
    }

    @Test
    void existingVerifiedAddressGetsTheSameRegistrationResponseWithoutChanges() throws Exception {
        String email = newAddress();
        UUID userId = seedUser(email, true);
        var initial = users.findById(userId).orElseThrow();
        JsonPath first = registration(newAddress(), "New Signup", NEW_PASSWORD);
        JsonPath existing = registration(email, "Different Name", NEW_PASSWORD);
        UUID opaque = UUID.fromString(existing.getString("data.attemptId"));

        assertThat(existing.getString("message")).isEqualTo(first.getString("message"));
        assertThat(existing.<String, Object>getMap("data").keySet()).containsExactlyInAnyOrder("attemptId", "email", "userId", "emailVerified");
        assertThat(existing.getBoolean("data.emailVerified")).isFalse();
        assertThat(existing.getString("data.userId")).isEqualTo(opaque.toString());
        assertThat(attempts.findById(opaque)).isEmpty();
        resend(email, opaque).andExpect(status().isOk());
        assertThat(mail.code(email)).isNull();
        var stillVerified = users.findById(userId).orElseThrow();
        assertThat(stillVerified.isEmailVerified()).isTrue();
        assertThat(stillVerified.getDisplayName()).isEqualTo(initial.getDisplayName());
        assertThat(stillVerified.getPasswordHash()).isEqualTo(initial.getPasswordHash());
        assertThat(authService.login(new LoginRequest(email, PASSWORD), "test").userId()).isEqualTo(userId);
    }

    @Test
    void legacySignupRequiresANewAttempt() throws Exception {
        String email = newAddress();
        UUID userId = seedUser(email, false);
        jdbc.update("""
                INSERT INTO verification_codes (id, user_id, code, type, expires_at, created_at)
                VALUES (?, ?, ?, 'EMAIL_VERIFICATION', NOW() + INTERVAL '5 minutes', NOW())
                """, UUID.randomUUID(), userId, "123456");

        send(VERIFY, Map.of("email", email, "code", "123456")).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.attemptId").exists());
        send(RESEND, Map.of("email", email)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.attemptId").exists());
        resend(email, UUID.randomUUID()).andExpect(status().isOk());
        assertThat(mail.code(email)).isNull();

        UUID attempt = register(email, "Restarted Signup", NEW_PASSWORD);
        assertThat(users.findById(userId).orElseThrow().isEmailVerified()).isFalse();
        verify(email, attempt, mail.code(email)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(userId.toString()));
        assertThatThrownBy(() -> authService.login(new LoginRequest(email, PASSWORD), "test"))
                .isInstanceOf(UnauthorizedAccessException.class);
        assertThat(authService.login(new LoginRequest(email, NEW_PASSWORD), "test").userId()).isEqualTo(userId);
    }

    @Test
    void failureToIssueSessionRollsBackActivationAndChallengeConsumption() throws Exception {
        String email = newAddress();
        UUID attempt = register(email, "Rollback Signup", PASSWORD);
        var request = new VerifyEmailRequest(email, attempt, mail.code(email));
        doThrow(new IllegalStateException("Test token issuance failure")).doCallRealMethod()
                .when(jwtService).generateAccessToken(any(UUID.class), org.mockito.ArgumentMatchers.anyLong());

        assertThatThrownBy(() -> authService.verifyEmail(request, "test")).isInstanceOf(IllegalStateException.class);
        assertThat(users.findByEmail(email)).isEmpty();
        assertThat(attempts.findById(attempt)).isPresent();
        assertThat(authService.verifyEmail(request, "test").accessToken()).isNotBlank();
        assertThat(attempts.findById(attempt)).isEmpty();
    }

    @Test
    void refreshRotationAndPasswordResetEachConsumeTheirCredentialOnce() throws Exception {
        String email = newAddress();
        UUID userId = seedUser(email, true);
        AuthResponse original = authService.login(new LoginRequest(email, PASSWORD), "test");

        var refreshed = concurrently(
                () -> tryRefresh(original.refreshToken()),
                () -> tryRefresh(original.refreshToken()));
        assertThat(refreshed).containsExactlyInAnyOrder(true, false);
        assertThat(sessionCount(userId)).isEqualTo(2);
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked = FALSE",
                Integer.class, userId)).isEqualTo(1);

        authService.forgotPassword(new ForgotPasswordRequest(email));
        awaitMail(email);
        String code = mail.code(email);
        String otherPassword = "Other@Password789";
        var reset = concurrently(
                () -> tryReset(email, code, NEW_PASSWORD),
                () -> tryReset(email, code, otherPassword));
        assertThat(reset).containsExactlyInAnyOrder(true, false);
        assertThat(passwords.matches(reset.getFirst() ? NEW_PASSWORD : otherPassword,
                users.findById(userId).orElseThrow().getPasswordHash())).isTrue();
        assertThat(jdbc.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ? AND revoked = FALSE",
                Integer.class, userId)).isZero();
    }

    @Test
    void failedRefreshRollsBackConsumption() {
        String email = newAddress();
        UUID userId = seedUser(email, true);
        AuthResponse original = authService.login(new LoginRequest(email, PASSWORD), "test");
        var request = new RefreshRequest(original.refreshToken());
        doThrow(new IllegalStateException("Test token issuance failure")).doCallRealMethod()
                .when(jwtService).generateAccessToken(any(UUID.class), org.mockito.ArgumentMatchers.anyLong());

        assertThatThrownBy(() -> authService.refresh(request, "test")).isInstanceOf(IllegalStateException.class);
        assertThat(sessionCount(userId)).isEqualTo(1);
        assertThat(authService.refresh(request, "test").refreshToken()).isNotEqualTo(original.refreshToken());
        assertThat(sessionCount(userId)).isEqualTo(2);
    }

    @Test
    void concurrentWrongCodesCountEveryFailure() throws Exception {
        String signupEmail = newAddress();
        UUID attempt = register(signupEmail, "Concurrent Signup", PASSWORD);
        String wrongSignupCode = differentCode(mail.code(signupEmail));
        var signup = new VerifyEmailRequest(signupEmail, attempt, wrongSignupCode);

        String resetEmail = newAddress();
        UUID userId = seedUser(resetEmail, true);
        authService.forgotPassword(new ForgotPasswordRequest(resetEmail));
        awaitMail(resetEmail);
        String wrongResetCode = differentCode(mail.code(resetEmail));

        var ready = new CountDownLatch(4);
        try (var executor = Executors.newFixedThreadPool(4)) {
            var checks = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
            for (int i = 0; i < 4; i++) {
                checks.add(executor.submit(() -> runWhenReady(() -> tryVerify(signup), ready)));
            }
            for (var check : checks) assertThat(check.get(10, TimeUnit.SECONDS)).isFalse();

            var resetReady = new CountDownLatch(4);
            checks.clear();
            for (int i = 0; i < 4; i++) {
                checks.add(executor.submit(() -> runWhenReady(
                        () -> tryReset(resetEmail, wrongResetCode, NEW_PASSWORD), resetReady)));
            }
            for (var check : checks) assertThat(check.get(10, TimeUnit.SECONDS)).isFalse();
        }

        assertThat(jdbc.queryForObject("SELECT failed_attempts FROM signup_attempts WHERE id = ?",
                Integer.class, attempt)).isEqualTo(4);
        assertThat(jdbc.queryForObject("SELECT attempts FROM verification_codes WHERE user_id = ?",
                Integer.class, userId)).isEqualTo(4);
    }

    private static String differentCode(String code) {
        return "000000".equals(code) ? "999999" : "000000";
    }

    private boolean tryRefresh(String token) {
        try {
            authService.refresh(new RefreshRequest(token), "test");
            return true;
        } catch (UnauthorizedAccessException e) {
            return false;
        }
    }

    private boolean tryReset(String email, String code, String password) {
        try {
            authService.resetPassword(new ResetPasswordRequest(email, code, password));
            return true;
        } catch (InvalidCodeException e) {
            return false;
        }
    }

    @Test
    void googleLinkRequiresPasswordAndLaterSignInUsesTheProviderSubject() throws Exception {
        String email = newAddress();
        UUID existing = seedUser(email, true);
        verifiedGoogleToken("first-token", "stable-subject", email);

        assertThatThrownBy(() -> authService.loginWithGoogle(new GoogleLoginRequest("first-token", null), "test"))
                .isInstanceOf(UnauthorizedAccessException.class);
        assertThatThrownBy(() -> authService.loginWithGoogle(new GoogleLoginRequest("first-token", NEW_PASSWORD), "test"))
                .isInstanceOf(UnauthorizedAccessException.class);
        assertThat(users.findById(existing).orElseThrow().getGoogleSubject()).isNull();
        assertThat(authService.loginWithGoogle(new GoogleLoginRequest("first-token", PASSWORD), "test").userId())
                .isEqualTo(existing);

        String changedEmail = newAddress();
        verifiedGoogleToken("new-token", "stable-subject", changedEmail);
        assertThat(authService.loginWithGoogle(new GoogleLoginRequest("new-token", null), "test").userId())
                .isEqualTo(existing);
        assertThat(users.findByEmail(changedEmail)).isEmpty();

        verifiedGoogleToken("different-token", "other-subject", email);
        assertThatThrownBy(() -> authService.loginWithGoogle(new GoogleLoginRequest("different-token", PASSWORD), "test"))
                .isInstanceOf(UnauthorizedAccessException.class);
    }

    @Test
    void newGoogleAccountsPersistTheSubjectWithoutASecondCredential() throws Exception {
        String email = newAddress();
        verifiedGoogleToken("signup-token", "new-subject", email);
        UUID account = authService.loginWithGoogle(new GoogleLoginRequest("signup-token", null), "test").userId();
        var saved = users.findById(account).orElseThrow();
        assertThat(saved.getGoogleSubject()).isEqualTo("new-subject");
        assertThat(saved.isEmailVerified()).isTrue();
    }

    private void verifiedGoogleToken(String rawToken, String subject, String email) throws Exception {
        var token = mock(GoogleIdToken.class);
        var payload = new GoogleIdToken.Payload();
        payload.setSubject(subject);
        payload.setEmail(email);
        payload.setEmailVerified(true);
        when(token.getPayload()).thenReturn(payload);
        when(googleVerifier.verify(rawToken)).thenReturn(token);
    }

    @Test
    void failedResendKeepsThePreviousSignupCodeRedeemable() throws Exception {
        String email = newAddress();
        UUID attempt = register(email, "Resend test", PASSWORD);
        String code = mail.code(email);
        when(emailService.sendVerificationCode(org.mockito.ArgumentMatchers.eq(email),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString())).thenReturn(false);
        resend(email, attempt).andExpect(status().isOk());
        verify(email, attempt, code).andExpect(status().isOk());
    }

    @Test
    void failedResetDeliveryKeepsThePreviousResetCodeRedeemable() {
        String email = newAddress();
        seedUser(email, true);
        authService.forgotPassword(new ForgotPasswordRequest(email));
        awaitMail(email);
        String code = mail.code(email);
        var attempted = new CountDownLatch(1);
        when(emailService.sendPasswordResetCode(org.mockito.ArgumentMatchers.eq(email),
                org.mockito.ArgumentMatchers.anyString(), org.mockito.ArgumentMatchers.anyString()))
                .thenAnswer(call -> { attempted.countDown(); return false; });
        authService.forgotPassword(new ForgotPasswordRequest(email));
        org.awaitility.Awaitility.await().until(() -> attempted.getCount() == 0);
        authService.resetPassword(new ResetPasswordRequest(email, code, NEW_PASSWORD));
    }

    private void awaitMail(String email) {
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(10))
                .until(() -> mail.code(email) != null);
    }

    private List<Boolean> verifyConcurrently(VerifyEmailRequest first, VerifyEmailRequest second) throws Exception {
        return concurrently(() -> tryVerify(first), () -> tryVerify(second));
    }

    private List<Boolean> concurrently(Supplier<Boolean> first, Supplier<Boolean> second) throws Exception {
        var ready = new CountDownLatch(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var a = executor.submit(() -> runWhenReady(first, ready));
            var b = executor.submit(() -> runWhenReady(second, ready));
            return List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
        }
    }

    private boolean runWhenReady(Supplier<Boolean> action, CountDownLatch ready) throws InterruptedException {
        ready.countDown();
        assertThat(ready.await(5, TimeUnit.SECONDS)).isTrue();
        return action.get();
    }

    private boolean tryVerify(VerifyEmailRequest request) {
        try {
            authService.verifyEmail(request, "test");
            return true;
        } catch (InvalidCodeException e) {
            return false;
        }
    }

    private UUID seedUser(String email, boolean verified) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO users (id, display_name, email, password_hash, email_verified, created_at, updated_at)
                VALUES (?, 'Existing User', ?, ?, ?, NOW(), NOW())
                """, id, email, passwords.encode(PASSWORD), verified);
        return id;
    }

    private int sessionCount(UUID userId) {
        return jdbc.queryForObject("SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Integer.class, userId);
    }

    private String newAddress() {
        return UUID.randomUUID() + "@example.com";
    }

    private UUID register(String email, String name, String password) throws Exception {
        return UUID.fromString(registration(email, name, password).getString("data.attemptId"));
    }

    private JsonPath registration(String email, String name, String password) throws Exception {
        return new JsonPath(send(REGISTER, new RegisterRequest(name, email, password))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString());
    }

    private ResultActions verify(String email, UUID id, String code) throws Exception {
        return send(VERIFY, new VerifyEmailRequest(email, id, code));
    }

    private ResultActions resend(String email, UUID id) throws Exception {
        return send(RESEND, Map.of("email", email, "attemptId", id));
    }

    private ResultActions send(String path, Object body) throws Exception {
        return mvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)));
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MailConfig {
        @Bean MailCapture signupMailCapture() { return new MailCapture(); }
    }

    static class MailCapture {
        private final Map<String, String> codes = new ConcurrentHashMap<>();

        @EventListener
        void capture(SendEmailEvent event) {
            if (event.type() == SendEmailEvent.EmailType.VERIFICATION_CODE) {
                codes.put(event.toEmail(), event.extra());
            }
        }

        String code(String email) { return codes.get(email); }
    }
}
