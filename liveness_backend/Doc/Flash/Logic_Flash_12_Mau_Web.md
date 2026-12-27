# GIẢI THÍCH LOGIC & CÁCH HOẠT ĐỘNG: FLASH 12 MÀU NGẪU NHIÊN (WEB & FASTAPI)

Tài liệu này mô tả chi tiết kiến trúc, thuật toán và luồng xử lý của cơ chế **hắt sáng đa màu ngẫu nhiên từ bộ 12 màu (Multi-Color Screen Flash Liveness)** phía **Backend Python (FastAPI)** và **Frontend Web (JavaScript)**, đối chiếu theo nhánh `origin/task1.5` (kế thừa commit `b4b6786` và điều chỉnh ngưỡng tại `4bef6f8`).

> Tài liệu tương ứng cho phía **Android** đã có sẵn ở thư mục gốc repo: `Doc/Flash/Logic_Flash.md`.

---

## 1. Mục tiêu & Tổng hợp file liên quan

Cơ chế cũ chỉ nháy cố định 2 màu **Đỏ → Xanh dương** do client tự định nghĩa nên dễ bị đoán trước thứ tự, quay lại bằng video hoặc giả lập bộ lọc ánh sáng. Bản nâng cấp chuyển quyền sinh chuỗi màu về **Server FastAPI** với **3–4 màu ngẫu nhiên không lân cận từ bộ 12 màu**, gắn vào **Challenge Token dùng 1 lần** và đối chiếu phản xạ màu **vùng mặt vs vùng phông nền**.

| File | Vai trò |
| :--- | :--- |
| `liveness_backend/main.py` | Định nghĩa `FLASH_COLORS_12`, `FLASH_COLOR_CONFLICTS`, `select_random_flash_colors()`, `extract_face_core_rgb()`, `extract_background_rgb()`, `_centered_unit_rgb()`, `evaluate_multicolor_flash_cycle()`, cùng 2 API `/api/v1/liveness/challenge` và `/api/v1/verify-liveness`. |
| `liveness_backend/static/js/liveness.js` | Xin phiên Challenge (`currentChallengeToken`, `currentFlashColors`), điều khiển viền `#face-oval-ring` nháy lần lượt từng màu, chụp `baseline` + `flash_files` và gửi `FormData` lên Backend. |
| `liveness_backend/templates/index.html` | Bỏ `style="box-shadow: ..."` inline khỏi `#face-oval-ring` để JS có thể đổi `borderColor` / `boxShadow` trực tiếp khi nháy 12 màu mà vùng giữa mặt vẫn trong suốt. |
| `liveness_backend/static/css/style.css` | Giữ `box-shadow` mặc định (`rgba(0, 0, 0, 0.70)`) cho `#face-oval-ring` khi không nháy Flash. |
| `liveness_backend/core/tflite_models.py` | Cấu hình ngưỡng cho `AntiSpoofHelper`, `FaceMatchHelper`, `SpoofObjectDetectorHelper` chạy nối tiếp/song song sau bước Flash. |

---

## 2. Bộ 12 màu chuẩn & Bảng xung đột màu

### 2.1. Danh sách `FLASH_COLORS_12` (`main.py:70-83`)

| # | `id` | Tên hiển thị | `hex` | `rgb` |
| :---: | :--- | :--- | :---: | :---: |
| 1 | `red` | Đỏ | `#FF0000` | `[255, 0, 0]` |
| 2 | `orange` | Cam | `#FF6A00` | `[255, 106, 0]` |
| 3 | `yellow` | Vàng | `#FFD500` | `[255, 213, 0]` |
| 4 | `lime` | Xanh chanh | `#66FF00` | `[102, 255, 0]` |
| 5 | `green` | Xanh lá | `#00E640` | `[0, 230, 64]` |
| 6 | `teal` | Xanh ngọc | `#00C896` | `[0, 200, 150]` |
| 7 | `cyan` | Lục lam | `#00E5FF` | `[0, 229, 255]` |
| 8 | `sky` | Xanh da trời | `#0088FF` | `[0, 136, 255]` |
| 9 | `blue` | Xanh dương | `#0000FF` | `[0, 0, 255]` |
| 10 | `indigo` | Chàm | `#6A00FF` | `[106, 0, 255]` |
| 11 | `purple` | Tím | `#B400FF` | `[180, 0, 255]` |
| 12 | `magenta` | Hồng cánh sen | `#FF00AA` | `[255, 0, 170]` |

