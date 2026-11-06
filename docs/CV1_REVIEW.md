# Rà soát và bàn giao CV01

Ngày rà soát: 06/11/2026. Phạm vi: Standalone/Local, Room và duplicate matching; sửa các điểm tích hợp và tương thích Android có ảnh hưởng trực tiếp.

## Kết luận về bản ban đầu

Bản ban đầu chưa đáp ứng đầy đủ CV01 của kế hoạch chính. Danh sách file trong `Cv1.pdf` phần lớn đã tồn tại, nhưng việc có Entity/DAO và unit test chưa chứng minh được luồng lưu dữ liệu thực tế.

Các lỗi đã tìm thấy:

| Vấn đề | Ảnh hưởng | Thay đổi |
|---|---|---|
| Vector sinh viên chỉ nằm trong `face_biometrics.db` | Chưa đáp ứng yêu cầu vector ở bảng Sinh viên | Room quản lý chính bảng `students` trong `attendance.db`, bổ sung `embedding BLOB` |
| Kiểm tra `photoFile.exists()` trong vòng so trùng | Mất JPG khiến vector hợp lệ bị bỏ qua | Matching chỉ dùng vector, không kiểm tra file ảnh |
| Trả người đầu tiên vượt ngưỡng | Kết quả phụ thuộc thứ tự truy vấn | Quét và trả best match cùng score |
| Vector lỗi được trả là “không trùng” | Có thể cho lưu khi trích xuất thất bại | Đầu vào lỗi gây exception; luồng UI báo lỗi, không lưu |
| Update sinh viên không cập nhật embedding | Ảnh và vector có thể khác nhau | Thông tin và vector lưu trong cùng hàng, cùng giao dịch |
| Ghi Room bất đồng bộ sau khi `finish()` | Interpreter có thể đã đóng; UI báo thành công quá sớm | Chỉ báo thành công sau khi giao dịch hoàn tất |
| Admin/Profile và hai màn hình điểm danh chưa lưu vector xuyên suốt | Các đường đăng ký tạo dữ liệu khác nhau | Dùng chung Repository và bộ xử lý kết quả đăng ký |
| Khóa chỉ bao quanh một lần kiểm tra | Hai yêu cầu cùng kiểm tra rồi cùng lưu vẫn có thể trùng | Kiểm tra và lưu được tuần tự hóa trong một tiến trình |
| Khóa chính chỉ có `entity_id` | Admin và sinh viên trùng mã có thể ghi đè | Sinh viên ở bảng `students`; bảng khuôn mặt admin có khóa ghép ID/phân hệ |
| Xóa admin không dọn vector; xóa sinh viên dọn bằng thread riêng | Vector mồ côi và khoảng trễ đồng bộ | Xóa vector admin trong giao dịch; vector sinh viên tự mất cùng hàng |
| Test duplicate dùng một hàm mô phỏng riêng | Test có thể PASS khi Repository thực tế sai | Unit test gọi production matcher; instrumentation test gọi Room/Repository thực |
| `onUpgrade()` cũ DROP toàn bộ bảng | Mất dữ liệu khi tăng version | Migration v20 → v21 có giao dịch và kiểm tra FK; lỗi thì rollback |
| Descriptor model, bitmap resize và executor chưa được quản lý đầy đủ | Giữ tài nguyên hoặc đóng Interpreter khi còn tác vụ | Đóng stream/channel; tái sử dụng buffer; tuần tự hóa inference/close và cleanup |

## Kiến trúc và tương thích với code cũ

Giữ tên `FaceDatabase` để giảm thay đổi các điểm gọi, nhưng database này hiện mở **`attendance.db`, version 21**. Room quản lý hai bảng:

- `students`: `student_id`, `full_name`, `email`, `phone`, `photo_path`, `checkin_password`, `embedding`.
- `face_embeddings`: vector admin và metadata, khóa ghép `(entity_id, user_type)`.

`embedding` của sinh viên được biểu diễn bằng `float[192]` trong Entity và BLOB float32 little-endian 768 byte khi ghi SQLite. BLOB là cách đóng gói nhị phân, **không phải mã hóa**. Vector null biểu thị chưa đăng ký; vector zero, sai chiều, NaN, Infinity hoặc BLOB hỏng không được dùng để nhận diện.

