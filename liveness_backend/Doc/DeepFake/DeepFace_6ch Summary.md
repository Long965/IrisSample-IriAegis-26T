# TÀI LIỆU KỸ THUẬT: TỔNG QUAN MODEL `deepfake_6ch.onnx` & HƯỚNG DẪN TÍCH HỢP

Giới thiệu tổng quan về mô hình AI phát hiện **Deepfake Realtime 6 kênh (`deepfake_6ch.onnx`)**, nguyên lý hoạt động và hướng dẫn từng bước tích hợp vào hệ thống điểm danh Liveness Detection (Web JavaScript + FastAPI Python).

---

## 1. Tổng quan 

Trong hệ thống chống giả mạo khuôn mặt (Face Anti-Spoofing), các lớp bảo vệ truyền thống như **Edge Flash (nháy viền Đỏ/Xanh)** và **MiniVision TFLite** rất hiệu quả với ảnh in hoặc video phát qua màn hình điện thoại. Tuy nhiên, các công cụ **Deepfake Realtime** (như *DeepFaceLive* kết hợp *Color Transfer* và làm mịn biên) có thể:
* Giữ nguyên ánh sáng phản chiếu từ màn hình lên khuôn mặt thật.
* Tạo ra từng khung hình tĩnh rất sắc nét, dễ vượt qua mô hình phân loại ảnh tĩnh 3 kênh RGB.

Để khắc phục lỗ hổng này, hệ thống bổ sung thêm lớp AI chuyên biệt **`deepfake_6ch.onnx`** chạy **song song** với MiniVision ngay trên CPU.

### Thông số kỹ thuật của model (theo `models/deploy_config.json`)

| Thuộc tính | Giá trị |
| :--- | :--- |
| **Phiên bản** | `v3_multidomain_6ch` |
| **Kiến trúc (Backbone)** | `mobilenetv3_large_100` (điều chỉnh lớp Conv đầu nhận 6 kênh) |
| **Tập dữ liệu huấn luyện** | `celeb_df`, `ff_c23`, `rtfs10k`, `custom_custom_ai_videos` |
| **Định dạng & Dung lượng** | ONNX (`deepfake_6ch.onnx`) — **16.04 MB** |
| **Input Tensor** | `input_6ch` — shape `[1, 6, 224, 224]` (`float32`, layout `NCHW`) |
| **Output Tensor** | `fake_prob` — xác suất Deepfake trong khoảng $[0.0, 1.0]$ |
| **Tốc độ suy luận (CPU)** | $\approx 4.03\text{ ms}$ / cặp frame |
| **Ngưỡng quyết định** | `threshold = 0.6353` (Deepfake) \| `suspicious_threshold = 0.4574` (Nghi ngờ) |
| **Phương pháp gộp điểm** | `hybrid_topk_mean` (`topk_ratio = 0.4`, `topk_weight = 0.6`) |
| **Độ chính xác tập test** | ROC-AUC: **0.9612** (RTFS10K: **0.987**, Celeb-DF: **0.963**, FF++ C23: **0.9041**) \| F1: **0.9278** |

---

## 2. Nguyên lý hoạt động: Đầu vào 6 kênh (`[1, 6, 224, 224]`)

Điểm yếu lớn nhất của Deepfake Realtime là thuật toán **ghép mặt độc lập từng frame (frame-by-frame)** theo landmark 2D. Khi người dùng cử động (chớp mắt, xoay/lắc đầu), khuôn mặt ghép sẽ xuất hiện hiện tượng **nhấp nháy kết cấu (temporal flickering)**, **trễ bám viền mask** ở vùng hàm/cằm/tóc và biến dạng cục bộ quanh mắt.

Model `deepfake_6ch.onnx` khai thác trực tiếp điểm yếu này bằng kỹ thuật **kết hợp không gian – thời gian ngay tại đầu vào (Spatio-Temporal Early Fusion)**:

1. **3 kênh không gian (Spatial):** $R(t), G(t), B(t)$
   * Cung cấp cấu trúc giải phẫu khuôn mặt hiện tại (mắt, mũi, miệng, viền hàm, nền) và các dấu vết giả tĩnh trên ảnh.
   * Chuẩn hóa theo ImageNet: `mean = [0.485, 0.456, 0.406]`, `std = [0.229, 0.224, 0.225]`.
2. **3 kênh thời gian (Temporal Motion Difference):** $|R(t) - R(t-k)|, |G(t) - G(t-k)|, |B(t) - B(t-k)|$
   * Triệt tiêu phần nền tĩnh và màu da gốc, chỉ làm nổi bật sự thay đổi pixel giữa 2 thời điểm cách nhau một khoảng $k$ ($\approx 150\text{ ms}$).
   * Chuẩn hóa riêng bằng `mean = [0.0, 0.0, 0.0]`, `std = [0.25, 0.25, 0.25]` để khuếch đại biên độ sai khác chuyển động.
3. **Lợi ích khi ghép 6 kênh trên MobileNetV3-Large:**
   * Giữ tốc độ siêu nhẹ trên CPU ($\approx 4\text{ ms}$/cặp), không cần dùng 3D CNN hay Optical Flow nặng nề.
   * Lớp tích chập đầu tiên nhìn thấy đồng thời *vị trí bộ phận mặt* (từ RGB) và *nhiễu chuyển động tại đúng vị trí đó* (từ Diff).
4. **Cắt khuôn mặt mở rộng (`bbox_expand_ratio = 0.25`) & Gộp điểm `hybrid_topk_mean`:**
   * Nới rộng khung mặt thêm 25% mỗi phía để không cắt mất vùng viền ghép mặt (cằm, tai, cổ, tóc).
   * Chấm điểm từng cặp frame liên tiếp trong chuỗi tối đa 12 frame, sau đó gộp điểm bằng 60% trung bình top 40% cặp cao nhất + 40% trung bình toàn chuỗi để bắt trọn khoảnh khắc lộ Deepfake khi lắc đầu/chớp mắt.

---

## 3. Cấu trúc thư mục tích hợp

```text
liveness_backend/
├── core/
│   ├── deepfake_onnx.py           # [MỚI] Helper nạp & suy luận model deepfake_6ch.onnx
│   └── tflite_models.py           # Các model TFLite hiện có (MiniVision, MobileFaceNet, EfficientDet)
├── models/
│   ├── deepfake_6ch.onnx          # [MỚI] Trọng số model ONNX 6 kênh
│   ├── deploy_config.json         # [MỚI] File cấu hình chuẩn hóa, ngưỡng & gộp điểm
│   ├── minivision_anti_spoof.tflite
│   ├── mobile_face_net.tflite
│   └── efficientdet_lite0.tflite
├── static/
│   └── js/
│       └── liveness.js            # [SỬA] Thu thập 12 frame lúc chuyển động & gửi lên backend
└── main.py                        # [SỬA] Nạp model, chạy song song trong verify-liveness & mở API test riêng
```

---

## 4. Hướng dẫn tích hợp từng bước

### Bước 1: Cài đặt thư viện ONNX Runtime & chuẩn bị file model
1. Cài đặt `onnxruntime` trong môi trường Python của backend:
   ```powershell
   pip install onnxruntime
   ```
2. Đặt đủ 2 file vào thư mục `liveness_backend/models/`:
   * `deepfake_6ch.onnx`
   * `deploy_config.json`

### Bước 2: Tạo module `core/deepfake_onnx.py`
Tạo file `liveness_backend/core/deepfake_onnx.py` chứa:
* Dataclass `DeepfakeResult` lưu kết quả (`is_fake`, `is_suspicious`, `fake_score`, `pair_scores`, `threshold`).
* Lớp `DeepfakeOnnxHelper` tự động đọc `deploy_config.json`, nạp `ort.InferenceSession` (CPU, 2 threads, có `threading.Lock()`), cung cấp hàm chính `evaluate_sequence(frames_bgr, bbox, pair_gap=1)`.