### 2.2. Bảng `FLASH_COLOR_CONFLICTS` (`main.py:85-98`)

12 màu được xếp thành vòng sắc độ khép kín. Khi chọn một màu `c`, hệ thống **khóa chính nó và 2 màu kề cạnh** để tránh chọn 2 màu quá giống nhau trong cùng một lượt (giúp vector chiếu màu tách biệt rõ ràng):

* `red` ↔ `{orange, magenta}`
* `orange` ↔ `{red, yellow}`
* `yellow` ↔ `{orange, lime}`
* `lime` ↔ `{yellow, green}`
* `green` ↔ `{lime, teal}`
* `teal` ↔ `{green, cyan}`
* `cyan` ↔ `{teal, sky}`
* `sky` ↔ `{cyan, blue}`
* `blue` ↔ `{sky, indigo}`
* `indigo` ↔ `{blue, purple}`
* `purple` ↔ `{indigo, magenta}`
* `magenta` ↔ `{purple, red}`

---

## 3. Sơ đồ luồng End-to-End

```text
[Web: startCheckinMode()]
   │  GET /api/v1/liveness/challenge?entity_id=<id>
   ▼
[Server: create_liveness_challenge()]
   │  1. Dọn token quá hạn (> 65s) khỏi ACTIVE_CHALLENGES
   │  2. Sinh token UUIDv4 + chọn ngẫu nhiên 3-4 màu không xung đột
   │  3. Lưu {created_at, used: False, entity_id, colors}
   ▼
[Web: Lưu currentChallengeToken & currentFlashColors]
   │  resetLivenessState(true)  <-- giữ lại phiên vừa xin
   │  Chạy bước 1 (Định vị) -> bước 2 (Chớp mắt + Quay đầu 3D)
   ▼
[Web: triggerEdgeFlashChallenge()]
   │  1. Chờ 150ms -> chụp baselineBlob (base.jpg)
   │  2. Lặp i = 0..k-1:
   │       - Tô #face-oval-ring (borderColor + boxShadow 0 0 0 9999px rgba(r,g,b,0.95))
   │       - Chờ 450ms -> chụp flash_i_<color_id>.jpg
   │  3. Khôi phục style #face-oval-ring về mặc định
   │  4. Gửi FormData (baseline_file, flash_files[], deepfake_frames[], bbox, token)
   ▼
[Server: POST /api/v1/verify-liveness]
   │  0a. Xác thực Challenge Token (tồn tại, chưa dùng, <= 65s, khớp entity_id, >= 1.2s)
   │  0b. Kiểm tra số lượng ảnh, kích thước shape, chống ảnh tĩnh & đóng băng
   │  0c. SpoofObjectDetectorHelper (EfficientDet-Lite0)
   │  1.  evaluate_multicolor_flash_cycle(face vs background)
   │  2.  Song song: MiniVision Anti-Spoof (TFLite) + Deepfake 6ch (ONNX)
   │  3.  MobileFaceNet 1:1 matching
   ▼
[JSON kết quả + ghi liveness_logs trong attendance.db]
```

---

## 4. Chi tiết thuật toán từng bước

### 4.1. Chọn chuỗi màu ngẫu nhiên (`select_random_flash_colors`)

