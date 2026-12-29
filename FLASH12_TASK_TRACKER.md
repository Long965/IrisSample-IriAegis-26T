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

# Flash 12 task tracker

Last updated: 2026-12-28 21:08:48 +07:00

| ID | Task | Status | Evidence / remaining work |
|---|---|---|---|
| F12-001 | Preflight | DONE | Branch/HEAD, clean source/staging, both ZIPs, R50 size/SHA, JDK/SDK/wrapper verified |
| F12-002 | Baseline build/test/lint | DONE | Build/lint PASS; targeted baseline 29 PASS / 1 existing FAIL, details in test results |
| F12-003 | Reference analysis and exact Flash edit scope | DONE | Exact edit scope and port decisions in checkpoint; source confirms recognition/attendance coupling |
| F12-004 | Palette and secure challenge generator | DONE | Exact palette/all conflicts, 10k generation, adversarial shuffle, immutable validation tests PASS C1 |
| F12-005 | Local reflection evaluator and ROI | DONE | Core ROI/NV21/rotation/reference projection and failure tests PASS C1; physical validation separate |
| F12-006 | Camera capture | DONE | Flash buffer-bound capture/rotation/cleanup implemented and compiles; C5 component tests PASS; physical validation separately blocked |
| F12-007 | Flash session controller | DONE | Core C1 and Activity lifecycle C5 PASS; generations/timeouts/cancel/reset/exact-once results |
| F12-008 | Local integration | DONE | Local12 uses existing active/passive/object/recognition gates; C8 affected66 PASS, final Debug/QA builds/lint PASS; physical acceptance separate |
| F12-009 | Server challenge client | DONE | Isolated observed-source adapter, strict challenge/expiry/token validation; C7 mocks PASS, no production activation |
| F12-010 | Server multipart and contract tests | DONE | 13 mocked contract/error/cancel tests PASS C7; in-memory ordered uploads, no real server acceptance |
| F12-011 | Production server integration | BLOCKED | BLOCKED_PENDING_SERVER_CONTRACT; source sample combines MobileFaceNet and checkin_history writes; awaiting confirmation |
| F12-012 | Targeted/full unit regression | DONE | V1 full1296/1296 PASS; after final isolated guard C8 affected66/66 PASS. Separate invocations, no aggregated full-run claim |
| F12-013 | Final build/test/lint and Git scope review | DONE | Final C8 Debug/QA build/lint PASS; Debug0errors/722warnings unchanged, QA0errors/730warnings; scope/model/staging reviewed |
| F12-014 | Handoff/checkpoint/resume prompt | DONE | Six docs updated14:45; source inventory/hash manifest/artifact paths and blocked next steps recorded |
| F12-015 | Physical camera and real reflection acceptance | BLOCKED | BLOCKED_PENDING_PHYSICAL_CAMERA_TEST; synthetic/virtual camera tests cannot certify real optics/anti-spoofing |

Overall: Local/shared/mock-client implementation and review completed; NOT fully DONE because real Server12 integration and physical camera acceptance remain blocked. Latest explicit user decision preserves Server baseline red/blue and enables Flash12 only in Local. No staging/commits/remote/branch/device changes.

## Phase11 final audit

| ID | Audit group | Status | Evidence |
|---|---|---|---|
| A11-01 | Git scope, untracked files and sensitive data | DONE | Correct branch/HEAD, no staged changes,19 expected text candidates; no secret signature/binary payload found |
| A11-02 | Local palette/generator/frame/lifecycle/gates | DONE | Final source/ZIP reviewed; no bypass/serious new defect found; physical/latency limitations retained |
| A11-03 | Server baseline and inactive Flash12 client | DONE | Four legacy bodies and timing match; no production client construction/sample endpoint call path |
| A11-04 | Protected files/model preservation | DONE | R50 expected/LFS SHA and size match;62 protected text files +14 Activity method hashes match HEAD |
| A11-05 | V1/C8 XML/log/source manifest | IN_PROGRESS | Verify13 source hashes and each archived run independently; no unnecessary rerun |
| A11-06 | Final audit report and resumable handoff | NOT_STARTED | GO/NO-GO separate from official acceptance; no Git mutation |

## Post-integration bug investigation — latest authorized scope

Phase11 audit is paused by the user's new investigation request. No production or data fixes are authorized; preserve pushed HEAD ad86278 and existing uncommitted edits.

| ID | Work group | Status | Evidence / remaining work |
|---|---|---|---|
| BINV-01 | Git/checkpoint/log/contract inventory | DONE | HEADad86278 matches local origin; entry subject guard and TEST_RESULTS blank line preserved; no raw runtime proof available |
| BINV-02 | F12-BUG-01 date paths, contract and baseline causality | DONE | Team1 3e4cf706 raw equality + mixed date passthrough confirmed; Android paths unchanged from f594961; runtime deployment/SQL caveat retained |
| BINV-03 | Separate Student UPDATE rejection investigation | DONE | Source/contract/log inventory complete; incident cause UNCONFIRMED_PENDING_RUNTIME_EVIDENCE; portrait/vector validation, partial failure and existing guard distinguished |
| BINV-04 | Investigation report / resumable checkpoint handoff | DONE | Report and all six checkpoints complete; HEAD/index/backend/model/source preserved; no implementation |

## Investigation checkpoint — 2026-12-28 21:00:50 +07:00 / AFTER BINV-02, BEFORE BINV-03
BINV-02 DONE for available source/contract/baseline evidence; deployed endpoint/revision, scoped responses and anonymized SQL still missing. BINV-03 IN_PROGRESS: Student UPDATE separate from F12-BUG-01; examine image/face/vector rejection versus transport, LWW and pre-existing worktree audit guard. BINV-04 pending.


## Investigation checkpoint — 2026-12-28 21:03:24 +07:00 / AFTER BINV-03, BEFORE BINV-04
BINV-03 DONE for source/log inventory; incident root cause remains UNCONFIRMED_PENDING_RUNTIME_EVIDENCE. BINV-04 IN_PROGRESS report and final checkpoint/preservation verification. No fixes authorized. Track Team1 docs MBF versus source R50 discrepancy separately; do not replace Android R50.

## Investigation checkpoint — 2026-12-28 21:08:48 +07:00 / AFTER BINV-04, COMPLETE
BINV-04 DONE: FLASH12_BUG_INVESTIGATION.md complete; source/hash/Git preservation verified and six checkpoint files updated. Runtime attribution remains open evidence collection, not unfinished source investigation. No fix implemented or authorized. Phase11 remains paused; no final-audit report or acceptance claim.
