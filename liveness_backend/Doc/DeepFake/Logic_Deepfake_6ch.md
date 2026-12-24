#  LOGIC CODE & CHI TIẾT THAY ĐỔI [DEEPFAKE 6-CHANNEL] (`deepfake_6ch.onnx`)

Tài liệu này phân tích chi tiết **logic xử lý**, **tác dụng của từng hàm/khối lệnh**, đồng thời ghi rõ **thêm mới / chỉnh sửa / xóa ở đâu** trong toàn bộ mã nguồn dự án liên quan đến tính năng phát hiện Deepfake Realtime.

---

## 1. Bảng tổng hợp vị trí Thay đổi (Thêm / Sửa / Xóa)

| File | Hành động | Tóm tắt thay đổi |
| :--- | :---: | :--- |
| `models/deepfake_6ch.onnx` | **THÊM MỚI** | File trọng số model ONNX 6 kênh (`MobileNetV3-Large`). |
| `models/deploy_config.json` | **THÊM MỚI** | File cấu hình chuẩn hóa 6 kênh, ngưỡng và thông số `hybrid_topk_mean`. |
| `core/deepfake_onnx.py` | **THÊM MỚI** | Module Python bọc ONNX Runtime: crop mặt, ghép 6 kênh, chấm cặp và gộp điểm. |
| `main.py` | **SỬA + THÊM + XÓA** | Import & nạp model, xóa import trùng, cập nhật `/health`, chạy song song trong `/api/v1/verify-liveness`, thêm API `/api/v1/ai/detect-deepfake`. |
| `static/js/liveness.js` | **SỬA + THÊM** | Thêm buffer 12 frame, hàm chụp tự động ở pha chớp mắt/lắc đầu, gửi kèm `FormData`, hiện điểm `DF` và reset state. |

---

## 2. Sơ đồ luồng dữ liệu End-to-End

```text
[1. liveness.js]  Pha BLINK & HEAD_SHAKE -> chụp 12 frame (150ms/frame) -> lưu vào deepfakeFrames[]
        │         Pha kết thúc -> gửi POST /api/v1/verify-liveness (kèm bboxSnapshot + deepfake_frames)
        ▼
[2. main.py]      Giải mã deepfake_frames -> seq_frames (fallback [base, red, blue] nếu < 2 ảnh)
        │         Chạy SONG SONG bằng asyncio.gather():
        │           ├── MiniVision Anti-Spoof (TFLite)
        │           └── deepfake_detector.evaluate_sequence(seq_frames, bbox, pair_gap=1)
        ▼
[3. deepfake_onnx.py]
        │         1) _crop_and_preprocess(): Crop mặt (+25% mỗi cạnh) -> 224x224 -> RGB [0..1]
        │         2) _predict_pair(): Tạo 11 cặp (t, t-1) -> diff = |rgb_t - rgb_prev|
        │            -> ghép [rgb_t, diff] -> [1, 6, 224, 224] -> chuẩn hóa -> ONNX -> fake_prob
        │         3) Gộp điểm hybrid_topk_mean: 0.6 * mean(top 40%) + 0.4 * mean(all)
        │         4) So sánh với threshold (0.6353) -> trả về DeepfakeResult
        ▼
[4. main.py -> UI] Trả metrics.deepfake_score về Web -> hiển thị Bước 4: "Real: ... | DF: ..."
```

---

## 3. Chi tiết logic file thêm mới: `core/deepfake_onnx.py`

### 3.1. Dataclass `DeepfakeResult` (dòng 21–39)
* **Tác dụng:** Đóng gói chuẩn hóa kết quả trả về từ model để `main.py` dễ đọc và dễ trả JSON.
* **Các trường dữ liệu:**
  * `is_fake`: `True` khi `fake_score >= threshold` (`0.6353`).
  * `is_suspicious`: `True` khi `fake_score >= suspicious_threshold` (`0.4574`).
  * `fake_score`: Điểm tổng hợp cuối cùng $\in [0.0, 1.0]$.
  * `pair_scores`: Danh sách điểm của từng cặp frame (dùng để debug/quan sát phân bố).
  * `to_dict()`: Chuyển sang `dict` làm tròn 4 chữ số thập phân phục vụ API `/api/v1/ai/detect-deepfake`.