`DatabaseHelper` vẫn tạo/nâng cấp các bảng nghiệp vụ còn lại. Room được mở sau bước bootstrap này và xác thực schema. Không tạo bản sao bảng Sinh viên ở DB khác. Các màn hình danh sách và truy vấn JOIN cũ tiếp tục nhìn thấy cùng dữ liệu; các luồng lưu đăng ký, cập nhật và nhập CSV sinh viên dùng Repository/Room. Giữ helper xóa theo giao dịch hiện có để bảo toàn hành vi xóa enrollments/history.

```mermaid
flowchart LR
    A[Camera hoặc Gallery] --> B[MobileFaceNet: float 192]
    B --> C[FaceRepository]
    D[Room: students.embedding] --> E[Snapshot vector]
    E --> F[FaceMatcher: best score]
    C --> F
    F --> G{Trùng?}
    G -->|Có| H[Báo lỗi, giữ dữ liệu cũ]
    G -->|Không| I[Giao dịch lưu sinh viên + vector + enrollment]
```

Không đổi mô hình phân quyền, không thêm Server Mode và không triển khai lại SDK Iris đang bị comment trong source.

## Đối chiếu 01.01–01.14

| Mã | Kết quả trong code |
|---|---|
| 01.01–01.02 | Rà source, các điểm ghi/đọc sinh viên, schema SQLite v20, camera/model và tích hợp backup |
| 01.03–01.04 | `StudentSchema`, `StudentEntity`; giữ các cột nghiệp vụ, bổ sung embedding trực tiếp |
| 01.05–01.06 | `FaceEmbeddingConverter`; round-trip và kiểm tra BLOB/vector lỗi |
| 01.07 | `StudentDao`: insert, update, getById, getAll, deleteById, updateEmbedding và truy vấn vector |
| 01.08 | `FaceDatabase`: singleton application context, version 21, xuất schema trong `app/schemas` |
| 01.09 | `StudentRepository` và `FaceRepository`; các luồng ghi sinh viên tập trung, duy trì các truy vấn đọc cũ để hạn chế refactor |
| 01.10 | Migration v20 → v21 giữ sinh viên, admin, môn học, enrollment, history; import vector từ bản CV1 riêng cũ |
| 01.11 | Instrumentation test cho CRUD, schema validation, rollback, import, enrollment, concurrency, admin và backup |
| 01.12 | Camera/Gallery trả vector; lưu cùng sinh viên; kiểm tra lại ở bước commit; không lưu thông tin khuôn mặt khi người dùng hủy form |
| 01.13 | `checkDuplicateFace()` gọi production matcher, không decode JPG hay chạy model cho danh sách ứng viên |
| 01.14 | `getEmbeddings(userType)` cấp snapshot; `FaceMatcher.findBestMatch()` có thể dùng cho matching/benchmark |

## Quy ước interface cho CV02 và CV03

| API | Quy ước |
|---|---|
| `FaceMatchHelper.getFaceEmbedding(Bitmap)` | Nhận ảnh mặt đã crop; kiểm tra model float32 `[1,112,112,3] → [1,192]`; trả mảng độc lập, hoặc null nếu chưa sẵn sàng/đầu ra lỗi |
| `getLastInferenceNanos()` | Thời gian native inference gần nhất do runtime báo; không bao gồm camera, detection, crop hay truy vấn DB |
| `FaceRepository.checkDuplicateFace(vector, type, excludeId)` | Worker thread; type `students`/`admins`, null để tìm toàn bộ; exclude chỉ áp dụng trong phân hệ được chỉ định |
| `getEmbeddings(type)` | Snapshot BLOB từ DB; không phải cache dùng chung tự đồng bộ. Có thể giữ snapshot trong phiên matching |
| `FaceMatcher.findBestMatch(...)` | Hàm thuần Java; trả best candidate và score kể cả khi dưới ngưỡng; `isDuplicate` chỉ true khi score đạt ngưỡng |
| `saveStudent(...)` / `updateAdmin(...)` | Worker thread; kiểm tra lại khuôn mặt trước commit; exception là lỗi lưu/validation, không phải kết quả “không trùng” |
| `StudentDao.updateEmbedding(...)` | Nhận **byte[] BLOB**, không nhận float[] ở tham số `@Query`; Room có thể mở rộng array thành nhiều SQL bind parameters |

