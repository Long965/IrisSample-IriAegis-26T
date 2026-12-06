# P5 audit coverage reconciliation — 2026-12-05

Bounded reconciliation of the approved audit requirement, not a new Phase 0. Feature classifications below are distinct from verification verdicts. P5 acceptance remains open.

| Operation | Current source and boundary | Classification / remaining |
|---|---|---|
| Server-accepted synchronized CRUD | `backend/server/app/repositories/sync_repository.py`: `_record_sync_audit`, committed CREATE/UPDATE/DELETE with actor, request, table and target; skipped changes do not become committed events | EXISTING; server acceptance does not reconstruct every earlier offline edit |
| Student provision/reset/contact | Student account routes and existing isolated student-audit evidence in ledger | EXISTING; no credential payload in audit |
| Session lifecycle, Face result, correction | Session audit and linked correction/history records | EXISTING; Face client trust is approved, not real Iris verification |
| Server CSV import | `backend/server/app/tasks.py`, row changes and request-correlated summary | EXISTING; not evidence that an Android document was saved |
| Server session/teacher CSV preparation | Report routes and export audit tests in ledger | EXISTING; preparation is separate from file delivery |
| Backup/restore/import/export/delete on device | `LocalOperationAudit`, backup helpers/transfers and existing focused evidence | EXISTING; private device-local evidence, not server verified |
| Actual session/teacher CSV file delivery | `SessionReportDocumentTransfer`, repository authorization, target metadata and audit schema v2 | IMPROVE implemented;69 focused headless cases passed, including10 delivery/migration cases; assemble/lint completed, BUILD SUCCESSFUL log with wrapper exit1 discrepancy retained |
| Legacy attendance CSV file delivery | `LegacyAttendanceCsvTransfer`, actual SAF writer and temporary attachment writer use guarded transfer and typed audit with captured identity/actor/subject | IMPROVE implemented;38 focused headless cases PASS, assemble/lint completed,0 errors/659 warnings. BUILD SUCCESSFUL2m13s with wrapper exit1 discrepancy retained; attachment event proves preparation only |
| Student roster/template CSV delivery | Actual writers use `CsvDocumentTransfer`, captured identity/actor/target and write/close authorization guards | IMPROVE implemented;39 focused headless cases passed, build/lint log successful with wrapper exit1 discrepancy retained |
| Offline CRUD operation history | `TransactionalOperationAudit` records student Room create/update/enroll, SQLite disable/unenroll, AttendanceRecorder, admin/subject mutations and student/admin Face changes on their mutation connection/transaction | IMPROVE implemented writers; SQLite48, callback/profile101, admin63, subject deletion86 and Face/profile/audit75 focused headless cases passed in separate bounded runs (overlap possible; do not add counts as unique coverage). Named p5-*-mutation-audit and p5-subject-deletion-audit artifacts preserve XML/log/lint evidence. Build/lint logs completed; wrapper exit1 discrepancy retained. Restricted mutation reader/viewer implementation is under verification, NOT yet accepted; outbox is not immutable history |
| Real Iris operations | No verified SDK/hardware integration | BLOCKED; cannot substitute Face events |

Device-local audit stores metadata only. Do not store document URIs/paths, CSV contents, passwords, tokens or biometric vectors. STARTED without a terminal event is an unknown outcome. Current local viewer is restricted to Super Admin and the current account/server namespace; it is not an organization-wide server audit viewer.

Update: restricted mutation reader/viewer verification completed. Preserved `p5-mutation-viewer-TEST-*.xml` covers 36 focused headless cases with zero failures/errors (10 local viewer,18 transactional audit,8 server audit viewer). Build/lint completed in the successful Gradle log; wrapper exit1 discrepancy remains recorded. This supersedes the pending-viewer wording in the table above.

Next: use `p5-acceptance-reconciliation.md` for the remaining gate boundaries and continue independent P6 work. PostgreSQL runtime and device acceptance remain NOT RUN. Mutation history is committed metadata inside the restorable business database; private transfer history has a separate storage/restore boundary. Neither is server-verified evidence or proof of failed attempts.
