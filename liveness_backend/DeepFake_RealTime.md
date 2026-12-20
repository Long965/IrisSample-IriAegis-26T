# TÀI LIỆU KỸ THUẬT: TÍCH HỢP PHÁT HIỆN DEEPFAKE REALTIME (ONNX 6-CHANNEL) & GHI CHÚ THÔNG SỐ TEST

Tài liệu này tổng hợp toàn bộ các thành phần mới được bổ sung, các vị trí đã chỉnh sửa trong mã nguồn Web/FastAPI để chạy song song model **`deepfake_6ch.onnx`** cùng với **MiniVision Anti-Spoofing**, đồng thời liệt kê danh sách các thông số đang thay đổi tạm thời phục vụ quá trình kiểm thử.

---

## 1. Tổng quan & Cơ chế hoạt động

Các công cụ Deepfake Realtime (như DeepFaceLive kết hợp *Color Transfer*) có thể vượt qua lớp kiểm tra **Edge Flash** và **MiniVision TFLite** (vốn tối ưu cho ảnh in/màn hình điện thoại). Để khắc phục, hệ thống bổ sung thêm lớp AI chuyên biệt **`deepfake_6ch.onnx`**:

* **Kiến trúc:** `mobilenetv3_large_100` (dung lượng $16.04\text{ MB}$, tốc độ suy luận CPU $\approx 4.03\text{ ms}$/cặp frame).
* **Đầu vào 6 kênh (`input_6ch`, kích thước `[1, 6, 224, 224]`):**
  * 3 kênh màu hiện tại: $R(t), G(t), B(t)$.
  * 3 kênh sai khác chuyển động theo thời gian: $|R(t) - R(t-k)|, |G(t) - G(t-k)|, |B(t) - B(t-k)|$.
* **Nguyên lý phát hiện:** Khi người dùng thực hiện chớp mắt và lắc đầu, khuôn mặt ghép Deepfake Realtime sẽ tạo ra nhiễu biên, rung viền mask và lệch kết cấu giữa các khung hình liên tiếp. Chuỗi frame được thu thập trong lúc chuyển động, đưa qua ONNX và tổng hợp điểm bằng phương pháp **`hybrid_topk_mean`**.
* **Chạy song song:** Trong endpoint `POST /api/v1/verify-liveness`, Backend sử dụng `asyncio.gather` kết hợp `asyncio.to_thread` để chạy đồng thời **MiniVision (TFLite)** và **Deepfake 6ch (ONNX)**, giúp không làm tăng độ trễ phản hồi.

---

## 2. Những file mới & Các vị trí đã thay đổi trong mã nguồn

### 2.1. Các file được thêm mới
1. **`liveness_backend/models/deepfake_6ch.onnx`**: File trọng số model ONNX.
2. **`liveness_backend/models/deploy_config.json`**: File cấu hình chuẩn hóa (`mean_6ch`, `std_6ch`, `bbox_expand_ratio = 0.25`, `threshold = 0.6353`, `suspicious_threshold = 0.4574`, `hybrid_topk_mean`).
3. **`liveness_backend/core/deepfake_onnx.py`**:
   * Định nghĩa dataclass `DeepfakeResult` và lớp `DeepfakeOnnxHelper`.
   * Tự động đọc cấu hình từ `deploy_config.json` và nạp `onnxruntime.InferenceSession` (hỗ trợ đa luồng an toàn bằng `threading.Lock()`).
   * Hàm `_crop_and_preprocess`: Crop vùng mặt theo `bbox_expand_ratio = 0.25`, resize về $224 \times 224$, chuẩn hóa RGB $[0, 1]$.
   * Hàm `evaluate_sequence`: Ghép cặp frame (`pair_gap = 1` với tốc độ lấy mẫu $150\text{ ms}$/frame trên Web), tính `fake_prob` từng cặp và gom điểm theo công thức `hybrid_topk_mean`.

### 2.2. Các thay đổi trong `liveness_backend/main.py`
* **Import & Khởi tạo:**
  * Thêm `import asyncio` và `from core.deepfake_onnx import DeepfakeOnnxHelper` (đồng thời xóa dòng import trùng lặp `AntiSpoofHelper, FaceMatchHelper`).
  * Khai báo `DEEPFAKE_MODEL_PATH`, `DEEPFAKE_CONFIG_PATH` và khởi tạo `deepfake_detector = DeepfakeOnnxHelper(...)`.
* **Endpoint `GET /health`:**
  * Bổ sung trạng thái `"deepfake_detector_loaded": deepfake_detector.is_model_loaded`.
* **Endpoint `POST /api/v1/verify-liveness`:**
  * Thêm tham số tùy chọn `deepfake_frames: Optional[List[UploadFile]] = File(None)`.
  * Tại bước 2, thay vì chỉ gọi tuần tự MiniVision, hệ thống giải mã `deepfake_frames` (fallback sang `[img_base, img_red, img_blue]` nếu gọi từ Swagger không gửi chuỗi frame) và chạy song song:
    ```python
    anti_spoof_res, deepfake_res = await asyncio.gather(
        asyncio.to_thread(anti_spoof_helper.classify_face, expanded_crop),
        asyncio.to_thread(deepfake_detector.evaluate_sequence, seq_frames, (bbox_x, bbox_y, bbox_w, bbox_h), 1)
    )
    ```
  * Nếu `deepfake_res.is_fake == True`, lập tức lưu log `FAILED` với lý do `"Phát hiện Deepfake AI thời gian thực!"` và từ chối xác thực.
  * Bổ sung `"deepfake_score"` vào object `metrics` trả về khi xác thực thành công.