```python
def select_random_flash_colors(count: Optional[int] = None) -> List[Dict[str, Any]]:
    target_count = count if count in (3, 4) else random.choice([3, 4])
    pool = list(FLASH_COLORS_12)
    random.shuffle(pool)
    chosen: List[Dict[str, Any]] = []
    blocked: set = set()
    for color in pool:
        if color["id"] in blocked:
            continue
        chosen.append(color)
        blocked |= FLASH_COLOR_CONFLICTS.get(color["id"], {color["id"]})
        if len(chosen) == target_count:
            return chosen
    return [FLASH_COLORS_12[0], FLASH_COLORS_12[4], FLASH_COLORS_12[8]][:target_count]
```

* Nếu không truyền `count` hợp lệ (`3` hoặc `4`), server chọn ngẫu nhiên `3` hoặc `4` màu.
* Nhánh fallback cố định `[red, green, blue][:target_count]` đảm bảo luôn trả đủ số màu ngay cả khi thứ tự `shuffle` rơi vào nhánh tham lam bị kẹt.

### 4.2. Chốt chặn chống Replay, Static & Freeze (`main.py:781-837`)

Trước khi tính phản xạ Flash, Backend áp dụng tuần tự các điều kiện:

1. **Challenge Token dùng 1 lần (`ACTIVE_CHALLENGES`):**
   * Phải tồn tại, `used == False`, và `now_ts - created_at <= 65` (`CHALLENGE_TTL_SECONDS`).
   * Nếu token có lưu `entity_id`, phải khớp `entity_id` gửi lên (`HTTP 403`).
   * Thời gian từ lúc cấp token đến lúc verify phải `>= 1.2s` (chặn script/bot gọi tức thì, `HTTP 403`).
   * Ngay khi qua kiểm tra, đặt `challenge["used"] = True` (không thể tái sử dụng token dù verify lỗi).
2. **Tương thích ngược danh sách ảnh:**
   * Ưu tiên `flash_files` (mảng `UploadFile`). Nếu rỗng, gom `red_flash_file` / `blue_flash_file` cũ.
   * Số lượng ảnh Flash phải bằng đúng `len(expected_colors)` (`HTTP 400`).
3. **Đồng nhất khung hình & chống ảnh tĩnh/đóng băng:**
   * Tất cả `img_f` phải cùng `shape` với `img_base` và frame trước đó (`HTTP 400`).
   * `mean(cv2.absdiff(img_base, img_f)) >= 0.5` — nếu nhỏ hơn, coi là ảnh tĩnh/lặp frame.
   * `mean(cv2.absdiff(prev_img, img_f)) >= 0.35` — nếu nhỏ hơn, coi là khung hình bị đóng băng giữa các nhịp Flash.
4. **Phát hiện vật thể gian lận:**
   * Chạy `spoof_object_detector.detect_spoof_object(img_base)` (`SCORE_THRESHOLD = 0.30`).

### 4.3. Tách vùng lấy mẫu Mặt và Phông nền

Từ `bbox` chuẩn hóa `[0, 1]` `(bx, by, bw, bh)` do MediaPipe FaceMesh gửi lên:

* **Vùng lõi khuôn mặt (`extract_face_core_rgb`):**
  * Cắt vùng trung tâm `[bx + 0.22*bw, bx + 0.78*bw] × [by + 0.22*bh, by + 0.78*bh]` (loại bỏ tóc, tai và viền nền).
  * Nếu vùng cắt `< 8 px`, fallback về hộp giữa ảnh `[0.35w..0.65w] × [0.35h..0.65h]`.
  * Lấy trung bình theo không gian và đảo thứ tự OpenCV `BGR → RGB`.
* **Vùng phông nền (`extract_background_rgb`):**
  * Tạo mask `True` cho toàn ảnh, sau đó gán `False` lên vùng mặt đã nới đệm `pad_x = 0.12 * bw`, `pad_y = 0.12 * bh`.
  * Lấy trung bình toàn bộ pixel nền (`BGR → RGB`).
  * Nếu mặt chiếm kín khung hình (`bg_pixels.size == 0`), fallback sang 2 góc trên ảnh (mỗi góc `max(4, h//10) × max(4, w//10)`).

