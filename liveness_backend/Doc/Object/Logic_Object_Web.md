# GIẢI THÍCH LOGIC & CÁCH HOẠT ĐỘNG: `SpoofObjectDetectorHelper` (PYTHON)

Tài liệu này phân tích chi tiết cơ chế hoạt động của lớp **`SpoofObjectDetectorHelper`** trong `liveness_backend/core/tflite_models.py` — bản port $1:1$ từ `SpoofObjectDetectorHelper.java` sang Python (NumPy + OpenCV + TFLite) và đã được tinh chỉnh riêng cho đặc thù **Webcam máy tính**.

---

## 1. Kiến trúc & Cơ chế đa luồng (Thread-Safety)
Do FastAPI xử lý nhiều request đồng thời (ví dụ: nhiều khung hình $\approx 2\text{ FPS}$ hoặc nhiều người dùng cùng lúc), trong khi đối tượng `tflite.Interpreter` không an toàn khi gọi `invoke()` song song từ nhiều luồng:
* Lớp sử dụng `self._lock = threading.Lock()` bọc quanh 3 thao tác `set_tensor()`, `invoke()`, và `get_tensor()`.
* TFLite Interpreter được nạp với `num_threads=2` để tối ưu tốc độ suy luận CPU mà vẫn giữ tài nguyên cho MiniVision và MobileFaceNet.

---

## 2. Tự động phân tích Tensor lúc khởi tạo (`__init__`)
Tương tự phiên bản Android, lớp không gán cứng chỉ số Tensor mà tự động đọc metadata từ file `efficientdet_lite0.tflite`:
* **Input Tensor:** Tự động lấy `input_height`, `input_width` ($320 \times 320$) và kiểm tra `dtype == np.uint8` để xác định chế độ lượng tử hóa (`is_quantized_input = True`).
* **Output Tensor (Raw Anchors):** Duyệt danh sách `get_output_details()`, tìm đúng tensor có dạng 3 chiều với số lớp $\ge 80$ (shape `[1, 19206, 90]`) để lấy `self._scores_index`, `self.num_anchors` ($19\,206$) và `self.num_classes` ($90$).

---

## 3. Luồng xử lý trong `detect_spoof_object(frame_bgr)`

### Bước 1: Tiền xử lý ảnh (Preprocessing)
1. Resize ảnh đầu vào (`frame_bgr` từ OpenCV) về kích thước $320 \times 320$ bằng nội suy song tuyến (`cv2.INTER_LINEAR`) tương đương `Bitmap.createScaledBitmap(..., filter=true)` trên Android.
2. Chuyển hệ màu từ `BGR` sang `RGB` (`cv2.cvtColor(..., cv2.COLOR_BGR2RGB)`).
3. Tạo tensor đầu vào dạng `np.ascontiguousarray` với chiều batch `[1, 320, 320, 3]`:
   * Nếu `is_quantized_input == True`: giữ nguyên kiểu `np.uint8` ($[0, 255]$).
   * Nếu `False`: chuẩn hóa `np.float32` về dải $[-1, 1]$ theo công thức $\frac{x - 127.5}{127.5}$.

### Bước 2: Suy luận & Trích xuất ma trận 4 nhãn cấm (Vectorized NumPy)
Thay vì dùng vòng lặp `for` như Java (chậm trên Python), code tận dụng **NumPy slicing** để trích xuất trực tiếp cột điểm của 4 nhãn cấm trên toàn bộ anchor hợp lệ chỉ trong 1 phép toán:

```python
start_idx = self.MIN_ANCHOR_INDEX if self.num_anchors > self.MIN_ANCHOR_INDEX else 0
valid_ids = [cid for cid in self.FORBIDDEN_IDS if cid < self.num_classes]
sub_scores = raw_scores[start_idx:, valid_ids]
```

Bảng 4 Class ID chuẩn COCO 90-class (0-indexed):

| Class ID | Nhãn (`FORBIDDEN_NAMES`) | Vật thể gian lận tương ứng |
| :---: | :--- | :--- |
| `71` | `tv` | Màn hình PC, TV, máy tính bảng cỡ lớn |
| `72` | `laptop` | Màn hình máy tính xách tay |
| `76` | `cell phone` | Điện thoại di động giơ trước webcam |
| `83` | `book` | Ảnh in khổ lớn, tạp chí, bìa sách |

### Bước 3: Tự động nhận diện Raw Logits & Sigmoid an toàn
* Kiểm tra 10 giá trị đầu tiên của `raw_scores`: nếu tồn tại giá trị $< 0$ hoặc $> 1$ thì xác định đầu ra là **Raw Logits** (`is_logit = True`).
* Áp dụng hàm Sigmoid kèm `np.clip(..., -50.0, 50.0)` để tránh lỗi tràn số (`overflow`) khi tính hàm mũ:
  $$\sigma(x) = \frac{1}{1 + e^{-x}}$$

### Bước 4: Ra quyết định
* Tính xác suất cao nhất cho từng nhãn trong 4 nhãn cấm (`max_per_class = np.max(probs, axis=0)`), chọn nhãn có điểm lớn nhất (`best_label`, `best_score`).
* Ghi log `[SpoofObj] best=<label> score=<score>` để dễ dàng theo dõi và hiệu chỉnh ngưỡng.
* Nếu `best_score >= SCORE_THRESHOLD`, trả về `SpoofObjectResult(True, best_label, best_score)`.

---

## 4. Điểm khác biệt tinh chỉnh giữa Webcam (Web) và Camera Selfie (Android)

| Tham số | Android (Camera dọc) | Web (Webcam ngang $640 \times 480$) | Lý do điều chỉnh |
| :--- | :---: | :---: | :--- |
| `MIN_ANCHOR_INDEX` | `14400` | `0` | Webcam laptop có góc nhìn rộng hơn; khi giơ điện thoại trước mặt, kích thước điện thoại chiếm tỷ lệ nhỏ hơn trong khung hình ngang nên cần quét cả tầng anchor nhỏ (stride-8). |
| `SCORE_THRESHOLD` | `0.45` | `0.30` – `0.38` | Webcam máy tính thường có độ phân giải thấp hơn và dễ bị lóa sáng từ màn hình điện thoại, khiến xác suất dự đoán thấp hơn so với camera điện thoại. |
| Tần suất quét | $\approx 2.5\text{ FPS}$ ($400\text{ ms}$) | $\approx 2.0\text{ FPS}$ ($500\text{ ms}$) | Giảm tải mạng HTTP/FormData gửi từ trình duyệt lên FastAPI mà vẫn đảm bảo phát hiện trong vòng $0.5\text{–}1.0\text{ giây}$. |