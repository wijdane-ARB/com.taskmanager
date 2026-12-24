package com.taskmanager.core.repository;

import com.taskmanager.core.entity.Attachment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface AttachmentRepository extends JpaRepository<Attachment, UUID> {
    List<Attachment> findByTaskIdOrderByUploadedAtAsc(UUID taskId);
    @Query("select coalesce(sum(a.sizeBytes), 0) from Attachment a where a.task.project.team.id = :teamId")
    long usedBytes(@Param("teamId") UUID teamId);

    @Query("select a from Attachment a where a.task.project.team.id = :teamId and a.sizeBytes is null")
    List<Attachment> unmeasured(@Param("teamId") UUID teamId);
}