### 4.4. Kiểm tra độ chói & Chiếu vector màu (`evaluate_multicolor_flash_cycle`)

1. **Chặn độ chói đèn nền quá cao (Overexposure / Backlight Spoof):**
   * Tính độ sáng cảm nhận từng frame Flash:

     $$
     Y = 0.299R + 0.587G + 0.114B
     $$

   * Nếu **tất cả** frame Flash đều có $Y > 240.0$, từ chối ngay (`"Phát hiện độ chói đèn nền màn hình quá cao"`).

2. **Chuẩn hóa hướng màu kỳ vọng đã trừ trung bình (`_centered_unit_rgb`):**
   Với vector RGB kỳ vọng $c$ của màu Flash (ví dụ `[255, 0, 0]`):

   $$
   \hat{d} = \frac{c - \bar{c}}{\|c - \bar{c}\|_2}
   $$

   Việc trừ trung bình $\bar{c}$ giúp loại bỏ thành phần **tăng/giảm độ sáng đồng đều** (auto-exposure hoặc đèn phòng nhấp nháy), chỉ đo đúng **hướng lệch sắc độ** của màu Flash. Nếu $\|c - \bar{c}\|_2 \le 10^{-6}$, trả về vector 0.

3. **Tính độ dịch chuyển trên mặt và nền:**

   $$
   \Delta_{\text{face}} = \text{RGB}_{\text{face}} - \text{RGB}_{\text{base\_face}}, \qquad \Delta_{\text{bg}} = \text{RGB}_{\text{bg}} - \text{RGB}_{\text{base\_bg}}
   $$

   $$
   \text{face\_proj} = \Delta_{\text{face}} \cdot \hat{d}, \qquad \text{bg\_proj} = \Delta_{\text{bg}} \cdot \hat{d}
   $$

4. **Phân loại từng màu:**
   * **Giả lập ánh sáng toàn cục (`global_spoof_count += 1`):** nếu `bg_proj > 3.0` **và** `bg_proj > max(face_proj, 0.0) * 1.6` (phông nền đổi đúng hướng màu mạnh hơn khuôn mặt — dấu hiệu của filter màu/đèn ngoài).
   * **Đạt hướng màu (`aligned_count += 1`):** nếu `face_proj >= 0.30` **và** `(face_proj - bg_proj) >= -1.5`.

5. **Quyết định cuối cùng của bước Flash:**
   * Số màu tối thiểu phải đạt: `required_pass = max(2, len(flash_samples) - 1)` (tức **2/3** hoặc **3/4**).
   * Điểm tổng hợp: `avg_shift = mean(face_projections)` (làm tròn 4 chữ số thập phân, lưu vào `shift_score`).
   * **FAIL (giả lập nền)** nếu `global_spoof_count >= required_pass`.
   * **PASS** khi đồng thời: `aligned_count >= required_pass` **và** `avg_shift >= 0.35`.

### 4.5. Pipeline AI nối tiếp sau Flash

Nếu bước Flash đạt, server tiếp tục:

1. Chạy song song (`asyncio.gather` + `asyncio.to_thread`):
   * **MiniVision Anti-Spoof (TFLite)** trên ảnh `crop_expanded_face_2_7x(img_base, ...)`.
   * **Deepfake 6-channel (ONNX)** trên `deepfake_frames` (fallback sang `[img_base] + flash_imgs` nếu `< 2` ảnh).
2. **MobileFaceNet 1:1 matching** giữa ảnh `img_base` và ảnh mẫu đã đăng ký (chuẩn hóa sáng `normalize_face_lighting`).

---

## 5. Bảng tham số & Ngưỡng hiện hành (`origin/task1.5`)