### Bước 3: Tích hợp vào Backend (`main.py`)
1. **Import & khởi tạo model:**
   ```python
   import asyncio
   from core.deepfake_onnx import DeepfakeOnnxHelper

   DEEPFAKE_MODEL_PATH = os.path.join(BASE_DIR, "models", "deepfake_6ch.onnx")
   DEEPFAKE_CONFIG_PATH = os.path.join(BASE_DIR, "models", "deploy_config.json")
   deepfake_detector = DeepfakeOnnxHelper(DEEPFAKE_MODEL_PATH, DEEPFAKE_CONFIG_PATH)
   ```
2. **Bổ sung trạng thái vào `GET /health`:**
   ```python
   "deepfake_detector_loaded": deepfake_detector.is_model_loaded
   ```
3. **Chạy song song trong `POST /api/v1/verify-liveness`:**
   * Thêm tham số nhận chuỗi ảnh từ Frontend: `deepfake_frames: list[UploadFile] | None = File(None)`.
   * Giải mã danh sách `seq_frames` (nếu thiếu `< 2` ảnh thì fallback sang `[img_base, img_red, img_blue]`).
   * Dùng `asyncio.gather` + `asyncio.to_thread` để chạy đồng thời MiniVision và Deepfake 6ch nhằm không làm tăng độ trễ:
     ```python
     anti_spoof_res, deepfake_res = await asyncio.gather(
         asyncio.to_thread(anti_spoof_helper.classify_face, expanded_crop),
         asyncio.to_thread(
             deepfake_detector.evaluate_sequence,
             seq_frames,
             (bbox_x, bbox_y, bbox_w, bbox_h),
             1
         )
     )
     ```
   * Trả thêm `"deepfake_score": round(deepfake_res.fake_score, 4)` trong `metrics`.
   * **Bật/Tắt chế độ chặn:** Khối `if deepfake_res.is_fake:` có thể giữ comment khi mới đo điểm hiệu chỉnh, và **bỏ comment** khi muốn hệ thống từ chối xác thực (`FAILED`) nếu phát hiện Deepfake.
4. **Mở endpoint test độc lập `POST /api/v1/ai/detect-deepfake`:**
   * Cho phép upload trực tiếp $\ge 2$ ảnh qua Swagger (`/docs`) để kiểm tra riêng model ONNX.

### Bước 4: Tích hợp thu thập chuỗi frame trên Frontend (`static/js/liveness.js`)
1. Khai báo bộ đệm trượt: `deepfakeFrames = []`, `DEEPFAKE_CAPTURE_INTERVAL_MS = 150`, `MAX_DEEPFAKE_FRAMES = 12`.
2. Thêm hàm `scheduleDeepfakeFrameCapture()` và gọi trong `onFaceMeshResults(results)` để tự động chụp webcam mỗi `150ms` trong 2 pha `BLINK_REQUESTED` và `HEAD_SHAKE_REQUESTED`.
3. Trong `triggerEdgeFlashChallenge()`: đính kèm toàn bộ `deepfakeFrames` vào `FormData` dưới tên field `deepfake_frames` và hiển thị điểm `DF: ${data.metrics.deepfake_score}` ở Bước 4.
4. Trong `resetLivenessState()`: xóa sạch mảng `deepfakeFrames` và reset cờ chụp khi bắt đầu phiên mới.

### Bước 5: Xác nhận tích hợp thành công
Khởi động server bằng `python main.py` và kiểm tra:
1. **Terminal in ra log:**
   ```text
   Deepfake 6ch ONNX sẵn sàng! Input=input_6ch (224x224), Threshold=0.6353
   ```
2. **Gọi `GET /health` trả về:**
   ```json
   "deepfake_detector_loaded": true
   ```
3. **Bấm `Ctrl + F5`** trên trình duyệt để nạp bản `liveness.js` mới nhất.

*(Xem chi tiết logic từng hàm và vị trí thêm/sửa/xóa code tại tài liệu **`Logic_Deepfake_6ch.md`**.)*
