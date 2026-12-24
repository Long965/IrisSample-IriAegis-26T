# TÀI LIỆU NGHIÊN CỨU & KIỂM THỬ CHỐNG GIẢ LẬP LUỒNG CAMERA (STREAM INJECTION)

Tài liệu này mô tả các kỹ thuật tấn công giả lập luồng camera (Injection Attack) vào hệ thống nhận diện thực thể sống (Liveness Detection) trên Android, quy trình dựng môi trường kiểm thử (2 máy ảo + SplitCam) và cơ chế phòng thủ 4 lớp trong `StreamSecurityHelper.java`.

---

## 1. Giả lập Stream là gì? Các phương thức tấn công phổ biến

**Giả lập luồng camera (Stream Injection / Virtual Camera Attack)** là kỹ thuật kẻ tấn công đánh lừa ứng dụng bằng cách thay thế nguồn hình ảnh từ cảm biến camera vật lý bằng một luồng video/hình ảnh có sẵn (quay trước, deepfake, hoặc phát từ máy tính). Khác với tấn công trình chiếu thông thường (đưa ảnh in hoặc màn hình điện thoại khác trước camera), tấn công bơm luồng can thiệp trực tiếp ở tầng phần mềm hoặc hệ điều hành nên không bị lộ viền màn hình hay nhiễu moiré.

Các công cụ và phương thức phổ biến gồm:

1. **Emulator (Máy ảo Android):**
   * Chạy ứng dụng trên trình giả lập máy tính (Android Studio AVD, LDPlayer, BlueStacks, Nox, Genymotion).
   * Kẻ tấn công nối camera của máy ảo với phần mềm camera ảo trên Windows/macOS (như **SplitCam**, **OBS Virtual Camera**) để phát thẳng file `.mp4` vào ứng dụng.
2. **Root (Chiếm quyền quản trị tối cao):**
   * Mở khóa quyền `root` (`su`, Magisk) trên điện thoại Android thật.
   * Khi có quyền Root, kẻ tấn công có thể chỉnh sửa sâu vào hệ thống, ghi đè driver camera, ẩn dấu vết giả lập hoặc cài đặt các công cụ can thiệp bộ nhớ.
3. **Hook (Can thiệp tiến trình & API lúc chạy):**
   * Sử dụng các framework như **Xposed / LSPosed** (kết hợp module **VCAM**) hoặc **Frida** để tiêm mã (inject) trực tiếp vào tiến trình của ứng dụng.
   * Các công cụ này đánh chặn hàm đọc dữ liệu camera (`Camera` / `Camera2 API`) và tráo đổi từng khung hình (frame) trước khi ứng dụng kịp xử lý.

---

## 2. Hướng dẫn cài đặt 2 máy ảo (Android Emulator) để kiểm thử

Để kiểm thử trọn vẹn từ luồng bơm video đến các lớp bảo mật (Emulator, Root, Hook, Phần cứng Camera), cần cấu hình **2 máy ảo** trong Android Studio (*Device Manager → Create Virtual Device*):

### Máy ảo 1: `Medium_Phone` (Dùng để test SplitCam & Lớp 1 Emulator)
* **Hardware:** Chọn `Medium Phone` (có biểu tượng Google Play Store).
* **System Image:** `Google Play Intel x86_64 Atom System Image` (bản thương mại `release-keys`, không có sẵn quyền Root).
* **Mục đích:**
  * Dùng để nối với SplitCam và kiểm thử luồng bơm video vào Liveness Detection.
  * Kiểm thử **Lớp 1 (Chặn Emulator)**.

### Máy ảo 2: `Pixel 6` (Dùng để test Lớp 2 Root, Lớp 3 Hook & Lớp 4 Phần cứng)
* **Hardware:** Chọn `Pixel 6` (**KHÔNG** có biểu tượng Google Play Store ở cột Play Store).
* **System Image:** `Google APIs Intel x86_64 Atom System Image` (chọn mục **Services: Google APIs**).
* **Mục đích:** Bản `Google APIs` là bản `userdebug`, cho phép chạy lệnh `adb root` để giả lập file hệ thống của Root, cài đặt APK kiểm thử Hook và mô phỏng lỗi phần cứng Camera.

> **Lưu ý khi build APK chạy trên máy ảo `x86_64`:**
> Nếu `app/build.gradle` chỉ cấu hình `abiFilters 'armeabi-v7a', 'arm64-v8a'`, cần tạm thêm `'x86_64'` trong lúc test máy ảo, sau đó **nhớ xóa `'x86_64'`** trước khi commit/release.

---

## 3. Cách dùng SplitCam bơm video vào máy ảo Android

### Bước 1: Thiết lập nguồn video trên SplitCam
1. Mở **SplitCam** trên Windows.
2. Trong mục **Media Layers**, thêm nguồn **Video** (chọn file `.mp4` khuôn mặt có chớp mắt và xoay đầu) và bật chế độ lặp lại (Loop).
3. Chỉnh độ phân giải xuất ở mức vừa phải (ví dụ `848x480` hoặc `640x480`, 30 FPS) để tránh quá tải bộ đệm NV12 của Android Emulator.

