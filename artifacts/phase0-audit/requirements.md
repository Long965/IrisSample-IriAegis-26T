# YÊU CẦU NÂNG CẤP DỰ ÁN IRISSAMPLE IRIAEGIS 26T

## 1. Vai trò và mục tiêu

Bạn là Senior Android Developer, Software Architect, UI/UX Designer và QA Engineer.

Hãy phân tích toàn bộ source code hiện tại của dự án IrisSample IriAegis 26T – Hệ thống quản lý điểm danh bằng nhận diện mống mắt Iris.

Mục tiêu:

- Hoàn thiện nghiệp vụ quản lý sinh viên, môn học, giảng viên và điểm danh.
- Cải thiện UI/UX theo hướng hiện đại, chuyên nghiệp, dễ sử dụng.
- Hoàn thiện phân quyền của 3 Role hiện tại.
- Tận dụng tối đa chức năng, kiến trúc và database hiện có.
- Không làm ảnh hưởng các chức năng đang hoạt động ổn định.
- Không xây dựng lại dự án từ đầu.

## 2. Audit dự án trước khi triển khai

Đọc và phân tích toàn bộ:

- Source code Android.
- Kiến trúc ứng dụng.
- Database, Room, Entity, DAO, Repository.
- Navigation và các màn hình.
- Authentication và Authorization.
- Logic phân quyền.
- Logic nhận diện Iris.
- Logic kiểm tra trùng dữ liệu sinh trắc học.
- Logic điểm danh.
- Import/Export CSV.
- Sao lưu và khôi phục.
- Cấu hình và kết nối máy chủ.
- Unit Test, Integration Test và UI Test hiện có.

Phân loại từng chức năng theo trạng thái:

- EXISTING: Đã có và hoạt động tốt.
- IMPROVE: Đã có nhưng cần cải thiện.
- MISSING: Chưa có, cần bổ sung.
- BUG: Có lỗi cần sửa.
- NEED CONFIRMATION: Chưa đủ thông tin xác định nghiệp vụ.

Không triển khai lại những chức năng đã có.

## 3. Phân quyền hệ thống

Giữ nguyên 3 Role hiện tại, không tạo thêm Role và không xây dựng cơ chế cấp quyền động không cần thiết.

### 3.1. Sinh viên (Student)

- Xem hồ sơ cá nhân.
- Chỉnh sửa các trường thông tin cá nhân được phép.
- Xem danh sách môn học của bản thân.
- Xem lịch học.
- Xem lịch sử điểm danh cá nhân.
- Xem thống kê điểm danh cá nhân.
- Xem trạng thái đăng ký Iris.
- Thực hiện xác thực Iris khi điểm danh.
- Không được truy cập dữ liệu cá nhân của sinh viên khác.
- Không được tự ý chỉnh sửa kết quả điểm danh, mã định danh hoặc dữ liệu sinh trắc học.

### 3.2. Giáo viên (Admin)

Cấp trực tiếp các quyền nghiệp vụ sau cho Admin, không yêu cầu Super Admin cấp quyền riêng lẻ:

- Quản lý môn học thuộc phạm vi phụ trách.
- Thêm, sửa, xóa môn học thuộc quyền quản lý.
- Xem danh sách sinh viên.
- Thêm và chỉnh sửa thông tin sinh viên.
- Gán sinh viên vào môn học.
- Gỡ sinh viên khỏi môn học.
- Nhập sinh viên bằng CSV.
- Xuất dữ liệu sinh viên và điểm danh.
- Đăng ký, cập nhật và đăng ký lại Iris cho sinh viên.
- Kiểm tra trùng dữ liệu Iris.
- Kiểm tra chất lượng nhận diện Iris.
- Tổ chức buổi điểm danh.
- Quản lý kết quả điểm danh.
- Xem lịch sử điểm danh.
- Thống kê và xuất báo cáo.
- Điểm danh thử.
- Quản lý thông tin cá nhân.

Admin không được:

- Quản lý tài khoản Admin khác.
- Xóa hoàn toàn hồ sơ sinh viên khỏi hệ thống.
- Can thiệp trái quyền vào môn học của giảng viên khác.
- Thay đổi cấu hình hệ thống.
- Sao lưu hoặc khôi phục toàn bộ hệ thống.

