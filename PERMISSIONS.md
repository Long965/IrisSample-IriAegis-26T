# Phân quyền Android và API — Phase 1 đang triển khai

Ứng dụng dùng SQLiteOpenHelper và Room chung `attendance.db`; backend Flask/PostgreSQL nằm trong `backend/server`. `ADMIN` là **giáo viên**. Danh tính được thiết lập sau xác thực; Android có phiên được lưu với thời hạn 12 giờ, còn chế độ server sử dụng access/refresh token. Không dùng email/role từ `Intent` làm bằng chứng đăng nhập. Tài khoản hoặc vai trò không nhận diện được mặc định bị từ chối.

Ký hiệu: ✅ toàn bộ; 🔒 chỉ tài khoản hoặc môn được phân công (`subjects.instructor_id`); ❌ từ chối. Vai trò/giá trị không nhận diện được mặc định bị từ chối.

Với sinh viên đã tồn tại, giáo viên chỉ được sửa hồ sơ khi sinh viên đã ghi danh vào môn mình phụ trách. Import một mã sinh viên đã tồn tại vào môn khác chỉ thêm ghi danh, không ghi đè hồ sơ gốc.

| Chức năng | Sinh viên | Giáo viên | Super Admin |
|---|---|---|---|
| Đăng nhập Student online; xem hồ sơ, môn, lịch, lịch sử bản thân; sửa email/điện thoại liên hệ | 🔒 | ❌ | ❌ |
| Xem trạng thái, cấp/reset tài khoản Student | ❌ | ❌ | ✅ |
| Đăng nhập tài khoản quản trị, đặt lại mật khẩu bằng token | ❌ | 🔒 | 🔒 |
| Xem/sửa hồ sơ tài khoản | ❌ | 🔒 | ✅ |
| Tạo/xem/sửa/xóa/import giáo viên | ❌ | ❌ | ✅ |
| Xem môn | ❌ | 🔒 | ✅ |
| Tạo/import môn | ❌ | 🔒 | ✅ |
| Sửa/xóa môn | ❌ | 🔒 | ✅ |
| Gán/chuyển giáo viên phụ trách | ❌ | ❌ | ✅ |
| Mở danh sách sinh viên toàn cục trên Android | ❌ | ✅ | ✅ |
| Xem/ghi dữ liệu theo môn và dữ liệu đồng bộ API | ❌ | 🔒 | ✅ |
| Thêm/sửa sinh viên và khuôn mặt | ❌ | 🔒 | ✅ |
| Import sinh viên | ❌ | 🔒 | ✅ |
| Gỡ sinh viên khỏi môn | ❌ | 🔒 | ✅ |
| Vô hiệu hóa hồ sơ sinh viên toàn hệ thống, giữ lịch sử | ❌ | ❌ | ✅ |
| Điểm danh thủ công, xem thống kê, xuất CSV | ❌ | 🔒 | ✅ |
| Sao lưu/khôi phục | ❌ | ❌ | ✅ |
| Điểm danh demo, dữ liệu tách riêng trên thiết bị | ❌ | ✅ | ✅ |
| Gửi email báo cáo | ❌ | ❌ | ✅ |

Điểm danh bằng mật khẩu sinh viên vẫn là luồng xác thực riêng trên thiết bị. M2 đã bổ sung tài khoản online `StudentAccount` liên kết một hồ sơ sinh viên và principal `STUDENT` riêng; không dùng tài khoản này để truy cập cache, sync hay màn hình quản trị. Sinh viên đăng nhập email/mật khẩu theo luồng hiện có, chỉ đọc hồ sơ/môn/lịch/lịch sử của mình qua `/student/me`, và chỉ tự sửa email liên hệ/số điện thoại. Email liên hệ khác email đăng nhập; không được sửa mã SV, lớp, môn, quyền hay sinh trắc. Chưa triển khai đăng nhập Student offline hoặc thống kê theo buổi.

Super Admin được xem trạng thái, cấp tài khoản và reset mật khẩu Student qua `/students/{student_id}/account` và `/students/{student_id}/account/reset-password`; giáo viên và Student bị từ chối. Android mở thao tác từ hồ sơ SV trong phiên Super Admin online, yêu cầu nhập mật khẩu rõ ràng, không lưu mật khẩu hoặc tự gửi lại yêu cầu khi kết quả chưa chắc chắn. Cấp tài khoản không ghi đè/tái kích hoạt tài khoản cũ; reset thu hồi access/refresh token cũ và mã reset đang chờ. Không tạo tài khoản thật, gửi mật khẩu qua email hay thay đổi dữ liệu production trong quá trình triển khai. Backend kiểm thử PostgreSQL cho phần cấp/reset và tự sửa liên hệ mới vẫn BLOCKED; xem ledger để phân biệt bằng chứng đã chạy với mã đã viết.

Ngoại lệ khởi tạo: tạo Super Admin đầu tiên chỉ được phép khi **không có tài khoản nào** và ứng dụng ở chế độ local. Không cho phép bootstrap vào cache server. Khôi phục khi chưa có Super Admin vẫn cần mật khẩu bản sao lưu; sau khi đã có Super Admin, sao lưu/khôi phục yêu cầu phiên Super Admin. Backend và hàm xóa Android chặn xóa hoặc hạ quyền Super Admin cuối cùng trong phạm vi đã triển khai.

`AccessPolicy.java` kiểm tra các màn hình và các đường ghi đã được bổ sung. StudentRepository/FaceRepository kiểm tra principal, môn phụ trách và membership trên kết nối Room trong giao dịch. Thay đổi phiên và các writer dùng `DatabaseWriteLock`; backup/restore lấy khóa scheduler trước khóa database. Khóa database không bao quanh yêu cầu mạng. Đây chưa phải chứng nhận rằng mọi đường SQL trực tiếp đều đã được kiểm tra.

Backend xác thực token bằng tài khoản hiện tại, với dấu xác thực gắn password hash/role/identity để thu hồi phiên khi thông tin xác thực thay đổi. `app/authorization.py` chuẩn hóa alias và thao tác trước khi kiểm tra quyền; repository sync không chấp nhận caller không có actor. Worker CSV xác thực lại actor và môn phụ trách trước khi ghi. Các lỗi không có quyền được trả 401/403. Generic sync không được thay reset token hoặc giả lập trạng thái Iris.

Gỡ enrollment giữ checkin history. Vô hiệu hóa sinh viên giữ hồ sơ và lịch sử, đồng thời loại khỏi danh sách đang hoạt động và matching; không xóa vĩnh viễn theo một thời hạn tự chọn. Khôi phục trong chế độ server yêu cầu cùng server/owner, không có thay đổi chưa đồng bộ và không phát lại snapshot cũ thành outbox ghi đè dữ liệu server.

SDK Iris hiện chưa được nối vào luồng chạy; không coi face vector hoặc cờ legacy `has_iris` là bằng chứng kiểm thử Iris. Màn hình hồ sơ không còn thao tác giả lập thay cờ ghi danh. Student principal, session điểm danh, audit log và kiểm thử E2E ba role vẫn thuộc các phase tiếp theo. Trạng thái nghiệm thu và bằng chứng thực thi nằm trong `artifacts/phase1/EXECUTION-LEDGER.md`; CP1 chưa được đánh hoàn thành.
