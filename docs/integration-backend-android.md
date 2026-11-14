# Tích hợp app Nhóm 2 với backend Nhóm 1

Ứng dụng Android duy nhất của kho nằm tại `app/`. Thư mục `backend/` chứa Flask API và PostgreSQL để phát triển, kiểm tra hợp đồng API và chạy thử tại máy riêng khi cần. Nhóm 2 chỉ cần build `app/` và nhập URL server test do Nhóm 1 cung cấp. Không cần chạy backend trên điện thoại.

```text
Android app (SQLite cache) <-- REST JSON --> Flask API <-- SQL --> PostgreSQL
```

Trong Server Mode, PostgreSQL là nơi lưu dữ liệu chung. SQLite trên điện thoại giữ bản tạm để hiển thị, dùng khi mất mạng và xếp hàng các thay đổi chưa gửi. Standalone Mode chỉ dùng SQLite. Hai chế độ nằm trong cùng một APK và cùng một giao diện của Nhóm 2.

## Cấu hình

1. Build và chạy `app/` ở thư mục gốc bằng Android Studio hoặc `./gradlew assembleDebug`.
2. Mở **Cấu hình máy chủ** từ màn hình đăng nhập hoặc menu chính. Trên emulator, nếu backend chạy ở cùng máy tính, dùng `http://10.0.2.2:5000/`; trên điện thoại thật, dùng URL hoặc IP LAN mà Nhóm 1 cung cấp.
3. Lưu URL, chọn **Server Mode**, rồi đăng nhập bằng tài khoản test của Nhóm 1. Không dùng tài khoản SQLite cục bộ để đăng nhập Server Mode.
4. Bấm **Kiểm tra kết nối** và **Đồng bộ ngay** để xem trạng thái. Các thay đổi trong sáu bảng `admin`, `subjects`, `students`, `enrollments`, `checkin_history`, `email_recipients` đi qua outbox đến server.

App dùng `/api/v1/auth/login`, `/auth/me`, `/auth/refresh`, `/sync/push`, `/sync/pull?after_seq=` và `/sync/status`. Danh sách API dùng `{items,total,limit,offset}` và lỗi dùng `{error:{code,message}}`; xem `backend/docs/openapi.yml`. JWT được làm mới khi API trả 401.

Sau khi đăng nhập, app yêu cầu đồng bộ ngay. Khi màn hình danh sách môn học hoặc sinh viên đang mở, app kiểm tra `/sync/status` mỗi 30 giây và tải thay đổi về SQLite nếu server có `latest_seq` mới. WorkManager cũng đồng bộ định kỳ mỗi 15 phút khi được bật. Ghi điểm danh sẽ kích hoạt tác vụ đồng bộ ngay. Thời gian máy B nhìn thấy thay đổi phụ thuộc kết nối mạng và thời gian backend xử lý.

Các trường mật khẩu, token, mật khẩu điểm danh và vector khuôn mặt không được gửi qua sync. Ảnh nằm cục bộ trên từng thiết bị; trường `photo_path` chỉ là đường dẫn, không phải dữ liệu ảnh. Khi đổi server hoặc tài khoản, app phải xử lý hết thay đổi chưa gửi trước khi xóa cache cũ.

## Kiểm thử hai máy

Nhóm 1 cung cấp URL server test, tài khoản có quyền phù hợp và xác nhận các endpoint đã hoạt động. Đăng nhập cùng phạm vi dữ liệu trên A và B. Giữ danh sách môn học hoặc sinh viên mở trên B, thêm hoặc sửa trên A, rồi kiểm tra B tự cập nhật sau chu kỳ 30 giây mà không cần tải lại bằng tay. Lặp lại với ghi danh, điểm danh và xóa. Kiểm tra trong PostgreSQL để xác nhận dữ liệu đã được server nhận.

Backend chỉ cho ADMIN xem môn được phân công và sinh viên của các môn đó; SUPER_ADMIN có phạm vi toàn bộ. Nếu B không thấy dữ liệu, kiểm tra quyền tài khoản, trạng thái outbox trong app, URL server và log API trước khi kết luận đồng bộ lỗi.
