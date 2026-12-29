<!-- REINTEGRATION_STATUS_BEGIN -->
## Current main reintegration status (overrides historical instructions below)

Base: ee632329ac96f216bef28de3f81c4b1f7f23f232; source reference: 526ebe6e17375f298d6d258d51beaed348708c69. Workspace: D:/IrisSample-Android-Team2-Flash12-Reintegration; branch: feature/flash12-main-reintegration.

R0–R7 COMPLETE on main ee63232. New-source targeted 333/333 PASS (36 suites); separate full unfiltered suite 1333/1333 PASS (177 suites), both 0 fail/error/skip. Debug/QA builds and lint PASS; baseline/final warnings725/733, errors0, added signatures0. Final Audit PASS. GO for review and a user-controlled commit of the new branch. No stage/commit/push/merge/PR performed. Historical ed007fd/ad86278/f594961 results below do not validate this reintegrated source. Preserve Android Flash12 BOTH Local/Server; the dedicated Flash server adapter remains unused pending an official contract.

Current evidence and resume: artifacts/flash12/reintegration/REINTEGRATION_CHECKPOINT.md, REINTEGRATION_TEST_RESULTS.md and REINTEGRATION_RESUME_PROMPT.md. Backend: BLOCKED_PENDING_BACKEND_DATE_NORMALIZATION (production legacy3/3 acceptance not tested). Student UPDATE: BLOCKED_PENDING_VALID_IMAGE_AND_HTTP_EVIDENCE. JVM results do not establish physical camera or production API acceptance. No stage/commit/push/merge/rebase/PR/stash changes authorized.
<!-- REINTEGRATION_STATUS_END -->

## FINAL authoritative state — 2026-12-28 22:09:16 +07:00
Android F12-BUG-01: ANDROID_FIX_COMPLETE on ed007fd3c153bd180a8d73decf2bafd75aa1b776 (original Flash f594961, previous bugfix ad86278). Preserve ShiftClock class day, calendar/archive/per-shift UUID and Android Flash12 BOTH Local/Server. T1376/376 PASS; one full final-source suite1332/1332 PASS176suites/0fail/error/skip. Debug/QA builds and lints PASS;0errors,725/733warnings with0 added/removed versus ed007fd baseline. Audit12 frozen +34 protected hashes/7 methods/R50/stashes/index/HEAD/markers PASS. No source work or validation process remains. No commit/push/staging/stash deletion performed; F12 stash4bcb99a697a6a49953e936eaaa2aff77852e1243 and CSV stash1a77a3d15e43859cf390e7b25cf1a70b9f9618d6 retained. Full report: FLASH12_BUGFIX_FINAL_REPORT.md; evidence artifacts/flash12/bugfix-ed007fd. GO for Android handoff/review; whole issue BLOCKED_PENDING_BACKEND_DATE_NORMALIZATION (live3/3 acceptance NOT_TESTED); Student UPDATE BLOCKED_PENDING_VALID_IMAGE_AND_HTTP_EVIDENCE. Do not repeat completed analysis/tests/builds while source is unchanged. All earlier pending/old-base/Server-red-blue/old-audit-guard instructions below are historical and superseded.
## Current resume on ed007fd — 2026-12-28 21:43:14 +07:00
Original Flash baseline f594961; previous bugfix base ad86278; current bugfix base ed007fd3c153bd180a8d73decf2bafd75aa1b776. Verified bugfix stash4bcb99a697a6a49953e936eaaa2aff77852e1243 is retained; CSV stash1a77a3d15e43859cf390e7b25cf1a70b9f9618d6 is untouched. Selective restoration, not blanket apply: documents restored first, source adaptation pending current baseline lint (session2219). Preserve ed007fd ShiftClock/class-day/receipt/per-shift UUID/calendar/archive/report behavior and Android Flash12 in BOTH Local and Server; old red/blue compatibility instructions below are superseded. Do not restore old unrelated audit subject guard. All historical test results below are for old source and are NOT current validation. Old session5900 stopped because source changed. New evidence directory artifacts/flash12/bugfix-ed007fd. No staging/commit/Git mutation, migration or backend/device operation.

## Latest Android date bugfix — 2026-12-28 21:31:52 +07:00
User now authorizes scoped Android implementation, superseding investigation-only instructions in the historical text below. Read FLASH12_BUGFIX_CHECKPOINT.md, FLASH12_BUGFIX_TEST_RESULTS.md and FLASH12_BUGFIX_RESUME_PROMPT.md first. Android date changes implemented; final targeted84/84 PASS. Full final-source suite/build/lint active (session5900); existing entry audit subject guard is causing global/account test failures and is preserved. Full counts/build/lint pending. Backend history normalization/3-of-3 acceptance and Student UPDATE valid-image/HTTP evidence remain blocked. Flash/R50/backend/schema/auth unchanged, HEAD ad86278/index empty. This block supplements, and does not erase, earlier history.

# Flash 12 integration checkpoint

Last updated: 2026-12-28 21:08:48 +07:00

