package com.taskmanager.core.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.UUID;

@Service
public class StorageDeletionQueue {
    private static final Logger log = LoggerFactory.getLogger(StorageDeletionQueue.class);
    private final JdbcTemplate jdbc;
    private final StorageService storage;

    StorageDeletionQueue(JdbcTemplate jdbc, StorageService storage) {
        this.jdbc = jdbc;
        this.storage = storage;
    }

    @Transactional
    public void enqueueAttachment(String reference) {
        jdbc.update("INSERT INTO storage_deletions (storage_ref) VALUES (?) ON CONFLICT DO NOTHING", reference);
    }

    @Transactional
    public void enqueueProject(UUID projectId) {
        enqueueScope("t.project_id", projectId);
    }

    @Transactional
    public void enqueueTeam(UUID teamId) {
        enqueueScope("p.team_id", teamId);
    }

    private void enqueueScope(String column, UUID id) {
        jdbc.update("""
                INSERT INTO storage_deletions (storage_ref)
                SELECT DISTINCT a.file_url FROM attachments a
                JOIN tasks t ON t.id = a.task_id
                JOIN projects p ON p.id = t.project_id
                WHERE %s = ?
                ON CONFLICT DO NOTHING
                """.formatted(column), id);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void enqueueAfterRollback(String reference) {
        enqueueAttachment(reference);
    }

    @Transactional
    public void processBatch() {
        var pending = jdbc.query("""
                SELECT storage_ref, attempts FROM storage_deletions
                WHERE next_attempt_at <= CURRENT_TIMESTAMP
                ORDER BY next_attempt_at, storage_ref LIMIT 20 FOR UPDATE SKIP LOCKED
                """, (row, index) -> new Pending(row.getString(1), row.getInt(2)));
        for (Pending file : pending) {
            try {
                storage.delete(file.reference());
            } catch (RuntimeException e) {
                int delay = Math.min(3600, 15 << Math.min(file.attempts(), 8));
                jdbc.update("""
                        UPDATE storage_deletions SET attempts = attempts + 1, next_attempt_at = ?
                        WHERE storage_ref = ?
                        """, Timestamp.from(Instant.now().plusSeconds(delay)), file.reference());
                log.warn("External attachment cleanup was rescheduled (attempt {})", file.attempts() + 1);
                continue;
            }
            jdbc.update("DELETE FROM storage_deletions WHERE storage_ref = ?", file.reference());
        }
    }

    private record Pending(String reference, int attempts) {}
}
