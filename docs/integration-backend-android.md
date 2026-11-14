# Tích hợp backend Nhóm 1 và Android nhánh dev-trong

Kho này giữ ứng dụng Android hiện tại ở thư mục gốc (`app/`). Bộ mã tích hợp của hai nhóm nằm ở:

- `backend/`: Flask API, PostgreSQL/pgvector, Redis, worker và đặc tả `docs/openapi.yml`, lấy từ `Nhom1-e.zip`.
- `android/`: ứng dụng Android lấy từ commit `d66f99f20db28e373a19f62f8e2cb657f32af0ba` trên nhánh `dev-trong` của `trungkhanh253/Project_HKDN`. Đây là ứng dụng có Server Mode và đồng bộ 6 bảng.

Hai bản Android dùng các schema SQLite và cấu hình Gradle khác nhau. Hãy mở **`android/`** trong Android Studio khi cần chạy ứng dụng kết nối backend; không cài đồng thời bản ở gốc và bản trong `android/` vì chúng có cùng application ID.

## Database của hai nhóm

```text
[App + SQLite] <-- REST API (JSON) --> [Backend Flask] <--> [PostgreSQL]
```

Trong **Server Mode, PostgreSQL là database chung và là nguồn dữ liệu giữa các máy**. App `android/` giữ SQLite `attendance.db` chỉ để hiển thị, dùng khi mất mạng và xếp hàng thay đổi chưa gửi. App truy cập PostgreSQL qua Flask API; không đặt tài khoản PostgreSQL trong APK. API đồng bộ ánh xạ các trường nghiệp vụ chung của 6 bảng:

| Bảng | Khóa đối chiếu | Khác biệt cần lưu ý |
| --- | --- | --- |
| `admin` | `admin_id` hoặc `email` | Tài khoản server cần seed trước khi đăng nhập; mật khẩu và reset token không đồng bộ qua app. |
| `subjects` | `subject_id` | Mã môn và các trường môn học chung được đồng bộ. |
| `students` | `student_id` | App không gửi `checkin_password` và `face_embedding`. |
| `enrollments` | `student_id` + `subject_id` | Cần có cả sinh viên và môn học trước khi ghi. |
| `checkin_history` | `uuid` | `checkin_id` tự tăng riêng ở từng DB, không dùng để ghép bản ghi. |
| `email_recipients` | `subject_id` + `email_address` | `email_id` tự tăng riêng ở từng DB. |

SQLite lưu `updated_at` dạng mili giây và có `sync_outbox`, `sync_meta.last_seq`; PostgreSQL lưu timestamp, `deleted_at` và `seq` toàn cục. App xóa dòng local, còn server xóa mềm và gửi tombstone khi kéo về. Đây là đồng bộ các trường được ánh xạ, không phải sao chép nguyên database: file ảnh, mật khẩu, token và vector sinh trắc học không được chuyển qua luồng này; `photo_path` chỉ là chuỗi đường dẫn.

Database Android v23 thay trigger timestamp cũ chỉ có độ chính xác đến giây bằng
timestamp mili giây. Mỗi cập nhật và xóa lấy giá trị lớn hơn timestamp trước ít
nhất 1 ms, tránh bị server bỏ qua khi thao tác diễn ra liên tiếp. Migration từ
v20–v22 giữ bản ghi nghiệp vụ, outbox chưa gửi và con trỏ `last_seq`.

Khi chuyển từ Standalone sang Server lần đầu, app đưa dữ liệu cũ vào outbox **một lần**. Những lần đăng nhập hoặc bấm Đồng bộ tiếp theo chỉ gửi thay đổi mới, sau đó kéo dữ liệu PostgreSQL về cache; app không tự đẩy lại toàn bộ cache. Nếu đang mất mạng, thay đổi còn ở trạng thái chờ gửi và chỉ trở thành dữ liệu chung sau khi backend xác nhận. Màn hình chính hiển thị số thay đổi chờ gửi/lỗi; nút Đồng bộ trong Cài đặt máy chủ cho phép thử lại các bản ghi lỗi. Khi đổi URL sang một server khác, app yêu cầu xử lý hết thay đổi chưa gửi, xóa cache của server cũ, đặt con trỏ kéo về 0 và yêu cầu đăng nhập lại.

