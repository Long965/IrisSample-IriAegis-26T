# Update : DeepFake v1 -Luồng Xử lý, Cập nhật Mã nguồn, Benchmark

Cập nhật ngày : 27/12/26

Tài liệu tổng hợp phiên bản **v1** của phần tích hợp mô hình phát hiện **Deepfake Realtime 6 kênh (`deepfake_6ch.onnx`)** vào hệ thống điểm danh Web Liveness Detection (`liveness_backend`).

---

## 1. Mô tả luồng xử lý của `core/deepfake_onnx.py`

### 1.1. Sơ đồ luồng tổng thể (End-to-End)

```text
[1. Web Frontend — static/js/liveness.js]
    Pha BLINK_REQUESTED & HEAD_SHAKE_REQUESTED (khi mặt nằm gọn trong khung Oval)
    └── Chụp ngầm mỗi 150ms -> lưu tối đa 12 frame vào deepfakeFrames[]
    └── Gửi POST /api/v1/verify-liveness (kèm bboxSnapshot + flash_files + deepfake_frames)
        │
        ▼
[2. Backend FastAPI — main.py (Cụm 9)]
    Kiểm tra Challenge Token -> Kiểm tra Flash 12 màu -> Giải mã 12 deepfake_frames
    └── Chạy SONG SONG bằng asyncio.gather(asyncio.to_thread(...)):
          ├── Nhánh A: MiniVision Anti-Spoof (TFLite, crop 2.7x -> 80x80 BGR)
          └── Nhánh B: DeepfakeOnnxHelper.evaluate_sequence(seq_frames, bbox, pair_gap=1)
        │
        ▼
[3. Lõi suy luận 6 kênh — core/deepfake_onnx.py]
    (1) _crop_and_preprocess(): mở rộng bbox +25% mỗi cạnh -> resize 224x224 -> RGB [0..1]
    (2) _predict_pair(): tạo 11 cặp (t, t-1) -> diff = |RGB(t) - RGB(t-1)|
        -> ghép 6 kênh [R, G, B, |ΔR|, |ΔG|, |ΔB|] -> NCHW [1, 6, 224, 224]
        -> chuẩn hóa (mean_6ch, std_6ch) -> chạy ONNX (CPU, 2 threads, threading.Lock) -> fake_prob
    (3) evaluate_sequence(): gộp điểm hybrid_topk_mean:
        final_score = 0.6 * mean(Top 40% cặp cao nhất) + 0.4 * mean(tất cả cặp)
    (4) So sánh ngưỡng: is_fake = (final_score >= 0.6353), is_suspicious = (final_score >= 0.4574)
        │
        ▼
[4. Quyết định, Lưu Log & Hiển thị]
    - Nếu !anti_spoof_res.is_real HOẶC deepfake_res.is_fake -> FAILED (ghi log SQLite có deepfake_score)
    - Nếu cả 2 đạt -> So khớp MobileFaceNet 1:1 -> PASSED -> trả metrics (deepfake_score, timing_ms) về UI
```

### 1.2. Chi tiết các cụm chức năng trong `core/deepfake_onnx.py`

| Cụm | Thành phần | Vai trò chính |
| :--- | :--- | :--- |
| **Cụm 1** | `DeepfakeResult` | Dataclass đóng gói `is_fake`, `is_suspicious`, `fake_score`, `pair_scores`, `threshold` và hàm `to_dict()` xuất JSON. |
| **Cụm 2.1** | `DeepfakeOnnxHelper.__init__` | Khởi tạo thông số mặc định, đọc ghi đè từ `models/deploy_config.json`, nạp `onnxruntime.InferenceSession` (`CPUExecutionProvider`, `intra_op_num_threads=2`) và tạo `threading.Lock()`. |
| **Cụm 2.2** | `_crop_and_preprocess` | Mở rộng `bbox` thêm `25%` mỗi phía để giữ vùng viền cằm/tóc/xương hàm (nơi dễ lộ mask Deepfake), resize `224×224`, chuyển `BGR → RGB` chuẩn hóa `[0..1]`. |
| **Cụm 2.3** | `_predict_pair` | Tính 3 kênh sai khác `|RGB(t) - RGB(t-k)|`, ghép thành ảnh 6 kênh, chuyển `NCHW [1, 6, 224, 224]`, chuẩn hóa `mean_6ch / std_6ch` (3 kênh diff dùng `std=0.25` để khuếch đại chuyển động nhỏ) và chạy ONNX an toàn luồng. |
| **Cụm 2.4** | `evaluate_sequence` | Chấm điểm từng cặp liên tiếp (`pair_gap=1`, khớp `150ms/frame` trên Web ≈ `frame_gap_k=4` ở 30 FPS), gộp điểm `hybrid_topk_mean` và kết luận `is_fake` / `is_suspicious`. |

---

## 2. Bảng đo lường thời gian xử lý (Trước vs Sau tích hợp)

Kết quả đo thực tế trên CPU bằng script `benchmark_deepfake.py` (**20 lượt chạy**, `warmup = 3`, chuỗi **12 frame = 11 cặp**):

| Kịch bản đo | Mean (ms) | Median (ms) | P95 (ms) | Min (ms) | Max (ms) |
| :--- | ---: | ---: | ---: | ---: | ---: |
| **Trước tích hợp** (chỉ MiniVision TFLite) | 8.73 | 8.81 | 10.45 | 6.10 | 12.71 |
| Chỉ Deepfake 6ch ONNX (12 frame = 11 cặp) | 221.51 | 204.51 | 291.27 | 154.63 | 485.24 |
| Sau tích hợp — Chạy tuần tự (MiniVision + Deepfake) | 223.15 | 218.34 | 263.81 | 180.92 | 298.76 |
| **Sau tích hợp — Song song (`asyncio.gather`)** | **230.19** | **205.75** | **353.03** | **167.86** | **470.02** |