## Current task override — 2026-12-28 evening / post-integration bug investigation
- User replaced the interrupted Phase11 audit with investigation/reporting ONLY for F12-BUG-01 (mixed attendance date formats, High/P1) and a separate Student UPDATE synchronization issue. No production/backend/database/data/Flash/R50 fixes are authorized. Do not stage/commit/push/merge/rebase/reset/clean/checkout or operate emulators.
- Actual branch remains feature/flash12-local-server-integration. Actual HEAD is now ad86278ba438dd4b1e3a7edf5ea3ba9482c3c993, matching local origin branch ref; user states this Flash12 commit was pushed. Preserve it. Historical statements that HEAD=f594961 are superseded; f594961 remains the pre-integration comparison baseline.
- Entry worktree has existing uncommitted changes in FLASH12_TEST_RESULTS.md and app/src/main/java/com/iritech/irissample/TransactionalOperationAudit.java. They are not investigation edits and must not be overwritten. Staging empty. Committed f594961..HEAD scope is the19 Flash source/test/doc files from integration, not date/business/backend changes.
- Six checkpoint documents read; Phase11 report A11-06 was never created before interruption and is paused, not claimed complete. Its read-only evidence remains local/historical.
- Current BINV-01 IN_PROGRESS: capture immutable starting Git/source state, locate logs/contracts and map attendance date writers/readers/sync. Next BINV-02 date/contract/baseline analysis; BINV-03 Student UPDATE rejection analysis; BINV-04 FLASH12_BUG_INVESTIGATION.md and all checkpoint updates.
- User runtime evidence so far (not independently reproduced here): history unfiltered3, date2026-12-28 returns2, date28/12/2026 returns1; reportedly reproduced twice and checked in PostgreSQL. No runtime logs/SQL output or official endpoint contract supplied in this turn yet. Do not attribute to Flash12 without evidence.

### BINV-01 completed / before BINV-02 date investigation
- All six checkpoint documents read. Git ad86278 and local origin ref verified; entry TransactionalOperationAudit.java contains an added subject-null/blank guard (not merely whitespace), authored outside this investigation; preserve it and assess separately if relevant. TEST_RESULTS entry edit is an extra blank line and is preserved.
- Source discovery confirms AttendanceRecorder writes display-format dd/MM/yyyy, ServerFaceRequest sends ISO yyyy-MM-dd, SQLite outbox loads payload without date normalization, local backend sync assigns date strings directly. Backend repo includes both an exact-equality repository filter and a newer attendance/face route accepting ISO query and matching both storage strings; actual called endpoint must be traced, not assumed.
- No new runtime logs/HTTP/SQL/request IDs found in recent workspace artifacts. User confirms none available and identifies latest Team1 ZIP as Project_HKDN-main (1)(1).zip, revision3e4cf706. Search local authorized reference/download folders and verify archive identity before claiming official-source conclusions.
- BINV-02 IN_PROGRESS: Local/Server/sync/filter/schema/contract trace and baseline comparison. No production/backend/data changes or test/device/API execution.

### BINV-02 intermediate checkpoint / before contract and baseline comparison
- Located `D:/Downloads/Project_HKDN-main (1).zip`; filename differs from user wording, but ZIP comment identifies exact Team1 commit `3e4cf7060d7670eef594aa014e51d553198f72ad`. Archive SHA256 `6B92B85BF1CEB1338B407BBB12939CF4C8F03414E8294776AAD80C23E211DC19`. Read-only original; selected text copied under ignored `artifacts/flash12/bug-investigation/team1-3e4cf706/`, manifest retained. No image/model/database/env extraction or execution.
- Team1 `GET /attendance` passes `date` / `checkin_date` unchanged to `CheckinRepository.get_history`, which compares string equality. Local Android stores `dd/MM/yyyy`; Server writer sends ISO. This is a confirmed source-level mechanism, not an independently reproduced runtime incident. Check official prefix/OpenAPI, sync passthrough, baseline equality next; separate deployed revision/runtime evidence remains missing.
- Entry source/model preservation hashes recorded in ignored `investigation-preservation.json`. No production edits or build/test/device/API operations.

## Historical implementation snapshot — 2026-12-28 14:45 +07:00
Phase 11 audit is now IN_PROGRESS; the Phase10 results below are historical evidence until rechecked. Read the Phase11 audit journal at the end for the latest task and findings. No production/test edits or Git mutations are authorized by this audit unless a serious Flash defect is first recorded and requires a scoped fix.
- Workspace `D:\IrisSample-Android-Team2-Flash12`; branch `feature/flash12-local-server-integration`; authorized baseline AND actual HEAD `f5949611ac113e15966cadfefa4cf0c04c24cbf2`.
- Git: 1 tracked file modified (FaceCaptureActivity), 18 new files listed below, nothing staged; no commits/remote/branch mutations. No unknown pre-existing edits (initial source clean).
- Phase10 / handoff: authorized Local/shared/client/mock implementation and scoped validation COMPLETE. Current task F12-014 DONE; F12-001..010 and012..014 DONE for recorded scope. Remaining F12-011 BLOCKED_PENDING_SERVER_CONTRACT; F12-015 BLOCKED_PENDING_PHYSICAL_CAMERA_TEST. Overall task NOT fully DONE because required external acceptance remains.
- Latest USER OVERRIDE: Local gets Flash12; Server retains official baseline red/blue math/timing. Earlier historical Server-refusal plans are SUPERSEDED. No production invocation of new sample-contract client; no claimed Server12 completion.
- V1 COMPLETE/PASS: full1296/1296 tests in173 suites, 0fail/error/skip; Debug+QA builds and both lint tasks PASS, 13m34s. Logs final-validation.log, XML v1-results, lint v1-lint-debug/qa.xml. Debug0errors/722warnings matches baseline with no added/removed issue signatures; QA0errors/730warnings (no QA baseline). ServerFaceRequest baseline failure did NOT reproduce in full V1; no source change/fix to that feature, root cause unverified.
- Latest operation C8 COMPLETE/PASS on final source: affected66/66 tests (51 new Flash +15 existing liveness/gate), 0fail/error/skip, Debug+QA builds and both lint tasks PASS, exit0/38s. Debug lint0errors/722warnings, QA0errors/730warnings. Debug issue signatures still exactly match baseline. No processes left running for this task.
- Full V1 evidence predates final two isFinishing guards/one focused test; C8 verifies affected code after that edit. These are separate invocations, never a summed/relabelled full result. Baseline B1 29PASS/1FAIL (ServerFaceRequest missing AlertDialog at210); that unchanged feature passed14/14 in full V1, cause unverified, not claimed fixed.
- Implemented: exact12 palette/conflicts, SecureRandom exact3/4 colors, reference face/background RGB projection with unchanged thresholds and frame static guards, rotation-aware NV21/ROI, one-shot bounded session and fresh per-buffer detection, generation/recognition guards, original window/AE/AWB restoration. Pure Java core is shared/prepared for later Server wiring.
- Errors fixed this session: sample generator short-fallback avoided; stale legacy face sampling replaced ONLY in new Local path; new test harness lifecycle corrected; min23 finite-number compatibility; prepared client issued-token cancellation isolation. Existing baseline unrelated failure remains untouched. No currently known Flash test failure.
- Files being edited/unfinished: NONE. Final legacy callbacks also check isFinishing; test confirms finish-before-onPause revokes queued success. No optical/timing/business change. All13 source/test file SHA256s saved to ignored artifacts/flash12/final-source-sha256.json for future result reuse checks.
- Model reverified14:44: bytes174383860; SHA256 `4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43`, match true; model untouched. Legacy three optical method bodies match official HEAD exactly after renaming/line endings.
- Missing acceptance ONLY: official Server12 contract+real server integration/testing; physical camera/display alignment/AE-AWB/anti-spoofing evidence. Instrumentation/deployment NOT_RUN; no permission to overwrite/install/wipe mayA/mayB, no device changes made.
- Next concrete steps: obtain answers in FLASH12_API_CONTRACT.md from Teams1/3 before wiring any Server12 endpoint; arrange approved physical test-device run using FLASH12_TEST_RESULTS.md checklist. Maintain baseline Server compatibility until separately authorized. Do not alter database/business APIs to force compatibility.
- Resume commands NOW: `Get-Content FLASH12_API_CONTRACT.md -Encoding UTF8`, `git status -sb`, `git diff --check`, `git diff --cached --name-status`; compare current13 file hashes with final-source-sha256.json before reusing C8 evidence. No repeated test/build needed for unchanged source; no production edits justified solely by external blockers.

