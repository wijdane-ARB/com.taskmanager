# Four-column Kanban API

| Obsidian column | API status |
|---|---|
| To Do | `PENDING` (display legacy `REOPENED` here too) |
| In Progress | `IN_PROGRESS` |
| In Review | `IN_REVIEW` |
| Done | `COMPLETED` |

`CANCELLED` stays a soft-deleted state, not a board column. `REOPENED` remains available for old clients and existing tasks. All permitted team members retain the existing task-write policy; this change does not introduce manager approval or broaden access. Only the Enterprise owner may read the Enterprise overview.

Use `PATCH /api/v1/tasks/{taskId}` with the existing bearer token, JSON content type, and the current response version. Example body (fictional version):

```json
{"status":"IN_REVIEW","version":7}
```

Use the authoritative response `data.status` and `data.version` after every drop. Missing, negative or malformed versions/statuses return 400; stale versions return 409 (refresh before retrying); unauthenticated requests return 401; tasks outside the caller's workspace or cancelled tasks return 404. Persisted versions are also protected by the JPA `@Version` field. Status changes use the existing post-commit workspace-scoped event and activity history.

Active tasks may move between the four columns. When moving Done to any active column, the server atomically records the reopen, clears `completedAt`, preserves `actualStartTime`, and applies existing recurring-task cleanup. Direct `REOPENED` remains valid only from Done. Entering In Review without an earlier start records a start timestamp. A repeated same-status PATCH does not increment reopen counts or generate a new recurrence. The existing complete/reopen endpoints retain their original behavior.

`GET /api/v1/tasks?status=IN_REVIEW` is scoped by current membership. Review tasks count as active and overdue when applicable, not completed. Personal summary adds `inReviewTasks`; enterprise overview adds `inReview`; all preexisting fields remain. Review occurrences are included when cancelling a recurring series.

## Database migration

V34 adds a check constraint to the existing VARCHAR(20) status field. It accepts all historical statuses plus `IN_REVIEW`, changes no values or versions, and does not alter membership, authentication, task ownership, or other data. Back up the database before a real deployment; migrate normally via Flyway. There is no automatic rollback that discards new review assignments: a rollback must be planned after exporting or intentionally remapping review rows. No original database is touched by development tests.

## Frontend integration

The existing React source is preserved without redesign; the approved Obsidian handoff is a separate artifact. Wire its four columns to the API above before running the new workflow in the UI. The current three-column preview does not display `IN_REVIEW` and is not the new four-column client. `Preview-UI.py` remains a fictional local-only preview, never a deployment service.

## Verification

`mvn -o test` runs backend tests with Java 21, including disposable PostgreSQL/Redis integration tests (Docker required), H2 endpoint regressions, and migration checks. `TaskUpdateTest` checks persisted board moves, optimistic locking, invalid statuses, authentication, workspace isolation, recurrence and emitted events. `WorkspaceEditionTest` checks aggregate review counts and access boundaries; its H2 fixture mocks the unrelated chat read-position repository. `KanbanMigrationTest` applies the exact migration SQL to fictional historical rows and checks that they are preserved.
