package com.taskmanager.core.event;

public record SendEmailEvent(
        String toEmail,
        String displayName,
        String extra, // code or inviterName
        EmailType type
) {
    @Override
    public String toString() { return "SendEmailEvent[" + type + "]"; }

    public enum EmailType {
        VERIFICATION_CODE,
        TEAM_INVITE
    }
}