### Exact file inventory
- Modified: `app/src/main/java/com/iritech/irissample/FaceCaptureActivity.java`.
- New production (`app/src/main/java/com/iritech/irissample/flash/`): `FlashPalette.java`, `FlashFrame.java`, `FlashEvaluator.java`, `FlashSession.java`, `FlashServerClient.java` (package-private source-contract adapter).
- New tests: `app/src/test/java/com/iritech/irissample/FlashCaptureActivityRobolectricTest.java`; in test `flash/`: `FlashFixtures.java`, `FlashPaletteTest.java`, `FlashFrameTest.java`, `FlashEvaluatorTest.java`, `FlashSessionTest.java`, `FlashServerClientTest.java`.
- New documentation: `FLASH12_CHECKPOINT.md`, `FLASH12_TASK_TRACKER.md`, `FLASH12_CHANGE_LOG.md`, `FLASH12_TEST_RESULTS.md`, `FLASH12_RESUME_PROMPT.md`, `FLASH12_API_CONTRACT.md`.
- Logs/reports/builds only in ignored artifacts/ and build/; isolated Team3 selected text references only in `%TEMP%\flash12-reference-f594961`. No personal biometric data or credentials added. Backend/Web/database/schema/models/release signing/other app features unmodified.

## Historical session initialization (superseded by current snapshot above)
- Workspace: `D:\IrisSample-Android-Team2-Flash12` (verified by Get-Location).
- Required branch: `feature/flash12-local-server-integration`; actual branch verification pending.
- Authorized baseline: `f5949611ac113e15966cadfefa4cf0c04c24cbf2`; actual HEAD verification pending.
- Initial Git status: clean (`git status --short` produced no entries); staged verification pending.
- Phase: 0 / preflight. Task: F12-001 IN_PROGRESS.
- Completed: read user master request; no existing FLASH12 checkpoint files found; no AGENTS.md found in workspace by rg.
- Remaining: preflight, reference analysis, baseline validation, palette/generator/evaluator/session/camera integration, server contract/client/mock tests, regression/build/lint/handoff.
- Modified production files: none. Files being edited: none.
- New files: the six root `FLASH12_*.md` checkpoint documents.
- Decisions: Flash-only; preserve official R50, roles, business/API/database flows; never use the prohibited old project; reference ZIPs are read-only. No staging/commit/push/branch changes. No emulator installation/data changes.
- Algorithms implemented: none yet.
- Errors found/fixed: none yet.
- Tests run: none. Pending: baseline and all post-integration validation.
- Latest build: NOT_RUN.
- Blockers: unknown until preflight; official server contract is unconfirmed.
- Next: verify Git identity, model size/hash, ZIP availability, JDK/SDK/wrapper; inspect reference Flash sources.
- Next commands: `git branch --show-current`, `git rev-parse HEAD`, `git status -sb`, `git diff --stat`, `git diff --check`, `git diff --cached --name-status`.
- Missing acceptance: implementation, tests/build evidence, confirmed real server contract, physical-camera validation.

Append progress below; preserve prior history. Consult all other FLASH12 documents and Git diff before resuming.

## 2026-12-28 — preflight verified; reference analysis / baseline starting
- Actual branch/HEAD exactly match required branch/baseline. origin/main local ref also f594961; no fetch/merge performed. No staged changes; initial production diff empty.
- Both reference ZIPs exist. Selected eight Team 3 text/source files extracted ONLY to `%TEMP%\flash12-reference-f594961`; no assets/database/APKs extracted.
- R50 verified: 174383860 bytes, SHA-256 4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43; untouched.
- JDK located at `D:\App\Android\jbr`; Android SDK at `C:\Users\USER\AppData\Local\Android\Sdk`; cached Gradle 9.1.0/wrapper available. Shell PATH/JAVA_HOME/ANDROID_HOME initially unset; set only in test command process.
- Current: F12-002 baseline IN_PROGRESS; F12-003 analysis IN_PROGRESS. Production edits still none. Next invoke baseline debug build, existing liveness/gate/model/server request tests and lint with offline dependencies; logs under ignored artifacts/flash12.
- Reference confirms 12-color circular neighbor/self conflicts; evaluator thresholds 0.30/-1.5/0.35, global background 3.0/1.6, glare 240.0. Sample fallback has only 3 entries even for 4 requested: avoid copying this defect.
- Server blocker identified from sample documentation: verify endpoint performs MobileFaceNet matching and attendance writes; inspect code and keep production endpoint gated pending official contract.

