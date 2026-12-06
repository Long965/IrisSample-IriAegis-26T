# Current M2 headless/build verification ? 2026-12-04

No application source changed between these attempts; only task-local verification configuration and documentation changed. No device, emulator, real Iris, production database/account operation, process stop, commit or push.

| Attempt | Actual outcome | Evidence |
|---|---|---|
| Full52372 | Exit1,640 cases/318 failures, C: temporary storage exhausted; build/lint not reached | full-headless-m2-dec04.log; full-headless-m2-dec04-red-results/ |
| Full17321 | Exit1,640 cases/26 SQLite open failures under long D: temporary paths; build/lint not reached | full-headless-m2-disk-recovery.log; full-headless-m2-disk-recovery-results/ |
| Full77617, short D:/ia26tmp | Exit1/native JVM malloc failure,4m44s. XML624 entries includes synthetic Gradle executor failure and one skipped concrete case.622 concrete cases PASS; execution incomplete; build/lint not reached | full-headless-m2-short-temp.log; full-headless-m2-short-temp-results/ |
| Build/lint15464 | Exit0,16s. assembleDebug/lintDebug PASS,0 errors/652 warnings | m2-current-build-lint.log; m2-current-build-lint.xml |
| Focused58580 | Exit0,38s. SubjectListFilters + TeacherCsvImport:21/21 PASS,0 failures/errors/skips | m2-headless-interruption-recovery.log; m2-headless-interruption-recovery-results/ |

## Coverage reconciliation

Matched concrete classname/test-name pairs against the640-case complete XML inventory. The partial short-path run passed622 expected cases;18 were missing/skipped. Focused recovery passed21 cases, including all18. Union:640/640 expected cases have PASS evidence,0 uncovered. The machine-readable per-case mapping is m2-current-headless-coverage.json. This is combined evidence across unchanged-source executions, **not a successful single unfiltered full-suite command**. Retain all failed attempts; do not relabel them PASS.

## Remaining boundaries

M2 contact/provision/reset dedicated PostgreSQL runtime/migration BLOCKED: Docker unavailable; no engine/VM started. SMTP/device/UI/performance/real Iris NOT RUN. No whole-phase acceptance. M3 lifecycle/late/correction business proposal remains unanswered under IMPLEMENTATION-PLAN.md P3.1; multiple sessions/day and roster-at-open are approved. Continue implementation after the required policy answer. Keep temporary workflow/config active while this upgrade remains unfinished.
