package com.taskmanager.core.repository;

import com.taskmanager.core.entity.TeamInvite;
import com.taskmanager.core.enums.InviteStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TeamInviteRepository extends JpaRepository<TeamInvite, UUID> {

    @EntityGraph(attributePaths = {"team", "invitedBy"})
    List<TeamInvite> findByInvitedEmailIgnoreCaseAndStatusAndExpiresAtAfter(String invitedEmail, InviteStatus status, Instant now);

    @EntityGraph(attributePaths = {"team", "invitedBy"})
    Optional<TeamInvite> findByTeamIdAndInvitedEmailIgnoreCaseAndStatus(
            UUID teamId, String invitedEmail, InviteStatus status);
    @Query("SELECT i.team.id FROM TeamInvite i WHERE i.id = :id")
    Optional<UUID> findTeamId(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT i FROM TeamInvite i WHERE i.id = :id")
    Optional<TeamInvite> findByIdForUpdate(@Param("id") UUID id);

    @Modifying
    @Query("""
        UPDATE TeamInvite i SET i.status = com.taskmanager.core.enums.InviteStatus.EXPIRED
        WHERE i.team.id = :teamId AND lower(i.invitedEmail) = :email
          AND i.status = com.taskmanager.core.enums.InviteStatus.PENDING AND i.expiresAt <= :now
        """)
    void expirePending(@Param("teamId") UUID teamId, @Param("email") String email, @Param("now") Instant now);
}
