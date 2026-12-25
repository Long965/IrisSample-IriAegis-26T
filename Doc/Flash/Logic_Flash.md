# GIẢI THÍCH LOGIC & CÁCH HOẠT ĐỘNG: Hắt sáng (Flash) 3–4 màu ngẫu nhiên từ bộ 12 màu

Tài liệu này phân tích chi tiết kiến trúc, cấu trúc dữ liệu/API và luồng xử lý của tính năng **Chống giả mạo bằng ánh sáng màn hình (Multi-Color Screen Flash Liveness)** — nâng cấp từ 2 màu cố định (Đỏ / Xanh dương) sang **3–4 màu ngẫu nhiên từ bộ 12 màu** do Server điều phối (`main.py`) và Client thực thi (`LivenessChallengeManager.java`, `FaceCaptureActivity.java`).

---

## 1. Vai trò & Kiến trúc tổng quan

Trong hệ thống điểm danh, cơ chế Flash 3–4 màu hoạt động như một **lớp phòng thủ chủ động dựa trên thử thách–phản hồi (Challenge–Response)** chạy ngay sau khi người dùng hoàn tất chớp mắt/quay đầu:

* **Đầu vào:** Ảnh nền trước khi nháy (`baseline_file`), chuỗi $3\text{–}4$ ảnh chụp tương ứng từng màu (`flash_files`), tọa độ khuôn mặt chuẩn hóa (`bbox_x`, `bbox_y`, `bbox_w`, `bbox_h`) và mã phiên dùng 1 lần (`challenge_token`).
* **Thành phần xử lý:** Backend FastAPI (`main.py`) sinh thử thách và chấm điểm phản xạ quang học; Android Client (`LivenessChallengeManager.java`) quản lý vòng đời phiên, khóa AE/AWB camera và gửi ảnh xác thực.
* **Đầu ra:** JSON kết quả cho biết vượt qua hay không (`success`, `is_matched`), thông điệp lý do (`message`) và các chỉ số AI/quang học (`metrics.shift_score`, `real_score`, `spoof_score`, `deepfake_score`, `match_similarity`).

Thay vì nháy 2 màu Đỏ/Xanh dương cố định ở client (dễ bị đoán trước thứ tự và giả lập bằng video), việc để Server sinh ngẫu nhiên 3–4 màu kèm token có thời hạn giúp chống **Replay Attack** và **Postman/Direct API Attack**.

---

## 2. Cấu trúc Dữ liệu & API Contract

### 2.1. Bộ 12 màu & Bảng xung đột màu (`FLASH_COLORS_12`, `FLASH_COLOR_CONFLICTS`)

* **12 màu chuẩn:** `red`, `orange`, `yellow`, `lime`, `green`, `teal`, `cyan`, `sky`, `blue`, `indigo`, `purple`, `magenta`.
* **Cấu trúc mỗi màu:** `{ "id", "name", "hex", "rgb": [R, G, B] }`.
* **Cơ chế chống trùng sắc độ:** Mỗi màu ánh xạ sang tập các màu lân cận bị chặn (ví dụ: `red` xung đột với `orange` và `magenta`) để đảm bảo các màu trong cùng 1 phiên đủ tương phản về quang phổ.

### 2.2. API 1: Cấp Challenge (`GET /api/v1/liveness/challenge`)

* **Tham số Query:** `entity_id` (tùy chọn).
* **Lưu trữ phiên:** Lưu trong RAM (`ACTIVE_CHALLENGES[token]`) với `TTL = 65` giây (`CHALLENGE_TTL_SECONDS`).
* **Đầu ra JSON:** `{ "success": true, "challenge_token": "<uuid>", "ttl": 65, "colors": [...] }`.

### 2.3. API 2: Xác thực phiên (`POST /api/v1/verify-liveness`)

* **Định dạng:** `multipart/form-data`.
* **Các trường dữ liệu:**
  * `entity_id` (bắt buộc), `folder` (`students` / `admins`), `subject_id` (tùy chọn), `challenge_token`.
  * `bbox_x`, `bbox_y`, `bbox_w`, `bbox_h` (giá trị chuẩn hóa trong $[0, 1]$).
  * `baseline_file` (1 ảnh nền), `flash_files` (danh sách ảnh đúng thứ tự và số lượng `colors`).
  * *(Tương thích ngược)*: `red_flash_file`, `blue_flash_file` nếu client cũ không gửi `flash_files`.
  * *(Tùy chọn)*: `deepfake_frames` phục vụ model Deepfake 6 kênh.

---

### Bước 1: Sinh thử thách ngẫu nhiên (`select_random_flash_colors`)

1. Server chọn ngẫu nhiên `target_count` $\in \{3, 4\}$.
2. Xáo trộn (`shuffle`) danh sách 12 màu chuẩn.
3. Lần lượt lấy màu có `id` không nằm trong tập `blocked`; mỗi khi chọn một màu, đưa toàn bộ màu lân cận trong `FLASH_COLOR_CONFLICTS` vào `blocked`.
4. Nếu nhánh shuffle hẹp không đủ số lượng, dùng fallback an toàn `[red, green, blue][:target_count]`.