## 2026-12-28 13:44 +07:00 — analysis decisions before edits
- F12-003 source review complete: sample main.py lines 194–223/749–919 writes liveness_logs/checkin_history and matches MobileFaceNet. Team 2 SyncApiService uses attendance/face[/identify] and existing auth/registration endpoints, no confirmed Flash endpoint.
- Requested official server contract asynchronously; production server activation remains BLOCKED_PENDING_SERVER_CONTRACT. No network call to sample server and no locally generated Flash as a server substitute. Existing business API implementations will remain untouched; required Flash on server capture will explicitly fail closed until official contract exists.
- Exact planned production edit scope: FaceCaptureActivity.java (replace only red/blue Flash capture/session, lifecycle/brightness/camera restoration and dispatch); new flash/FlashPalette.java (immutable reference palette/conflicts and secure exact-count generator); flash/FlashFrame.java (validated raw RGB/NV21/rotation/ROI); flash/FlashEvaluator.java (reference projection mathematics and frame checks); flash/FlashSession.java (pure Java generation/step/time/cancel state); flash/FlashServerClient.java (package-private source-contract adapter for mocks, no production activation). New tests limited to these components and Activity Flash integration. No Gradle dependency change needed (existing OkHttp/Gson/JUnit/Robolectric).
- Camera plan: continue single-face ML Kit checks on each candidate Flash frame with that exact buffer, timestamp and step; map rotation without applying preview mirror; reject face movement/identity changes; fixed baseline ROI for all optical samples. Settle >=250ms after display; bound steps at reference 8000ms and entire Flash by existing liveness timeout plus own bound. Never reuse stale lastFaceBounds for capture.
- Local ROI/math port preserves 22%/78% core, 12% background pad and reference fallbacks for valid small/full-frame boxes; reject invalid boxes/data rather than invent a face. Whole-frame mean absolute RGB differences preserve 0.5/0.35 reference guards. Use standard limited-range NV21 conversion; camera/JPEG color differences need physical validation, no threshold relaxation.
- Baseline initial invocation failed before project build: wrapper download denied in sandbox (Permission denied: getsockopt), artifacts/flash12/baseline.log. Required escalated rerun authorized and running in exec session 72046; debug compilation and dex tasks have progressed. Do not edit production until this invocation concludes.

## 2026-12-28 13:49 +07:00 — baseline complete; core implementation starting
- F12-002 DONE (baseline recorded, not all green): B1 targeted tests 30 total, 29 PASS / 1 FAIL / 0 SKIPPED in 1m44s combined invocation. Failure is existing ServerFaceRequestRobolectricTest.attendanceUploadsWithoutLocalReferenceAndNeverInsertsAnOnlineResult:210, missing AlertDialog before camera work; exact cause beyond missing dialog not verified. Do not fix outside Flash. XML copies in artifacts/flash12/baseline-results.
- B2 `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:lintDebug` SUCCESS in 16s; APK produced, baseline lint XML copied to artifacts/flash12/baseline-lint.xml. No production edits before these results.
- User confirmed no official server contract; explicitly authorized Local/shared components, isolated Team 3 source-contract client/mock tests, no endpoint production activation, no business/database/backend/web changes, no staging/commits.
- Phase 3/4, F12-004 IN_PROGRESS: about to add FlashPalette and FlashFrame pure Java classes, followed by evaluator/session tests. Current production files remain unchanged at this checkpoint boundary.
- Acceptance still missing: Local implementation/testing/build/regression, real camera validation, official server contract/live tests. Server integration BLOCKED_PENDING_SERVER_CONTRACT.

## 2026-12-28 — F12-004 / F12-005 edit boundary
- Added flash/FlashPalette.java: exact immutable 12-color palette/conflicts, SecureRandom, randomized complete search (no short fixed fallback), canonical challenge validation.
- Added flash/FlashFrame.java: validated immutable frame metadata/RGB, all four rotation inverses without mirror, limited-range NV21 conversion, exact core/background mean ROI and whole-frame absolute difference.
- These additions are uncompiled/untested; no Activity changes yet. F12-004 still IN_PROGRESS pending tests; F12-005 now IN_PROGRESS. Next add evaluator/session; then core unit tests before Activity integration.
- Baseline lint: 0 errors, 722 warnings. Earlier 13:49 entry was approximate; actual filesystem clock at baseline record command was 13:58:53 +07:00. Use logs/XML timestamps as execution evidence.

## 2026-12-28 — F12-005 / F12-007 edit boundary
- Added FlashEvaluator.java: unchanged Team 3 centered-color projections, face/background thresholds, glare rule, required 2/3 or 3/4 colors, plus baseline/shape/order/static/tracking/stability validation.
- Added FlashSession.java: one-shot baseline and ordered colors, 250ms settling, 8s per-step bound, 20s whole-session bound (existing Liveness 25s timer still enforced), cancel/result revocation and one-time consumption. Frames released after terminal state.
- Core classes not yet compiled/tested. F12-007 IN_PROGRESS. Before further production edits: add/run pure-Java palette/frame/evaluator/session tests. Activity and server adapter not edited yet.

