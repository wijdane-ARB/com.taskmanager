# Pebble Obsidian integrated handoff

## What is included

The approved Obsidian design (dark default; light preference saved locally), including the final corrected project-tree branches, is integrated into the actual V2 React/TypeScript client. No prototype demo data or prototype DOM script was copied into the production bundle. The production client loads authorized workspaces, invitations, members, projects, tasks and enterprise aggregates using the existing bearer-token API.

- Four Kanban lanes: PENDING, IN_PROGRESS, IN_REVIEW, COMPLETED. Legacy REOPENED appears in To do; CANCELLED is excluded. The server implements reopen history, timestamps and version checks.
- Drag-and-drop or the accessible Move control. Status changes use PATCH with the current version; authoritative responses are used and a 409 refreshes the board rather than overwriting another user's work.
- Task creation and details/edit drawer, priority filtering, title/description/assignee search, list, deadline schedule and project/page insights.
- Workspace switching and creation, project creation, invitation acceptance/decline, owner-only invitations and member removal, enterprise owner-only aggregate reporting. Access errors clear scoped data; the client does not grant permissions.
- Read-only latest message history and caller-scoped Today/Overdue lists. Today's requests supply the browser time zone.
- User settings persist only the theme; access/refresh tokens remain in memory. The existing logout endpoint is retained.

## What is intentionally not included

No task category is invented: the backend has priority but no category field. Recurrence settings are preserved when editing existing tasks; new tasks use the existing non-recurring creation path. The current API cannot clear an existing due date. New tasks begin in To do; other states are selected by a subsequent move. The board, search, filters and insights are paginated (20 server records per page); progress is explicitly page-scoped when there are multiple pages. Messages display authorized history, not live chat sending. Real-time event subscriptions, recurrence configuration, attachments, calendar/GitHub/AI integrations and individual employee scoring are not added in this milestone.

## Preview the design without starting the backend

On Windows, extract this ZIP to a new folder (for example D:\Pebble-Obsidian-Integrated). Open PowerShell in the extracted directory:

```powershell
cd frontend
npm ci
npm run build
npm test
cd ..
python Preview-UI.py
```

Open http://127.0.0.1:13181. The banner identifies the fictional preview. Sign in with `demo@example.test` / `preview-only`. Changes are in-memory, discarded when the server exits. Never enter real credentials into that preview. Ctrl+C stops it.

## Real application review on Bimo's Windows machine

**Do not overwrite the existing live checkout or its private .env.review.** This archive is a sanitized derivative of the V2 baseline. Bimo should create a dedicated local feature branch from his current verified checkout, review the diff and copy the changed frontend files, frontend CI, preview helper and docs. Preserve the original local backend, private environment and existing database volumes. No Git push has been made.

For an isolated combined review, use the existing Start-Review.ps1 with Docker Desktop in Linux mode and a disposable database, choosing a distinct Compose project/volumes if needed. See the root README and existing Compose documentation. Do not apply migrations to a real database without a verified backup.

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-Review.ps1
```

Open http://localhost:13080 and the local verification inbox at http://localhost:18025. Use fictional accounts, not actual production data. Verify login, registration, four lane moves including direct reopen, task edits, stale-version conflict, workspace access, owner metrics, invites and sign-out against the running Spring Boot backend. Keep any test account credentials private.

## Verification evidence

- Input V2 archive: all supplied SHA256 manifest entries matched. Java backend including V34 and backend test sources is unchanged from that archive.
- Bimo reported 84/84 backend tests passed (52 non-Docker and 32 PostgreSQL/Redis integration tests); V1–V34 applied to disposable PostgreSQL databases. See KANBAN_VERIFICATION.md. These results are inherited evidence, not a new backend test run.
- Node 24 TypeScript check and production Vite build passed. 10 frontend unit tests cover bearer/no-cache behavior, 401, logout, V34 status mapping and transitions, cancelled exclusion, priority/search, overdue Review, versioned PATCH conflict and time zone.
- Headless Chromium browser smoke test against **fictional Preview-UI.py** passed: sign-in/out; all four lanes; dark/light switch and persistence; corrected connector CSS; keyboard-compatible Move control and native drag/drop with exact status/version; simulated 409 rollback/refresh; create/edit/assign task; search/filter; list/schedule/insights; messages history, team UI, workspace switch and enterprise metrics; mobile 390px without horizontal overflow. Desktop and mobile screenshots were inspected for layout.
- Windows live integration completed: 13 real API and 8 browser checks passed on the isolated five-container review stack. See [live verification](PEBBLE_LIVE_VERIFICATION.md). No production deployment is claimed.

To repeat the optional browser smoke test, start a fresh Preview-UI.py process, then in another terminal run `python -m pip install playwright`, `python -m playwright install chromium`, and `python frontend/test/browser_smoke.py`. The script targets only 127.0.0.1:13181. Optional environment variable PEBBLE_CHROMIUM_PATH selects an installed Chromium executable, PEBBLE_QA_SCREENSHOTS saves screenshots to a directory. Restart the preview before each run, since it uses fixed fictional fixtures.
