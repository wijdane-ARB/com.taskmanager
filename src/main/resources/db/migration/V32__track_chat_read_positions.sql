CREATE SEQUENCE chat_message_position_seq;
ALTER TABLE chat_messages ADD COLUMN channel_position BIGINT;

WITH ordered AS (
    SELECT id, row_number() OVER (ORDER BY timestamp, id) AS position FROM chat_messages
)
UPDATE chat_messages m SET channel_position = o.position FROM ordered o WHERE m.id = o.id;

SELECT setval('chat_message_position_seq', COALESCE(max(channel_position), 1), count(*) > 0)
FROM chat_messages;

ALTER TABLE chat_messages ALTER COLUMN channel_position SET NOT NULL;
CREATE UNIQUE INDEX idx_chat_channel_position ON chat_messages(team_id, channel_position);

CREATE FUNCTION assign_chat_message_position() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    -- Allocate positions while holding the team row lock so visibility follows position order.
    PERFORM 1 FROM teams WHERE id = NEW.team_id FOR NO KEY UPDATE;
    NEW.channel_position := nextval('chat_message_position_seq');
    RETURN NEW;
END;
$$;
CREATE TRIGGER set_chat_message_position BEFORE INSERT ON chat_messages
    FOR EACH ROW EXECUTE FUNCTION assign_chat_message_position();

CREATE TABLE chat_read_positions (
    team_id UUID NOT NULL,
    user_id UUID NOT NULL,
    last_position BIGINT NOT NULL,
    PRIMARY KEY (team_id, user_id),
    FOREIGN KEY (team_id, user_id) REFERENCES team_members(team_id, user_id) ON DELETE CASCADE
);
