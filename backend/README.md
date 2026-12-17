# Project_HKDN

Ứng dụng điểm danh bằng dữ liệu khuôn mặt của IriTech **Android Client** (hỗ trợ chế độ độc lập và đồng bộ server) và **Flask Backend** sử dụng cơ sở dữ liệu **PostgreSQL** tích hợp extension **pgvector** nhận diện khuôn mặt.

---

## Công nghệ sử dụng

### 1. Backend & API
* **Framework:** Python Flask (với SQLAlchemy ORM, Flask-Migrate, Alembic)
* **Xử lý bất đồng bộ:** Redis & RQ (Redis Queue) với Worker container riêng biệt
* **Server & Hiệu năng:** Gunicorn kết hợp Gevent (Asynchronous worker)
* **Tài liệu API:** Flasgger (Swagger/OpenAPI UI)
* **Công cụ hỗ trợ:** Pandas, Python-dotenv

### 2. Cơ sở dữ liệu & Hạ tầng
* **Database:** PostgreSQL với `pgvector`. Vector MobileFaceNet 192 tiếp tục đồng bộ với Android. Vector 512 được lưu riêng trên Server cùng mã kiểm tra model.

## Điểm danh khuôn mặt trong Server Mode

Backend hỗ trợ `POST /api/v1/students` với JSON để tạo hồ sơ hoặc multipart để đăng ký khuôn mặt. Multipart nhận `photo` và mật khẩu điểm danh. Server băm mật khẩu trước khi lưu và gửi hash qua luồng đồng bộ Android. `POST /api/v1/attendance/face` nhận ảnh và so khớp với hồ sơ của sinh viên trong môn học. Khi thử lại cùng ngày, API trả bản ghi hiện có nếu ảnh tiếp tục khớp.

Khi triển khai, sao lưu theo quy trình của môi trường rồi build image và chạy migration bổ sung trước khi đưa API mới vào sử dụng.

```sh
docker compose build api worker
docker compose run --rm api flask --app app db upgrade
docker compose up -d api worker
```

Mặc định hồ sơ mới dùng model MobileFaceNet 192 đã có trong repo. Để đăng ký hồ sơ mới bằng 512, đưa model TFLite được cấp phép vào `server/models/` rồi cấu hình `FACE_ENROLL_DIMENSION=512`, `FACE_MODEL_512_PATH=/app/models/<tên-model>.tflite` và `FACE_MATCH_THRESHOLD_512` theo kết quả hiệu chuẩn. Model phải nhận một ảnh RGB dạng float32 NHWC, chuẩn hóa `(pixel - 127.5) / 128`, và trả tensor float32 `[1, 512]`. Mỗi hồ sơ 512 gắn với checksum của model đăng ký. Các hồ sơ 192 tiếp tục sử dụng model 192.

Backend tìm đúng một khuôn mặt hướng về camera trong ảnh JPEG hoặc PNG. Giới hạn ảnh là 4 MB và 4 triệu pixel. Kiểm thử PostgreSQL cho hai kích thước dùng `IRIS_FACE_TEST_DB_URL` trỏ đến database QA đã migrate. Đặt thêm `IRIS_FACE_TEST_IMAGE` là đường dẫn đến ảnh được phép sử dụng để chạy kiểm tra inference thật với model đang cấu hình.
* **Containerization:** Docker & Docker Compose (`postgres`, `redis`, `api`, `worker`).

---

## Cấu trúc cơ sở dữ liệu (6 Bảng Schema)

Hệ thống quản lý đồng bộ 6 bảng cốt lõi (`docs/schema.md`) với cột `uuid`, `updated_at`, `deleted_at` và 1 sequence chung `global_sync_seq` + trigger tự động tăng `seq` khi `INSERT` / `UPDATE`:
1. **`admin`**: Quản lý tài khoản quản trị viên và giảng viên hệ thống.
2. **`students`**: Quản lý thông tin sinh viên và trường `face_embedding` (`VECTOR(192)`).
3. **`subjects`**: Quản lý danh mục học phần / môn học.
4. **`enrollments`**: Quản lý danh sách sinh viên đăng ký học phần.
5. **`checkin_history`**: Lưu trữ lịch sử điểm danh chi tiết.
6. **`email_recipients`**: Quản lý danh sách nhận thông báo báo cáo qua email.

---

## Cơ chế đồng bộ (Sync Mechanism)

### Đồng bộ khuôn mặt sinh viên

