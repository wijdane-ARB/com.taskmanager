# Pebble — Obsidian integrated review

This archive integrates the approved dark/light Obsidian React client with the verified V2 Spring Boot four-column Kanban API. It is based on Bimo's newer Windows review checkout, not the older public GitHub main. The prior Flutter project is not modified or used. See [integration guide](docs/OBSIDIAN_INTEGRATION.md) for launch instructions, scope, tests and remaining limitations; [Kanban API](docs/KANBAN_WORKFLOW.md) for V34 semantics; and [product/security roadmap](docs/PRODUCT_SECURITY_ROADMAP.md).

## Preview without Docker

```powershell
cd frontend
npm ci
npm run build
npm test
cd ..
python Preview-UI.py
```

Open http://127.0.0.1:13181 and use the fictional preview account shown in the banner. No actual backend or user data is involved.

## Run isolated full review on Windows

Start Docker Desktop in Linux mode, then open PowerShell in the review checkout and run:

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\Start-Review.ps1
```

Open http://localhost:13080 for the application and http://localhost:18025 for the fictional verification email inbox. Bindings are local only; PostgreSQL and Redis have no published ports. Compose uses named volumes. The script generates random secrets once and preserves the ignored .env.review file for repeat starts. Keep it private. For a separate review, choose a distinct Compose project/volumes. Do not delete existing volumes or run against a real database. No real emails are intended; use fictional example.test addresses.

```powershell
docker compose --env-file .env.review -f compose.review.yml ps
docker compose --env-file .env.review -f compose.review.yml logs app
docker compose --env-file .env.review -f compose.review.yml stop
```

The browser client is integrated against the documented API and tested via fictional preview; the combined live-backend browser test has passed (see [live verification](docs/PEBBLE_LIVE_VERIFICATION.md)). PWA installation and all real device/browser combinations are not verified. No private API data is intentionally cached. For development, Vite proxies to an independently configured backend at 127.0.0.1:8082. Run backend integration tests only against disposable test infrastructure.

No Git push or production deployment has been performed.
