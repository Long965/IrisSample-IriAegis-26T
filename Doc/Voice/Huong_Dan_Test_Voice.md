# 🎙️ HƯỚNG DẪN QUY TRÌNH KIỂM THỬ XÁC THỰC ÂM THANH & GIỌNG NÓI (VOICE AUTHENTICATION TEST GUIDE)

Tài liệu này hướng dẫn chi tiết quy trình chuẩn bị, các kịch bản kiểm thử (Test Cases), thao tác thực hiện trên ứng dụng Android và phương pháp đọc log đánh giá kết quả cho hệ thống **Xác thực & Chống giả mạo giọng nói 3 lớp (Vosk Offline + AASIST-L + 3D-Speaker CAM++)**.

---

## 📐 1. Kiến trúc Kiểm thử 3 Lớp Bảo mật Âm thanh

Quá trình xác thực âm thanh trên Android được xử lý tuần tự qua **3 lớp bảo mật**:

```
 [Thu âm PCM 16kHz]
        │
        ▼
 [Lớp 1: Vosk STT Offline] ──(Sai câu từ khóa)──► ❌ Từ chối: Sai câu lệnh
        │ (Đúng từ khóa "xin chào u tê hát")
        ▼
 [Lớp 2: AASIST-L ONNX]    ──(realProb < 50%)───► ❌ Từ chối: Phát hiện Giọng AI/Deepfake
        │ (Giọng thật, realProb >= 50%)
        ▼
 [Lớp 3: CAM++ 512d ONNX]  ──(Cosine < 0.40)────► ❌ Từ chối: Không đúng giọng chính chủ
        │ (Cosine Similarity >= 0.65)
        ▼
 ✅ XÁC THỰC GIỌNG NÓI THÀNH CÔNG
```

---

## 🛠️ 2. Chuẩn bị Môi trường & Thiết bị Kiểm thử

### 2.1. Cấu hình Thiết bị & Quyền hạn
1. **Thiết bị Android:** Máy Android thật (Android 8.0 trở lên) hoặc Emulator có hỗ trợ Micro.
2. **Quyền Micro:** Đảm bảo ứng dụng đã được cấp quyền **Ghi âm (`RECORD_AUDIO`)**.
3. **Mô hình AI trong assets:** Đảm bảo thư mục `app/src/main/assets/` đã có đủ 3 thành phần:
   - `vosk-model-vn/` (Mô hình nhận dạng tiếng Việt Vosk).
   - `audio_antispoof.onnx` (Mô hình chống giả mạo giọng AI AASIST-L).
   - `speaker_campplus.onnx` (Mô hình trích xuất đặc trưng người nói 3D-Speaker CAM++).

---

## 📋 3. Chi tiết Các Kịch bản Kiểm thử (Test Cases)

### 🧪 Test Case 01: Ghi danh Mẫu Giọng nói Chính chủ (Voice Enrollment)
- **Mục đích:** Khởi tạo vector giọng nói mẫu 512 chiều cho tài khoản chính chủ.
- **Các bước thực hiện:**
  1. Mở ứng dụng, vào phần thông tin tài khoản hoặc màn hình Ghi danh/Đăng ký giọng nói.
  2. Bấm nút **Ghi âm giọng nói mẫu**.
  3. Đọc rõ ràng, tròn vành câu lệnh từ khóa: **`"xin chào u tê hát"`**.
  4. Đợi ứng dụng xử lý trong ~1 giây.
- **Kỳ vọng (Expected Output):**
  - Thông báo: `✅ Đã lưu mẫu giọng nói chính chủ thành công!`.
  - Vector 512 chiều được mã hóa và lưu vào CSDL/SharedPreferences.

---

### 🧪 Test Case 02: Xác thực Chính chủ Hợp lệ (Valid Owner Authentication)
- **Mục đích:** Kiểm tra khả năng nhận diện đúng người thật chính chủ.
- **Điều kiện:** Đã hoàn thành Test Case 01.
- **Các bước thực hiện:**
  1. Bật tính năng Xác thực âm thanh / Điểm danh bằng giọng nói.
  2. Chính chủ đọc đúng câu từ khóa: **`"xin chào u tê hát"`**.
- **Kỳ vọng (Expected Output):**
  - **Vosk STT:** Trả về chính xác chuỗi `"xin chào u tê hát"`.
  - **AASIST-L Anti-Spoofing:** `realProb >= 90.0%` (Xác nhận giọng người thật).
  - **CAM++ Speaker Verification:** Cosine Similarity `>= 65.0%` (Thường đạt `70% - 92%`).
  - Giao diện báo: `✅ Xác thực giọng nói thành công!`.

---

### 🧪 Test Case 03: Kẻ gian Giả mạo Đọc đúng Câu lệnh (Imposter Attack)
- **Mục đích:** Kiểm tra khả năng chặn người khác nói đúng câu từ khóa.
- **Các bước thực hiện:**
  1. Sử dụng một người khác (không phải chính chủ đã ghi danh).
  2. Người này đọc đúng câu từ khóa: **`"xin chào u tê hát"`**.
- **Kỳ vọng (Expected Output):**
  - **Vosk STT:** Trả về `"xin chào u tê hát"` (Pass Lớp 1).
  - **AASIST-L Anti-Spoofing:** `realProb >= 90.0%` (Pass Lớp 2 - Người thật).
  - **CAM++ Speaker Verification:** Cosine Similarity `< 35.0%` (Thường rơi vào khoảng `-10%` đến `+20%`).
  - Giao diện báo: `❌ Giọng nói không khớp với chính chủ!`.

---