## Khởi động backend

Từ `backend/`, sao chép `.env.example` thành `.env`, đặt mật khẩu PostgreSQL và `SECRET_KEY`, rồi chạy:

```powershell
docker compose up -d --build
docker compose exec api flask --app "app:create_app()" db upgrade
docker compose exec api python seed_admin.py
curl.exe http://localhost:5000/health
```

Đặc tả API: `http://localhost:5000/apidocs`. Tài khoản thử nghiệm do `seed_admin.py` tạo được mô tả trong `backend/docs/RUN.md`; chỉ dùng trong môi trường thử nghiệm.

## Kết nối Android

Trong Server Mode, tài khoản `ADMIN` chỉ nhận các môn được phân công và sinh viên, ghi danh, điểm danh, người nhận email thuộc các môn đó. Backend kiểm tra quyền ở API đọc, nhập CSV và đồng bộ ghi; `SUPER_ADMIN` có phạm vi toàn bộ. Khi đổi tài khoản trên cùng điện thoại, app chỉ xóa cache cũ sau khi các thay đổi chờ gửi đã được xử lý. Khi phân công môn thay đổi, màn hình danh sách đang mở kiểm tra phạm vi mỗi 30 giây và tải lại cache theo quyền mới. Đăng nhập lại cũng tải lại cache nếu không còn thay đổi chờ gửi.

Màn hình **Cấu hình máy chủ** trong `android/` có ô URL Flask, chọn Standalone/Server, Lưu cấu hình, Kiểm tra kết nối, Đồng bộ ngay và Tự động đồng bộ 15 phút/lần. Có thể mở từ nút ở trang đăng nhập hoặc mục cùng tên trong menu trang chính. Đã xác minh các thành phần này có trong APK build cuối bằng cách đọc tài nguyên và manifest đã đóng gói. Emulator hiện tại gặp ANR ở nhiều tiến trình hệ thống khi thử mở màn hình, nên chưa có ảnh chụp trực tiếp của trang này trên bản cuối. Dự án `app/` ở gốc là phiên bản khác và không có màn hình đó.

1. Dùng JDK 17 và Android SDK 33 để build project `android/` (Gradle 7.6.6, compile/target API 33; vẫn giữ minSdk 19 với tài nguyên fallback cho API 19–20).
   Nhánh này dùng khóa debug mặc định do Gradle tự tạo; khóa ký debug cục bộ của bản Nhóm 2 không được đưa lên GitHub. Nếu điện thoại đã cài APK ký bằng khóa khác, hãy sao lưu mọi thay đổi chưa đồng bộ trước khi gỡ bản cũ và cài APK mới.
2. Trong màn hình cấu hình máy chủ, dùng `http://10.0.2.2:5000/` cho emulator chạy trên cùng máy backend. Với thiết bị thật, dùng IP LAN hiện tại của máy backend và cổng 5000.
3. App chấp nhận URL có hoặc không có hậu tố `/api/v1`; đường dẫn API chỉ được nối một lần.
4. Lưu URL, chọn Server Mode và đăng nhập bằng tài khoản đã seed. App nhập dữ liệu SQLite cũ một lần, tự đồng bộ sau đăng nhập và đặt lịch nền 15 phút. Khi mở app, app kích hoạt đồng bộ; khi màn hình danh sách môn học hoặc sinh viên đang mở, app kiểm tra thay đổi mỗi 30 giây.