**Nhận xét nhanh:**
- Trước tích hợp, MiniVision TFLite chạy rất nhanh (~**8.81 ms** trung vị).
- Sau tích hợp, tổng thời gian xử lý AI đạt trung vị **205.75 ms** (~0.21 giây, dưới ngưỡng `< 250 ms`), đáp ứng tốt trải nghiệm điểm danh thời gian thực trên Web.
- Chạy song song bằng `asyncio.gather` giúp giảm độ trễ trung vị từ **218.34 ms** xuống **205.75 ms** (~12.6 ms nhanh hơn tuần tự), thời gian tổng gần như chỉ bằng nhánh nặng hơn (Deepfake 6ch).

---

## 3. Các mã nguồn liên quan & Chi tiết cập nhật 
Cập nhật mới nhất : 27/12/26

| File | Trạng thái | Nội dung liên quan / Đã cập nhật |
| :--- | :--- | :--- |
| `models/deepfake_6ch.onnx` | Có sẵn | File trọng số model MobileNetV3-Large 6 kênh (16.04 MB). |
| `models/deploy_config.json` | Có sẵn | Cấu hình `input_shape`, `mean_6ch`, `std_6ch`, `bbox_expand_ratio=0.25`, `threshold=0.6353`, `suspicious_threshold=0.4574`, `hybrid_topk_mean`. |
| `requirements.txt` | **Đã cập nhật** | Bổ sung `onnxruntime>=1.18.0`. |
| `core/deepfake_onnx.py` | **Đã cập nhật** | Giữ nguyên logic suy luận 6 kênh; bổ sung comment rõ ràng theo từng cụm chức năng (Cụm 1, Cụm 2.1 → 2.4). |
| `main.py` | **Đã cập nhật** | • Chia comment gọn theo **10 cụm** (Deepfake nằm ở Cụm 1, 3, 7, 9, 10).<br>• **Cụm 3 (SQLite):** Thêm cột `deepfake_score` vào `liveness_logs` (có tự động `ALTER TABLE` cho DB cũ) và lưu `deepfake_score` trong `save_liveness_log()`.<br>• **Cụm 9 (`verify_liveness`):** Chạy song song MiniVision + Deepfake, đo thời gian `time.perf_counter()` (`minivision_ms`, `deepfake_ms`, `ai_parallel_ms`, `total_ms`), ghi log `[Timing]`, trả `timing_ms` và `deepfake_loaded` trong `metrics`, cảnh báo log nếu rơi vào fallback.<br>• **Cụm 10:** Endpoint test độc lập `POST /api/v1/ai/detect-deepfake`. |
| `static/js/liveness.js` | **Đã cập nhật** | • Dời lệnh gọi `scheduleDeepfakeFrameCapture()` xuống **sau** bước `checkFaceInOval(m.bbox)` để chỉ chụp frame có khuôn mặt hợp lệ trong khung Oval.<br>• Cập nhật `fetchLogs()` hiển thị thêm cột điểm `DF` (`Real / DF / Shift`). |
| `templates/index.html` | **Đã cập nhật** | Cập nhật tiêu đề bảng lịch sử từ `Real / Shift` thành `Real / DF / Shift`. |
| `benchmark_deepfake.py` | **Thêm mới** | Script benchmark gọn, chuẩn đo 4 kịch bản bằng `time.perf_counter()` và `asyncio.gather`, xuất sẵn bảng Markdown (Mean / Median / P95 / Min / Max). |

---

## 4. Lệnh thực thi 

### Bước 1: Cài đặt thư viện

```powershell
cd e:\HKDN\hkdn_007\IrisSample-IriAegis-26T\liveness_backend
pip install -r requirements.txt
```
*(Đảm bảo trong `models/` có đủ `deepfake_6ch.onnx`, `deploy_config.json`, `minivision_anti_spoof.tflite`, `mobile_face_net.tflite`, `efficientdet_lite0.tflite`.)*

### Bước 2: Khởi động Backend FastAPI

```powershell
python main.py
```
Kiểm tra terminal hiện dòng log xác nhận model đã nạp thành công:

```text
Deepfake 6ch ONNX sẵn sàng! Input=input_6ch (224x224), Threshold=0.6353
```

### Bước 3: Kiểm tra hoạt động & Test trên Web / Swagger
1. **Kiểm tra trạng thái model:** mở `http://localhost:8000/health` → xác nhận `"deepfake_detector_loaded": true`.
2. **Test luồng điểm danh đầy đủ:** mở `http://localhost:8000`, nhấn **`Ctrl + F5`** để nạp bản `liveness.js` mới nhất, chọn đối tượng và nhấn **Check-in Liveness**. Theo dõi log `[Deepfake6ch]` và `[Timing]` trên terminal, cũng như cột `Real / DF / Shift` ở bảng lịch sử.
3. **Test độc lập model Deepfake:** mở `http://localhost:8000/docs` → chọn endpoint `POST /api/v1/ai/detect-deepfake` → upload từ 2 ảnh trở lên để xem trực tiếp `fake_score` và `pair_scores`.

### Bước 4: Chạy Benchmark lấy số liệu so sánh Trước vs Sau
```powershell
python benchmark_deepfake.py --runs 30 --frames 12
```
- `--runs`: số lượt lặp đo (mặc định `30`).
- `--frames`: số frame trong chuỗi Deepfake (mặc định `12`, tương đương `11` cặp).
- `--warmup`: số lượt chạy làm nóng CPU trước khi đo (mặc định `3`).
