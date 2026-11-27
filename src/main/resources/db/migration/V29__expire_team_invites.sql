ALTER TABLE team_invites ADD COLUMN expires_at TIMESTAMPTZ;
UPDATE team_invites SET expires_at = created_at + INTERVAL '7 days';
ALTER TABLE team_invites ALTER COLUMN expires_at SET NOT NULL;

UPDATE team_invites SET status = 'EXPIRED'
WHERE status = 'PENDING' AND expires_at <= CURRENT_TIMESTAMP;

WITH duplicates AS (
    SELECT id, row_number() OVER (
        PARTITION BY team_id, lower(invited_email) ORDER BY created_at DESC, id DESC
    ) AS priority
    FROM team_invites WHERE status = 'PENDING'
)
UPDATE team_invites SET status = 'EXPIRED' WHERE id IN (SELECT id FROM duplicates WHERE priority > 1);

CREATE UNIQUE INDEX idx_team_invites_one_pending
    ON team_invites (team_id, lower(invited_email)) WHERE status = 'PENDING';
