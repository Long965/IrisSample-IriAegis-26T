# TÀI LIỆU KỸ THUẬT: PHÁT HIỆN VẬT THỂ GIAN LẬN (SCREEN & BEZEL DETECTION) TRÊN ANDROID

Tài liệu này trình bày kiến trúc, logic xử lý và hướng dẫn tích hợp tính năng **Phát hiện thiết bị điện tử / vật thể lạ trước Camera** (`cell phone`, `laptop`, `tv`, `book`) vào hệ thống Liveness Detection trên Android.

---

## 1. Mục tiêu & Bài toán thực tế
Trong các tình huống gian lận điểm danh bằng cách giơ điện thoại, máy tính bảng, màn hình laptop hoặc ảnh in trước Camera Kiosk, phần viền màn hình (bezel) và thân thiết bị thường lọt vào khung hình.

Việc bổ sung lớp **Screen & Bezel Detection** giúp:
* **Chặn sớm ngay từ những giây đầu tiên** (trước cả khi người gian lận kịp hoàn thành bước chớp mắt, lắc đầu hay Flash Challenge).
* **Tăng độ tin cậy đa tầng**, bổ trợ trực tiếp cho MiniVision Passive Anti-Spoofing và Flash Challenge.

---

## 2. Tại sao chạy trực tiếp bằng TFLite Interpreter (không cài MediaPipe Tasks Vision)?
Dự án Android hiện tại đang cấu hình `minSdkVersion 19`, `compileSdkVersion 29` và đã tích hợp sẵn `org.tensorflow:tensorflow-lite:2.14.0`.
* Thư viện `com.google.mediapipe:tasks-vision` yêu cầu `minSdk >= 24` và `compileSdk >= 33`, nếu cài thêm sẽ gây xung đột biên dịch.
* Model **`efficientdet_lite0.tflite` (int8, ~4.6 MB)** của MediaPipe thực chất là file chuẩn TFLite có nhúng sẵn file nhãn `labelmap.txt` (80 nhãn COCO) bên trong metadata ZIP. Do đó, chạy trực tiếp qua `Interpreter` có sẵn vừa **không cần sửa `build.gradle`**, vừa đạt tốc độ suy luận nhanh (**15–35 ms/frame** trên CPU tầm trung).

---

## 3. Logic hoạt động của `SpoofObjectDetectorHelper.java`

### 3.1. Luồng xử lý 1 khung hình
1. **Giảm tần suất (Throttling ~2.5 FPS):** Trong `FaceCaptureActivity.onPreviewFrame()`, hàm `scheduleSpoofObjectDetection()` kiểm tra khoảng cách thời gian `OBJECT_DETECT_INTERVAL_MS = 400L`. Cứ mỗi 400ms mới lấy 1 khung hình để phân tích trên luồng nền riêng (`objectDetectorExecutor`), hoàn toàn không làm chậm luồng ML Kit Face Detection.
2. **Tiền xử lý ảnh:** Chuyển đổi mảng `NV21` sang `Bitmap`, xoay `270°` cho đúng chiều đứng của camera trước, resize về kích thước `320x320` (định dạng `UINT8` nếu model quantized).
3. **Suy luận 4 Output Tensors chuẩn SSD/EfficientDet:**
   * `outputLocations [1][25][4]`: Tọa độ hộp giới hạn `[ymin, xmin, ymax, xmax]` chuẩn hóa trong `[0..1]`.
   * `outputClasses [1][25]`: ID nhãn COCO của từng vật thể.
   * `outputScores [1][25]`: Độ tin cậy (confidence score) của từng vật thể.
   * `numDetections [1]`: Số lượng vật thể phát hiện được.
