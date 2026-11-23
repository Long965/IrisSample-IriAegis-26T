# BÁO CÁO BENCHMARK

**Ngày đo:** 13/11/2026
**Commit:** `e3cc587`
**Thiết bị:** Xiaomi M2007J3SG (Android 12, ARM64)
**Dữ liệu:** 5 ảnh sinh viên thật, 5 người
**Kết quả test:** 3/3 test pass

---

## 1. Kết quả tốc độ trung bình

### 1.1 Trích xuất khuôn mặt và vector

| Công việc | Thời gian trung bình |
| :--- | ---: |
| Phát hiện khuôn mặt bằng ML Kit | 34.78 ms |
| Cắt vùng khuôn mặt | 0.65 ms |
| Trích xuất vector 192 chiều | 30.64 ms |
| Tổng phát hiện + cắt + trích xuất | 66.08 ms |

### 1.2 Lưu và đọc vector với Room

| Công việc | Thời gian trung bình |
| :--- | ---: |
| Lưu vector vào Room | 2.10 ms |
| Đọc một vector từ Room | 0.26 ms |
| So sánh 1-1 hai vector | 0.024 ms |
| Quét 1-N với 5 người | 0.47 ms |
| Quét 1-N tính cho mỗi người | 0.094 ms |

Số liệu trong bảng là trung bình cộng của 3 phiên đo.

---

## 2. Quy trình test

1. **Chuẩn bị dữ liệu:** dùng 5 ảnh sinh viên thật, mỗi ảnh có đúng một khuôn mặt. Ảnh được đặt trong `benchmark-faces/` và đẩy vào thư mục `benchmark_faces` của app trên thiết bị.
2. **Cấu hình model:** MobileFaceNet TFLite float32, đầu vào `112x112x3`, đầu ra `192` chiều. Model chạy với XNNPACK và 4 thread.
3. **Cấu hình phát hiện:** ML Kit `PERFORMANCE_MODE_FAST`, `minFaceSize = 0.15`.
4. **Warm-up:** model được chạy một lần với ảnh giả; pipeline được chạy một lượt với ảnh thật trước khi đo.
5. **Đo pipeline ảnh:** 3 phiên, mỗi phiên 5 ảnh × 10 lần lặp. Mỗi mẫu đo riêng thời gian phát hiện, cắt và trích xuất vector.
6. **Đo Room và so sánh:** trích xuất vector của 5 người, lưu vào Room in-memory. Warm-up 200 vòng, sau đó đo 3 phiên × 1.000 vòng cho lưu, đọc, so sánh 1-1 và quét 1-N trên 5 người.
7. **Ghi nhận kết quả so sánh:** 1-1 giữa hai người khác nhau trả về không trùng khớp; 1-N trả về kết quả trùng khớp trong danh sách 5 người.
8. **Tính trung bình:** lấy trung bình cộng kết quả của 3 phiên đo cho từng công việc.

---

## 3. Hướng dẫn chạy test

### 3.1 Chuẩn bị

- Cài Android SDK, JDK và kết nối điện thoại qua USB debugging.
- Đặt 5 ảnh thật vào `benchmark-faces/` (định dạng `.jpg`, `.jpeg` hoặc `.png`).
- Không commit ảnh thật; thư mục này đã nằm trong `.gitignore`.

### 3.2 Chạy trên điện thoại

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-face-benchmark.ps1 `
  -SkipEmulatorStart -SkipAppClear -AdbInstrumentation `
  -FacesDir benchmark-faces -SettleSeconds 15
```

- `-FacesDir benchmark-faces`: đẩy 5 ảnh thật vào app trên thiết bị.
- `-SkipAppClear`: giữ dữ liệu app hiện có.
- `-AdbInstrumentation`: cài APK và chạy test bằng `adb`, tránh lỗi `INSTALL_FAILED_USER_RESTRICTED` trên MIUI.

### 3.3 Chạy trên emulator

Khởi động emulator trước, sau đó chạy:

```powershell
powershell -ExecutionPolicy Bypass -File scripts\run-face-benchmark.ps1 `
  -SkipEmulatorStart -FacesDir benchmark-faces -SettleSeconds 15
```

Script ưu tiên emulator nếu emulator đang kết nối.

### 3.4 Chạy trực tiếp bằng Gradle

```powershell
.\gradlew.bat :app:connectedDebugAndroidTest `
  "-Pandroid.testInstrumentationRunnerArguments.class=com.iritech.irissample.FaceBenchmarkTest"
```

Trên điện thoại MIUI, nếu gặp `INSTALL_FAILED_USER_RESTRICTED`, dùng cách chạy bằng `-AdbInstrumentation` ở mục 3.2.

### 3.5 Đọc kết quả

Kết quả được lưu tại:

```text
docs/benchmark-results/<timestamp>-<commit>/
```

Các file chính:

- `logcat-benchmark.txt`: log thời gian từng phiên và kết quả test.
- `metadata.txt`: thiết bị, commit, cấu hình chạy.
- `device-getprop.txt`, `battery-*.txt`, `meminfo-*.txt`: thông tin thiết bị.

Xem nhanh các dòng kết quả:

```powershell
Select-String -Path docs\benchmark-results\*\logcat-benchmark.txt `
  -Pattern "real_pipeline,session=|real_room,session="
```

---

## 4. Kết luận

- Trích xuất vector 192 chiều trung bình **30.64 ms/khuôn mặt**, đạt mục tiêu **< 50 ms**.
- Một lượt xử lý ảnh hoàn chỉnh (phát hiện + cắt + trích xuất) trung bình **66.08 ms**.
- Lưu vector vào Room trung bình **2.10 ms**; đọc một vector trung bình **0.26 ms**.
- So sánh 1-1 trung bình **0.024 ms**.
- Quét 1-N với 5 người trung bình **0.47 ms**, tức **0.094 ms/người**.
- Kết quả ghi nhận: 1-1 không trùng khớp giữa hai người khác nhau; 1-N tìm thấy kết quả trùng khớp trong danh sách 5 người.

---

## 5. Dữ liệu gốc

- `docs/benchmark-results/20261113-223650-e3cc587/`
