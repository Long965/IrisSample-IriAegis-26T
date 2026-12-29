<!-- REINTEGRATION_STATUS_BEGIN -->
## Current main reintegration status (overrides historical instructions below)

Base: ee632329ac96f216bef28de3f81c4b1f7f23f232; source reference: 526ebe6e17375f298d6d258d51beaed348708c69. Workspace: D:/IrisSample-Android-Team2-Flash12-Reintegration; branch: feature/flash12-main-reintegration.

R0–R7 COMPLETE on main ee63232. New-source targeted 333/333 PASS (36 suites); separate full unfiltered suite 1333/1333 PASS (177 suites), both 0 fail/error/skip. Debug/QA builds and lint PASS; baseline/final warnings725/733, errors0, added signatures0. Final Audit PASS. GO for review and a user-controlled commit of the new branch. No stage/commit/push/merge/PR performed. Historical ed007fd/ad86278/f594961 results below do not validate this reintegrated source. Preserve Android Flash12 BOTH Local/Server; the dedicated Flash server adapter remains unused pending an official contract.

Current evidence and resume: artifacts/flash12/reintegration/REINTEGRATION_CHECKPOINT.md, REINTEGRATION_TEST_RESULTS.md and REINTEGRATION_RESUME_PROMPT.md. Backend: BLOCKED_PENDING_BACKEND_DATE_NORMALIZATION (production legacy3/3 acceptance not tested). Student UPDATE: BLOCKED_PENDING_VALID_IMAGE_AND_HTTP_EVIDENCE. JVM results do not establish physical camera or production API acceptance. No stage/commit/push/merge/rebase/PR/stash changes authorized.
<!-- REINTEGRATION_STATUS_END -->

## Current resume on ed007fd — 2026-12-28 21:43:14 +07:00
Original Flash baseline f594961; previous bugfix base ad86278; current bugfix base ed007fd3c153bd180a8d73decf2bafd75aa1b776. Verified bugfix stash4bcb99a697a6a49953e936eaaa2aff77852e1243 is retained; CSV stash1a77a3d15e43859cf390e7b25cf1a70b9f9618d6 is untouched. Selective restoration, not blanket apply: documents restored first, source adaptation pending current baseline lint (session2219). Preserve ed007fd ShiftClock/class-day/receipt/per-shift UUID/calendar/archive/report behavior and Android Flash12 in BOTH Local and Server; old red/blue compatibility instructions below are superseded. Do not restore old unrelated audit subject guard. All historical test results below are for old source and are NOT current validation. Old session5900 stopped because source changed. New evidence directory artifacts/flash12/bugfix-ed007fd. No staging/commit/Git mutation, migration or backend/device operation.

# F12-BUG-01 — bàn giao ngày điểm danh cho Nhóm 1

## Trạng thái và nguồn

Backend chưa được sửa trong nhiệm vụ này. Chỉ đọc source tham chiếu Team1 commit `3e4cf7060d7670eef594aa014e51d553198f72ad`, từ ZIP SHA-256 `6b92b85bf1ceb1338b407bbb12939cf4c8f03414e8294776aad80c23e211dc19`. Revision đang deploy chưa được xác nhận. Đường dẫn dưới đây tính từ root source Nhóm 1; bản text tham chiếu nằm trong ignored artifacts/flash12/bug-investigation/team1-3e4cf706.

## Root cause và vị trí

- `server/app/routes.py`, `list_attendance` (1760–1804): GET `/api/v1/attendance`, alias `/attendance`; `date` ưu tiên hơn `checkin_date` tại 1767; chuyển nguyên chuỗi vào repository.
- `server/app/repositories/checkin_repository.py`, `get_history` (138–177), đặc biệt 157–159: equality nguyên chuỗi. Một ngày có hai ISO và một slash sẽ bị chia thành 2/1 khi lọc; số liệu thực tế 3/2/1 do người dùng báo, chưa tái hiện runtime trong phiên này.
- `server/app/models.py`, `CheckinHistory` (394–405): ngày là `String(50)` và `to_dict` trả nguyên chuỗi.
- `server/app/repositories/sync_repository.py`, `_apply_fields`, nhánh checkin_history (756–797): nhận ngày nguyên văn. `_push_outbox_change_list` (325 trở đi) xử lý từng change với savepoint, UUID và LWW; phải giữ hành vi ACK/retry này.
- `checkin_repository.py`, `record_checkin` (15–112): duplicate lookup đã hiểu cả hai dạng; writer vẫn giữ nguyên ngày. Không thay đổi khóa UUID, ca học hoặc quy tắc chống trùng.
- `routes.py` face/identify (1550–1722), `qr_routes.py` khoảng 401: các writer khác và `class_date` phải cùng contract. `server/app/checkins.py` (117–126, 191–194) lọc khoảng trên chuỗi; cần rà cả endpoint này và summary.
- `docs/openapi.yml` 1004–1006, 5279–5290: REST đã khai báo `format: date`. Generic sync payload tại 1436–1439 chưa ràng buộc ngày theo từng bảng.

## Contract đề nghị

Ngày lịch trên wire/lưu mới: **`yyyy-MM-dd`**, ASCII, dấu gạch ngang, đúng ngày thực tế. Chấp nhận đọc legacy đúng `dd/MM/yyyy` và ISO, parse nghiêm ngặt; không nhận timestamp thay ngày hoặc tự rollover ngày sai. Null/rỗng/sai định dạng phải có lỗi rõ theo endpoint, không thay bằng hôm nay. Thống nhất semantics ngày ca học theo `Asia/Ho_Chi_Minh`, gồm ca qua nửa đêm; không chuyển ngày lịch qua UTC.

