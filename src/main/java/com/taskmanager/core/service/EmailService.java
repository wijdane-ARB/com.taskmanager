// FILE: EmailService.java
package com.taskmanager.core.service;

public interface EmailService {
    boolean sendVerificationCode(String toEmail, String displayName, String code);
    boolean sendPasswordResetCode(String toEmail, String displayName, String code);
    default void sendInitialVerificationCode(String toEmail, String displayName, String code) {
        sendVerificationCode(toEmail, displayName, code);
    }
    void sendTeamInvite(String toEmail, String teamName, String inviterName);
}