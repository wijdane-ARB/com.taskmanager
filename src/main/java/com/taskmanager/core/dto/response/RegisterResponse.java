package com.taskmanager.core.dto.response;

import java.util.UUID;

/** The legacy userId slot carries the opaque reference until clients migrate to attemptId. */
public record RegisterResponse(UUID userId, String email, boolean emailVerified, UUID attemptId) {
    public RegisterResponse(UUID attemptId, String email) {
        this(attemptId, email, false, attemptId);
    }
}
