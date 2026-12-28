# HƯỚNG DẪN TÍCH HỢP: FLASH 12 MÀU NGẪU NHIÊN (WEB & FASTAPI)

Tài liệu này hướng dẫn các nhóm khác (ví dụ **Nhóm 5** hoặc nhánh tích hợp Web/Backend) tích hợp trọn vẹn API và luồng **Flash 3–4 màu ngẫu nhiên từ bộ 12 màu** vào Frontend Web hoặc client tương đương, bám sát code hiện hành trên nhánh `origin/task1.5`.

> Tài liệu giải thích thuật toán chi tiết nằm cùng thư mục: `Logic_Flash_12_Mau_Web.md`.
> Hướng dẫn tích hợp phía **Android** đã có sẵn ở thư mục gốc repo: `Doc/Flash/TichHop_Flash.md`.

---

## 1. Cấu trúc file liên quan

```text
liveness_backend/
├── main.py                      # GET /api/v1/liveness/challenge, POST /api/v1/liveness/verify-flash & POST /api/v1/verify-liveness
├── core/
│   └── tflite_models.py         # AntiSpoofHelper, FaceMatchHelper, SpoofObjectDetectorHelper
├── templates/
│   └── index.html               # Khung #face-oval-ring (không gắn inline box-shadow)
└── static/
    ├── css/
    │   └── style.css            # box-shadow mặc định cho #face-oval-ring
    └── js/
        └── liveness.js          # Lấy challenge, nháy 3-4 màu, gửi FormData verify
```

---

## 2. Đặc tả API (API Contract)

### 2.1. Lấy phiên thử thách: `GET /api/v1/liveness/challenge`

* **Query parameter (khuyến nghị truyền):**
  * `entity_id` *(string, optional)*: mã tài khoản (ví dụ `SV001`). Nếu truyền, server ràng buộc token với đúng `entity_id` này khi verify.
* **Response `200 OK`:**

```json
{
  "success": true,
  "challenge_token": "8d4c7f2e-3b1a-4d5e-9f0a-123456789abc",
  "ttl": 65,
  "colors": [
    { "id": "orange", "name": "Cam",        "hex": "#FF6A00", "rgb": [255, 106, 0] },
    { "id": "teal",   "name": "Xanh ngọc",  "hex": "#00C896", "rgb": [0, 200, 150] },
    { "id": "indigo", "name": "Chàm",       "hex": "#6A00FF", "rgb": [106, 0, 255] }
  ]
}
```

> **Lưu ý:** `colors` có độ dài **3 hoặc 4** phần tử, đã được server đảm bảo không chứa 2 màu kề nhau trong `FLASH_COLOR_CONFLICTS`. Client phải nháy và gửi ảnh **đúng thứ tự** và **đúng số lượng** `colors.length`.

---

### 2.2. Xác thực phiên: `POST /api/v1/verify-liveness`

* **Content-Type:** `multipart/form-data`
* **Danh sách trường dữ liệu:**

| Trường | Kiểu | Bắt buộc | Mô tả |
| :--- | :---: | :---: | :--- |
| `entity_id` | `string` | Có | Mã người dùng đã đăng ký trong `attendance.db`. |
| `folder` | `string` | Không | Mặc định `"students"` (hoặc `"admins"`). |
| `subject_id` | `string` | Không | Mã môn học (nếu điểm danh theo lớp). |
| `challenge_token` | `string` | Có | UUID nhận từ `/api/v1/liveness/challenge` (dùng 1 lần, hạn `65s`). |
| `bbox_x`, `bbox_y`, `bbox_w`, `bbox_h` | `float` | Không | Tọa độ khung mặt chuẩn hóa `[0..1]`; mặc định `0.25, 0.20, 0.50, 0.60`. |
| `baseline_file` | `file` | Có | 1 ảnh chụp trước khi bật màu Flash (`base.jpg`). |
| `flash_files` | `file[]` | Có* | Mảng **3–4 ảnh** gửi lặp cùng key `flash_files`, **đúng thứ tự** `colors` trả về. |
| `red_flash_file`, `blue_flash_file` | `file` | Không | Chỉ để tương thích ngược khi `flash_files` rỗng. |
| `deepfake_frames` | `file[]` | Không | Chuỗi frame (tối đa 12) gửi lặp cùng key `deepfake_frames` cho model Deepfake 6ch. Nếu `< 2` ảnh, server fallback dùng `[baseline] + flash_files`. |

* **Response thành công (`200 OK`):**

