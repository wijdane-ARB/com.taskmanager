-- No membership or permission changes to existing teams.
ALTER TABLE teams ADD COLUMN edition VARCHAR(20) NOT NULL DEFAULT 'COLLABORATION';
ALTER TABLE teams ADD CONSTRAINT ck_teams_edition CHECK (edition IN ('COLLABORATION','ENTERPRISE'));