`students.embedding` trên Android là BLOB little-endian 768 byte (192 float32).
Push chuyển sang `face_embedding` dạng mảng 192 số; PostgreSQL lưu `vector(192)`.
Pull có JWT trả lại vector cho sinh viên nằm trong phạm vi quyền của tài khoản,
kể cả sinh viên đính kèm enrollment. API danh sách thông thường không trả vector.
Ảnh và đường dẫn ảnh trên máy nguồn không cần tồn tại trên máy nhận để điểm danh.

`GET /api/v1/sync/status` trả `student_face_sync_version: 1`. Android đối soát một
lần theo server/tài khoản để đẩy lại vector local mà server còn thiếu, bằng bản
cập nhật chỉ chứa định danh và vector; sau đó kéo lại dữ liệu từ sequence 0.
Không cần xóa app hoặc đăng ký lại khuôn mặt trên máy nhận.

Ảnh đại diện được đồng bộ riêng qua `photo_base64` và `photo_sha256` trong payload
sinh viên đã phân quyền. Server lưu JPEG trong cột `students.photo_data` (BYTEA),
vì vậy ảnh được giữ trong volume PostgreSQL và bản sao lưu database. Giới hạn mỗi
ảnh là 256 KB, tối đa 1024 x 1024 pixel. Ảnh lớn được Android thu nhỏ trước khi gửi.
Máy nhận kiểm tra SHA-256, lưu ảnh vào cache riêng của app và dùng đường dẫn local
để hiển thị profile/danh sách; không dùng đường dẫn file của máy nguồn.
`student_photo_sync_version: 1` kích hoạt đối soát một lần để tải lại những ảnh cũ
đã bị bỏ sót. Đổi ảnh tạo tên file cache mới, tránh hiển thị thumbnail cũ.

Quy ước cập nhật ảnh trong `sync/push` và `sync/pull`:

| Payload sinh viên | Kết quả |
| --- | --- |
| Không có cả `photo_base64` và `photo_sha256` | Giữ nguyên ảnh; dùng cho cập nhật thông tin hoặc sửa vector độc lập. |
| Có JPEG Base64 và SHA-256 tương ứng | Thêm hoặc thay ảnh. |
| `photo_base64: null` và `photo_sha256: null` | Xóa ảnh đại diện; giữ nguyên vector khuôn mặt và thông tin sinh viên. |
| Chỉ có một trường hoặc ảnh/hash không hợp lệ | Từ chối bản ghi; không ghi đè ảnh đã lưu. |

Server trả `photo_deleted: true` trong sync sau khi xóa ảnh có chủ đích. Dấu này
được lưu trong database, giữ nguyên khi sửa thông tin và được đặt lại false khi
gửi ảnh mới. Android dùng nó để tránh đẩy ảnh local cũ lên lại trong lần khôi phục
dữ liệu legacy. Sinh viên chưa từng có ảnh giữ false để vẫn có thể khôi phục ảnh
bị thiếu từ thiết bị cũ. Cần chạy migration `20261129_photo_deleted` bằng lệnh
`flask --app app db upgrade` trước khi khởi động backend cập nhật.

Payload khôi phục legacy gửi `media_backfill: true`. Server khóa bản ghi trong
transaction và chỉ điền ảnh/vector vẫn còn thiếu; không sửa thông tin hồ sơ,
không ghi đè ảnh/vector mới hơn và không phục hồi ảnh có `photo_deleted: true`.
Nếu không còn media cần khôi phục, server xác nhận đã nhận mà không đổi timestamp.
Thao tác người dùng thay ảnh bình thường không gửi cờ này.

Android không gửi `students.photo_path` lên server. File không còn tồn tại không
được coi là yêu cầu xóa ảnh; yêu cầu xóa dùng đường dẫn local null/rỗng. Khi pull
bị lỗi ảnh, database và sequence của trang được rollback để có thể thử lại.
Bản ghi local có ảnh hỏng được chuyển sang FAILED; các bản ghi hợp lệ vẫn được
gửi và có thể thử lại bản ghi lỗi sau khi sửa ảnh.

Kiểm tra tích hợp với Nhóm 1 sau khi migration và triển khai cả hai phía:

