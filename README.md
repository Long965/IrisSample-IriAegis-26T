<div align="center">

# IriAegis 26T

**Ứng dụng Android quản lý lớp học, điểm danh sinh trắc học khuôn mặt (chống giả mạo) & mã QR**

[![Android CI/CD](https://github.com/VuDungGL/IrisSample-Android-Team2/actions/workflows/android-ci.yml/badge.svg?branch=main)](https://github.com/VuDungGL/IrisSample-Android-Team2/actions/workflows/android-ci.yml)
[![Backend Headless Checks](https://github.com/VuDungGL/IrisSample-Android-Team2/actions/workflows/backend-ci.yml/badge.svg?branch=main)](https://github.com/VuDungGL/IrisSample-Android-Team2/actions/workflows/backend-ci.yml)
![Platform](https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white)
![Java](https://img.shields.io/badge/Java-17-orange?logo=openjdk&logoColor=white)
![SDK](https://img.shields.io/badge/API-23%20--%2036-34A853)
![Version](https://img.shields.io/badge/Version-2.1.0-5865F2)

</div>

---

> [!IMPORTANT]
> **Bắt buộc tải mô hình AI qua Git LFS trước khi build:**
> ```bash
> git lfs install && git lfs pull
> ```
> Đảm bảo file `app/src/main/assets/w600k_r50.onnx` có kích thước **174.383.860 byte** (~166 MB). Nếu chỉ ~134 byte, file vẫn là con trỏ Git LFS chưa được tải về.

---

## Tổng quan

**IriAegis 26T** là ứng dụng di động Android phục vụ quản lý sinh viên, môn học, lịch giảng dạy và điểm danh thông minh. Hệ thống được thiết kế theo kiến trúc **Local-First**, cho phép vận hành độc lập không cần mạng hoặc đồng bộ hai chiều với máy chủ trung tâm ([Project_HKDN](https://github.com/trungkhanh253/Project_HKDN)).

| Chế độ | Mô tả |
| :--- | :--- |
| **Standalone (Offline)** | Lưu trữ và nhận diện trực tiếp trên thiết bị bằng SQLite + Room và mô hình AI cục bộ. |
| **Server Mode (Đồng bộ 2 chiều)** | Kết nối REST API (JWT Bearer + tự động refresh token), đồng bộ nền qua WorkManager (CDC/Outbox) và đối soát lịch chuyên cần giữa nhiều thiết bị. |

---

## Phân quyền & Tính năng chính

### Phân quyền 3 vai trò

| Vai trò | Phạm vi chức năng |
| :--- | :--- |
| **Super Admin** | Quản lý toàn bộ hệ thống, tài khoản Admin/Giảng viên, môn học, sinh viên, cấu hình gửi báo cáo email tự động và sao lưu/khôi phục database mã hóa. |
| **Admin (Giảng viên)** | Quản lý môn học được phân công, ghi danh sinh viên, mở điểm danh khuôn mặt/QR, theo dõi cảnh báo chuyên cần và đối soát lịch học. |
| **Student (Sinh viên)** | Giao diện tự phục vụ 3 tab (*Trang chủ*, *Môn học*, *Cá nhân*): xem lịch học hôm nay, tự điểm danh khuôn mặt/QR và cập nhật thông tin liên hệ. |

### Điểm nổi bật kỹ thuật

- **Nhận diện khuôn mặt & Chống giả mạo (Liveness):**
  - Phát hiện khuôn mặt bằng **ML Kit**, trích xuất đặc trưng với **MobileFaceNet (192D / 512D)** và **ResNet50 ONNX (`w600k_r50.onnx`)**, tự động phát hiện trùng lặp khuôn mặt khi đăng ký.
  - Chống giả mạo qua thử thách ánh sáng (flash challenge), kiểm tra ảnh thật và bảo vệ phiên camera khi chuyển ứng dụng.
- **Điểm danh linh hoạt:**
  - Hỗ trợ điểm danh khuôn mặt, quét mã QR, nhiều ca học trong cùng một ngày và **ca học qua đêm**.
- **Đồng bộ 2 chiều tin cậy:**
  - Change Data Capture (CDC) bằng SQLite Triggers ghi nhận thay đổi vào `sync_outbox`, chống lặp bằng cờ `is_suppressed`, phân trang Push/Pull và three-way merge cho lịch chuyên cần.
- **Báo cáo, CSV & Giao diện:**
  - Nhập/xuất danh sách sinh viên, môn học, giảng viên từ CSV; thống kê chuyên cần kèm biểu đồ; gửi email báo cáo tự động sau buổi học.
  - Hỗ trợ **Dark Mode** (`values-night`), phóng to chữ lên đến `1.4x` trên màn hình hẹp và hướng dẫn trực quan theo từng vai trò.

---

## Công nghệ sử dụng

| Tầng | Công nghệ |
| :--- | :--- |
| **Nền tảng & Ngôn ngữ** | Android (`minSdk 23`, `compileSdk / targetSdk 36`), Java 17 |
| **Giao diện (UI)** | AndroidX, AppCompat, Material Components, MPAndroidChart |
| **Lưu trữ cục bộ** | SQLite (Triggers + Outbox CDC), Android Room |
| **Mạng & Tác vụ nền** | Retrofit, OkHttp (`TokenAuthenticator`), Jetpack WorkManager |
| **AI & Thị giác máy tính** | ML Kit Face Detection, TensorFlow Lite / LiteRT, ONNX Runtime |
| **Build & CI/CD** | Gradle Wrapper (AGP `9.0.1`), GitHub Actions |

---

## Cài đặt & Build

### Yêu cầu môi trường
- **Android Studio** hỗ trợ Android Gradle Plugin `9.0.1`
- **JDK 17** (khuyến nghị Eclipse Temurin 17)
- **Android SDK 36** & **Git LFS**
- Thiết bị hoặc Emulator chạy **Android 6.0 (API 23)** trở lên

### 1. Clone dự án & tải mô hình LFS
```bash
git clone https://github.com/VuDungGL/IrisSample-Android-Team2.git
cd IrisSample-Android-Team2
git lfs install
git lfs pull
```

### 2. Build APK

| Mục đích | Linux / macOS | Windows (PowerShell) |
| :--- | :--- | :--- |
| **APK Debug đầy đủ** *(Emulator + Máy thật)* | `./gradlew :app:assembleDebug` | `.\gradlew.bat :app:assembleDebug` |
| **APK gọn cho máy thật** *(chỉ `arm64-v8a`)* | `./gradlew :app:assembleDebug -PapkAbi=arm64-v8a` | `.\gradlew.bat :app:assembleDebug -PapkAbi=arm64-v8a` |

File APK sau khi build nằm tại:
```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## Cấu trúc dự án

```text
IrisSample-Android-Team2/
├── .github/workflows/       # CI/CD: android-ci.yml, backend-ci.yml
├── app/
│   ├── schemas/             # Room database schema history
│   └── src/
│       ├── main/
│       │   ├── assets/      # Mô hình AI (MobileFaceNet, w600k_r50.onnx)
│       │   ├── java/        # Activity, Sync, Auth, Face AI, Database
│       │   └── res/         # Layout, Drawable, Dark Mode (values-night)
│       ├── test/            # Unit & Robolectric tests
│       └── androidTest/     # Instrumented tests
└── backend/                 # Kiểm thử headless phía server
```

---

## Kiểm thử & Chất lượng mã nguồn

```bash
# Chạy toàn bộ Unit Test & Robolectric Test
./gradlew :app:testDebugUnitTest

# Kiểm tra Android Lint
./gradlew :app:lintDebug

# Chạy Instrumented Test trên thiết bị/emulator đang kết nối ADB
./gradlew :app:connectedDebugAndroidTest
```

Mọi thay đổi push lên `main` hoặc mở Pull Request đều tự động chạy **Android CI/CD** (build Debug, unit tests, lint) và **Backend headless checks**.

---

## Bảo mật & Lưu ý triển khai

- **Bản Debug vs. Release:** Bản Debug cho phép HTTP cục bộ để thuận tiện kiểm thử LAN/Emulator; bản Release bắt buộc **HTTPS** và yêu cầu cấu hình khóa ký riêng (`signingConfig`).
- **Dữ liệu nhạy cảm:** Không commit mật khẩu thật, API key, khóa ký phát hành hay dữ liệu sinh viên thật lên repository công khai. Luôn sao lưu dữ liệu trước khi gỡ cài đặt ứng dụng ở chế độ Standalone.
