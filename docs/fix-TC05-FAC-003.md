# Fix TC05-FAC-003 - Chặn điểm danh khi chưa có khuôn mặt tham chiếu

## 1. Thông tin chung

- **Mã lỗi:** TC05-FAC-003
- **Module:** `:app`
- **Application ID:** `com.iritech.android.irissample`
- **Trạng thái:** Đã sửa, chờ xác minh thủ công trên thiết bị
- **Phạm vi:** Chỉ module Android `:app`; không thay đổi database schema, backend hoặc module `android/app`
- **Database liên quan:** `attendance.db`
  - Bảng `students`: `photo_path`, `embedding`
  - Bảng `checkin_history`

## 2. Mô tả lỗi

**Kỳ vọng:** Sinh viên phải có khuôn mặt tham chiếu được đăng ký trước thì mới được điểm danh. Ảnh chụp trong lúc điểm danh không được dùng để tạo hoặc cập nhật hồ sơ khuôn mặt.

**Thực tế trước khi sửa:** Sinh viên chưa có ảnh/embedding vẫn có thể mở camera điểm danh, chụp ảnh, lưu ảnh/embedding vào hồ sơ rồi ghi điểm danh thành công. Cơ chế này cũng có thể ghi đè ảnh/embedding tham chiếu nếu có ảnh mới được trả về.

**Ảnh hưởng:** Luồng điểm danh bị dùng như luồng đăng ký khuôn mặt. Người dùng có thể tự tạo tham chiếu khuôn mặt ngay trong lúc điểm danh, làm mất ý nghĩa của việc xác thực danh tính.

## 3. Nguyên nhân gốc

Luồng cũ dùng chung cơ chế đăng ký khuôn mặt với luồng điểm danh:

```text
Điểm danh
  -> mở FaceCaptureActivity (không truyền MODE_CHECKIN)
  -> chụp ảnh/vector
  -> FaceRegistrationSaver ghi ảnh + embedding vào hồ sơ sinh viên
  -> mới ghi checkin_history
```

Các nguyên nhân cụ thể:

1. `StudentListActivity` và `StudentManagementActivity` mở `FaceCaptureActivity` mà không truyền `EXTRA_MODE`. Camera rơi vào chế độ mặc định/chụp ảnh thay vì chế độ xác thực.
2. Khi nhận kết quả, `StudentListActivity` và `StudentManagementActivity` gọi `FaceRegistrationSaver.saveStudent(...)`. Lớp này lưu ảnh và embedding vào bảng `students` trước khi gọi `markAttendance`.
3. `FaceCaptureActivity` chỉ kiểm tra quyền `ATTENDANCE` cho caller điểm danh, chưa bắt buộc `MODE_CHECKIN`. Vì vậy caller vẫn có thể mở camera ở chế độ chụp/đăng ký.
4. Không có lớp kiểm tra tập trung nào xác nhận sinh viên đã có khuôn mặt tham chiếu trước khi bắt đầu quy trình điểm danh.

## 4. Cách sửa

Tách rõ hai trách nhiệm:

- **Điểm danh:** Chỉ xác thực với khuôn mặt đã có sẵn.
- **Đăng ký khuôn mặt:** Chỉ thực hiện ở màn hình sửa sinh viên (`AddStudentActivity`) với `MODE_REGISTER`.

Luồng mới:

```text
Điểm danh
  -> FaceReferenceGuard kiểm tra hồ sơ có khuôn mặt tham chiếu
  -> thiếu: hiện dialog, dừng
  -> có: nhập mật khẩu
  -> FaceCaptureActivity(MODE_CHECKIN, FOLDER_STUDENTS)
  -> tự động quét, không có nút chụp
  -> chỉ ghi checkin khi matched && không có ảnh mới
```

Chính sách được chặn ở ba lớp:

1. **UI:** Kiểm tra trước khi hiện dialog mật khẩu.
2. **Luồng nội bộ:** Kiểm tra lại trong `startFaceCaptureFlow()` trước khi mở camera.
3. **Camera:** `FaceCaptureActivity` chỉ cho caller điểm danh chạy với `MODE_CHECKIN`.

## 5. Thay đổi theo file

