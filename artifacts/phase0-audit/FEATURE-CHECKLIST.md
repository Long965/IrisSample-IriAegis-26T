# Feature Checklist — đối chiếu yêu cầu

Đây là checklist kế hoạch, không phải danh sách PASS. Trạng thái kỹ thuật và kết quả kiểm thử tách biệt. `CHƯA CHẠY` là chưa thực thi case trong Phase 0; `BẰNG CHỨNG CŨ` là evidence từ công việc trước, không chứng minh toàn module.

## Đối chiếu hiện tại — 2026-12-06

Current disposition: READY_FOR_USER_DEVICE_TEST; workflow CLOSED. All51 feature IDs are reconciled in [the current matrix](../phase1/p6-final-acceptance-reconciliation.md). [Final actual evidence](../phase1/p6-final-verification-handoff.md): Android853 tests, build/lint exit0,0 lint errors/660 warnings; backend189 tests +33 subtests PASS SQLite/mock. [User checklist](../../docs/harness/USER-DEVICE-TEST.md) retains NOT RUN device/live-runtime acceptance; real Iris MISSING/BLOCKED. Audit rows and dated checkpoints below are historical, superseded for affected implementation status by the current matrix.

## Bảng audit và lịch sử checkpoint

| ID | Yêu cầu | Hiện trạng audit | Phase | Bằng chứng/gate cần có |
|---|---|---|---|---|
| G01 | Giữ kiến trúc, DB và SDK đang dùng | IMPROVE | Tất cả | Baseline/hash; không source diff Phase 0; regression sau từng phase |
| G02 | Không commit/push/reset khi chưa yêu cầu | EXISTING trong Phase 0 | Tất cả | Handoff và git status; chỉ tạo báo cáo |
| G03 | 3 role, không dynamic permission | IMPROVE / IMPLEMENTED Student principal; acceptance incomplete | 1–2 | Separate linked Student principal and own-data API; Android memory-only Student session excludes staff cache/sync. Backend73/73, HTTP136/136 and selected Android49/49 PASS; device role E2E NOT RUN. Approved Super Admin provisioning/reset API and Android form implemented; student-account-management-low-memory*:18/18 headless + build/lint PASS (0 errors/652 warnings), PostgreSQL management runtime BLOCKED; no new staff permissions |
| S01 | Student login/self profile/sửa trường cho phép | IMPROVE / IMPLEMENTED login/contact edit and Super Admin provisioning/reset; runtime acceptance incomplete | 2 | User approved email/password, Super Admin provision/reset, contact-only self-edit. PATCH /student/me whitelist and Android contact editor implemented; student-contact-edit*:16/16 headless + build/lint PASS (0 errors/651 warnings). New backend contact regressions authored, PostgreSQL runtime BLOCKED (Docker unavailable). Login/me/reset prior isolated evidence remains; no offline Student login/default credentials, SMTP/device acceptance NOT RUN |
| S02 | Student môn học/lịch/history/statistics | IMPROVE / IMPLEMENTED own courses/schedule/history; MISSING session statistics | 2–4 | Principal-derived own-data projections and bounded pagination; history retained after withdrawal, no caller student ID. Android course/history pagination retains separate page state across tab/recreation/retry. Backend73/73 and Android49/49 focused PASS; evidence student-self-backend* and student-page-continuity*. Statistics await M3 implementation; multiple sessions/day and opening roster snapshot approved, remaining lifecycle/correction policy awaits user; raw legacy dates are not session denominators. Device acceptance NOT RUN |
| S03 | Student xem Iris và xác thực điểm danh | MISSING / BLOCKED | 2–3 | SDK/hardware gate, identity/consent; không dùng face flag |
| A01 | Admin CRUD môn thuộc phạm vi | IMPROVE | 1/3 | Create/assigned/reassignment/direct API negative tests |
| A02 | Admin xem/thêm/sửa SV | IMPROVE / NEED CONFIRMATION scope | 1–2 | Whitelist PII/field; không sửa profile ngoài phạm vi |
| A03 | Admin gán/gỡ SV, CSV | IMPROVE | 1–2/5 | Ghi danh không tạo hồ sơ trùng; withdraw giữ history |
| A04 | Admin Iris/quality/duplicate/reenroll | MISSING runtime Iris / BLOCKED | 3/6 | Thiết bị thật, không đổi ngưỡng, scope và audit |
| A05 | Admin tổ chức buổi/kết quả/history/report/export | IMPROVE / MISSING session | 1/3/5 | Session API + unique + roster + export scope |
| A06 | Admin demo và hồ sơ cá nhân | IMPROVE / BUG isolation | 1/4 | Demo không ghi dữ liệu chính thức; own profile |
| A07 | Cấm Admin quản trị Admin khác/global erase/config/backup | BUG/GAP API và boundary | 1 | 401/403, không đổi DB cả khi gọi trực tiếp/sync |
| SA01 | Super Admin quản lý toàn SV/môn/GV/phân công | IMPROVE | 1/3/5 | Scope, account lifecycle, data retention |
| SA02 | Cấu hình/backup/restore/giám sát/audit | IMPROVE / MISSING audit | 1/5/6 | Restore concurrency/cross-server, audit không secret |
| UI01 | Typography/spacing/card/button/dialog/field/icon/header | IMPROVE | 4 | UI review 320/360/411dp, font scale và dark/theme nếu hỗ trợ |
| UI02 | Loading/empty/error/success/validation/keyboard | IMPROVE | 1–5 | Lifecycle, slow/offline/error cases; không cắt/đè CTA |
| UI03 | Navigation/tap liên tục/scroll state | IMPROVE | 2/4/6 | BẰNG CHỨNG CŨ 5 navigation tests; cần E2E mới |
| DS01 | Dashboard Student đủ thông tin cá nhân/lịch/môn/thống kê/Iris | MISSING | 4 | Aggregate thật theo Student principal |
| DS02 | Dashboard Admin môn/SV/Iris/buổi/report | IMPROVE counts implemented / MISSING sessions and verified Iris | 4 | Actual distinct active enrollment and course counts in own courses; dashboard-publication-guard35/35 headless + build/lint PASS; publication-role guard verified; device NOT RUN |
| DS03 | Dashboard Super Admin tổng thể/GV/audit/config | IMPROVE counts implemented / MISSING remaining aggregates | 4–5 | Actual global courses, active profiles and ADMIN-role accounts; dashboard-publication-guard35/35 headless + build/lint PASS; audit/session/verified Iris incomplete, device NOT RUN |
| SL01 | SV tìm tên/mã, phân trang, total/result count | IMPROVE | 2/6 | Background scoped list/attendance snapshot, retained pending-load query/page, identity revocation guards; student-list-background.log: 57 focused JVM tests/build/lint PASS; device/performance baseline deferred; SQL paging/index work remains |
| SL02 | SV tap avatar/tên/xem chi tiết, Iris status, số môn | IMPROVE | 2 | Detail route theo stable ID và scope; số môn theo quyền ADMIN/SUPER_ADMIN; Iris hiển thị chưa có dữ liệu xác nhận, không suy từ face. Headless metadata 44/44 PASS; UI/Iris thực NOT RUN |
| SL03 | Filter môn/Iris/attendance; sort | IMPROVE / MISSING một phần | 2 | Stable-ID course filter + search/sort before paging, rotation/refresh and removed-course fallback; student-course-filter.log: 34 focused headless JVM cases/build/lint PASS. Attendance ISO/legacy date normalization, exact course/day boundaries, duplicate rows and recreation verified in student-attendance-date-green*: 38 focused headless cases/build/lint PASS (0 errors / 650 warnings); corrected RED preserved. Iris/session filter and device acceptance remain incomplete |
| SL04 | Multi-select and batch subject enrollment | IMPROVE / IMPLEMENTED; DEVICE ACCEPTANCE PENDING | 2 | Global stable-ID selection and scoped atomic batch implemented; API23 listener fixed. Explicit 0/1/20/21/10000 batch boundaries, exact memberships and full profile preservation verified: 59/59 focused headless tests, assembleDebug and lint PASS (0 errors / 650 warnings). Evidence student-batch-boundaries*; headless scale checks are not a device performance baseline; device acceptance deferred |
| SD01 | Four-tab student profile | IMPROVE / IMPLEMENTED staff and read-only self-service; session metrics incomplete | 2-3 | Staff repository 5 + lifecycle/history 9 headless cases PASS in profile-history-filter-recovery-test-results (33 focused total); scoped theme, stable-ID course/withdrawn history, mixed dates and pagination verified. Student own profile/courses/history/Iris-unavailable screen and session isolation implemented; student-page-continuity*:49/49 selected headless cases PASS (9 own-screen), build/lint PASS (0 errors/650 warnings). Student contact edits and Super Admin provisioning/reset implemented (bounded verification in ledger); session statistics, backend management runtime, device and real Iris acceptance incomplete |
| SD02 | Iris metadata mắt/quality/time/duplicate/consent/audit | MISSING / NEED CONFIRMATION | 3/5/6 | SDK capability thực; template/vector không xuất UI/log |
| SD03 | Gỡ môn khác xóa toàn hệ thống, giữ history | BUG / NEED CONFIRMATION erase | 1 | Withdraw/reenroll giữ lịch sử; Super Admin policy được duyệt |
| SU01 | Card môn mã/tên/lịch/GV/count/status, filter | IMPROVE / IMPLEMENTED; device acceptance pending | 3–4 | Actual distinct active enrollment count including zero; stable-ID instructor + assignment filters intersect accent-insensitive search and retain recreation state within existing scope. subject-list-filters*:25/25 focused headless PASS, assemble/lint PASS (0 errors/651 warnings). Device NOT RUN; session metrics remain separate and incomplete |
| SU02 | Chi tiết môn + reuse roster/CSV/report/session | IMPROVE implemented navigation / MISSING session | 3 | Scoped roster/CSV/history-report links with click-time principal/permission/existence checks; subject-detail-navigation17/17 headless + build/lint PASS; device NOT RUN; session policy pending |
| AT01 | Chọn/tạo buổi→Iris→membership→lưu→thống kê | MISSING một phần / BLOCKED Iris | 3 | Explicit session và hardware E2E |
| AT02 | Không trùng/ngoài môn/xác thực thất bại | IMPROVE / BUG API | 1/3 | Client/server/DB constraint + concurrency, retry không thêm row |
| AT03 | Chưa Iris/chất lượng thấp/thất bại/gián đoạn | MISSING runtime Iris | 3/6 | Hardware negative/boundary/hotplug/offline evidence |
| AT04 | Buổi open/close, timestamp/correction/history | MISSING một phần | 3/5 | State machine/actor/lý do/audit; không sửa âm thầm |
| AT05 | Demo tách dữ liệu chính thức | BUG | 1 | Demo không vào query/export/sync chính thức |
| AD01 | Admin search/status/code/email/validation/môn phụ trách | IMPROVE | 5 | Admin name/code/email search + original screen identity: search10/10 and wider23/23 headless PASS; activation/status incomplete; device NOT RUN |
| AD02 | Reset password/disable/reactivate/last Super Admin | IMPROVE; EXISTING last-Super guard | 1/5 | Local deletion/access13/13 headless PASS (admin-deletion-preservation*); backend guard static review, new PostgreSQL concurrency NOT RUN; disable/reactivate/device acceptance incomplete |
| CV01 | CSV mẫu/format/UTF-8/required/duplicates/errors | IMPROVE | 1/5 | Static BOM/header-only template + format help verified csv-template-export58/58/build/lint PASS; parser/no-overwrite retained; device provider UI NOT RUN |
| CV02 | Preview valid-invalid/reasons/progress/large file | IMPROVE | 5 | Parse-only preview, explicit confirm, commit result, rotation and cancellation verified: csv-bounded-reading45/45 + build/lint PASS; bounded row/line/document input verified; teacher retained preview/confirm/partial counts and identity/lifecycle now verified49/49 focused headless + build/lint PASS (teacher-csv-preview-ui*); subject retained choices/preview/confirm now verified44/44 focused headless + build/lint PASS (subject-csv-preview-ui*); device NOT RUN |
| CV03 | Lỗi giữa file/permission/lifecycle/nhất quán | BUG / IMPROVE | 1/5 | Một writer; SQL failure/savepoint/rollback, rotate/recreate |
| CV04 | Xuất SV/attendance theo môn/date | IMPROVE | 5 | Day/semester escaping/formula + identity/provider verified30/30 headless; filtered/sorted roster across pages verified40/40 headless, build/lint PASS (0 errors/652 warnings), student-roster-export*; session reports incomplete; device NOT RUN; không credential/biometric |
| RP01 | Báo cáo SV/môn/GV/buổi/khoảng thời gian | IMPROVE / MISSING một phần | 3/5 | Zero-attendance session, nhiều buổi/ngày, roster snapshot |
| RP02 | Formula tỷ lệ, không tính buổi chưa học | BUG/GAP session | 3 | Denominator rõ; legacy không giả thành buổi thật |
| RP03 | Iris enrollment counts/chart/CSV | IMPROVE / MISSING Iris source | 3–5 | Metadata Iris thật, chart không đè; số hình/table/export khớp |
| SE01 | Auth/session/authorization từng tầng | BUG / IMPROVE | 1/6 | Canonical sync names, role allowlist, own-only, revoke/scope change |
| SE02 | Bảo vệ PII/Iris/face tại rest/transit/cache/backup | IMPROVE / NEED CONFIRMATION deployment | 1/6 | TLS/internal Redis, cleanup orphan, backup policy, secret redaction |
| SE03 | Audit thêm/sửa/xóa/import/export/Iris/attendance/backup | MISSING | 1/5 | actor/time/action/object/result, server trust, immutable history theo policy |
| PF01 | List/query/index/async/memory/ANR/crash | IMPROVE, chưa đo | 2/6 | p50/p95 + memory trên cùng dataset/device, lifecycle stress |
| PF02 | Duplicate/matching/extract vector/performance/offline | IMPROVE / BLOCKED Iris | 6 | Test face riêng; Iris thật riêng; không thay algorithm/threshold |
| QA01 | Functional/business/role/negative/boundary/database/integration | IMPROVE | Từng phase | Test isolated + evidence từng case; không đánh PASS từ inventory |
| QA02 | Real E2E 3 role/security/perf/regression | CHƯA CHẠY; Student và Iris BLOCKED hiện tại | 2–6 | Device/backend gates; full regression cuối phase |