```json
{
  "success": true,
  "is_matched": true,
  "message": "✅ Xác thực thành công cho Nguyen Van A (Độ giống: 82.4%)",
  "metrics": {
    "real_score": 0.912,
    "spoof_score": 0.088,
    "deepfake_score": 0.0412,
    "shift_score": 4.2156,
    "match_similarity": 0.8241
  }
}
```

* **Các mã lỗi thường gặp:**

| HTTP | Tình huống | Thông điệp mẫu |
| :---: | :--- | :--- |
| `404` | Không có `entity_id` trong DB | `Không tìm thấy tài khoản ... trong hệ thống!` |
| `403` | Token sai / đã dùng / quá `65s` | `Phiên xác thực không hợp lệ hoặc đã hết hạn (Chặn Replay/Direct API)!` |
| `403` | `entity_id` không khớp token | `Challenge Token không khớp tài khoản đang xác thực!` |
| `403` | Gọi verify `< 1.2s` sau khi lấy token | `Thời gian hoàn thành quá nhanh (nghi ngờ gọi API tự động)!` |
| `400` | Sai số lượng ảnh `flash_files` | `Số lượng khung hình Flash không khớp phiên Challenge (2/3)!` |
| `400` | Ảnh `baseline` và `flash_i` khác độ phân giải | `Kích thước khung hình không đồng nhất trong phiên Flash!` |
| `200` (`success: false`) | Ảnh tĩnh / freeze / vật thể lạ / Flash không đạt / độ chói > 240 / giả lập nền | Xem trường `message`. |

---

### 2.3. Xác thực Liveness độc lập (không qua DB): `POST /api/v1/liveness/verify-flash`

Dành cho Web Frontend quản lý tài khoản trên hệ CSDL riêng và chỉ cần gọi Backend xác thực **Challenge Token + Flash 12 màu + MiniVision Anti-Spoofing** (không tra cứu `attendance.db`, không yêu cầu ảnh mẫu đăng ký, không chạy so khớp MobileFaceNet 1:1 và không ghi `liveness_logs`).

* **Bước 1:** Gọi `GET /api/v1/liveness/challenge` (không cần truyền `entity_id`).
* **Bước 2:** Gửi `POST /api/v1/liveness/verify-flash` (`multipart/form-data`, sau tối thiểu `1.2s`):

| Trường | Kiểu | Bắt buộc | Mô tả |
| :--- | :---: | :---: | :--- |
| `challenge_token` | `string` | Có | UUID nhận từ `/api/v1/liveness/challenge` (dùng 1 lần, hạn `65s`). |
| `bbox_x`, `bbox_y`, `bbox_w`, `bbox_h` | `float` | Không | Tọa độ khung mặt chuẩn hóa `[0..1]`; mặc định `0.25, 0.20, 0.50, 0.60`. |
| `baseline_file` | `file` | Có | 1 ảnh chụp trước khi bật màu Flash (`base.jpg`). |
| `flash_files` | `file[]` | Có | Mảng **3–4 ảnh** gửi lặp cùng key `flash_files`, **đúng thứ tự** `colors` trả về. |

* **Response thành công (`200 OK`):**

```json
{
  "success": true,
  "is_live": true,
  "model_loaded": true,
  "message": "✅ Xác thực Liveness thành công!",
  "metrics": {
    "real_score": 0.912,
    "spoof_score": 0.088,
    "shift_score": 4.2156,
    "flash_passed": true,
    "anti_spoof_passed": true,
    "anti_spoof_threshold": 0.35,
    "colors_checked": 3
  }
}
```

> **Mã phản hồi:** `403` (token thiếu/sai/hết hạn/dùng lại hoặc gửi `< 1.2s`), `400` (ảnh lỗi, sai số lượng `flash_files`, lệch độ phân giải hoặc `bbox` ngoài chuẩn `[0..1]`), `503` (`model_loaded: false` nếu model MiniVision chưa nạp), `200` (`success: true/false` kèm `metrics`).

---

## 3. Các bước tích hợp phía Web Frontend

### Bước 1: Đảm bảo HTML & CSS không chặn inline style khi nháy màu

Trong `templates/index.html`, `#face-oval-ring` **không** đặt `style="box-shadow: ..."` inline:

```html
<div class="absolute inset-0 pointer-events-none z-20 flex items-center justify-center overflow-hidden">
    <div id="face-oval-ring" class="w-56 h-72 rounded-[50%] border-4 border-white transition-colors duration-100"></div>
</div>
```

Chuyển `box-shadow` mặc định sang `static/css/style.css`:

```css
#face-oval-ring {
    box-shadow: 0 0 0 9999px rgba(0, 0, 0, 0.70);
}
```

### Bước 2: Xin Challenge Token + chuỗi màu khi bắt đầu Check-in

