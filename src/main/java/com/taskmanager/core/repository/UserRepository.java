package com.taskmanager.core.repository;

import com.taskmanager.core.entity.User;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface UserRepository extends JpaRepository<User, UUID> {

    Optional<User> findByEmail(String email);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findByGoogleSubject(String googleSubject);

    boolean existsByEmail(String email);

    boolean existsByIdAndAccessTokenVersionAndEmailVerifiedTrue(UUID id, long accessTokenVersion);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.email = :email")
    Optional<User> findByEmailForUpdate(@Param("email") String email);

    @Modifying
    @Query(value = """
            INSERT INTO users (id, email, display_name, password_hash, email_verified, created_at, updated_at)
            VALUES (:id, :email, :displayName, :passwordHash, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)
            ON CONFLICT (email) DO NOTHING
            """, nativeQuery = true)
    int insertVerifiedUser(@Param("id") UUID id, @Param("email") String email,
                           @Param("displayName") String displayName, @Param("passwordHash") String passwordHash);

    @Query("SELECT u.displayName FROM User u JOIN TeamMember tm ON tm.user.id = u.id WHERE u.id = :userId AND tm.team.id = :teamId")
    Optional<String> findDisplayNameIfTeamMember(@Param("userId") UUID userId, @Param("teamId") UUID teamId);
}