# HƯỚNG DẪN TÍCH HỢP: HẮT SÁNG (FLASH) 3–4 MÀU (ANDROID ↔ FASTAPI)

Tài liệu này đóng vai trò **file tích hợp** cho nhóm phát triển/review khi chuyển luồng Flash từ 2 màu cố định sang **3–4 màu ngẫu nhiên từ bộ 12 màu**, đồng bộ giữa Android (`FaceCaptureActivity.java`, `LivenessChallengeManager.java`) và Backend (`main.py`).

---

## 1. Phạm vi file 

* **Backend:** `main.py` (FastAPI + Uvicorn trên cổng `8000`).
* **Android Client:**
  * `LivenessChallengeManager.java` (gọi API challenge/verify, quản lý state machine, khóa/mở `Call` OkHttp).
  * `FaceCaptureActivity.java` (điều phối ML Kit, `LivenessLogic`, AE/AWB Lock, hiển thị màu lên `FaceOverlayView`, chụp `baseline` & `flash_files`).
  * `app/build.gradle` (bật `multiDexEnabled true`, bổ sung `okhttp3`).

---

## 2. Checklist tích hợp từng bước

### Bước 1: Cấu hình build & phụ thuộc Android

1. Trong `app/build.gradle`, bật `multiDexEnabled true` (do thêm `okhttp3` làm tổng số method vượt `65536`).
2. Sync Gradle và kiểm tra `com.squareup.okhttp3:okhttp` có mặt trong `compileClasspath`.

### Bước 2: Cấu hình mạng & `baseUrl`

1. Xác nhận IPv4 LAN của máy chạy FastAPI (`ipconfig`), ví dụ `http://192.168.2.103:8000`.
2. Đảm bảo điện thoại thật và PC cùng mạng Wi-Fi, tường lửa mở cổng `8000`.
3. Kiểm tra `LivenessChallengeManager` khởi tạo đúng `BASE_URL_LAN` (thiết bị thật) hoặc `BASE_URL_EMULATOR` (`http://10.0.2.2:8000`).
4. Đảm bảo `entity_id` và `folder` (`students` / `admins`) tồn tại trong `attendance.db` trước khi check-in.

### Bước 3: Đồng bộ luồng điều phối trong `FaceCaptureActivity.java`

1. Sau khi `livenessLogic.isCompleted()`, gọi `requestChallengeForSession()` để lấy `challenge_token`, `ttl`, `colors` (3–4 màu).
2. Khi `state == READY` và mặt nhìn thẳng ($|\text{eulerX}|, |\text{eulerY}| \le 12^\circ$):
   * Bật `lockCameraAutoExposureAndWhiteBalance(true)`.
   * Chụp & lưu `baseline` qua `setBaselineAndBeginFlash(baseFile)`.
3. Trong `onDisplayFlashColor(index, color)`:
   * Đổi màu `faceOverlayView.setMaskColor(color.androidColor)`.
   * Đợi `MIN_FLASH_DISPLAY_MS` (`250ms`) rồi mở cửa sổ chụp `flash_i.jpg` và gửi `submitFlashFrame(...)`.
4. Khi `onChallengeCompleted`:
   * Tắt `AE/AWB Lock` (`false`), reset mask màu và gọi `verifyChallengeWithServer()`.

### Bước 4: Hợp đồng `multipart/form-data` gửi lên Server

Endpoint: `POST /api/v1/verify-liveness`

| Field | Kiểu | Bắt buộc | Ghi chú |
| :--- | :--- | :---: | :--- |
| `entity_id` | Form string | Có | Phải khớp bản ghi trong `attendance.db` |
| `folder` | Form string | Có | `students` hoặc `admins` |
| `challenge_token` | Form string | Có | Token 1 lần từ `GET /api/v1/liveness/challenge` |
| `bbox_x`, `bbox_y`, `bbox_w`, `bbox_h` | Form float | Có | Chuẩn hóa $[0, 1]$ |
| `baseline_file` | File JPEG | Có | Ảnh nền trước khi nháy |
| `flash_files` | List<File JPEG> | Có | Đúng số lượng & thứ tự `colors` |
| `subject_id` | Form string | Không | Tùy chọn cho `checkin_history` |

---
