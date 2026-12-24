package com.taskmanager.core.repository;

import com.taskmanager.core.entity.Team;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.lang.NonNull;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Repository
public interface TeamRepository extends JpaRepository<Team, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select t from Team t where t.id = :id")
    Optional<Team> findByIdForUpdate(@Param("id") UUID id);

    @Override
    @NonNull
    @EntityGraph(attributePaths = {"owner"})
    Optional<Team> findById(@NonNull UUID id);

    @Override
    @NonNull
    @EntityGraph(attributePaths = {"owner"})
    List<Team> findAllById(@NonNull Iterable<UUID> ids);
}