### 3.2. Hàm khởi tạo `DeepfakeOnnxHelper.__init__` (dòng 45–107)
Chia thành 3 cụm logic:
1. **Cụm 1 — Thông số mặc định:** Gán sẵn `input_name="input_6ch"`, `output_name="fake_prob"`, `input_size=224`, `bbox_expand_ratio=0.25`, `mean_6ch`, `std_6ch`, `threshold=0.6353`, `topk_ratio=0.4`, `topk_weight=0.6` để tránh lỗi nếu file config bị thiếu.
2. **Cụm 2 — Đọc ghi đè từ `deploy_config.json`:** Tự động đồng bộ đúng tham số lúc train mà không phải sửa cứng trong code Python.
3. **Cụm 3 — Nạp ONNX Session:**
   * Kiểm tra thư viện `onnxruntime` và sự tồn tại của file `.onnx`.
   * Khởi tạo `ort.InferenceSession(..., providers=["CPUExecutionProvider"])` với `intra_op_num_threads = 2` để không chiếm hết CPU của MiniVision và MobileFaceNet.
   * Khởi tạo `self._lock = threading.Lock()` để tuần tự hóa suy luận khi có nhiều request cùng lúc.

### 3.3. Hàm `_crop_and_preprocess(frame_bgr, bbox)` (dòng 109–129)
* **Logic:**
  * Nếu có `bbox` (tọa độ chuẩn hóa `[0..1]`), nới rộng thêm `pad_x = bw * 0.25` và `pad_y = bh * 0.25` ở cả 4 phía, rồi kẹp biên trong kích thước ảnh `[0..w]`, `[0..h]`.
  * Chỉ cắt khi vùng cắt hợp lệ ($\ge 16 \times 16\text{ px}$).
  * Resize về `224 × 224` (`cv2.INTER_LINEAR`), đổi hệ màu `BGR -> RGB`, chia `255.0` về `float32` trong đoạn $[0, 1]$.
* **Tác dụng:** Giữ lại vùng **viền hàm, cằm, tai, cổ và mép tóc** — nơi mặt nạ Deepfake Realtime lộ rõ sai khác chuyển động nhất.

### 3.4. Hàm `_predict_pair(rgb_t, rgb_prev)` (dòng 131–145)
* **Logic:**
  1. Tính 3 kênh sai khác tuyệt đối: `diff = np.abs(rgb_t - rgb_prev)`.
  2. Ghép theo trục kênh: `img_6ch = np.concatenate([rgb_t, diff], axis=2)` → `[224, 224, 6]`.
  3. Đổi sang layout `NCHW`: `np.transpose(img_6ch, (2, 0, 1))` → `[6, 224, 224]`.
  4. Chuẩn hóa từng kênh: `(tensor - mean_6ch) / std_6ch`.
     * 3 kênh RGB dùng chuẩn ImageNet; 3 kênh Diff dùng `mean=0.0, std=0.25` (tương đương nhân 4 để khuếch đại tín hiệu chuyển động nhỏ).
  5. Thêm chiều batch `[1, 6, 224, 224]`, ép bộ nhớ liên tục (`np.ascontiguousarray`) và chạy `self.session.run(...)` trong `self._lock`.
* **Tác dụng:** Trả về xác suất Deepfake `float` cho đúng 1 cặp frame $(t, t-k)$.

### 3.5. Hàm `evaluate_sequence(frames_bgr, bbox, pair_gap=1)` (dòng 147–188)
* **Logic:**
  1. Kiểm tra điều kiện chạy: nếu model chưa nạp hoặc số ảnh $\le \text{pair\_gap}$ thì trả kết quả mặc định (`is_fake=False, fake_score=0.0`).
  2. Tiền xử lý toàn bộ ảnh hợp lệ qua `_crop_and_preprocess`.
  3. Chấm điểm từng cặp `(rgbs[i], rgbs[i - pair_gap])`. Vì Web chụp mỗi `150ms`, `pair_gap = 1` tương đương khoảng cách `frame_gap_k = 4` ở video 30 FPS.
  4. **Gộp điểm `hybrid_topk_mean`:**
     $$\text{final\_score} = 0.6 \times \text{mean}(\text{top } 40\% \text{ cặp cao nhất}) + 0.4 \times \text{mean}(\text{tất cả cặp})$$
     * *Tác dụng:* Nếu một chuỗi 12 frame chỉ bị lộ viền giả mạnh ở 4–5 cặp lúc lắc đầu, công thức này vẫn đẩy `final_score` vượt ngưỡng mà không bị các frame đứng yên kéo xuống; đồng thời 40% trọng số trung bình giúp tránh báo nhầm do 1 frame nhiễu ngẫu nhiên.
  5. So sánh `final_score` với `threshold` (`0.6353`) và `suspicious_threshold` (`0.4574`), ghi log `[Deepfake6ch]` ra terminal.

