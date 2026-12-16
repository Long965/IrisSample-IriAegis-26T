# Tích hợp Hệ thống Xác thực Kép: Anti-Spoofing (MiniVision) & Deepfake Detection (6-Channel ONNX)

Tài liệu này mô tả chi tiết các thay đổi, kiến trúc luồng xử lý và hướng dẫn thiết lập để chạy tính năng phát hiện giả mạo khuôn mặt (Deepfake) song song với hệ thống Liveness & Anti-Spoofing hiện tại trên Android (`FaceCaptureActivity`).

---

## 1. Tổng quan thay đổi

Trong bản cập nhật này, hệ thống xác thực điểm danh (`MODE_CHECKIN`) được nâng cấp từ kiểm tra đơn lẻ sang **kiểm tra song song 2 lớp bảo vệ**:
1. **Lớp 1 - Passive Anti-Spoofing (MiniVision):** Phát hiện giả mạo bề mặt vật lý (ảnh in, quay lại màn hình điện thoại/máy tính).
2. **Lớp 2 - Temporal Deepfake Detection (ONNX 6-Channel):** Phân tích sự biến thiên không gian - thời gian giữa các khung hình liên tiếp để phát hiện video hoán đổi khuôn mặt (Deepfake/AI) mà Anti-Spoofing thông thường có thể bỏ qua.

### Các file chính được thêm/cập nhật:
* `DeepfakeSpoofHelper.java` *(Mới)*: Lớp quản lý nạp model ONNX, xử lý bộ đệm khung hình, tính toán tensor đầu vào 6 kênh và trả về kết quả phân loại.
* `FaceCaptureActivity.java` *(Cập nhật)*: Điều phối chạy song song 2 model trong luồng camera preview, xử lý đồng bộ trạng thái, giải phóng bộ nhớ và hiển thị chi tiết điểm số khi xác thực thất bại.

---

## 2. Yêu cầu cài đặt & Cấu hình dự án

Để build và chạy thành công nhánh code này, cần đảm bảo các thành phần sau có trong dự án:

### 2.1. Thư viện (`app/build.gradle`)
Đảm bảo trong khối `dependencies` đã khai báo thư viện **ONNX Runtime cho Android** (cùng với ML Kit Face Detection hiện có):
```gradle
dependencies {
    // ONNX Runtime chạy model Deepfake 6 kênh
    implementation 'com.microsoft.onnxruntime:onnxruntime-android:1.20.0' 
    
    // Các thư viện hiện có của dự án (ML Kit, TensorFlow Lite...)
    // ...
}
```

### 2.2. File Model trong `assets`
Kiểm tra thư mục `app/src/main/assets/` phải chứa file model ONNX tương ứng với tên file được khai báo trong `DeepfakeSpoofHelper.java` (cùng với các file model của MiniVision và MobileFaceNet).

---

## 3. Luồng hoạt động kỹ thuật (Architecture Flow)

Quá trình xác thực khuôn mặt tự động trong `FaceCaptureActivity` diễn ra theo trình tự sau:

1. **Kiểm tra khung hình & Liveness chủ động:**
   * ML Kit phát hiện khuôn mặt và kiểm tra vị trí nằm gọn trong `FaceOverlayView`.
   * Người dùng hoàn thành thử thách Liveness (chớp mắt, quay đầu, nháy đèn Flash đỏ/xanh).
   * Kiểm tra góc nghiêng khuôn mặt (`Euler X, Y <= 12°`).

2. **Xử lý song song 2 Model chống giả mạo:**
   * **Luồng MiniVision (`AntiSpoofHelper`):** Sử dụng ảnh cắt rộng (`Expanded Crop 2.7x`) để đánh giá độ chân thực bề mặt ngay lập tức.
   * **Luồng Deepfake 6 kênh (`DeepfakeSpoofHelper`):**
     * Sử dụng khung hình đã xoay và lật gương chuẩn.
     * Ghép cặp frame hiện tại với frame trước đó cách nhau **`FRAME_GAP = 4`** khung hình để tạo tensor đầu vào **6 kênh** (3 kênh RGB gốc + 3 kênh sai khác chuyển động `|curr - prev|`).
     * Thu thập đủ **`REQUIRED_SAMPLES = 6`** mẫu hợp lệ để tính xác suất giả trung bình (`meanFakeProb`).

3. **Quyết định & So khớp (`MobileFaceNet`):**
   * Chỉ khi **cả MiniVision (`isReal == true`) VÀ Deepfake (`Status.REAL`)** cùng xác nhận hợp lệ, hệ thống mới tiến hành cắt sát khuôn mặt (`Tight Crop`) để trích xuất vector đặc trưng và so khớp danh tính.
   * Nếu mất dấu khuôn mặt giữa chừng (`faces.isEmpty()`), bộ đếm mẫu Deepfake sẽ tự động `reset()` về `0/6` để tránh ghép nhầm frame cũ và mới.

---

### Bảng tra cứu ý nghĩa điểm số:

| Mô hình | Thông số in ra | Ngưỡng chuẩn | Ý nghĩa |
| :--- | :--- | :--- | :--- |
| **MiniVision** | `Real` / `Spoof` | `Real > Spoof` (theo ngưỡng model) | `Real` càng gần `1.0` càng giống người thật trước camera. |
| **Deepfake (6-ch)** | `FakeProb` (`meanFakeProb`) | **`0.6479`** (`~0.65`) | • **`< 0.6479`**: Người thật (`REAL`).<br>• **`>= 0.6479`**: Video/Ảnh giả mạo AI (`FAKE`). |

---

## 4. Lưu ý khi Test & Tích hợp tiếp theo

* **Điều kiện ánh sáng & giữ máy:** Do model Deepfake 6 kênh rất nhạy với sự thay đổi pixel giữa các frame (`|curr - prev|`), khi test người thật cần giữ điện thoại tương đối ổn định và tránh ánh sáng đèn nhấp nháy mạnh gây tăng vọt `FakeProb`.
* **Quản lý bộ nhớ:** Toàn bộ `Bitmap` trung gian (`deepfakeFrameCopy`, `tightFaceCrop`, `expandedFaceCrop`) đã được gọi `.recycle()` ngay sau khi suy luận xong và các session model được giải phóng trong `onDestroy()` của `FaceCaptureActivity`.