Ngưỡng 0.75 được giữ làm giá trị mặc định tương thích; cần hiệu chỉnh trên dữ liệu thật ở CV03. Không coi đây là ngưỡng phù hợp cho mọi model/bộ dữ liệu.

## Migration, ảnh và backup

1. Hỗ trợ schema SQLite **v20 → v21**. Sao chép sinh viên sang bảng có khóa chính NOT NULL theo Room, thêm embedding, rồi kiểm tra khóa ngoại trong giao dịch. Bất kỳ lỗi nào làm rollback; không reset DB.
2. Các DB trước v20 chưa có lịch sử schema đủ để viết migration đã kiểm chứng; code chủ động báo lỗi và giữ nguyên DB thay vì xóa dữ liệu.
3. Nếu có `face_biometrics.db` từ CV1 cũ, import vector hợp lệ cho chủ thể còn tồn tại, đánh dấu import trong DB chính và giữ file nguồn. Không tái tạo chủ thể đã bị xóa.
4. Với dữ liệu cũ chưa có vector nhưng còn ảnh mặt, chỉ trích xuất khi bổ sung vector còn thiếu. Matching thông thường không đọc JPG. Mất ảnh vẫn dùng được vector đã lưu; nếu cả ảnh lẫn vector không có thì phải đăng ký lại khuôn mặt.
5. Ảnh mới được ghi tạm và chuẩn bị thành file mới trước commit. Lỗi/hủy form giữ ảnh cũ. Ảnh cũ chỉ được dọn sau commit nếu không còn bản ghi nào tham chiếu và nằm trong thư mục ảnh riêng của app.
6. Backup chứa DB chính (bao gồm vector) và ảnh cả admin/sinh viên. Kiểm tra DB khôi phục trên bản tạm trước khi thay bản đang dùng; giữ bản rollback đến khi Room xác thực thành công. Không import lại side DB cũ của thiết bị sau restore.
7. Android mới dùng bộ chọn tài liệu hệ thống để xuất/nhập backup và xuất CSV. Bản backup cục bộ trong thư mục riêng app sẽ mất khi gỡ app; cần dùng **Lưu ra thiết bị** để giữ bản xuất ngoài app.

## Phiên bản và Android

- AGP 9.0.1, Gradle 9.1.0; compile/target SDK 36; Java source/target 17.
- minSdk 23: Android 6.0 trở lên. Room 2.8.5 cần API 23; đây là giới hạn hỗ trợ có chủ ý, không còn khai báo API 19 không phù hợp các thư viện AI hiện dùng.
- AppCompat 1.7.1, ML Kit Face Detection 16.1.7, LiteRT Interpreter 1.4.2; giữ API `org.tensorflow.lite.Interpreter` hiện tại.
- Version app: `2.1.0` / `2020127`. Giữ applicationId và cấu hình ký hiện có.
- Thêm xử lý system bars/IME insets cho Android edge-to-edge; Gallery dùng bộ chọn file, không yêu cầu quyền truy cập toàn bộ thư viện ảnh.
- Loại khỏi APK hai sanitizer runtime cũ không được code hiện tại gọi, giữ nguyên file nguồn. Nếu bật lại SDK Iris, cần kiểm tra dependency native và khả năng 16 KB của SDK đó.
- Sửa lỗi tương thích được Lint phát hiện: Base64 trước API 26, `super.onRequestPermissionsResult`, custom deep link `autoVerify`, permission location/camera và AppCompat tint. Đổi đuôi `logout.png` sang `.jpg` đúng định dạng thực; không đổi nội dung ảnh.

