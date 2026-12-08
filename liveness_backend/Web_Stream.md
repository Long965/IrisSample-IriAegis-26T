# TÀI LIỆU NGHIÊN CỨU & KIỂM THỬ CHỐNG GIẢ LẬP LUỒNG CAMERA TRÊN WEB (PYTHON FASTAPI)

Tài liệu này mô tả các kỹ thuật tấn công giả lập luồng camera (Stream Injection) vào hệ thống nhận diện thực thể sống (Liveness Detection) trên nền tảng Web (`liveness_backend`), hướng dẫn thực hiện tấn công mẫu và cơ chế phòng thủ 4 lớp kết hợp giữa Frontend JavaScript (`stream_security.js`) và Backend Python (`main.py`).

---

## 1. Giả lập Stream trên Web là gì? Các phương thức tấn công phổ biến

Trên môi trường Web, việc giả lập luồng camera dễ thực hiện hơn trên Android vì trình duyệt chạy trên máy tính cá nhân (PC) và người dùng có toàn quyền can thiệp vào giao diện thông qua DevTools (`F12`) hoặc các công cụ gọi API trực tiếp.

4 phương thức tấn công phổ biến nhất gồm:

1. **Virtual Camera (Camera ảo — SplitCam / OBS Virtual Camera):**
   * Kẻ tấn công dùng phần mềm tạo webcam ảo trên Windows/macOS để phát file `.mp4` (hoặc Deepfake) rồi chọn làm nguồn camera mặc định trong trình duyệt.
2. **Chrome Fake Media Stream (Cờ ẩn của trình duyệt):**
   * Khởi chạy Chrome qua dòng lệnh với tham số `--use-fake-device-for-media-stream` và `--use-file-for-fake-video-capture` để ép trình duyệt đọc thẳng file video làm webcam mà không cần cài phần mềm ngoài.
3. **JS Hook & Automation (Can thiệp mã nguồn / Bot):**
   * Mở `F12` (Console) hoặc dùng Extension để ghi đè hàm `navigator.mediaDevices.getUserMedia`, trả về luồng giả từ `<canvas>` hoặc `<video>` ẩn; hoặc dùng Selenium/Puppeteer (`navigator.webdriver`) để tự động hóa tấn công.
4. **Direct API Replay (Gọi thẳng API Backend bằng Postman / Script):**
   * Bỏ qua hoàn toàn giao diện Web và các bước chớp mắt/lắc đầu, dùng Postman hoặc Python `requests` gửi trực tiếp 3 ảnh tĩnh vào endpoint `POST /api/v1/verify-liveness`.

---

## 2. Hướng dẫn thực hiện tấn công mẫu (Trước khi gắn lớp chặn)

Khởi chạy server FastAPI (`python main.py`) tại `http://localhost:8000` và thực hiện các kịch bản sau để ghi nhận lỗ hổng ban đầu:

### Kịch bản 1: Bơm video qua SplitCam
1. Mở **SplitCam**, thêm nguồn **Video** (file `.mp4` khuôn mặt có chớp mắt và xoay đầu) và bật chế độ lặp lại (**Loop**).
2. Trên Chrome, truy cập `chrome://settings/content/camera` và đổi Camera mặc định sang **`SplitCam (Windows Virtual Camera)`**.
3. Truy cập `http://localhost:8000`:
   * **Đăng ký (`Chụp Đăng ký`):** Web chấp nhận luồng từ SplitCam và lưu ảnh mẫu thành công mà không có cảnh báo.
   * **Điểm danh (`Check-in Liveness`):** Video vượt qua Bước 1 (Định vị), Bước 2 (Chớp mắt), Bước 3 (Lắc đầu 3D) và chỉ bị chặn ở Bước 4 (Flash Challenge Đỏ/Xanh).

