ALTER TABLE attachments ADD COLUMN size_bytes BIGINT CHECK (size_bytes >= 0);