## Core tests starting
- Added flash/FlashFixtures.java and FlashPaletteTest, FlashFrameTest, FlashEvaluatorTest, FlashSessionTest (26 test methods). They cover exact source palette/conflicts, 10k generated challenges and deterministic shuffle, all rotations/NV21/ROI, synthetic optical math/failure cases, lifecycle-independent session timing/cancel/retry/late callbacks.
- Next command: Gradle testDebugUnitTest --tests com.iritech.irissample.flash.*; log artifacts/flash12/core-tests.log. No results yet, no Activity/server production edits.

## Core test result / before Android capture edits
- C1 `:app:testDebugUnitTest --tests com.iritech.irissample.flash.*` PASS, exit0, 7s. 26/26 tests, 0 failures/skips (XML check). Log artifacts/flash12/core-tests.log. This verifies synthetic mathematics/session contracts, not physical reflection.
- F12-004 DONE; F12-005 DONE for core port/unit tests; F12-007 core unit tests pass, Android lifecycle verification pending.
- F12-006/F12-008 IN_PROGRESS: next edit ONLY FaceCaptureActivity Flash section and direct cleanup/preview dispatch hooks. Keep existing LivenessLogic (blink/head/parallax/timeouts), passive/object/recognition/business methods unchanged. On Server mode request refuse pending contract, never call sample endpoint/local substitute. Android candidate frames must each have fresh ML Kit face from the exact buffer and generation/step/time validation.

## 2026-12-28 14:07:17 +07:00 — Activity Flash integration edited
- FaceCaptureActivity red/blue fields/methods replaced with FlashSession, random Local sequence, neutral baseline then 3/4 colors. Same LivenessLogic FLASH_CHALLENGE entry and onFlashChallengeResult exit; recognition/passive/object/business methods preserved.
- Flash uses exact per-buffer ML Kit detection; fresh tracking ID/bounds/pose and raw rotation inverse, session/step/frame timestamps; no lastFaceBounds sampling. Tracking enabled only for liveness detector.
- Each display waits two animation opportunities then >=250ms before accepting a preview callback. Legacy Camera callback exposes arrival time, NOT sensor exposure timestamp; device testing must confirm buffer latency/settling. Deadline polling bounds stalled callbacks.
- Saves/restores original per-window brightness/keep-screen flag and supported AE/AWB lock values. Success/failure/cancel/pause/destroy/surface loss clear overlay, pending display/timer and frame memory. Delayed result carries generation AND recognition session token.
- Server Flash explicitly refuses pending contract; no endpoint call and no local challenge generated in Server Mode. This intentionally blocks required Server face-capture Flash until official API is provided; no business APIs modified.
- `git diff --check` clean. New Activity code not yet compiled/tested. Next add stop hook and Activity Flash lifecycle/dispatch regression tests, run core + existing Liveness/gates. New server client still pending.

## Activity test boundary
- Added onStop Flash cleanup plus FlashCaptureActivityRobolectricTest (7 tests: Local/Server dispatch, state restoration, exact-once delayed result, pause/stop/surface cancellation, retry generations, timeout). Camera hardware untouched by tests.
- Starting C2 core + Activity Flash + existing Liveness/gates tests; log artifacts/flash12/activity-tests.log. Test/build status pending; no server client yet.

## 2026-12-28 14:10:51 +07:00 — C2 failure / fixture correction starting
- C2 compiled all production changes; 48 tests, 41 PASS / 7 FAIL / 0 SKIPPED, 11s. All 7 new Activity tests failed on fixture lifecycle: buildActivity(...).get() never called AppCompat onCreate, so pause/stop/destroy throws FragmentManager uninitialized/destroyed. Core and existing Liveness/gate tests all PASS.
- Verified new-test harness error, not production camera proof; preserve run XML in artifacts/flash12/activity-c2-results. Next initialize AppCompat lifecycle with a test-only onCreate shadow that avoids full auth/model/camera startup, then use ActivityController lifecycle. No production security checks or assertions will be removed/disabled. Re-run same focused suites after fixing fixture.

## 2026-12-28 14:12:51 +07:00 — C3 fixture correction
- C3 50 tests, 41 PASS / 9 FAIL, 9s, activity-tests-c3.log. Added separate stop/surface/destroy tests, but custom test shadow must extend Robolectric ShadowActivity (ActivityController ClassCastException at attach). Fixing inheritance only, then C4 same suite. No production changes or assertion removal.

## Before server adapter edits
- F12-009/F12-010 IN_PROGRESS. Add package-private FlashServerClient ONLY for observed Team 3 contract/mock tests; no Activity construction or production endpoint activation. Inject existing OkHttp client (auth/TLS policies preserved), configured HTTPS origin, callback executor and monotonic clock. No hardcoded demo URLs or secret logging.
- Adapter will validate exact challenge fields/colors/TTL, ordered multipart and one-use tokens, strict combined response, HTTP/network/timeout/cancel/stale callbacks. Multipart owns byte-array snapshots in memory, no temporary files to delete during HTTP. Combined is_matched is NOT exposed as a standalone Flash proof and cannot replace R50.
- C4 Activity fixture rerun in progress; inspect activity-tests-c4.log before claiming results. Production Activity unchanged since onStop addition.

## 2026-12-28 14:15:37 +07:00 — adapter added / C4 fixture finding
- FlashServerClient.java added with package-private construction, injected HTTPS/OkHttp/executor/clock, strict sample challenge/combined response, memory-owned ordered multipart, expiry/one-use/cancel generation guards. No production call site. Adapter not yet compiled/tested; add mocks next.
- C4 41 PASS/9 fixture FAIL, 10s: @Direct reflector cannot call uninstrumented AppCompat.onCreate (NoSuchMethodException). Use Java MethodHandles special superclass invocation in test shadow to initialize AppCompat without full application startup; no production change. Re-run Activity alone first, then new server mock suite.

