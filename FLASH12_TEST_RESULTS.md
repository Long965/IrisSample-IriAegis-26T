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

# Flash 12 test results

Last updated: 2026-12-28 21:08:48 +07:00

## Current evidence summary — 2026-12-28 14:45 +07:00
| Invocation | Scope | Result | Counts / duration |
|---|---|---|---|
| B1 baseline | Existing targeted unit tests, untouched f594961 | FAIL | 29PASS/1FAIL/0SKIP; 1m44s combined build/test command; missing AlertDialog at ServerFaceRequest:210 |
| B2 baseline | Debug build/lint | PASS | 16s; lint0errors/722warnings |
| V1 integrated | FULL unit suite + Debug/QA build/lint | PASS | 173suites,1296PASS/0FAIL/0ERROR/0SKIP; combined13m34s |
| C8 final source | Affected Flash/Liveness/gate tests + Debug/QA build/lint | PASS | 10suites,66PASS/0FAIL/0ERROR/0SKIP; combined38s; includes51 new Flash tests |
| Real Server12 / physical camera / instrumentation | External acceptance | NOT_RUN / BLOCKED | No real-server contract or physical camera/deployment proof |

V1 predates the final two legacy isFinishing guards/one test; C8 validates affected code after that edit. Counts are separate runs and MUST NOT be summed/relabelled as a new full suite. Earlier baseline missing-dialog failure did not reproduce in V1 (unchanged feature14/14 PASS); root cause unverified, no outside-Flash repair claimed. Final Debug lint0errors/722warnings has no issue-signature changes from baseline; QA0errors/730warnings has no QA baseline comparison. No synthetic/JVM/mock result certifies physical anti-spoofing.

Record each invocation separately with command, timestamp, suite, counts, duration, logs and verified/unverified causes. Never equate synthetic/mock results with physical anti-spoofing or official server acceptance.

## Post-integration bug investigation — start
- Investigation only; no new build/test/device/API/database execution yet. User reports unfiltered3 records, ISO-date filter2, display-date filter1, twice reproduced with PostgreSQL comparison; those runtime observations are user-reported pending raw evidence.
- V1/C8 results do not prove mixed-date filter correctness or acceptance of solid-color student face images. Date bug and Student UPDATE issue must be evaluated separately. Existing entry worktree edits are preserved; no production fixes authorized.

## Baseline f594961 — 2026-12-28
- Build, unit tests, targeted regression, lint: NOT_RUN (preflight in progress).
- PASS/FAIL/SKIPPED counts: not available; no suite invoked.
- Artifacts: none.

## After integration
- NOT_RUN; production code unchanged.

## Physical camera / official server
- NOT_RUN. Must not claim real reflection, anti-spoofing or production server acceptance from emulator/mock tests.

## Baseline invocation B0 — 2026-12-28 ~13:37 +07:00
- Command: `gradlew.bat --offline --console=plain :app:assembleDebug :app:testDebugUnitTest --tests 'com.iritech.irissample.Liveness*' --tests 'com.iritech.irissample.FaceCaptureLiveness*' --tests 'com.iritech.irissample.FaceModelSeparationRobolectricTest' --tests 'com.iritech.irissample.ServerFaceRequestRobolectricTest' :app:lintDebug`.
- JDK D:/App/Android/jbr, SDK C:/Users/USER/AppData/Local/Android/Sdk set in command process.
- Result: BLOCKED by sandbox before build; wrapper attempted download and failed java.net.SocketException Permission denied: getsockopt. Exit 1, ~10 seconds. No tests executed (counts unavailable).
- Log: artifacts/flash12/baseline.log. Verified environmental cause: restricted socket access; no production source edits.
- Same command rerun with required escalation, log baseline-escalated.log, session 72046; IN_PROGRESS as of 13:44, no PASS claimed yet.

## Baseline B1 — 2026-12-28 ~13:42–13:44 +07:00
- Same command as B0, outside sandbox; result exit 1 in 1m44s due to unit test failure. Production source unchanged.
- 30 tests: 29 PASS, 1 FAIL, 0 SKIPPED, 0 errors. Suites: FaceCaptureLivenessGateTest 3/3; FaceCaptureLivenessRobolectricTest 2/2; FaceModelSeparationRobolectricTest 1/1; LivenessFlashChallengeRobolectricTest 6/6; LivenessLogicTest 4/4; ServerFaceRequestRobolectricTest 13/14.
- Existing failure: attendanceUploadsWithoutLocalReferenceAndNeverInsertsAnOnlineResult at ServerFaceRequestRobolectricTest.java:210 (assertNotNull latest AlertDialog after identify.performClick). Missing dialog verified; underlying UI/test fixture cause unverified. Outside Flash scope; untouched.
- Debug packaging completed, but aggregate invocation stopped on tests before final assemble/lint tasks. Do not describe as full unit suite success.
- Logs: artifacts/flash12/baseline-escalated.log; XML preserved artifacts/flash12/baseline-results.