```javascript
let currentChallengeToken = null;
let currentFlashColors = [];

async function startCheckinMode(entityId) {
    const cRes = await fetch(`/api/v1/liveness/challenge?entity_id=${encodeURIComponent(entityId)}`);
    const cData = await cRes.json();
    if (!cData.success || !cData.challenge_token) {
        throw new Error("Token không hợp lệ");
    }
    currentChallengeToken = cData.challenge_token;
    currentFlashColors = Array.isArray(cData.colors) ? cData.colors : [];

    // Quan trọng: truyền keepSession = true để không xóa token/colors vừa lấy
    resetLivenessState(true);
    // Tiếp tục các bước: Định vị -> Chớp mắt -> Quay đầu 3D -> triggerEdgeFlashChallenge()
}
```

### Bước 3: Nháy từng màu & gửi `flash_files` đúng thứ tự

```javascript
async function triggerEdgeFlashChallenge() {
    changeState(State.FLASH_CHALLENGE, "Bước 3/3: Giữ thẳng mặt...");
    const bboxSnapshot = latestFaceBBox || { x: 0.3, y: 0.2, w: 0.4, h: 0.5 };
    const flashSequence = currentFlashColors;

    // 1. Chờ ổn định 150ms và chụp ảnh nền baseline
    await new Promise(r => setTimeout(r, 150));
    if (currentState !== State.FLASH_CHALLENGE) return;
    const baselineBlob = await captureWebcamBlob();

    // 2. Nháy lần lượt 3-4 màu (mỗi màu 450ms)
    const flashBlobs = [];
    for (let i = 0; i < flashSequence.length; i++) {
        if (currentState !== State.FLASH_CHALLENGE) {
            clearFlashStyle();
            return;
        }
        const color = flashSequence[i];
        const [r, g, b] = color.rgb || [255, 255, 255];
        instructionText.innerText = `Bước 3/3: Giữ thẳng mặt (${i + 1}/${flashSequence.length} - ${color.name || color.id})...`;
        faceOvalRing.className = "w-56 h-72 rounded-[50%] border-4";
        faceOvalRing.style.borderColor = color.hex;
        faceOvalRing.style.boxShadow = `0 0 0 9999px rgba(${r}, ${g}, ${b}, 0.95)`;

        await new Promise(r => setTimeout(r, 450));
        if (currentState !== State.FLASH_CHALLENGE) {
            clearFlashStyle();
            return;
        }
        flashBlobs.push({ color, blob: await captureWebcamBlob() });
    }
    clearFlashStyle();
    faceOvalRing.className = "w-56 h-72 rounded-[50%] border-4 valid";

    // 3. Đóng gói FormData gửi lên FastAPI
    const { entityId, folder } = getSelectedEntity();
    const formData = new FormData();
    formData.append("entity_id", entityId);
    formData.append("folder", folder);
    formData.append("challenge_token", currentChallengeToken || "");
    formData.append("bbox_x", bboxSnapshot.x);
    formData.append("bbox_y", bboxSnapshot.y);
    formData.append("bbox_w", bboxSnapshot.w);
    formData.append("bbox_h", bboxSnapshot.h);
    formData.append("baseline_file", baselineBlob, "base.jpg");
    flashBlobs.forEach((item, idx) => {
        formData.append("flash_files", item.blob, `flash_${idx}_${item.color.id}.jpg`);
    });
    deepfakeFrames.forEach((blob, idx) => {
        formData.append("deepfake_frames", blob, `df_${idx}.jpg`);
    });

    const res = await fetch("/api/v1/verify-liveness", { method: "POST", body: formData });
    const data = await res.json();
    currentChallengeToken = null;
    currentFlashColors = [];
    // Xử lý data.success, data.message, data.metrics...
}

function clearFlashStyle() {
    faceOvalRing.style.borderColor = "";
    faceOvalRing.style.boxShadow = "";
}
```

### Bước 4: Dọn state khi lỗi hoặc reset phiên

Trong `failLiveness()` và `resetLivenessState(keepSession = false)`:

* Luôn gọi `clearFlashStyle()` để tránh màn hình bị dính màu Flash cuối.
* Chỉ xóa `currentChallengeToken` và `currentFlashColors` khi `!keepSession` (đảm bảo lúc `startCheckinMode()` gọi `resetLivenessState(true)` không làm mất phiên vừa xin).
* Đảm bảo `DEFAULT_TIMEOUT_MS` đủ lớn (code hiện tại dùng `45000` ms) để khớp `CHALLENGE_TTL_SECONDS = 65`.

---

