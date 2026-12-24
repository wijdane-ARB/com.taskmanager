package com.taskmanager.core.repository;

import com.taskmanager.core.entity.SignupAttempt;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface SignupAttemptRepository extends JpaRepository<SignupAttempt, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<SignupAttempt> findByIdAndEmail(UUID id, String email);

    @Modifying
    @Query("""
            UPDATE SignupAttempt s SET s.failedAttempts = s.failedAttempts + 1
            WHERE s.id = :id AND s.failedAttempts < 5
            """)
    int incrementFailedAttempts(@Param("id") UUID id);

    @Modifying
    @Query("DELETE FROM SignupAttempt s WHERE s.expiresAt <= :now")
    void deleteExpired(@Param("now") Instant now);
}
