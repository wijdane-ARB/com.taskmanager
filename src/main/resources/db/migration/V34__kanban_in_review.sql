-- Status is stored as VARCHAR(20); no enum rewrite or row updates are needed.
-- Keep every historical value valid, including REOPENED and CANCELLED.
-- Validate existing rows without rewriting them. Unknown legacy values fail safely.
ALTER TABLE tasks ADD CONSTRAINT ck_tasks_status
    CHECK (status IN ('PENDING','IN_PROGRESS','IN_REVIEW','COMPLETED','REOPENED','CANCELLED'));
