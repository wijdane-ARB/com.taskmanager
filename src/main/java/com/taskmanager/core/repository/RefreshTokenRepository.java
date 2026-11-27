package com.taskmanager.core.repository;

import com.taskmanager.core.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {

    Optional<RefreshToken> findByToken(String token);

    @Query("SELECT rt.user.id FROM RefreshToken rt WHERE rt.token = :token")
    Optional<UUID> findUserIdByToken(@Param("token") String token);

    @Query("""
            SELECT (count(rt) > 0) FROM RefreshToken rt
            WHERE rt.user.id = :userId AND rt.user.emailVerified = true
              AND rt.sessionId = :sessionId AND rt.revoked = false AND rt.expiresAt > :now
            """)
    boolean isSessionActive(@Param("userId") UUID userId, @Param("sessionId") UUID sessionId,
                            @Param("now") Instant now);

    @Modifying
    @Query("""
            UPDATE RefreshToken rt SET rt.revoked = true
            WHERE rt.user.id = :userId AND rt.sessionId = :sessionId AND rt.revoked = false
            """)
    void revokeSession(@Param("userId") UUID userId, @Param("sessionId") UUID sessionId);

    @Modifying
    @Query("""
            UPDATE RefreshToken rt
            SET rt.revoked = true, rt.rotatedAt = :now, rt.updatedAt = :now
            WHERE rt.id = :id AND rt.revoked = false AND rt.expiresAt > :now
            """)
    int consume(@Param("id") UUID id, @Param("now") Instant now);

    // Revoke all tokens for a user — called on logout and password change.
    // Using a bulk UPDATE is far more efficient than loading all tokens into memory.
    @Modifying
    @Query("UPDATE RefreshToken rt SET rt.revoked = true WHERE rt.user.id = :userId AND rt.revoked = false")
    void revokeAllByUserId(@Param("userId") UUID userId);

    // Nightly cleanup job target — deletes expired rows to prevent table bloat.
    @Modifying
    @Query("DELETE FROM RefreshToken rt WHERE rt.expiresAt < :now")
    void deleteAllExpiredBefore(@Param("now") Instant now);
}
