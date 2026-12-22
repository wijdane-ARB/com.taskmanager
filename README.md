# Task Manager review - first milestone

This is a separate local review branch from the newer Windows backend, not the older public GitHub main. See [product and security roadmap](docs/PRODUCT_SECURITY_ROADMAP.md). The previous Flutter project is not modified, deleted or used by this client.

## Run the standalone review on Windows

Open PowerShell in the review checkout and start Docker Desktop in Linux mode.
Then run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-Review.ps1
```

Open http://localhost:13080 for the new web client and http://localhost:18025 for the fictional verification email inbox. Bindings are local only; PostgreSQL and Redis have no published ports. The Compose project uses distinct named volumes. The script generates random secrets once and preserves the ignored .env.review file for repeat starts. Keep it private. Do not delete existing volumes or run against a real database. Login, registration verification, team/project/task creation, assigning team members and task completion/reopen are implemented in the new client, but not yet tested against a running review backend.

```powershell
docker compose --env-file .env.review -f compose.review.yml ps
docker compose --env-file .env.review -f compose.review.yml logs app
docker compose --env-file .env.review -f compose.review.yml stop
```

No real emails will be sent in this demo; use fictional addresses at example.test. The local SMTP configuration, browser flow, migration sequence, Docker image build and networking still need a live integration test. The manifest is present, but PWA installation and device/browser behavior are not verified. No private API data is intentionally cached.

## Verification

- Java 21 targeted offline test command: 39 tests passed, including the two new regression tests; no failures/errors/skips. Complete disposable PostgreSQL and Redis integration suite not rerun in this review.
- New frontend dependency resolution and lockfile; TypeScript check and Vite build pass; three fictional HTTP client tests pass.
- Compose config validation passed; Docker engine was not running at the time of review.
- No production deployment or push. GitHub App/IDE integrations, calendar OAuth, reminder delivery, manager role model, project chat UI and AI assistant remain roadmap items, not implemented features of the new client.

For development, the Vite proxy expects an independently configured local backend at port 8082. Use the isolated Compose path for the combined review instead. Run backend integration tests only with the disposable infrastructure supplied by the test suite, and never with a real database.
