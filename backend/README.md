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
* **Database:** PostgreSQL kèm extension `pgvector` (hỗ trợ lưu trữ và tìm kiếm vector đặc trưng khuôn mặt 192 chiều `VECTOR(192)` từ mô hình MobileFaceNet).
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
Email báo cáo điểm danh ở bản phát hành cũng dùng cấu hình SMTP này qua API
`POST /api/v1/email/report`; ứng dụng Android không chứa SMTP key.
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