1. Đăng nhập hai thiết bị A/B vào cùng server bằng tài khoản có quyền xem cùng sinh viên.
2. A đăng ký sinh viên kèm ảnh, đồng bộ; B đồng bộ và kiểm tra ảnh trong danh sách/hồ sơ.
3. A thay ảnh rồi đồng bộ; B phải thấy ảnh mới, không dùng thumbnail hoặc đường dẫn của A.
4. Gửi bản vá ảnh với cả hai trường null, đồng bộ B: ảnh phải trống, vector và điểm danh vẫn còn.
5. Gửi bản vá chỉ đổi tên hoặc vector: ảnh trên server và B phải giữ nguyên.
6. Gửi ảnh sai SHA-256 hoặc chỉ một trường ảnh: bản ghi lỗi, ảnh cũ không đổi; tài khoản ngoài phạm vi không nhận được ảnh.

Kiểm thử tự động: `:app:testDebugUnitTest` (gồm `StudentPhotoCodecTest` và
`StudentPhotoLifecycleTest`) và `python -m pytest tests/test_student_photos.py`.
Test đánh dấu `api` cần backend đang chạy và tài khoản seed; nếu bị skip thì chưa
phải bằng chứng tích hợp trên server hoặc hai thiết bị thật.

`StudentPhotoSyncDeviceTest` kiểm tra HTTP thật và SQLite riêng trên hai thiết bị/emulator.
Build `:app:assembleQa :app:assembleQaAndroidTest -PinstrumentationBuildType=qa`,
cài cả hai APK QA lên mỗi máy, rồi chạy instrumentation với `class` là
`com.iritech.irissample.StudentPhotoSyncDeviceTest`. Mỗi lần cần `server_url`,
`student_id` riêng cho lượt kiểm thử và `scenario`:

1. Máy A: `create`, sau đó `metadata`.
2. Máy B: `receive_red`, thêm `expected_name` là `Photo Sync Renamed`.
3. Máy A: `replace`; máy B: `receive_blue`, cùng `expected_name` trên.
4. Máy A: `remove`; máy B: `receive_removed`, cùng `expected_name` trên.

Để kiểm tra khôi phục legacy sau xóa, khôi phục snapshot B còn ảnh cũ rồi chạy
`recover_removed` với cùng tham số. Test buộc bước khôi phục ảnh chạy lại và
kiểm tra ảnh cũ không được tải lên server trở lại.

Test chỉ cho phép package `.qa`, kiểm tra hash/đường dẫn thumbnail khi thay ảnh,
không có outbox lỗi, và vector được giữ nguyên sau xóa ảnh. Ảnh màu cùng vector
cố định là fixture kiểm tra truyền dữ liệu, không đại diện cho kết quả nhận diện
khuôn mặt. `StudentAvatarDeviceTest` với `open_profile=true` kiểm tra thêm màn hình
hồ sơ thật và lưu `avatar-profile-proof.png` trong thư mục files của app QA.

Sau khi cập nhật backend, chạy migration trước khi dùng bản Android mới:

```powershell
docker compose exec api flask --app app db upgrade
```

Các dependency LeakCanary đã được gỡ khỏi bản debug và QA; APK không còn launcher
“Leaks”.

Đổi tài khoản chỉ thay bộ nhớ đệm sau khi tài khoản mới được xác thực và dữ liệu
tài khoản cũ đã gửi hết. Nếu còn thay đổi lỗi hoặc không thể kết nối, app giữ dữ
liệu và yêu cầu đồng bộ bằng tài khoản cũ. Phản hồi refresh của phiên cũ không
được ghi vào phiên mới.

Bản `qa` có application ID riêng `.qa`, tên **IrisSample QA Face Sync**, để chạy
hai thiết bị với database QA riêng mà không thay dữ liệu app chính. Build bằng:

```powershell
.\gradlew.bat :app:assembleDebug :app:assembleQa :app:assembleQaAndroidTest -PinstrumentationBuildType=qa
```

`FaceSyncDeviceTest` nhận `server_url`, `scenario`, `email`, `password`, `course`
và tên ảnh crop trong thư mục files của app QA. Các scenario `create`, `receive`,
`update`, `history`, `accounts` kiểm tra HTTP và database thật. `live_camera` chờ
điểm danh từ giao diện/camera người dùng, không tạo kết quả nhận diện giả.

