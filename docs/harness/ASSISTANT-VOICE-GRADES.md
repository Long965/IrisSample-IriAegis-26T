# Trợ lý giọng nói, tham số và điểm chuyên cần tham khảo

Phạm vi bổ sung ngày 10/12/2026: chỉ Android, dùng backend báo cáo hiện có. Kết quả kiểm tra chính xác xem HANDOFF.md và artifacts/phase1/assistant-depth-20261210-checkpoint.md. Không suy từ build/JVM sang khả năng nhận dạng tiếng Việt trên điện thoại thật.

## Giọng nói

Trong Trợ lý và tìm kiếm, nhấn **Micro · Nói tiếng Việt**. App xin quyền RECORD_AUDIO khi sử dụng, ưu tiên SpeechRecognizer trên thiết bị (Android 12+ và có dịch vụ hỗ trợ). Nếu không có dịch vụ cục bộ hoặc chưa hỗ trợ tiếng Việt, chỉ dùng dịch vụ hệ thống có thể gửi âm thanh qua mạng sau khi người dùng đồng ý cho lần đó. Hủy hoặc từ chối quyền vẫn nhập chữ được. Kết quả hiện trong ô nhập để sửa; nhấn Nhờ trợ lý rồi chọn đề xuất. Không tự xuất file, sửa điểm danh hoặc gửi email từ giọng nói.

Chỉ nghe từng lượt chủ động; hủy khi rời màn hình, thay nội dung hoặc kết thúc. Callback cũ không được cập nhật phiên mới. Không lưu audio hoặc ghi transcript vào log. Nhà cung cấp SpeechRecognizer quyết định mô hình/ngôn ngữ, dịch vụ và chính sách xử lý âm thanh; chưa cam kết mọi điện thoại nhận dạng offline được tiếng Việt.

