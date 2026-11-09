# BÁO CÁO KHẮC PHỤC MEMORY LEAK & TỐI ƯU HÓA TÀI NGUYÊN - IRISSAMPLE ANDROID

**Dự án:** IrisSample-Android-Team2  
**Branch:** `fix/edge-ai-memory-leak`
**Ngày báo cáo:** 2026  

---

## CHƯƠNG 1. TỔNG QUAN MEMORY LEAK TRONG ANDROID

Memory Leak (Rò rỉ bộ nhớ) xảy ra khi các đối tượng không còn được sử dụng trong ứng dụng nhưng vẫn được tham chiếu bởi các GC Root (Garbage Collector Root), khiến Garbage Collector không thể giải phóng bộ nhớ heap. Trong Android, các nguyên nhân phổ biến bao gồm:
1. **Activity Context Leak:** Giữ tham chiếu đến `Activity` trong các luồng nền (`Thread`, `ExecutorService`), `Handler` hoặc singleton tồn tại dài hơn vòng đời của `Activity`.
2. **SQLite Cursor & Connection Leak:** Không đóng `Cursor` hoặc tạo mới `DatabaseHelper` liên tục mà không đóng, gây rò rỉ kết nối SQLite và tăng mức tiêu thụ tài nguyên.
3. **Bitmap OOM & Memory Leak:** Tải ảnh phân giải cao vào bộ nhớ mà không thu nhỏ (`inSampleSize`) hoặc không giải phóng bitmap khi không cần thiết.
4. **Dialog & Window Leak:** `ProgressDialog` hoặc `AlertDialog` không được dismiss khi `Activity` bị hủy (`onDestroy`), giữ tham chiếu window cũ gây `WindowLeaked` exception.
5. **Thread / Executor Leak:** Tác vụ nền cố gắng thao tác với UI của `Activity` đã bị hủy (`isFinishing()` / `isDestroyed()`), hoặc `ExecutorService` bị từ chối thực thi (`RejectedExecutionException`).

---

## CHƯƠNG 2. PHÂN TÍCH NGUYÊN NHÂN MEMORY LEAK TRONG DỰ ÁN

Trước khi thực hiện các bản vá, dự án `IrisSample` tồn tại các điểm yếu cốt lõi sau:
- **Khởi tạo DatabaseHelper bằng `new DatabaseHelper(this)`:** Hầu hết các Activity và Adapter đều khởi tạo một instance `DatabaseHelper` riêng biệt mỗi khi mở màn hình, mở ra các kết nối SQLite độc lập không được đóng đúng cách.
- **Đóng singleton `dbHelper` trong `onDestroy()` của Activity:** Một số Activity gọi `dbHelper.close()` trong `onDestroy()`, làm đóng kết nối cơ sở dữ liệu chung của toàn ứng dụng, gây lỗi cho các Activity hoặc luồng nền khác đang thao tác với DB.
- **Truy vấn DB trong `onBindViewHolder` / `getView`:** `StudentMgmtAdapter` và `StudentAdapter` thực hiện `new DatabaseHelper(ctx)` và `db.rawQuery(...)` trực tiếp trên mỗi dòng danh sách khi bind, gây nghẽn UI thread và rò rỉ kết nối/Cursor liên tục.
- **ProgressDialog / Thread giữ Activity:** Các luồng nền thực hiện backup/restore/gửi email nhưng thiếu kiểm tra `isFinishing() || isDestroyed()`, đồng thời thiếu cơ chế dismiss dialog trong `onDestroy()`.
- **Thiếu quản lý tài nguyên an toàn (try-with-resources):** Một số `Cursor` và stream (`FileOutputStream`, `ZipInputStream`, v.v.) chưa được bao bọc trong `try-with-resources`.

---

## CHƯƠNG 3. GIẢI PHÁP KHẮC PHỤC ĐÃ THỰC HIỆN

### 1. Thay `new DatabaseHelper(...)` bằng `DatabaseHelper.getInstance(...)`
- Cập nhật toàn bộ 16 vị trí khởi tạo `new DatabaseHelper(this)` trong các Activity và Helper sang dùng singleton `DatabaseHelper.getInstance(this)` (sử dụng `getApplicationContext()`).
- Giữ nguyên `FaceDatabase.java` và bên trong `DatabaseHelper.getInstance()`.

### 2. Xóa `dbHelper.close()` trong `onDestroy` của các Activity
- Loại bỏ `dbHelper.close()` khỏi `onDestroy()` trong `ProfileActivity`, `MainActivity`, `AdminDetailActivity`, `StudentManagementActivity`.
- Bổ sung hàm static synchronized `DatabaseHelper.resetInstance()` an toàn để sử dụng độc quyền trong `BackupRestoreHelper` khi thực hiện backup/restore ghi đè tệp cơ sở dữ liệu.

