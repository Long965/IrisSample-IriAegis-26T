# 📋 QUY TRÌNH KIỂM THỬ XÁC THỰC GIỌNG NÓI (VOICE TEST GUIDE)
*(Tài liệu hướng dẫn dành cho Tester / QA)*

Tài liệu này cung cấp các bước thực hiện ngắn gọn, rõ ràng để Tester kiểm thử tính năng **Xác thực giọng nói & Chống giả mạo 3 lớp (Vosk Offline + AASIST-L + 3D-Speaker CAM++)** trên ứng dụng Android.

---

## 🟢 1. Môi trường & Điều kiện chuẩn bị

* **Thiết bị:** 01 Điện thoại Android thật (Android 8.0 trở lên) hoặc Emulator có hỗ trợ Micro.
* **Quyền ứng dụng:** Đảm bảo đã cấp quyền **Microphone (Ghi âm)** cho app.
* **Môi trường:** Phòng bình thường (có thể có tiếng ồn nhẹ).
* **Câu từ khóa chuẩn:** **`"xin chào u tê hát"`** *(Yêu cầu đọc rõ từ, tròn vành, tốc độ bình thường)*.

---

## 🧪 2. Các Bước Thực Hiện Kiểm Thử (Test Cases)

### 📌 Test Case 01: Ghi danh mẫu giọng nói chính chủ (Voice Enrollment)
* **Bước 1:** Mở ứng dụng $\rightarrow$ Vào màn hình **Ghi danh giọng nói** (hoặc tạo tài khoản).
* **Bước 2:** Bấm và giữ nút **Micro / Ghi âm**.
* **Bước 3:** Đọc rõ ràng câu từ khóa: **`"xin chào u tê hát"`** rồi thả nút.
* **Kỳ vọng (Pass):** Ứng dụng báo `✅ Đã lưu mẫu giọng nói thành công!` và lưu vector đặc trưng.

---

### 📌 Test Case 02: Xác thực chính chủ hợp lệ (Valid Owner Check-in)
* **Bước 1:** Vào màn hình **Xác thực giọng nói**.
* **Bước 2:** **Chính chủ** (người đã ghi danh ở TC01) bấm nút Micro.
* **Bước 3:** Đọc đúng câu từ khóa: **`"xin chào u tê hát"`**.
* **Kỳ vọng (Pass):** Ứng dụng báo `✅ Xác thực giọng nói thành công!`.

---

### 📌 Test Case 03: Người khác cố tình đọc đúng câu lệnh (Imposter Attack)
* **Bước 1:** Vào màn hình **Xác thực giọng nói**.
* **Bước 2:** Cho **người khác (không phải chính chủ)** bấm nút Micro.
* **Bước 3:** Người đó đọc đúng câu từ khóa: **`"xin chào u tê hát"`**.
* **Kỳ vọng (Pass):** Ứng dụng từ chối và báo `❌ Giọng nói không khớp với chính chủ!`.

---

### 📌 Test Case 04: Chính chủ đọc sai câu lệnh / từ khóa (Wrong Keyword)
* **Bước 1:** Vào màn hình **Xác thực giọng nói**.
* **Bước 2:** **Chính chủ** bấm nút Micro nhưng đọc sai câu lệnh (Ví dụ: `"xin chào"`, `"xin chào việt nam"`, hoặc đọc từ bất kỳ).
* **Kỳ vọng (Pass):** Ứng dụng dừng ngay lập tức và báo `❌ Bạn đọc không đúng câu lệnh bắt buộc!`.

---

### 📌 Test Case 05: Giả mạo bằng giọng AI / Loa ngoài (Synthetic TTS Attack)
* **Bước 1:** Dùng 1 điện thoại khác mở công cụ Text-to-Speech (Google Dịch, FPT.AI, Zalo AI...) tạo câu thoại: `"xin chào u tê hát"`.
* **Bước 2:** Bấm nút Micro trên máy test và phát đoạn âm thanh AI từ loa ngoài áp sát vào Micro máy test.
* **Kỳ vọng (Pass):** Ứng dụng báo `❌ Phát hiện giọng nói AI / Giả mạo!`.

---

### 📌 Test Case 06: Kiểm thử chế độ Offline (Không có Internet)
* **Bước 1:** Tắt toàn bộ Wifi và 4G/5G trên điện thoại.
* **Bước 2:** Thực hiện lại **Test Case 02** (Chính chủ đọc) và **Test Case 03** (Người lạ đọc).
* **Kỳ vọng (Pass):** Tất cả bước xử lý hoàn toàn Offline trong **~1.2 – 1.5 giây**, không báo lỗi kết nối mạng.

---

## 📊 3. Bảng Ghi Nhận Kết Quả Kiểm Thử (Test Log Sheet)

| STT | Kịch bản Kiểm thử | Thao tác Thực hiện | Kết quả Kỳ vọng | Đánh giá |
| :---: | :--- | :--- | :--- | :---: |
| 1 | Ghi danh giọng mẫu | Chính chủ đọc `"xin chào u tê hát"` | Báo lưu mẫu thành công | [ ] Pass  [ ] Fail |
| 2 | Xác thực chính chủ | Chính chủ đọc `"xin chào u tê hát"` | Báo `Xác thực thành công` | [ ] Pass  [ ] Fail |
| 3 | Người lạ đọc đúng từ | Người khác đọc `"xin chào u tê hát"` | Báo `Giọng không khớp` | [ ] Pass  [ ] Fail |
| 4 | Đọc sai câu từ khóa | Chính chủ đọc `"xin chào"` | Báo `Đọc không đúng câu` | [ ] Pass  [ ] Fail |
| 5 | Tấn công giọng AI/TTS | Phát file giọng AI qua loa ngoài | Báo `Phát hiện giọng AI` | [ ] Pass  [ ] Fail |
| 6 | Kiểm thử Offline | Tắt Wifi/4G và thực hiện test | Chạy mượt trong 1.5s | [ ] Pass  [ ] Fail |