Nguồn nền tảng: [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer), [RecognizerIntent](https://developer.android.com/reference/android/speech/RecognizerIntent), [quyền runtime](https://developer.android.com/training/permissions/requesting). Không bổ sung API AI của nhóm backend.

## Tham số và điều hướng

Sáu nhóm ý định bằng IDF/cosine và tìm kiếm gần đúng trước đây được giữ lại. Bổ sung bộ phân tích câu có cấu trúc, các đích được cho phép cố định và tham số môn/sinh viên/thời gian:

- `Xem chuyên cần môn Android tuần này` → chọn môn được phép → Phân tích chuyên cần với khoảng ngày.
- `Xem điểm chuyên cần sinh viên Nguyễn Văn An môn Android hôm nay` → chọn môn, chọn sinh viên đang thuộc môn → phân tích của người đó.
- `Xuất PDF môn Android sinh viên SV001 tháng này` → chọn môn/sinh viên → biểu mẫu PDF/CSV đã điền khoảng ngày. Người dùng vẫn xác nhận xuất và chọn nơi lưu.
- `Xem lịch sử điểm danh môn Android tuần này` → báo cáo buổi học online với bộ lọc.
- `Mở lịch học` → lịch học thông minh hiện có. Bộ lọc thời gian qua trợ lý chưa áp dụng cho màn lịch tám ngày hoặc lịch sử Student cá nhân; câu chưa hỗ trợ yêu cầu làm rõ, không bỏ qua tham số.

Tên/mã được đối chiếu trong phạm vi tài khoản; môn trùng tên luôn giữ ID riêng. Không tự lấy kết quả đầu tiên khi có nhiều ứng viên. Danh sách đề xuất tối đa20; có thể nhập tên/mã cụ thể hơn. Quyền và enrollment được kiểm tra lại trước khi lấy dữ liệu ở đích. Student không mở phân tích/PDF của giảng viên bằng câu lệnh.

Hôm nay/tuần này/tháng này lấy ngày lịch Việt Nam tại lúc chọn đích, tuần bắt đầu thứ Hai. **API báo cáo online hiện có lọc ngày bắt đầu buổi theo UTC**, không hỗ trợ biên giờ Việt Nam chính xác; app hiển thị rõ ngữ nghĩa này. Ví dụ ngày 10/12 chuyển thành date_from/date_to `2026-12-10` theo hợp đồng UTC, không phải khoảng `09/12 17:00Z–10/12 17:00Z`. Local dùng ngày Việt Nam. Không âm thầm thay đổi backend hoặc khẳng định hai quy ước này tương đương.

Lớp đang diễn ra/sắp bắt đầu vốn đã nằm trên đầu Dashboard qua SchedulePanel; đợt này giữ liên kết và đổi tiêu đề cho rõ. Nhắc lịch vẫn tùy chọn, WorkManager không phải báo thức chính xác.

## Điểm chuyên cần

Đây là **điểm tham khảo**, không ghi ngược vào điểm chính thức trên server. Mặc định người dùng đã chọn:

| Kết quả | Trọng số |
|---|---:|
| ON_TIME — đúng giờ | 1 |
| LATE — đi muộn | 0,75 |
| EXCUSED — có phép | 0,5 |
| ABSENT — không phép | 0 |
| UNRECORDED — chưa ghi nhận | Không đưa vào mẫu số chấm điểm |

`Điểm = 10 × (ON_TIME × w1 + LATE × w2 + EXCUSED × w3 + ABSENT × w4) / (ON_TIME + LATE + EXCUSED + ABSENT)`

Mỗi trọng số chỉnh từ0 đến1, hỗ trợ nhập dấu phẩy hoặc dấu chấm. Lưu riêng theo tài khoản/server/chế độ/môn trên thiết bị. Thay trọng số rồi nhấn tải lại để áp dụng. Không có kết quả thì hiển thị chưa đủ dữ liệu; không tự cho0. Còn UNRECORDED thì điểm chỉ dựa trên phần đã có kết quả, chưa hoàn chỉnh. Tỷ lệ có mặt và ngưỡng cảnh báo vắng giữ mẫu số báo cáo trước đây, không bị thay bằng mẫu số chấm điểm.

Ví dụ giả lập:5 đúng giờ,2 muộn,1 có phép,1 không phép,1 chưa ghi → tổng trọng số7, số buổi có kết quả9 →7,78/10. Buổi chưa ghi vẫn hiển thị riêng. Local không phân loại đủ đúng giờ/muộn/có phép/không phép nên **không tự suy điểm**, dù có số ngày đã điểm danh.

## PDF và CSV

Từ Phân tích chuyên cần, mở biểu mẫu xuất PDF/CSV kèm điểm; hoặc mở Báo cáo PDF của môn. Khoảng ngày/sinh viên và trọng số được chuyển tiếp. Biểu mẫu cho phép chỉnh lại trước khi xuất. PDF có cột Điểm /10, công thức, trọng số, số chưa ghi, và phân biệt đúng giờ/muộn. CSV mới có từng trạng thái, mẫu số đã ghi, điểm, trọng số, công thức và nguồn dữ liệu; có BOM UTF-8, escape ô và chặn công thức bảng tính ở trường văn bản. CSV từ API cũ giữ nguyên; dùng nút **Xuất CSV kèm điểm tham khảo** trong biểu mẫu mới để có điểm.

Xuất qua bộ chọn file Android, kiểm tra phiên/quyền trong lúc ghi và nhật ký STARTED/SUCCESS/FAILURE. CSV dùng sự kiện ATTENDANCE_GRADE_CSV_EXPORT riêng, không giả thành xuất PDF. PDF hash dữ liệu định dạng2 có thêm trạng thái chi tiết và trọng số; cấu trúc QR report-ID/hash vẫn giữ, dấu vân tay toàn file PDF cũ được đối chiếu theo byte như trước. Hash/QR không phải chữ ký số của trường.

## Kiểm tra trên thiết bị — NOT RUN

- Micro: quyền cho phép/từ chối/thu hồi, không có dịch vụ, thiếu tiếng Việt, dịch vụ có mạng và hủy xác nhận; thử tiếng nói trong lớp, tiếng ồn, xoay máy, đưa app ra nền, sửa câu khi đang nghe. Không phát sinh ghi nhận hay xuất tự động.
- Môn/sinh viên trùng tên, không tồn tại, chưa đồng bộ, bị gỡ enrollment/phân công sau khi đã hiện đề xuất; không mở sai phạm vi. Thử ba mốc ngày vào cuối tuần/tháng/năm và múi giờ máy khác Việt Nam, đọc nhãn UTC của báo cáo online.
- Tự tính ví dụ giả lập7,78 ở trên; đổi trọng số, đổi môn/tài khoản, toàn chưa ghi, toàn vắng, dữ liệu rỗng và lỗi API phân trang. Điểm trên phân tích/PDF/CSV phải khớp khi cùng dữ liệu/bộ lọc/trọng số.
- Mở PDF/CSV bằng ứng dụng khác, xem tiếng Việt/cột điểm/nhiều trang, tên dài, hủy nơi lưu, lỗi provider và đổi tài khoản giữa lúc xuất. File lỗi không được báo thành công; kiểm tra nhật ký.
- Thẻ lịch Dashboard: giờ đang học/sắp học, nhiều lớp trùng giờ, nhấn mở đúng môn/chế độ, phân công bị thu hồi. Camera/backend/Iris và đồng bộ Local-to-session vẫn theo giới hạn bàn giao trước.