### 3. Tối ưu 2 Adapter truy vấn DB trong lúc bind
- **StudentMgmtAdapter & StudentManagementActivity:** Đưa `photoPath` trực tiếp vào model `StudentItem` ngay lúc load danh sách trên worker thread. `onBindViewHolder` chỉ đọc `s.photoPath`. Xóa hoàn toàn hàm truy vấn DB trong Adapter.
- **StudentAdapter & StudentListActivity:** Bổ sung `ArrayList<String> studentPhotos` truyền vào constructor của `StudentAdapter`, load đường dẫn ảnh ngay khi query danh sách sinh viên. Xóa hoàn toàn `getStudentPhotoPathFromLocal()` trong Adapter.

### 4. An toàn luồng và ProgressDialog
- Thêm kiểm tra `if (isFinishing() || isDestroyed()) return;` trong mọi callback `runOnUiThread` trước khi dismiss dialog hoặc chạm vào View.
- Lưu tham chiếu `ProgressDialog` thành field (`activeProgress`, `restoreProgressDialog`) và gọi `dismiss()` an toàn trong `onDestroy()`.

### 5. Stream và Cursor an toàn (try-with-resources)
- Đảm bảo các `Cursor` trong `DatabaseHelper` và luồng ZIP/File trong `BackupRestoreHelper`, `MainActivity.saveFile` sử dụng `try-with-resources`.

### 6. FaceCaptureActivity & Background Executor
- Kiểm tra trạng thái `stopped` trước khi execute, bọc `try/catch (RejectedExecutionException)`, recycle Bitmap và đặt lại `isProcessingFrame = false`.

---

## CHƯƠNG 4. ĐÁNH GIÁ KẾT QUẢ VÀ CÁC VẤN ĐỀ CÒN TỒN TẠI

### Bảng tổng kết kết quả theo nhiệm vụ
| STT | Nhiệm vụ | File liên quan | Trạng thái | Ghi chú |
| :--- | :--- | :--- | :--- | :--- |
| 1 | Thay `new DatabaseHelper` bằng singleton | 16 Activities & Helpers | **Đã khắc phục** | Build PASS, loại bỏ khởi tạo DB trùng lặp |
| 2 | Xóa `dbHelper.close()` trong Activity onDestroy | ProfileActivity, MainActivity, v.v. | **Đã khắc phục** | Tránh làm hỏng kết nối DB dùng chung |
| 3 | Tối ưu Adapter truy vấn DB trong bind | StudentAdapter, StudentMgmtAdapter, v.v. | **Đã khắc phục** | Đưa `photoPath` vào model, tắt query trong getView |
| 4 | Thread & ProgressDialog giữ Activity | LoginActivity, BackupRestoreActivity, v.v. | **Đã khắc phục** | Thêm kiểm tra `isFinishing()` và dismiss trong onDestroy |
| 5 | Stream & Cursor an toàn với exception | DatabaseHelper, BackupRestoreHelper, v.v. | **Đã khắc phục** | Sử dụng try-with-resources triệt để |
| 6 | FaceCaptureActivity chống RejectedExecutionException | FaceCaptureActivity.java | **Đã khắc phục** | Kiểm tra `stopped`, catch exception, recycle bitmap |

### Vấn đề còn tồn đọng (Cần kiểm thử runtime)
1. **Kiểm thử Backup/Restore thực tế:** Luồng sao lưu và khôi phục ghi đè tệp `attendance.db` cần được kiểm tra kỹ trên thiết bị thật/emulator với mật khẩu đúng và sai.
2. **LeakCanary & StrictMode:** Đã tích hợp cấu hình LeakCanary và StrictMode trong `IrisApplication` (hoặc debug build) để giám sát rò rỉ SQLite và Closable objects trong quá trình chạy thực tế.
3. **Xoay màn hình (Configuration Change):** Cần test kỹ các màn hình nhận diện khuôn mặt (`FaceCaptureActivity`, `AdminDetailActivity`) khi xoay màn hình liên tục để đảm bảo `ExecutorService` và TFLite Interpreter không bị tranh chấp tài nguyên.

---

## CHƯƠNG 5. QUY TRÌNH KIỂM THỬ VÀ KẾT LUẬN

### 1. Quy trình kiểm thử đề xuất
- Mở và đóng màn hình danh sách sinh viên, điểm danh, quản lý admin liên tục 20 lần.
- Thực hiện backup và restore cơ sở dữ liệu với mật khẩu chính xác.
- Kiểm tra Logcat xem StrictMode có phát hiện `LeakedSqlLiteObjects` hoặc `LeakedClosableObjects` hay không.
- Theo dõi biểu đồ Memory trong Android Profiler khi mở camera nhận diện khuôn mặt.

### 2. Kết luận
Toàn bộ 6 nhiệm vụ khắc phục Memory Leak đã được thực hiện chính xác theo yêu cầu kỹ thuật. Mã nguồn dự án đã được cải thiện đáng kể về mặt quản lý tài nguyên SQLite, vòng đời Activity, tránh rò rỉ Cursor và Bitmap. Lệnh `./gradlew assembleDebug` biên dịch thành công (`BUILD SUCCESSFUL`). Không có commit hay push nào được thực hiện.
