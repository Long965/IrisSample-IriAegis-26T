<!-- REINTEGRATION_STATUS_BEGIN -->
## Current main reintegration status (overrides historical instructions below)

Base: ee632329ac96f216bef28de3f81c4b1f7f23f232; source reference: 526ebe6e17375f298d6d258d51beaed348708c69. Workspace: D:/IrisSample-Android-Team2-Flash12-Reintegration; branch: feature/flash12-main-reintegration.

R0–R7 COMPLETE on main ee63232. New-source targeted 333/333 PASS (36 suites); separate full unfiltered suite 1333/1333 PASS (177 suites), both 0 fail/error/skip. Debug/QA builds and lint PASS; baseline/final warnings725/733, errors0, added signatures0. Final Audit PASS. GO for review and a user-controlled commit of the new branch. No stage/commit/push/merge/PR performed. Historical ed007fd/ad86278/f594961 results below do not validate this reintegrated source. Preserve Android Flash12 BOTH Local/Server; the dedicated Flash server adapter remains unused pending an official contract.

Current evidence and resume: artifacts/flash12/reintegration/REINTEGRATION_CHECKPOINT.md, REINTEGRATION_TEST_RESULTS.md and REINTEGRATION_RESUME_PROMPT.md. Backend: BLOCKED_PENDING_BACKEND_DATE_NORMALIZATION (production legacy3/3 acceptance not tested). Student UPDATE: BLOCKED_PENDING_VALID_IMAGE_AND_HTTP_EVIDENCE. JVM results do not establish physical camera or production API acceptance. No stage/commit/push/merge/rebase/PR/stash changes authorized.
<!-- REINTEGRATION_STATUS_END -->

## Current resume on ed007fd — 2026-12-28 21:43:14 +07:00
Original Flash baseline f594961; previous bugfix base ad86278; current bugfix base ed007fd3c153bd180a8d73decf2bafd75aa1b776. Verified bugfix stash4bcb99a697a6a49953e936eaaa2aff77852e1243 is retained; CSV stash1a77a3d15e43859cf390e7b25cf1a70b9f9618d6 is untouched. Selective restoration, not blanket apply: documents restored first, source adaptation pending current baseline lint (session2219). Preserve ed007fd ShiftClock/class-day/receipt/per-shift UUID/calendar/archive/report behavior and Android Flash12 in BOTH Local and Server; old red/blue compatibility instructions below are superseded. Do not restore old unrelated audit subject guard. All historical test results below are for old source and are NOT current validation. Old session5900 stopped because source changed. New evidence directory artifacts/flash12/bugfix-ed007fd. No staging/commit/Git mutation, migration or backend/device operation.

# FLASH12 — POST-INTEGRATION BUG INVESTIGATION

Ngày điều tra: 2026-12-28, Asia/Ho_Chi_Minh. Phạm vi: điều tra source, contract, baseline và bằng chứng có sẵn; **chưa triển khai bản sửa**.

## 1. Kết luận và mức độ chắc chắn

| Vấn đề | Kết luận từ bằng chứng hiện có | Phân loại / trách nhiệm |
| --- | --- | --- |
| F12-BUG-01, High/P1 | **Xác nhận cơ chế lỗi trong source**: Local lưu ngày `dd/MM/yyyy`, Server ghi ISO; sync chuyển nguyên chuỗi Local vào cột chuỗi; API lịch sử Nhóm 1 lọc bằng equality nguyên văn. Với dữ liệu cùng ngày ở hai dạng, truy vấn một dạng bỏ sót dạng kia. | Lỗi tương thích ngày có sẵn ở Android baseline và contract liên nhóm; Nhóm 1 chủ trì sửa API đọc/ghi/compatibility, Nhóm 2 phối hợp chuẩn hóa biên sync. **Không có bằng chứng đây là regression do commit Flash12.** |
| Sự cố 3/2/1 được báo cáo | Phù hợp trực tiếp với cơ chế trên, nhưng chưa có endpoint thực tế, response/SQL đã ẩn danh và revision triển khai để gắn chắc chắn sự cố với route/revision cụ thể. | Chưa tái hiện độc lập; không xác nhận trạng thái PostgreSQL production. |
| Hai Student UPDATE dùng ảnh màu trơn | **Chưa xác nhận root cause của hai lần chạy**. Source có các nhánh từ chối ảnh, không có mặt, vector, trùng ảnh/mặt; sync có partial failure ngay cả khi HTTP 200. Ảnh màu trơn không phải positive fixture hợp lệ cho nhận diện khuôn mặt. | Tách riêng khỏi F12-BUG-01; chưa đủ bằng chứng gọi là lỗi đồng bộ hoặc Flash regression. Nhóm 2 cung cấp outbox/client evidence, Nhóm 1 cung cấp rejection/Face Service evidence. |
| Guard audit chưa commit có sẵn lúc bắt đầu | `TransactionalOperationAudit.java:117` mới yêu cầu subject khác null/rỗng. Nếu global Student save truyền null và không ở chế độ suppression, sẽ throw trước commit/outbox/HTTP. | Rủi ro điều kiện được xác nhận từ source worktree, **không thuộc commit Flash12**, chưa biết có trong APK đã thử hay có liên quan hai UPDATE. Giữ nguyên, không tự sửa. |

