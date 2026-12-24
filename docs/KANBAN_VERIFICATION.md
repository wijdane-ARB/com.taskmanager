# Kanban V34 verification — 24 December 2026

Java 21.0.9; Maven 3.9.16; Spring Boot 4.0.10; PostgreSQL 15.20; Redis 7; Docker Desktop engine 29.9.3. All 84 backend tests passed across two runs on the same code and test fixtures: 52 non-Docker and 32 Docker-backed. No failed assertions or skipped tests in the final per-class results. The initial full run had eight Docker initialization errors (default named pipe/API compatibility); the retry of all eight affected classes passed. No Docker daemon settings were changed. Flyway applied all 34 migrations on each of eight disposable PostgreSQL databases. The separate H2 migration regression verifies historical rows and versions survive V34, and rejects unknown statuses. The authenticated HTTP integration verified direct movement from Done to In Review and stale-version rejection against PostgreSQL. No real user data or existing database was used.

| Test class | Passed |
|---|---:|
| `ApplicationTests` | 1 |
| `ChatReadIntegrationTest` | 1 |
| `IntegrationTests` | 6 |
| `KanbanMigrationTest` | 1 |
| `ProjectLimitIntegrationTest` | 1 |
| `SignupAttemptIntegrationTest` | 13 |
| `StorageConsistencyIntegrationTest` | 2 |
| `TaskUpdateTest` | 10 |
| `TeamInviteIntegrationTest` | 2 |
| `TeamWebSocketAccessTest` | 6 |
| `WorkspaceEditionTest` | 2 |
| `CorsOriginsTest` | 8 |
| `ProdSecurityValidatorTest` | 3 |
| `AttachmentLocalFileTest` | 1 |
| `DependencyVersionsTest` | 1 |
| `JwtSecretConfigurationTest` | 9 |
| `RateLimitFilterTest` | 11 |
| `AuthServiceImplTest` | 2 |
| `EmailServiceImplTest` | 3 |
| `ProjectServiceImplTest` | 1 |

## Reproduce

On a Windows development machine with the same Docker Desktop Linux engine and the existing Maven dependencies cached:

```powershell
$env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
$env:DOCKER_HOST = 'npipe:////./pipe/dockerDesktopLinuxEngine'
.\mvnw.cmd -o '-DforkCount=1' '-DargLine=-Xmx1024m -Dapi.version=1.40' test
```

On other Docker environments use the appropriate engine endpoint and supported API version. Tests use disposable PostgreSQL/Redis services and fictional fixtures. Do not point them at your production database. The existing UI source was not changed or re-tested in this backend milestone. Production deployment, an actual upgrade of a real database, and end-to-end Obsidian frontend integration are not claimed. See KANBAN_WORKFLOW.md for the API and migration contract.