| Tham số | Giá trị | Vị trí | Ghi chú |
| :--- | :---: | :--- | :--- |
| `CHALLENGE_TTL_SECONDS` | `65` giây | `main.py:67` | Khớp timeout Web `45s` + thời gian nháy Flash |
| Thời gian verify tối thiểu | `1.2` giây | `main.py:792` | Chặn script gọi API quá nhanh |
| `DEFAULT_TIMEOUT_MS` | `45000` ms | `liveness.js:27` | Tăng từ `25s` lên `45s` để đủ thời gian test |
| Chờ trước khi chụp `baseline` | `150` ms | `liveness.js:473` | Ổn định camera trước khi nháy |
| Thời gian hiển thị mỗi màu Flash | `450` ms | `liveness.js:493` | Độ sáng nền `rgba(r, g, b, 0.95)` |
| Ngưỡng tĩnh `absdiff(base, flash)` | `0.5` | `main.py:821` | Chặn ảnh tĩnh lặp |
| Ngưỡng đóng băng `absdiff(prev, flash)` | `0.35` | `main.py:826` | Chặn frame bị freeze giữa 2 nhịp |
| Ngưỡng chói quá mức (Luma $Y$) | `240.0` | `main.py:441` | Áp dụng khi **toàn bộ** frame Flash > 240 |
| Ngưỡng giả lập nền `bg_proj` | `> 3.0` và `> max(face_proj, 0) * 1.6` | `main.py:462` | Đếm vào `global_spoof_count` |
| Ngưỡng đạt mỗi màu | `face_proj >= 0.30` và `face_proj - bg_proj >= -1.5` | `main.py:466` | Đếm vào `aligned_count` |
| `required_pass` | `max(2, N - 1)` | `main.py:470` | `2/3` hoặc `3/4` màu |
| Ngưỡng `avg_shift` trung bình | `>= 0.35` | `main.py:475` | Làm tròn 4 chữ số vào `shift_score` |
| `AntiSpoofHelper.REAL_THRESHOLD` | `0.35` | `tflite_models.py:70` | Commit `4bef6f8` hạ từ `0.50` (`b4b6786`) xuống `0.35` |
| `FaceMatchHelper.MATCH_THRESHOLD` | `0.65` | `tflite_models.py:213` | Commit `4bef6f8` hạ từ `0.72` (`b4b6786`) xuống `0.65` |
| `SpoofObjectDetectorHelper.SCORE_THRESHOLD` | `0.30` | `tflite_models.py:306` | Ngưỡng tạm cho webcam laptop |

---

## 6. Giới hạn & Edge Cases cần lưu ý

1. **Lưu token trong RAM (`ACTIVE_CHALLENGES`):** Nếu chạy nhiều worker (`--workers > 1`) hoặc restart server giữa chừng, token sẽ không dùng chung hoặc bị mất. Khi triển khai production nên chuyển sang Redis có TTL.
2. **Đa luồng / hủy phiên giữa chừng phía Web:** `triggerEdgeFlashChallenge()` luôn kiểm tra `currentState !== State.FLASH_CHALLENGE` trước và sau mỗi `setTimeout`, đồng thời xóa inline `borderColor` / `boxShadow` trong `failLiveness()` và `resetLivenessState()` để tránh kẹt màu trên màn hình.
3. **Fallback khi mất `currentFlashColors`:** Nếu `currentFlashColors` rỗng, frontend fallback về 3 màu `[red, green, blue]`; tuy nhiên backend vẫn đối chiếu theo `challenge["colors"]` đã lưu nên client **bắt buộc** giữ nguyên mảng `colors` nhận từ `/api/v1/liveness/challenge` (không tự đổi thứ tự hay số lượng).
4. **Hiệu chỉnh ánh sáng môi trường:** Ở phòng quá sáng hoặc màn hình laptop độ sáng thấp, `face_proj` có thể tụt xuống gần `0.30`; cần tăng độ sáng màn hình khi test.
5. **Tương thích client cũ:** `verify-liveness` vẫn chấp nhận `red_flash_file` / `blue_flash_file`, nhưng nếu phiên Challenge trả về `3–4` màu mà client chỉ gửi 2 file thì vẫn bị từ chối ở bước kiểm tra số lượng (`len(flash_imgs) != len(expected_colors)`).
