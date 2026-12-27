<div align="center">

# 🛡️ IriAegis — Multilayer Liveness Detection & Face Recognition

**Hệ thống xác thực khuôn mặt & chống giả mạo đa tầng (Android Native + FastAPI Backend)**

[![Platform](https://img.shields.io/badge/Platform-Android%20%7C%20Web%20API-4f46e5?style=for-the-badge&logo=android&logoColor=white)](https://github.com/Long965/IrisSample-IriAegis-26T)
[![Python](https://img.shields.io/badge/Python-3.10%2B-0284c7?style=for-the-badge&logo=python&logoColor=white)](https://www.python.org/)
[![FastAPI](https://img.shields.io/badge/FastAPI-0.115.6-059669?style=for-the-badge&logo=fastapi&logoColor=white)](https://fastapi.tiangolo.com/)
[![TensorFlow Lite](https://img.shields.io/badge/TFLite-MiniVision%20%2B%20MobileFaceNet-ea580c?style=for-the-badge&logo=tensorflow&logoColor=white)](https://www.tensorflow.org/lite)
[![ONNX Runtime](https://img.shields.io/badge/ONNX-Deepfake%206ch%20(MobileNetV3)-db2777?style=for-the-badge&logo=onnx&logoColor=white)](https://onnxruntime.ai/)
[![Status](https://img.shields.io/badge/Status-Active-16a34a?style=for-the-badge)]()

*Phát triển bởi **Nhóm 4** — Đồ án Hệ thống Điểm danh Thông minh IriAegis*

</div>

---

## 📌 Tổng quan dự án

**IriAegis Liveness Detection** là module lõi đảm nhiệm việc xác thực người thật (**Active + Passive Liveness Detection**) và so khớp danh tính khuôn mặt (**1:1 Face Verification**), giúp ngăn chặn các hành vi gian lận điểm danh bằng ảnh in, ảnh hiển thị trên màn hình hoặc video phát lại.

Dự án bao gồm **2 thành phần đồng bộ 1:1**:
1. **Android Native Module:** Tích hợp trực tiếp vào ứng dụng điểm danh (`FaceCaptureActivity`, `LivenessLogic`, `AntiSpoofHelper`).
2. **FastAPI Liveness Backend (`liveness_backend/`):** Cung cấp các API AI độc lập cho Web App (Nhóm 5) & Server trung tâm (Nhóm 1), kèm giao diện Web Demo để kiểm thử trực quan.

---

## 🏗️ Kiến trúc bảo mật 4 tầng (Multilayer Anti-Spoofing)

```text
┌─────────────────────────────────────────────────────────────────────────┐
│                    LUỒNG XÁC THỰC LIVENESS ĐA TẦNG                      │
├─────────────────────────────────────────────────────────────────────────┤
│  Bước 1: Định vị khung mặt (Face Contour / Oval) & Khoảng cách <= 30cm  │
│     ▼                                                                   │
│  Bước 2: Chớp mắt tự nhiên (ML Kit Probability / MediaPipe EAR)         │
│     ▼                                                                   │
│  Bước 3: Quay đầu Trái/Phải + Kiểm tra Thị sai 3D Mũi-Mắt (3D Parallax) │
│     ▼                                                                   │
│  Bước 4: Phản xạ ánh sáng viền 12 màu ngẫu nhiên (Edge Flash)           │
│          + Chạy SONG SONG MiniVision (TFLite) & Deepfake 6ch (ONNX)     │
│          + MobileFaceNet 1:1 Face Matching (CLAHE Lighting Norm)        │
├─────────────────────────────────────────────────────────────────────────┤
│  🔒 Chạy song song: Chống đứng hình (Freeze Frame) | Chống cắt ghép     │
│                     (Splice/Cut Detection) | Timeout 25 giây            │
└─────────────────────────────────────────────────────────────────────────┘
```

---

## 📂 Cấu trúc thư mục

```text
IrisSample-IriAegis-26T/
├── app/                                      # Android App Module
│   └── src/
│       ├── main/
│       │   ├── assets/
│       │   │   ├── minivision_anti_spoof.tflite
│       │   │   └── mobile_face_net.tflite
│       │   ├── java/com/iritech/irissample/
│       │   │   ├── FaceCaptureActivity.java  # Camera, FaceOverlayView, Edge Flash
│       │   │   ├── LivenessLogic.java        # State Machine 4 tầng + 3D Parallax
│       │   │   ├── AntiSpoofHelper.java      # MiniVision TFLite Wrapper (CPU 4 threads)
│       │   │   └── FaceMatchHelper.java      # MobileFaceNet Cosine Similarity
│       │   └── res/layout/
│       │       └── activity_face_capture.xml
│       └── test/java/com/iritech/irissample/
│           └── LivenessLogicTest.java        # Unit Test (JUnit 4)
│
├── liveness_backend/                         # FastAPI Backend & Web Demo
│   ├── core/
│   │   ├── tflite_models.py                  # Port 1:1 AntiSpoofHelper, FaceMatchHelper, EfficientDet
│   │   └── deepfake_onnx.py                  # Deepfake 6ch ONNX (RGB + |ΔRGB|, hybrid_topk_mean)
│   ├── models/                               # Chứa model .tflite, deepfake_6ch.onnx & deploy_config.json
│   ├── Doc/DeepFake/DeepFake_v1.md           # Tài liệu luồng Deepfake, benchmark & hướng dẫn chạy
│   ├── static/js/liveness.js                 # MediaPipe FaceMesh + thu 12 frame Deepfake (150ms/frame)
│   ├── templates/index.html                  # Giao diện Web Demo kiểm thử (hiển thị Real / DF / Shift)
│   ├── benchmark_deepfake.py                 # Script đo so sánh thời gian Trước vs Sau tích hợp
│   ├── main.py                               # FastAPI Server & REST APIs (chạy song song asyncio.gather)
│   └── requirements.txt                      # Phiên bản thư viện cố định (bao gồm onnxruntime)
│
├── .gitignore
└── README.md
```

---

## ⚙️ Cài đặt & Chạy thử

### 1. Chạy FastAPI Backend (`liveness_backend`)

> **Yêu cầu:** Python 3.10+ (khuyến nghị cài đúng phiên bản cố định trong `requirements.txt` để tránh xung đột OpenCV 5.0 và Starlette 1.x).

```bash
# 1. Di chuyển vào thư mục backend
cd liveness_backend

# 2. Tạo và kích hoạt môi trường ảo (khuyến nghị)
python -m venv venv
# Windows:
venv\Scripts\activate
# Linux / macOS:
source venv/bin/activate

# 3. Cài đặt thư viện
pip install -r requirements.txt

# 4. Khởi chạy server
uvicorn main:app --host 0.0.0.0 --port 8000 --reload
```

Sau khi chạy thành công:
* **Web Demo:** `http://127.0.0.1:8000/`
* **Swagger UI (API Docs):** `http://127.0.0.1:8000/docs`
* **Health Check:** `http://127.0.0.1:8000/health`

*(Lưu ý: File cơ sở dữ liệu `attendance.db` sẽ tự động được khởi tạo khi chạy server lần đầu và không được đẩy lên Git để đảm bảo bảo mật).*

---

### 2. Tích hợp & Build Android Module

1. Mở project bằng **Android Studio**.
2. Đảm bảo 2 file model `minivision_anti_spoof.tflite` và `mobile_face_net.tflite` nằm trong thư mục `app/src/main/assets/`.
3. Nếu sử dụng tính năng gửi email Brevo, thêm khóa vào file `local.properties`:
   ```properties
   BREVO_SMTP_KEY=your_brevo_smtp_key_here
   ```
4. Chạy Unit Test (`LivenessLogicTest.java`) hoặc build trực tiếp lên thiết bị Android thật (`minSdkVersion 19`, `compileSdkVersion 29`).

---

## 🔌 Danh sách REST API (`liveness_backend`)

| Nhóm | Method | Endpoint | Mô tả |
| :--- | :---: | :--- | :--- |
| **Hệ thống** | `GET` | `/health` | Kiểm tra trạng thái server, DB và 2 model AI |
| **AI Độc lập** | `POST` | `/api/v1/ai/detect-deepfake` | Kiểm tra Deepfake 6ch ONNX (hỗ trợ chuỗi $\ge 2$ ảnh hoặc upload trực tiếp 1 file video `.mp4`) |
| **AI Độc lập** | `POST` | `/api/v1/ai/anti-spoof` | **(API chính tích hợp Web)** Chấm người thật / giả mạo bằng MiniVision (hỗ trợ tự crop 2.7x theo `bbox`) |
| **AI Độc lập** | `POST` | `/api/v1/ai/face-match` | So khớp 2 ảnh khuôn mặt bằng MobileFaceNet + CLAHE |
| **AI Độc lập** | `POST` | `/api/v1/ai/check-duplicate` | Kiểm tra ảnh khuôn mặt có bị trùng với tài khoản khác không |
| **Trọn gói** | `POST` | `/api/v1/verify-liveness` | Điểm danh trọn gói 3 ảnh (Baseline, Red, Blue): Flash + MiniVision + MobileFaceNet |
| **Đăng ký** | `POST` | `/api/v1/register-face` | Đăng ký ảnh mẫu chụp từ camera (kiểm tra ánh sáng, chính chủ & trùng mặt) |
| **Đăng ký** | `POST` | `/api/v1/upload-student-photo` | Tải ảnh mẫu có sẵn từ máy tính lên hệ thống |
| **Dữ liệu** | `GET` | `/api/v1/users` | Lấy danh sách sinh viên / admin & trạng thái ảnh mẫu |
| **Dữ liệu** | `GET` | `/api/v1/attendance-logs` | Lấy lịch sử xác thực Liveness gần nhất |

---

## 📊 Thông số kỹ thuật & Ngưỡng cấu hình

| Thành phần | Android Native | Web / FastAPI Backend |
| :--- | :--- | :--- |
| **Camera / Landmarks** | `android.hardware.Camera` + ML Kit Face Detection | MediaPipe FaceMesh (`refineLandmarks: true`) |
| **Chớp mắt** | ML Kit Eye Prob (`<= 0.15` nhắm / `>= 0.75` mở) | EAR (`<= 0.16` nhắm / `>= 0.22` mở) |
| **Lắc đầu & 3D** | Yaw `±11.5°`, Eye Var `>= 0.015`, Nose Parallax `>= 0.05` | Yaw `±11.5°`, Eye Var `>= 0.015`, Nose Parallax `>= 0.05` |
| **Flash Challenge** | `redBlueShift >= 0.008`, AE/AWB Lock, Max Brightness | `redBlueShift >= 0.008`, Edge Flash (không che mặt) |
| **Anti-Spoofing** | MiniVision TFLite (`REAL_THRESHOLD = 0.50`, Crop 2.7x) | MiniVision TFLite (`REAL_THRESHOLD = 0.35`, Crop 2.7x) |
| **Face Matching** | MobileFaceNet (`Cosine Similarity > 0.75`) | MobileFaceNet + CLAHE (`Cosine Similarity > 0.72`) |
| **Deepfake Realtime** | — | Deepfake 6ch ONNX (`threshold = 0.6353`, 12 frame / 150ms, `hybrid_topk_mean`) |

---

## ⚡ Benchmark Thời gian Xử lý (Trước vs Sau tích hợp Deepfake 6ch)

Đo thực tế trên CPU bằng `python benchmark_deepfake.py --runs 20 --frames 12` (12 frame = 11 cặp):

| Kịch bản | Mean (ms) | Median (ms) | P95 (ms) |
| :--- | ---: | ---: | ---: |
| **Trước tích hợp** (chỉ MiniVision TFLite) | 8.73 | 8.81 | 10.45 |
| Chỉ Deepfake 6ch ONNX (12 frame = 11 cặp) | 221.51 | 204.51 | 291.27 |
| Sau tích hợp — Tuần tự (MiniVision + Deepfake) | 223.15 | 218.34 | 263.81 |
| **Sau tích hợp — Song song (`asyncio.gather`)** | **230.19** | **205.75** | **353.03** |

> Chi tiết luồng xử lý, danh sách cập nhật và hướng dẫn test Swagger xem tại [`liveness_backend/Doc/DeepFake/DeepFake_v1.md`](liveness_backend/Doc/DeepFake/DeepFake_v1.md).


<div align="center">
  <sub>© 2026 IriAegis Project — Nhóm 4</sub>
</div>
