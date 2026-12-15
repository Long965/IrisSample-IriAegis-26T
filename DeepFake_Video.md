# Hệ thống Điểm danh Khuôn mặt & Chống giả mạo Đa tầng (Liveness Detection + Video Deepfake AI)

Dự án xây dựng hệ thống **xác thực thực thể sống (Liveness Detection)**, **chống giả mạo video/ảnh/deepfake** và **so khớp khuôn mặt 1:1** phục vụ điểm danh, triển khai đồng bộ trên 2 nền tảng:

- **Web Backend & Web App (`liveness_backend/`):** Python FastAPI, MediaPipe FaceMesh (WASM), OpenCV, LiteRT/TFLite, ONNX Runtime và SQLite.
- **Mobile App (`app/`):** Android Java Native (ML Kit Face Detection, TensorFlow Lite, EfficientDet-Lite0).

---

## 1. Kiến trúc & Luồng hoạt động tổng quan

Luồng xác thực điểm danh trên nền tảng Web kết hợp **liveness chủ động phía trình duyệt** và **đa mô hình AI phía Backend FastAPI**:

```mermaid
flowchart LR
    A["Webcam Trình duyệt"] --> B["Lớp 1: Stream Security<br/>(Chặn Camera ảo, Bot, JS Hook)"]
    B --> C["Lớp 2: MediaPipe FaceMesh<br/>(Định vị, Chớp mắt, Lắc đầu 3D)"]
    C --> D["Thu chuỗi 10 frame liên tiếp<br/>(~20 FPS, ánh sáng tự nhiên)"]
    D --> E["Chụp 3 ảnh Edge Flash<br/>(Thường / Đỏ / Xanh)"]
    E --> F["POST /api/v1/verify-liveness"]
    F --> G["Lớp 3 & 4: Challenge Token<br/>+ Anti-Freeze + Flash Đỏ/Xanh"]
    G --> H["MiniVision TFLite<br/>(Ảnh tĩnh 2.7x)"]
    G --> I["BlazeFace + Video Deepfake ONNX<br/>(10 frame -> 6 cặp 6 kênh)"]
    H --> J["Kết hợp AND<br/>(Cả 2 model phải PASS)"]
    I --> J
    J --> K["MobileFaceNet TFLite<br/>(So khớp khuôn mặt 1:1)"]
    K --> L["Lưu SQLite attendance.db<br/>& Trả kết quả về Giao diện"]
```

### Các lớp bảo mật & Mô hình AI sử dụng

| Lớp / Mô hình | File model / Module | Nền tảng | Nhiệm vụ |
| :--- | :--- | :---: | :--- |
| **Stream Security** | `static/js/stream_security.js` | Web | Chặn camera ảo (OBS, SplitCam, DroidCam...), WebDriver/Bot, JS Hook. |
| **Liveness chủ động** | MediaPipe FaceMesh (`liveness.js`) | Web | Kiểm tra khoảng cách (`< 40 cm`), chớp mắt (EAR), lắc đầu 3D Parallax, chống đứng hình/cắt ghép. |
| **Challenge Token & Flash** | `main.py` | Backend | Token dùng 1 lần (chống Replay/Postman) + kiểm tra phản xạ phổ màu Đỏ/Xanh trên da. |
| **MiniVision Anti-Spoof** | `minivision_anti_spoof.tflite` | Web & Android | Phân loại ảnh tĩnh (Giấy/Ảnh in, Người thật, Màn hình) trên khung cắt `2.7×`. |
| **Video Deepfake AI (Mới)** | `deepfake_6ch.onnx` + `blaze_face_short_range.tflite` | Web Backend | MobileNetV3-Large **6 kênh** `[RGB(t), |RGB(t)-RGB(t-4)|]`, ghép 6 cặp từ 10 frame (ngưỡng `0.6479`) để phát hiện video AI / Deepfake. |
| **Face Recognition 1:1** | `mobile_face_net.tflite` | Web & Android | Trích xuất vector 192 chiều + Cosine Similarity (`> 0.65`) so khớp chính chủ và chống trùng mặt. |
| **Object Detection** | `efficientdet_lite0.tflite` | Android | Phát hiện thiết bị giơ trước camera (`cell phone`, `laptop`, `tv`, `book`). |

