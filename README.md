# IriAegis 26T

<p align="center">
  <strong>Ứng dụng Android quản lý lớp học và điểm danh bằng nhận diện khuôn mặt & mã QR.</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Language-Java%2017-orange?logo=openjdk&logoColor=white" alt="Java 17">
  <img src="https://img.shields.io/badge/Android%20SDK-23--36-34A853" alt="Android SDK 23-36">
  <img src="https://img.shields.io/badge/Version-2.1.0-5865F2" alt="Version 2.1.0">
</p>

> [!IMPORTANT]
> Trước khi build, cài **Git LFS** và chạy `git lfs install && git lfs pull`. Kiểm tra file `app/src/main/assets/w600k_r50.onnx` có dung lượng **174.383.860 byte** (nếu chỉ có ~134 byte thì file vẫn là con trỏ LFS).

---

## Giới thiệu

**IriAegis 26T** hỗ trợ 2 chế độ hoạt động:
- **Standalone (Offline):** Lưu và xử lý dữ liệu trực tiếp trên thiết bị bằng SQLite & Room.
- **Server Mode:** Đồng bộ dữ liệu hai chiều với Backend [Project_HKDN](https://github.com/trungkhanh253/Project_HKDN).

## Chức năng chính

- **Phân quyền 3 vai trò:** `Super Admin`, `Admin` (Giảng viên) và `Student` (Sinh viên tự xem lịch, điểm danh và cập nhật thông tin).
- **Điểm danh khuôn mặt & chống giả mạo:** Kết hợp ML Kit Face Detection, MobileFaceNet (192D/512D), ResNet50 ONNX (`w600k_r50.onnx`) và kiểm tra liveness.
- **Điểm danh QR & lịch học linh hoạt:** Hỗ trợ quét QR, nhiều ca trong ngày và ca học qua đêm.
- **Quản lý lớp học & đồng bộ 2 chiều:** Quản lý môn học, sinh viên, cảnh báo chuyên cần, đối soát lịch chuyên cần và đồng bộ nền qua WorkManager.
- **Báo cáo, CSV & Sao lưu:** Nhập/xuất CSV, gửi báo cáo điểm danh qua email, sao lưu & khôi phục database mã hóa, hỗ trợ Dark Mode.

## Yêu cầu

- Android Studio hỗ trợ AGP `9.0.1`
- JDK 17 & Android SDK 36
- Thiết bị/Emulator chạy Android 6.0 (API 23) trở lên

## Build & Chạy ứng dụng

```bash
git clone https://github.com/VuDungGL/IrisSample-Android-Team2.git
cd IrisSample-Android-Team2
git lfs install
git lfs pull
```

- **Build APK đầy đủ:**
  ```bash
  # Linux / macOS
  ./gradlew :app:assembleDebug

  # Windows (PowerShell)
  .\gradlew.bat :app:assembleDebug
  ```
- **Build APK nhẹ cho điện thoại thật (`arm64-v8a`):**
  ```bash
  ./gradlew :app:assembleDebug -PapkAbi=arm64-v8a
  ```
- File APK đầu ra: `app/build/outputs/apk/debug/app-debug.apk`

## Kiểm thử

```bash
./gradlew :app:testDebugUnitTest        # Unit & Robolectric tests
./gradlew :app:lintDebug                # Android Lint
./gradlew :app:connectedDebugAndroidTest # Instrumented tests trên thiết bị/emulator
```
