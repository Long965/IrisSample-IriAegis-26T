<!-- REINTEGRATION_STATUS_BEGIN -->
## Current main reintegration status (overrides historical instructions below)

Base: ee632329ac96f216bef28de3f81c4b1f7f23f232; source reference: 526ebe6e17375f298d6d258d51beaed348708c69. Workspace: D:/IrisSample-Android-Team2-Flash12-Reintegration; branch: feature/flash12-main-reintegration.

R0–R7 COMPLETE on main ee63232. New-source targeted 333/333 PASS (36 suites); separate full unfiltered suite 1333/1333 PASS (177 suites), both 0 fail/error/skip. Debug/QA builds and lint PASS; baseline/final warnings725/733, errors0, added signatures0. Final Audit PASS. GO for review and a user-controlled commit of the new branch. No stage/commit/push/merge/PR performed. Historical ed007fd/ad86278/f594961 results below do not validate this reintegrated source. Preserve Android Flash12 BOTH Local/Server; the dedicated Flash server adapter remains unused pending an official contract.

Current evidence and resume: artifacts/flash12/reintegration/REINTEGRATION_CHECKPOINT.md, REINTEGRATION_TEST_RESULTS.md and REINTEGRATION_RESUME_PROMPT.md. Backend: BLOCKED_PENDING_BACKEND_DATE_NORMALIZATION (production legacy3/3 acceptance not tested). Student UPDATE: BLOCKED_PENDING_VALID_IMAGE_AND_HTTP_EVIDENCE. JVM results do not establish physical camera or production API acceptance. No stage/commit/push/merge/rebase/PR/stash changes authorized.
<!-- REINTEGRATION_STATUS_END -->

## Current resume on ed007fd — 2026-12-28 21:43:14 +07:00
Original Flash baseline f594961; previous bugfix base ad86278; current bugfix base ed007fd3c153bd180a8d73decf2bafd75aa1b776. Verified bugfix stash4bcb99a697a6a49953e936eaaa2aff77852e1243 is retained; CSV stash1a77a3d15e43859cf390e7b25cf1a70b9f9618d6 is untouched. Selective restoration, not blanket apply: documents restored first, source adaptation pending current baseline lint (session2219). Preserve ed007fd ShiftClock/class-day/receipt/per-shift UUID/calendar/archive/report behavior and Android Flash12 in BOTH Local and Server; old red/blue compatibility instructions below are superseded. Do not restore old unrelated audit subject guard. All historical test results below are for old source and are NOT current validation. Old session5900 stopped because source changed. New evidence directory artifacts/flash12/bugfix-ed007fd. No staging/commit/Git mutation, migration or backend/device operation.

# Flash12 bugfix validation

## Current-source validation: ed007fd

Old ad86278 G2/V1/C8 results below are historical only. The interrupted old full run was stopped after HEAD changed; it has no valid final-source result for this task. New artifacts: `artifacts/flash12/bugfix-ed007fd/`.

| Invocation | Scope | Result |
| --- | --- | --- |
| Baseline lintDebug | Unmodified ed007fd source | PASS, 34s; XML baseline-lint-Debug.xml |
| Baseline lintQa | Unmodified ed007fd source | PASS, 22s; XML baseline-lint-Qa.xml |
| T1 | Date/Local/Server, overnight/adjustments/summary, CalendarFacts/ScheduleSync, sync, archive/account switch, ReportJob, QR, Student Role, Flash12 both modes, model gates | PASS376/376,35 suites,0fail/error/skip,2m28s; targeted-t1-results XML |
| Current full unit suite | No test filters, final source | PASS1332/1332,176 suites,0fail/error/skip,993.64s;full-v1.log/full-v1-results |
| Current assembleDebug | Final source | PASS35.24s;assemble-debug.log |
| Current assembleQa | Final source | PASS18.92s;assemble-qa.log |
| Current lintDebug | Final source | PASS24.47s;0errors/725warnings;0 added/removed versus current baseline |
| Current lintQa | Final source | PASS9.84s;0errors/733warnings;0 added/removed versus current baseline |

T1 command uses Gradle `--offline --console=plain :app:testDebugUnitTest` with patterns AttendanceDateTest, LocalAttendance*, AttendanceAdjustmentsRobolectricTest, AttendanceReportTimeRobolectricTest, CalendarFactsTest, ScheduleSyncRobolectricTest, ServerFaceRequestRobolectricTest, SubjectRemoteRobolectricTest, network.ReportJobTest, sync.*, ServerLoginRobolectricTest, FlashCaptureActivityRobolectricTest, flash.*, Qr*, StudentSelfRobolectricTest and FaceModelSeparationRobolectricTest under com.iritech.irissample. Test patterns/logs and exact XML counts remain per invocation; no aggregation into a fake full result.

