# Ngữ cảnh trên máy sinh viên và backend QR local

Đợt bổ sung 10/12/2026 theo yêu cầu làm Android và backend song song. Xem kết quả kiểm tra chính xác trong HANDOFF.md và `artifacts/phase1/student-context-qr-20261210-checkpoint.md`. Đây là mã trong working tree, không phải xác nhận server của nhóm kia đã triển khai.

## Dùng trên app

Giảng viên mở Ngữ cảnh phòng học: Local lưu theo tài khoản/máy chủ/môn trên máy này. Có thể nhập tối đa32 BSSID Mesh, ngăn bằng phẩy, khoảng trắng hoặc chấm phẩy; RSSI tối thiểu tùy chọn từ-100 đến-20dBm; GPS, Wi-Fi, BOTH hoặc ANY. ANY cho phép GPS hoặc Wi-Fi đạt, nhưng không cho vị trí có cờ mock đi qua nhánh Wi-Fi. GPS tính cả sai số trong bán kính; tín hiệu quá30 giây bị từ chối. RSSI là tín hiệu tương đối, không phải thước đo khoảng cách chắc chắn.

Trong chế độ server, có nút **Tải cấu hình phòng học từ server** và **Lưu cấu hình phòng học lên server** riêng. Tải trước để lấy phiên bản, chỉnh biểu mẫu rồi lưu lên server. Tải không tự thay cấu hình Local; nút Lưu Local không thay chính sách cấp cho sinh viên. Giao diện hiện sửa cấu hình cấp môn; backend hỗ trợ thêm override cấp buổi. Sinh viên không được sửa chính sách này.

Student → QR tự điểm danh: kiểm tra capability thật → quét QR → nhận exchange và chính sách phòng học từ server → cấp quyền vị trí chính xác nếu lớp yêu cầu → kiểm tra trên chính điện thoại sinh viên trước khi mở camera. Sai vị trí/Wi-Fi yếu/quá cũ/mock hoặc thiếu quyền có lý do riêng; không mượn cấu hình OFF trên máy giảng viên.

Sau chụp, nếu chính sách đang bật, trở lại màn QR và bấm **Kiểm tra lại ngữ cảnh và gửi** sau khi tín hiệu cập nhật. App đo lại và gửi `context` kèm ảnh/exchange/event. Nếu server chủ động cấu hình OFF, app không bắt thu tín hiệu phòng học và có thể gửi ngay. Bộ thu chỉ hoạt động khi màn QR đang hiện; không chạy dịch vụ nền, không quét toàn bộ Wi-Fi và không lưu nhật ký tọa độ/BSSID. Mất phiên, policy/exchange không hợp lệ hoặc quá hạn phải dừng.

## API đã có mã local

| API | Quyền và tác dụng |
| --- | --- |
| `GET /api/v1/attendance/qr/capabilities` | Staff/Student đã xác thực; mặc định `enabled=false` |
| `POST /api/v1/subjects/{subject}/sessions/{session}/qr/tickets` | GV được phân công/Super Admin; buổi OPEN và đúng version; ticket ký,20 giây |
| `POST /api/v1/student/me/qr-check-ins/prepare` | Student từ token; kiểm tra ticket, enrollment hiện tại và roster đóng băng; exchange90 giây |
| `POST /api/v1/student/me/qr-check-ins` | Multipart ảnh + exchange/event + loại capture + JSON context; xác minh rồi ghi giao dịch |
| `GET/PUT /api/v1/subjects/{subject}/context-policy` | Cấu hình cấp môn, kiểm tra quyền và optimistic version |
| `GET/PUT /api/v1/subjects/{subject}/sessions/{session}/context-policy` | Override cấp buổi; thay policy làm ticket/exchange cũ mất hiệu lực |

Ví dụ body PUT, `expected_version=0` chỉ dùng khi chưa có bản cấu hình:

```json
{"expected_version":0,"policy":{"contract":"IRIAEGIS_CONTEXT_V1","mode":"ANY","lat":10.0,"lon":106.0,"radius_m":100.0,"bssids":["12:34:56:78:9a:bc","12:34:56:78:9a:bd"],"min_rssi":-70}}
```

Đây là dữ liệu tổng hợp minh họa, không phải vị trí hoặc router thật. Response có version do server cấp; exchange chứa `context_policy` gồm `contract`, `version` và các trường policy. Client không mặc định OFF khi server thiếu policy/contract.

