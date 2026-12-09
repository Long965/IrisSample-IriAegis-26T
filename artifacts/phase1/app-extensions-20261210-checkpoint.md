## Final Android extensions handoff — 2026-12-10

Status: CLOSED. Delivery: READY_FOR_USER_DEVICE_TEST. Implemented the user-approved Android app scope without new/changed backend APIs: Local group candidate camera/review followed by mandatory individual liveness; supervised front-camera kiosk with TTS only after committed attendance; foreground GPS/Wi-Fi/BOTH settings and gates; existing online report pagination with four UTC weekly charts and explicit ABSENT-only adjustable advisory warnings/reviewed external email; and approved Local controlled exceptions on the teacher device with photo/reason, review, immutable decisions and transactional local mutation audit. FACE_UPDATE approval opens the existing protected edit/re-enrolment flow and never replaces a template itself. Manual attendance exceptions are visibly manual, same-day, scoped and duplicate/context checked. Course navigation is under Công cụ điểm danh; analytics is linked from course sessions.

Verification:103 unique targeted JVM/Robolectric cases/14 suites PASS,0 unresolved failures/errors/skips, reconciled from the100-case affected run and final12-case Context/Group/Reference rerun (overlap is not added twice). This is not a full-suite invocation. Final delivery invocation exit0, BUILD SUCCESSFUL2m8s; assembleDebug/lintDebug PASS,0 lint errors/681 warnings. A new lifecycle test exposed a null camera preview surface (12-case run/2 failures); production waits for surface creation, both failing cases now pass. Failure evidence retained. Initial native-memory worker/daemon failures and missing-SDK attempt remain in their original logs; none counted as PASS.

Evidence: artifacts/phase1/extensions-20261210-summary.json, -current-case-evidence.json, -initial-results/, -delivery-results/, -surface-red-results/, -delivery-lint.xml, -delivery.log/.exit.txt and -delivery-source-manifest.json. All23 affected production files checked unchanged after the final run. APK app/build/outputs/apk/debug/app-debug.apk SHA256 e80c65b308265678e6f746d47dd99e7f2ff5c1d82eae91c775a37637c8117e59, 162868730 bytes; existing debug config includes ARM and x86 ABIs, no new dependency/model/threshold change. Built from the shared worktree with prior WIP preserved, not an isolated commit artifact.

Limits/user next action: docs/harness/USER-DEVICE-TEST.md has the explicit new-feature checklist. Camera orientation/group matching, actual liveness/anti-spoof, GPS/Wi-Fi permission/OEM behavior, Vietnamese TTS, UI/accessibility/performance and live backend/email delivery NOT RUN on a device. Real Iris remains MISSING/BLOCKED on the existing SDK/license/hardware/integration limits; Face is not Iris. Classroom policy checks the teacher device only and is not enforced by the server or proof of each remote Student presence. Exception requests are Local on the teacher device, not cross-phone Student submission. No static group photo authorizes bulk biometric success and no2–3s performance claim. No emulator/device launch/install/operate/stop, production data writes, user-process stop, backend changes, commit/push or global configuration changes performed. No Gradle wrapper/test worker observed after completion. Temporary project compaction key was absent; other config preserved. Historical checkpoints below retain their original verdicts and are superseded by this final handoff for this scope.

# App extensions — 2026-12-10

Status: IN_PROGRESS. Current branch feature/android-assistant-group-face-20261209.
Preserve assistant/search and existing group matcher/repository source. No device
operations, backend/API changes, model/threshold changes or new commit/push in
this continuation. Earlier branch push did not authorize arbitrary future pushes.

User requested group camera with boxes/candidate scores, continuous supervised
kiosk/TTS, advisory early warning/trends and reviewed email, plus classroom
GPS/Wi-Fi signals. Decisions: supervised teacher mode may omit Student password,
but per-person liveness/anti-spoof remains mandatory. Static photos do not prove
liveness or authorize automatic group writes.20% is editable advisory, never a
claim of exam exclusion. Existing email permission/API or user-reviewed draft.

Implemented context gate source: AttendanceContextPolicy, Guard and Activity,
context_strings.xml; foreground-only settings from course student list/session
screen, private configuration scoped to account/server/mode/course. GPS freshness
uses monotonic time <=30s, accuracy <=100m and <=radius plus conservative margin,
mock fixes rejected. BSSID must be a real available value; OFF/GPS/WIFI/BOTH,
no fallback. OFF is default to preserve current workflows. Existing manifest
already declared fine/coarse location and Wi-Fi state. Added no background access.
Settings only for currently authorized staff; no invented Student self-check-in.

Gate inserted before local AttendanceRecorder, online ServerFaceRequest checkIn,
session OPEN and face submissions. UI checks at camera entry/return to explain
denial instead of claiming success. Device-local check does not secure the server,
cannot establish remote Student device location or each group member's location,
and cannot resist a modified client. GPS/BSSID is supplementary to identity/liveness.
No raw location/BSSID copied to reports or logs.

