# Báo cáo Kỹ thuật: Hệ thống Xác thực Giọng nói Offline (One-Shot Voice Authentication)

Tài liệu này tổng hợp kiến trúc, cơ chế hoạt động của các mô hình AI xử lý âm thanh, luồng xác thực 1 lần đọc (One-Shot) và các câu hỏi phản biện thường gặp từ Mentor.

---

## 1. Tổng quan Kiến trúc & Các Mô hình AI

Để khắc phục hạn chế của `SpeechRecognizer` mặc định trên Android (phụ thuộc mạng, chiếm độc quyền Micro, không trả về dữ liệu âm thanh thô khiến người dùng phải đọc 2 lần), hệ thống được thiết kế theo luồng **One-Shot Offline**: chỉ dùng `AudioRecord` thu âm **1 lần duy nhất** (16kHz, Mono, 16-bit PCM) và đưa cùng một mảng tín hiệu qua các tầng kiểm tra:

| Tầng kiểm tra | Mô hình / Công nghệ | Nhiệm vụ chính | Đầu vào $\rightarrow$ Đầu ra |
| :--- | :--- | :--- | :--- |
| **Tầng 1: Nhận diện câu lệnh (ASR)** | **Vosk** (`vosk-model-small-vn-0.4`) | Kiểm tra người dùng có đọc đúng câu lệnh `"Xin chào UTH"` hay không. | Mảng `PCM 16kHz` + Grammar JSON $\rightarrow$ Chuỗi văn bản tiếng Việt. |
| **Tầng 2: Chống giả mạo âm thanh (Audio Anti-Spoofing)** | **AASIST-L** (`audio_antispoof.onnx` qua ONNX Runtime) | Phát hiện giọng nói tổng hợp (AI / TTS / Deepfake) hoặc file âm thanh giả mạo. | Sóng âm thô chuẩn hóa `[-1, 1]` độ dài `64600` mẫu $\rightarrow$ Logits `[Spoof, Real]`. |
| **Tầng 3: Xác thực chính chủ (Speaker Verification)** | **3D-Speaker CAM++** (`speaker_campplus.onnx` qua ONNX Runtime) | Trích xuất dấu vân tay giọng nói (Voiceprint) để xác định đúng sinh viên đã đăng ký. | Ma trận phổ `Kaldi Fbank [1, T, 80]` $\rightarrow$ Vector đặc trưng **512 chiều**. |

---

## 2. Chi tiết Luồng Hoạt động (One-Shot Pipeline)

### 2.1. Giai đoạn Đăng ký giọng mẫu (Enrollment)
1. Người dùng nhấn nút **Đăng ký giọng mẫu** và đọc `"Xin chào UTH"`.
2. `AudioRecord` thu âm chuẩn `16,000 Hz`, Mono, 16-bit PCM.
3. Dữ liệu PCM được tiền xử lý theo chuẩn **Kaldi Fbank 80-dim** và đưa vào model **3D-Speaker CAM++** để trích xuất vector đại diện 512 chiều (đã chuẩn hóa L2).
4. Vector này được lưu cục bộ dưới dạng file nhị phân `voice_<student_id>.dat` trong thư mục ứng dụng (cùng cấp với ảnh avatar, không cần thay đổi cấu trúc bảng SQLite).

### 2.2. Giai đoạn Xác thực (Verification — Đọc 1 lần)
1. **Thu âm duy nhất:** `AudioRecord` ghi lại 1 đoạn `short[] pcm` (khoảng 3.5 – 4.0 giây).
2. **Kiểm tra nội dung (Vosk + Grammar Constraint):**
   - Vì từ điển tiếng Việt của Vosk không có từ viết tắt tiếng Anh `"UTH"`, hệ thống sử dụng **Grammar Constraint** giới hạn không gian tìm kiếm gồm các âm tiếng Việt tương ứng (`"xin chào"`, `"u"`, `"tê"`, `"tế"`, `"hát"`, `"hắc"`, `"[unk]"`).
   - Chuỗi trả về được chuẩn hóa (bỏ dấu, chữ thường) và đối chiếu. Nếu đọc sai câu lệnh hoặc rơi vào `[unk]` $\rightarrow$ **Chặn ngay (FAIL)**.