## Checkpoint checklist bắt buộc

- [x] CP0: audit, baseline, nguồn bằng chứng, danh sách cần xác nhận.
- [x] Duyệt kế hoạch/phạm vi và retention/restore: người dùng đã duyệt ngày 27/11/2026; xem `../phase1/EXECUTION-LEDGER.md`. Tiếp tục tự xử lý được xác nhận ngày 29/11/2026.
- [ ] CP1: lỗi quyền/retention/demo/import quan trọng.
- [ ] CP2: Student principal, danh sách và hồ sơ.
- [ ] CP3: môn/session/điểm danh và báo cáo đúng mẫu số.
- [ ] CP4: UI/Dashboard/Navigation.
- [ ] CP5: Admin/CSV/report/audit log.
- [ ] CP6: security/performance/full regression + thiết bị Iris thật hoặc blocker được công bố.

Mỗi checkbox hoàn thành phải kèm đường dẫn evidence, command/exit code và baseline. Không tự tick do chỉ có code hoặc test file.

## Bằng chứng tiếp tục ngày 29/11/2026

- Backend Phase 1: 34/34 đạt (`../phase1/continuation-backend-green.xml`), hồi quy HTTP/PostgreSQL/Redis: 136/136 đạt (`../phase1/continuation-backend-regression.xml`). Chỉ DB test riêng; không đại diện thiết bị Android hay Iris.
- Android hồi quy sau sửa assertion giao diện cũ: 330/330 đạt, 63 suite (`../phase1/continuation-android-regression-xml/`). Các chặn quyền dữ liệu mới nhất đã chạy đạt 39/39 ca, 5 suite (`../phase1/continuation-boundary-xml/`). Build ứng dụng/APK kiểm thử đạt; lint 0 lỗi, 648 cảnh báo (`../phase1/continuation-lint.xml`). Device E2E chưa đạt: lượt đầu startup ANR, đang chạy lại tuần tự sau build, xem execution ledger.
- CP1–CP6 vẫn chưa nghiệm thu. Không dùng số test đạt để đánh dấu những yêu cầu Student principal, session, Dashboard, audit log hoặc Iris hardware chưa triển khai.

## Bằng chứng tiếp tục ngày 02/12/2026

