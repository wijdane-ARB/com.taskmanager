package com.taskmanager.core.enums;

/**
 * REOPENED is a critical status for the RL model — it signals that
 * a task was marked complete prematurely and correlates with poor
 * time estimation. The reopenedCount field on Task tracks frequency.
 */
public enum TaskStatus {
    PENDING,
    IN_PROGRESS,
    IN_REVIEW,
    COMPLETED,
    REOPENED,
    CANCELLED;

    /** Active includes historic REOPENED tasks and review work. */
    public static final java.util.List<TaskStatus> ACTIVE = java.util.List.of(
            PENDING, IN_PROGRESS, IN_REVIEW, REOPENED);

    @com.fasterxml.jackson.annotation.JsonCreator
    public static TaskStatus fromJson(String value) {
        return TaskStatus.valueOf(value);
    }
}