Multipart `context` là JSON có `policy_version` và `signals` gồm các trường đọc được: `lat`, `lon`, `accuracy`, `age_ms`, `bssid`, `rssi`, `wifi_age_ms`, `mock`. Trường không đọc được có thể thiếu/null; server đánh giá theo mode. Không gửi embedding hoặc boolean tự tuyên bố đã qua liveness. Retry giữ nguyên event, ảnh và context đã gửi; nếu bằng chứng hết hạn trước khi server ghi thì quét lại, không tạo kết quả Local giả.

## Phần nhóm backend phải hoàn thiện trước khi bật

1. Review và áp dụng migration `20261210_student_context_qr` trên môi trường thử riêng trước; tác vụ này không chạy migration hoặc đổi DB thật. Cấu hình phòng học thật qua API có quyền. Ticket/exchange không đưa vào sync legacy.
2. Cấu hình model512 server, template cùng model SHA256 và ngưỡng hiện có qua cơ chế Face512 của dự án; không dùng sai model/nhúng192D làm512D. Mã gọi helper server để trích xuất/đối chiếu với đúng Student, không nhận embedding do client cung cấp.
3. Cài adapter tin cậy tại `app.extensions['qr_liveness_verifier']`, khai báo đúng capture/verification contract, có `is_available()` và `verify(account_id,exchange_id,client_event_id,photo_sha256)`. Adapter phải tra bằng chứng liveness độc lập, mới và gắn đúng các binding này từ nguồn server tin cậy, trả `BoundLiveness` với thời gian xác minh. Boolean/JPEG/nonce client không đủ. Repo chưa có nhà cung cấp hay luồng thu bằng chứng tin cậy này; tuyệt đối không dùng adapter giả của test để bật bản thật. Nếu provider cần video/challenge khác capture hiện tại thì phải bổ sung capture contract và Android tương ứng.
4. Có Redis dùng chung qua `REDIS_URL` cho giới hạn ticket15, prepare10, commit10 lần/phút theo actor/buổi. Bộ đếm độc lập với giao dịch DB; lỗi kho giới hạn chặn luồng. Test chỉ cài limiter bộ nhớ giả lập, không chứng minh hành vi Redis thật.
5. Chỉ khi các điều kiện trên sẵn sàng mới trả capability bật. Có route không đồng nghĩa tính năng tự điểm danh đã có thể dùng thật. Kiểm tra PostgreSQL row/advisory locks, retry đồng thời, đóng buổi/thu hồi tài khoản/đổi GV/policy, thiết bị thật và provider thật trước nghiệm thu.

Giao dịch lưu `SessionResult.method=FACE` tương thích schema/report hiện có, cùng bản ghi `student_qr_commits` bất biến về binding/digest/trạng thái và AuditEvent actor STUDENT trong cùng transaction. Receipt trả method `QR_FACE`. Lịch sử chỉnh sửa cũ dùng `SessionResultEvent` với actor GV; lần ghi QR đầu được liên kết bằng QR commit/student audit riêng, chưa hợp nhất vào màn lịch sử chỉnh sửa từng kết quả. Không giả sinh actor GV cho sinh viên. Dữ liệu Local theo ngày vẫn tách khỏi session server.

GPS/BSSID/RSSI/mock là dữ liệu client tự báo. Server kiểm tra cấu trúc, phiên bản, độ mới tự báo và quy tắc phòng học; không chứng minh dữ liệu chưa bị sửa trên máy root/app bị can thiệp, không ngăn chuyển tiếp QR trực tiếp. Muốn chứng minh vị trí độc lập cần thêm bằng chứng từ hạ tầng Wi-Fi/attestation do nhóm backend thống nhất. Không gọi đây là chống Fake GPS tuyệt đối hay PAD được chứng nhận.

Android12+ dùng NetworkCallback với cờ location-sensitive và đọc WifiInfo từ transport, đóng khi rời màn; máy cũ dùng WifiManager. Tài liệu tham khảo: [NetworkCallback](https://developer.android.com/reference/android/net/ConnectivityManager.NetworkCallback), [thay đổi Wi-Fi Android12](https://developer.android.com/about/versions/12/behavior-changes-12), [Location.isMock](https://developer.android.com/reference/android/location/Location#isMock()). Các API không thay thế xác minh nguồn dữ liệu tin cậy.