---

## 4. Chi tiết vị trí Thêm / Sửa / Xóa trong `main.py`

| Vị trí trong `main.py` | Loại thay đổi | Code / Nội dung cụ thể | Tác dụng |
| :--- | :---: | :--- | :--- |
| **Dòng 6, 18** | **THÊM** *(và **XÓA** dòng import trùng cũ)* | `import asyncio`<br>`from core.deepfake_onnx import DeepfakeOnnxHelper` | Cho phép chạy bất đồng bộ song song `asyncio.gather` và sử dụng helper Deepfake ONNX (đồng thời dọn bỏ dòng import `AntiSpoofHelper, FaceMatchHelper` bị lặp trước đó). |
| **Dòng 30–31** | **THÊM** | `DEEPFAKE_MODEL_PATH = os.path.join(BASE_DIR, "models", "deepfake_6ch.onnx")`<br>`DEEPFAKE_CONFIG_PATH = os.path.join(BASE_DIR, "models", "deploy_config.json")` | Khai báo đường dẫn tuyệt đối tới file model và file cấu hình. |
| **Dòng 60** | **THÊM** | `deepfake_detector = DeepfakeOnnxHelper(DEEPFAKE_MODEL_PATH, DEEPFAKE_CONFIG_PATH)` | Nạp model 1 lần duy nhất lúc khởi động server (singleton) để mọi request dùng lại ngay lập tức. |
| **Dòng 524** (`GET /health`) | **THÊM** | `"deepfake_detector_loaded": deepfake_detector.is_model_loaded` | Cho phép kiểm tra nhanh trạng thái nạp model ONNX qua API kiểm tra sức khỏe server. |
| **Dòng 648** (`verify_liveness`) | **THÊM** | `deepfake_frames: list[UploadFile] \| None = File(None)` | Nhận danh sách ảnh chuỗi chuyển động từ Frontend (tùy chọn để không làm hỏng request cũ/Swagger). |
| **Dòng 707–729** (`verify_liveness`) | **SỬA** | Giải mã `deepfake_frames` vào `seq_frames` (nếu `< 2` ảnh thì fallback `[img_base, img_red, img_blue]`), rồi dùng `asyncio.gather` + `asyncio.to_thread` chạy **song song** `anti_spoof_helper.classify_face` và `deepfake_detector.evaluate_sequence`. | Thay thế kiểu chạy tuần tự chỉ có MiniVision trước đây; chạy song song 2 model giúp tổng thời gian phản hồi gần như không tăng. |
| **Dòng 736–739** (`verify_liveness`) | **THÊM** *(đang comment tạm)* | `# if deepfake_res.is_fake:` → ghi log `FAILED` và trả JSON từ chối xác thực. | Chốt chặn từ chối khi phát hiện Deepfake Realtime. **Lưu ý:** Hiện đang được comment lại để quan sát điểm số khi chưa test đủ; cần **bỏ comment** khi muốn bật chặn thật. |
| **Dòng 764** (`verify_liveness`) | **THÊM** | `"deepfake_score": round(deepfake_res.fake_score, 4)` trong object `metrics`. | Trả điểm Deepfake về cho Frontend hiển thị ở Bước 4 và phục vụ theo dõi/đánh giá. |
| **Dòng 785–800** | **THÊM** | Endpoint mới `POST /api/v1/ai/detect-deepfake` nhận `frames: List[UploadFile]` và `pair_gap: int = Form(1)`, gọi `deepfake_detector.evaluate_sequence(decoded, bbox=None, pair_gap=pair_gap)`. | Cho phép kiểm thử độc lập model `deepfake_6ch.onnx` ngay trên Swagger (`/docs`) mà không cần đi qua toàn bộ quy trình điểm danh. |

