# Quét nhóm live kết hợp passive anti-spoof và chớp mắt

**Cập nhật:** đợt tối ưu mới dùng khóa 3 frame, ngưỡng mắt .65/.35 chỉ trong nhóm thử nghiệm, danh sách đạt giữ tối đa15 giây khi mất tracking, duyệt2–5 người, loại thủ công, TTS và xác thực riêng. Đọc [LIVE-GROUP-REFINEMENT.md](LIVE-GROUP-REFINEMENT.md) và trạng thái mới nhất trong HANDOFF.md. Phần bên dưới mô tả bản live đầu tiên để đối chiếu lịch sử; các yêu cầu mọi mặt phải còn trong khung, ngưỡng mắt .75/.15 và bằng chứng luôn hết sau1200ms đã được thay trong chế độ nhóm mới. Luồng xác thực cá nhân giữ nguyên.

Phạm vi: chế độ **Local, giảng viên trực tiếp giám sát**, do người dùng yêu cầu bổ sung ngày10/12/2026. Không thay đổi mô hình/threshold nhận diện MBF512 hoặc MiniVision đang có. Kết quả kiểm tra cuối xem HANDOFF.md và artifacts/phase1/live-group-20261210-checkpoint.md; build/JVM không chứng minh camera/model hoạt động đúng trên điện thoại.

## Mở và dùng

Môn học → Công cụ điểm danh → Điểm danh nhóm → **Quét nhóm live · Giảng viên giám sát**. Dùng camera sau, giữ1–5 mặt rõ trong khung. Quét chậm rồi giữ máy ổn định, nhìn thẳng và chớp mắt; nếu chớp chưa được lấy mẫu, thử lại. Khung vàng nghĩa chưa đủ bằng chứng; xanh nghĩa đạt các điều kiện của lượt hiện tại. Nhấn **Xác nhận cả nhóm đang xanh** chỉ khi tất cả mặt hiện tại đều đủ điều kiện. Mỗi lần lưu xong phải xác thực lại cho nhóm tiếp theo.

Luồng chụp/gợi ý rồi liveness từng người và Kiosk trước đây vẫn giữ ở màn trước. Chế độ live kết hợp là lựa chọn riêng, không tự bật khi vào app. Không có tùy chọn chỉ passive rồi tự ghi thành công. Không lưu ảnh/video camera hoặc đưa vector/điểm sinh trắc vào tài liệu/log mới.

## Cách kết hợp

1. Một FaceDetector được giữ qua các frame, bật tracking, landmarks và phân loại mắt; trackingId chỉ để liên kết tạm các quan sát, không phải mã sinh viên.
2. Từng mặt có chất lượng hình học phù hợp được căn chỉnh và trích xuất512D bằng MBF có sẵn; đối chiếu danh sách môn. Gợi ý nhập nhằng, trùng danh tính hoặc không có tham chiếu không đủ điều kiện.
3. Mỗi mặt được kiểm tra MiniVision passive anti-spoof từ vùng ảnh mở rộng2,7 lần theo luồng hiện có; model không nạp/không real thì không đạt.
4. Mỗi trackingId cần cùng danh tính ổn định ít nhất3 **quan sát đã xử lý**, đồng thời có chu kỳ **2 quan sát mở → ít nhất1 nhắm → 2 mở lại**. Xác suất hai mắt dùng các hằng EYE_OPEN_THRESHOLD=.75 và EYE_CLOSED_THRESHOLD=.15 đã có của LivenessLogic. Không tự chọn lại ngưỡng nhận diện/passive model.
5. Tracking đổi người, mặt biến mất, vị trí nhảy mạnh, mắt không có xác suất, kết quả spoof/unknown, trùng tracking/danh tính, khoảng trống dài hoặc quá5 mặt làm mất đủ điều kiện. Phải thu lại bằng chứng, không dùng màu xanh cũ.
6. Tất cả mặt hiện tại phải đạt. Không tích lũy người đã rời khung khi lia máy. Chỉ một frame được xử lý mỗi lúc; lấy mẫu không nhanh hơn180ms/lần và bỏ frame khi worker bận để tránh hàng đợi tăng mãi.
7. Bằng chứng hiện tại hết hạn sau1200ms nếu không có quan sát mới, khoảng đứt tracking tối đa1500ms, cửa sổ tích lũy8 giây; chu kỳ nhắm–mở lại tối đa2 giây. Đây là tham số kỹ thuật ban đầu, chưa được đánh giá độ nhạy/độ đặc hiệu trên thiết bị thật. UI kiểm tra hết hạn mỗi250ms, phần lưu luôn kiểm tra lại thời gian thật.