### Kịch bản 2: Bơm video bằng cờ ẩn của Chrome
1. Đóng toàn bộ tiến trình Chrome đang chạy.
2. Mở PowerShell và chạy lệnh:
   ```powershell
   & "C:\Program Files\Google\Chrome\Application\chrome.exe" `
   --user-data-dir="C:\temp\chrome_fake_2" `
   --use-fake-device-for-media-stream `
   --use-fake-ui-for-media-stream `
   --use-file-for-fake-video-capture="D:\video_test.y4m" `
   "http://localhost:8000"     
   ```
   *tạo file y4m*
      ```powershell
   python -c "
   import cv2
   cap = cv2.VideoCapture(r'D:\duong_dan\video_goc.mp4')
   w, h = 640, 480
   with open(r'D:\video_test.y4m', 'wb') as f:
      f.write(f'YUV4MPEG2 W{w} H{h} F30:1 Ip A0:0 C420jpeg\n'.encode())
      while True:
         ret, frame = cap.read()
         if not ret: break
         frame = cv2.resize(frame, (w, h))
         yuv = cv2.cvtColor(frame, cv2.COLOR_BGR2YUV_I420)
         f.write(b'FRAME\n' + yuv.tobytes())
   cap.release()
   print('Xong! Da tao D:\\video_test.y4m')
   "
   ```

3. Trình duyệt sẽ tự động cấp thiết bị ảo mang tên `fake_device_0` vào khung hình.

### Kịch bản 3: Ghi đè `getUserMedia` (JS Hook)
1. Mở `http://localhost:8000`, nhấn `F12` → chọn tab **Console**.
2. Dán lệnh ghi đè hàm hệ thống của trình duyệt:
   ```javascript
   navigator.mediaDevices.getUserMedia = async () => null;
   ```

### Kịch bản 4: Gọi thẳng API bằng Postman (Bỏ qua Frontend)
1. Mở **Postman**, tạo request `POST http://localhost:8000/api/v1/verify-liveness`.
2. Chọn **Body → form-data** với các trường:

   | Key | Kiểu (cạnh Key) | Value |
   | :--- | :--- | :--- |
   | `entity_id` | `Text` | Mã sinh viên đã có ảnh mẫu trong DB (ví dụ: `SV001`) |
   | `folder` | `Text` | `students` |
   | `challenge_token` | `Text` | *(Xem 2 bước bấm Send bên dưới)* |
   | `baseline_file` | **`File`** | Bấm **Select Files**, chọn 1 ảnh `.jpg` có sẵn trên máy |
   | `red_flash_file` | **`File`** | Bấm **Select Files**, chọn **cùng** tấm ảnh `.jpg` ở trên |
   | `blue_flash_file` | **`File`** | Bấm **Select Files**, chọn **cùng** tấm ảnh `.jpg` ở trên |

3. Bấm **Send** → Server vẫn tiếp nhận và xử lý mà không kiểm tra phiên xác thực hay ảnh trùng lặp.

---

## 3. Kiến trúc phòng thủ 4 lớp cho Web & FastAPI

Vì mã JavaScript phía trình duyệt luôn có thể bị chỉnh sửa, hệ thống áp dụng nguyên tắc: **Frontend chặn sớm (Lớp 1 & 2) + Backend Python kiểm chứng bắt buộc (Lớp 3 & 4)**.

| Lớp bảo vệ | Vị trí triển khai | Cơ chế kỹ thuật | Mục tiêu ngăn chặn |
| :--- | :--- | :--- | :--- |
| **Lớp 1** | `static/js/stream_security.js` | Quét `MediaStreamTrack.label` theo danh sách từ khóa camera ảo (`splitcam`, `obs`, `virtual`, `fake`, `vcam`...) & kiểm tra `settings.deviceId`. | SplitCam, OBS Virtual Camera, ManyCam, Chrome Fake Device. |
| **Lớp 2** | `static/js/stream_security.js` | Kiểm tra `navigator.webdriver` và xác minh `Function.prototype.toString.call(getUserMedia)` phải chứa `[native code]`. | Selenium/Puppeteer Bot, JS Hook qua DevTools (`F12`) hoặc Extension. |
| **Lớp 3** | `main.py` (`/api/v1/liveness/challenge`) | Cấp **Challenge Token** (`UUID`) dùng 1 lần, có thời hạn ngắn (`35 giây`). Mọi request tới `/api/v1/verify-liveness` bắt buộc phải kèm token hợp lệ. | Postman, cURL, Replay Attack (gửi lại gói tin cũ). |
| **Lớp 4** | `main.py` (`/api/v1/verify-liveness`) | Tính sai khác từng pixel (`cv2.absdiff`) giữa `img_base`, `img_red`, `img_blue` (< 0.5 là ảnh tĩnh) kết hợp Flash Challenge & MiniVision Anti-Spoofing. | Luồng ảnh tĩnh (Frozen Stream), video phát lại không có phản xạ ánh sáng Flash. |