Tài liệu chính thức đối chiếu phiên bản: [AGP 9.0.1](https://developer.android.com/build/releases/agp-9-0-0-release-notes), [Room](https://developer.android.com/jetpack/androidx/releases/room), [LiteRT Android](https://developers.google.com/edge/litert/android), [Android 16 KB](https://developer.android.com/guide/practices/page-sizes).

## Kiểm chứng

Lần chạy cuối: **BUILD SUCCESSFUL**. Không tắt kiểm tra Lint và không dùng baseline để che lỗi.

| Kiểm tra | Kết quả |
|---|---|
| Unit test JVM | 30/30 PASS (29 test CV1 và 1 test mẫu có sẵn) |
| Instrumentation test | 18/18 PASS trên emulator Android 17 / API 37 / x86_64 |
| Room/Repository thực | 16 test: CRUD, duplicate, đồng thời, schema/migration, rollback, BLOB, admin, ảnh và backup |
| Model được đóng gói | Test xác nhận input/output, vector hữu hạn đủ 192 chiều, kết quả độc lập và close không recycle bitmap của caller |
| Debug APK | `app/build/outputs/apk/debug/app-debug.apk` build thành công |
| Release APK, có R8 | `app/build/outputs/apk/release/app-release.apk` build thành công; giữ cấu hình ký cũ |
| Android Lint | 0 errors, 569 warnings trên toàn app; chủ yếu text/I18n, accessibility/layout và tài nguyên chưa dùng |
| ELF 64 bit | Cả ML Kit và LiteRT arm64 có các PT_LOAD căn chỉnh 16 KB |
| Native trong ZIP APK | Cả 4 thư viện arm32/arm64 không nén đều có offset dữ liệu căn chỉnh 16 KB |

Instrumentation sử dụng context riêng dưới cache `cv1-instrumentation`, không thao tác vào DB đang dùng của người dùng. Máy ảo kiểm thử riêng được đóng sau khi chạy. Các báo cáo tự sinh nằm trong `app/build/reports/` và XML kết quả trong `app/build/outputs/androidTest-results/`.

Kiểm thử Android đã phát hiện và xác minh bản sửa lỗi bind float[] trong `@Query`; hai đường update/migration/import vector đều được kiểm tra bằng SQLite thực.

Lệnh chạy lại (JDK 17 trở lên, Android SDK 36; cần emulator/thiết bị cho connected test):

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:connectedDebugAndroidTest :app:assembleDebug :app:assembleRelease :app:lintDebug
```

Kiểm tra ELF 64 bit:

```powershell
powershell -ExecutionPolicy Bypass -File scripts/verify-native-alignment.ps1 -Apk app/build/outputs/apk/release/app-release.apk
```

## Phần cần tiếp tục ở CV02/CV03

- Đo inference trên điện thoại ARM thật: warm-up, số lượt chạy, average/P50/P95 và cấu hình CPU/delegate. Không dùng tốc độ unit test hoặc emulator để kết luận đạt `<50 ms/khuôn mặt`.
- Chạy Android Profiler với 50–100 vòng vào/ra camera, chọn ảnh, hủy/lưu, xoay màn hình; kiểm tra Java heap, native heap và tài nguyên camera. Các lỗi tài nguyên nhìn thấy trong CV1 đã được sửa, nhưng chưa thể tuyên bố loại bỏ mọi memory leak chỉ từ static analysis.
- Benchmark riêng thời gian query Room, giải mã BLOB/nạp RAM, cosine matching và tổng thời gian ở 10/50/100/500/1000 sinh viên. Không khẳng định cứng `<5 ms` khi chưa đo trên thiết bị đích.
- Kiểm tra thực tế trên Android 6/8/10/13/15/16, máy yếu, camera trước/sau và thiết bị 16 KB; kiểm tra lại alignment nếu thay dependency native.
- Source cũ có khóa SMTP cố định và cấu hình release dùng keystore debug. Đây là vấn đề có thật ngoài CV1: cần thay/thu hồi khóa và chuẩn bị cấu hình phát hành trước khi phân phối công khai. Không ghi lại giá trị khóa trong báo cáo này.

Nguồn phạm vi: `Cv1.pdf` (danh sách file của bản triển khai), `Ke_hoach_cong_viec_Nhom_2_Android_App_tong_hop.pdf` (CV01 01.01–01.14 và tiêu chí nghiệm thu), `role_SUPER_ban_de_hieu.pdf` (tham khảo luồng nghiệp vụ; chính tài liệu này ghi chưa kiểm tra trực tiếp source).
