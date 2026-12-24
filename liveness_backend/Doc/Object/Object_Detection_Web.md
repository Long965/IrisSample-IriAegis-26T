# TÀI LIỆU KỸ THUẬT: PHÁT HIỆN VẬT THỂ GIAN LẬN (SCREEN & BEZEL DETECTION) TRÊN WEB & PYTHON

Tài liệu này trình bày kiến trúc, luồng xử lý và hướng dẫn tích hợp tính năng **Phát hiện thiết bị điện tử / vật thể lạ trước Camera** (`cell phone`, `laptop`, `tv`, `book`) vào hệ thống Liveness Detection trên nền tảng **Web (JavaScript)** và **Backend Python (FastAPI)**.

---

## 1. Mục tiêu & Kiến trúc triển khai
Để đồng bộ $1:1$ với kiến trúc Android mà không phụ thuộc vào phần cứng trình duyệt của người dùng, hệ thống Web chạy model **`efficientdet_lite0.tflite`** trực tiếp phía **Backend Python (FastAPI)** thông qua 2 lớp chặn:

1. **Quét song song theo thời gian thực ($\approx 2\text{ FPS}$):** Frontend (`static/js/liveness.js`) định kỳ gửi khung hình webcam lên endpoint `POST /api/v1/ai/detect-spoof-object` mỗi $500\text{ ms}$ trong suốt quá trình xác thực. Nếu phát hiện thiết bị gian lận, giao diện lập tức khóa phiên, chuyển viền khung mặt sang màu Đỏ và ghi log `FAILED`.
2. **Chốt chặn cuối cùng tại Server:** Trong endpoint `POST /api/v1/verify-liveness`, trước khi chấm điểm Edge Flash và MiniVision AI, server chạy thêm một lượt kiểm tra `spoof_object_detector.detect_spoof_object(img_base)` để chống trường hợp client bị can thiệp hoặc bỏ qua bước quét định kỳ.

---

## 2. Cấu trúc thư mục chuẩn
Đảm bảo file model `efficientdet_lite0.tflite` nằm trong thư mục `models/` cùng với các model TFLite khác:

```text
liveness_backend/
├── core/
│   └── tflite_models.py        # Chứa AntiSpoofHelper, FaceMatchHelper, SpoofObjectDetectorHelper
├── models/
│   ├── efficientdet_lite0.tflite
│   ├── minivision_anti_spoof.tflite
│   └── mobile_face_net.tflite
├── static/
│   └── js/
│       ├── liveness.js         # Gọi API quét vật thể ~2 FPS song song với FaceMesh
│       └── stream_security.js
├── templates/
│   └── index.html
└── main.py                     # Khởi tạo model, mở API /api/v1/ai/detect-spoof-object & chốt chặn verify-liveness
```

---

## 3. Hướng dẫn tích hợp từng bước

### Bước 1: Chuẩn bị môi trường Python
* Sử dụng **OpenCV 4.x** (`opencv-python<5`) để đảm bảo tương thích đầy đủ với `cv2.CascadeClassifier` và các hàm xử lý ảnh trong `main.py`:
```powershell
pip install --no-cache-dir "opencv-python<5"
```
* Đảm bảo có sẵn một trong các runtime TFLite: `ai-edge-litert`, `tflite-runtime`, hoặc `tensorflow`.

### Bước 2: Bổ sung `SpoofObjectDetectorHelper` vào `core/tflite_models.py`
Thêm 2 lớp `SpoofObjectResult` và `SpoofObjectDetectorHelper` ở **cấp ngoài cùng (top-level, sát lề trái)** ở cuối file `core/tflite_models.py` để `main.py` có thể import trực tiếp.

### Bước 3: Cập nhật `main.py`
1. **Import và khởi tạo model:**
   ```python
   from core.tflite_models import AntiSpoofHelper, FaceMatchHelper, SpoofObjectDetectorHelper

   OBJECT_DETECTOR_MODEL_PATH = os.path.join(BASE_DIR, "models", "efficientdet_lite0.tflite")
   spoof_object_detector = SpoofObjectDetectorHelper(OBJECT_DETECTOR_MODEL_PATH)
   ```
2. **Mở API quét định kỳ cho Frontend:**
   * Endpoint: `POST /api/v1/ai/detect-spoof-object`
   * Nhận file ảnh `image` (`UploadFile`), giải mã sang ảnh BGR và trả về JSON `{ "success": True, "result": { "detected": bool, "label": str, "score": float } }`.
3. **Thêm chốt chặn trong `POST /api/v1/verify-liveness`:**
   * Chạy `spoof_object_detector.detect_spoof_object(img_base)` ngay sau khi giải mã ảnh `baseline`. Nếu `detected == True`, lập tức lưu log `FAILED` và từ chối xác thực.

### Bước 4: Tích hợp quét song song trong `static/js/liveness.js`
1. Khai báo biến điều tiết tần suất (`OBJECT_DETECT_INTERVAL_MS = 500`, cờ `isDetectingObject` để tránh gửi chồng request).
2. Viết hàm bất đồng bộ `scheduleWebObjectDetection()`:
   * Chỉ chạy khi phiên Check-in đang hoạt động (`WAITING_FOR_FACE`, `BLINK_REQUESTED`, `HEAD_SHAKE_REQUESTED`).
   * Chụp khung hình hiện tại từ webcam bằng `captureWebcamBlob()`, gửi `FormData` lên `/api/v1/ai/detect-spoof-object`.
   * Khi `data.result.detected === true`, lập tức gọi `failLiveness(...)` để khóa giao diện và ghi log lỗi lên server.
3. Gọi `scheduleWebObjectDetection()` ở đầu hàm `onFaceMeshResults(results)`.

---

## 4. Kịch bản kiểm thử thực tế (QA Checklist)
Khởi động server bằng `python main.py`, kiểm tra log nạp model:
```text
EfficientDet-Lite0 sẵn sàng=True! Input=320x320, Quantized=True, Anchors=19206, Classes=90
```

| Kịch bản test | Thao tác thực hiện | Kết quả kỳ vọng |
| :--- | :--- | :--- |
| **Test 1: Swagger API** | Gửi ảnh chứa điện thoại/laptop vào `POST /api/v1/ai/detect-spoof-object` tại `/docs` | Trả về `detected: true`, đúng `label` (`cell phone`/`laptop`) và `score` |
| **Test 2: Giơ điện thoại trên Web** | Nhấn **Check-in Liveness**, giơ điện thoại phát video trước webcam | Terminal log `POST /api/v1/ai/detect-spoof-object 200 OK` và `[SpoofObj] best=cell phone...`; Web đổi viền Đỏ, báo lỗi và lưu log `FAILED` |
| **Test 3: Giơ Laptop / Sách báo** | Đưa màn hình thiết bị khác hoặc ảnh in khổ lớn trước webcam | Phát hiện `laptop` / `tv` / `book`, lập tức khóa luồng Check-in |
| **Test 4: Người thật điểm danh** | Người thật ngồi bình thường trước webcam, thực hiện đủ 3 bước Liveness | Không bị báo nhầm, hoàn thành xác thực thành công (`PASSED`) |