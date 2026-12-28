# IriAegis 26T — Ứng dụng Điểm danh & Quản lý Lớp học Android

<p align="center">
  <strong>Ứng dụng Android hỗ trợ quản lý lớp học, điểm danh sinh trắc học khuôn mặt (chống giả mạo) & mã QR, hoạt động linh hoạt ở cả chế độ Standalone (offline) và Server Mode (đồng bộ 2 chiều).</strong>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/Platform-Android-3DDC84?logo=android&logoColor=white" alt="Android">
  <img src="https://img.shields.io/badge/Language-Java%2017-orange?logo=openjdk&logoColor=white" alt="Java 17">
  <img src="https://img.shields.io/badge/Min%20SDK-23%20(Android%206.0)-34A853" alt="Min SDK 23">
  <img src="https://img.shields.io/badge/Target%20SDK-36-1A73E8" alt="Target SDK 36">
  <img src="https://img.shields.io/badge/Version-2.1.0-5865F2" alt="Version 2.1.0">
</p>

> [!IMPORTANT]
> **Yêu cầu bắt buộc trước khi build (Git LFS):**
> Dự án sử dụng Git LFS cho mô hình nhận diện khuôn mặt. Sau khi clone, chạy:
> ```bash
> git lfs install
> git lfs pull
> ```
> Kiểm tra file `app/src/main/assets/w600k_r50.onnx` phải có dung lượng **174.383.860 byte** (~166 MB). Nếu chỉ có ~134 byte nghĩa là bạn chưa tải file thật từ Git LFS.

---

## 1. Tổng quan hệ thống