## C5 PASS / before server mocks
- C5 Activity-only 9 PASS / 0 FAIL / 0 SKIPPED, exit0, 9s, activity-tests-c5.log. Test-only MethodHandles superclass creation fixed fixture; all lifecycle/cancel/surface/timeout/dispatch/exact-once assertions retained. Production core/Activity/server adapter compile.
- F12-006 implementation complete with component evidence; hardware AE/AWB/camera timing not validated. F12-007 core + Activity lifecycle tests PASS. F12-008 awaits final regression/build acceptance.
- Next server edits: normalize optional entity binding and enforce sample minimum age1.2s, add strict mock suite (no network sockets/real endpoint calls), then targeted regression/full tests/build/lint. Official server activation still blocked.

## Server mock test boundary
- Added FlashServerClientTest.java, 11 mock methods including malformed challenge loops, TTL anchored to request start, 3/4 palettes, multipart exact fields/order/owned buffers, entity/token reuse/1.2s minimum, HTTP200 validation, HTTP errors/timeout/no retry, in-flight and queued cancellation, HTTPS/origin policy. Adapter optional entity normalization/minimum1.2s guard added.
- Starting C6 `:app:testDebugUnitTest --tests com.iritech.irissample.flash.* --tests com.iritech.irissample.FlashCaptureActivityRobolectricTest`; log artifacts/flash12/server-mocks-c6.log. No real server or files/biometrics involved. Await result before F12-009/F12-010 completion.

## User decision supersedes earlier Server refusal — before compatibility edits
- User explicitly chose: KEEP existing red/blue baseline Flash for Server; enable Flash12 ONLY for Local. Earlier planned/implemented Server refusal is superseded and must be replaced. This is explicit baseline compatibility, not a fallback for a failed Server12 challenge. New Server12 client remains inactive and integration BLOCKED_PENDING_SERVER_CONTRACT.
- Next restore ONLY official HEAD's legacy Flash fields/math/timing into an isolated Server compatibility path in FaceCaptureActivity; do NOT read prohibited project. Preserve Local new components. Common cleanup/generation guards may be reused; original red/blue optical thresholds/timing unchanged. Update dispatch tests to verify baseline Server path rather than refusal.
- C6 PASS 46/46 (core26, Activity9, server mocks11), 11s, log server-mocks-c6.log; XML preserved c6-results. These results precede updated Server compatibility dispatch. Full regression/build/lint still pending.
- Review also identified Android min23 finite-number compatibility and cancellation invalidation of issued mock tokens to harden within Flash; apply before final validation, with tests. No other source changes allowed.

## Compatibility/hardening edits complete — tests starting
- Restored legacy Server red/blue from official HEAD only, with unchanged optical math and exact 150/300/650/800/1150+220ms timing; explicit mode dispatch selects it for Server and new Flash12 for Local. Common cleanup restores original window/camera flags and generation guards reject old callbacks. Legacy raw sampling/face behavior otherwise intentionally retained, not claimed as Server12 verification.
- Added NV21 format guard only in new Local sampler. Replaced API24 finite methods with API23-safe helpers in Flash core. Prepared client cancelAll now revokes issued challenges, response body closes before callback dispatch; no runtime call site.
- Updated Activity tests for legacy timing/negative and positive optical response, added virtual-camera AE/AWB restoration test; added mock challenge cancellation/late-expiry tests. Expected C7 total50 (core26+Activity11+server13).
- `git diff --check` clean. Next C7 targeted Flash/Activity tests, then full unit suite + Debug/QA builds + lint with source stable. Logs artifacts/flash12/compatibility-c7.log and final-validation.log.

## 2026-12-28 14:25 +07:00 — C7 PASS / before full regression/build/lint
- C7 PASS50/50, 0fail/skip, exit0, 12s. Core26 + server mocks13 + Activity11 (including explicit legacy Server timing/pass, Local12, virtual AE/AWB restoration). XML c7-results; log compatibility-c7.log.
- F12-008 implementation/component tests complete pending final build/regression. F12-009/F12-010 DONE for isolated source-contract client/mocks ONLY. F12-011 remains BLOCKED_PENDING_SERVER_CONTRACT; no construction of FlashServerClient in main app (rg verified paths only inside adapter).
- Phase8/9, F12-012/F12-013 IN_PROGRESS. About to invoke `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:assembleQa :app:testDebugUnitTest :app:lintDebug :app:lintQa`, log artifacts/flash12/final-validation.log. No production edits while run is active. Full test counts/results not yet known.
- Physical hardware tests NOT_RUN / BLOCKED_PENDING_PHYSICAL_CAMERA_TEST. No emulator install/uninstall/reset/data changes; instrumentation not run because no authorized deployment and emulator cannot certify physical optics. Final Git scope review/model hash check pending.

## 2026-12-28 14:27 +07:00 — intermediate validation/scope checkpoint
- V1 full validation actively running, exec session67231, log final-validation.log; QA compilation completed and full testDebugUnitTest started. No test results claimed while running.
- Static scope review: only tracked production modification FaceCaptureActivity.java; untracked production exactly five flash classes, tests exactly seven files, docs six. No staged entries, backend diff empty, new sample API paths occur only inside unused adapter. No Gradle/manifest/layout/database/model/business API edits.
- Compared legacy optical method bodies with git show HEAD after line-ending normalization: calculateRedBlueShiftValue, evaluateRedBlueRatioCycle, calculateFaceCoreRGB are byte-text identical after method renaming. C7 verifies original phase schedule and pass path.
- Model size rechecked174383860, Git shows model unchanged; SHA was read again (PowerShell table formatting hid hash in display, initial exact SHA evidence remains). Final machine-readable hash and lint comparison still pending.

