package com.taskmanager.core.service;

import com.taskmanager.core.service.impl.EmailServiceImpl;
import org.junit.jupiter.api.Test;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailSendException;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

import java.net.SocketTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class EmailServiceImplTest {
    @Test
    void retriesTransientMailErrorsAndReturnsSuccessAfterAcceptance() {
        JavaMailSender sender = mock(JavaMailSender.class);
        doThrow(new MailSendException("Temporary", new SocketTimeoutException())).doNothing()
                .when(sender).send(any(SimpleMailMessage.class));
        assertThat(new EmailServiceImpl(sender).sendVerificationCode("user@example.test", "User", "123456")).isTrue();
        verify(sender, times(2)).send(any(SimpleMailMessage.class));
    }

    @Test
    void authenticationFailureDoesNotRetry() {
        JavaMailSender sender = mock(JavaMailSender.class);
        doThrow(new MailAuthenticationException("Credentials rejected")).when(sender).send(any(SimpleMailMessage.class));
        assertThat(new EmailServiceImpl(sender).sendPasswordResetCode("user@example.test", "User", "123456")).isFalse();
        verify(sender).send(any(SimpleMailMessage.class));
    }
}
