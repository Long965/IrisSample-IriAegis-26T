# IrisSample - IriAegis 26T (Liveness Detection & Face Recognition)

Repository chứa mã nguồn phát triển **Module Liveness Detection (Chống giả mạo khuôn mặt đa tầng)** cho ứng dụng Android và **API Backend (FastAPI)** cung cấp dịch vụ kiểm tra người thật/giả mạo cho hệ thống Web/Server.

---

## 1. Cấu trúc tổng quan

- **Android App (`app/`):** Ứng dụng điểm danh sinh trắc học tích hợp luồng Liveness Detection 4 lớp trực tiếp trên thiết bị (chạy offline với ML Kit & TensorFlow Lite).
- **Liveness Backend (`liveness_backend/`):** Máy chủ FastAPI (port 1:1 từ logic Android) cung cấp các API AI độc lập (`anti-spoof`, `face-match`, `check-duplicate`) và trang web demo kiểm thử.

---

## 2. Module Liveness Detection (Android)

### Kiến trúc 4 lớp bảo mật (`MODE_CHECKIN`)
1. **Định vị khuôn mặt (`WAITING_FOR_FACE`):** Kiểm tra khuôn mặt nằm gọn trong khung `FaceOverlayView` và nhìn thẳng (`|Yaw| <= 12°`).
2. **Chớp mắt tự nhiên (`BLINK_REQUESTED`):** Dựa trên xác suất mở mắt của ML Kit (`<= 0.15f` nhắm, `>= 0.75f` mở), có kiểm tra giữ thẳng đầu và chống cắt ghép.
3. **Lắc đầu & Thị sai 3D (`HEAD_SHAKE_REQUESTED`):** Quay trái (`<= -11.5°`), quay phải (`>= 11.5°`), kiểm tra biến thiên phối cảnh 3D Mũi–Mắt (*3D Nose-to-Eye Parallax*) rồi nhìn thẳng lại.
4. **Flash viền ngoài + MiniVision AI (`FLASH_CHALLENGE` -> `COMPLETED`):**
   - Khóa AE/AWB phần cứng, đẩy độ sáng màn hình 100%, nháy viền ngoài Đỏ (`#FF0000`) -> Xanh dương (`#0000FF`) để đo phản xạ RGB lõi da mặt (`redBlueShift >= 0.008f`).
   - Chạy mô hình `minivision_anti_spoof.tflite` trên khung mặt cắt rộng 2.7x (`REAL_THRESHOLD = 0.50f`, CPU 4 luồng).
   - Song song kiểm tra đứng hình video (Freeze Frame), nhảy khung hình (Splice/Cut) và timeout 25s.

### Yêu cầu cấu hình Android
- Sử dụng `android.hardware.Camera` + `SurfaceView`, ML Kit `face-detection:16.0.5`, TensorFlow Lite `2.14.0`.
- Đặt file model `minivision_anti_spoof.tflite` vào thư mục `app/src/main/assets/`.
- Khai báo `BREVO_SMTP_KEY=<your_key>` trong file `local.properties` nếu sử dụng tính năng gửi email.

---

## 3. Liveness Backend API (`liveness_backend/`)

### Cài đặt & Chạy Server
Yêu cầu Python 3.10+ (đã kiểm thử ổn định trên Python 3.13 với bộ phiên bản cố định trong `requirements.txt`):

```bash
cd liveness_backend
pip install -r requirements.txt
uvicorn main:app --host 0.0.0.0 --port 8000
```

- **Trang web demo:** `http://127.0.0.1:8000/`
- **Tài liệu API (Swagger UI):** `http://127.0.0.1:8000/docs`
- **Cơ sở dữ liệu cục bộ:** SQLite (`attendance.db` — tự động khởi tạo khi chạy server lần đầu).

### Các Endpoint chính

| Nhóm | Method & Endpoint | Mô tả |
| --- | --- | --- |
| **Hệ thống** | `GET /health` | Kiểm tra trạng thái server, DB và 2 model TFLite. |
| **AI độc lập (Tích hợp Web/Server)** | `POST /api/v1/ai/anti-spoof` | Chấm điểm người thật/giả mạo (`is_real`, `real_score`, `spoof_score`) từ 1 ảnh (có hỗ trợ `bbox_x, bbox_y, bbox_w, bbox_h` để crop 2.7x). |
| | `POST /api/v1/ai/face-match` | So khớp 2 ảnh khuôn mặt bằng MobileFaceNet (`is_matched`, `similarity`). |
| | `POST /api/v1/ai/check-duplicate` | Kiểm tra khuôn mặt có bị trùng với tài khoản đã đăng ký trong hệ thống hay không. |
| **Đăng ký & Điểm danh (Demo)** | `POST /api/v1/register-face` | Đăng ký ảnh mẫu từ camera (kiểm tra ánh sáng, chính chủ, chống trùng). |
| | `POST /api/v1/upload-student-photo` | Tải ảnh mẫu từ máy tính lên hệ thống. |
| | `POST /api/v1/verify-liveness` | Điểm danh trọn gói 3 ảnh (Baseline, Red Flash, Blue Flash) + MiniVision + MobileFaceNet. |
| **Dữ liệu & Log** | `GET /api/v1/users` | Lấy danh sách tài khoản và trạng thái ảnh mẫu (`has_photo`). |
| | `GET /api/v1/attendance-logs` | Xem lịch sử xác thực Liveness mới nhất. |

---

## 4. Lưu ý bảo mật & Triển khai
- Không commit file `attendance.db` lên Git (đã cấu hình trong `.gitignore`).
- Khi triển khai thực tế cho Web/Mobile gọi qua trình duyệt, cần chạy sau reverse proxy có **HTTPS** (do Nhóm Server quản lý) và hạn chế quyền truy cập công khai tới các API nội bộ.
