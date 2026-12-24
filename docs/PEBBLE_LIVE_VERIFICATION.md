# Pebble Obsidian live verification — 24 December 2026

**Outcome: PASS on the local isolated review stack.** The approved integrated archive was checked against the V2 baseline (all 235 SHA256 manifest entries matched). Its SHA-256: `f54d334b90b5ad05ed1706bfcd31e38a450cc49a150476a16e8a483b57c1a699`. 17 reviewed files were copied on the dedicated `review/pebble-obsidian-integration` branch. No Java source, Java tests, migrations, Maven files, credentials or existing data were replaced. V2 backend commit `0ec373c` remains in history. No remote push or production deployment.

## Build and runtime

- Local Node/TypeScript/Vite production build and all 10 frontend unit tests passed. The standard multi-stage Docker build began downloading the build dependencies; because the fresh Maven cache was slow, it was cancelled before starting containers. The same source was packaged with Java 21 and cached offline Maven (`mvn -o -DskipTests package`). JAR SHA-256: `31b54d90a4c22935c83a67d4018674612c7ab2e7f9ff6ef09d9de3808a56ce88`. The local built frontend and JAR were copied into the exact reviewed runtime stages, with network-disabled runtime builds using the resolved Eclipse Temurin 21 JRE Alpine and nginx 1.28 Alpine base-image digests. Thus the running images are real Docker images built from the verified local source artifacts; the clean, from-scratch multi-stage build has not been verified to completion.
- The five services `web`, `app`, `postgres`, `redis`, and `mailpit` are running in `pebble-obsidian-review`. New named review database and upload volumes are separate from other projects. All 34 Flyway migrations applied on the new database; real PostgreSQL reports V34 success.
- Docker Desktop did not publish ports when its only network was marked internal. The review Compose file now attaches **only** web and Mailpit to a separate edge network while keeping the backend, PostgreSQL and Redis internal-only. Host bindings are exclusively `127.0.0.1:13080` and `127.0.0.1:18025`. No backend/database/Redis host ports or real SMTP sends. No unrelated containers were stopped.

## Verification

Inherited backend evidence: 84/84 tests passed on V2 (52 non-Docker and 32 PostgreSQL/Redis), unchanged Java code. New live checks below executed on the Docker runtime through the nginx / Spring API; the browser was actual headless Microsoft Edge with a temporary isolated profile, not the fictional preview server.

### API (13/13)
- PASS: same-origin production HTML and CSP
- PASS: authentication required
- PASS: two accounts registered and verified via local Mailpit
- PASS: real password login
- PASS: collaboration and enterprise workspaces
- PASS: workspace invitation and acceptance
- PASS: cross-workspace read and write denied
- PASS: persisted review transition and actual stale-write conflict
- PASS: review filter, active/overdue counts and enterprise owner gate
- PASS: Done to Review records reopen and clears completion
- PASS: versioned task edit
- PASS: membership removal revokes access
- PASS: logout revokes refresh session

### Browser (8/8)
- PASS: real browser sign-in, workspace switch and four persisted lanes
- PASS: dark/light theme against real backend
- PASS: keyboard-compatible move persisted to Done
- PASS: native browser drag/drop from Done to Review
- PASS: live enterprise reports
- PASS: sign out, reload, theme-only localStorage
- PASS: status remains Review after real logout and new login
- PASS: 390px mobile layout without page overflow

At the end the database contained fictional tasks across all four statuses (2 pending, 1 in progress, 1 in review, 1 completed). The browser test covered native drag/drop, persistence after real logout/login, both desktop themes and 390px mobile layout. Screenshots were captured only from the fictional review data. No product-grade security certification or complete device compatibility is claimed. Chat sending, calendar/GitHub/IDE integration and AI copilot are not included in this milestone. The review stack is kept running for user exploration.

## Open or restart this exact review stack

- App: http://localhost:13080
- Local-only verification mailbox: http://localhost:18025

From the review checkout, reuse the existing private `.env.review` and images:

```powershell
docker compose --env-file .env.review -f compose.review.yml up --no-build --pull never -d
docker compose --env-file .env.review -f compose.review.yml ps
```

`docker compose --env-file .env.review -f compose.review.yml stop` stops only this project; volumes stay intact. For future source builds, use Start-Review.ps1 (standard build downloads may take time). Never expose the dev stack publicly, delete review volumes or run against real user data.

## Repeat the live checks (fictional data only)

The checked-in `frontend/test/live_api_smoke.py` and `live_browser_smoke.py` contain the executed test logic with an added explicit fixture consent and external output-directory guard for reuse. Python requests and websockets are required. Create an empty private folder **outside** the repository and set `PEBBLE_LIVE_QA=1` and `PEBBLE_QA_DIR` to that folder. Run `python frontend/test/live_api_smoke.py` first. It creates new fictional accounts/tasks and a private temporary demo login (never commit this file). For the browser check, start a fresh separate headless Edge profile on `127.0.0.1:19222` (not a personal Chrome or Edge profile), then run `python frontend/test/live_browser_smoke.py`; it closes that dedicated browser after a successful test. Output files and screenshots stay in the external QA directory. Do not run these tests while using a real account or production environment.
