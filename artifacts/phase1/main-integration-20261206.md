# Main integration - 2026-12-06

Status: COMPLETE / READY_FOR_USER_DEVICE_TEST. Final results below supersede pre-merge source verification.

## Authorized direction and preservation

User authorized a new branch and local commits, without push. Branch: `upgrade/iriaegis26t-main-sync-20261206`. Local checkpoint `b593861b` preserves the existing upgrade before merging `origin/main` at `e6a68caa500cbfe156b1a900af6471c270184ece` (34 upstream commits). Local `main` must remain `2520bdb299c86551da1d5d373aaec193329495d1`. Other worktrees and pre-existing generated/untracked evidence are retained.

## Integration choices

- Resolved 18 conflicting paths while retaining approved role/account/session/report/audit protections and upstream Face/liveness, server Face, CSV encoding and photo synchronization changes.
- Kept the retained CSV preview/progress/cancellation workflow; routed its actual reader through upstream `StudentCsvReader` and validated complete batches before writes.
- Kept candidate-copy credential retry handling in the upgraded Student repository; it already avoids the input mutation addressed by the upstream rollback patch.
- Combined path-keyed SQLite helper instances with the existing write-lock order. Kept canonical date handling and background student snapshots for attendance/list/report integration.
- Preserved both trusted teacher assertions for selected sessions and the separate upstream server Face flow. Device/camera/liveness acceptance is unverified.
- Combined photo-null deletion and conditional media recovery with upgraded sync authorization, lifecycle guards and tombstone handling.
- Added a no-op Alembic merge revision joining `20261204_audit_events` and `20261130_student_faces_512`; existing migration parents remain intact. No database migration executed.
- Reconciled both OpenAPI documents and deployment requirements/configuration. Static migration graph has one head; both documents resolve their local references and Compose YAML parses. See `main-integration-static.json`.

- Preserved tokenless logout from main while guarding a Student identity switch against pending/failed staff changes. Updated incoming fixtures to seed authenticated actors and exercise the centralized CSV entry point. Initial failures retained in the first Android log; fixes verified by focused and final whole regression.

## Verification

Initial Android whole JVM/Robolectric: FAIL, 915 tests in 120 suites, 10 failures, 0 errors/skips, exit1. Preserved in `main-integration-android.log` and `main-integration-android-initial.json`. Focused regression after integration fixes: PASS,51 tests/4 suites,0 failures/errors/skips; assembleDebug/lintDebug PASS,exit0 in2m40s. Evidence: `main-integration-android-focused.log`, `main-integration-focused-results/`. Final whole regression PASS:915 tests/120 suites,0 failures/errors/skips; assembleDebug/lintDebug PASS,exit0 in12m9s. Lint:0 errors/666 warnings. Evidence: `main-integration-final-summary.json`, `main-integration-final-results/`, `main-integration-final-lint.xml`, `main-integration-android-final.log`.

Isolated backend SQLite/mock: PASS, 190 tests +33 subtests,4 PostgreSQL cases skipped. Photo/serialization: PASS,24 tests,4 live API cases deselected. Both commands exit0. Logs/XML: `main-integration-backend.*`, `main-integration-backend-photo.*`.

Emulator/device/UI/camera/real Face/liveness, live PostgreSQL migration/concurrency, Redis/Linux deployment: NOT RUN. Real Iris integration remains MISSING/BLOCKED as documented in the existing handoff. No emulator/device operation or production database write was performed.

## Final Git evidence

Merge commit: `c55b991739af629ba7c4ca0c27c856d16e8d57b1`. Parents: `b593861ba562325d5503a7853242572ca871ca88` (preserved upgrade), `e6a68caa500cbfe156b1a900af6471c270184ece` (latest fetched main). `origin/main` is an ancestor; local `main` remains `2520bdb299c86551da1d5d373aaec193329495d1`. No unresolved index entries. No push authorized or performed. See `main-integration-git-final.json`. Pre-existing untracked evidence remains on disk; no reset/stash/clean or other-worktree edits.

Backend verification:190 passed +33 subtests,4 skipped (PostgreSQL URL absent); separate photo/sync serialization24 passed,4 live API tests deselected. Both commands exit0. No production database or live API calls.

## Current APK

`app/build/outputs/apk/debug/app-debug.apk`:166117082 bytes. SHA256:`3283b1c674b75ac2144fcb205fe0e971264983d3e2b113d8ae0071a704bdb2a0`. No device installation or execution.