## 4. Kiểm thử nhanh bằng cURL / Python

### Bước 1: Lấy challenge token

```bash
curl -s "http://localhost:8000/api/v1/liveness/challenge?entity_id=SV001"
```

### Bước 2: Chờ ≥ 1.2 giây rồi gửi verify-liveness (Python)

```python
import time
import requests

BASE_URL = "http://localhost:8000"
ENTITY_ID = "SV001"

# 1. Lấy challenge
c = requests.get(f"{BASE_URL}/api/v1/liveness/challenge", params={"entity_id": ENTITY_ID}).json()
token = c["challenge_token"]
colors = c["colors"]
print("Colors:", [col["id"] for col in colors])

# 2. Bắt buộc chờ >= 1.2s (nếu không server trả HTTP 403)
time.sleep(2.0)

# 3. Gửi baseline + đúng len(colors) ảnh flash_files theo thứ tự
files = [("baseline_file", ("base.jpg", open("base.jpg", "rb"), "image/jpeg"))]
for idx, col in enumerate(colors):
    files.append(("flash_files", (f"flash_{idx}_{col['id']}.jpg", open(f"flash_{idx}.jpg", "rb"), "image/jpeg")))

data = {
    "entity_id": ENTITY_ID,
    "folder": "students",
    "challenge_token": token,
    "bbox_x": 0.25,
    "bbox_y": 0.20,
    "bbox_w": 0.50,
    "bbox_h": 0.60,
}
resp = requests.post(f"{BASE_URL}/api/v1/verify-liveness", data=data, files=files)
print(resp.status_code, resp.json())
```

---

## 5. Checklist tích hợp & Troubleshooting

### Checklist trước khi bàn giao / ghép nhánh
- [ ] Backend trả đúng `colors` (3–4 màu không xung đột) từ `GET /api/v1/liveness/challenge`.
- [ ] Frontend gửi `entity_id` khi lấy challenge và giữ nguyên token qua `resetLivenessState(true)`.
- [ ] Tất cả ảnh `baseline_file` và `flash_files` chụp từ cùng 1 camera/kích thước frame (`img_base.shape == img_f.shape`).
- [ ] Không còn CSS/inline style ghi đè `box-shadow` của `#face-oval-ring`.
- [ ] Reset màu viền + xóa token sau khi thành công, thất bại hoặc timeout.

### Các lỗi thường gặp

| Triệu chứng | Nguyên nhân | Cách khắc phục |
| :--- | :--- | :--- |
| `HTTP 403` — Token hết hạn / không hợp lệ | `resetLivenessState()` xóa nhầm token, dùng lại token cũ, quá `65s`, hoặc chạy nhiều worker FastAPI | Truyền `keepSession = true` lúc khởi tạo; mỗi lượt check-in xin token mới; chạy 1 worker khi dùng `ACTIVE_CHALLENGES` in-memory (hoặc dùng Redis). |
| `HTTP 403` — Hoàn thành quá nhanh | Client test gọi verify `< 1.2s` sau `/challenge` | Đảm bảo chờ `>= 1.2s` (trên Web thực tế đã có bước chớp mắt + quay đầu + `450ms × 3-4` màu). |
| `HTTP 400` — Số lượng khung hình Flash không khớp | Frontend dùng fallback 3 màu cứng hoặc gửi `red_flash_file`/`blue_flash_file` khi server sinh 4 màu | Luôn lặp và gửi đúng `cData.colors` nhận từ API. |
| Viền Flash không đổi màu trên Web | `index.html` còn `style="box-shadow: ..."` hoặc CSS có `!important` | Bỏ inline style ở `index.html`; không dùng `!important` trên rule `#face-oval-ring` mặc định. |
| `Phản xạ Flash X/Y màu không đạt` khi test người thật | Màn hình quá tối, ngồi ngược sáng mạnh hoặc camera khóa/chỉnh auto-exposure trễ | Tăng độ sáng màn hình, tránh đèn rọi thẳng sau lưng, kiểm tra thời gian chờ `450ms` đã đủ để webcam ghi nhận ánh sáng phản xạ lên mặt chưa. |
| `Phát hiện biến thiên phông nền bất thường` | Có màn hình/TV/tường trắng bóng phản chiếu mạnh ngay sát sau lưng | Di chuyển tránh tường/cửa sổ phản xạ sát mặt, hoặc kiểm tra `bbox` gửi lên có bị lệch sang nền không. |
| `Phát hiện độ chói đèn nền màn hình quá cao` | Toàn bộ frame Flash có $Y > 240$ | Giảm ngược sáng / nguồn đèn chiếu trực tiếp vào webcam. |
