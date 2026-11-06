# 🚀 BÁO CÁO CHUYỂN ĐỔI: PHIÊN BẢN CŨ ➔ PHIÊN BẢN MỚI

## 📌 1. TỔNG QUAN THAY ĐỔI (SUMMARY)

- Bổ sung Room Database để quản lý sinh viên và dữ liệu khuôn mặt.
- Cải tiến phát hiện khuôn mặt trùng lặp bằng vector 192 chiều và Cosine Similarity.
- Nâng cấp Android SDK, Gradle, Android Gradle Plugin và Java.
- Bổ sung migration database an toàn, kiểm thử tự động và GitHub Actions CI/CD.
- Cải thiện quản lý ảnh, transaction và khả năng tương thích Android mới.

---

## 🔍 2. CHI TIẾT CÁC THAY ĐỔI (DETAILED CHANGELOG)

### 🟢 2.1. Thành phần Mới (Added)

- **Room persistence layer**:
  - `database/StudentEntity.java`
  - `database/StudentDao.java`
  - `database/StudentRepository.java`
  - `database/StudentSchema.java`
  - `database/face/FaceDatabase.java`
  - `database/face/FaceEmbeddingEntity.java`
  - `database/face/FaceEmbeddingDao.java`
  - `database/face/FaceRepository.java`
- **Face matching**:
  - `FaceMatcher.java`
  - `FaceSimilarityCalculator.java`
  - `FaceEmbeddingConverter.java`
  - `DuplicateCheckResult.java`
- **Image and registration lifecycle**:
  - `FacePhotoFiles.java`
  - `FaceRegistrationSaver.java`
  - `IrisApplication.java`
- **Testing and schemas**:
  - Unit tests for duplicate detection, embedding conversion and similarity.
  - Instrumentation tests for Room/database contracts.
  - Exported Room schema version `21`.
- **Automation and documentation**:
  - `.github/workflows/android-ci.yml`
  - `scripts/verify-native-alignment.ps1`
  - `docs/CV1_REVIEW.md`

### 🔴 2.2. Thành phần Bị Xóa (Removed)

- `app/src/main/res/drawable/logout.png` bị thay thế bằng `logout.jpg`.
- Cơ chế upgrade database bằng cách `DROP TABLE` toàn bộ dữ liệu bị loại bỏ.
- TensorFlow Lite dependencies cũ được thay thế bằng LiteRT:
  - Cũ: `tensorflow-lite:2.14.0`, `tensorflow-lite-support:0.4.4`
  - Mới: `com.google.ai.edge.litert:litert:1.4.2`

### 🟡 2.3. Thành phần Cập nhật / Sửa đổi (Modified)

| Thành phần / Tệp | Nội dung cũ (Old) | Nội dung mới (New) | Mục đích thay đổi |
| :--- | :--- | :--- | :--- |
| `app/build.gradle` | compile SDK 29, min SDK 19, Java 8 | compile SDK 36, min SDK 23, target SDK 36, Java 17 | Hỗ trợ Android và toolchain hiện đại |
| `build.gradle` | Android Gradle Plugin 7.4.2 | Android Gradle Plugin 9.0.1 | Đồng bộ với Gradle mới |
| `gradle-wrapper.properties` | Gradle cũ | Gradle 9.1.0 | Tương thích AGP 9 |
| `app/build.gradle` | Chưa có Room | Room 2.8.5, compiler và testing | Bổ sung persistence layer |
| `DatabaseHelper.java` | Database version 20 | Database version 21 | Thêm embedding và schema mới |
| `DatabaseHelper.java` | Xóa bảng khi upgrade | Migration 20 ➔ 21 có kiểm tra lỗi | Bảo toàn dữ liệu người dùng |
| `DatabaseHelper.java` | Sinh viên không có embedding | Thêm cột `embedding` dạng BLOB | Lưu vector cùng bản ghi sinh viên |
| `FaceMatchHelper.java` | Cấp phát buffer mỗi lần inference | Tái sử dụng buffer, kiểm tra tensor contract | Giảm cấp phát và phát hiện model sai sớm |
| `FaceMatchHelper.java` | Không kiểm tra đầu vào đầy đủ | Kiểm tra bitmap, NaN, Infinity và vector hợp lệ | Tăng độ ổn định nhận diện |
| `AddStudentActivity.java` | Tự xử lý logic ảnh và embedding | Ủy quyền cho repository/helper | Giảm độ phức tạp Activity |
| `AdminDetailActivity.java` | Lưu dữ liệu và khuôn mặt riêng rẽ | Lưu theo transaction và kiểm tra duplicate tập trung | Đảm bảo nhất quán dữ liệu |
| `ProfileActivity.java` | Cập nhật trực tiếp | Sử dụng repository chung | Đồng nhất luồng cập nhật |
| `AndroidManifest.xml` | Chưa có Application class | Đăng ký `.IrisApplication` | Hỗ trợ edge-to-edge |
| `AndroidManifest.xml` | Camera mặc định bắt buộc | Camera `required="false"` | Cho phép cài trên thiết bị không có camera |
| `AndroidManifest.xml` | Storage permission không giới hạn | Giới hạn theo `maxSdkVersion` | Phù hợp permission model mới |
| `android-ci.yml` | Chưa có pipeline đầy đủ | Build, test, lint, upload APK và release tag | Tự động hóa CI/CD |

---

## ⚡ 3. ĐÁNH GIÁ TÁC ĐỘNG & LƯU Ý (IMPACT & NOTES)

- 🎯 **Hiệu năng & Tối ưu:**
  - Tái sử dụng buffer inference giúp giảm cấp phát bộ nhớ.
  - Room DAO và transaction cải thiện tính nhất quán khi ghi dữ liệu.
  - Embedding được lưu dưới dạng BLOB 768 bytes.
  - Decode ảnh có giới hạn kích thước và xử lý EXIF.
  - Tính toán similarity dùng `double` và kiểm tra giá trị không hợp lệ.

- 🎯 **Độ chính xác:**
  - Model phải có contract `[1,112,112,3] ➔ [1,192]`.
  - Vector phải có đúng 192 phần tử.
  - Ngưỡng phát hiện duplicate hiện là `0.75`, cần hiệu chỉnh bằng dữ liệu thực tế.

- ⚠️ **Lưu ý Breaking Changes:**
  - Thiết bị Android dưới API 23 không còn được hỗ trợ.
  - Database chỉ hỗ trợ migration rõ ràng từ version `20 ➔ 21`.
  - Môi trường build yêu cầu JDK 17.
  - Deep link đã bỏ `autoVerify=true`.
  - CI cần cài Android SDK Platform 36 để đồng bộ với `compileSdk = 36`.

- 🛠️ **Hướng dẫn nâng cấp (Migration Steps):**
  1. Sử dụng JDK 17 và Gradle 9.1.0.
  2. Cài Android SDK Platform 36 và build tools tương thích.
  3. Đảm bảo database hiện tại đang ở version 20 trước khi nâng cấp.
  4. Chạy unit test và instrumentation test liên quan đến Room/face matching.
  5. Kiểm tra lại deep link sau khi bỏ `autoVerify`.
  6. Hiệu chỉnh ngưỡng `0.75` bằng dữ liệu khuôn mặt thực tế.
  7. Không hard-code thông tin SMTP trong source hoặc BuildConfig khi phát hành.
  8. Bảo vệ database, file backup và embedding vì BLOB không phải mã hóa.