- Full JVM: 339/339 ca, 64 suite, 0 skipped; build ứng dụng/APK kiểm thử/lint đạt, exit 0 (`../phase1/maintenance-final-regression.log`, `../phase1/maintenance-regression-xml/`). Lint: 0 lỗi, 648 cảnh báo (`../phase1/maintenance-lint.xml`).
- Thay đổi phiên mới nhất: 49/49 ca access/login/logout và hai APK đạt, exit 0 (`../phase1/session-maintenance-verification.log`, `../phase1/session-maintenance-xml/`). Kiểm thử chờ mạng đã tái hiện lỗi RED rồi GREEN sau tách khóa database khỏi scheduler; đăng xuất được tuần tự hóa với writer.
- Native: lượt cũ đạt 15/17 và retry backup FAIL đã được thay bằng bằng chứng mới hơn: backup riêng 1/1 (`../phase1/native-backup-identity-retry.log`), toàn bộ database 17/17 (`../phase1/native-database-full-dec02.log`). Chỉ xác nhận APK tại thời điểm đó. Toàn bộ kiểm thử thiết bị/UI/Iris tiếp theo DEFERRED_TO_USER; không chạy lại emulator.
- Hồ sơ không còn cho đổi cờ Iris bằng mock/long-press; backend chặn sửa `has_iris` qua generic sync. Backend nhóm Phase 1 36/36 và HTTP regression 136/136 theo log/XML trong execution ledger. Đây vẫn không phải kiểm chứng Iris thật.
- Rà soát độc lập phát hiện hai lỗi sync backend và sáu ca tái hiện FAIL; đã sửa giao dịch/quyền, nhóm Phase 1 mới 42/42 và HTTP regression 136/136 đạt (`../phase1/review-phase1.xml`, `../phase1/review-backend-regression.xml`).
- Hồ sơ 4 tab cho giảng viên đã có code/repository/ViewModel/navigation; verification mới đang chạy theo handoff. Student principal/account, session, các yêu cầu danh sách còn lại và Phase 3–6 chưa hoàn thành. CP1/CP2 không tự nghiệm thu từ code. Không commit/push, không áp migration lên dữ liệu thật.




## P6 job error redaction verified - 2026-12-05
- Previous goal turn was a status response/no implementation progress. Revalidated AGENTS/HANDOFF and the existing RED evidence, then continued this bounded task.
- Job status no longer returns worker exc_info or queue-fetch exception text. Fixed safe messages preserve failed status/error field, finished result, owner/Super access and unrelated-owner 404 behavior. OpenAPI documents the safe-error contract.
- RED: p6-job-redaction-red.log/xml, 3 failed and 1 passed. GREEN: pytest tests/unit/test_job_error_redaction.py tests/unit/test_request_limits.py tests/unit/test_health_route.py, exit 0, 19 passed, 36 SQLAlchemy deprecation warnings in 3.22s; p6-job-redaction-green.log/xml. Queue is mocked and auth/DB use ephemeral SQLite; no Redis/PostgreSQL/device acceptance claimed.
- Remaining source-confirmed redaction BUG: sync HTTP/repository errors still expose raw database exception text/parameters. Next bounded task: reproduce and redact DB errors while retaining safe semantic validation and batch rollback behavior. Other P6 deployment/cache/backup/dependency review, broader regression and final review/handoff remain incomplete. No device operation, production DB writes, commit/push. Goal active.

## P6 sync error redaction verified / user status - 2026-12-05
- Sync legacy and outbox responses no longer expose raw IntegrityError/DataError SQL or parameters. Safe semantic ValueError details remain; response codes and whole-batch rollback are preserved.
- Evidence: p6-sync-redaction-red.log/xml (8 failed, 2 passed before fix); p6-sync-redaction-green.log/xml (35 passed, 587 deprecation warnings, 13.00s). Latest log rechecked when user requested status. Tests use mocked failures and ephemeral SQLite; no external DB/device acceptance claimed.
- Remaining independent P6 work: development/production deployment separation; lifecycle/revocation/cache/biometric backup and dependency evidence review with necessary fixes; broader permitted regression, isolated PostgreSQL/migration checks where available, final whole-branch review and handoff. Existing core features are implemented; whole-upgrade acceptance is incomplete.
- Device/UI/actual Face/performance checks deferred to user. Real Iris remains BLOCKED pending verified SDK/license/hardware. Redis live integration and PostgreSQL runtime remain NOT RUN. No device operations, production writes, commit or push.

## P6 deployment source verified / remaining-work status - 2026-12-05
- User requested the unfinished-work list. Core Student/session/reopening/Face-to-selected-session/reports and mutation history implementations exist; whole-upgrade acceptance remains incomplete.
- Deployment source changes now separate the explicit development overlay from the base: base API binds localhost, no reload/source mount, no PostgreSQL host port; dev overlay restores explicit development facilities. Added Docker build-context exclusions. Deployment documentation remains to be reconciled before this bounded task is closed.
- Rechecked p6-deployment-modes-green.log: 19 passed in 3.00s (deployment modes, Redis policy, request limits), exit 0 previously recorded. Compose configuration parsing requires no engine; no live deployment/image/Redis/PostgreSQL acceptance claimed.
- Remaining: deployment docs/checkpoint completion; lifecycle/revocation/cache/biometric-backup evidence reconciliation and dependency review with necessary fixes; full permitted regression, isolated PostgreSQL/migration checks where available, CI review, final whole-branch review and device checklist.
- Device/UI/actual Face/performance deferred to user; real Iris BLOCKED pending verified SDK/license/hardware. No device operation, production writes, commit/push. Goal active; no reliable completion time or percentage established.

## P6 deployment modes bounded task complete - 2026-12-05
- Reconciled RUN.md and SECURITY-DEPLOYMENT.md with base/dev configuration, loopback/TLS boundaries and no runtime acceptance. Removed obsolete directions to seed fixed credentials into real DB, run integration tests against real data, drop test DB, delete volumes or count only six tables. No operational commands from the guide were executed.
- Existing RED p6-deployment-modes-red.log/xml: 3 failed in 1.33s. Existing GREEN p6-deployment-modes-green.log/xml: 19 passed in 3.00s, exit 0 (deployment modes/Redis policy/request limits). Documentation inspected against current Compose and phase1 guard source. No redundant suite run for prose changes.
- Ruling: explicit base-file commands avoid automatic local override selection; dev overlay requires Compose2.24.4+ for port replacement. Base deployment still requires a trusted HTTPS proxy and runtime validation; image/dependency/runtime safety is not certified.
- Next bounded task: reconcile lifecycle/revocation/cache/backup source and existing evidence into a P6 coverage matrix, then dependency/runtime review and broader permitted regression. PostgreSQL/Redis runtime NOT RUN; device deferred; real Iris BLOCKED. No production writes, device operations, commit/push. Goal incomplete.

## P6 automatic backup RED / remaining-work checkpoint - 2026-12-05
- User requested an actual unfinished-work list. Core Student/session/reopening/Face-to-selected-session/report/history implementations exist; P6 and whole-upgrade acceptance remain incomplete.
- Source-confirmed automatic Android backup gap: XML excludes databases only, leaving preferences containing session tokens and app photo/file domains eligible. Production rules are unchanged. Added AutomaticBackupPolicyTest with legacy/cloud/device-transfer coverage before the fix.
- RED terminal: BUILD FAILED in 39s; XML 3 tests, 3 failures, 0 errors/skips. Evidence p6-automatic-backup-red.log and p6-automatic-backup-red-TEST.xml. No live GradleWrapperMain/GradleWorkerMain/pytest process found at status inspection. These failures reproduce the pending gap and are not acceptance PASS.
- Next: complete automatic-backup exclusions and focused verification; reconcile lifecycle/revocation/RAM image cache/manual encrypted backup coverage; dependency/runtime and CI review with necessary fixes; broader permitted headless/build/lint/backend regression, isolated PostgreSQL/Redis checks where available, final whole-branch review and handoff.
- Actual device/UI/Face/performance acceptance deferred to user. Real Iris BLOCKED pending verified SDK/license/hardware; PostgreSQL/Redis runtime NOT RUN. No device operation, production writes, commit/push. Goal remains active. No reliable finish time or percentage established.

