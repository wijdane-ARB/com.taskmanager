package com.taskmanager.core.service;

import com.taskmanager.core.dto.request.VerifyEmailRequest;
import com.taskmanager.core.dto.request.LoginRequest;
import com.taskmanager.core.exception.UnauthorizedAccessException;
import com.taskmanager.core.exception.InvalidCodeException;
import com.taskmanager.core.repository.SignupAttemptRepository;
import com.taskmanager.core.repository.UserRepository;
import com.taskmanager.core.service.impl.AuthServiceImpl;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AuthServiceImplTest {

    @Mock
    private UserRepository userRepository;
    @Mock
    private SignupAttemptRepository signupAttemptRepository;
    @Mock
    private PasswordEncoder passwordEncoder;
    @InjectMocks
    private AuthServiceImpl authService;

    @Test
    void verificationRequiresAnAttemptBeforeLookingUpAnAccount() {
        VerifyEmailRequest request = new VerifyEmailRequest("john@example.com", null, "000000");

        assertThrows(InvalidCodeException.class, () -> authService.verifyEmail(request, "device"));
        verifyNoInteractions(userRepository, signupAttemptRepository);
    }
    @Test
    void oversizedUtf8PasswordIsRejectedBeforeAccountLookup() {
        LoginRequest request = new LoginRequest("john@example.com", "\u00e9".repeat(37));
        assertThrows(UnauthorizedAccessException.class, () -> authService.login(request, "device"));
        verifyNoInteractions(userRepository);
    }
}