**IriAegis 26T** là ứng dụng Android của **Nhóm 2**, tích hợp đồng bộ dữ liệu hai chiều với Backend **Nhóm 1** ([Project_HKDN](https://github.com/trungkhanh253/Project_HKDN)).

- **Chế độ Standalone (Offline-first):** Toàn bộ dữ liệu được lưu và xử lý ngay trên thiết bị bằng SQLite + Android Room; phù hợp dùng độc lập không cần máy chủ.
- **Chế độ Server Mode (Đồng bộ 2 chiều):** Kết nối tới Backend API (JWT Bearer + tự động refresh token) để đồng bộ dữ liệu lớp học, sinh viên, điểm danh, lịch chuyên cần, báo cáo email và khuôn mặt giữa nhiều thiết bị.
- **Tài liệu tích hợp chi tiết:**
  - [Hướng dẫn tích hợp Backend & Android](docs/integration-backend-android.md)
  - [Báo cáo chi tiết tích hợp Nhóm 1 và Nhóm 2](docs/Bao-cao-chi-tiet-tich-hop-Nhom-1-Nhom-2.docx)

---

## 2. Chức năng chính

### Phân quyền 3 vai trò
- **Super Admin:** Toàn quyền quản lý hệ thống, tài khoản giảng viên/admin, môn học, sinh viên, gửi báo cáo email tự động và sao lưu/khôi phục dữ liệu.
- **Admin (Giảng viên):** Quản lý môn học được phân công, sinh viên ghi danh, lịch điểm danh, cảnh báo chuyên cần và chấm công lớp học.
- **Student (Sinh viên):** Giao diện tự phục vụ riêng gồm 3 tab (*Trang chủ*, *Môn học*, *Cá nhân*) để xem lịch học hôm nay, tự điểm danh QR/khuôn mặt và cập nhật thông tin liên hệ.

### Điểm danh & Nhận diện khuôn mặt
- **Nhận diện khuôn mặt On-Device & Server:** Kết hợp **ML Kit Face Detection**, mô hình **MobileFaceNet (192D / 512D)** và **ResNet50 (`w600k_r50.onnx`)**, kiểm tra trùng lặp khuôn mặt khi đăng ký.
- **Chống giả mạo (Liveness / Anti-Spoofing):** Kiểm tra ảnh thật, thử thách ánh sáng (flash challenge) và quản lý vòng đời camera an toàn khi chuyển ứng dụng.
- **Điểm danh QR & Lịch linh hoạt:** Hỗ trợ điểm danh mã QR, nhiều ca học trong cùng một ngày và **ca học qua đêm**.

### Quản lý lớp học, đồng bộ & báo cáo
- **Đồng bộ 2 chiều (Outbox + CDC):** SQLite Trigger ghi nhận thay đổi tự động vào `sync_outbox`, đồng bộ nền bằng `WorkManager`, phân trang Push/Pull và đối soát lịch chuyên cần (three-way merge + hộp thoại xử lý xung đột ngày ghi danh).
- **Cảnh báo chuyên cần & Báo cáo Email:** Thống kê chuyên cần theo ca/buổi, biểu đồ trực quan, xuất CSV và gửi báo cáo email tự động sau giờ học qua Backend.
- **Nhập CSV & Sao lưu mã hóa:** Nhập danh sách sinh viên, môn học, giảng viên từ file CSV; sao lưu và khôi phục database có mã hóa mật khẩu cho Super Admin.
- **Giao diện thân thiện:** Hỗ trợ **Dark Mode** (`values-night`), cỡ chữ lớn (tới 1.4x) trên màn hình hẹp và hướng dẫn trực quan theo vai trò.

---

## 3. Công nghệ sử dụng

| Thành phần | Công nghệ |
| :--- | :--- |
| **Nền tảng & Ngôn ngữ** | Android (`minSdk 23`, `compileSdk / targetSdk 36`), Java 17 |
| **Giao diện** | AndroidX, AppCompat, Material Components, MPAndroidChart |
| **Cơ sở dữ liệu** | SQLite (Triggers + Outbox CDC) & Android Room |
| **Mạng & Đồng bộ nền** | Retrofit, OkHttp (JWT + `TokenAuthenticator`), Jetpack WorkManager |
| **AI & Sinh trắc học** | ML Kit Face Detection, TensorFlow Lite / LiteRT, ONNX Runtime (`w600k_r50.onnx`) |
| **Build & CI/CD** | Gradle Wrapper (AGP `9.0.1`), GitHub Actions (`Android CI/CD`, `Backend headless checks`) |

---

## 4. Yêu cầu môi trường

- **Android Studio** hỗ trợ Android Gradle Plugin `9.0.1`.
- **JDK 17** (khuyến nghị Eclipse Temurin 17).
- **Android SDK 36** (`platforms;android-36`, `build-tools`).
- **Git LFS** (để tải mô hình ONNX).
- Thiết bị Android hoặc Emulator chạy **Android 6.0 (API 23)** trở lên.

---

## 5. Hướng dẫn cài đặt & Build

### 5.1. Clone mã nguồn
```bash
git clone https://github.com/VuDungGL/IrisSample-Android-Team2.git
cd IrisSample-Android-Team2
git lfs install
git lfs pull
```

### 5.2. Mở bằng Android Studio
1. Mở thư mục dự án bằng Android Studio và chờ **Gradle Sync** hoàn tất.
2. Chọn cấu hình chạy `app`, kết nối điện thoại thật (bật *USB Debugging*) hoặc Emulator rồi nhấn **Run**.
3. Cấp quyền Camera và Thông báo khi ứng dụng yêu cầu.

### 5.3. Build APK bằng dòng lệnh

**Build đầy đủ (hỗ trợ cả Emulator & thiết bị thật):**
```bash
# Linux / macOS
./gradlew :app:assembleDebug

# Windows (PowerShell)
.\gradlew.bat :app:assembleDebug
```

**Build gọn nhẹ cho điện thoại thật (chỉ đóng gói ABI `arm64-v8a`):**
```bash
# Linux / macOS
./gradlew :app:assembleDebug -PapkAbi=arm64-v8a

# Windows (PowerShell)
.\gradlew.bat :app:assembleDebug -PapkAbi=arm64-v8a
```

File APK sau khi build nằm tại:
```text
app/build/outputs/apk/debug/app-debug.apk
```

---

## 6. Cấu trúc thư mục

```text
IrisSample-Android-Team2/
├── .github/workflows/       # GitHub Actions (android-ci.yml, backend-ci.yml)
├── app/
│   ├── schemas/             # Room database schemas
│   └── src/
│       ├── main/
│       │   ├── assets/      # Mô hình AI (MobileFaceNet, w600k_r50.onnx) & tài nguyên
│       │   ├── java/        # Activity, Sync Engine, Auth, Face AI, Database
│       │   └── res/         # Layout, Drawable, Dark Mode (values-night)
│       ├── test/            # Unit tests & Robolectric tests
│       └── androidTest/     # Instrumented tests trên thiết bị/emulator
├── backend/                 # Bản chụp & kiểm thử headless phía server
└── docs/                    # Tài liệu tích hợp, benchmark & báo cáo
```

---

## 7. Kiểm thử & Chất lượng mã nguồn

- **Chạy toàn bộ Unit Test & Robolectric Test:**
  ```bash
  ./gradlew :app:testDebugUnitTest
  ```
- **Chạy kiểm tra Android Lint:**
  ```bash
  ./gradlew :app:lintDebug
  ```
- **Chạy Instrumented Test trên thiết bị / Emulator:**
  ```bash
  ./gradlew :app:connectedDebugAndroidTest
  ```

---

## 8. Lưu ý bảo mật & vận hành

- **Quyền thiết bị:** Ứng dụng cần quyền Camera cho các luồng đăng ký khuôn mặt, chống giả mạo và quét QR điểm danh.
- **Kết nối mạng:** Bản Debug cho phép HTTP cục bộ để kiểm thử LAN/Emulator; bản Release yêu cầu **HTTPS** và cấu hình khóa ký riêng (`signingConfig`).
- **Dữ liệu & mật khẩu:** Không commit mật khẩu thật, API key, khóa ký phát hành hoặc dữ liệu sinh viên thật vào repository công khai. Luôn sao lưu database trước khi gỡ cài đặt ứng dụng ở chế độ Standalone.