| File | Loại | Thay đổi chính |
|---|---|---|
| `app/src/main/java/com/iritech/irissample/FaceReferenceGuard.java` | Thêm mới | Kiểm tra khuôn mặt tham chiếu và hiện dialog chặn |
| `app/src/main/java/com/iritech/irissample/StudentListActivity.java` | Sửa | Chặn trước mật khẩu, chặn lại trước khi mở camera, ép `MODE_CHECKIN`, bỏ lưu ảnh khi điểm danh |
| `app/src/main/java/com/iritech/irissample/StudentManagementActivity.java` | Sửa | Áp dụng cùng chính sách cho luồng điểm danh nhập mã sinh viên + mật khẩu |
| `app/src/main/java/com/iritech/irissample/FaceCaptureActivity.java` | Sửa | Bắt buộc `MODE_CHECKIN` cho caller điểm danh; thoát an toàn khi thiếu vector |
| `app/src/main/java/com/iritech/irissample/FaceRegistrationSaver.java` | Xoá | Loại bỏ cơ chế đăng ký khuôn mặt trong lúc điểm danh |
| `app/src/test/java/com/iritech/irissample/FaceReferenceGuardRobolectricTest.java` | Thêm mới | Test các trường hợp có/không có tham chiếu và dữ liệu legacy |
| `app/src/test/java/com/iritech/irissample/AttendanceReferenceRobolectricTest.java` | Thêm mới | Test hành vi nút Điểm danh với sinh viên có/không có tham chiếu |

### 5.1. `FaceReferenceGuard.java` - thêm mới

- Kiểm tra `students.embedding` có vector hợp lệ.
- Nếu embedding không hợp lệ, kiểm tra ảnh tham chiếu legacy:
  - `photo_path`
  - `students/avatar_<student_id>.jpg`
  - `students/face_<student_id>.jpg`
- Trả `false` nếu không có sinh viên, không có ảnh và không có embedding hợp lệ.
- Hiện dialog **"Chưa đăng ký khuôn mặt"** với hướng dẫn đăng ký ở màn hình sửa sinh viên.
- Kiểm tra `activity.isFinishing()` trước khi hiện dialog để tránh crash.

**Lý do:** Gom logic vào một nơi để hai màn điểm danh dùng cùng tiêu chí, dễ test và tránh mỗi nơi kiểm tra một kiểu. Việc chấp nhận ảnh legacy giúp không làm hỏng dữ liệu sinh viên cũ chưa có embedding.

### 5.2. `StudentListActivity.java` - sửa

- Thêm `FaceReferenceGuard.hasReferenceFace(...)` trước khi gọi `showPasswordDialog()`.
- Thêm guard lần nữa trong `startFaceCaptureFlow()`.
- Truyền `FaceCaptureActivity.EXTRA_MODE = MODE_CHECKIN`.
- Truyền `FaceCaptureActivity.EXTRA_FOLDER = FOLDER_STUDENTS`.
- Bỏ lời gọi `FaceRegistrationSaver.saveStudent(...)`.
- Chỉ gọi `markAttendance()` khi `isFaceMatched && photoPath == null`.

**Lý do:**

- Kiểm tra trước mật khẩu để không hỏi mật khẩu cho một thao tác chắc chắn không thể thành công.
- Kiểm tra lại trong `startFaceCaptureFlow()` để tránh caller nội bộ hoặc thay đổi trong tương lai bỏ qua nút Điểm danh.
- `MODE_CHECKIN` buộc camera chạy chế độ xác thực, không phải chế độ chụp/đăng ký.
- `photoPath == null` đảm bảo camera không trả về ảnh mới. Nếu có ảnh mới, coi như có dấu hiệu đăng ký/chụp ảnh và từ chối ghi điểm danh.

### 5.3. `StudentManagementActivity.java` - sửa

- Thêm guard sau bước kiểm tra sinh viên có thuộc môn học không.
- Truyền `MODE_CHECKIN` và `FOLDER_STUDENTS` khi mở camera.
- Bỏ wrapper `FaceRegistrationSaver`.
- Chỉ ghi `checkin_history` khi `matched && photoPath == null`.

**Lý do:** Đây là luồng điểm danh thứ hai. Nếu chỉ sửa `StudentListActivity`, luồng này vẫn có thể bị dùng để đăng ký khuôn mặt trong lúc điểm danh. Đặt guard sau bước kiểm tra enrollment để sinh viên không thuộc môn vẫn nhận đúng thông báo.

### 5.4. `FaceCaptureActivity.java` - sửa

- Với caller `StudentListActivity` hoặc `StudentManagementActivity`, chỉ cho phép khi:
  - `MODE_CHECKIN.equals(mode)`
  - Có quyền `ATTENDANCE`
  - Có quyền sửa sinh viên
- Khi khởi tạo khuôn mặt lỗi trong chế độ check-in:
  - Hiện Toast lỗi
  - Trả `RESULT_CANCELED`
  - Gọi `finish()`