## Baseline B2 — 2026-12-28 ~13:47 +07:00
- Command: `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:lintDebug`, same process JDK/SDK, outside sandbox.
- Result: PASS / BUILD SUCCESSFUL, exit 0, 16s; 47 actionable tasks (5 executed, 42 up-to-date). Unit suite not invoked, test counts N/A.
- Debug APK app/build/outputs/apk/debug/app-debug.apk (341494517 bytes at baseline); lint app/build/reports/lint-results-debug.*. Baseline lint XML copied artifacts/flash12/baseline-lint.xml for issue comparison.
- Log: artifacts/flash12/baseline-build-lint.log. No release signing/config changes; no APK installed.

## Post-integration C1 — core only, before Activity edits
- Command: `gradlew.bat --offline --console=plain :app:testDebugUnitTest --tests 'com.iritech.irissample.flash.*'` (same JDK/SDK, outside sandbox).
- Result: PASS, exit0, 7s; 26 PASS / 0 FAIL / 0 SKIPPED / 0 errors. Suites: palette6, frame5, evaluator8, session7. Gradle 28 tasks, 6 executed.

- Log artifacts/flash12/core-tests.log; generated XML app/build/test-results/testDebugUnitTest.
- Verified: palette/conflicts/generation, RGB/ROI/NV21/rotation, synthetic projection/reference thresholds, frame/order/geometry/numeric validation, timeout/cancel/retry/one-shot results.
- Not verified: Activity/camera/device reflection or real server. Synthetic data is not anti-spoofing acceptance.

## Post-integration C2 — 2026-12-28 14:09–14:10 +07:00
- Command: core pattern plus FlashCaptureActivityRobolectricTest, Liveness*, FaceCaptureLiveness* via testDebugUnitTest. Log artifacts/flash12/activity-tests.log; XML copies activity-c2-results.
- Result: FAIL, exit1, 11s; 48 tests: 41 PASS / 7 FAIL / 0 SKIPPED, 0 XML errors. Core26 and existing Liveness/gate15 PASS. All 7 new Activity fixtures fail in AppCompat lifecycle (FragmentManager uninitialized/destroyed), because test used uncreated Activity then called lifecycle.
- Verified cause: missing test lifecycle initialization; production compiles, test assertions did not reveal a production failure. Fix fixture with isolated AppCompat onCreate and real ActivityController lifecycle, preserving production security gates.

## Post-integration C3 — 2026-12-28 ~14:12 +07:00
- Same focused patterns as C2, now 9 Activity methods; log activity-tests-c3.log. FAIL exit1, 9s; 50 tests, 41 PASS / 9 FAIL / 0 SKIPPED. Test shadow did not extend ShadowActivity, causing ClassCastException in ActivityController.attach before assertions. Correct inheritance, rerun C4. Production unchanged.

## Post-integration C4 — 2026-12-28 ~14:13 +07:00
- Same focused suite, activity-tests-c4.log. FAIL exit1, 10s; 50 tests, 41 PASS / 9 fixture FAIL / 0 SKIPPED. @Direct reflector unavailable on uninstrumented AppCompat.onCreate, NoSuchMethodException. Use standard Java superclass MethodHandles invocation in fixture; no production/security/assertion changes.

## Post-integration C5 — Activity fixture corrected
- Command: `gradlew.bat --offline --console=plain :app:testDebugUnitTest --tests 'com.iritech.irissample.FlashCaptureActivityRobolectricTest'`.
- PASS exit0, 9s; 9 PASS / 0 FAIL / 0 SKIPPED. Log activity-tests-c5.log. Adapter/core/Activity production compilation also successful.
- Real ActivityController lifecycle with isolated AppCompat superclass initialization; full app auth/security/model/camera startup is outside this component fixture. No production security check/assertion disabled. Validates Local/Server dispatch, brightness/keep-screen restoration, delayed exact-once delivery, pause/stop/destroy/surface cancellation, retry isolation and timeout.
- Hardware AE/AWB/sensor behavior remains NOT_RUN; no physical anti-spoofing claim.