## P6 automatic backup verified - 2026-12-06
- Previous goal turn made progress: private backup XML exclusions and lifecycle/backup coverage matrix added; resumed live Gradle33873 rather than starting another operation.
- Gradle33873 terminal exit0, BUILD SUCCESSFUL in1m39s; assembleDebug/lintDebug completed. Preserved p6-automatic-backup-green-TEST-*.xml: automatic policy3, document transfer13, backup integrity8, logout3 =27 tests,0 failures/errors. Log p6-automatic-backup-green.log. Prior RED3/3 retained.
- Rules exclude nine private data domains for legacy/cloud/device-transfer. Ruling: settings/session do not migrate automatically; fresh login and authorized encrypted manual restore are required. XML/headless/build evidence does not prove real Android transport behavior.
- Coverage matrix: artifacts/phase1/p6-lifecycle-backup-coverage.md. Next bounded task: RAM image cache invalidation across identity/cache replacement/manual restore, guarding in-flight decodes; then dependency/runtime/CI review, broader permitted regression and final review/handoff.
- PostgreSQL/Redis runtime NOT RUN; device/UI/Face/performance deferred, real Iris BLOCKED. No device operation, production DB write, commit/push. Goal incomplete.
## P6 image cache WIP / requested remaining-work status - 2026-12-06
- User requested the unfinished-work list. Core Student, sessions/reopening, Face-to-selected-session, reports and history implementations exist; P6 and whole-upgrade acceptance remain incomplete.
- RAM image cache invalidation implemented at sign-in/out, server-cache replacement and manual restore; generation guard prevents an old in-flight decode from returning/repopulating after invalidation. Displayed bitmaps are not recycled. Source changes remain under verification.
- RED evidence: p6-image-cache-red.log and preserved XML; lifecycle 3 tests/3 failures, backup integrity 8 tests/1 failure before fix. Added in-flight decode/current-generation checks afterward, with no independent RED claim for these additions.
- Existing live Gradle session54275 retained, not duplicated. Focused cache/backup/logout/avatar verification plus assembleDebug/lintDebug writes p6-image-cache-green.log. Latest observed log reached assembleDebug and lint model generation; final exit and test verdict not yet confirmed. Do not mark this task PASS from this checkpoint.
- Remaining independent work: finish cache verification/checkpoint; dependency/runtime and CI review with necessary fixes; broader permitted regression; isolated PostgreSQL migration/concurrency and Redis integration checks where available; final whole-branch review and explicit device handoff.
- Device/UI/actual Face/performance checks deferred to user; real Iris BLOCKED pending verified SDK/license/hardware. No device operations, production writes, commit/push. Goal incomplete; no reliable finish time or percentage established.

## P6 image cache verified / remaining-work status - 2026-12-06
- Resumed Gradle53939 rather than duplicating it. Terminal exit0, BUILD SUCCESSFUL in1m36s; assembleDebug/lintDebug completed. Preserved p6-image-cache-green-TEST-*.xml: cache5, integrity8, logout3, avatar5 =21 tests,0 failures/errors/skips. This is focused headless coverage, not whole-suite or device acceptance.
- Earlier54275 had21 passing tests and assembled but lint FAILED because Supplier.get requires API24 while minSdk23. Failure log and XML retained under p6-image-cache-api23-*; replaced Supplier with a local Decoder interface. Current53939 supersedes that failure for the corrected source; no SDK change.
- Cache invalidation now covers sign-in/out, server-cache replacement and manual restore, including stale in-flight decode rejection. Existing displayed bitmaps are not recycled; no claim to erase displayed images or files. Bounded task verified.
- Remaining independent work: dependency/runtime and CI review with necessary fixes; investigate legacy seed script fixed credentials/plaintext output/existing-account reset without running it against a real DB; broader permitted regression; isolated PostgreSQL migration/concurrency and Redis runtime integration where available; final whole-branch review and device-test handoff.
- Core Student/session/reopening/automatic Face-to-selected-session/report/history source exists. Whole upgrade remains incomplete. Device/UI/actual Face/performance NOT RUN and deferred to user; real Iris BLOCKED pending verified SDK/license/hardware. No production writes, device operations, commit/push. Goal active.


## P6 seed safety RED / requested remaining-work status - 2026-12-06
- User requested unfinished-work status. Core Student/session/reopening/automatic Face/report/history implementations exist; upgrade remains incomplete in P6.
- Added seven seed safety regression cases. Existing RED run exit1: 7 failed, confirming missing dedicated-database guard, credential output and mutation of existing accounts. Evidence p6-seed-safety-red.log/xml sanitized to remove legacy fixture credentials and synthetic password hashes. Tests used ephemeral SQLite or connection interception, no external database writes.
- Production seed fix is NOT implemented yet. Next: reject non-isolated targets before connection, skip existing account collisions unchanged, remove credential output and reconcile CLI/OpenAPI guidance; then focused permitted verification.
- Remaining: dependency/runtime/CI review and necessary fixes, broader permitted regression, isolated PostgreSQL migration/concurrency and Redis integration where available, final review/checklist handoff. Device/UI/Face/performance NOT RUN, deferred to user; real Iris BLOCKED pending verified SDK/license/hardware. No device operation, commit/push or production writes.


## P6 seed safety bounded fix verified - 2026-12-06
- Previous goal turn saved a pending-task checkpoint but did not implement the fix. This turn implemented the guarded test-only seeder and verified it.
- Ruling: retain legacy fixed fixtures solely for the existing dedicated PostgreSQL regression target; refuse every other bound-engine backend/host/database before querying. Existing ID/email collisions are skipped unchanged, with no password reset, promotion or revival. Removed credential output and unsafe application provisioning instructions from module/CLI/OpenAPI guidance. This is not a production bootstrap workflow; production must use authorized account management.
- GREEN: pytest tests/unit/test_seed_admin_safety.py tests/unit/test_health_route.py, exit0, 11 passed, 2 deprecation warnings in2.31s; p6-seed-safety-green.log/xml. Eight seed checks plus three health checks use ephemeral SQLite, synthetic engine URL substitution and connection interception; live PostgreSQL is NOT RUN. Valid target guard acceptance is covered without connecting.
- Evidence correction: original RED seven failures comprised FIVE behavior failures plus TWO missing-psycopg2 environment failures, not seven reproduced behavior failures. Earlier wording is superseded. First post-fix run had5 pass/2 missing-driver failures, retained under p6-seed-safety-driver-failure.*. Corrected guard tests avoid needing a PostgreSQL driver while testing the actual bound-engine URL policy. RED artifacts sanitized to remove fixture credentials/hashes.
- Next: dependency/runtime and CI review with necessary fixes, broader permitted regression, isolated PostgreSQL/Redis runtime checks where available, final whole-branch review and device handoff. Device/UI/Face/performance NOT RUN; real Iris BLOCKED pending SDK/license/hardware. No device operations, production DB writes, commit/push. Whole goal remains incomplete.

## P6 dependency/runtime/CI WIP - 2026-12-06
- Previous goal turn was status-only (no implementation progress). Revalidated current branch and latest seed/cache evidence; continued the next independent P6 task.
- Before-change Linux CPython3.12 cross-target resolver completed (40 pins), with pandas constraining NumPy to1.26.4. Audit exit1 reported8 entries in3 packages, duplicated into4 unique advisories: Flask session Vary/Cookie, two Gunicorn HTTP parsing issues, python-dotenv local file replacement. Evidence p6-dependencies-before-resolution.*, p6-dependencies-before-resolved.txt, p6-dependencies-before-audit.json/log. This is dependency evidence, not exploit or Linux runtime acceptance.
- Ruling: minimally upgrade Flask3.0.2 to3.1.3, Gunicorn21.2.0 to23.0.0 and python-dotenv1.0.1 to1.2.2; retain RQ1.x interface and other direct pins pending compatibility verification. Docker Python3.9 changed to3.12. Added backend-only CI for pip check and isolated tests/unit; hosted CI NOT RUN.
- Installed uv and Python3.12.16 only under ignored .gradle directories (--no-bin, --no-registry, explicit local cache/install dirs); no global configuration/PATH/registry changes. Created .gradle/p6-backend-runtime-venv. Dependency installation session2300 is live as of this checkpoint; poll before starting another dependency operation. No test verdict yet.
- Next: finish installation, pip check, whole backend unit suite and updated resolved dependency audit; fix reproducible compatibility failures, then broader Android regression and final review/handoff. Docker build/live PostgreSQL/Redis NOT RUN; device deferred, real Iris BLOCKED. No production writes, device operation, commit/push. Goal incomplete.

## P6 dependency/runtime bounded verification / remaining-work status - 2026-12-06
- Backend Python3.12 dependency installation completed exit0. pip check exit0; updated Linux CPython3.12 cross-resolution exit0 (40 production pins); pip-audit exit0, no known advisories reported for that set at this check. Retained RQ1.x API; upgraded Flask/Gunicorn/python-dotenv and Docker base to Python3.12. Review: artifacts/phase1/p6-dependency-runtime-review.md.
- Backend unit session2172 TERMINAL exit0: 186 passed, 33 subtests passed, 1993 warnings in117.44s. Evidence artifacts/phase1/p6-backend-python312-unit.log/xml. SQLite/mock/headless scope only. Initial option usage error retained separately; not a reproduced application failure. Hosted backend CI NOT RUN.
- Docker Engine unavailable (p6-docker-engine-availability.log); no engine started. Image build/Linux server-worker runtime, isolated PostgreSQL migration/concurrency and live Redis integration NOT RUN.
- User requested remaining-work status: core Student/session/reopen/automatic Face-to-selected-session/report/history implementation exists. Remaining independent work: broader current Android headless/build/lint regression, final whole-branch review and reconciliation of approved acceptance items, fixes for any reproducible findings, final device-test handoff. Current backend warning debt remains; no full acceptance claim.
- Device/UI/actual Face/performance checks deferred to user; real Iris BLOCKED pending verified SDK/license/hardware. No device operation, production DB write, commit/push. Goal remains incomplete. Next action: inspect live operations before broader Android regression.