Đây là kết luận source, không phải nghiệm thu camera thật, Server chính thức hoặc bản sửa. Không thay threshold, Face Detection, Liveness, R50 hay dữ liệu để ép PASS.

## 2. Nguồn và provenance

- Workspace: `D:/IrisSample-Android-Team2-Flash12`; branch `feature/flash12-local-server-integration`.
- HEAD giữ nguyên: `ad86278ba438dd4b1e3a7edf5ea3ba9482c3c993`; parent/baseline `f5949611ac113e15966cadfefa4cf0c04c24cbf2`.
- Local remote-tracking ref `origin/feature/flash12-local-server-integration` bằng HEAD khi kiểm tra. Người dùng xác nhận đã push; điều tra này không fetch hoặc xác nhận lại GitHub từ xa.
- Đã đọc sáu checkpoint. Phase11 final audit bị yêu cầu điều tra mới thay thế; không tuyên bố `FLASH12_FINAL_AUDIT.md` đã hoàn thành.
- Team1 ZIP tìm thấy: `D:/Downloads/Project_HKDN-main (1).zip`, 42,272,001 bytes. Dù tên khác `Project_HKDN-main (1)(1).zip` trong mô tả, ZIP archive comment ghi đúng commit **`3e4cf7060d7670eef594aa014e51d553198f72ad`**.
- ZIP SHA-256: `6B92B85BF1CEB1338B407BBB12939CF4C8F03414E8294776AAD80C23E211DC19`.
- Chỉ sao chép 30 file text source/doc/test cần đọc vào thư mục ignored `artifacts/flash12/bug-investigation/team1-3e4cf706/`; không chạy source tham chiếu, không giải nén ảnh/model/database/.env. Manifest chính và bổ sung giữ đường dẫn, kích thước, SHA-256 từng file.
- Trong các bảng bên dưới, **A/** = `app/src/main/java/com/iritech/irissample/`; **T1/** = thư mục tham chiếu `artifacts/flash12/bug-investigation/team1-3e4cf706/`. Số dòng là bản đã đọc tại thời điểm điều tra.

### Bằng chứng runtime có và còn thiếu

Người dùng báo cáo: không lọc ngày có 3 lượt; lọc `2026-12-28` có 2; lọc `28/12/2026` có 1; đã tái hiện hai lần và đối chiếu PostgreSQL. Đây là **bằng chứng do người dùng cung cấp**, chưa có output SQL/HTTP để kiểm tra độc lập. Không suy ra ba lượt là bản ghi trùng, cùng sinh viên hay cùng ca khi thiếu chi tiết.

Đã rà checkpoint, báo cáo, Flash build/test artifacts và bốn file text `artifacts/phase1/huong-a/loi-*.txt`. Không tìm thấy request/response hoặc rejection runtime cho hai sự cố này. Log/XML V1/C8 là kiểm thử tích hợp Flash trước đó, không chứng minh API ngày hay hai Student UPDATE production đã PASS. Không có quyền truy cập DB/Server đang chạy được cung cấp, nên không thực thi truy vấn hoặc gọi API.

## 3. F12-BUG-01: luồng ngày hoàn chỉnh

### 3.1 Local Mode → SQLite → outbox

| File / phương thức | Dòng | Hành vi đã xác minh |
| --- | --- | --- |
| A/StudentListActivity.java `markAttendance` | 1012, 1017, 1039–1042 | Ngày hiển thị `dd/MM/yyyy`; worker gọi `AttendanceRecorder.record`. |
| A/AttendanceRecorder.java `record` | 33–65 | Formatter `dd/MM/yyyy` ở 41; timezone `Asia/Ho_Chi_Minh` ở 43–44; ghi `checkin_date=date.format(now)` ở 59; insert ở 60. Enrollment, ca, quyền và chống trùng vẫn được kiểm tra. |
| A/DatabaseHelper.java schema / sync triggers | 201; 374–386 | SQLite `checkin_date TEXT`; insert/update tạo outbox cho `checkin_history`, không chuẩn hóa ngày. |
| A/sync/data/SQLiteSyncRepository.java `getPendingChanges` | 190, 226–258 | Lấy payload có sẵn hoặc nạp row; sanitize rồi tạo `SyncChange`. |
| Cùng file, `loadPayload` / `cursorToJson` | 600–625; 629–650 | Query row và đưa cột string vào JSON nguyên văn. |
| Cùng file, `sanitizePushPayload` | 1288 trở đi | Xử lý media/credential/vector; không đổi `checkin_history.checkin_date`. Natural key tại 1214 cũng chứa ngày nguyên văn. |
| A/sync/manager/SyncManager.java | 230–231 | Gửi `SyncPushRequest(deviceId, pendingChanges)`; không đổi ngày. |
| A/sync/api/SyncApiService.java | 18–25 (sync methods) | Giao tiếp sync push/pull; contract ngày không được chuẩn hóa trong interface. |
| T1/server/app/repositories/sync_repository.py `_apply_fields` | 756–797 | Kiểm tra enrollment; 795–797 gán `checkin_time/checkin_date` trực tiếp từ payload. |
| T1/server/app/models.py `CheckinHistory` | 394, 396–405 | `checkin_date=db.String(50)`; `to_dict` trả nguyên giá trị. Đây là schema **source**, chưa xác nhận schema DB triển khai. |

Local tạo dữ liệu offline; lịch sử sẽ đi qua đường sync khi sync được phép chạy sau đó. Không khẳng định Local Mode tự gọi Server ngay lúc ghi. DemoData/DemoAttendanceStore là đường demo riêng, không dùng làm bằng chứng ngày production.

### 3.2 Server Mode → API → Server DB → response

| File / phương thức | Dòng | Hành vi |
| --- | --- | --- |
| A/StudentListActivity.java `handleOnlineCapture` | 1218–1243 | Sau kiểm tra phiên/quyền/liveness, gọi identify hoặc checkIn; không gọi writer Local tại đây. |
| A/ServerFaceRequest.java `checkIn` | 129–160 | Request ngày `yyyy-MM-dd` ở 132, timezone Việt Nam; gửi ở 144–145; formatter `dd/MM/yyyy` ở 134 chỉ dùng UI. Response có receipt phải là ISO ở 155–160. |
| A/sync/api/SyncApiService.java | 59, 64–69 | `POST /api/v1/attendance/face/identify` hoặc multipart `/api/v1/attendance/face`, phần `checkin_date`. |
| T1/server/app/routes.py handler check-in | 1550; 1602–1604; 1643–1648 | Ngày do client gửi giữ nguyên; thiếu ngày ở face check-in thì sinh `class_date(...).isoformat()`; chuyển vào repository. |
| T1/server/app/routes.py identify | 1718–1722 | Server tự sinh ngày ISO theo `class_date`. |
| T1/server/app/repositories/checkin_repository.py `record_checkin` | 15; 36–43; 81–85 | Dùng cả ISO và slash để **tìm bản ghi trùng**, nhưng tạo row vẫn giữ nguyên `checkin_date` đầu vào. Tìm duplicate hai dạng không đồng nghĩa chuẩn hóa dữ liệu lưu. |
| T1/server/app/qr_routes.py | 401 | Writer QR cũng dùng `day.isoformat()`; đây là luồng có sẵn, không thay đổi. |

Response và sync pull dùng `CheckinHistory.to_dict` nên giữ dạng đang lưu; phía Android `SQLiteSyncRepository` gán primitive string về DB tại 946–962, không chuyển ngày. Không phát sinh insert điểm danh mới trong cuộc điều tra.

### 3.3 Endpoint lọc lịch sử và contract Nhóm 1

**Endpoint chính tìm từ source:** `GET /api/v1/attendance`, alias root `/attendance`.

- T1/server/app/__init__.py:288–289 đăng ký cùng blueprint ở `/api/v1` và root.
- T1/server/app/routes.py:1760–1804, `list_attendance`: `subject_id`, `student_id`, `date` hoặc `checkin_date`, `limit`, `offset`. Khi cả hai tham số ngày có giá trị, `date` được ưu tiên theo biểu thức ở 1767. Response có `items`, `attendance` (alias), `total`, `count`, `limit`, `offset`.
- T1/server/app/repositories/checkin_repository.py:138–177, `get_history`: lọc soft-delete và quyền trước; **157–159 dùng `CheckinHistory.checkin_date == checkin_date`**, không parse hoặc tạo các biểu diễn tương đương. `total` tính sau lọc.
- T1/docs/openapi.yml:5279–5290 khai báo `date` và `checkin_date` là string **`format: date`**; `AttendanceCreate.checkin_date` tại 1004–1006 cũng là `format: date` (ISO calendar date). Code route không enforce format này khi đọc lịch sử.
- `SyncChange.payload` tại 1436–1439 chỉ là object `additionalProperties: true`, không ràng buộc riêng định dạng ngày `checkin_history`. Tài liệu sync v2 tập trung vector/avatar, chưa chốt rõ cách chuyển ngày legacy qua sync.

Như vậy có ba lớp không thống nhất: Local/slash, REST/ISO, generic sync/không ràng buộc. Cột varchar và writer passthrough cho phép cả hai tồn tại; equality đọc làm một ngày bị chia thành hai nhóm. Nếu cùng scope chứa hai row ISO và một row slash như báo cáo, lọc mỗi chuỗi sẽ chọn nhóm tương ứng. Đây là giải thích logic có điều kiện, **không phải SQL output mới**.

Các đường đọc khác cần phân biệt:

- `GET /api/v1/checkins` (T1/server/app/checkins.py:159): `date_from/date_to` chỉ parse ISO tại 117–126, so sánh khoảng nguyên chuỗi tại 191–194 khi cột là text. Dữ liệu slash cũng có thể gây thiếu/sai kết quả khoảng. Không dùng hành vi endpoint này để khẳng định đã tái hiện route `/attendance`.
- Android đang có history local sử dụng `DatabaseHelper.sqlDateKey` (1613–1624 chuyển cả hai dạng về khóa `yyyyMMdd`), Student Self API `/api/v1/student/me/history` không có query ngày (StudentSelfApi.java:16), và `SubjectRemote.summaryPath` (151–165) gửi ISO `date_from/date_to` đến `attendance-summary`. Không tìm thấy Android gọi trực tiếp GET `/attendance` với hai query ngày đã báo cáo; nhiều khả năng cần đối chiếu request của công cụ/Web phía kiểm thử, chưa xác nhận công cụ nào.
- `backend/` đi kèm Android là **source tham chiếu khác**: `backend/server/app/routes.py:704–724` GET `/attendance/face` parse ISO rồi dùng `_attendance_row_date` (624–625) để match cả ISO/slash. Không dùng logic này thay cho Team1 `3e4cf706` hoặc khẳng định nó đã được deploy. Chưa sửa backend nào.

### 3.4 So sánh baseline và kết luận regression

Commit Flash `ad86278` có 19 file thay đổi/thêm: 6 checkpoint, `FaceCaptureActivity`, 5 lớp Flash và 7 file test Flash. Toàn bộ delta đã đối chiếu bằng Git chỉ đọc.

Các blob baseline/HEAD bằng nhau: `AttendanceRecorder`, `ServerFaceRequest`, `DatabaseHelper`, `StudentListActivity`, `SQLiteSyncRepository`, `SyncApiService`, `StudentSelfApi`, `SubjectRemote`, `StudentDetailRepository`, `TransactionalOperationAudit`; đối chiếu bổ sung `SyncManager`, `RetrofitSyncApi`, `StudentPhotoCodec`, `StudentRepository`, `FaceRepository`, `FaceEmbeddingConverter`, `AddStudentActivity` và 3 file bundled backend. Evidence nằm trong `baseline-comparison.json` và `baseline-comparison-extra.json`.

**Phân loại chính xác:** cách Local lưu slash, Server gửi ISO và sync không chuẩn hóa đã tồn tại ở Android `f594961`. Vì các file liên quan không đổi, không có bằng chứng một thay đổi ngày/sync trong Flash gây lỗi này. Defect đọc nguyên chuỗi xác nhận ở source Team1 `3e4cf706`; chưa có revision Backend trước tích hợp hoặc revision triển khai thực tế để khẳng định Backend bắt đầu lỗi từ thời điểm nào. Không tuyên bố đã tái hiện sự cố production trên baseline.

### 3.5 Chủ trách nhiệm và phương án sửa đề xuất (chưa thực hiện)

1. **Nhóm 1 chủ trì P1:** canonicalize ngày request/response, sync ingest và writer ở một quy tắc chung; API lịch sử phải đọc đầy đủ ngày legacy cùng nghĩa trong giai đoạn tương thích. Rà cả filter equality, khoảng, summary và duplicate/idempotency. `total/count` phải cùng scope/quyền/pagination. Không chỉ đổi query phía client để che mất nhóm dữ liệu còn lại.
2. **Nhóm 2 phối hợp:** sau khi contract được duyệt, chuẩn hóa ngày ở biên wire/sync sang ISO; UI vẫn có thể hiển thị `dd/MM/yyyy`. Cân nhắc payload outbox đã xếp hàng, pull dữ liệu cũ và phiên bản ứng dụng cũ. Không đổi hàng loạt SQLite hoặc writer khi chưa có kế hoạch tương thích.
3. **Liên nhóm:** chốt ý nghĩa ngày ca học tại timezone Việt Nam, gồm ca qua nửa đêm; không đồng nhất tùy tiện ngày thiết bị với `class_date`. Chốt invalid date behavior, alias precedence và query schema trong OpenAPI/sync contract.
4. Nếu cần canonicalize dữ liệu Server cũ: lập kế hoạch riêng, dry-run/backup, kiểm tra UUID, sinh viên/môn/ca/soft-delete và chống trùng trước khi xin phép migration. **Chưa sửa schema hoặc dữ liệu**, không gộp ba lượt trong báo cáo thành duplicate.

## 4. Student UPDATE — điều tra riêng

### 4.1 Những nhánh source đã xác nhận

| Giai đoạn | Source | Cách phân biệt |
| --- | --- | --- |
| Chọn ảnh Local | A/AddStudentActivity.java:407–423 | ML Kit bắt buộc đúng một mặt và bounds hợp lệ; ảnh màu trơn không phải positive test. `saveStudent`:599–610 kiểm tra vector 192/512 và gửi vào repository, không bypass. |
| Lưu / so khớp | A/database/face/FaceRepository.java:132–184; database/StudentRepository.java:91–126 | Kiểm tra vector, so với khuôn mặt cũ và trùng người khác; dùng R50 khi active; thay ảnh khác người có thể bị từ chối đúng thiết kế. |
| Audit worktree | A/TransactionalOperationAudit.java:109–117; database/StudentRepository.java:118–120 | Guard subject mới có sẵn khi bắt đầu có thể throw cho global save null-subject, rollback trước sync. AddStudentActivity:85–90 cho phép global scope; StudentDetailActivity:252–253 không thêm subject nếu null. Phải biết scope/stacktrace/APK mới gắn với sự cố. |
| Payload | A/sync/data/SQLiteSyncRepository.java:232–236, 629–676, 1324 trở đi | Full student payload chuyển blob thành `face_embedding` 192D và kèm photo qua StudentPhotoCodec; profile-only UPDATE chỉ lấy `student_id/full_name/email/phone`. Phải biết loại UPDATE, không giả định mọi UPDATE đều gửi ảnh. |
| Validate 192D | T1/server/app/repositories/sync_repository.py:78–107, 423–424 | Mảng phải đúng 192 số hữu hạn, không boolean; lỗi đầu vào là validation. 512D/model/SHA do client gửi không được tin ở nhánh students. |
| Decode ảnh | Cùng file `_process_student_offline_photo`:875–930; T1/server/app/services/student_photo_service.py:126–170 | Base64/file/image hợp lệ, giới hạn ảnh và normalize JPEG; ảnh màu trơn có thể qua bước decode này. Trùng SHA có nhánh từ chối riêng. |
| Face / embedding Server | T1/server/app/repositories/sync_repository.py:1011–1069; services/face_service_client.py:501–545 | Gọi Face Service thật; không cho mock trong luồng này; `NO_FACE` thành `NoFaceDetectedError`; invalid image, multiple faces, chất lượng là nhánh khác. Lỗi sinh vector được bọc thành ValueError với thông báo tổng quát; log Server cần giữ nguyên nhân bên trong để phân loại. |
| Vector trả về | services/face_service_client.py:258–294; sync_repository.py:1033–1056 | Đúng model yêu cầu, đúng 512D và 192D, số hữu hạn, vector khác 0. Kiểm tra này khác với phát hiện mặt; vector giả đủ chiều không chứng minh ảnh mặt hợp lệ. |
| Commit / response | sync_repository.py:421–491, 1071–1098; routes.py:2770–2799 | Savepoint theo item; thất bại rollback item, không lưu ảnh/vector mới; push trả HTTP200 với `failed_change_ids/error_message`, có thể có item khác thành công. Toàn request lỗi có thể422/409 hoặc lỗi quyền/dịch vụ khác. |
| Client xử lý | A/sync/manager/SyncManager.java:237–264; sync/data/SQLiteSyncRepository.java:377–392 | Chỉ ID được xác nhận mới mark synced; failed IDs thành FAILED có `last_error`, retry/backoff. Lỗi payload local, HTTP4xx, network khác với server validation item. |

**Lưu ý contract/model:** T1/docs/sync_payload_schema_contract.md v2 và một số comment/method variable nói MBF, nhưng **T1/server/app/services/face_service_client.py:16 đặt `DEFAULT_FACE_MODEL = "r50"`**. Sync thực tế truyền constant này tại 1024 và kiểm tra trả về tại 1035. Tài liệu chưa đồng bộ với code; Nhóm 1 phải xác nhận cấu hình/model triển khai. Không có cơ sở thay Android R50 bằng MBF, và không có thay đổi model trong điều tra.

### 4.2 Root cause của hai UPDATE còn chưa xác nhận

Ảnh màu trơn là một lý do hợp lý để bị từ chối khi yêu cầu khuôn mặt thật, nhưng **không có log `NO_FACE`, HTTP status, failed ID hoặc stacktrace thực tế** cho hai hồ sơ. Chưa thể loại trừ ảnh hỏng/trùng, vector sai chiều, lỗi model/service, quyền, conflict/LWW, payload lỗi hoặc guard worktree trước HTTP. Cũng chưa biết đây là UPDATE thông tin, UPDATE ảnh hay cập nhật trực tiếp Server.

Source mô tả HTTP200 partial failure nên không dùng status200 hoặc nút bấm thành công để khẳng định đã đồng bộ. LWW timestamp cũ bị skipped (sync_repository.py:428–434) là tình huống khác với failed validation; cần đọc cả `applied/skipped/synced_change_ids/failed_change_ids`.

**Phân loại:** chưa xác nhận sync defect/regression. Các file Student/photo/sync đã đối chiếu không đổi so với baseline; guard chưa commit là ngoại lệ đã tồn tại trong worktree khi bắt đầu, không đưa vào kết luận Flash commit. Không sửa hoặc xóa guard đó.

### 4.3 Đề xuất kiểm thử lại sau khi được duyệt

- Dùng ảnh khuôn mặt được chủ thể cho phép, đủ sáng, đúng một người, không màu trơn; mỗi hồ sơ dùng đúng người và ảnh không trùng trái quy tắc. Không ghi ảnh, embedding hoặc thông tin cá nhân vào tài liệu Git.
- Tách UPDATE thông tin giữ ảnh, UPDATE ảnh cùng người, đổi ảnh khác người (negative), ảnh không mặt (negative), vector sai/NaN (negative), trùng ảnh/mặt (negative) và network/service failure.
- Ghi ID đã ẩn danh, scope lớp/global, app/Server revision, request shape (tên trường và số chiều, không giá trị vector), HTTP code, failed/synced mapping, rejection reason, outbox state và version trước/sau. Negative bị từ chối đúng là PASS của validation, không phải positive sync PASS.
- Đối chiếu retry cùng UUID/change ID, partial batch không làm mất item hợp lệ, thất bại không ghi đè ảnh/vector cũ, LWW skipped không bị diễn giải là dữ liệu mới đã áp dụng. Kiểm thử guard null-subject ở phạm vi riêng nếu thay đổi đó được chủ sở hữu tiếp tục.
- Chạy Face Detection/Liveness/R50 đầy đủ theo luồng thật. Không bỏ qua gate, chỉnh threshold hoặc cấp vector giả để buộc test thành công.

## 5. Test case cần bổ sung cho ngày (đề xuất, chưa chạy)

1. Fixture có cùng ngày lịch ở cả ISO/slash, kèm ngày khác: không lọc, ISO filter và alias phải trả đủ tập cùng nghĩa theo contract đã duyệt; so sánh total/count, pagination và thứ tự.
2. Local offline → sync → GET history → pull máy khác: kiểm tra ngày wire canonical, UI, UUID, không thêm điểm danh trùng; retry cùng change không thêm row.
3. Kết hợp Local, Server face/identify, QR và dữ liệu legacy; kiểm tra cả `/attendance`, `/checkins` range, summary và local SQL date key.
4. Ngày nhuận, ngày không hợp lệ/null, cả hai alias, timezone Việt Nam, sát nửa đêm/ca qua ngày; không tự sửa ngày lịch sang sai ca.
5. Cùng sinh viên/môn/ca ở hai dạng, nhiều ca trong ngày và soft-delete: giữ đúng duplicate/idempotency semantics; không gộp nhầm lượt hợp lệ.
6. Quyền khác lớp/tài khoản, filter student/subject và soft-delete vẫn giới hạn đúng dữ liệu sau chuẩn hóa.

## 6. Lệnh kiểm tra chỉ đọc cho người vận hành

Các lệnh dưới đây **chưa được chạy trong điều tra**. Chạy trên đúng môi trường được phép; giữ cùng tài khoản, scope, pagination và revision khi so sánh. Chỉ gửi lại số đếm và thông báo đã ẩn danh, không token/ảnh/embedding/thông tin sinh viên.

### 6.1 GET history, ba cách lọc

PowerShell; các biến môi trường chứa base origin (không kèm `/api/v1`), token và subject ID của phạm vi thử hiện có. Không ghi giá trị token vào report hoặc command history.

```powershell
$base = $env:FLASH12_API_BASE.TrimEnd('/')
$headers = @{ Authorization = 'Bearer ' + $env:FLASH12_READ_TOKEN }
$scope = 'subject_id=' + [uri]::EscapeDataString($env:FLASH12_AUDIT_SUBJECT_ID)
# Nếu lần thử ban đầu có student_id, thêm cùng student_id cho cả ba request.
foreach ($day in @('', '2026-12-28', '28/12/2026')) {
    $uri = "$base/api/v1/attendance?${scope}&limit=500&offset=0"
    if ($day) { $uri += '&date=' + [uri]::EscapeDataString($day) }
    $response = Invoke-WebRequest -UseBasicParsing -Method Get -Uri $uri -Headers $headers
    $body = $response.Content | ConvertFrom-Json
    [pscustomobject]@{
        filter = $day; http = [int]$response.StatusCode
        total = $body.total; count = $body.count; pageItems = @($body.items).Count
    }
    $body.items | Group-Object checkin_date | Select-Object Name, Count
}
```

Nếu response là lỗi, lưu HTTP code và error code/message đã ẩn danh. Nếu tổng lớn hơn một trang, so `total` và đọc hết các trang trước khi kết luận. Thử `checkin_date` alias riêng nếu đó là request gốc. Với `/checkins`, dùng `date_from/date_to` ISO theo endpoint riêng; không đổi endpoint ngầm khi đối chiếu kết quả cũ.

### 6.2 PostgreSQL: schema và số đếm ngày, không sửa dữ liệu

Ví dụ dùng psql với biến `subject_id` do người vận hành gán trong phiên. Thêm cùng student filter nếu lần thử gốc có; DB count phải dùng cùng scope/quyền/soft-delete như API, không so toàn database với một tài khoản lớp. Xác minh schema thực trước nếu không phải `public`.

```sql
BEGIN TRANSACTION READ ONLY;
SET LOCAL statement_timeout = '5s';

SELECT table_schema, data_type, character_maximum_length
FROM information_schema.columns
WHERE table_name = 'checkin_history' AND column_name = 'checkin_date';

SELECT checkin_date, count(*) AS rows
FROM public.checkin_history
WHERE deleted_at IS NULL AND subject_id = :'subject_id'
GROUP BY checkin_date
ORDER BY checkin_date;

SELECT count(*) AS scope_total,
       count(*) FILTER (WHERE checkin_date = '2026-12-28') AS iso_rows,
       count(*) FILTER (WHERE checkin_date = '28/12/2026') AS slash_rows,
       count(*) FILTER (WHERE checkin_date IN ('2026-12-28','28/12/2026')) AS same_day_rows
FROM public.checkin_history
WHERE deleted_at IS NULL AND subject_id = :'subject_id';

ROLLBACK;
```

Đây là câu lệnh chẩn đoán dựa trên schema source, không phải kết quả đã quan sát. Không chạy UPDATE/ALTER/DELETE/migration để làm số đếm khớp.

### 6.3 Student UPDATE: outbox và log hiện có

Trên **bản sao database đã được phép truy cập**, mở SQLite ở chế độ read-only, không mở app để kích sync lại. Ví dụ `sqlite3.exe -readonly "<COPY_DB>"` rồi:

```sql
PRAGMA query_only = ON;
SELECT change_id, table_name, operation, status, retry_count, next_retry_at,
       last_error
FROM sync_outbox
WHERE table_name = 'students' AND operation = 'UPDATE'
  AND change_id IN ('<CHANGE_ID_1>', '<CHANGE_ID_2>');
```

Ẩn danh ID và phần cá nhân trong `last_error` trước khi gửi; không SELECT payload/ảnh/vector/password. Nếu không có outbox item, kiểm tra stacktrace lưu local/audit trước khi gọi đó là sync failure. Với log Server/Face Service đã có, tìm `SYNC_FACE`, `Sync Push không thể sinh vector`, `NO_FACE`, `VALIDATION_ERROR`, change ID/request ID và thời gian tương ứng; không kích hoạt thêm POST/PUT trong nhiệm vụ điều tra. Cần thêm HTTP code + các trường `failed_change_ids`, `synced_change_ids`, `error_message`, `applied`, `skipped` đã ẩn danh của request thực.

## 7. Bảo toàn, trạng thái và blocker

- Không sửa production code, backend, DB/schema/dữ liệu, model hoặc Flash; không build/test/API/device/ADB/emulator operations trong điều tra. Chỉ đọc source/Git/log và viết báo cáo/checkpoint/ignored evidence.
- Không stage/commit/push/merge/rebase/reset/clean/checkout; không sửa main hoặc project cũ. Staging vẫn trống; HEAD/branch giữ nguyên.
- Hai thay đổi có sẵn lúc bắt đầu được giữ: blank line trong `FLASH12_TEST_RESULTS.md` và guard `TransactionalOperationAudit.java`.
- Guard file SHA-256 khi kiểm tra: `6FD71D84C9EEA40702F2E4522E89E4989D863ED1ADB3EE1C2459FA039EAC5010`; R50 thực 174,383,860 bytes, SHA-256 `4C06341C33C2CA1F86781DAB0E829F88AD5B64BE9FBA56E56BC9EBDEFC619E43`. `git diff HEAD -- backend/ app/src/main/assets/w600k_r50.onnx` trống.
- V1 **1296/1296 PASS** và C8 **66/66 PASS (51 test Flash mới)** là hai lượt lịch sử riêng, không cộng. Không tạo PASS mới, không dùng chúng để tuyên bố các sự cố này đã được sửa hay nghiệm thu.
- Local Flash12 giữ trạng thái đã triển khai theo checkpoint; Server giữ Flash đỏ/xanh legacy; Server Flash12 vẫn **BLOCKED_PENDING_SERVER_CONTRACT**. Blocker nghiệm thu camera thật **BLOCKED_PENDING_PHYSICAL_CAMERA_TEST** vẫn còn.
- Gap điều tra cần bổ sung: endpoint/query thực tế + deployed Team1/app revision; response và SQL ẩn danh cùng scope; Student failed IDs/reasons/outbox/stacktrace; xác nhận Team1 contract ngày và tài liệu model đang áp dụng. Thiếu các mục này không ngăn kết luận cơ chế source, nhưng ngăn attribution runtime chắc chắn.

Evidence local (ignored, không tự đưa vào commit): `artifacts/flash12/bug-investigation/{team1-reference-manifest.json,team1-reference-manifest-extra.json,baseline-comparison.json,baseline-comparison-extra.json,investigation-preservation.json,investigation-final-verification.json}` và text tham chiếu. ZIP gốc chỉ đọc. Báo cáo cùng sáu checkpoint là tài liệu bàn giao điều tra; chưa có bản sửa để duyệt/merge. Bước tiếp theo là người dùng xem kết luận/đề xuất và cung cấp bằng chứng còn thiếu hoặc xác nhận phạm vi sửa riêng.