## Post-integration C6 — before latest Server compatibility decision
- Command: testDebugUnitTest with flash.* and FlashCaptureActivityRobolectricTest.
- PASS exit0, 11s; 46 PASS / 0 FAIL / 0 SKIPPED: core26 + Activity9 + mock server11. Log server-mocks-c6.log, XML preserved c6-results.
- Mock suite uses interceptors/synthetic byte payloads, no sockets or real server; verifies metadata/fields/order/errors/cancellation, not JPEG decoding or physical reflection.
- User subsequently chose to preserve legacy red/blue Server behavior; dispatch test will change and be rerun. C6 is not final validation for that dispatch.

## Post-integration C7 — 2026-12-28 ~14:24–14:25 +07:00
- Command: same patterns as C6, new compatibility/hardening code and tests.
- PASS exit0, 12s; 50 PASS / 0 FAIL / 0 SKIPPED. Suites: palette6/frame5/evaluator8/session7/server13/Activity11. Log compatibility-c7.log; XML preserved c7-results.
- Confirms explicit Local12/Server baseline red-blue dispatch, exact legacy timings and synthetic optical pass, lifecycle/generation/brightness plus virtual-camera supported AE/AWB lock restoration. Mock client cancellation revokes prior tokens; delayed expiry cannot pass.
- Does NOT certify real camera hardware/physical optics/JPEG decoding/official server. No deployment to existing emulators.

## Final validation V1 — starting
- Planned command `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:assembleQa :app:testDebugUnitTest :app:lintDebug :app:lintQa`.
- Full suite/new builds/lint: IN_PROGRESS, counts unavailable until completion. Log final-validation.log. Baseline known failure remains separately documented; do not fix outside Flash.

## Static compatibility/scope evidence — 2026-12-28 14:27 +07:00
- Official HEAD versus current legacy method bodies (normalized line endings, names excluded): red/blue shift, red/blue optical evaluator and raw face RGB sampler all identical. Phase schedule separately asserted by C7 Activity test.
- `git diff --check` PASS, staged diff empty, backend diff empty. New source-contract endpoint strings occur only inside unused package-private adapter. No R50/model/Gradle/schema/business API modifications.

## Physical device acceptance plan — NOT_RUN / BLOCKED_PENDING_PHYSICAL_CAMERA_TEST
1. With an explicitly approved test-device installation, run Local Mode offline using an authorized test account/reference. Observe randomized3/4-color challenge, valid baseline, one result, then existing passive/object/R50 gates. Confirm no Flash network request or image files are produced.
2. Verify actual front-camera rotation/mirror and face/background ROI at supported orientations/resolutions. Measure display-to-sensor latency and 250ms settling; legacy Camera API supplies only callback arrival time. Verify supported AE/AWB locks and original brightness/keep-screen/camera state restore on success/failure/cancel.
3. Repeat live-face samples in normal/dim/bright rooms and with supported devices. Record anonymized counts/reasons and device configuration without storing personal face samples in repository/checkpoints. Do not tune thresholds to force pass; coordinate any calibration with Team3.
4. Test multiple/no faces, leaving frame, large movement/pose/tracking changes, static photo, replayed display/video, glare and background color changes. Synthetic/mock passes do not establish real rejection/acceptance rates.
5. Pause/stop/back/cancel/retry/surface recreation/destroy during baseline, every color, detection and queued final result. Confirm no old result resumes, no infinite Flash retry, and resources restore before recognition.
6. Separately regress existing enrollment/face verification, QR, teacher attendance/identify, spot check and account switching on approved devices. Server retains baseline red/blue per explicit user instruction; new Server12 remains unactivated pending contract and real-server tests.

Instrumentation/emulator deployments NOT_RUN: no approval to install over mayA/mayB or alter their data/config. No wipe/reset/uninstall/install was performed. Physical optics requires a real camera regardless of emulator orchestration results.