### Bước 2: Điều phối máy trạng thái phía Android (`LivenessChallengeManager.java`)

Khi `livenessLogic.isCompleted()`, `FaceCaptureActivity` gọi `requestFlashChallenge()` và đi qua các trạng thái:

* `IDLE` $\rightarrow$ `READY`: Đã nhận `challenge_token`, `ttl`, `colors[]`, chờ mặt nhìn thẳng ($|\text{eulerX}|, |\text{eulerY}| \le 12^\circ$).
* `READY` $\rightarrow$ `FLASHING`: Khóa cân bằng sáng/trắng phần cứng (`AE/AWB Lock = true`) và lưu ảnh `baseline`.
* `FLASHING` $\leftrightarrow$ `CAPTURING_COLOR`: Hiển thị từng màu lên `faceOverlayView`, chờ ổn định tối thiểu `MIN_FLASH_DISPLAY_MS = 250ms` mới mở cửa sổ chụp `flash_i.jpg`.
* `COMPLETED`: Khi đủ số ảnh `flash_files`, mở khóa `AE/AWB` và gọi `verifyCurrentSession(...)`.
* `EXPIRED` / `ERROR`: Tự động dọn file ảnh tạm và reset phiên nếu quá hạn TTL hoặc mất khuôn mặt.

### Bước 3: Các lớp phòng thủ tiền xử lý trên Server (`verify_liveness`)

Trước khi chấm điểm Flash, server lần lượt kiểm tra:

1. **Tài khoản trong `attendance.db`:** Không tìm thấy `entity_id` trong `folder` trả `HTTP 404`.
2. **Challenge Token dùng 1 lần:** Token phải tồn tại, `used == False`, chưa quá `65s`, khớp `entity_id` và thời gian hoàn thành $\ge 1.2\text{s}$. Sau đó đánh dấu `used = True`.
3. **Đồng nhất khung hình:** `len(flash_imgs) == len(expected_colors)` và cùng kích thước `shape` với `img_base`.
4. **Chống ảnh tĩnh / đóng băng:**
   * `mean(absdiff(img_base, img_f)) >= 0.5`
   * `mean(absdiff(prev_img, img_f)) >= 0.35`
5. **Phát hiện vật thể gian lận:** Chạy `spoof_object_detector.detect_spoof_object(img_base)`.

### Bước 4: Đánh giá phản xạ ánh sáng đa màu (`evaluate_multicolor_flash_cycle`)

1. **Tách vùng lấy mẫu:** Trích xuất giá trị RGB trung bình ở vùng lõi khuôn mặt (`extract_face_core_rgb`) và vùng phông nền xung quanh (`extract_background_rgb`) cho ảnh `baseline` và từng ảnh `flash`.
2. **Chặn độ chói bất thường:** Tính độ sáng $Y = 0.299R + 0.587G + 0.114B$. Nếu toàn bộ frame Flash đều có $Y > 240.0$, từ chối do nghi đèn nền màn hình quá chói.
3. **Chiếu vector biến thiên màu:** Chuẩn hóa hướng màu kỳ vọng đã trừ trung bình:

   $$
   \hat{d} = \frac{c - \bar{c}}{\|c - \bar{c}\|_2}
   $$

   Sau đó tính độ dịch chuyển màu trên mặt và nền theo hướng $\hat{d}$:

   $$
   \text{face\_proj} = (\text{RGB}_{\text{face}} - \text{RGB}_{\text{base\_face}}) \cdot \hat{d}
   $$

   $$
   \text{bg\_proj} = (\text{RGB}_{\text{bg}} - \text{RGB}_{\text{base\_bg}}) \cdot \hat{d}
   $$
4. **Phân loại từng màu & phát hiện giả lập môi trường:**
   * **Nghi giả lập toàn cục (`global_spoof_count`):** `bg_proj > 3.0` và `bg_proj > max(face_proj, 0.0) * 1.6` (phông nền đổi màu mạnh hơn khuôn mặt).
   * **Đạt hướng màu (`aligned_count`):** `face_proj >= 0.30` và `face_proj - bg_proj >= -1.5`.

### Bước 5: Ra quyết định & Kết hợp các mô hình AI còn lại

* Ngưỡng số màu phải đạt: `required_pass = max(2, len(flash_samples) - 1)`.
* Phiên Flash **PASS** khi đồng thời thỏa: `global_spoof_count < required_pass`, `aligned_count >= required_pass`, và `mean(face_proj) >= 0.35`.
* Sau khi qua Flash, server chạy song song **MiniVision Anti-Spoofing (TFLite)** và **Deepfake 6ch (ONNX)**, cuối cùng so khớp 1:1 bằng **MobileFaceNet**.

---

