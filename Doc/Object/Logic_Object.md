# GIẢI THÍCH LOGIC & CÁCH HOẠT ĐỘNG: `SpoofObjectDetectorHelper.java`

Tài liệu này phân tích chi tiết kiến trúc, cấu trúc Tensor và luồng xử lý của lớp **`SpoofObjectDetectorHelper.java`** — thành phần đảm nhiệm tính năng **Phát hiện vật thể gian lận (Screen & Bezel Detection)** chạy song song với Liveness Detection trên Android.

---

## 1. Vai trò & Kiến trúc tổng quan
Trong hệ thống điểm danh, `SpoofObjectDetectorHelper` hoạt động như một **lớp phòng thủ chủ động chạy nền** (tần suất khoảng $2.5\text{ FPS}$):
* **Đầu vào:** Khung hình camera (`Bitmap`) đã xoay đúng chiều đứng.
* **Mô hình AI:** `efficientdet_lite0.tflite` (bản lượng tử hóa `int8` của MediaPipe, dung lượng $\approx 4.6\text{ MB}$).
* **Đầu ra:** Đối tượng `DetectionResult` cho biết có phát hiện vật thể cấm hay không (`detected`), tên nhãn (`label`) và độ tin cậy (`score`).

Thay vì cài thêm thư viện `mediapipe:tasks-vision` (gây xung đột với `minSdkVersion 19` và `compileSdkVersion 29`), lớp này chạy trực tiếp trên `org.tensorflow.lite.Interpreter` sẵn có của dự án.

---

## 2. Cấu trúc Input / Output Tensor của mô hình
Khi khởi tạo, `SpoofObjectDetectorHelper` tự động đọc thông số Tensor thay vì gán cứng chỉ số, giúp tránh lỗi lệch thứ tự đầu ra:

* **Input Tensor (`0`):**
  * Shape: `[1, 320, 320, 3]` (ảnh màu RGB kích thước $320 \times 320$).
  * Kiểu dữ liệu: `UINT8` (`isQuantizedInput = true`, giá trị pixel từ $0$ đến $255$).
* **2 Output Tensors dạng Raw Anchors:**
  * **Scores Tensor (`[1, 19206, 90]`):** Chứa điểm dự đoán cho $19\,206$ khung neo (anchors) trên $90$ lớp vật thể chuẩn COCO.
  * **Boxes Tensor (`[1, 19206, 4]`):** Chứa tọa độ hộp giới hạn tương ứng với $19\,206$ khung neo.

---

## 3. Luồng xử lý chi tiết trong `detectSpoofObject(Bitmap)`

### Bước 1: Tiền xử lý ảnh (Preprocessing)
1. Ảnh đầu vào được thu phóng về đúng kích thước $320 \times 320$ bằng `Bitmap.createScaledBitmap`.
2. Tách từng pixel theo đúng thứ tự kênh **R → G → B** và nạp vào `ByteBuffer` cấp phát trực tiếp (`allocateDirect`):
   * Nếu `UINT8`: ghi trực tiếp 3 byte `(R, G, B)`.
   * Nếu `FLOAT32` (dự phòng cho model không lượng tử hóa): chuẩn hóa về dải $[-1, 1]$ theo công thức $\frac{x - 127.5}{127.5}$.
3. Giải phóng ngay `Bitmap` tạm sau khi đọc pixel để tránh rò rỉ bộ nhớ (Memory Leak).

### Bước 2: Chạy suy luận (Inference)
* Khởi tạo 2 mảng kết quả `rawScores[1][19206][90]` và `rawBoxes[1][19206][4]`.
* Ánh xạ đúng vào `outputMap` theo chỉ số `scoresIdx` và `boxesIdx` đã dò được lúc khởi tạo, sau đó gọi `tflite.runForMultipleInputsOutputs(...)`.
* Bộ thông dịch được cấu hình `setNumThreads(2)` để giữ tốc độ xử lý nhanh ($15\text{–}35\text{ ms}$) mà không tranh chấp CPU với ML Kit Face Detection và MiniVision.

### Bước 3: Tự động nhận diện Logit và hàm kích hoạt Sigmoid
Một số phiên bản model xuất ra **Raw Logits** (giá trị thực từ $-\infty$ đến $+\infty$), trong khi bản khác đã đi qua hàm kích hoạt (nằm trong $[0, 1]$).
* Code tự động kiểm tra 10 phần tử đầu tiên: nếu có giá trị $< 0$ hoặc $> 1$ thì bật cờ `isLogit = true`.
* Khi `isLogit = true`, giá trị thô $x$ được chuyển thành xác suất bằng hàm Sigmoid:
  $$\sigma(x) = \frac{1}{1 + e^{-x}}$$

