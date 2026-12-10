# Trợ lý tiếng Việt và tìm kiếm trên app

Bổ sung 10/12/2026: bản mới có nút micro, parser tham số môn/sinh viên/ngày và đích phân tích/PDF/báo cáo/lịch. Xem [ASSISTANT-VOICE-GRADES.md](ASSISTANT-VOICE-GRADES.md) để dùng ví dụ mới, công thức điểm và các giới hạn. Các mô tả “chưa hỗ trợ giọng nói/lọc thời gian” bên dưới là phạm vi bản đầu; Student cá nhân và các câu ngoài tập hỗ trợ vẫn cần làm rõ. Kết quả kiểm chứng mới xem HANDOFF.md, không suy từ số kiểm thử cũ.

Phạm vi: nhóm app tự thực hiện, không thêm hoặc sửa API/backend của nhóm khác.
Mã nằm trong SmartSearchActivity, SmartSearchEngine, SmartSearchRepository,
AssistantIntentModel và AssistantPlan. Trạng thái build/test chính xác xem HANDOFF.md.

## Cách demo

1. Đăng nhập bằng tài khoản thử, mở **Trợ lý và tìm kiếm**.
2. Nhập **“Cho tôi mở hồ sơ của tôi”**, nhấn **Nhờ trợ lý**.
   Trợ lý đề xuất mở hồ sơ; chỉ điều hướng khi người dùng nhấn nút xác nhận.
3. Nhập **“Tìm môn Lập trình Android”**, nhấn **Nhờ trợ lý** rồi nhấn nút tìm được đề xuất.
   Kết quả lấy từ dữ liệu tài khoản được xem, không tạo môn giả.
4. Với giảng viên: nhập **“Tìm sinh viên Nguyễn Văn An”** nếu dữ liệu thử có người này.
   Không có dữ liệu phù hợp thì phải hiện rỗng. Không tạo hồ sơ để khớp kịch bản.
5. Với Student: thử **“Tôi muốn mở lịch sử điểm danh”** hoặc
   **“Cho tôi xem kết quả theo buổi”**. Màn hình mở đúng tab dữ liệu của chính Student.
6. Nhập **“Hướng dẫn tôi xuất báo cáo”** để xem hướng dẫn; trợ lý không tự xuất/gửi file.
7. Thử **“Xóa sinh viên”** hoặc **“Xem lịch sử tuần này”**: bản này phải báo chưa hỗ trợ,
   không âm thầm thực hiện thao tác khác hay giả vờ đã lọc ngày.

Tên, môn và tài khoản trên là ví dụ. Chỉ dùng dữ liệu thử, che thông tin cá nhân
trong ảnh/log. Không ghi mật khẩu, token hoặc dữ liệu sinh trắc vào tài liệu demo.

## Phân biệt hai chức năng

- **Tìm kiếm**: bỏ dấu/không phân biệt hoa thường, đối chiếu nhiều từ không theo thứ tự,
  hỗ trợ tiền tố và sai một ký tự cho từ đủ dài. Nhấn Tìm kiếm hoặc gõ để xem kết quả.
- **Nhờ trợ lý**: phân loại câu tiếng Việt thành một trong sáu ý định được hỗ trợ,
  đề xuất thao tác và yêu cầu nhấn xác nhận. Không gửi câu nhập tới dịch vụ AI ngoài.

Giảng viên chỉ tìm trên môn phụ trách và sinh viên trong phạm vi; Super Admin có
phạm vi rộng hơn. Student chỉ tải danh sách môn của mình qua API hiện có, có nút
Tải thêm môn khi còn trang. Tìm kiếm staff dùng dữ liệu trên máy; dữ liệu chưa đồng bộ
có thể chưa có trong kết quả. Quyền được kiểm tra lại khi mở kết quả.

## Mô hình để trình bày trước hội đồng

Đây là **bộ phân loại ý định nhẹ chạy trên điện thoại**, không phải chatbot sinh văn bản.
Mô hình dùng 48 câu huấn luyện tổng hợp cho 6 lớp: hồ sơ, môn, sinh viên, lịch sử,
kết quả theo buổi và hướng dẫn xuất báo cáo. Chuẩn hóa tiếng Việt, tạo đặc trưng
từ đơn/cặp từ, tính trọng số IDF, chuẩn hóa vector và chọn ví dụ có cosine similarity
cao nhất. Chỉ đề xuất khi điểm tương đồng đạt ngưỡng 0,62 và cách lớp thứ hai ít nhất 0,12.
Đây là ngưỡng kỹ thuật ban đầu, không phải xác suất hay tỷ lệ chính xác đã đo thực tế.

Các guard kiểm tra vai trò, ý định thao tác ghi, bộ lọc chưa hỗ trợ và dữ liệu phiên
được thực hiện độc lập với điểm mô hình. Tên/mã sau câu tìm được dùng như văn bản
tìm kiếm, không bao giờ làm SQL, URL hoặc tên Activity tùy ý.

Chưa hỗ trợ: chatbot hội thoại tự do, giọng nói, lọc thời gian từ câu hỏi, phân tích
hay tóm tắt chuyên cần, tự động sửa dữ liệu. Không gọi Face AI là mô hình hiểu tiếng Việt.
Các unit test dùng câu tổng hợp chỉ kiểm tra hành vi phần mềm, không chứng minh hiệu quả
trên người dùng thực. Khi đánh giá đồ án, thu riêng một bộ câu người dùng chưa dùng
để chỉnh mô hình, chấm đúng ý định/tham số, tỷ lệ từ chối và thời gian hoàn thành.

## Thiết bị

Không có thao tác emulator/device bởi tác vụ này. Chỉ cài thử sau khi có build được
xác minh; kiểm tra theo USER-DEVICE-TEST.md. Iris thật vẫn là phạm vi riêng chưa được
chứng minh bởi trợ lý hoặc các kiểm tra JVM.
