# HƯỚNG DẪN TÍCH HỢP CODE & API: CHỐNG GIẢ LẬP STREAM TRÊN WEB

Tài liệu này hướng dẫn tích hợp trọn vẹn **4 lớp bảo mật chống giả lập luồng Camera (Web Stream Spoofing)** vào hệ thống Liveness Detection trên nền tảng **Web (JavaScript)** và **Backend Python (FastAPI)**.

---

## 1. Kiến trúc 4 lớp phòng thủ

| Lớp | Vị trí | Cơ chế bảo vệ | Tấn công bị chặn |
| :--- | :--- | :--- | :--- |
| **Lớp 1** | `stream_security.js` | Kiểm tra tên thiết bị (`track.label`) và định danh phần cứng (`deviceId`) | OBS Virtual Camera, ManyCam, Iriun, DroidCam, file video giả lập (`.y4m`, `.mp4`) |
| **Lớp 2** | `stream_security.js` | Kiểm tra `navigator.webdriver` và tính toàn vẹn `[native code]` của `getUserMedia` (cả Instance lẫn Prototype) | Selenium/Puppeteer Bot, chèn mã JS Hook qua F12 Console hoặc Extension |
| **Lớp 3** | `main.py` + `liveness.js` | **Challenge Token dùng 1 lần** (`TTL = 35s`) qua `GET /api/v1/liveness/challenge` | Gọi thẳng API bằng Postman/cURL, tấn công phát lại (Replay Attack) |
| **Lớp 4** | `main.py` | So sánh độ lệch pixel trung bình (`cv2.absdiff`) giữa 3 khung hình Baseline / Red / Blue | Luồng ảnh tĩnh, đóng băng khung hình hoặc lặp ảnh giả lập |

---

## 2. Tích hợp Frontend (JavaScript & HTML)

### Bước 1: Nhúng file trong `templates/index.html`
Đảm bảo `stream_security.js` được nạp **trước** `liveness.js` ở cuối thẻ `<body>`:

```html
<script src="/static/js/stream_security.js"></script>
<script src="/static/js/liveness.js"></script>
```

### Bước 2: Hoàn thiện `static/js/stream_security.js`
Kiểm tra đầy đủ Camera ảo, WebDriver và JS Hook trên cả `navigator.mediaDevices.getUserMedia` lẫn `MediaDevices.prototype.getUserMedia`:

```javascript
const VIRTUAL_CAM_KEYWORDS = [
    "virtual", "obs", "splitcam", "manycam", "snap camera",
    "iriun", "droidcam", "epoccam", "xsplit", "youcam",
    "fake", "dummy", "screen", "capture", "ndi", "vcam", "webcamoid",
    ".y4m", ".mjpeg", ".mp4", ".avi", ".mkv", "file_device"
];

function checkWebStreamSecurity(mediaStream) {
    // Lớp 1: Kiểm tra luồng & tên thiết bị Camera ảo (Device Label)
    if (!mediaStream) {
        return { isSafe: false, reason: "Không tìm thấy luồng Camera hợp lệ." };
    }
    const videoTracks = mediaStream.getVideoTracks();
    if (!videoTracks || videoTracks.length === 0) {
        return { isSafe: false, reason: "Không có Video Track từ Camera." };
    }

    const track = videoTracks[0];
    const label = (track.label || "").toLowerCase();

    for (const kw of VIRTUAL_CAM_KEYWORDS) {
        if (label.includes(kw)) {
            return {
                isSafe: false,
                reason: `Phát hiện Camera ảo / Giả lập luồng (${track.label})!`
            };
        }
    }

    const settings = track.getSettings ? track.getSettings() : {};
    if (!settings.deviceId) {
        return { isSafe: false, reason: "Nguồn Camera không có định danh phần cứng hợp lệ." };
    }

    // Lớp 2: Chặn Bot/Selenium & JS Hook ghi đè getUserMedia (cả Instance & Prototype)
    if (navigator.webdriver) {
        return { isSafe: false, reason: "Phát hiện trình duyệt tự động hóa (WebDriver/Bot)!" };
    }

    try {
        const instanceFn = navigator.mediaDevices && navigator.mediaDevices.getUserMedia;
        const protoFn = window.MediaDevices && MediaDevices.prototype.getUserMedia;

        const isInstanceHooked = !instanceFn || !Function.prototype.toString.call(instanceFn).includes("[native code]");
        const isProtoHooked = protoFn && !Function.prototype.toString.call(protoFn).includes("[native code]");
        const isOverriddenOwnProp = navigator.mediaDevices && Object.prototype.hasOwnProperty.call(navigator.mediaDevices, "getUserMedia");

        if (isInstanceHooked || isProtoHooked || isOverriddenOwnProp) {
            return { isSafe: false, reason: "Phát hiện can thiệp mã nguồn trình duyệt (JS Hook)!" };
        }
    } catch (e) {
        return { isSafe: false, reason: "Không thể xác minh tính toàn vẹn của Camera API." };
    }

    return { isSafe: true, reason: "An toàn", cameraLabel: track.label };
}
```

