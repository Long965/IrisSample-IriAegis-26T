# Live group: khóa danh tính và danh sách chờ

Tài liệu cho đợt cải tiến 10/12/2026. Xem trạng thái kiểm chứng cuối tại `HANDOFF.md` và `artifacts/phase1/live-group-refinement-20261210-checkpoint.md`. Trong lúc triển khai, các mục dưới mô tả thiết kế; không phải xác nhận đã chạy trên điện thoại.

Mở môn học ở chế độ Local → Công cụ điểm danh → Điểm danh nhóm → Quét nhóm live. Màn live dùng camera sau. Lớp vẽ hỗ trợ công thức lật gương để dùng lại, nhưng chưa bổ sung nút chuyển camera trước.

`LiveGroupFaceTracker` giữ kết quả nhận diện tạm theo trackingId. Ba quan sát được xử lý liên tiếp phải khớp cùng một sinh viên, không nhập nhằng. Khi đã khóa, callback chạy MBF512 không được gọi nữa trong cùng lượt tracking; MiniVision và ML Kit vẫn chạy. Mất tracking, hình học nhảy mạnh, lỗi chất lượng/passive, đổi danh tính, trùng danh tính hoặc hết cửa sổ tám giây buộc thu lại bằng chứng. Tracking không tự chứng minh danh tính và vẫn có rủi ro chuyển nhầm người mà hình học không phát hiện.

Detector tracking/classification, ONNX và TFLite được nạp trên worker khi mở màn hình, dùng lại và đóng khi thoát. Chỉ một frame được xử lý; frame tới lúc worker bận bị bỏ. Không có hàng đợi vô hạn. Giới hạn lấy mẫu 180ms vẫn có thể bỏ lỡ chớp mắt nhanh. Chưa có số đo chứng minh giảm CPU 70–80%, preview 30FPS hoặc hoàn tất hai giây.

Màu xám: đang nhận diện; vàng: đã khóa danh tính và qua passive, cần chớp mắt; đỏ: chưa qua passive/chất lượng; xanh: đã đủ điều kiện của lượt thử nghiệm. Không diễn giải màu đỏ là kết luận một sinh viên gian lận. Ngưỡng mắt .65/.35 chỉ dùng cho chế độ nhóm thử nghiệm theo yêu cầu; luồng xác thực riêng giữ các hằng hiện có. Model, ngưỡng nhận diện và ngưỡng MiniVision không đổi.

Danh sách đã sẵn sàng tách khỏi tracking, giữ tối đa 15 giây từ bằng chứng đạt còn mới gần nhất. Người rời khung được ghi rõ; hết hạn tự loại, giảng viên có thể loại thủ công. Loại thủ công chặn tự thêm lại cho đến khi nhấn Làm lại. Rời màn hình, đổi quyền/ngữ cảnh, lỗi model hoặc xung đột danh tính xóa bằng chứng. Đây là tiện ích cho giảng viên trực tiếp giám sát, không phải giấy chứng nhận liveness lưu lâu dài.

Chỉ xác nhận nhóm từ hai đến năm người. Hộp duyệt hiển thị danh sách cần kiểm tra; writer kiểm tra lại quyền, ngữ cảnh, danh sách và thời hạn. Một thành viên không ghi được làm rollback toàn nhóm. TTS chỉ thông báo sau khi giao dịch thành công. Dữ liệu ghi Local theo ngày như repository hiện có, không tự chuyển thành kết quả buổi học online.

Người kẹt ở vàng có nút Xác thực riêng: mở `FaceCaptureActivity` với đúng sinh viên/môn và chế độ CHECKIN. Khi trở lại, chỉ nhận kết quả khớp đúng ID, không chấp nhận kết quả chỉ chụp ảnh; kiểm tra lại quyền/ngữ cảnh trước khi ghi riêng. Mở luồng riêng làm hủy bằng chứng nhóm đang giữ.

Người dùng kiểm tra trên máy thật: độ khớp overlay khi xoay máy; mất/tái sử dụng tracking; kính và ánh sáng; ảnh in, điện thoại, video phát lại; từ chối quyền; model lỗi; bỏ nền/quay lại; hết hạn và loại người khỏi danh sách; hủy duyệt; trùng điểm danh/rollback; âm thanh thành công và im lặng khi thất bại. Build/JUnit/Robolectric không thay thế các kiểm tra này. Blink cộng passive chưa được chứng nhận PAD và không bảo đảm chặn video/deepfake.