## P6 current Android regression / requested remaining-work status - 2026-12-06
- User requested a concrete unfinished-work list. Core Student accounts, session lifecycle/reopening, automatic Face submission to selected session, reports and mutation-history source are implemented; device behavior remains unverified.
- Backend Python3.12 whole unit evidence remains 186 passed plus 33 subtests, 1993 warnings; SQLite/mock scope only.
- Android full headless/build/lint operation session67859 is LIVE, log artifacts/phase1/p6-android-full-regression.log currently at :app:testDebugUnitTest. No final exit/verdict yet. Poll this operation; do not start a duplicate or operate any device.
- Fresh final source review /root/final_scope_review is in progress under executing-plans final-review requirement. No confirmed important regression reported so far; this is not a completed review verdict.
- Remaining independent work: finish Android regression, complete final source/approved-scope reconciliation, fix confirmed findings, and save final handoff/device checklist. Docker Engine unavailable: Linux image, isolated PostgreSQL migration/concurrency and live Redis runtime NOT RUN. Device/UI/actual Face/performance deferred to user; real Iris BLOCKED pending verified SDK/license/hardware.
- Goal remains active; no reliable completion percentage/time. No commit/push, production writes or device operation. Latest entry supersedes historical pending-operation summaries near the top of HANDOFF.

## P6 final-review FACE contract fix verified - 2026-12-06
- Previous goal turn was a verified wait/status checkpoint for live Android67859; this turn fixed the confirmed final-review regression.
- BUG: SessionResultEvent serialization omitted session_id although Android Face response validation requires selected-session identity. Server committed attendance but Android rejected the successful response before reload. Added session_id to the shared projection, preserving validation/trust boundaries.
- RED p6-face-event-contract-red.log/xml: 1 failed, 21 deselected, 18 warnings, exit1 (actual HTTP response event.session_id absent). GREEN p6-face-event-contract-green.log/xml: 31 passed, 662 warnings in13.79s, exit0 across session HTTP/audit/Student suites; includes initial201 and idempotent200 real response projections. SQLite/mock, no PostgreSQL/device acceptance.
- Fresh read-only whole-upgrade review /root/final_scope_review completed: this was the only confirmed important regression. Review covered session lifecycle/rosters/results/reports/history, Student/auth/admin lifecycle/audit, enrollment and transport/deployment source; runtime boundaries remain unverified.
- Android67859 still live; p6-android-full-regression.log now reports CsvDocumentTransferRobolectricTest.rosterSuccessIsRecordedAfterCloseWithDirectoryTarget failed with SecurityException Export session changed. Full command has no terminal verdict yet. Next: investigate this failure and await current suite; do not duplicate builds.
- Legacy run_phase2_setup.py was inspected, not executed: still performs main-DB migration before guarded seeding; evaluate retirement/safety within P6 before final handoff. Device/UI/Face/performance deferred; real Iris BLOCKED; live PostgreSQL/Redis/Linux image NOT RUN. Goal active, no commit/push/production write/device operation.

## P6 legacy setup retired / CSV test-helper correction - 2026-12-06
- Previous goal turn was a verified wait/status: Android67859 confirmed live. This turn completed a bounded safety fix.
- Retired run_phase2_setup.py: old callers now exit with an explicit error before migration, seed, subprocess or database connection. It formerly migrated the default application database before isolation. RUN.md points to existing isolated checks and reconciles the guarded seeder behavior. No legacy setup or real database operation was executed.
- RED p6-legacy-setup-red.log/xml: 2 failures reproduce external-operation attempts using intercepted subprocess/database APIs. GREEN p6-legacy-setup-green.log/xml: 13 passed, 2 deprecation warnings in3.47s, exit0 (retirement, seed policy and health). SQLite/mocks only; live PostgreSQL/Redis remain NOT RUN.
- Android CSV failure root cause: rows() test helper re-signed in while the provider close callback was reading audit events, incrementing captured local session revision. Removed helper mutation; explicitly re-authenticate only after tests intentionally sign out, before restricted audit inspection. Production transfer guard unchanged. Correction NOT YET verified; existing full Android67859 still live and retains pre-correction compiled tests. No duplicate build started.
- Next: await terminal Android run, preserve failure evidence, verify corrected CSV/current-source Android tests/build/lint; finish acceptance reconciliation and final handoff. Face contract fix already verified separately (31 focused backend tests). Device/UI/Face/performance deferred; real Iris BLOCKED; Linux image/live PostgreSQL/Redis NOT RUN. No commit/push, device operations or production writes. Goal active.

## P6 export session tests / CI YAML correction - 2026-12-06
- Previous goal turn was a verified wait/status for live Android67859. This turn continues concrete verification and final reconciliation.
- Full Android pre-correction run67859 remains LIVE. It also reproduced StudentRosterExportRobolectricTest.replacementPrincipalAndScopeChangesDenyOutput failing at a second picker request after resetting login on the original screen. Repository session-revision guard correctly rejects that stale screen. Split scope replacement into its own fresh-screen test; original now explicitly asserts that returning to the same email does not reauthorize the old screen. Production identity checks unchanged. Both CSV test corrections remain NOT YET verified; no duplicate Android build.
- CI static YAML RED p6-ci-yaml-red.log exit1: unquoted SQLite in-memory URL ends in colon and cannot parse. Quoted scalar, GREEN p6-ci-yaml-green.log exit0: YAML parses and assertions verify triggers, isolated DB, working directory, permissions, unit command and results path. Hosted GitHub Actions remains NOT RUN; local parser is not hosted acceptance.
- Current whole backend unit run65137 is LIVE, artifacts/phase1/p6-backend-final-unit.log/xml; includes Face contract and legacy retirement changes. No terminal verdict yet. Poll65137 and67859 before additional suite operations.
- Remaining: terminal Android evidence, current-source corrected export/full headless verification plus build/lint; final requirement-by-requirement acceptance reconciliation and device handoff. Device/UI/Face/performance deferred to user; real Iris BLOCKED; Linux image/live PostgreSQL/Redis NOT RUN. No production writes, device operations, commit/push. Goal active.

## P6 requested remaining-work status / Android terminal evidence - 2026-12-06
- User requested a concise list of unfinished work. Android session67859 is now TERMINAL exit1: BUILD FAILED in8m27s. Current XML aggregate837 tests,2 failures,0 errors; failing CSV/document-transfer and roster-export XML preserved as p6-android-full-red-TEST-*.xml. Full log p6-android-full-regression.log. This invocation is FAIL, not full acceptance; downstream assemble/lint completion is not claimed.
- Both failures match the previously diagnosed test-helper session-revision mistakes; source corrections already saved but still NOT YET verified. Production authorization guards unchanged. Next: inspect live operations, run corrected current-source export checks and Android regression/build/lint.
- Backend final-unit65137 remains LIVE, latest log38%; prior backend evidence186 passed plus33 subtests remains historical, not a verdict for this new run.
- Remaining independent deliverables: corrected/current-source Android verification, terminal backend evidence, final requirement-to-evidence reconciliation and handoff. Core Student/session/reopening/automatic Face-to-selected-session/report/history source exists; no claim of device acceptance.
- User-deferred: emulator/UI, actual Face and performance; real Iris BLOCKED pending verified SDK/license/hardware. Linux image/live PostgreSQL migration-concurrency/live Redis NOT RUN because Docker Engine unavailable. No device operation, production writes, commit/push. Goal remains active.

## P6 current verified status / user remaining-work request - 2026-12-06
- Backend final regression completed: 189 passed plus33 subtests,2011 warnings,126.24s; p6-backend-final-unit.log/xml. SQLite/mock only; no PostgreSQL acceptance.
- Corrected CSV/export focused session83529 TERMINAL exit0: BUILD SUCCESSFUL in58s, assembleDebug/lintDebug completed. XML: CsvDocumentTransfer9 and StudentRosterExport12,21 tests,0 failures/errors. Preserved p6-export-final-focused-TEST-*.xml. Previous whole Android837/2 failures remains historical FAIL; focused success does not replace whole regression.
- Remaining independent work: run current-source whole Android headless regression, finish requirement-to-evidence reconciliation and explicit final handoff. Core Student accounts, sessions/reopening, automatic Face-to-selected-session, reports/history source implemented; no device acceptance claim.
- Deferred user checks: emulator/UI, actual Face and performance. Real Iris BLOCKED pending SDK/license/hardware; Linux image/live PostgreSQL migration-concurrency/Redis NOT RUN because Docker Engine unavailable. No device operations, production writes, commit/push. Goal active. Next: inspect live operations before whole Android verification.

