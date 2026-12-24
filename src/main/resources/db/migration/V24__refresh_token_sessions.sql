ALTER TABLE refresh_tokens ADD COLUMN session_id UUID;
ALTER TABLE refresh_tokens ADD COLUMN rotated_at TIMESTAMP WITH TIME ZONE;

UPDATE refresh_tokens SET session_id = id;
ALTER TABLE refresh_tokens ALTER COLUMN session_id SET NOT NULL;

CREATE UNIQUE INDEX idx_refresh_tokens_active_session
    ON refresh_tokens(session_id) WHERE revoked = FALSE;