### 🧪 Test Case 04: Chính chủ Đọc Sai Câu lệnh / Từ khóa (Wrong Keyword / Text)
- **Mục đích:** Kiểm tra tính năng lọc ngữ nghĩa bằng Vosk Grammar.
- **Các bước thực hiện:**
  1. Chính chủ đọc sai câu từ khóa (Ví dụ: `"xin chào"`, `"xin chào việt nam"`, hoặc đọc từ ngẫu nhiên).
- **Kỳ vọng (Expected Output):**
  - **Vosk STT:** Trả về chuỗi rỗng `""` hoặc không chứa đủ các từ khóa bắt buộc `["xin", "chào", "u", "tê", "hát"]`.
  - Giao diện dừng ngay tại Lớp 1 và báo: `❌ Bạn đọc không đúng câu lệnh bắt buộc!`.
  - Hệ thống không cần tốn tài nguyên chạy 2 model ONNX tiếp theo.

---

### 🧪 Test Case 05: Giả mạo bằng Giọng nói AI / Text-to-Speech (TTS / Deepfake Voice Attack)
- **Mục đích:** Kiểm tra khả năng phát hiện giọng nói nhân tạo AI.
- **Các bước thực hiện:**
  1. Sử dụng công cụ Text-to-Speech (Google TTS, FPT.AI, VALL-E...) tạo file âm thanh đọc: `"xin chào u tê hát"`.
  2. Phát file âm thanh đó qua loa ngoài máy tính/điện thoại khác đặt gần Micro ứng dụng.
- **Kỳ vọng (Expected Output):**
  - **Vosk STT:** Trả về `"xin chào u tê hát"` (Pass Lớp 1).
  - **AASIST-L Anti-Spoofing:** `realProb < 50.0%` (Thường tụt xuống `1.0% - 35.0%`).
  - Giao diện dừng tại Lớp 2 và báo: `❌ Phát hiện giọng nói AI / Giả mạo!`.

---

### 🧪 Test Case 06: Kiểm thử Chế độ Hoàn toàn Offline (Offline Capability Test)
- **Mục đích:** Đảm bảo hệ thống hoạt động độc lập không cần Internet.
- **Các bước thực hiện:**
  1. Ngắt toàn bộ Wifi và 4G trên điện thoại Android.
  2. Thực hiện lại các Test Case 02 và 03.
- **Kỳ vọng (Expected Output):**
  - Toàn bộ quá trình xử lý từ Vosk STT đến 2 model ONNX chạy bình thường với tốc độ **~1.2 – 1.5 giây**, không phát sinh lỗi mạng.

---

## 🔍 4. Hướng dẫn Đọc Logcat để Đánh giá Chỉ số Kỹ thuật

Khi kết nối Android Studio và lọc tag **`VoiceAuthHelper`**, theo dõi các dòng log đo đạc thực tế:

```text
D/VoiceAuthHelper: [Vosk STT] Văn bản nhận dạng: "xin chào u tê hát"
D/VoiceAuthHelper: [AASIST-L] Real Probability: 98.45% | Fake Probability: 1.55%
D/VoiceAuthHelper: [CAM++] Vector Cosine Similarity: 0.7842 (Ngưỡng: 0.65)
I/VoiceAuthHelper: ===> KẾT QUẢ: XÁC THỰC THÀNH CÔNG (PASSED)
```

### 📊 Bảng Tham chiếu Chỉ số Chuẩn:

| Chỉ số | Giá trị Giọng thật Chính chủ | Giá trị Người khác nói | Giá trị Giọng AI / TTS | Ngưỡng Quyết định |
| :--- | :--- | :--- | :--- | :--- |
| **Vosk Text** | `"xin chào u tê hát"` | `"xin chào u tê hát"` | `"xin chào u tê hát"` | Khớp đủ 5 từ khóa |
| **AASIST RealProb** | **`> 90%`** | **`> 90%`** | **`< 50%`** (`1% - 35%`) | **`>= 50.0%`** |
| **CAM++ Cosine Sim** | **`> 65%`** (`70% - 92%`) | **`< 35%`** (`-10% - +25%`) | *(Bị chặn ở Lớp 2)* | **`>= 65.0%`** |

---

## 📝 5. Bảng Ghi nhận Kết quả Kiểm thử Mẫu (Test Log Sheet)

| STT | Kịch bản Test | Dữ liệu Đầu vào | Kết quả Thực tế | Đánh giá | Ghi chú |
| :---: | :--- | :--- | :--- | :---: | :--- |
| 1 | Ghi danh giọng mẫu | Chính chủ đọc đúng từ khóa | Đã trích xuất & lưu Vector 512d | **PASS** | Hoàn thành trong 1.1s |
| 2 | Đăng nhập chính chủ | Chính chủ đọc đúng từ khóa | Vosk: Đúng, RealProb: 97.2%, Cosine: 0.79 | **PASS** | Cho phép điểm danh |
| 3 | Người lạ đọc đúng từ | Người khác đọc đúng từ khóa | Vosk: Đúng, RealProb: 95.1%, Cosine: -0.04 | **PASS** | Từ chối đúng người lạ |
| 4 | Đọc sai từ khóa | Chính chủ đọc `"xin chào"` | Vosk: Thiếu từ khóa bắt buộc | **PASS** | Từ chối ngay tại Lớp 1 |
| 5 | Tấn công giọng AI | File TTS phát qua loa ngoài | Vosk: Đúng, RealProb: 12.4% | **PASS** | Chặn thành công AI TTS |
| 6 | Chạy Offline | Tắt toàn bộ Wifi/4G | Tất cả model xử lý tốt trong 1.3s | **PASS** | Độc lập 100% Offline |