## P6 whole Android regression verified / remaining-work status - 2026-12-06
- Current-source full Android session50807 TERMINAL exit0: BUILD SUCCESSFUL in7m25s for :app:testDebugUnitTest :app:assembleDebug :app:lintDebug. Preserved p6-android-final-regression.log, p6-android-final-regression-xml/ (110 suites,838 tests,0 failures/errors/skips) and p6-android-final-lint.xml (0 errors,659 warnings). These are JVM/Robolectric/build/lint results, not device tests. Earlier837/2-failure run remains historical FAIL and is superseded for the corrected current source by this whole run.
- Backend final regression remains189 passed plus33 subtests,2011 warnings,exit0; p6-backend-final-unit.log/xml. SQLite/mock only. Fresh final source review completed and confirmed Face event contract regression was fixed and covered by this backend run.
- Remaining independent work: finish authoritative requirement-by-requirement reconciliation, update stale top-level checklist summaries, and prepare explicit final handoff with evidence, known warnings and device/deployment test checklist. Do not rerun green suites unless new changes justify it.
- User-deferred: emulator/UI/actual Face and device performance baseline. Real Iris BLOCKED pending verified SDK/license/hardware. Linux image/live PostgreSQL migration-concurrency/live Redis integration NOT RUN because Docker Engine unavailable. Hosted CI NOT RUN. No device operation, production writes, commit/push. Goal active; temporary workflow/config not closed yet.

## WIP checkpoint — 2026-12-06: profile report gap / user status request

- Remaining implementation: profile-to-session-report navigation with stable course/student scope and initial student filter; new headless regression currently reproduces a missing student filter (FAIL). Production fix not yet applied.
- Gradle session 34790 was still running at last poll; log artifacts/phase1/p6-profile-session-report-red.log. Do not start another build before checking live processes and terminal result.
- Previous whole-source baseline: Android 838 tests PASS plus build/lint; backend 189 tests plus 33 subtests PASS. These results predate the new profile regression tests; they do not certify the new gap as fixed.
- Remaining reconciliation: verify migration coverage for versions 20–23 (existing fixture covers 24→25), compare session-status roster filtering with approved requirements, then final requirement/evidence matrix and user-device checklist.
- Actual branch at this checkpoint is main, differing from the historical upgrade branch in earlier notes. No branch switch/reset performed here; preserve all work and recheck repository state before implementation.
- Device/emulator/real Iris checks not run. No commit/push. Goal remains active.

## WIP checkpoint — 2026-12-06: profile session-report implementation
- Previous goal turn made progress: added profile/report regressions and preserved the authoritative branch discrepancy. This turn confirmed session34790 TERMINAL exit1: 13 tests,4 failures (pre-fix report links/filter and online fixture without authentication). RED evidence p6-profile-session-report-red.log and p6-profile-report-red-TEST-*.xml.
- Implemented scoped profile-to-session-report links with stable course/student identifiers, explicit offline availability notice, fresh permission/mode/course-existence checks, and initial report_student intent consumption with saved-state restoration.
- Added deleted-course click regression; fixture clears synthetic dependent rows before deleting the synthetic course. Online fixtures now explicitly carry synthetic authentication. No production data touched.
- Current focused verification/build/lint session28440 LIVE at last observation; p6-profile-session-report-green.log. No verdict yet. Check this session before any new build.
- Remaining: migration20–23 fixture coverage, roster session-status requirement reconciliation, final requirement/evidence matrix and explicit user device handoff. Baseline838 Android/189 backend results predate this change. Device/Iris/PG/Redis runtime results remain deferred or NOT RUN as previously recorded. No commit/push/device operations.

## Status checkpoint — 2026-12-06: remaining-work request
- User asked what remains. Core Student/session/reopening/automatic Face/report implementation exists; whole upgrade is not complete.
- Profile/report focused retry88190 remains LIVE. Current XML: StudentDetailLifecycle13 + AttendanceSession1 =14 tests,0 failures/errors. assembleDebug reached; lint/final process verdict pending. Do not claim full command PASS or start a duplicate build.
- Previous attempt28440 ended exit1 due online Robolectric fixture initializing WorkManager. Preserved p6-profile-session-report-fixture-failure.log/xml. Three online navigation fixtures now use android.app.Application; production guards unchanged.
- Remaining bounded work: complete profile/session-report verification and retained-history scope reconciliation; add migration20–23 headless coverage (24 already covered); reconcile/implement session-status roster filtering; final requirement/evidence matrix and user-device handoff.
- Earlier full Android838 and backend189 plus33 subtests passed; Android whole-run evidence predates latest profile edits. Device/emulator tests forbidden/deferred; actual Iris integration BLOCKED. Live PostgreSQL/Redis/Linux image and hosted CI NOT RUN. No commit/push/device operation. Goal active.

## Verified checkpoint — 2026-12-06: profile session-report navigation
- Previous goal turn was progress/evidence: confirmed14 focused tests with no failures and recorded retry88190 live. Retry88190 is now TERMINAL exit0, BUILD SUCCESSFUL2m1s, assembleDebug/lintDebug completed. Evidence p6-profile-session-report-green.log and p6-profile-report-green-TEST-profile.xml/session.xml (13+1 tests,0 failures/errors).
- This verifies profile navigation/student filter, recreation and permission/mode/deleted-course handling. It does not prove retained session-only course discoverability, which remains to reconcile.
- Next bounded task: genuine legacy-schema migration20–23 JVM fixtures; current version24 fixture remains. Then retained-history scope/session-status filtering and final acceptance matrix. Whole upgrade active; no device operations or commit/push.

## WIP checkpoint — 2026-12-06: legacy migration fixtures
- Added genuine legacy business-table fixtures for20→25,21→25,22→25,23→25 plus invalid-null-key rollback. These do not create a current schema and merely lower its version. Covers profile/contact/history/membership/recipient preservation, UUID backfill or retention, pending outbox retry metadata, sync cursor, legacy trigger replacement/monotonic timestamps, FK integrity and Room reopen. Existing24 fixture retained.
- New fixture source is NOT YET VERIFIED. Focused JVM session67179 LIVE, p6-legacy-migration-verification.log. No production DB or device operation. Existing live wrapper5160 belongs to separate IrisSample-Face-Liveness workspace and was left untouched.
- Profile navigation14 tests/build/lint already verified by terminal88190. Retained session-only course discovery and roster status filtering still remain, followed by final matrix/handoff. Goal active; no commit/push.

## Status checkpoint - 2026-12-06: remaining work clarified
- User requested the unfinished-work list. Latest migration verification log is terminal BUILD FAILED in1m2s: 6 tests completed,1 failed (version22UpgradePreservesPendingSyncAndReplacesOldTrigger). This is FAIL; cause not yet diagnosed. Evidence artifacts/phase1/p6-legacy-migration-verification.log. Next action: inspect failure XML before deciding fixture versus production correction; no duplicate build.
- Remaining implementation: retained session-only course/report discovery after withdrawal, and roster session-status filtering. Remaining verification: resolve migration22 failure and rerun appropriate current-source checks after changes. Final requirement/evidence matrix and device handoff still pending.
- Profile report navigation14 focused tests plus build/lint verified. Historical full Android838 and backend189 plus33 subtests passed; Android baseline predates latest edits. No full-current-source acceptance claim.
- Device/emulator/actual Face checks deferred to user; real Iris BLOCKED. Live PostgreSQL/Redis/Linux image and hosted CI NOT RUN. No device operation, commit/push or production write. Goal remains active.

## WIP checkpoint - 2026-12-06: version22 foreign-key migration fix
- Previous goal turn produced new evidence: migration6 tests/1 failure, preserved p6-legacy-migration-red.log/xml. Root cause: onConfigure enabled FK for version22 although upgrade still rebuilds admin; dropping the parent executed ON DELETE SET NULL on subject owners/instructors and emitted two outbox entries. This is a production migration bug, not an expected fixture outcome.
- Changed onConfigure to disable FK for any supported older schema before the helper upgrade transaction; onUpgrade checks FK integrity and onOpen reenables enforcement. Added explicit owner/instructor and membership/history linkage assertions to all20-23 fixtures. No production database opened or migrated.
- Current verification16866 LIVE: focused migration tests plus assembleDebug/lintDebug, artifacts/phase1/p6-legacy-migration-green.log. Fix NOT YET VERIFIED. Check terminal verdict before next build or task. No other wrapper/worker was present at preflight.
- Remaining: retained session-only report discovery, roster status filtering, current-source regression as warranted, final requirement/evidence matrix and user-device handoff. Device/Iris/live deployment checks retain prior deferred/BLOCKED/NOT RUN status. No commit/push.