### Bước 4: Lọc hậu cảnh bằng chỉ số Anchor (`MIN_ANCHOR_INDEX = 14400`)
Trong kiến trúc EfficientDet-Lite0, $19\,206$ anchor được phân bố theo các tầng đặc trưng (Feature Pyramid) từ **nhỏ đến lớn**:
* **Anchor $0 \rightarrow 14\,399$ (Stride 8):** Chuyên phát hiện vật thể rất nhỏ ở xa (ví dụ: chiếc TV treo tường, màn hình máy tính hoặc kệ sách ở phía sau lưng người dùng).
* **Anchor $14\,400 \rightarrow 19\,205$ (Stride 16, 32, 64, 128):** Chuyên phát hiện vật thể cỡ vừa và lớn ở gần Camera (điện thoại, máy tính bảng, laptop đang giơ trước mặt).

Bằng cách bắt đầu vòng lặp từ `startAnchor = 14400`, hệ thống đạt được **2 lợi ích cùng lúc**:
1. **Chống báo nhầm hậu cảnh (False Positive):** Bỏ qua các thiết bị điện tử nhỏ nằm xa phía sau lưng người thật.
2. **Tăng tốc độ hậu xử lý lên 4 lần:** Chỉ phải duyệt $4\,806$ anchor thay vì toàn bộ $19\,206$ anchor.

### Bước 5: Quét có chọn lọc 4 nhãn cấm & Cắt tỉa nhanh (Fast Pruning)
Thay vì duyệt cả $90$ lớp COCO, vòng lặp chỉ kiểm tra trực tiếp 4 chỉ số lớp gian lận:

| Class ID (0-indexed) | Nhãn COCO | Mục đích chặn |
| :---: | :--- | :--- |
| `71` | `tv` | Màn hình TV, màn hình PC, máy tính bảng cỡ lớn |
| `72` | `laptop` | Màn hình máy tính xách tay |
| `76` | `cell phone` | Điện thoại di động giơ trước camera |
| `83` | `book` | Ảnh in khổ lớn, tạp chí, bìa sách có mặt người |

**Mẹo tối ưu tốc độ:** Nếu `isLogit == true` và giá trị thô `raw < -0.5f`, xác suất sau Sigmoid chắc chắn nhỏ hơn $\sigma(-0.5) \approx 0.377 < 0.45$, nên code dùng `continue` bỏ qua ngay mà không cần gọi hàm `Math.exp()`.

### Bước 6: Ra quyết định & Đồng bộ đa luồng
* Nếu xác suất cao nhất `bestScore >= SCORE_THRESHOLD` ($0.45$): ghi log tốc độ xử lý `(XXms)` và trả về `DetectionResult(true, bestLabel, bestScore, null)`.
* Cả 2 phương thức `detectSpoofObject()` và `close()` đều được đánh dấu `synchronized` để đảm bảo luồng nền không gọi `tflite.run...()` đúng lúc `onDestroy()` đang đóng model.

---

## 4. Hướng dẫn tinh chỉnh ngưỡng khi triển khai thực tế
Nếu cần điều chỉnh độ nhạy tùy theo môi trường ánh sáng hoặc loại Kiosk, bạn chỉ cần sửa 2 hằng số ở đầu file `SpoofObjectDetectorHelper.java`:

* **`SCORE_THRESHOLD` (Mặc định `0.45f`):**
  * **Giảm xuống `0.38f – 0.40f`:** Nếu muốn bắt nhạy hơn với điện thoại viền siêu mỏng (bezel-less) hoặc trong điều kiện thiếu sáng.
  * **Tăng lên `0.50f – 0.55f`:** Nếu thấy có hiện tượng báo nhầm trong môi trường phức tạp.
* **`MIN_ANCHOR_INDEX` (Mặc định `14400`):**
  * **Giữ `14400`:** Phù hợp cho khoảng cách điểm danh chuẩn ($25\text{–}50\text{ cm}$).
  * **Tăng lên `18000`:** Nếu muốn chỉ chặn khi thiết bị điện tử chiếm diện tích rất lớn sát ngay ống kính.