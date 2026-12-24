# Collaboration and Enterprise editions — first review milestone

Two workspace types, one account and shared API. Existing teams migrate to COLLABORATION via V33; no membership grants or personal data transfers. ENTERPRISE is a feature edition, not a global role or billing entitlement.

- Collaboration: workspace creation/switching, invitations and acceptance/decline, owner member removal, shared project and paged task board, assignment, completion and reopening.
- Enterprise: same workspace functions plus owner-only, server-filtered counts of active, completed, overdue and completed-on-time tasks; counts are scoped to the requested team. Current persisted deadlines are used, not historical deadline snapshots or employee productivity scores. No broader permission is granted.
- On switching workspaces or projects, React remounts the corresponding area and ignores stale reads. API membership is the authority, not the edition or UI selection.
- Deferred: dedicated enterprise manager/employee/guest roles beyond current owner/member, departments, project-level restricted membership, assignment authorization, chat UI, notifications, Calendar/GitHub/IDE/AI, enterprise workflow/audit policy and licensing. Do not use real company data until the security review is complete.

## Verified on December 24, 2026
- Windows, Java 21, Maven offline: 6 tests passed across WorkspaceEditionTest (2), AuthServiceImplTest, ProjectServiceImplTest and AttachmentLocalFileTest. Fictional H2 service integration: invite, accept, create, assign, peer completion, member removal, separate workspace access; enterprise overview counts and owner/edition/membership rejection.
- React production build passed. Existing 3 Node API tests passed.
- No production database, email, remote repository or external integration touched. Test email service mocked. V33 migration requires PostgreSQL Flyway verification. H2 create-drop is not a Flyway migration test or live browser/Docker proof.
- Docker engine 29.9.3 active but numerous other project containers running; only 3.70 GiB host memory free, about 19.98 GiB D: free. Deferred building/launching a new stack to avoid interfering with existing services.
- When resources allow, run Start-Review.ps1 from this separate checkout; verify http://localhost:13080 and fictional mailboxes via Mailpit. Exercise both editions and verify two accounts, withdrawal of membership, workspace switches and cross-workspace task/attachment denials. Review PostgreSQL migrations and authorization coverage before production.