App Server Mode hiện compile/target SDK 33. Xuất CSV dùng bộ chọn tài liệu và không
yêu cầu quyền ghi bộ nhớ chung. Từ Android 10, backup cục bộ nằm trong thư mục riêng
của app; chọn **Lưu ra thiết bị** để giữ bản xuất khi gỡ app. Khôi phục có thể chọn
file đã xuất hoặc file backup cũ trong Documents bằng bộ chọn tài liệu.

Các API `/api/v1/sync/*`, danh sách dữ liệu và nhập CSV yêu cầu JWT access token. App tự gửi token đã lưu và gọi refresh khi nhận 401. Chạy `seed_admin.py` trước khi đăng nhập; một cơ sở dữ liệu mới không cho phép đẩy tài khoản admin qua API đồng bộ khi chưa có tài khoản hợp lệ.

Lệnh kiểm tra build và unit test:

```powershell
cd android
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.20.101-hotspot'
.\gradlew.bat :app:testDebugUnitTest
.\gradlew.bat :app:assembleDebug
```

Nếu chạy trong container Android SDK có bind mount thư mục Windows/OneDrive, dùng
`bash scripts/test-docker.sh server` từ thư mục gốc repo. Script tạo workspace
Linux riêng để tránh lỗi I/O khi Gradle ghi cache/lock; không chạy cú pháp
PowerShell (`$env:...`, `&`, `curl.exe`) trong Bash.

Để chạy toàn bộ test backend, tạo cơ sở dữ liệu test riêng một lần rồi migrate:

```powershell
cd ..\backend
docker compose exec postgres psql -U postgres -d postgres -c "CREATE DATABASE attendance_test"
docker compose exec api sh -c 'export DATABASE_URL=$TEST_DATABASE_URL; flask --app app db upgrade'
docker compose exec api python -m pytest tests -q
```

Ngày 13/11/2026 đã xác nhận trên emulator: đăng nhập, kết nối HTTP 200, đồng bộ server → app và app → server, tự nhận môn học mới khi màn hình danh sách đang mở, và xóa mềm lên server. Một bộ dữ liệu gồm môn học, sinh viên, ghi danh, điểm danh và người nhận email đã được đẩy qua API rồi tự xuất hiện trong SQLite của emulator; bảng admin đã đồng bộ từ trước. Sau thay đổi mới, log đăng nhập ghi `Pushed: 0, Pulled: 28`, xác nhận không gửi lại toàn bộ cache. Backend đạt 81/81 test. API đăng nhập từ chối dùng chính chuỗi băm SHA-256 làm mật khẩu; Android vẫn gửi mật khẩu gốc qua API. App build và unit test thành công. Dữ liệu thử nghiệm đã được thêm vào PostgreSQL của môi trường đang chạy.

Kiểm tra hai thiết bị cần backend và emulator hoặc thiết bị thật đang chạy. Mở danh sách trên máy B, thêm hoặc sửa một môn học/sinh viên trên máy A, rồi xác nhận máy B cập nhật sau chu kỳ kiểm tra. Lặp lại với điểm danh và xóa. Đồng bộ 30 giây chỉ chạy khi màn hình danh sách tương ứng đang mở; tác vụ nền định kỳ dùng chu kỳ 15 phút của WorkManager.

Kiểm chứng Docker ngày 13/11/2026 sau bản sửa I/O/timestamp: backend 81/81 test;
Server Mode 33/33 unit test và 13/13 instrumentation test trên emulator API 37;
app cục bộ 100/100 unit test và 24/24 instrumentation test. Bài test kết nối dùng
hai SQLite độc lập trong một emulator, xác nhận đăng nhập, truyền dữ liệu qua
backend, sửa ngược và xóa; đã lặp thêm 3 lần thành công. Bài test riêng xác nhận
backup/restore trong scoped storage và migration v22 → v23 giữ hàng đợi. Cả hai
bản app build thành công và Lint không có lỗi; vẫn còn 678 cảnh báo ở bản Server
Mode và 570 cảnh báo ở bản cục bộ. Log/APK/báo cáo được lưu dưới `artifacts/`.
