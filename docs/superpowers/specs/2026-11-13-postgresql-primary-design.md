# PostgreSQL là nguồn dữ liệu chung trong Server Mode

## Mục tiêu

Hai thiết bị Android dùng cùng dữ liệu PostgreSQL của backend Nhóm 1 qua API. SQLite trong `android/` chỉ là bộ nhớ tạm và hàng đợi thay đổi; app không chứa thông tin đăng nhập PostgreSQL và không kết nối trực tiếp đến cổng 5432.

## Cách thực hiện

- Khi chuyển từ Standalone sang Server lần đầu, đưa dữ liệu cũ của SQLite vào outbox một lần để nhập vào PostgreSQL sau khi đăng nhập.
- Những lần đăng nhập và đồng bộ tiếp theo chỉ gửi thay đổi mới trong outbox, rồi kéo bản mới nhất từ PostgreSQL. Không tự đẩy lại toàn bộ cache.
- Server Mode tự đồng bộ ngay sau đăng nhập, khi mở ứng dụng và sau thao tác ghi; bật lịch nền để không phụ thuộc vào một công tắc tùy chọn.
- Giữ cơ chế kiểm tra mỗi 30 giây khi danh sách môn học hoặc sinh viên đang mở. UI đọc SQLite cache; PostgreSQL quyết định trạng thái đã được chia sẻ giữa các máy sau khi đồng bộ thành công.
- URL server, token, `last_seq` và cache phải cùng một server. Nếu đổi URL, không được tiếp tục dùng cursor của server cũ.

## Giới hạn

- Các thao tác khi không có mạng được xếp hàng cục bộ; chúng chỉ trở thành dữ liệu chung khi server xác nhận. Giao diện cần hiển thị trạng thái pending hoặc lỗi rõ ràng.
- Sáu bảng nghiệp vụ đã được ánh xạ; mật khẩu, token, vector sinh trắc học và file ảnh không đi qua đồng bộ hiện tại.
- App dùng API backend để truy cập PostgreSQL; việc đưa JDBC hoặc mật khẩu database vào APK không nằm trong thiết kế.
