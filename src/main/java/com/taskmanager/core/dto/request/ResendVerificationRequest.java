// FILE: ResendVerificationRequest.java
// PATH: src/main/java/com/taskmanager/core/dto/request/ResendVerificationRequest.java
package com.taskmanager.core.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record ResendVerificationRequest(

        @NotBlank(message = "Email is required")
        @Email(message = "Must be a valid email address")
        String email,

        @NotNull(message = "Start signup again to get a verification attempt.")
        UUID attemptId

) {}