3. **Kiểm tra chống giả mạo (AASIST-L):**
   - Mảng `pcm` được lặp vòng (tile) cho đủ `64600` mẫu (~4.03 giây) thay vì chèn khoảng lặng `0` (tránh tạo biên giả) và chuẩn hóa biên độ về `[-1.0, 1.0]`.
   - Model trả về 2 giá trị `[spoofLogit, realLogit]`, tính xác suất người thật bằng Softmax:
     $$P(\text{Real}) = \frac{e^{\text{realLogit}}}{e^{\text{spoofLogit}} + e^{\text{realLogit}}}$$
   - Nếu $P(\text{Real}) < \text{ANTISPOOF\_REAL\_THRESHOLD}$ $\rightarrow$ **Cảnh báo âm thanh giả mạo (FAIL)**.
4. **Kiểm tra đúng người (3D-Speaker CAM++):**
   - Trích xuất vector hiện tại $B$ (512 chiều) từ chính mảng `pcm` đó.
   - Đọc vector mẫu $A$ từ `voice_<student_id>.dat` và tính độ tương đồng **Cosine Similarity**:
     $$\text{Similarity}(A, B) = \frac{A \cdot B}{\|A\| \times \|B\|} = \sum_{i=1}^{512} A_i \cdot B_i$$
   - Nếu $\text{Similarity} \ge 0.58$ (`VOICE_MATCH_THRESHOLD = 0.58f`) $\rightarrow$ **Xác thực thành công (PASS)**.

---

## 3. Cơ chế Nhận diện Đúng Người (Tại sao CAM++ phân biệt được giọng?)

Giọng nói mỗi người mang đặc trưng sinh học riêng biệt từ cấu tạo dây thanh quản, vòm họng và khoang mũi. Quá trình trích xuất đặc trưng gồm 2 bước:

1. **Tiền xử lý chuẩn Kaldi Fbank (80 chiều): Kaldi Fbank 80 chiều là phương pháp biến đổi tín hiệu âm thanh (sóng âm) thành các đặc trưng số học để mô hình AI có thể phân tích giọng nói.**
   - Cắt sóng âm thành các khung `25ms` (400 mẫu), bước trượt `10ms` (160 mẫu).
   - Khử DC Offset trên biên độ 16-bit gốc, áp dụng bộ lọc **Pre-emphasis (`0.97`)** để nhấn mạnh tần số cao và cửa sổ **Povey** để tránh gãy sóng ở biên khung.
   - Biến đổi **FFT (512 điểm)** sang miền tần số, lọc qua **80 bộ lọc Mel** (tính theo tần số thực, không làm tròn số nguyên để giữ nguyên dải trầm của giọng nói) rồi lấy $\log$.
   - Áp dụng **CMN (Cepstral Mean Normalization)**: trừ đi trung bình của từng kênh Mel trên toàn đoạn âm thanh nhằm loại bỏ ảnh hưởng của khoảng cách nói xa/gần và tiếng ồn nền tĩnh.
2. **Mạng Deep Learning CAM++ (Context-Aware Masking++):**
   - Mạng nơ-ron tích chập đa tầng tập trung vào các **tần số cộng hưởng (Formant)** và **âm sắc dây thanh quản**, bất biến với nội dung chữ nói hay độ lớn âm lượng.
   - Các vector cùng một người nói sẽ hội tụ gần nhau trong không gian 512 chiều (Cosine cao), còn người khác sẽ tách xa nhau (Cosine gần 0 hoặc âm).

---

## 4. Kết quả Thực nghiệm trên Thiết bị Thật (Logcat)

| Kịch bản kiểm thử | Kết quả Vosk | `realProb` (AASIST-L) | `Similarity` (CAM++) | Kết luận hệ thống |
| :--- | :--- | :---: | :---: | :--- |
| **Chính chủ đọc đúng câu** | `"xin chào u tê hát"` | `99.49%` | `71.54%` | **PASS** (Đạt cả 3 tầng) |
| **Người khác đọc đúng câu** | `"xin chào u tê hát"` | `> 95%` | `-5.05%` | **FAIL** (Bị CAM++ chặn) |
| **Chính chủ đọc sai câu lệnh** | `""` / `"xin chào"` | *(Bỏ qua)* | *(Bỏ qua)* | **FAIL** (Bị Vosk chặn ngay) |
| **Giọng tạo bằng AI / TTS** | `"xin chào u tê hát"` | `1.19% – 54.45%` | *(Bỏ qua)* | **FAIL** (Bị AASIST-L chặn) |

---
