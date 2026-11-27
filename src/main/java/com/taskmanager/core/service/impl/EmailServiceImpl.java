// PATH: src/main/java/com/taskmanager/core/service/impl/EmailServiceImpl.java
package com.taskmanager.core.service.impl;

import com.taskmanager.core.service.EmailService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import jakarta.mail.MessagingException;
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException;
import org.eclipse.angus.mail.smtp.SMTPSendFailedException;
import org.springframework.mail.MailAuthenticationException;
import org.springframework.mail.MailException;
import org.springframework.mail.MailSendException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import org.springframework.stereotype.Service;

@Service
public class EmailServiceImpl implements EmailService {

    private static final Logger log = LoggerFactory.getLogger(EmailServiceImpl.class);
    private final JavaMailSender mailSender;

    @Value("${app.mail.from:no-reply@taskmanager.app}")
    private String fromAddress;

    @Value("${app.mail.code-expiry-minutes:15}")
    private int codeExpiryMinutes;

    public EmailServiceImpl(JavaMailSender mailSender) {
        this.mailSender = mailSender;
    }

    @Override
    public boolean sendVerificationCode(String toEmail, String displayName, String code) {
        String subject = "Confirm your Taskmanager account";
        String body = """
                Hi %s,
                Your verification code is: %s
                This code expires in %d minutes.
                """.formatted(displayName, code, codeExpiryMinutes);
        return deliver(toEmail, subject, body);
    }

    @Override
    public boolean sendPasswordResetCode(String toEmail, String displayName, String code) {
        String subject = "Reset your Taskmanager password";
        String body = """
                Hi %s,
                Your password reset code is: %s
                This code expires in %d minutes.
                """.formatted(displayName, code, codeExpiryMinutes);
        return deliver(toEmail, subject, body);
    }

    @Override
    public void sendTeamInvite(String toEmail, String teamName, String inviterName) {
        String subject = "You've been invited to join " + teamName;
        String body = """
                Hi,
                %s has invited you to join the team '%s' on Taskmanager.
                Login to your account to accept the invitation.
                """.formatted(inviterName, teamName);
        deliver(toEmail, subject, body);
    }

    private boolean deliver(String address, String subject, String body) {
        var message = new SimpleMailMessage();
        message.setFrom(fromAddress);
        message.setTo(address);
        message.setSubject(subject);
        message.setText(body);
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                mailSender.send(message);
                return true;
            } catch (MailException failure) {
                if (attempt == 3 || !transientFailure(failure, 0)) break;
                try {
                    Thread.sleep(150L * attempt);
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        log.error("SMTP delivery failed after configured retries or a permanent error");
        return false;
    }

    private static boolean transientFailure(Throwable failure, int depth) {
        if (failure == null || depth >= 8 || failure instanceof MailAuthenticationException) return false;
        if (failure instanceof SocketTimeoutException || failure instanceof ConnectException) return true;
        if (failure instanceof SMTPAddressFailedException smtp) return smtp.getReturnCode() / 100 == 4;
        if (failure instanceof SMTPSendFailedException smtp) return smtp.getReturnCode() / 100 == 4;
        if (failure instanceof MailSendException send) {
            for (Exception nested : send.getMessageExceptions()) {
                if (transientFailure(nested, depth + 1)) return true;
            }
        }
        if (failure instanceof MessagingException mail && mail.getNextException() != failure.getCause()
                && transientFailure(mail.getNextException(), depth + 1)) return true;
        return transientFailure(failure.getCause(), depth + 1);
    }
}