**Lý do:** Đây là chốt chặn cuối cùng. Dù caller quên truyền mode hoặc cố tình truyền mode khác, camera sẽ tự đóng. Việc thoát khi lỗi giúp không để màn hình camera bị treo; màn cha nhận trạng thái huỷ và không ghi điểm danh.

### 5.5. `FaceRegistrationSaver.java` - xoá

File này trước đây lưu ảnh/vector mới vào hồ sơ sinh viên trong lúc điểm danh:

- Lấy `RESULT_PHOTO_PATH` và `RESULT_FACE_EMBEDDING` từ kết quả camera.
- Ghi `student.photoPath` và `student.embedding`.
- Gọi `onSaved` để luồng điểm danh tiếp tục.

Sau khi cả hai luồng điểm danh bỏ lời gọi, file trở thành dead code và là rủi ro bị dùng lại ngoài ý muốn. Xoá file giúp thực thi invariant: **điểm danh không đăng ký khuôn mặt**.

Đăng ký khuôn mặt hợp lệ vẫn hoạt động qua `AddStudentActivity` với `FaceCaptureActivity.MODE_REGISTER`.

Không còn tham chiếu `FaceRegistrationSaver` trong `app/src`.

### 5.6. Test thêm mới

**`FaceReferenceGuardRobolectricTest.java`**

Kiểm tra 4 trường hợp:

1. Sinh viên không có ảnh và embedding -> không có tham chiếu.
2. Embedding hợp lệ -> có tham chiếu.
3. Embedding hỏng và không có ảnh -> bị từ chối.
4. Có file ảnh legacy `avatar_<id>.jpg` -> được chấp nhận.

**`AttendanceReferenceRobolectricTest.java`**

Kiểm tra 2 trường hợp:

1. Sinh viên không có tham chiếu, bấm Điểm danh:
   - Hiện dialog lỗi.
   - Không mở activity camera.
   - Không có bản ghi `checkin_history`.
   - `photo_path` và `embedding` vẫn null.
2. Sinh viên có tham chiếu, bấm Điểm danh:
   - Đi đến bước nhập mật khẩu.

**Lý do:** Biến TC05-FAC-003 thành regression test, tránh bug quay lại khi sửa các luồng khác. Test chạy trên JVM/Robolectric nên không cần camera thật; phần khớp khuôn mặt được kiểm tra thủ công trên thiết bị.

## 6. Những phần không thay đổi

- Không đổi database schema.
- Không cần migration dữ liệu.
- Không sửa backend.
- Không sửa module `android/app`.
- Không thay đổi luồng đăng ký khuôn mặt hợp lệ trong `AddStudentActivity`.
- Không thay đổi các chế độ khác của `FaceCaptureActivity`.

## 7. Kiểm chứng tự động

Đã chạy:

```powershell
.\gradlew.bat test --console=plain
.\gradlew.bat assembleDebug --console=plain
.\gradlew.bat lintDebug --console=plain
```

Kết quả:

- 6 test Robolectric pass:
  - 4 test `FaceReferenceGuardRobolectricTest`
  - 2 test `AttendanceReferenceRobolectricTest`
- `assembleDebug`: BUILD SUCCESSFUL
- `lintDebug`: BUILD SUCCESSFUL
- APK: `app/build/outputs/apk/debug/app-debug.apk`

## 8. Checklist test thủ công

### 8.1. Chuẩn bị

- [ ] Cài APK debug mới nhất:
  ```powershell
  adb install -r "app\build\outputs\apk\debug\app-debug.apk"
  ```
  Hoặc chạy trực tiếp từ Android Studio.
- [ ] Không clear data để giữ tài khoản Super Admin hiện có.
- [ ] Đăng nhập Super Admin.
- [ ] Cấp quyền Camera.
- [ ] Nếu test khớp khuôn mặt, ưu tiên dùng máy thật.

### 8.2. Tạo dữ liệu test

- [ ] Vào **Môn học** > nút **+**.
- [ ] Tạo môn:
  - Mã môn: `QA_FACE_01`
  - Tên môn: `Kiểm thử TC05-FAC-003`
  - Khung giờ: `Thứ 2 - 00:00 đến 23:59`
- [ ] Vào **Xem SV** > **Thêm mới**.
- [ ] Tạo sinh viên:
  - Mã sinh viên: `QA_NOFACE_01`
  - Họ tên: `Nguyễn Test Không Mặt`
  - Mật khẩu điểm danh: `123456`
  - Không chọn ảnh đại diện.