Tập trung normalization tại biên request/writer/sync ingest/response. Android chuẩn hóa bản sao payload pending, giữ UUID/change_id/updated_at/giờ và dữ liệu local cũ; Backend phải tìm theo UUID trước, echo UUID ổn định. Không sinh UUID mới, đổi ID, replay dữ liệu đã ACK hoặc coi đổi cách viết ngày là một lượt điểm danh mới.

## Đọc dữ liệu lịch sử trước migration

Với filter hợp lệ, parse thành một ngày rồi match cả hai biểu diễn hợp lệ tương đương (hoặc expression/date projection có strict validation). Giữ nguyên filter quyền, subject/student, soft-delete, sort, limit/offset. `total/count` phải được tính trên cùng tập trước pagination. Không union hai request ở client, không gọi lại endpoint ghi attendance để bù dữ liệu.

Các filter khoảng và summary cần so sánh ngày lịch đã parse; thứ tự từ điển trên slash không có nghĩa thứ tự ngày. Dữ liệu invalid vẫn giữ để điều tra; không âm thầm sửa, xóa hoặc biến thành ngày hợp lệ. Ghi thống kê lỗi đã ẩn danh, không ghi ảnh/vector/token.

## Dữ liệu cũ và rủi ro migration

Không chạy migration hay SQL ghi trên DB thật trong nhiệm vụ Android. Nhóm 1 lập kế hoạch riêng, sao lưu/dry-run và xin duyệt nếu muốn đổi các ngày legacy hợp lệ **tại cùng row**, giữ checkin_id/UUID/giờ/soft-delete/các tham chiếu. Rà unique constraints, chỉ mục, LWW updated_at, sync seq/triggers, clients cũ và rollback trước khi triển khai. Không gộp các row khác nhau chỉ vì cùng ngày; khác ca/giờ/sinh viên/môn vẫn là lượt khác theo quy tắc hiện hành. Xung đột hai row cùng tuple phải được báo riêng, không tự hợp nhất hay cấp lại khóa.

Chuẩn hóa response cùng UUID có thể làm local cập nhật tại chỗ qua sync pull. Không ép các thiết bị gửi lại bản ghi đã sync chỉ để đổi format; không thay đổi trạng thái sync vì formatting. Nếu Backend đổi UUID theo natural key sẽ phá bảo đảm replay; cần chứng minh bằng test trước rollout.

## Test Nhóm 1 cần bổ sung

1. Fixture cùng scope: một slash + hai ISO ngày 2026-12-28; khác UUID/giờ hợp lệ. Không lọc và ISO filter đều trả đúng ba ID, không trùng; legacy alias theo chính sách tương thích cũng đủ ba. Kiểm tra total/count và tất cả trang.
2. Thêm ngày khác, scope không được phép, soft-delete; kết quả không lọt quyền. Cả `date`/`checkin_date`, thiếu tham số, alias precedence và invalid input có contract rõ.
3. REST/face/identify/QR/sync INSERT và UPDATE ghi ISO, đọc legacy; sync HTTP200 partial failure chỉ ACK item thành công, invalid date không làm rơi item khác.
4. Retry cùng change_id/UUID sau lost ACK và pull nhiều thiết bị: một row, ID/UUID/giờ nguyên vẹn. Bản ghi đã ACK không bị yêu cầu gửi lại. Khác giờ/ca không bị gộp.
5. Cuối tháng/năm, 2028-02-29 hợp lệ, 2027-02-29 và 31/02 không hợp lệ; null/rỗng/timestamp/sai separator; ISO idempotent.
6. Vietnam 23:59/00:00 và ca qua nửa đêm: giữ `class_date` semantics hiện hành, không dịch ngày bởi timezone.
7. Range `/checkins`, summary, export và response serialization đều hiểu lịch sử hỗn hợp; không chỉ sửa GET attendance.

## Điều kiện nghiệm thu liên thông

Nhóm 1 xác nhận revision/contract triển khai; trên cùng tài khoản/scope/pagination của ca báo lỗi: không filter = 3, `date=2026-12-28` = 3; tập ID/UUID trước/sau không mất/trùng, giờ không đổi. Sau Local offline → sync → pull → history phải giữ cùng UUID; retry không thêm lượt. Dùng dữ liệu được phép và chỉ lưu bằng chứng đã ẩn danh.

Cho tới khi có bằng chứng này, trạng thái F12-BUG-01 là phần Android hoàn thành khi validation đạt yêu cầu, nhưng nghiệm thu toàn bộ **BLOCKED_PENDING_BACKEND_DATE_NORMALIZATION**, không phải FIXED_AND_VERIFIED.

## Bổ sung cho current Android ed007fd

Android hiện tính class day theo ShiftClock/currentSlot và giữ UUID riêng từng ca, rồi mới đổi biểu diễn ngày sang ISO. Ca sau 00:00 có thể vẫn mang ngày bắt đầu buổi trước. Backend cần thống nhất với semantics này và `class_date`, không thay ngày bằng ngày đồng hồ thiết bị/server tại thời điểm ingest. Calendar sync (sessions/ignored/joined/excused) dùng keys yyyyMMdd và slot riêng; không đổi contract đó như một thao tác replace-all. Giữ UUID/hậu tố ca và toàn bộ ID/giờ khi normalize dữ liệu lịch sử.