Added to restored regressions: receipt UI versus ISO storage, overnight class day over year/leap boundaries, and invalid dated Server receipt must not use legacy matched-only fallback. Kept the ed007fd overnight assertions and HH:mm Server receipt support. Old audit guard was not restored, so prior guard failures are not attributed to current source.

Final sequence: five separate invocations `gradlew.bat --offline --console=plain :app:testDebugUnitTest`, `:app:assembleDebug`, `:app:assembleQa`, `:app:lintDebug`, `:app:lintQa`; checkpoints before/after each, logs full-v1.log/assemble-debug.log/assemble-qa.log/lint-debug.log/lint-qa.log. The full run has no `--tests`. Source hashes captured before the sequence; full XML archived immediately in full-v1-results. Compare lint to current ed007fd baseline Debug0errors/725warnings and QA0errors/733warnings, ignoring shifted lines but preserving issue multiplicities.

All five tasks exited0. Lint issue signature multiset `(id,severity,message,location files)` exactly matches baseline for BOTH variants; lines ignored, duplicate counts retained. Source frozen12/12 hashes and34/34 protected teammate hashes match after validation. Model SHA/HEAD/index/stashes/markers checked in final-audit.json; no source changes after tests, no extra targeted/full rerun. Remaining API3/3, valid-image/HTTP Student UPDATE and physical acceptance are BLOCKED/NOT_TESTED, not unit-suite failures. Generated APK metadata is in apk-outputs.json; no installation performed.

Historical Flash V1/C8 counts are not reused. Bugfix validation is in progress on the current source.

Evidence goes under ignored `artifacts/flash12/bugfix/`; preserve separate invocation logs/XML and exact counts. Entry audit guard is pre-existing and must be reported independently if it causes failures. No live API, DB, emulator or physical-camera acceptance authorized/performed.

| Run | Scope | Result |
| --- | --- | --- |
| R1 | Red regression, sandbox | Wrapper blocked by getsockopt before tests; no test counts |
| R2 | Red regression, pre-production-edit source | 12 tests, 3 PASS / 9 FAIL, 34s; 8 expected date defect failures, 1 repeated pull-seq fixture error |
| G1 | Date + Local + Server + summary + sync manager/conflict | 81 tests, 80 PASS / 1 FAIL, 30s; new date cases all pass; baseline missing-dialog case exposed async fixture race |
| G2 | Same targeted scope + 3 payload/identity edge tests | PASS, 84 tests/8 suites, 0fail/error/skip, 31s |
| Full-v1 | Whole final-source testDebugUnitTest, no filters | IN_PROGRESS; existing TransactionalOperationAudit.java117 failures observed, final counts pending |

R2 fixture corrected to monotonic sequences with the same assertions. G1 dialog failure traced to asynchronous TermApi face-requests callback before showPasswordDialog; the test now waits at most 10s for that callback and retains every original assertion. No production gate changed. One historical Local expected-storage assertion changes to ISO because the requested storage contract changes; legacy fixture/read assertions remain intact.

G2 command: `gradlew.bat --offline --console=plain :app:testDebugUnitTest --tests 'com.iritech.irissample.AttendanceDateTest' --tests 'com.iritech.irissample.LocalAttendance*' --tests 'com.iritech.irissample.ServerFaceRequestRobolectricTest' --tests 'com.iritech.irissample.SubjectRemoteRobolectricTest' --tests 'com.iritech.irissample.sync.data.AttendanceDateSyncRobolectricTest' --tests 'com.iritech.irissample.sync.SyncManagerTest' --tests 'com.iritech.irissample.sync.SyncStabilityAndConflictRobolectricTest'`.

Logs: red-r1.log, red-r2.log, targeted-g1.log, targeted-g2.log, full-v1.log. XML archives: red-r2-results, targeted-g1-results, targeted-g2-results. Running sequence session5900 will immediately archive full-v1 XML/counts, then separately run assembleDebug, assembleQa, lintDebug, lintQa with checkpoints/logs/validation-summary.json. JDK D:/App/Android/jbr, SDK C:/Users/USER/AppData/Local/Android/Sdk; set only in command process. Gradle uses existing cache outside sandbox after wrapper failure; Windows policy/signing/Gradle configuration unchanged.