---

## 5. Chi tiết vị trí Thêm / Sửa trong `static/js/liveness.js`

| Vị trí trong `liveness.js` | Loại thay đổi | Code / Nội dung cụ thể | Tác dụng |
| :--- | :---: | :--- | :--- |
| **Dòng 58–63** | **THÊM** | Khai báo `deepfakeFrames = []`, `isCapturingDeepfakeFrame = false`, `lastDeepfakeCaptureMs = 0`, `DEEPFAKE_CAPTURE_INTERVAL_MS = 150`, `MAX_DEEPFAKE_FRAMES = 12`. | Quản lý bộ đệm vòng chứa tối đa 12 frame, giới hạn tốc độ chụp 150ms/frame (khớp `frame_gap_k=4` ở 30 FPS) và cờ khóa tránh chụp chồng nhau. |
| **Dòng 253–273** | **THÊM** | Hàm `async function scheduleDeepfakeFrameCapture()` | Chỉ chạy trong 2 trạng thái có chuyển động (`BLINK_REQUESTED` và `HEAD_SHAKE_REQUESTED`). Chụp ảnh webcam bằng `captureWebcamBlob()`, đẩy vào `deepfakeFrames`; nếu vượt quá 12 ảnh thì bỏ ảnh cũ nhất (`shift()`). |
| **Dòng 278–280** (`onFaceMeshResults`) | **THÊM** | Gọi `scheduleDeepfakeFrameCapture();` ngay đầu hàm xử lý FaceMesh. | Tự động thu thập frame ngầm song song với luồng nhận diện chớp mắt / xoay đầu và quét vật thể, không làm khựng giao diện. |
| **Dòng 490–492** (`triggerEdgeFlashChallenge`) | **THÊM** | `deepfakeFrames.forEach((blob, idx) => { formData.append("deepfake_frames", blob, \`df_${idx}.jpg\`); });` | Gửi toàn bộ chuỗi frame đã thu thập lên `/api/v1/verify-liveness` trong cùng một request xác thực. |
| **Dòng 502** (`triggerEdgeFlashChallenge`) | **SỬA** | Cập nhật text Bước 4 thành: `` `Real: ${data.metrics.real_score} | DF: ${data.metrics.deepfake_score}` `` | Hiển thị trực quan cả điểm thật của MiniVision lẫn điểm Deepfake ngay trên giao diện sau khi xác thực. |
| **Dòng 716–718** (`resetLivenessState`) | **THÊM** | `deepfakeFrames = [];`<br>`isCapturingDeepfakeFrame = false;`<br>`lastDeepfakeCaptureMs = 0;` | Dọn sạch bộ đệm frame của phiên trước khi bắt đầu lượt điểm danh mới hoặc khi hủy phiên, tránh lẫn frame giữa 2 người dùng. |

---

## 6. Ý nghĩa các tham số trong `models/deploy_config.json`

| Khóa JSON | Giá trị hiện tại | Tác dụng trong `deepfake_onnx.py` |
| :--- | :--- | :--- |
| `input_name` / `output_name` | `"input_6ch"` / `"fake_prob"` | Tên node đầu vào / đầu ra khi gọi `session.run()`. |
| `input_shape` | `[1, 6, 224, 224]` | Lấy `input_size = 224` để resize ảnh. |
| `bbox_expand_ratio` | `0.25` | Tỷ lệ mở rộng khung mặt thêm 25% mỗi phía khi crop. |
| `mean_6ch` / `std_6ch` | RGB: ImageNet \| Diff: `0.0 / 0.25` | Chuẩn hóa 6 kênh đúng phân phối lúc huấn luyện. |
| `threshold` | `0.6353` | Ngưỡng kết luận `is_fake = True`. |
| `suspicious_threshold` | `0.4574` | Ngưỡng cảnh báo nghi ngờ `is_suspicious = True`. |
| `aggregation.topk_ratio` | `0.4` | Lấy top 40% cặp frame có điểm cao nhất để tính `topk_mean`. |
| `aggregation.topk_weight` | `0.6` | Trọng số của `topk_mean` (60%) so với `mean_all` (40%). |