* **Sync/Pull (`GET /api/v1/sync/pull`):** Đồng bộ dữ liệu từ server về client dựa trên tham số `after_seq` (kèm `next_seq`, `has_more`, `limit`) để tối ưu băng thông và cập nhật các thay đổi mới nhất (bao gồm cả bản ghi xóa mềm `deleted_at`).
* **Sync/Push (`POST /api/v1/sync/push`):** Tiếp nhận và xử lý dữ liệu đẩy lên từ client (thêm mới, sửa, xóa mềm) cho toàn bộ 6 bảng schema theo chiến lược Last-Write-Wins (`updated_at`).

---

## Hướng dẫn cài đặt và Chạy hệ thống qua Docker

### 1. Chuẩn bị môi trường
Đảm bảo bạn đã cài đặt **Docker** và **Docker Compose** trên máy.

### 2. Cấu hình biến môi trường
Tạo file `.env` tại thư mục gốc dựa trên file mẫu `.env.example` và cấu hình các thông số kết nối Database, Redis.
Để dùng chức năng quên mật khẩu trong Server Mode, đặt thêm `BREVO_SMTP_LOGIN`,
`BREVO_SMTP_KEY` và `BREVO_SENDER_EMAIL` trong `backend/.env`, sau đó chạy
`docker compose up -d --force-recreate api`. Mã đặt lại được server gửi qua email
và hết hạn sau 2 phút; nếu thiếu SMTP, API trả 503 thay vì báo đặt lại thành công.
Trong Server Mode, Super Admin quản lý người nhận ở
`/api/v1/subjects/{subject_id}/email-recipients`. Android gửi khoảng ngày và
danh sách đối chiếu đến `POST /api/v1/subjects/{subject_id}/send-report`.
Server trả 202 và mã tác vụ để tra cứu tại `GET /api/v1/jobs/{job_id}`.
Worker tạo CSV từ lịch sử điểm danh đã đồng bộ, kiểm tra lại quyền và
danh sách đã chọn (1–20 địa chỉ) rồi gửi qua SMTP. Sau khi thay cấu hình
SMTP, chạy `docker compose up -d --force-recreate api worker` để cả hai
dịch vụ nhận cấu hình mới. API cũ `POST /api/v1/email/report` vẫn nhận
tệp CSV do client tạo. APK không chứa khóa SMTP.
Trong chế độ Local, ứng dụng không gửi được email đặt lại mật khẩu; hãy dùng
chức năng đặt lại bằng mống mắt đã đăng ký. Email thông báo tạo/cập nhật/xóa
tài khoản trong Server Mode được gửi qua API `POST /api/v1/email/account-notification`
với token đăng nhập. Đăng ký Super Admin trước khi đăng nhập không gửi email
chào mừng vì chưa có token; tài khoản vẫn được tạo bình thường.

### 3. Build và khởi chạy Docker Containers
Chạy lệnh sau tại thư mục gốc của dự án để build và khởi chạy toàn bộ hệ thống (Postgres, Redis, Flask API, RQ Worker):

```bash
docker compose up --build -d
docker compose exec api flask --app "app:create_app()" db upgrade
docker compose exec api python seed_admin.py
```

### Gửi báo cáo điểm danh qua email

1. Tạo hoặc cập nhật `backend/.env` từ `backend/.env.example`. Điền `BREVO_SMTP_LOGIN`, `BREVO_SMTP_KEY` và `BREVO_SENDER_EMAIL` bằng thông tin SMTP thật của máy chủ. Giữ file `.env` ngoài Git; không thêm khóa SMTP vào Android hoặc `local.properties`.
2. Từ thư mục `backend`, chạy `docker compose up -d --force-recreate api` để nạp lại biến môi trường.
3. Trong ứng dụng, chọn chế độ máy chủ và đăng nhập bằng tài khoản **Super Admin**. Vào **Môn học → Xem SV → Xuất dữ liệu → Gửi email**. Xuất CSV, thêm người nhận rồi bấm **Gửi báo cáo qua Email**.

Ở chế độ Local, Super Admin có thể xuất CSV và bấm **Gửi báo cáo qua Email** để mở ứng dụng email trên thiết bị với người nhận, tiêu đề và file đính kèm đã điền sẵn. Người dùng phải xác nhận nút **Gửi** trong ứng dụng email; IrisSample không thể xác nhận email đã được chuyển đi. Chế độ này không cần tài khoản máy chủ hoặc SMTP trên backend.

Ở chế độ máy chủ, báo cáo được gửi tự động qua API. Nếu SMTP chưa cấu hình hoặc gửi thất bại, ứng dụng sẽ báo lỗi; API không trả kết quả thành công giả.