- [ ] Xác nhận row sinh viên chỉ có avatar chữ cái; màn sửa vẫn hiện **"Nhập để chụp hoặc chọn ảnh đại diện"**.

### 8.3. Kịch bản A - chặn điểm danh khi chưa có khuôn mặt

- [ ] Chọn row `QA_NOFACE_01`.
- [ ] Bấm **Điểm danh**.
- [ ] Kỳ vọng:
  - [ ] Hiện dialog **"Chưa đăng ký khuôn mặt"**.
  - [ ] Không hiện dialog **"Nhập mật khẩu"**.
  - [ ] Không mở camera.
  - [ ] Bấm **Đã hiểu** quay lại danh sách.
- [ ] Bật/tắt lại **Lọc theo điểm danh**: sinh viên vẫn còn trong danh sách.
- [ ] Mở lại bút chì: ảnh đại diện vẫn trống.

### 8.4. Kịch bản B - đăng ký khuôn mặt riêng

- [ ] Mở bút chì của `QA_NOFACE_01`.
- [ ] Chạm ô ảnh đại diện.
- [ ] Chọn **Chụp ảnh bằng Camera** hoặc **Chọn ảnh từ thiết bị**.
- [ ] Dùng ảnh chân dung rõ, đủ sáng, chỉ có một khuôn mặt.
- [ ] Bấm **Cập nhật thông tin**.
- [ ] Kỳ vọng:
  - [ ] Toast **"Cập nhật thành công"**.
  - [ ] Ảnh hiện trên row sinh viên.
  - [ ] Nếu báo **"Khuôn mặt đã tồn tại"**, dùng người/ảnh khác hoặc xoá sinh viên test cũ.

### 8.5. Kịch bản C - điểm danh sau khi đã có khuôn mặt

- [ ] Chọn `QA_NOFACE_01`.
- [ ] Bấm **Điểm danh**.
- [ ] Nhập mật khẩu `123456` > **Xác nhận**.
- [ ] Kỳ vọng camera mở ở chế độ tự động:
  - [ ] Status **"Đang tự động quét khuôn mặt..."**.
  - [ ] Không có nút chụp và nút huỷ.
  - [ ] Có 10 giây để đưa khuôn mặt vào khung.
- [ ] Trường hợp khớp:
  - [ ] Hiện **"Xác thực thành công!"**.
  - [ ] Hiện dialog **"Điểm danh thành công!"**.
  - [ ] Bật/tắt lại **Lọc theo điểm danh**: sinh viên biến mất khỏi danh sách.
- [ ] Trường hợp không khớp hoặc hết 10 giây:
  - [ ] Hiện thông báo thất bại hoặc hết thời gian.
  - [ ] Không có dialog điểm danh thành công.
  - [ ] Bật/tắt lại **Lọc theo điểm danh**: sinh viên vẫn còn trong danh sách.
- [ ] Mở lại bút chì: ảnh tham chiếu vẫn là ảnh đã đăng ký, không bị thay bằng ảnh lúc điểm danh.

### 8.6. Kiểm tra database (tuỳ chọn)

Dùng Android Studio > **App Inspection** > **Database Inspector** > chọn process `com.iritech.android.irissample` > database `attendance.db`.

```sql
SELECT student_id, photo_path, length(embedding)
FROM students
WHERE student_id = 'QA_NOFACE_01';

SELECT student_id, subject_id, checkin_date, checkin_time
FROM checkin_history
WHERE student_id = 'QA_NOFACE_01';
```

Kỳ vọng:

- Trước đăng ký: `photo_path = NULL`, `embedding = NULL`, không có row checkin.
- Sau khi bị chặn: vẫn NULL và không có row checkin.
- Sau đăng ký: `photo_path` khác NULL, `embedding` khác NULL.
- Sau điểm danh thành công: có row checkin mới, ảnh/embedding không đổi.

## 9. Ghi chú

- `FaceReferenceGuard` chấp nhận ảnh legacy dựa trên file đọc được; `FaceCaptureActivity` vẫn kiểm tra vector thực tế khi check-in. Nếu vector không hợp lệ, camera trả `RESULT_CANCELED` và không ghi điểm danh.
- `StudentManagementActivity` hiện không có màn hình nào mở tới trong UI, nhưng vẫn được sửa để giữ chính sách nhất quán nếu luồng này được kích hoạt lại.
- Các thay đổi hiện chưa commit. Tracked diff tại thời điểm tạo tài liệu: 32 dòng thêm, 60 dòng xoá, chưa tính 3 file mới chưa được track.