---

## 2. Cấu trúc thư mục dự án

```text
IrisSample-IriAegis-26T/
├── app/                                 # Ứng dụng Android (Java Native)
│   └── src/main/
│       ├── assets/                      # Model TFLite trên Android (MiniVision, MobileFaceNet, EfficientDet)
│       └── java/com/iritech/irissample/ # Activities & Helpers (LivenessLogic, AntiSpoofHelper, SpoofObjectDetectorHelper...)
├── liveness_backend/                    # Web Backend FastAPI & Giao diện Web App
│   ├── main.py                          # FastAPI Server, SQLite, API check-in kết hợp MiniVision + Video AI
│   ├── requirements.txt                 # Thư viện Python (FastAPI, OpenCV, ai-edge-litert, onnxruntime...)
│   ├── attendance.db                    # CSDL SQLite (students, admin, checkin_history, liveness_logs)
│   ├── core/
│   │   ├── tflite_models.py             # Wrapper MiniVision & MobileFaceNet (TFLite)
│   │   └── deepfake_model.py            # Wrapper BlazeFace TFLite + Video Deepfake 6ch (ONNX Runtime)
│   ├── models/                          # Trọng số model AI & file cấu hình
│   │   ├── minivision_anti_spoof.tflite
│   │   ├── mobile_face_net.tflite
│   │   ├── deepfake_6ch.onnx
│   │   ├── blaze_face_short_range.tflite
│   │   └── deploy_config.jsonc
│   ├── templates/
│   │   └── index.html                   # Giao diện Web điểm danh (Webcam, 4 bước, bảng lịch sử)
│   ├── static/
│   │   ├── css/style.css
│   │   └── js/
│   │       ├── liveness.js              # State machine Liveness + trích xuất 10 frame Video AI + gọi API
│   │       └── stream_security.js       # Bảo mật luồng webcam trình duyệt
│   └── uploads/                         # Ảnh đại diện mẫu (students/, admins/) và ảnh test (test/)
├── Logic_Object.md                      # Tài liệu logic Object Detection (Android)
└── object_detection.md                  # Hướng dẫn tích hợp Object Detection (Android)
```

---

## 3. Hướng dẫn cài đặt & khởi chạy (Web Backend)

### Yêu cầu môi trường
- **Python 3.10+** (khuyến nghị 3.10 – 3.12)
- Webcam thật (không dùng camera ảo) và trình duyệt Chrome / Edge.

### Bước 1: Cài đặt thư viện
```bash
cd liveness_backend
pip install -r requirements.txt
```

### Bước 2: Khởi chạy server FastAPI
```bash
python main.py
```
*(Hoặc: `uvicorn main:app --host 0.0.0.0 --port 8000 --reload`)*

Khi khởi động thành công, log sẽ hiển thị đã nạp đủ 4 model: **MiniVision**, **MobileFaceNet**, **BlazeFace** và **Video Deepfake ONNX**.

### Bước 3: Truy cập giao diện & tài liệu API
- **Giao diện Web App:** `http://127.0.0.1:8000`
- **Swagger UI (Test API):** `http://127.0.0.1:8000/docs`
- **Kiểm tra trạng thái model:** `http://127.0.0.1:8000/health`

---

## 4. Danh sách API chính