## Verified checkpoint - 2026-12-06: migration fix / remaining-work status
- User requested an accurate unfinished-work list. Session16866 is now TERMINAL exit0: BUILD SUCCESSFUL in1m15s, focused migration tests plus assembleDebug/lintDebug completed. Six migration tests,0 failures/errors/skips; evidence p6-legacy-migration-green.log/xml. Version22 owner/instructor links and pending sync preservation now verified in isolated JVM fixtures. No production migration or device operation.
- Remaining implementation: discover retained session-only course reports after withdrawal; session-roster attendance-status filtering. Then current-source regression as warranted and final requirement/evidence reconciliation plus user-device checklist.
- Profile/report navigation previously verified14 focused tests plus build/lint. Historical full Android838 tests predates latest edits; backend189 passed plus33 subtests remains the latest backend baseline. No whole-current-source acceptance claim.
- Device/emulator/UI/actual Face/performance deferred to user. Real Iris BLOCKED by SDK/license/hardware; live PostgreSQL/Redis/Linux image and hosted CI NOT RUN. No commit/push. Goal remains active.

## WIP checkpoint - 2026-12-06: session roster filtering
- Added session-roster search by student name/code with existing Vietnamese accent-insensitive matching, all five attendance statuses, existing four sort options and pages of20. Filtering/sorting operate on the complete first-open roster response before pagination; summary remains the full roster. Filter changes reset page, selection of a session resets page, and saved state preserves query/status/sort/page.
- Added two intercepted-transport Robolectric regressions using45 synthetic snapshot rows: match beyond page1, combined accent-insensitive search/status, paging/sort, empty result, clear/reset and recreation. No server/device/database production operation.
- Preflight found no live Gradle wrapper/test executor. Focused AttendanceSessionRobolectricTest plus assembleDebug/lintDebug session17297 LIVE, artifacts/phase1/p6-session-roster-filter-verification.log. New change NOT YET VERIFIED; poll terminal before another build.
- Migration6 tests plus build/lint verified previously. Remaining retained session-only report discovery, current-source regression and final requirement/evidence handoff. Goal active; no commit/push/device operation.

## Status checkpoint - 2026-12-06: user requests unfinished-work list
- Latest roster verification is TERMINAL exit1, BUILD FAILED in2m17s: 31 focused tests,2 failures in the two newly added roster filter regressions (assertNotNull at lines146/157). Evidence artifacts/phase1/p6-session-roster-filter-verification.log. Root cause not yet diagnosed; do not claim filtering verified or build/lint completed for this command. Next: inspect failing assertions and UI state before correction/retry, checking live operations first.
- Remaining: resolve/verify roster filtering; implement retained session-only course/report discovery after withdrawal; run warranted current-source regression; finish requirement/evidence matrix and explicit user-device checklist/handoff.
- Migration6 tests plus build/lint and profile navigation14 tests plus build/lint previously verified. Historical full Android838 tests predates latest changes. Backend189 tests plus33 subtests remains latest backend baseline. No device acceptance claim.
- Device/emulator/UI/actual Face/performance deferred; real Iris BLOCKED pending SDK/license/hardware. Live PostgreSQL/Redis/Linux image/hosted CI NOT RUN. No device operation, production write, commit/push. Goal active.

## WIP checkpoint - 2026-12-06: roster dialog callback verification
- Previous goal turn captured terminal roster failure evidence and saved status. Preserved original FAIL as p6-session-roster-filter-red.log/xml (31 tests,2 failures). Both failures occur immediately after AlertDialog confirmation; production filtering not changed on this retry.
- Test fixture now drains the main looper after spinner selection and after positive/neutral dialog callbacks, matching real Android queued dialog handling and existing asynchronous screen tests. Root-cause hypothesis remains subject to verification.
- Session79208 currently LIVE (wrapper24564 and test executor22444 observed); log p6-session-roster-filter-green.log. No verdict yet. A separate wrapper in IrisSample-Face-Liveness was observed and left untouched. No duplicate build or device operation.
- Next: inspect terminal focused test/build/lint verdict, checkpoint, then retained session-only course lookup preserving current authorization; final current-source checks and handoff remain. Goal active; no commit/push.

## Verified checkpoint - 2026-12-06: session roster filtering
- Session79208 TERMINAL exit0, BUILD SUCCESSFUL in1m40s: AttendanceSessionRobolectricTest31 tests,0 failures/errors/skips, assembleDebug/lintDebug completed. Preserved p6-session-roster-filter-green.log/xml; earlier FAIL retained as red.log/xml.
- Both new regressions pass once tests drain Android main-loop dialog callbacks; no production weakening was needed. Verified full-roster filtering before paging, accent-insensitive search/status/sort, clear/page reset and recreation. This is intercepted-transport JVM/Robolectric evidence, not device acceptance.
- Next bounded task: retained session-only course report lookup from staff profile, including disabled retained profiles for Super Admin, preserving current course/identity guards and teacher profile-read revocation. Then current-source regression and final evidence matrix/handoff. Goal active; no device operation, commit/push or production write.

## Status checkpoint - 2026-12-06: remaining work after roster verification
- User requested remaining-work status. Roster filtering verified: 31 JVM tests, build/lint successful. Migration fixtures: 6 tests successful; profile navigation: 14 focused tests successful in prior evidence.
- Retained session-only course report lookup implementation has been added to StudentDetailRepository/StudentDetailActivity and profile_session_lookup_strings.xml. This latest change is NOT YET VERIFIED; focused regressions and dialog behavior review remain before acceptance.
- Remaining: finish and verify retained report lookup, run appropriate whole-current-source Android regression/build/lint, reconcile final requirements/evidence and prepare explicit device/Iris handoff. Historical full Android838 tests predates latest changes; backend189 plus33 subtests remains latest backend baseline.
- No emulator/device operation or commit/push. Real Iris integration BLOCKED pending SDK/license/hardware; device/UI/Face/performance checks deferred to user. Goal active.

## WIP checkpoint - 2026-12-06: retained session-only report lookup
- Added authorized course-catalog lookup separate from current enrollment/legacy history, including disabled retained Super Admin profiles. Teacher profile-read revocation remains unchanged. Selection delegates to existing fresh identity/mode/course/permission guards and carries stable course/student report identifiers.
- Moved the explanatory notice outside the item chooser so AlertDialog message content cannot obscure its course list. Added disabled-profile/session-only navigation, stale-mode selection rejection and repository scope/projection regressions.
- Preflight found no actual Gradle wrapper/worker in this workspace. Focused StudentDetail tests plus assembleDebug/lintDebug session45872 LIVE, artifacts/phase1/p6-retained-session-lookup.log. New source NOT YET VERIFIED. Check terminal verdict before any new build.
- Previous status-only turn supplied no verification progress; current turn advances implementation and runnable regression coverage. Remaining current-source regression and final requirement/evidence handoff. No device operation, commit/push or production write.

## Status checkpoint - 2026-12-06: remaining work and retained-report test retry
- User requested the unfinished-work list. Three remaining tasks: verify retained session-only report lookup, run whole-current-source Android regression/build/lint, then reconcile final requirements/evidence and device handoff.
- Session45872 TERMINAL exit1: two new lifecycle tests fail because the test casts android.app.AlertDialog to androidx.appcompat.app.AlertDialog. Production uses the platform dialog. Original failure preserved as p6-retained-session-lookup-red.log/xml; no PASS claimed.
- Corrected only the two test casts to match production. Preflight found no Gradle wrapper/worker. Focused StudentDetail tests/build/lint retry45721 LIVE, p6-retained-session-lookup-green.log. Await terminal verdict before another build.
- Previously verified roster31 tests, migration6 tests and profile report navigation14 tests with corresponding build/lint evidence. Historical whole Android838 predates current edits; backend189 plus33 subtests remains latest backend baseline.
- No device/emulator operations or commit/push. Real Iris BLOCKED pending SDK/license/hardware; actual Face/UI/performance deferred to user. Live PostgreSQL/Redis/Linux image and hosted CI NOT RUN. Goal active.
## Status checkpoint - 2026-12-06: latest user status request
- Focused retained-report lookup retry45721 remains LIVE. Log has advanced through testDebugUnitTest into APK dex/merge tasks; final lint/build exit not yet available. No PASS claimed and no second build started.
- Three remaining independent tasks: obtain/fix focused lookup verification; run whole-current-source Android regression/build/lint; reconcile requirement/evidence matrix and final device-test handoff.
- Verified previous bounded tasks: roster31, migration6, profile navigation14 focused headless tests with build/lint. Historical whole838 predates these changes. Backend189 plus33 subtests remains baseline. Device/Face/performance deferred; real Iris blocked by SDK/license/hardware; live PostgreSQL/Redis/Linux image and hosted CI not run.

