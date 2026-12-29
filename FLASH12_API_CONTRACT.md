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

# Flash 12 API contract record

Last updated: 2026-12-28 21:08:48 +07:00

## Investigation scope update
The latest request additionally requires attendance date/filter/sync and Student UPDATE contract investigation. Existing Flash-only contract conclusions remain historical and do not establish Team1 attendance API confirmation. Distinguish repository/sample OpenAPI or code from the officially deployed Team1 contract; do not store tokens, personal student records or face/embedding payloads in this document.

## Current confirmation status — 2026-12-28 14:45 +07:00
- Team3 sample contract INSPECTED and mock-tested13/13; Team2 APIs inspected/preserved. Official Team1/3 Flash-only contract NOT_CONFIRMED (user explicitly confirmed absent).
- New Server12 production integration: BLOCKED_PENDING_SERVER_CONTRACT, client UNUSED/package-private. No sample endpoint activation.
- Latest explicit user choice: Server keeps baseline Android red/blue; ONLY Local enables Flash12. Earlier refusal language below is historical/superseded. Do not equate legacy Android Flash with new server-side verification.
- Local/shared components and mock client implemented. Real server acceptance NOT_RUN. Questions and precise observed contract are below; no credentials/biometric examples are stored.
- Validation complete for prepared scope: full V1 unit1296/1296 PASS, final C8 affected66/66 PASS (mock13 included), final Debug/QA build/lint PASS. This does not change the absent official contract or activate the adapter. Next work requires Team1/3 answers below and real-server/physical-camera acceptance.

## Historical initial status — 2026-12-28 (superseded)
- Team 3 reference source: NOT_INSPECTED.
- Team 2 current API: NOT_INSPECTED.
- Team 1 official Flash endpoint confirmation: NOT_PROVIDED.
- Production activation: not authorized by an established contract; analysis pending.

## Fields to verify from source (not a confirmed contract)
- Candidate GET `/api/v1/liveness/challenge`: success, challenge_token, ttl, colors with id/name/hex/rgb.
- Candidate POST `/api/v1/verify-liveness`: entity_id/folder/subject_id if actually required, challenge_token, bbox_x/y/w/h, baseline_file, ordered flash_files, response semantics.
- Authentication, challenge expiry/replay/account-session binding, error/cancellation handling: unknown.

## Required coordination
- Does verify-liveness also perform recognition, attendance or check-in history writes? It must not replace R50 or duplicate attendance.
- What are official Flash-only endpoints, auth, TTL/token/replay/bindings, and how is Flash proof used by existing Team 2 business endpoints?
- How are identity-unknown identify, enrollment, face-login, subject/ticket/session flows handled?

Never put tokens, passwords, secret keys, or biometric samples in these documents. Distinguish observed sample behavior from official confirmation.

## Observed Team 3 source, 2026-12-28 (NOT official confirmation)
- GET `/api/v1/liveness/challenge`, optional entity_id query: success true, opaque UUID challenge_token, ttl 65 seconds, colors 3/4 entries with id/name/hex/rgb. Tokens held in server RAM, single-use; optional entity binding, minimum elapsed 1.2 seconds. No endpoint auth dependency visible in this sample.
- POST `/api/v1/verify-liveness`: required entity_id and baseline_file; folder defaults students; subject_id/token/bbox/ordered flash_files; legacy red/blue and optional deepfake frames. Token consumed before image validation; expired/used/mismatch/too-fast gives 403, count/dimensions 400, negative optical result can be HTTP 200 success false.
- Sample endpoint also checks database account/photo, runs passive/object/deepfake models, MobileFaceNet matching and attendance. BLOCKED_PENDING_SERVER_CONTRACT: unsafe to treat this as a Flash-only endpoint for official Team 2 flows.

## Team 2 source / gate
- SyncApiService currently has POST api/v1/attendance/face and api/v1/attendance/face/identify with their existing multipart business fields; ApiService/auth modules cover face login and student requests. No Flash challenge/proof API observed or confirmed.
- Existing server URL policy is SyncApiFactory.normalizeAndValidateBaseUrl; existing OkHttp auth/token refresh must be reused/injected once official Flash auth is known. Do not copy demo LAN URLs, add tokens to logs, disable TLS or change current business methods.
- Source main.py 194–223 saves successful student liveness into checkin_history; lines 888–900 match MobileFaceNet. Sample success/is_matched is a combined result, NOT a standalone Flash proof.
- Prepared client will remain isolated/package-private and exercised only with mocks; no Activity activation until confirmation. Server capture requiring Flash must explicitly refuse pending contract rather than silently use local Flash or skip it. This prevents complete server face verification until contract is resolved; existing API/business implementations are preserved.
- Confirmation question presented to user at 13:44 +07:00. Need endpoint/fields/auth/proof consumption and identity-unknown/enrollment/login/account/subject/ticket bindings. No confirmation received yet.

## User response — 2026-12-28
User explicitly confirmed no official API confirmation from Teams 1/3. Continue Local, shared Flash components, source-contract server client/mock tests; do not activate unconfirmed endpoints or replace R50/write duplicate attendance. Actual server integration remains BLOCKED_PENDING_SERVER_CONTRACT. Business/API/database/backend/web implementations must remain preserved.

