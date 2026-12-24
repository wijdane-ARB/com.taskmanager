CREATE TABLE signup_attempts (
    id UUID PRIMARY KEY,
    email VARCHAR(255) NOT NULL,
    display_name VARCHAR(100) NOT NULL,
    password_hash VARCHAR(60) NOT NULL,
    code_hash VARCHAR(64) NOT NULL,
    code_expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP WITH TIME ZONE NOT NULL,
    failed_attempts INTEGER NOT NULL DEFAULT 0
);

CREATE INDEX idx_signup_attempts_expires_at ON signup_attempts(expires_at);

UPDATE verification_codes SET used = TRUE
WHERE type = 'EMAIL_VERIFICATION' AND used = FALSE;
