ALTER TABLE tasks
    ADD COLUMN recurrence_time_zone VARCHAR(80),
    ADD COLUMN recurrence_local_day INTEGER,
    ADD COLUMN recurrence_due_time TIME,
    ADD COLUMN recurrence_scheduled_time TIME;

UPDATE tasks SET recurrence_time_zone = 'UTC' WHERE is_recurring;