Verification session6347 running, log context-20261210-initial.log, exit pending.
Focused Context/AttendanceReference/ServerFaceRequest/AttendanceSession tests,
assembleDebug/lintDebug requested. ContextPolicy unit tests and ContextRobolectric
settings/identity/account separation/no-write tests added. Do not claim PASS until
results known; check actual worker before new builds. No device/GPS/Wi-Fi acceptance.

Still required: finish context verification and checkpoint; group camera/2–5 face
pipeline/overlay/review and per-person liveness handoff; supervised kiosk with
TTS only after durable successful record, no auto retry of uncertain writes;
analytics from authoritative denominators, exact paging/scope, configurable
advisory and reviewed email. Existing session reports already have pie charts;
do not present these as newly added. Trend/risk must distinguish UNRECORDED from
ABSENT and never infer absence from missing local daily records.

## Implementation checkpoint — 2026-12-10
GroupFaceActivity now provides local rear-camera capture, up to five face candidates, existing MBF512 alignment/matching, annotated preview and mandatory per-person FaceCapture liveness before the transactional writer. Supervised kiosk switches automatically to liveness only for one clear candidate, stops on cancellation/error and speaks only after a successful write. No static-photo bulk bypass. Analytics Activity uses existing online session reports, validates every page/filter and rejects duplicates/incomplete results, displays four UTC weeks and explicit ABSENT-only advisory warnings, opens a reviewed external email draft. No backend changes. Foreground GPS monitors added to visible attendance/liveness screens, removed on pause.
Verification IN_PROGRESS: first context invocation failed from native-memory Gradle daemon crash; retry31941 encountered native-memory test worker failures. No assertion/build/lint PASS inferred. Source continues to be reviewed; preserve failure logs. Device/real Iris NOT RUN.

## Local controlled exceptions — approved 2026-12-10
User explicitly selected Local on teacher device because no exception API exists and backend changes remain forbidden. Implemented a staff-scoped request/review Activity and immutable request/decision tables, private bounded thumbnail evidence + SHA256, reasons, course/student/date and decision actor/notes. Submit/approve/reject append existing local mutation audit metadata only (no photo/reason payload). Manual attendance approval and decision/audit are one business transaction, preserve membership/context/duplicate checks and same-day restriction; no biometric success claimed. FACE_UPDATE approval opens existing protected edit/re-enrol flow and never replaces a template itself. Existing face-save audit remains separate. Not a Student cross-device feature. Verification pending, no production DB/device operation performed.

## Verified affected JVM checkpoint — 2026-12-10
Initial current implementation test invocation terminal exit0 BUILD SUCCESSFUL3m11s:100 cases/14 suites,0 failures/errors/skips. XML and suite counts in extensions-20261210-initial-results/ and -initial-summary.json; log -tests.log. Tests cover GPS/Wi-Fi policy and local writer, group membership/dedup/context, paged report validation, exception atomic rollback/audit, existing session/face/liveness/audit. This is headless, not actual camera/liveness/device evidence. Initial explicit-SDK assembleDebug PASS1m2s. Final source changes after that verification are only compact StudentList tools navigation and shorter group help; new navigation test plus rebuild/lint running in extensions-20261210-final.log (check actual worker before any next build). Production final23-file manifest saved before final run. Final acceptance remains pending terminal result; no new API/device/production DB actions or commit/push.

Final review found kiosk/group camera mismatch: FaceCapture uses front camera, so kiosk now opens front camera while manual group preview retains rear; switch invalidates old preview callbacks and uses appropriate front display rotation. This late source change requires a final rebuild and affected regression after the currently running menu/build/lint invocation completes. Actual camera orientation/performance remains NOT RUN/device-deferred.

## Final review follow-up — 2026-12-10
Late source fixes: kiosk front-camera alignment with existing liveness, old preview callback invalidation on camera switch, capture-button recovery after foreground return/write, block verification while busy, and direct fine-location permission guard in settings locate(). Added two headless group Activity lifecycle/mismatched-result tests; compact course tools-menu navigation test also added. Current extensions-20261210-final.log invocation predates these late changes; do not use its APK/test result as exact final-source evidence. Await its terminal result, preserve results/lint, then run final selected Context/Group/Reference classes + assemble/lint using extensions-verified-memory.init.gradle. That init limits class scanning as well as heap (the previous forkEvery=1 created workers for excluded classes). No device operation, user-process stop, backend modification or commit/push.

Exact-source selected-class run -verified.log terminal exit1:12 cases,2 Group Activity failures from null SurfaceHolder surface on onResume before surface creation; other10 cases passed. Preserved XML in extensions-20261210-surface-red-results/. Fixed production openCamera to wait for non-null valid surface, matching the asynchronous Android lifecycle. No test bypass or device operation. Final retry required after source hash refresh.