4. **Bộ lọc 3 điều kiện chống báo nhầm (False Positive Filtering):**
   Một vật thể chỉ bị coi là **gian lận** khi thỏa mãn đồng thời cả 3 điều kiện:
   * **Đúng nhãn cấm (`FORBIDDEN_LABELS`):** Thuộc tập `{"cell phone", "laptop", "tv", "book"}`.
   * **Đủ độ tin cậy (`SCORE_THRESHOLD = 0.42f`):** Loại bỏ các dự đoán nhiễu có xác suất thấp.
   * **Đủ diện tích (`MIN_AREA_RATIO = 0.04f`):** Diện tích hộp giới hạn `(xmax - xmin) * (ymax - ymin)` phải chiếm ít nhất **4% diện tích khung hình**. Điều kiện này giúp tránh khóa oan người thật khi phía sau lưng họ ở xa có TV, màn hình PC hoặc kệ sách.
5. **Hành động chặn:** Khi phát hiện vật thể gian lận, lập tức gọi `livenessLogic.fail("Phát hiện thiết bị điện tử / vật thể lạ trước Camera! (<tên_nhãn>)")` để:
   * Khóa trạng thái Liveness, hủy Flash Challenge và dừng timeout.
   * Đổi viền khung khuôn mặt sang màu **Đỏ**, hiển thị cảnh báo lên màn hình và tự động thoát sau 1.5 giây.

---

## 4. Hướng dẫn tích hợp vào dự án Android

### Bước 1: Thêm file Model vào `assets/`
Tải model `efficientdet_lite0.tflite` (int8) và đặt vào đường dẫn:
```text
app/src/main/assets/efficientdet_lite0.tflite
```
*(Có thể tải nhanh bằng PowerShell tại thư mục gốc dự án):*
```powershell
Invoke-WebRequest -Uri "https://storage.googleapis.com/mediapipe-models/object_detector/efficientdet_lite0/int8/1/efficientdet_lite0.tflite" -OutFile "app\src\main\assets\efficientdet_lite0.tflite"
```

### Bước 2: Thêm class `SpoofObjectDetectorHelper.java`
Tạo file `SpoofObjectDetectorHelper.java` trong package `com.iritech.irissample` (cùng thư mục với `AntiSpoofHelper.java`).

### Bước 3: Cập nhật `FaceCaptureActivity.java`
Thay thế bằng file `FaceCaptureActivity.java` đã hoàn thiện (gồm 4 điểm tích hợp chính):
1. Khai báo `SpoofObjectDetectorHelper` và `objectDetectorExecutor` cùng cờ `OBJECT_DETECT_INTERVAL_MS = 400L`.
2. Khởi tạo trong `onCreate()`.
3. Gọi `scheduleSpoofObjectDetection(data, camera)` trong `onPreviewFrame()`.
4. Giải phóng `spoofObjectDetector.close()` và `objectDetectorExecutor.shutdown()` trong `onDestroy()`.

---

## 5. Kịch bản kiểm thử thực tế (QA Checklist)
Mở Logcat trong Android Studio và lọc theo tag **`SpoofObjectDetector`**:

| Kịch bản test | Thao tác thực hiện | Kết quả kỳ vọng |
| :--- | :--- | :--- |
| **Test 1: Giơ điện thoại** | Giơ một chiếc điện thoại khác phát video mặt người cách camera 20–40cm | Logcat in `Phát hiện [cell phone] score=...`, app lập tức báo đỏ và khóa điểm danh |
| **Test 2: Giơ Laptop / Tablet** | Đưa màn hình laptop hoặc máy tính bảng vào trước camera | Logcat in `Phát hiện [laptop]` hoặc `[tv]`, app lập tức khóa điểm danh |
| **Test 3: Ảnh in / Sách báo** | Giơ tờ ảnh in khổ lớn / bìa sách có mặt người | Logcat in `Phát hiện [book]`, app khóa điểm danh |
| **Test 4: Người thật + Hậu cảnh** | Người thật đứng điểm danh, phía sau có laptop/TV ở xa | Không bị khóa oan do lọc `MIN_AREA_RATIO >= 0.04f`, điểm danh thành công |
| **Test 5: Hiệu năng (Latency)** | Theo dõi thời gian xử lý `(XXms)` trong Logcat | Thời gian suy luận `< 50ms`, camera preview mượt, không giật lag |