### 3.3. Super Admin

- Có toàn bộ quyền của Admin.
- Quản lý toàn bộ sinh viên.
- Quản lý toàn bộ môn học.
- Quản lý tài khoản giảng viên.
- Phân công và thay đổi giảng viên phụ trách môn học.
- Xóa hồ sơ sinh viên theo quy định.
- Quản lý dữ liệu điểm danh toàn hệ thống.
- Quản lý cấu hình máy chủ.
- Sao lưu và khôi phục.
- Xem nhật ký hoạt động.
- Quản lý và giám sát toàn bộ hệ thống.

Kiểm tra quyền ở cả UI, ViewModel, Repository và tầng backend/API nếu có. Không chỉ ẩn nút trên giao diện.

## 4. Nâng cấp UI/UX toàn bộ ứng dụng

Giữ màu xanh ngọc chủ đạo và nhận diện thương hiệu hiện tại.

Cải thiện:

- Font chữ và kích thước chữ.
- Khoảng cách giữa các thành phần.
- Card, Button, Dialog, TextField.
- Icon và màu trạng thái.
- Header và Navigation.
- Giao diện danh sách.
- Giao diện thêm và chỉnh sửa.
- Loading State.
- Empty State.
- Error State.
- Success State.
- Validation.
- Thông báo lỗi dễ hiểu bằng tiếng Việt.
- Khả năng hiển thị trên nhiều kích thước màn hình.
- Trải nghiệm khi sử dụng bàn phím.
- Khả năng phản hồi khi người dùng thao tác.

Ưu tiên sử dụng UI component tái sử dụng, phù hợp với công nghệ UI hiện tại của dự án.

Không tự ý chuyển toàn bộ framework UI nếu không thực sự cần thiết.

## 5. Nâng cấp trang chủ

Thiết kế Dashboard riêng theo từng Role.

### Sinh viên

- Thông tin cá nhân.
- Tổng số môn học đang tham gia.
- Lịch học.
- Số buổi có mặt, vắng mặt.
- Tỷ lệ điểm danh.
- Trạng thái đăng ký Iris.
- Lịch sử điểm danh gần nhất.

### Admin

- Tổng số môn học phụ trách.
- Tổng số sinh viên thuộc phạm vi quản lý.
- Số sinh viên đã/chưa đăng ký Iris.
- Các buổi điểm danh.
- Môn học.
- Sinh viên.
- Điểm danh thử.
- Thống kê và báo cáo.

### Super Admin

- Tổng số sinh viên.
- Tổng số môn học.
- Tổng số giảng viên.
- Số sinh viên đã/chưa đăng ký Iris.
- Tổng quan kết quả điểm danh.
- Quản lý môn học.
- Quản lý Admin.
- Quản lý sinh viên.
- Điểm danh thử.
- Thống kê và báo cáo.
- Nhật ký hoạt động.
- Cài đặt hệ thống.

Tất cả số liệu Dashboard phải lấy từ dữ liệu thật, không hardcode hoặc tạo dữ liệu giả để hiển thị.

## 6. Nâng cấp module Sinh viên

### 6.1. Danh sách sinh viên

Giữ các chức năng hiện tại:

- Tìm kiếm.
- Phân trang.
- Thêm mới.
- Chỉnh sửa.
- Xóa theo quyền.
- Import CSV.

Bổ sung:

- Nhấn vào tên hoặc avatar để mở hồ sơ chi tiết sinh viên.
- Nút xem chi tiết.
- Hiển thị trạng thái đã/chưa đăng ký Iris.
- Hiển thị số môn học đang tham gia.
- Tìm kiếm theo tên và mã sinh viên.
- Lọc theo môn học.
- Lọc theo trạng thái Iris.
- Lọc theo trạng thái điểm danh trong ngữ cảnh môn học hoặc buổi học.
- Sắp xếp danh sách.
- Chọn nhiều sinh viên.
- Gán sinh viên vào môn học hàng loạt.
- Hiển thị tổng số sinh viên và kết quả tìm kiếm.

Đảm bảo tìm kiếm, lọc và phân trang hoạt động đồng nhất.

### 6.2. Hồ sơ chi tiết sinh viên

Tạo hoặc hoàn thiện màn hình chi tiết gồm 4 Tab:

**Tab 1 – Thông tin**

- Avatar.
- Họ và tên.
- Mã sinh viên.
- Các thông tin cá nhân được hệ thống hỗ trợ.
- Trạng thái sinh viên.
- Chỉnh sửa thông tin theo Role.

**Tab 2 – Môn học**

- Danh sách môn học đang tham gia.
- Mã môn học.
- Tên môn học.
- Giảng viên phụ trách.
- Lịch học.
- Thêm sinh viên vào môn học.
- Gỡ sinh viên khỏi môn học.

**Tab 3 – Điểm danh**

- Tổng số buổi học đã diễn ra.
- Số buổi có mặt.
- Số buổi vắng mặt.
- Số buổi đi trễ nếu nghiệp vụ hỗ trợ.
- Tỷ lệ điểm danh.
- Lịch sử điểm danh.
- Lọc theo môn học.
- Lọc theo khoảng thời gian.
- Xem chi tiết từng buổi.

**Tab 4 – Iris**

- Trạng thái đăng ký Iris.
- Trạng thái dữ liệu mắt trái và mắt phải nếu SDK hỗ trợ.
- Thời gian đăng ký.
- Thời gian cập nhật gần nhất.
- Kiểm tra chất lượng nhận diện.
- Đăng ký Iris.
- Đăng ký lại Iris.
- Kiểm tra trùng dữ liệu sinh trắc học.
- Kiểm tra khả năng nhận diện.

Không hiển thị trực tiếp hoặc làm rò rỉ biometric template, vector hay dữ liệu sinh trắc học nhạy cảm.

Các thao tác thay đổi Iris phải xác thực quyền Admin hoặc Super Admin, xác nhận danh tính sinh viên, có sự đồng ý phù hợp và ghi nhật ký.

### 6.3. Phân biệt nghiệp vụ xóa

- Gỡ sinh viên khỏi môn học: Chỉ xóa quan hệ giữa sinh viên và môn học, không xóa hồ sơ sinh viên.
- Xóa sinh viên khỏi hệ thống: Chỉ Super Admin được thực hiện, phải kiểm tra dữ liệu liên quan và chính sách lưu giữ dữ liệu.

Không làm mất dữ liệu điểm danh lịch sử ngoài ý muốn.

## 7. Nâng cấp module Môn học

### 7.1. Danh sách môn học

- Giữ chức năng tìm kiếm.
- Hiển thị mã môn học.
- Tên môn học.
- Lịch học.
- Giảng viên phụ trách.
- Số lượng sinh viên.
- Trạng thái môn học.
- Lọc theo giảng viên.
- Lọc môn đã/chưa phân công giảng viên.
- Giữ nút Xem SV và Nhập SV.
- Cho phép nhấn vào Card để xem chi tiết môn học.

### 7.2. Chi tiết môn học

Bổ sung hoặc hoàn thiện:

- Thông tin môn học.
- Giảng viên phụ trách.
- Lịch học.
- Danh sách sinh viên.
- Thêm sinh viên.
- Nhập sinh viên CSV.
- Số buổi học.
- Tạo buổi điểm danh.
- Lịch sử các buổi điểm danh.
- Thống kê kết quả.
- Xuất dữ liệu.

Tận dụng chức năng điểm danh hiện có trong màn hình danh sách sinh viên theo môn học, không tạo chức năng trùng lặp.

## 8. Nâng cấp module Điểm danh

Hoàn thiện luồng:

Chọn môn học → Chọn hoặc tạo buổi điểm danh → Nhận diện Iris → Xác minh sinh viên thuộc môn học → Lưu kết quả → Hiển thị trạng thái → Thống kê và xuất báo cáo.

Yêu cầu:

- Không cho điểm danh trùng trong cùng một buổi.
- Không ghi nhận sinh viên không thuộc môn học.
- Không ghi nhận điểm danh khi xác thực thất bại.
- Xử lý trường hợp chưa đăng ký Iris.
- Xử lý trường hợp dữ liệu Iris chất lượng thấp.
- Xử lý trường hợp nhận diện không thành công.
- Hiển thị thông báo rõ ràng.
- Lưu thời gian điểm danh.
- Quản lý trạng thái buổi điểm danh.
- Xem lịch sử điểm danh.
- Kiểm tra và xử lý thao tác nhấn liên tục.
- Kiểm tra mất kết nối hoặc gián đoạn trong quá trình điểm danh.
- Không tạo bản ghi trùng hoặc sai dữ liệu.