### Bước 3: Tích hợp vào 4 điểm chốt trong `static/js/liveness.js`
1. **Lúc vừa mở Camera (`DOMContentLoaded`):** Lưu `activeMediaStream = stream;` và gọi `checkWebStreamSecurity(stream)`. Nếu không an toàn thì dừng toàn bộ track và vô hiệu hóa nút `btn-checkin`, `btn-register`.
2. **Lúc bấm `Check-in Liveness` (`startCheckinMode`):**
   * Gọi lại `checkWebStreamSecurity(activeMediaStream)`.
   * Gọi `GET /api/v1/liveness/challenge` để xin `currentChallengeToken` dùng 1 lần.
3. **Liên tục trong lúc đang xác thực (`scheduleWebObjectDetection`, chu kỳ $500\text{ ms}$):**
   Chèn đoạn kiểm tra này ngay đầu hàm để chặn trường hợp người dùng mở F12 và hook API **sau khi đã bấm Check-in**:
   ```javascript
   if (typeof checkWebStreamSecurity === 'function') {
       const sec = checkWebStreamSecurity(activeMediaStream);
       if (!sec.isSafe) {
           await failLiveness(sec.reason);
           return;
       }
   }
   ```
4. **Lúc gửi kết quả Flash (`triggerEdgeFlashChallenge`):** Đính kèm `formData.append("challenge_token", currentChallengeToken || "");` vào request `POST /api/v1/verify-liveness`, sau đó đặt lại `currentChallengeToken = null;` ngay khi nhận phản hồi.

---

## 3. Đặc tả API Backend (`main.py`)

### 3.1. Cấp Challenge Token dùng 1 lần
* **Endpoint:** `GET /api/v1/liveness/challenge`
* **Chức năng:** Dọn dẹp các token quá hạn ($> 35\text{s}$), sinh `UUID v4` mới lưu vào bộ nhớ `ACTIVE_CHALLENGES` với trạng thái `used: False`.
* **Response (`200 OK`):**
```json
{
  "success": true,
  "challenge_token": "550e8400-e29b-41d4-a716-446655440000",
  "ttl": 35
}
```

### 3.2. Xác thực Liveness kèm chốt chặn Token & Ảnh tĩnh
* **Endpoint:** `POST /api/v1/verify-liveness`
* **Tham số bảo mật bổ sung (`multipart/form-data`):**
  * `challenge_token` (`string`): Token nhận được từ `/api/v1/liveness/challenge`.
  * `baseline_file`, `red_flash_file`, `blue_flash_file`: 3 khung hình chụp trong chu kỳ Flash.
* **Logic kiểm tra phía Server:**
  1. **Kiểm tra Challenge Token (Lớp 3):** Nếu token không tồn tại, đã sử dụng (`used == True`) hoặc quá hạn $35\text{s}$ → ghi log `FAILED` và trả về `HTTP 403 Forbidden`. Nếu hợp lệ → lập tức đánh dấu `used = True`.
  2. **Kiểm tra luồng ảnh tĩnh (Lớp 4):** Tính `diff_rb = mean(absdiff(img_base, img_red))` và `diff_bb = mean(absdiff(img_base, img_blue))`. Nếu `diff_rb < 0.5` hoặc `diff_bb < 0.5` → từ chối với lý do `"Phát hiện luồng ảnh tĩnh / lặp khung hình giả lập!"`.

### 3.3. Ghi nhận nhật ký lỗi từ Client
* **Endpoint:** `POST /api/v1/log-client-fail`
* **Tham số (`multipart/form-data`):** `entity_id`, `folder`, `reason`.
* **Chức năng:** Lưu lại các trường hợp bị chặn ngay từ trình duyệt (Camera ảo, JS Hook, WebDriver) vào bảng `liveness_logs` với trạng thái `FAILED`.

---

## 4. Kịch bản kiểm thử (QA Checklist)

| Bài test | Thao tác thực hiện | Kết quả kỳ vọng |
| :--- | :--- | :--- |
| **Test 1: JS Hook trước khi Check-in** | Mở `F12` → Console, chạy `navigator.mediaDevices.getUserMedia = async () => null;` rồi bấm **Check-in Liveness** | Chặn ngay lập tức, hiện thông báo `"Phát hiện can thiệp mã nguồn trình duyệt (JS Hook)!"` và ghi log `FAILED` |
| **Test 2: JS Hook giữa lúc Check-in** | Bấm **Check-in Liveness**, sau đó chạy lệnh ghi đè trên trong Console | Bị phát hiện và khóa luồng trong vòng $\le 0.5\text{s}$ |
| **Test 3: Camera ảo (OBS / ManyCam)** | Chọn nguồn Camera là OBS Virtual Camera rồi tải lại trang | Khóa Camera ngay khi tải trang, vô hiệu hóa nút Check-in & Đăng ký |
| **Test 4: Postman / Replay Attack** | Gọi thẳng `POST /api/v1/verify-liveness` không có token hoặc dùng lại token cũ | Trả về `403 Forbidden` kèm thông báo chặn Replay/Direct API |
| **Test 5: Luồng ảnh tĩnh** | Gửi 3 file ảnh giống hệt nhau vào `baseline_file`, `red_flash_file`, `blue_flash_file` | Bị chặn ở Lớp 4 (`diff < 0.5`), trả về `success: false` |