## Explicit compatibility decision (latest, overrides earlier Server refusal)
User chose to retain the existing baseline Android red/blue Flash in Server flows and enable the new 12-color implementation ONLY in Local Mode. Preserve official baseline red/blue math/timing as a separate compatibility path. This does NOT validate Server12 or activate sample endpoints, and is not an automatic fallback after Server12 errors. Do not label legacy Android red/blue as server-side Flash verification. Actual Server12 integration stays BLOCKED_PENDING_SERVER_CONTRACT.

## Prepared client evidence and constraints
- FlashServerClient is package-private and unused by Activity/factories. Constructor accepts an explicit HTTPS origin and injected configured OkHttp transport/executor/monotonic clock. No default/demo URL, auth field invention or TLS changes; reuse official auth policies when integration is confirmed. Automatic retry/redirects disabled for one-use uploads.
- Strict source challenge: true boolean success, nonempty string token, integer ttl1..65 anchored to request start (conservative), exactly3/4 canonical RGB/HEX colors with unique nonconflicting IDs; name required. Sample minimum1.2s age, expiry, optional entity binding and one-use semantics enforced. cancelAll revokes locally issued challenges and queued callbacks.
- Multipart exactly entity_id/folder/challenge_token/bbox_x/y/w/h/baseline_file, optional subject_id, repeated ordered flash_files. Owned memory buffers (local5MiB/image bound), no image files deleted during request. No deepfake/legacy/extraneous fields emitted by prepared adapter.
- Combined response accepts only typed success/is_matched and finite metrics.shift_score for a positive combined result. HTTP200 alone never passes. CombinedResult is NOT standalone Flash proof/R50/attendance acceptance. C7 13 mock tests PASS; official real-server test NOT_RUN.

## Questions Teams 1/3 must resolve before activation
1. Official Flash-only challenge and verify URLs, version, method, request and response schema; does verify have ANY recognition/attendance/logging side effect?
2. Authentication/token refresh requirements and permitted client URL/TLS policy; account-switch cancellation semantics.
3. Challenge token shape, TTL origin/units, single-use timing, minimum capture interval, retry/error rules and replay protection enforced by server.
4. Binding to authenticated account/device/camera session and selected subject/ticket/attendance session; what is the identity-unknown identify contract?
5. Which image representation, dimensions/orientation/mirror, bbox definition/fixed or per-frame ROI, JPEG quality/limits, color metadata/order and timestamps are required?
6. Does Flash verification issue an opaque proof? How do existing attendance/face[/identify], QR check-in, face registration and teacher face-login consume it atomically without duplicate attendance or changing R50?
7. Are failure codes/statuses and positive proof fields stable? How are expired/used/mismatched tokens distinguished from optical rejection, cancellation, unauthorized accounts and network ambiguity?
8. What real endpoint/test environment, fixtures, expected calibration and coordinated physical-camera acceptance are approved? No biometric/credential examples should enter checkpoints.

## Validation update — 2026-12-28 14:41 +07:00
V1 full1296/1296 tests, Debug/QA builds and lint PASS; mock13/13 included. This adds no official contract/live-server confirmation. Explicit Server baseline compatibility remains; new client unused. Final minor legacy callback finishing guard is being validated separately; endpoint activation stays blocked.

## Final status — 2026-12-28 14:45 +07:00
C8 final source/build/lint and66 affected tests PASS, including13 source-contract mocks. Final production search found no FlashServerClient construction; observed sample endpoint paths exist only in the unused adapter. Explicit baseline Server compatibility preserved; F12-011 remains BLOCKED_PENDING_SERVER_CONTRACT. Read the eight coordination questions above before any activation. Do not introduce recognition/attendance side effects, replace R50, invent proof fields or change database/business APIs to force compatibility.

## Investigation checkpoint — 2026-12-28 21:00:50 +07:00 / AFTER BINV-02, BEFORE BINV-03
Team1 3e4cf706 reference (not deployment confirmation): GET /api/v1/attendance (root alias /attendance) accepts date/checkin_date, OpenAPI declares format: date, but runtime code compares unchanged strings. AttendanceCreate.checkin_date is format: date; generic sync payload has additionalProperties without per-table date constraint. Need shared ISO wire policy, legacy-date compatibility and authoritative deployed revision. Student sync contract v2.0 explicitly validates portrait/192D and derives 512D/model only server-side; review pending, no Android R50 migration authorized.


## Investigation checkpoint — 2026-12-28 21:03:24 +07:00 / AFTER BINV-03, BEFORE BINV-04
UPDATE contract source clarification: actual 3e4cf706 face_service_client.py:16 DEFAULT_FACE_MODEL is r50; _process_student_offline_photo passes and verifies that constant. Earlier MBF wording is from v2 document/comments, not active model proof. Team1 must reconcile docs/source/deployment. POST /api/v1/sync/push can return HTTP200 with failed_change_ids/error_message (per-item rollback), while whole validation error can be422; HTTP200 alone is not UPDATE PASS. Missing actual response prevents choosing invalid image/no-face/vector/LWW/transport cause.

## Investigation checkpoint — 2026-12-28 21:08:48 +07:00 / AFTER BINV-04, COMPLETE
Investigation handoff complete: see FLASH12_BUG_INVESTIGATION.md sections3/4/6. Team1 must confirm deployed revision/endpoint, canonical ISO date on sync and REST with legacy compatibility, overnight class-day semantics, validation/query aliases, per-item rejection evidence and actual R50 versus stale MBF documentation. No Flash Server12 contract confirmation inferred from attendance source. BLOCKED_PENDING_SERVER_CONTRACT retained; no sample endpoint activation.