## Verified checkpoint - 2026-12-06: retained session-only report lookup
- Retry45721 TERMINAL exit0, BUILD SUCCESSFUL in3m29s. StudentDetailLifecycle15 + repository6 =21 focused headless tests, zero failures/errors/skips. assembleDebug/lintDebug completed. Preserved p6-retained-session-lookup-green.log, green-TEST-*.xml and green-lint.xml. Prior failing run retained; production did not require weakening for test cast corrections.
- Verified authorized catalog discovery for a disabled retained Super Admin profile without local membership/history, real report intent identifiers and stale-mode rejection. Catalog does not assert historical enrollment; teacher last-assigned-enrollment profile access revocation remains enforced.
- Created p6-final-acceptance-reconciliation.md mapping every feature ID and numbered requirement group to implementation/evidence and explicit device/Iris/live-runtime limitations. Matrix still IN_PROGRESS pending current whole Android regression and final handoff.
- Next: preflight then current whole Android unit/build/lint; no backend source changes requiring another backend run. No device operation, production write, commit/push. Goal active.

## Regression failure checkpoint - 2026-12-06: native JVM memory exhaustion
- Whole-current-source Android regression46973 is TERMINAL: tool handle missing; log p6-android-current-regression.log explicitly reports Gradle daemon disappeared, batch EXIT_CODE=1. hs_err_pid33368.log confirms native malloc failure / insufficient system memory, not a test assertion verdict. No current whole-source PASS. Build/lint in this invocation did not finish.
- Worker34676 from this invocation was still present at first post-crash process inspection; unrelated daemon34544 was left untouched. Do not start another build until live workers are resolved. No device operation or user-process stop.
- Retained-report lookup21 focused tests/build/lint previously verified; latest lint0 errors/660 warnings. Historical whole838-test baseline predates current changes. Backend189 plus33 subtests unchanged.
- Next: preserve failure, inspect effective test heap configuration and safely retry current regression after process preflight; complete final evidence reconciliation/device handoff. Goal active; no commit/push or production writes.
## Live regression checkpoint - 2026-12-06: low-memory retry and user status
- Whole Android retry35088 LIVE: p6-android-current-regression-retry.log; current task testDebugUnitTest. Effective test heap=512m, forks=1, forkEvery=10 confirmed in log and worker command. Wrapper34960/daemon29616/worker23380 observed alive. No terminal exit file yet; no current whole-source PASS.
- Previous46973 native-memory failure preserved as p6-android-current-regression-native-memory-fail.log. Only its verified orphan worker34676 was stopped after checking dead parent33368 and exact workspace command. Unrelated Gradle/VS Code processes left untouched.
- User asked remaining work: finish current whole Android unit/build/lint and final requirement/evidence/device-handoff reconciliation. Latest retained-report lookup21 focused tests/build/lint PASS, lint0 errors/660 warnings; backend189 tests plus33 subtests unchanged. Historical whole838 is superseded only when the new run finishes successfully.
- Device/UI/Face/performance NOT RUN; real Iris MISSING/BLOCKED pending SDK/license/hardware. Live PostgreSQL/Redis/Linux image and hosted CI NOT RUN. No device operations, commit/push or production writes. Goal active.
## Handoff preparation checkpoint - 2026-12-06
- Created docs/harness/USER-DEVICE-TEST.md as DRAFT, explicitly NOT RUN / DEFERRED_TO_USER. It covers three-role boundaries, Student account/contact policy, course/profile/dashboard, frozen roster and reopen, trusted Face, duplicate/retry/corrections, retained reports, CSV/provider/audit/backup/migration, visual/accessibility/performance, live runtime/CI and missing real Iris integration.
- Required user-visible limits retained: no offline Student login; Face assertions trusted from authorized teacher app; report lookup catalog is not historical enrollment evidence; current teacher assignment report semantics; local audit not server-verified; export preparation not delivery; PostgreSQL/Redis/Linux/hosted CI unverified; release signing intentionally blocked pending dedicated key configuration.
- Current whole Android retry35088 still running when polled; no second build started. Final evidence reconciliation and entry-point closure remain pending terminal result. Temporary compaction setting retained until final handoff. No device operations or commit/push.

## Entry-point reconciliation checkpoint - 2026-12-06
- Linked START-HERE and both checklist entry points to the current all-ID requirement/evidence matrix and draft USER-DEVICE-TEST. Explicitly identified old unchecked boxes/MISSING entries/reload instructions as historical, without deleting their evidence or turning deferred acceptance into PASS.
- Matrix now links the actual original audit, role/risk/UI sections, specialist reports, phased migration/test plan, baseline records and approval ledger. No Phase 0 restart or duplicate implementation.
- Whole Android retry35088 still LIVE: wrapper34960 and changing worker2076 under daemon29616 observed; final exit unavailable. No new build/device operation, production write or commit/push. Next: terminal regression evidence, resolve actual failures if any, then final handoff and temporary-config cleanup.

### Entry-point validation evidence - 2026-12-06
- Read-only document validation: all relative links in START-HERE.md, USER-DEVICE-TEST.md and p6-final-acceptance-reconciliation.md resolve. All51 unique original feature IDs are represented in the current matrix; this checks traceability, not runtime acceptance.
- Corrected one stale SD01 focused-invocation-pending sentence: lookup45721 is terminal exit0 with21 focused cases and build/lint verified. Whole retry35088 polled again, still LIVE; current output XML directory contains only two old focused files and is not whole-run evidence. No duplicate build started. Final closure remains pending current whole-run result.

## Source identity and reproducibility checkpoint - 2026-12-06
- Created p6-current-source-manifest.json with SHA-256 hashes for503 selected Android/backend/workflow/build source files; current branch main / HEAD2520bdb2 retained. No secret/env/database contents copied. Manifest hash ff6c3b70b8172c3de8335b252e0657e1a4ea0d06b5a277be2f76d4f572ebefd2; scope exclusions explicit.
- Preserved p6-final-regression-memory.init.gradle in artifacts/phase1 so current whole-run worker settings are reviewable independently of ignored .gradle local files. Backend original log rechecked:189 passed +33 subtests,2011 warnings,126.24s; XML222 entries and0 failures/errors/skips.
- Whole Android35088 remains active, final verdict pending; no new build, device operation, production write or commit/push. Final handoff and config cleanup remain pending regression result.


## Verified whole-current Android checkpoint ? 2026-12-06
- Retry35088 TERMINAL exit0; durable exit file contains0; log BUILD SUCCESSFUL in8m24s. Current Android XML:110 suites,853 tests,0 failures/errors/skips. assembleDebug/lintDebug completed; lint0 errors/660 warnings. Evidence: artifacts/phase1/p6-android-current-regression-retry.log, -retry.exit.txt, -summary.json, -green-xml/ and -green-lint.xml. Earlier native-memory failure remains preserved; no assertion failure is hidden.
- Latest backend remains189 passed +33 subtests,0 failures/errors/skips,2011 warnings, SQLite/mock; no backend source change since verification. Counts overlap earlier focused runs and must not be added together.
- All503 source-manifest entries checked unchanged after verification. APK SHA256:3018eec540a2e58049581a373a7e15acadefea2c165057dacb6edcc659c5e0b4;76108640 bytes. No Gradle wrapper/test worker observed after completion. No device operation, production write, commit/push. Next: final evidence/user-device handoff and temporary-config cleanup.


## Final closure checkpoint - 2026-12-06
Status: CLOSED. Delivery: READY_FOR_USER_DEVICE_TEST, not production/device/Iris acceptance. Current Android853 tests/110 suites,0 failures/errors/skips, terminal35088 exit0, debug build/lint complete,660 warnings. Backend189 tests +33 subtests PASS SQLite/mock,2011 warnings. All51 IDs reconciled; final report artifacts/phase1/p6-final-verification-handoff.md and docs/harness/USER-DEVICE-TEST.md record actual results and limits. Real Iris integration MISSING/BLOCKED; device/Face/performance and live PostgreSQL/Redis/Linux/CI acceptance NOT RUN. Only temporary64000 project compaction key/comments removed; no global settings, device operation, production write, commit/push. Existing dirty work preserved. Next action belongs to user: test the recorded debug APK against the checklist; Iris requires verified SDK/license/hardware and missing integration work before acceptance. Historical checkpoints remain preserved.

Final read-only handoff validation:503 manifest files unchanged;110 Android suites/853 tests/0 failures/errors/skips; lint660 Warning issues and0 errors; all51 feature IDs represented; final handoff/matrix/checklist links resolve; temporary config entry absent. No additional build or device test run.