Chức năng điểm danh thử (Demo) phải được tách biệt khỏi dữ liệu điểm danh chính thức.

Không tự ý thay đổi thuật toán nhận diện, ngưỡng matching hoặc SDK Iris khi chưa có căn cứ kỹ thuật và kiểm thử phù hợp.

## 9. Nâng cấp module Quản lý Admin

Giữ chức năng thêm, sửa, xem và xóa Admin.

Bổ sung hoặc cải thiện:

- Tìm kiếm Admin.
- Lọc theo trạng thái tài khoản.
- Mã giảng viên duy nhất.
- Email duy nhất.
- Validation thông tin.
- Danh sách môn học phụ trách.
- Phân công môn học.
- Thay đổi giảng viên phụ trách.
- Đổi hoặc đặt lại mật khẩu an toàn.
- Vô hiệu hóa tài khoản.
- Kích hoạt lại tài khoản.
- Kiểm tra dữ liệu liên quan trước khi xóa.
- Không cho phép xóa hoặc vô hiệu hóa Super Admin cuối cùng.
- Không lưu mật khẩu dạng plaintext.
- Không ghi mật khẩu vào log.

## 10. Nâng cấp Import/Export CSV

Kiểm tra và hoàn thiện:

- Hiển thị file CSV mẫu.
- Kiểm tra định dạng file.
- Hỗ trợ tiếng Việt UTF-8.
- Kiểm tra trường bắt buộc.
- Kiểm tra mã sinh viên trùng.
- Kiểm tra dữ liệu không hợp lệ.
- Xem trước dữ liệu trước khi nhập.
- Hiển thị số dòng hợp lệ và không hợp lệ.
- Hiển thị nguyên nhân lỗi theo từng dòng.
- Không tạo sinh viên trùng.
- Hỗ trợ nhập số lượng lớn sinh viên.
- Hiển thị tiến độ import.
- Xử lý lỗi giữa quá trình import.
- Đảm bảo nhất quán dữ liệu.
- Xuất danh sách sinh viên.
- Xuất kết quả điểm danh theo môn học và thời gian.

Quy tắc xử lý bản ghi đã tồn tại phải rõ ràng, không tự động ghi đè dữ liệu ngoài ý muốn.

## 11. Thống kê và báo cáo

Bổ sung hoặc hoàn thiện module báo cáo:

- Thống kê theo sinh viên.
- Thống kê theo môn học.
- Thống kê theo giảng viên dành cho Super Admin.
- Thống kê theo buổi điểm danh.
- Thống kê theo khoảng thời gian.
- Tỷ lệ có mặt, vắng mặt, đi trễ nếu có.
- Số lượng sinh viên đã/chưa đăng ký Iris.
- Biểu đồ trực quan.
- Xuất báo cáo CSV.

Các công thức thống kê phải có quy tắc tính rõ ràng, không tính những buổi học chưa diễn ra vào tỷ lệ vắng mặt.

## 12. Bảo mật và nhật ký hoạt động

Kiểm tra và hoàn thiện:

- Authentication.
- Authorization.
- Quản lý Session.
- Xác thực Admin bằng cơ chế hiện tại.
- Bảo vệ dữ liệu cá nhân.
- Bảo vệ dữ liệu Iris khi lưu trữ và truyền tải.
- Kiểm tra truy cập trái quyền.
- Nhật ký thêm, sửa, xóa dữ liệu.
- Nhật ký import/export.
- Nhật ký cập nhật Iris.
- Nhật ký thay đổi kết quả điểm danh.
- Nhật ký sao lưu và khôi phục.

Nhật ký cần ghi nhận người thực hiện, thời gian, hành động, đối tượng và kết quả nhưng không ghi dữ liệu sinh trắc học, mật khẩu hoặc thông tin bí mật.

## 13. Hiệu năng và ổn định

Kiểm tra:

- Navigation bị lag.
- Tốc độ tải danh sách sinh viên.
- Tìm kiếm và phân trang.
- Import CSV số lượng lớn.
- Database query.
- Room indexing.
- Xử lý bất đồng bộ.
- Memory leak.
- ANR.
- Crash.
- Race condition.
- Duplicate record.
- Hiệu năng kiểm tra trùng dữ liệu Iris.
- Hiệu năng trích xuất và so sánh vector.
- Thời gian phản hồi khi điểm danh.
- Khả năng hoạt động khi mất kết nối.

Đo và so sánh hiệu năng trước và sau khi tối ưu bằng dữ liệu và thiết bị được phép sử dụng.

## 14. Quy trình triển khai

Đây là nhiệm vụ COMPLEX. Kích hoạt Harness Engineering và áp dụng:

- Session Handoff.
- Feature Checklist.
- Checkpoint.
- Verification.
- Regression Testing.

Chia thành các Phase:

**Phase 0:** Audit source code, database, UI, nghiệp vụ và phân quyền.

**Phase 1:** Hoàn thiện phân quyền và sửa các lỗi nghiệp vụ quan trọng.

**Phase 2:** Nâng cấp module Sinh viên và hồ sơ chi tiết.

**Phase 3:** Nâng cấp Môn học và Điểm danh.

**Phase 4:** Nâng cấp UI/UX, Dashboard và Navigation.

**Phase 5:** Hoàn thiện Admin, Import/Export CSV, thống kê và báo cáo.

**Phase 6:** Bảo mật, hiệu năng và Regression Testing.

Sau Phase 0, trình bày kế hoạch triển khai và chờ tôi duyệt trước khi sửa source code.

Sau khi được duyệt, thực hiện tuần tự từng Phase, lưu checkpoint và kiểm thử trước khi chuyển sang Phase tiếp theo.

## 15. Yêu cầu kiểm thử

Thực hiện kiểm thử chuyên sâu:

- Functional Testing.
- Business Logic Testing.
- UI/UX Testing.
- Database Testing.
- Role-Based Access Testing.
- Negative Testing.
- Boundary Value Testing.
- Integration Testing.
- Real E2E Testing.
- Security Testing.
- Performance Testing.
- Regression Testing.

Kiểm tra toàn bộ 3 Role.

Phải phân biệt kết quả test thực tế trên ứng dụng, emulator, thiết bị thật và kết quả mock/unit test.

Không đánh dấu PASS nếu chưa thực thi hoặc chưa có bằng chứng kiểm thử.

Nếu thiếu thiết bị Iris hoặc môi trường kiểm thử, đánh dấu BLOCKED và giải thích rõ nguyên nhân.

## 16. Nguyên tắc bắt buộc

- Không phá vỡ chức năng hiện tại.
- Không xóa hoặc reset database tùy tiện.
- Không sử dụng destructive migration.
- Sao lưu trước khi thay đổi database.
- Giữ tương thích dữ liệu cũ.
- Không hardcode tài khoản, mật khẩu hoặc dữ liệu Dashboard.
- Không tạo chức năng trùng lặp.
- Không tự ý thay đổi nghiệp vụ quan trọng.
- Không thay đổi SDK Iris nếu chưa được xác nhận.
- Không commit hoặc push khi chưa được yêu cầu.
- Không kết luận hoàn thành nếu còn lỗi nghiêm trọng hoặc nghiệp vụ chưa kiểm thử.

## 17. Kết quả cần báo cáo

Sau khi audit, cung cấp:

1. Tổng quan kiến trúc hiện tại.
2. Danh sách chức năng hiện có.
3. Danh sách chức năng cần cải thiện.
4. Danh sách chức năng còn thiếu.
5. Ma trận phân quyền của 3 Role.
6. Danh sách lỗi và rủi ro.
7. Đề xuất UI/UX.
8. Kế hoạch triển khai theo Phase.
9. Danh sách file dự kiến thay đổi.
10. Phương án migration database nếu cần.
11. Kế hoạch kiểm thử.
12. Tiêu chí nghiệm thu cho từng Phase.
13. Feature Checklist.
14. Các vấn đề cần xác nhận.

BẮT ĐẦU PHASE 0: AUDIT TOÀN BỘ DỰ ÁN.

Chưa chỉnh sửa source code cho đến khi tôi duyệt kế hoạch.