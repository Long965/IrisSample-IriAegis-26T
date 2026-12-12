# Điểm danh nhóm: quy định vận hành, đo ngưỡng, việc còn lại

Tài liệu này bổ sung cho `LIVE-GROUP-CHECKIN.md` và `LIVE-GROUP-REFINEMENT.md`. Không có số liệu đo thực tế nào ở đây: mọi giá trị chưa đo đều ghi là "tạm".

## 1. Mức chặt của chế độ Tự động (đã làm)

| Mức | Biên độ tách biệt (margin) | Số khung ổn định | Dùng khi |
|---|---|---|---|
| Thường | 0,05 | 5 | Buổi học bình thường |
| Chặt | 0,08 | 7 | Lớp có nhiều người giống nhau |
| Thi | 0,12 | 9 | Buổi quan trọng, chấp nhận chậm hơn |

Giá trị mức Chặt và Thi là **tạm**, do nhóm chọn thận trọng, chưa đo trên lớp thật. Ngưỡng nhận diện 0,40 không đổi.
Chế độ Chụp nhóm vẫn dùng margin mức Thường.

## 2. Trường hợp đặc biệt: quy định xử lý

| Trường hợp | App phản ứng | Giảng viên làm gì |
|---|---|---|
| Khẩu trang, kính tối màu | Báo "Mặt bị che/mờ" hoặc không nhận | Điểm danh thủ công, ghi ngoại lệ kèm lý do ở màn Ngoại lệ điểm danh |
| Chưa đăng ký khuôn mặt | Không có trong danh sách so khớp, báo "Chưa khớp danh sách" | Đăng ký khuôn mặt trước, hoặc điểm danh thủ công kèm lý do |
| Hai người giống nhau (sinh đôi) | Đánh dấu "Chưa chắc", chế độ Tự động không tự lưu | Chọn tay; nên dùng mức Chặt hoặc điểm danh từng người |
| Đến muộn giữa lúc đang quét | Được nhận như người khác khi vào khung | Cần kiểm tra cách tính "muộn" của buổi học (chưa kiểm tra cho điểm danh nhóm) |
| Một người nhận ra hai lần trong khung | Cả hai bị đánh dấu mơ hồ | Điểm danh từng người |

## 3. Quy trình đo ngưỡng thực tế (cần người thực hiện, chưa làm)

1. Chọn 20 đến 30 sinh viên đã đăng ký khuôn mặt và đồng ý tham gia.
2. Mỗi chế độ (Chụp nhóm, Quét live, Tự động ở mức Thường) chạy ít nhất 3 lượt với nhóm 1, 3 và 5 người, trong cả điều kiện đủ sáng và thiếu sáng.
3. Với mỗi lượt ghi vào bảng: số người thật có mặt, số được ghi đúng, số ghi nhầm người, số bỏ sót, số giây từ lúc vào khung đến lúc được ghi.
4. Tính: tỉ lệ nhận đúng, tỉ lệ nhận nhầm, tỉ lệ bỏ sót, thời gian trung bình.
5. Nếu nhầm nhiều thì tăng margin hoặc dùng mức Chặt. Nếu bỏ sót nhiều thì xem ánh sáng và khoảng cách trước khi hạ ngưỡng.
6. Không đưa ảnh hoặc dữ liệu cá nhân vào báo cáo; chỉ ghi số liệu tổng hợp.

Kết quả đo chưa có: chưa được phép ghi là PASS.

## 4. Việc chưa làm và lý do

**Tách nhãn cách điểm danh (chụp nhóm / quét live / tự động).**
Nhãn lưu hiện nay chỉ có `GROUP_FACE` và `KIOSK_FACE`. Cả ứng dụng (`LocalAttendanceBridge`) lẫn máy chủ (`backend/server/app/collaboration_routes.py`, chỉ chấp nhận hai giá trị này) đều kiểm tra danh sách đó. Thêm nhãn mới phải sửa **cả hai phía** và triển khai máy chủ trước, nếu không điểm danh sẽ bị máy chủ từ chối. Cần quyết định cùng người phụ trách backend.

**Huỷ bản ghi điểm danh có lý do.**
Cần quy tắc dữ liệu (đánh dấu đã huỷ, không xoá), nhật ký, phân quyền, và cách đồng bộ lên máy chủ. Đụng vào dữ liệu điểm danh và báo cáo, nên cần thiết kế riêng và thử trước khi làm.
