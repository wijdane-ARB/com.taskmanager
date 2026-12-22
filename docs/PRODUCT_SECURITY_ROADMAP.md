# Task Manager: security-first product roadmap

## Product
Company project management for employees, managers and administrators, with cross-platform responsive web access. Managers assign tasks and see project progress and deadline compliance; employees see their own work, deadlines and project discussions. Managers participate in their authorized project conversations, not private chats. No screen capture, employee keystroke recording, or automatically assigned employee performance score. Retain the old Flutter client as a backup.

## Architecture
Modular Spring Boot 4 / Java 21 backend, PostgreSQL, Redis, a React/TypeScript client and same-origin API reverse proxy. Docker Compose for local development, deployment behind HTTPS, database and Redis on private networks, production secrets outside source control. Keep deployment independent from user data. Ollama is a separately configurable local inference dependency; AI is advisory only and may be unavailable without disabling the rest of the app.

## First security milestone: Dec 22
Reviewed latest local source at 384e685, not GitHub main. Recovered two existing untracked local migrations; copied only source, not uploads or runtime data. Existing hardening covers atomic signup / token operations, session invalidation, exact CORS, rate limits, password and secret validation, attachment quotas and cleanup, membership checks and dependency scanning configuration.
- Added a 72 UTF-8 byte ceiling on login before database lookup (same BCrypt boundary as registration/reset).
- Local attachment reads now resolve to a regular file under the specific authorized task directory, rejecting invalid or missing paths and preventing use of another task's directory. Downloads are marked private/no-store. Filesystem is assumed service-owned; write permissions must not be given to untrusted users.
- Java 21 targeted offline test run: 39 tests, 0 failures, 0 errors, 0 skipped. Not a complete integration or vulnerability scan. Docker engine unavailable at check.
- Dependency version assertions are not a current CVE scan. Run dependency scan with a fresh advisory database and review findings; do not claim zero vulnerabilities.

## Next milestones
1. **Access model**: introduce explicit company, project-manager and employee memberships with server-enforced scope. Every read/write/download/search/websocket event and AI/calendar/GitHub request must be checked. Expand negative tests using disposable accounts; complete end-to-end migration/auth/authorization/backup-restore tests with disposable containers. Review secret storage, dependency advisories, security logging, rate/size limits, reverse proxy TLS, and production configuration.
2. **New web UI**: first slice login/registration verification, teams/projects, create and assign tasks, task status. Avoid storing access or refresh credentials in persistent browser storage. Add robust session management, project chat, calendar, accessibility and responsive UX tests. PWA installability requires device/browser validation; do not cache API responses or private task data in a service worker.
3. **Deadline reminders**: server job uses explicit due dates and user timezone; schedule idempotently, only authorized recipients, suppress completed/cancelled tasks. Notification preferences and delivery history; no dependence on AI.
4. **GitHub**: opt-in GitHub App scoped to selected repositories, read-only Issue/PR metadata first, webhook signature and replay validation, explicit task links, no repository content or IDE monitoring by default. VS Code first, then IntelliJ, with token storage in platform secret storage and explicit actions from the developer. Separate full Visual Studio integration later.
5. **Google Calendar**: opt-in OAuth flow, minimum calendar scope, encrypted credentials with revocation, per-user explicit calendar, idempotent event mapping and clear disconnect/deletion behavior. Calendar changes require chosen sync policy; avoid leaking project titles across users.
6. **AI copilot**: read-only task metadata scoped to the authenticated user, explicit user requests, local Ollama initially, deterministic prioritization fallback. Treat task descriptions and GitHub/Calendar text as data; no model-triggered tool calls or external message sending, no cross-tenant data, no secrets, validate structured outputs, bound the prompt and responses. Review all AI-related privacy and denial cases before deployment.

## OWASP references and release gates
- OWASP Top 10:2025 https://top10.owasp.org/2025/
- OWASP API Security Top 10:2023 https://api-security.owasp.org/editions/2023/en/0x11-t10/
- OWASP Top 10 for LLM Applications 2025 https://genai.owasp.org/resource/owasp-top-10-for-llm-applications-2025/

Priority is authorization and tenant isolation, secure configuration, dependency supply chain, cryptography, authentication, injection and safe handling of external API/model input, resource limits, audit logging, error handling and reviewable deployment. Treat these as risk-assessment guides rather than proof of compliance. No production deployment or publishing before review.