MLKit hướng dẫn tracking/classification và xử lý realtime có tại [Detect faces on Android](https://developers.google.com/ml-kit/vision/face-detection/android). Tracking không xác nhận danh tính; phần đó do embedding/matcher của dự án thực hiện. Không bật contour vì có thể chỉ lấy mặt nổi bật nhất.

## Ghi nhận và nhật ký

Khi bấm xác nhận, worker kiểm tra lại tập danh tính đủ điều kiện mới nhất, thời gian, phiên/role, enrollment và GPS/BSSID nếu môn đã bật. Tất cả lượt ghi Local và audit của từng sinh viên nằm trong một transaction ngoài. Một người trùng ngày, bị gỡ lớp hoặc bất kỳ điều kiện nào thất bại → rollback cả nhóm, thông báo chưa lưu; không thông báo cả nhóm thành công khi chỉ một phần được ghi.

Không gọi backend mới, không tự tạo kết quả buổi online, không chuyển dữ liệu điểm danh Local thành session results. Trên máy khác hoặc chế độ server không có luồng live này. Mất foreground/surface hoặc làm lại tăng epoch và xóa bằng chứng. Bitmap đầu vào được giữ đến khi Task MLKit kết thúc; camera dừng ngay khi rời màn hình, native worker đang chạy không cấp quyền ghi sau khi epoch hết hiệu lực. Nếu native inference bị treo, worker không tiếp tục cấp bằng chứng; cần kiểm tra hành vi thiết bị.

## Giới hạn để trình bày

Đây là **kết hợp nhiều tín hiệu kiểm tra trên thiết bị**, chưa phải kiểm định PAD đạt chuẩn. Blink và điểm MiniVision không bảo đảm phát hiện mọi ảnh/video phát lại/deepfake. Bằng chứng vẫn do app trên máy giảng viên xử lý, không phải chứng cứ liveness được server xác minh độc lập. Đây cũng không phải luồng active liveness từng người có thêm quay đầu/phản xạ ánh sáng ở màn trước. Chỉ áp dụng trong điều kiện giám sát đã chọn, không quảng bá tương đương về độ an toàn.

Không cam kết3–5 người/2 giây hoặc tỉ lệ chính xác khi chưa đo. Lấy mẫu có thể bỏ lỡ chớp mắt nhanh; các mặt nhỏ/mờ/nghiêng, kính hoặc ánh sáng kém có thể phải thử lại. Vùng ảnh anti-spoof mở rộng có thể chứa mặt kế bên; cần kiểm tra ảnh/điện thoại đặt cạnh người thật và bố trí khoảng cách phù hợp, không suy rằng model luôn phân biệt được. Tốc độ, nhiệt và pin tùy thiết bị; chọn luồng liveness từng người nếu không đủ điều kiện quét nhóm.

## Thiết bị / model / hiệu năng — NOT RUN

- Với dữ liệu thử đã được phép, thử1/3/5 và hơn5 người; vị trí khung/tên đúng khi portrait/landscape, xoay, lia chậm, ánh sáng/khoảng cách khác nhau. Không lấy JPEG/preview thực lên báo cáo hoặc git.
- Một người chưa đăng ký, hai hồ sơ nhập nhằng, cùng danh tính hai vị trí, các mặt cắt ngang/đổi tracking, một người ra/vào lại khung: không được mượn blink/trạng thái xanh của người khác.
- Mắt luôn mở/luôn nhắm, chỉ nháy một mắt, che mắt/kính phản chiếu, chớp trước khi vào khung, mất xác suất mắt, một người không chớp: cả nhóm chưa đủ điều kiện. Sau8s, mất frame hoặc pause phải thu lại bằng chứng.
- Dùng ảnh giấy, màn hình/video có chớp mắt, video cạnh người thật, ảnh xen giữa nhóm thật, ánh sáng mạnh/yếu. Ghi nhận tỷ lệ chấp nhận sai/từ chối sai trên bộ thử riêng; không coi unit test là kết quả PAD. Trường hợp nào qua giả phải ghi FAIL và quay về luồng từng người.
- Từ chối/thu hồi quyền camera, không có camera sau/model, camera đang bận, background/xoay/khóa màn hình/mất surface/đổi tài khoản/quyền/ngữ cảnh trước và trong xác nhận: không có ghi hoặc thông báo thành công sai.
- Một người đã có điểm danh ngày đó, bị gỡ enrollment, double tap hoặc lỗi lưu/audit: không có bản ghi mới dở dang của nhóm; kiểm tra đúng môn/ngày/audit. Người đã điểm danh cần ra khỏi khung để nhóm còn lại làm lại.
- Đo thời gian xử lý từng frame và từ lúc nhóm vào khung đến lúc lưu, p50/p95, số mặt, độ sáng, model sẵn sàng/chưa sẵn, máy nóng và thời lượng pin. Chỉ công bố số liệu sau khi đo trên đúng APK/thiết bị/bộ thử.