### Bước 2: Kiểm tra danh sách Camera ảo mà Emulator nhận diện
Mở PowerShell và chạy lệnh:
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd Medium_Phone -webcam-list
```
Kết quả sẽ liệt kê các camera (ví dụ `webcam0`, `webcam1`, `webcam2`). Xác định đúng nhãn (`webcam0` hoặc `webcam1`) tương ứng với **`SplitCam (Windows Virtual Camera)`**.

### Bước 3: Khởi động máy ảo kèm Camera ảo của SplitCam
Tắt máy ảo nếu đang mở, sau đó chạy lệnh (thay `webcam0` bằng nhãn vừa kiểm tra ở Bước 2):
```powershell
& "$env:LOCALAPPDATA\Android\Sdk\emulator\emulator.exe" -avd Medium_Phone -camera-front webcam0 -camera-back webcam0 -no-snapshot-load
```

### Bước 4: Xử lý góc xoay (Orientation) khi test
* Camera ảo trên Windows xuất khung hình gốc nằm ngang (`0°`), trong khi điện thoại thật có cảm biến xoay `270°`.
* Nếu mở app thấy không nhận diện được khuôn mặt, hãy xoay ngang cả video trong SplitCam và xoay ngang màn hình máy ảo Android để góc ảnh đưa vào ML Kit khớp chuẩn.

### Kết quả thực nghiệm trước khi gắn lớp chặn:
* **Đăng ký (`MODE_REGISTER`):** Video giả lập từ SplitCam có thể chụp và lưu ảnh mẫu thành công (lỗ hổng cần chặn).
* **Điểm danh (`MODE_CHECKIN`):** Video vượt qua được Bước 1 (Định vị), Bước 2 (Chớp mắt) và Bước 3 (Lắc đầu 3D), nhưng bị **chặn ở Bước 4 (Flash Challenge)** do ánh sáng Đỏ/Xanh từ màn hình máy ảo không thể phản xạ lên khuôn mặt trong file `.mp4` quay sẵn.

---

## 4. Quy trình chạy test từng lớp bảo mật

Để kiểm thử lần lượt từng lớp mà không bị lớp đứng trước chặn mất, ta tạm thời **comment** các lớp phía trên trong `StreamSecurityHelper.checkEnvironment(this)` rồi chạy thử:

### Test Lớp 1: Chặn Máy ảo (Emulator)
* **Điều kiện:** Giữ nguyên đầy đủ 4 lớp trong `StreamSecurityHelper.java`.
* **Thực hiện:** Chạy app trên máy ảo `Medium_Phone`, bấm vào **Chụp ảnh** (`MODE_REGISTER`) hoặc **Điểm danh** (`MODE_CHECKIN`).
* **Kết quả kỳ vọng:** Màn hình camera tự đóng ngay lập tức và hiện thông báo:
  `❌ Phát hiện thiết bị giả lập (Emulator)! Không cho phép xác thực.`

### Test Lớp 2: Chặn Thiết bị Root
* **Điều kiện:** Tạm comment khối `if (isEmulator())` và chạy trên máy ảo **`Pixel 6` (Google APIs)**.
* **Thực hiện:** Mở PowerShell, dùng `adb root` tạo tệp nhị phân `su` giả lập:
  ```powershell
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" root
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" shell "touch /data/local/su && chmod 755 /data/local/su"
  ```
  Sau đó bấm **Chụp ảnh** trên app.
* **Kết quả kỳ vọng:** App đóng ngay và hiện thông báo:
  `❌ Phát hiện thiết bị đã Root! Không đảm bảo an toàn sinh trắc học.`
* **Dọn dẹp sau khi test xong:**
  ```powershell
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" shell "rm /data/local/su"
  ```

### Test Lớp 3: Chặn Hook / Công cụ Camera ảo (VCAM, Magisk, LSPosed)
* **Điều kiện:** Đã xóa `/data/local/su` ở bước trên và vẫn đang tạm comment Lớp 1.
* **Thực hiện:** Tải file APK của **Magisk Manager** (`com.topjohnwu.magisk`) hoặc **LSPosed** (`org.lsposed.manager`), kéo thả vào máy ảo `Pixel 6` để cài đặt (hoặc dùng `adb install`), sau đó mở màn hình **Chụp ảnh** trên app.
  ```powershell
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" install "D:\duong_dan_toi\Magisk.apk"
  ```
* **Kết quả kỳ vọng:** App đóng ngay và hiện thông báo:
  `❌ Phát hiện công cụ can thiệp hệ thống / Camera ảo (com.topjohnwu.magisk)!`

* **Dọn dẹp sau khi test xong:**
  ```powershell
  & "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe" uninstall com.topjohnwu.magisk
  ```
  
### Test Lớp 4: Kiểm tra Phần cứng Camera & Cảm biến
* **Điều kiện:** Tạm comment Lớp 1, 2, 3 (hoặc chạy trên máy ảo không có camera trước hợp lệ / gắn camera ngoài `LENS_FACING_EXTERNAL`). Trong Device Manager của Android Studio, bấm biểu tượng Edit (hình cây bút) của máy ảo Medium_Phone (hoặc Pixel 6) chọn tab Additional settings → mục Camera → đổi Front thành None, rồi bấm Finish
* **Kết quả kỳ vọng:** App chặn và báo lỗi thiếu cảm biến vật lý (`Accelerometer`) hoặc:
  `❌ Không tìm thấy Camera trước hợp lệ trên thiết bị.` / `Phát hiện nguồn Camera ngoài / Camera ảo!`

> **Quan trọng:** Sau khi hoàn tất kiểm thử cả 4 lớp, phải **mở lại (bỏ comment) toàn bộ 4 lớp** và kiểm thử lại trên **điện thoại Android thật** để đảm bảo không chặn nhầm người dùng hợp lệ.

---

## 5. Logic hoạt động của `StreamSecurityHelper.java` và cách tích hợp chặn

### 5.1. Kiến trúc phòng thủ 4 lớp trong `StreamSecurityHelper.java`

File `StreamSecurityHelper.java` cung cấp phương thức tĩnh `checkEnvironment(Context context)` trả về đối tượng `SecurityCheckResult (isSafe, reason)` đi qua 4 lớp kiểm tra tuần tự:

| Lớp | Hàm xử lý | Logic phát hiện |
| :--- | :--- | :--- |
| **Lớp 1: Chặn Máy ảo** | `isEmulator()` | 1. Kiểm tra thông số `android.os.Build` (`FINGERPRINT`, `MODEL`, `MANUFACTURER`, `PRODUCT`, `HARDWARE`, `BOARD`) tìm các dấu hiệu của trình giả lập (`generic`, `goldfish`, `ranchu`, `sdk_gphone`, `vbox`, `nox`, `bluestacks`, `ldplayer`, `genymotion`).<br>2. Quét các file hệ thống đặc trưng của QEMU/VirtualBox (`/dev/qemu_pipe`, `/dev/socket/qemud`, `/system/bin/qemu-props`, `/dev/vboxguest`...). |
| **Lớp 2: Chặn Root** | `isRooted()` | 1. Kiểm tra `Build.TAGS` xem có chứa `test-keys` (ROM tùy biến/không chính thức) hay không.<br>2. Quét danh sách các đường dẫn chứa tệp nhị phân `su` và thư mục Magisk (`/system/bin/su`, `/system/xbin/su`, `/sbin/su`, `/data/local/su`, `/data/adb/magisk`...). |
| **Lớp 3: Chặn Hook & VCAM** | `detectHookOrVirtualCam()` | 1. Dùng `PackageManager` quét danh sách các ứng dụng can thiệp hệ thống và camera ảo đã cài trên máy (`com.example.vcam`, `org.lsposed.manager`, `de.robv.android.xposed.installer`, `com.topjohnwu.magisk`, `com.saurik.substrate`...).<br>2. Đọc tệp bản đồ bộ nhớ tiến trình `/proc/self/maps` để phát hiện các thư viện đang tiêm trực tiếp vào RAM của app (`frida`, `xposed`, `lsposed`, `substrate`). |
| **Lớp 4: Phần cứng & Cảm biến** | `checkCameraAndSensors()` | 1. Kiểm tra sự tồn tại của cảm biến gia tốc vật lý (`Sensor.TYPE_ACCELEROMETER`) qua `SensorManager`.<br>2. Dùng `Camera2 API` (`CameraManager`) duyệt danh sách camera: nếu phát hiện nguồn `LENS_FACING_EXTERNAL` (camera USB/camera ảo ngoài) hoặc không có `LENS_FACING_FRONT` hợp lệ sẽ lập tức chặn. |

### 5.2. Cơ chế chặn ngay từ cửa trong `FaceCaptureActivity.java`

Lớp kiểm tra được đặt **ngay đầu hàm `onCreate()`** (ngay sau `setContentView()`), trước khi ứng dụng khởi tạo Camera, tăng độ sáng màn hình hay nạp model AI (ML Kit / TensorFlow Lite):

```java
StreamSecurityHelper.SecurityCheckResult secResult = StreamSecurityHelper.checkEnvironment(this);
if (!secResult.isSafe) {
    Toast.makeText(this, "❌ " + secResult.reason, Toast.LENGTH_LONG).show();
    Intent result = new Intent();
    result.putExtra(RESULT_FACE_MATCHED, false);
    setResult(RESULT_OK, result);
    finish();
    return;
}
```

**Tác dụng của cách chặn này:**
* **Chặn triệt để cả 2 chế độ:** Bảo vệ đồng thời cả màn hình **Đăng ký khuôn mặt (`MODE_REGISTER`)** lẫn **Điểm danh (`MODE_CHECKIN`)**.
* **Đóng luồng tức thì:** Khi phát hiện bất kỳ dấu hiệu bất thường nào từ 1 trong 4 lớp, Activity trả về `RESULT_FACE_MATCHED = false` và gọi `finish(); return;`, không cho phép kẻ tấn công mở camera hay tương tác với quy trình Liveness.