| Method | Endpoint | Mô tả |
| :---: | :--- | :--- |
| `GET` | `/` | Trang giao diện Web App điểm danh Liveness. |
| `GET` | `/health` | Kiểm tra trạng thái server, database và cả 4 model AI. |
| `GET` | `/api/v1/users` | Lấy danh sách sinh viên / admin và trạng thái ảnh mẫu. |
| `GET` | `/api/v1/attendance-logs` | Lấy lịch sử xác thực (gồm `real_score`, `video_fake_prob`, `shift_score`). |
| `GET` | `/api/v1/liveness/challenge` | Cấp `challenge_token` dùng 1 lần (hiệu lực 35 giây). |
| `POST` | `/api/v1/verify-liveness` | **API điểm danh chính:** nhận 3 ảnh Flash + chuỗi `video_frames` (10 ảnh), xử lý kết hợp **Flash + MiniVision + Video AI (AND) + MobileFaceNet**. |
| `POST` | `/api/v1/register-face` | Đăng ký ảnh khuôn mặt từ webcam (có kiểm tra chính chủ & chống trùng mặt). |
| `POST` | `/api/v1/upload-student-photo` | Tải ảnh khuôn mặt từ máy tính để đăng ký. |
| `POST` | `/api/v1/ai/anti-spoof` | Test độc lập model MiniVision (1 ảnh). |
| `POST` | `/api/v1/ai/video-deepfake` | Test độc lập model Video Deepfake ONNX + BlazeFace (nhận 2–10 ảnh `frames`). |
| `POST` | `/api/v1/ai/face-match` | Test độc lập so khớp 2 ảnh khuôn mặt bằng MobileFaceNet. |
| `POST` | `/api/v1/ai/check-duplicate` | Kiểm tra trùng khuôn mặt trong hệ thống. |

---

## 5. Hướng dẫn kiểm thử nhanh

### 5.1. Kiểm thử trên Web App (`http://127.0.0.1:8000`)
1. Chọn một đối tượng ở danh sách bên phải. Nếu báo **Chưa có ảnh**, bấm **Chụp Đăng ký** trước.
2. Bấm **Check-in Liveness** và làm theo hướng dẫn: nhìn thẳng → chớp mắt → quay trái/phải → nhìn thẳng.
3. Ô **Bước 4** sẽ tự động thu 10 frame AI (~0.45 giây), nháy viền Đỏ/Xanh, gửi lên FastAPI và trả kết quả `MV: <real_score> | Fake: <fake_prob>` cùng bản ghi mới trong bảng lịch sử (`MV / Fake / Shift`).

### 5.2. Kiểm thử trên Swagger UI (`http://127.0.0.1:8000/docs`)
- Gọi **`GET /health`** để xác nhận cả 4 cờ `*_loaded` đều bằng `true`.
- Gọi **`POST /api/v1/ai/video-deepfake`**, thêm 10 ảnh khuôn mặt vào `frames` (có thể dùng `liveness_backend/uploads/test/img.png`), bỏ trống `bbox_*` và bấm **Execute** để xem `fake_prob`, `is_real`, `num_pairs` và `inference_ms`.

---

## 6. Hiệu năng đo thực tế trên CPU (50 lần / API)

Đo tự động không cần GPU (ONNX Runtime CPU + LiteRT CPU, tỷ lệ thành công 100%):

| API | Trước tích hợp (AVG) | Sau tích hợp (AVG) | P50 | P95 |
| :--- | :---: | :---: | :---: | :---: |
| `GET /health` | 1.63 ms | 1.77 ms | 1.69 ms | 2.15 ms |
| `POST /api/v1/ai/anti-spoof` *(MiniVision)* | 16.18 ms | 15.24 ms | 14.53 ms | 18.34 ms |
| `POST /api/v1/ai/video-deepfake` *(10 frame mới)* | — | **96.90 ms** | **91.20 ms** | **134.81 ms** |
| `POST /api/v1/ai/face-match` | 42.32 ms | 37.05 ms | 36.83 ms | 39.60 ms |
| `POST /api/v1/ai/check-duplicate` | 19.90 ms | 20.03 ms | 19.77 ms | 21.60 ms |

---

## 7. Tài liệu kỹ thuật liên quan

- [Hướng dẫn kiểm thử Swagger](liveness_backend/SWAGGER_TEST_GUIDE.md)
- [Công nghệ & Thuật toán Liveness](liveness_backend/TECHNICAL_STACK_AND_METHODS.md)
- [Chống giả lập luồng Camera trên Web](liveness_backend/Web_Stream.md)
- [Logic & Tích hợp Object Detection trên Android](Logic_Object.md)
