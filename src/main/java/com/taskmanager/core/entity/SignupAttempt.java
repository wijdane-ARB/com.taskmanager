package com.taskmanager.core.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "signup_attempts")
public class SignupAttempt {

    @Id
    private UUID id;
    @Column(nullable = false, updatable = false, length = 255)
    private String email;
    @Column(nullable = false, updatable = false, length = 100)
    private String displayName;
    @Column(nullable = false, updatable = false, length = 60)
    private String passwordHash;
    @Column(nullable = false, length = 64)
    private String codeHash;
    @Column(nullable = false)
    private Instant codeExpiresAt;
    @Column(nullable = false, updatable = false)
    private Instant expiresAt;
    @Column(nullable = false)
    private int failedAttempts;

    protected SignupAttempt() {}

    public SignupAttempt(UUID id, String email, String displayName, String passwordHash,
                         String codeHash, Instant codeExpiresAt, Instant expiresAt) {
        this.id = id;
        this.email = email;
        this.displayName = displayName;
        this.passwordHash = passwordHash;
        this.expiresAt = expiresAt;
        replaceCode(codeHash, codeExpiresAt);
    }

    public boolean isExpired(Instant now) {
        return !now.isBefore(expiresAt);
    }

    public boolean canVerify(Instant now) {
        return !isExpired(now) && now.isBefore(codeExpiresAt) && failedAttempts < 5;
    }

    public boolean matchesCode(String candidateHash) {
        return MessageDigest.isEqual(codeHash.getBytes(StandardCharsets.US_ASCII),
                candidateHash.getBytes(StandardCharsets.US_ASCII));
    }

    public void recordFailure() {
        failedAttempts++;
    }

    public void replaceCode(String hash, Instant expiry) {
        codeHash = hash;
        codeExpiresAt = expiry;
        failedAttempts = 0;
    }

    public String getDisplayName() { return displayName; }
    public String getPasswordHash() { return passwordHash; }
}