* **Endpoint test độc lập mới `POST /api/v1/ai/detect-deepfake`:**
  * Cho phép upload trực tiếp $\ge 2$ ảnh trên Swagger (`/docs`) để kiểm tra riêng model `deepfake_6ch.onnx`.

### 2.3. Các thay đổi trong `liveness_backend/static/js/liveness.js`
* **Khai báo Buffer thu thập frame:**
  * Thêm các biến `deepfakeFrames = []`, `isCapturingDeepfakeFrame`, `lastDeepfakeCaptureMs`, `DEEPFAKE_CAPTURE_INTERVAL_MS = 150`, `MAX_DEEPFAKE_FRAMES = 12`.
* **Hàm `scheduleDeepfakeFrameCapture()`:**
  * Chạy song song bên trong `onFaceMeshResults(results)` trong suốt 2 pha chuyển động `BLINK_REQUESTED` và `HEAD_SHAKE_REQUESTED`, tự động lưu tối đa 12 frame gần nhất vào bộ đệm.
* **Hàm `scheduleWebObjectDetection()`:**
  * Bổ sung bước kiểm tra lại `checkWebStreamSecurity(activeMediaStream)` giữa phiên để chặn hành vi mở F12 hook `getUserMedia` sau khi đã bấm Check-in.
* **Hàm `triggerEdgeFlashChallenge()`:**
  * Đính kèm toàn bộ mảng `deepfakeFrames` vào `FormData` dưới tên field `deepfake_frames` khi gửi lên `/api/v1/verify-liveness`.
  * Cập nhật trạng thái bước 4 hiển thị cả điểm MiniVision (`Real`) và điểm Deepfake (`DF`).
* **Hàm `resetLivenessState()`:**
  * Reset sạch `deepfakeFrames = []` và các cờ trạng thái chụp.

---

## 3. Quy trình cài đặt & Chạy kiểm thử

1. **Cài đặt thư viện ONNX Runtime:**
   ```powershell
   pip install onnxruntime
   ```
2. **Kiểm tra vị trí file model:**
   Đảm bảo thư mục `liveness_backend/models/` chứa đủ 2 file:
   * `deepfake_6ch.onnx`
   * `deploy_config.json`
3. **Khởi động Server:**
   ```powershell
   python main.py
   ```
   Xác nhận terminal in ra log:
   ```text
   Deepfake 6ch ONNX sẵn sàng! Input=input_6ch (224x224), Threshold=0.6353
   ```
4. **Kiểm thử trên trình duyệt:**
   * Bấm **`Ctrl + F5`** để xóa cache `liveness.js` cũ.
   * Thực hiện Check-in Liveness (người thật và Deepfake Realtime) rồi theo dõi log `[Deepfake6ch] pairs=..., final_score=...` trực tiếp trên terminal.

---

## 4. Danh sách các thông số & thời gian đang thay đổi tạm để Test

> **Lưu ý quan trọng:** Sau khi hoàn tất quá trình kiểm thử Deepfake Realtime / Hardware Injection, cần khôi phục các thông số dưới đây về **giá trị gốc** để đảm bảo bảo mật và trải nghiệm thực tế.

| File | Biến / Vị trí | Đang đặt để test | Giá trị gốc cần trả về |
| :--- | :--- | :--- | :--- |
| `static/js/liveness.js` | `DEFAULT_TIMEOUT_MS` | `45000` ($45\text{ s}$) | `25000` ($25\text{ s}$) |
| `static/js/liveness.js` | Thời gian nháy viền Đỏ (`triggerEdgeFlashChallenge`) | `4500` ms | `350` ms |
| `static/js/liveness.js` | Thời gian nháy viền Xanh (`triggerEdgeFlashChallenge`) | `4500` ms | `350` ms |
| `main.py` | `CHALLENGE_TTL_SECONDS` | `65` giây | `35` giây |
| `static/js/stream_security.js` | Đầu hàm `checkWebStreamSecurity()` | `return { isSafe: true, reason: "Tạm tắt để test" };` | **Xóa dòng này** để bật lại chặn Camera ảo / JS Hook / Capture Card |
| `core/tflite_models.py` | `SpoofObjectDetectorHelper.SCORE_THRESHOLD` | `0.30` | `0.45` *(hoặc giữ `0.35` cho webcam laptop)* |
| `core/tflite_models.py` | `SpoofObjectDetectorHelper.MIN_ANCHOR_INDEX` | `0` | `14400` *(hoặc giữ `0` cho webcam góc rộng)* |

*Sau khi khôi phục các thông số trên, nhớ bấm `Ctrl + F5` trên trình duyệt và xóa bớt các dòng `console.log` debug trong `liveness.js` nếu cần.*