CREATE TABLE storage_deletions (
    storage_ref VARCHAR(500) PRIMARY KEY,
    attempts INTEGER NOT NULL DEFAULT 0,
    next_attempt_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX idx_storage_deletions_due ON storage_deletions(next_attempt_at);