## 2026-12-28 14:41 +07:00 — V1 full validation result / final guard task
- V1 SUCCESS exit0, 13m34s, 95 tasks (55 executed/40 up-to-date). Full XML173 suites/1296 PASS/0FAIL/0ERROR/0SKIP; summed suite time717.634s. Test results and lint archived in artifacts/flash12/v1-*.
- Debug and QA APKs generated; no installation. Debug lint0errors/722warnings, same issue signatures as baseline (ignore shifted line numbers); QA0errors/730warnings, no QA baseline available.
- Regression suites including R50/MBF, QR, auth/server request, student/business flows all included in full run; no failures. Prior B1 ServerFaceRequest:210 missing-dialog failure not reproduced in V1; feature source unchanged, cause unresolved, not claimed fixed.
- Before final edit: add only isFinishing to legacy step/final callback guards and one focused test that finishes Activity between optical evaluation and delayed delivery. This addresses callback validity inside Flash without changing baseline math/timing or business logic. New Local already guarded. C8 will rerun affected66 tests + builds/lint; full suite not repeated unnecessarily.

## Final guard edit complete / C8 starting
- Added isFinishing to two legacy callbacks; added finish-before-onPause queued-success revocation test. Optical math/timing unchanged, no other production change. Current Flash tests51, affected patterns include old Liveness/gates15 =66.
- Starting C8 `--continue :app:assembleDebug :app:assembleQa :app:testDebugUnitTest --tests flash.* --tests FlashCaptureActivityRobolectricTest --tests Liveness* --tests FaceCaptureLiveness* :app:lintDebug :app:lintQa`, fully qualified patterns in command/log. Log final-guard-c8.log. Await completion before final handoff.

## 2026-12-28 14:45 +07:00 — final C8 / scope / handoff
- C8 PASS66/66 (core26+mock13+Activity12+existingLiveness/gate15), 0fail/error/skip. Both builds/lints PASS, exit0/38s, 95tasks24executed/71up-to-date. Source stable after C8; XML c8-results, lint c8-lint-*.xml, log final-guard-c8.log.
- Debug0errors/722warnings exactly matches baseline signatures; QA0errors/730warnings. C8 generated final Debug/QA APKs, no device installation. Full V1 single-run1296/1296 and final C8 affected66/66 kept separate.
- Final model SHA/size match. Scope: one existing Java file modified, five new production classes, seven new test files, six docs; staging empty. No backend/web/schema/model/Gradle/release signing/AccessPolicy/recognition-threshold/business implementation edits. No old project accessed/copied; official legacy code read only from git show HEAD. No git history/branch/remote operations.
- Final source manifest covers13 Java files; artifacts ignored. No uncompleted source edit or known failing Flash test. Baseline unrelated missing-dialog failure not reproduced in V1, not fixed or hidden.
- Latest built APKs (C8): `app/build/outputs/apk/debug/app-debug.apk`342066534bytes, `app/build/outputs/apk/qa/app-qa.apk`342209354bytes. Older invocation APKs are normally overwritten by Gradle; per-run test/lint/log evidence is archived, no duplicate bulky APKs added to source.
- Implementation handoff complete; overall external blockers remain F12-011/F12-015. Do not claim real Server12 or physical anti-spoofing acceptance. All six checkpoint docs updated, no staged changes/commit/push/merge.

## Phase11 — final audit journal / A11-01 before Git audit
- Read all six checkpoint documents in full from disk. Preserve all prior history and the explicit Local12/Server legacy decision.
- Task A11-01 IN_PROGRESS: verify requested Git commands, branch/HEAD, complete tracked/untracked handoff scope and accidental data/credential inclusions.
- Next groups: A11-02 Local source; A11-03 Server legacy/inactive client; A11-04 protected files/model; A11-05 V1/C8 XML/log/hash evidence; A11-06 final audit report/commit allowlist/local-only list/GO versus acceptance decisions.
- Production/test source unchanged by this audit so far; no tests/build rerun, no Git staging/history/remote operations, no emulator or prohibited-project access.
- Required deliverable: FLASH12_FINAL_AUDIT.md. Official contract and physical-camera blockers remain until evidence changes.

### A11-01 audit environment note
- Requested Git commands verified branch/HEAD and clean staging; exact output saved artifacts/flash12/phase11/git-pre-audit.json. One tracked Java modification +18 untracked MD/Java files at entry, all expected.
- Optional Python audit helper was blocked by organization Device Guard; optional .ps1 helper launch blocked by existing execution policy. Neither executed; no security policy/settings changed and no escalation used to bypass them. Continue with ordinary read-only Git/rg/native metadata queries. Audit helper files remain ignored/local-only.

### A11-01 DONE / before A11-02 Local review
- Git entry inventory: correct branch/HEAD, diff-check PASS, cached diff empty, backend/model diff empty;19 candidates (1 modified+18 new), all Java or Flash documentation, no binary/NUL payload or database/APK/model/image/key archive filenames.
- Filename-only recognized-secret scan found no private-key/cloud/provider/JWT signature; credential-keyword hits are contract field names, URL credential rejection, documentation and explicit synthetic fixture literals. Final report will distinguish synthetic mock tokens from real credentials. No actual credential/personal biometric payload identified in handoff candidates.
- A11-02 IN_PROGRESS: review final Local palette/session/frame/evaluator, Activity lifecycle/fresh-face/generation/recognition paths and source reference; no source/test edits or threshold changes planned.