## Final validation V1 — completed 2026-12-28 ~14:40 +07:00
- Command: `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:assembleQa :app:testDebugUnitTest :app:lintDebug :app:lintQa`.
- PASS exit0, BUILD SUCCESSFUL13m34s; 95 actionable tasks55executed/40up-to-date.
- FULL unit suite: 173 XML suites, 1296 PASS / 0 FAIL / 0 ERROR / 0 SKIPPED; summed suite times717.634s. Log final-validation.log; XML copied v1-results (single invocation, not aggregated from prior runs).
- Includes all50 Flash tests and existing liveness/gates, R50/MBF, QR, auth/account, attendance/registration/student/teacher/business unit regressions. This is JVM/Robolectric evidence, not real device inference/physical optics/official-server verification.
- Earlier baseline missing-dialog failure in ServerFaceRequestRobolectricTest:210 did not reproduce (14/14 pass in V1). Feature source untouched, underlying cause unverified; no claim of repairing it.
- Debug APK342176528bytes; QA APK341527326bytes under app/build/outputs/apk/debug and qa. Generated only, never installed.
- Debug lint0errors/722warnings. Issue-signature multiset (id/message/location file, ignoring shifted lines) EXACTLY matches baseline. QA lint0errors/730warnings; QA baseline not run, so no QA delta claim. XML preserved v1-lint-debug.xml/v1-lint-qa.xml.
- Source was stable throughout V1. Next final isolated legacy isFinishing guard/test will be validated with affected tests/build/lint (C8); do not claim V1 ran after that edit or sum separate runs as a full suite.

## Final validation C8 — completed 2026-12-28 ~14:43 +07:00
- Command: `gradlew.bat --offline --console=plain --continue :app:assembleDebug :app:assembleQa :app:testDebugUnitTest --tests 'com.iritech.irissample.flash.*' --tests 'com.iritech.irissample.FlashCaptureActivityRobolectricTest' --tests 'com.iritech.irissample.Liveness*' --tests 'com.iritech.irissample.FaceCaptureLiveness*' :app:lintDebug :app:lintQa`.
- PASS exit0, BUILD SUCCESSFUL38s, 95tasks24executed/71up-to-date. Final source includes two isFinishing guards preventing legacy callbacks after finish-before-onPause, plus one focused test; optical math/timing unchanged.
- XML10suites:66PASS/0FAIL/0ERROR/0SKIP. Core26, server mock13, Activity12 (51 new Flash tests total); existing Liveness/gates15. Log final-guard-c8.log; XML preserved c8-results; lint c8-lint-debug.xml/c8-lint-qa.xml.
- Both final Debug and QA APK builds PASS; no installation performed. LintDebug0errors/722warnings, exact baseline signature multiset match (0added/removed, shifted lines ignored). LintQa0errors/730warnings, no QA baseline. No changes to release signing/security settings.
- Current C8 APKs: app/build/outputs/apk/debug/app-debug.apk342066534bytes (14:43:00+07), app/build/outputs/apk/qa/app-qa.apk342209354bytes (14:43:03+07). V1 APK size entries are historical; Gradle replaced those files with final C8 builds. Separate logs/XML/lint archives remain available.
- Model final14:44 size174383860 and SHA2564c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43 verified. Final13 Java source/test hashes saved artifacts/flash12/final-source-sha256.json; reconcile before reusing these results after another session/edit.
- Conclusion: Local/shared/prepared-client implementation passes relevant component tests/build/lint and recorded full regression. Official Server12 and physical anti-spoofing acceptance remain BLOCKED/NOT_RUN. Full suite not unnecessarily repeated after isolated final guard; no fake aggregated run.

## Investigation checkpoint — 2026-12-28 21:00:50 +07:00 / AFTER BINV-02, BEFORE BINV-03
BINV-02 static inspection complete, no tests/builds/GET/SQL executed. Reported 3/2/1 counts remain user-provided, not reproduced. Baseline-comparison.json shows examined date/database/sync/API blobs equal f594961..HEAD. This is causal source evidence, not a new PASS or acceptance. BEFORE BINV-03: inspect existing source/logs only.


## Investigation checkpoint — 2026-12-28 21:03:24 +07:00 / AFTER BINV-03, BEFORE BINV-04
BINV-03 completed by static inspection only. No new tests or API calls run, no generated vectors/images, no device operation. Solid-color portraits are invalid positive face fixtures; rejection cannot be classified as sync regression without actual failure evidence. Existing reference tests are source evidence only, not executed results. New audit guard is outside prior V1/C8 Flash evidence.

## Investigation checkpoint — 2026-12-28 21:08:48 +07:00 / AFTER BINV-04, COMPLETE
Investigation finished without new build/tests/runtime calls. Source evidence:20 examined baseline/HEAD paths equal; the pre-existing unstaged audit guard is explicitly separate.30/30 selected Team1 reference text hashes verified, audit/R50 preservation hashes match. User-reported attendance3/2/1 and two UPDATE failures remain unreproduced here; no fabricated SQL/log/results. Historical V11296/1296 and C866/66 (51 new Flash) remain separate invocations, not summed, and do not certify these incidents or physical/Server acceptance.
