ALTER TABLE tasks ADD COLUMN recurrence_sequence BIGINT;
ALTER TABLE tasks ADD COLUMN recurrence_anchor_day INTEGER;

WITH series AS (
    SELECT id,
           ROW_NUMBER() OVER (PARTITION BY recurrence_group_id ORDER BY created_at, id) - 1 AS sequence,
           FIRST_VALUE(due_date) OVER (PARTITION BY recurrence_group_id ORDER BY created_at, id) AS anchor
    FROM tasks
    WHERE recurrence_group_id IS NOT NULL
)
UPDATE tasks AS task
SET recurrence_sequence = series.sequence,
    recurrence_anchor_day = EXTRACT(DAY FROM series.anchor AT TIME ZONE 'UTC')
FROM series
WHERE task.id = series.id;

CREATE UNIQUE INDEX idx_tasks_live_recurrence_occurrence
    ON tasks(recurrence_group_id, recurrence_sequence)
    WHERE status <> 'CANCELLED' AND recurrence_group_id IS NOT NULL;