---

## 4. Quy trình chạy test đối chiếu từng lớp bảo mật (Sau khi tích hợp)

Sau khi tích hợp `stream_security.js`, cập nhật `liveness.js`, `index.html` và `main.py`, tiến hành kiểm thử lần lượt từng lớp:

### Test Lớp 1: Chặn Camera ảo (SplitCam / Chrome Fake Device)
* **Thực hiện:** Chọn Camera mặc định là **SplitCam** (hoặc mở Chrome bằng cờ `--use-fake-device-for-media-stream`), sau đó tải lại `http://localhost:8000`.
* **Kết quả kỳ vọng:** Luồng video bị ngắt ngay lập tức, khung Oval chuyển đỏ, khóa nút **Check-in Liveness** & **Chụp Đăng ký**, hiện cảnh báo:
  `❌ Phát hiện Camera ảo / Giả lập luồng (SplitCam (Windows Virtual Camera))!`

### Test Lớp 2: Chặn JS Hook / Bot
* **Thực hiện:** Dùng webcam thật mở `http://localhost:8000`, mở `F12` → Console chạy:
  ```javascript
  navigator.mediaDevices.getUserMedia = async () => null;
  ```
  Sau đó bấm **Check-in Liveness**.
* **Kết quả kỳ vọng:** Hệ thống chặn ngay lập tức và ghi log lỗi:
  `❌ Phát hiện can thiệp mã nguồn trình duyệt (JS Hook)!`

### Test Lớp 3: Chặn gọi thẳng API (Postman / Replay Attack)
* **Thực hiện:** Gửi request `POST http://localhost:8000/api/v1/verify-liveness` từ Postman **không kèm `challenge_token`** hoặc dùng lại token đã sử dụng trước đó.
* **Kết quả kỳ vọng:** Server trả về HTTP `403 Forbidden`:
  `❌ Phiên xác thực không hợp lệ hoặc đã hết hạn (Chặn Replay/Direct API)!`

### Test Lớp 4: Chặn luồng ảnh tĩnh (Static Frame)
* **Thực hiện:** Gọi `GET /api/v1/liveness/challenge` lấy token hợp lệ, sau đó dùng Postman gửi **cùng 1 file ảnh** cho cả 3 trường `baseline_file`, `red_flash_file`, `blue_flash_file`.
* **Kết quả kỳ vọng:** Server phát hiện `mean(absdiff) < 0.5` và từ chối ngay:
  `❌ Phát hiện luồng ảnh tĩnh / lặp khung hình giả lập!`

### Test Kiểm chứng trên Thiết bị thật (Regression Test)
* **Thực hiện:** Đổi lại webcam thật (ví dụ `ACER HD User Facing`) trong cài đặt Chrome, reload trang `http://localhost:8000` và thực hiện đăng ký + điểm danh bình thường.
* **Kết quả kỳ vọng:** Cả 4 lớp trả về hợp lệ, xác thực thành công và lưu log `PASSED` vào `attendance.db`.

---

## 5. Bảng tổng hợp kết quả kiểm thử (Trước & Sau)

| Kịch bản tấn công | Trước khi bảo mật | Sau khi bảo mật (4 lớp) |
| :--- | :--- | :--- |
| **SplitCam / OBS (Đăng ký mặt)** | Lưu được ảnh mẫu giả lập | **Chặn tại Lớp 1** ngay khi mở trang |
| **Chrome Fake Video Flag** | Nhận `fake_device_0` bình thường | **Chặn tại Lớp 1** ngay khi mở trang |
| **JS Hook `getUserMedia` (`F12`)** | Có thể tráo luồng từ `<canvas>` | **Chặn tại Lớp 2** (`[native code]` check) |
| **Postman gọi thẳng API** | Server vẫn xử lý ảnh gửi lên | **Chặn tại Lớp 3** (HTTP `403` - Thiếu/Hết hạn Token) |
| **Gửi 3 ảnh tĩnh giống nhau** | Chỉ bị chặn ở bước tính Flash | **Chặn sớm tại Lớp 4** (`absdiff < 0.5`) |