### A11-02 DONE / before A11-03 Server review
- Reviewed final FlashPalette/Session/Frame/Evaluator and Activity Flash diff, preview/lifecycle/recognition/passive/object gates. Read Team3 main.py directly from authorized ZIP:12 IDs/HEX/RGB and all circular self/neighbor conflict pairs match; projection/ROI/glare/static thresholds retained.
- Local requests enter only from existing FLASH_CHALLENGE state after upstream active checks; no network path from Local Flash. Session+generation+recognition token, fixed step, monotonic receive timestamp, fresh same-buffer single-face ML Kit result and bounds/pose/size/rotation checks protect capture/result delivery. Cancel/pause/stop/destroy/surface loss clear pending work; Flash bounded8s/step20s total plus existing25s liveness timeout, no direct infinite Flash retry.
- No serious new Flash defect identified by static review; no source/test or threshold edits. Raw sensor exposure timestamp, real render/sensor latency, hardware AE/AWB behavior and physical optics remain unverified. Tracking-ID continuity applies when baseline ID exists; fresh one-face ROI/pose checks always apply. Existing registration/manual-capture liveness policy preserved, not broadened.
- A11-03 IN_PROGRESS: compare Server legacy method bodies/timing to official HEAD, verify prepared client has no production construction/reflective activation/endpoint path, and no new business writes or R50 replacement.

### A11-03 DONE / before A11-04 preservation checks
- Compared official HEAD with final Server legacy: red/blue shift/evaluator/core RGB bodies identical, sampler body identical after callee rename; step schedule150/300/650/800/1150ms plus220ms unchanged. Only Flash lifecycle/camera cleanup and stale-callback guards were added, not optical/business logic. Evidence server-legacy-audit.json.
- Main-source search: FlashServerClient references only inside its own package-private class; zero constructor/reflective activation outside it. Source-contract endpoint paths occur only inside unused adapter. No production image upload to sample endpoints, new attendance write or R50 replacement added. Legacy choice is explicit user compatibility, not an error fallback for Server12.
- Mock auth/token strings reviewed as named fixtures; runtime token fields remain variables. BLOCKED_PENDING_SERVER_CONTRACT retained.
- A11-04 IN_PROGRESS: recheck model expected/LFS SHA and canonical SHA256 for protected recognition/database/schema/auth/role/business files against HEAD; no old-project/emulator commands.

### A11-04 DONE / before A11-05 evidence verification
- R50 actual file174383860 bytes; SHA256 matches required4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43 AND committed134-byte LFS pointer oid/size. No model mutation/LFS upload/download/filter invocation.
-62 protected tracked text files compared to HEAD by canonical LF/UTF8 SHA256, all equal; raw working-tree SHA256 also recorded to distinguish normal CRLF normalization. Coverage includes model configuration/extractors/matchers, database/schema, auth/account/Student Role/API/liveness/spoof code, build/manifest/attributes. Global tracked diff remains only Activity Flash integration; backend/model diff empty.
-14 protected non-Flash Activity method bodies hashed against HEAD, all equal (recognition/embedding/passive/object/registration/business/position and onDestroy). Evidence protected-file-sha256.json, protected-activity-methods.json and model-sha256.json. No prohibited-project or emulator access/operations in this audit.
- A11-05 IN_PROGRESS: verify all13 final-source hashes and exact V1/C8 XML/log/lint evidence. Do not rerun unchanged tests/builds for repetition.

## Investigation checkpoint — 2026-12-28 21:00:50 +07:00 / AFTER BINV-02, BEFORE BINV-03
BINV-02 source/contract/baseline analysis complete; runtime attribution remains unconfirmed. Team1 reference commit 3e4cf706 verified. GET /api/v1/attendance uses raw string equality (routes.py:1760-1804; checkin_repository.py:157-159). Local dd/MM/yyyy passes through sync unchanged into varchar; Server sends ISO. Official reference OpenAPI query/body format: date; generic SyncChange.payload lacks attendance date schema. All 10 examined Android baseline/HEAD blobs match, including audit class (its current guard is an entry worktree change). BEFORE BINV-03: investigate separate Student UPDATE validation, sync response/retry and audit guard; no fixes/tests/API/device operations.


## Investigation checkpoint — 2026-12-28 21:03:24 +07:00 / AFTER BINV-03, BEFORE BINV-04
AFTER BINV-03: source tracing complete; actual cause of two UPDATE incidents UNCONFIRMED without HTTP/body/outbox/server logs. Android serializes photo plus 192D for full payload, profile-only UPDATE excludes media; server rejects malformed photo/no face/invalid vector/duplicate and supports HTTP200 partial failed_change_ids. Existing unstaged audit subject guard at line117 can reject null-subject global save before HTTP (StudentRepository:118-120); preserve, not part of Flash commit, no claim it caused reported sync failure. IMPORTANT reference discrepancy: docs/sync_payload_schema_contract.md v2 says MBF, but actual face_service_client.py:16 DEFAULT_FACE_MODEL=r50 and sync uses constant. No model integration/change authorized. BEFORE BINV-04: write evidence-based Vietnamese report, proposals/read-only verification commands, then final preservation checks.

## Investigation checkpoint — 2026-12-28 21:08:48 +07:00 / AFTER BINV-04, COMPLETE
BINV-01..04 COMPLETE for authorized investigation scope. Report FLASH12_BUG_INVESTIGATION.md created with exact Team1 provenance, file/method/line evidence, baseline comparison, ownership, proposed fixes/tests, read-only operator commands and runtime gaps. F12-BUG-01 source mechanism confirmed; pre-existing Android date/sync behavior, no Flash regression evidence. Student UPDATE incident cause unconfirmed. Final checks: HEAD ad86278 / branch preserved, index empty, backend/model diff empty; only pre-existing audit guard differs under app/. Guard/R50 SHA match recorded values; all30 extracted text hashes match manifests. No new tests/API/SQL/device operations or production changes. Await user decision before fixes; obtain sanitized runtime evidence and Team1 contract clarification. Official Server12/physical-camera blockers remain.

## Android bugfix authorization — 2026-12-28 21:19:02 +07:00
Latest user now authorizes scoped Android date bugfix implementation. This supersedes investigation-only restrictions above. Follow FLASH12_BUGFIX_CHECKPOINT.md and FLASH12_BUGFIX_RESUME_PROMPT.md; preserve all prior edits and pushed HEAD. BF01 complete, BF02 in progress; no production edits yet.
