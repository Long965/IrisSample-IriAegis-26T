# TV2 — MBF512 Face Recognition

Ngày thực hiện: 2026-12-06 (Asia/Saigon).

## Trạng thái source và đối chiếu

- Nhánh `main`, HEAD `cf5e958` (`tích hợp MBF 512D`). Trước khi sửa không có thay đổi local được Git liệt kê; Git cảnh báo không đọc được `backend/server/.pytest_cache/`. Không checkout/reset/merge/commit/push.
- Source tham khảo: `D:\IrisSample-Android-Team3`, đúng project root. Chỉ đọc, không sửa.
- Nhóm 2 đã có `face/Mbf512EmbeddingHelper.java`, `FaceAlignmentHelper.java`, `FaceModelIdentity.java`, model ONNX và phần Server Mode; chưa có ba class matching MBF512.
- Trong `app/src/main/java/com/iritech/irissample/database/face/`, nội dung `FaceEmbeddingConverter`, `FaceSimilarityCalculator`, `FaceMatcher`, `FaceEmbeddingEntity`, `DuplicateCheckResult` giống source Nhóm 3 sau khi chuẩn hóa xuống dòng và khoảng trắng cuối file. Không copy đè các class này.
- `FaceRepository` Nhóm 3 có thêm `getMbf512Embedding`, `getStudentMbf512Embeddings`, `checkDuplicateFaceMbf512` và thay đổi luồng lưu sinh viên. Không lấy các thay đổi này vì phụ thuộc lưu trữ và hành vi ngoài TV2.
- `database/StudentEntity.java` Nhóm 2 chỉ có `embedding` 192D (dòng 18), chưa có `embeddingMbf512`. Nhóm 3 có cột `embedding_mbf_512` và converter ở field; `StudentDao` có `updateMbf512Embedding`/`getMbf512Embedding`, `StudentRepository.saveInternal` bảo toàn hai embedding. Đây là phần TV3, không copy schema/migration/repository.

## File mới và vấn đề đã sửa

Các đường dẫn production dưới `app/src/main/java/com/iritech/irissample/database/face/`:

| File / vị trí | Vai trò |
| --- | --- |
| `Mbf512EmbeddingConverter.java:12`, `fromMbf512` | Serialize float[512] thành đúng 2048 byte Little Endian |
| `Mbf512EmbeddingConverter.java:19`, `toMbf512` | Deserialize và kiểm tra lại cùng quy tắc validation |
| `Mbf512SimilarityCalculator.java:11`, `isValidEmbedding` | Validation dùng chung, nhân và cộng bằng double |
| `Mbf512SimilarityCalculator.java:22`, `calculateCosineSimilarity` | Cosine an toàn, kết quả hữu hạn trong [-1, 1] |
| `Mbf512SimilarityCalculator.java:38`, `isMatch` | Điều kiện nhận diện score >= 0.40, input lỗi luôn false |
| `Mbf512Candidate.java:12` | Candidate độc lập database, sao chép embedding khi nhận/trả |
| `Mbf512FaceMatcher.java:10`, `findBestMatch` | Chọn best candidate MBF512, excludeId, bỏ candidate lỗi |

Thêm `app/src/test/java/com/iritech/irissample/Mbf512RecognitionTest.java` với 16 test JUnit. Không sửa file production hoặc test cũ. Báo cáo này là file bàn giao mới tại root.

Vấn đề ở source tham khảo (cùng thư mục `database/face/` của Nhóm 3):

1. `Mbf512EmbeddingConverter.fromMbf512` và `toMbf512` dùng `normSquared += value * value`: phép nhân float gây overflow/underflow trước khi cộng double. Bản tích hợp chuyển validation sang `Mbf512SimilarityCalculator.isValidEmbedding`, dòng 16, dùng `(double) value * value`.
2. Converter tham khảo dùng `< 1e-12` ở chiều ghi nhưng `> 1e-12` ở chiều đọc; similarity lại chấp nhận mọi norm dương. Bản tích hợp thống nhất **normSquared > 0** cho mọi API. Với 512 giá trị float hữu hạn, double đủ miền biểu diễn cho tổng bình phương, dot product và mẫu số. Vector rất nhỏ không bị từ chối tùy tiện; zero vẫn bị từ chối. Converter không chuẩn hóa hoặc thay đổi giá trị hợp lệ.
3. Matcher tham khảo đọc trực tiếp `StudentEntity.embeddingMbf512` nên chưa thể compile trong Nhóm 2. Thay dependency bằng candidate model theo phương án đã xác nhận; không thêm field giả, reflection hoặc thay đổi database.

## API và contract bàn giao

```java
byte[] Mbf512EmbeddingConverter.fromMbf512(float[] embedding);
float[] Mbf512EmbeddingConverter.toMbf512(byte[] bytes);
boolean Mbf512SimilarityCalculator.isValidEmbedding(float[] embedding);
double Mbf512SimilarityCalculator.calculateCosineSimilarity(float[] a, float[] b);
boolean Mbf512SimilarityCalculator.isMatch(float[] a, float[] b);
new Mbf512Candidate(String studentId, String fullName, float[] embeddingMbf512);
DuplicateCheckResult Mbf512FaceMatcher.findBestMatch(
        float[] query, List<Mbf512Candidate> candidates, String excludeId);
```

- Vector hợp lệ: đúng 512 phần tử float hữu hạn, normSquared > 0. Không padding/truncate/chuyển từ 192D. Converter trả null nếu lỗi, kể cả byte sai chiều dài, zero, NaN hoặc Infinity.
- Similarity input lỗi trả 0; `isMatch` trả false. Không so sánh trực tiếp score giữa các model.
- Matcher query lỗi hoặc list null ném `IllegalArgumentException`. List rỗng hoặc không có vector hợp lệ trả `DuplicateCheckResult.noDuplicate()`.
- Candidate null, thiếu vector, vector sai kích thước hoặc không hợp lệ được bỏ qua. `excludeId` khác null loại mọi candidate có cùng ID. Bằng điểm giữ candidate đầu tiên; danh sách đầu vào nên có thứ tự ổn định.
- Khi có best candidate, kết quả vẫn chứa ID/tên/score dù dưới threshold. **TV4/TV5 phải kiểm tra `isDuplicate()`**, không kiểm tra ID khác null để quyết định thành công.
- `Mbf512Candidate` chỉ dành cho `arcface_mbf_512`; vì float[] không mang model identity, caller/adapter chịu trách nhiệm nguồn gốc. Không dùng embedding ArcFace R50 chỉ vì cùng 512D.
- Converter không có `@TypeConverter`, không đăng ký toàn cục. TV3 có thể gọi API này từ wrapper converter được giới hạn tại đúng field/type lưu trữ MBF512.

## Bảo toàn 192D và tương thích Server

Không sửa `FaceMatcher`, `FaceSimilarityCalculator`, `FaceEmbeddingConverter`, threshold 192D 0.75, định dạng 768 byte, `FaceRepository`, schema hoặc migration. Luồng cũ vẫn dùng vector 192D; matcher mới chỉ nhận candidate MBF512. Không ghi đè embedding cũ, không fallback bằng cùng vector, không xóa database.

TV1: `face/FaceModelIdentity.java` định nghĩa `arcface_mbf_512`, `w600k_mbf.onnx`, dimension 512. `Mbf512EmbeddingHelper.getFaceEmbedding` trả vector đã chuẩn hóa L2. `l2Normalize` tại dòng 325 kiểm tra **norm** < 1e-12 trước chuẩn hóa; đó không phải ngưỡng normSquared của converter cũ. TV2 xử lý đầu ra, không sửa TV1.

Server: `backend/server/app/face_recognition.py:30` (`match_threshold`) bắt buộc cấu hình `FACE_MATCH_THRESHOLD_512`, không có mặc định; `unit_vector` dòng 68 chấp nhận vector hữu hạn khác zero và chuẩn hóa; `FaceModel` hiện dùng TFLite/crop detector riêng, `get_model` dòng 142 lấy `FACE_MODEL_512_PATH`. Dimension 512 không chứng minh cùng model/pipeline với Android ONNX. Test Server đặt 0.75 chỉ là fixture, không phải cấu hình triển khai được xác nhận.

Theo lựa chọn người dùng, threshold **Local 0.40** giữ từ Nhóm 3 và ghi rõ thử nghiệm. Không sửa Server hoặc khẳng định tương thích model/threshold Android–Server. Cần TV1 và nhóm Server xác nhận identity, preprocessing và hiệu chỉnh bằng dữ liệu thực tế trước khi chia sẻ embedding.

## Dependency và hướng dẫn tích hợp tiếp

- **TV3 BLOCKED:** chưa có storage/accessor/truy vấn MBF512 trên Nhóm 2. TV3 cần lưu riêng 2048 byte Little Endian, giữ nguyên 192D, migration không mất dữ liệu và converter cùng validation. Adapter tương lai tạo `new Mbf512Candidate(id, name, mbfVector)` từ accessor thực tế; không đọc `student.embedding` làm vector MBF512. Chưa thêm overload `List<StudentEntity>` vì field chưa tồn tại và generic List không thể overload chỉ bằng kiểu phần tử.
- **TV4:** có thể dùng ngay API thuần Java với query từ TV1 và candidate MBF512 trong bộ nhớ. Khi cập nhật truyền ID hiện tại vào excludeId; dùng null cho tìm toàn bộ. Xử lý `IllegalArgumentException` như input lỗi; chỉ nhận diện khi `isDuplicate()` true. Đăng ký/chống trùng với database cần TV3 và giữ tính nguyên tử của check+save trong repository. Không sửa FaceCaptureActivity/camera/liveness.
- **TV5:** có ID, tên, score và boolean qua result hiện có; score chỉ để diễn giải trong cùng model. Không tự nhận diện qua best ID khi boolean false. Không sửa UI/avatar.
- Sẵn sàng bàn giao API độc lập cho TV4; **chưa nghiệm thu tích hợp Local đầy đủ** khi adapter/lưu trữ TV3 còn thiếu.

## Kiểm thử, build, lint và giới hạn

- Baseline trước sửa: đã gọi `gradlew.bat :app:testDebugUnitTest --stacktrace`; bị chặn trước chạy test vì thiếu JAVA_HOME/PATH. Không tuyên bố có baseline PASS. Sau đó tìm thấy JDK 17 tại `C:\Users\USER\.jdks\jbr-17.0.14`, chỉ đặt JAVA_HOME trong tiến trình kiểm tra, không sửa cấu hình repo.
- Lần chạy sandbox với JDK bị chặn download Gradle (`SocketException: Permission denied`). Chạy lại với quyền môi trường phù hợp để thực hiện bộ kiểm tra yêu cầu.
- Lệnh chính: `$env:JAVA_HOME='C:\Users\USER\.jdks\jbr-17.0.14'; .\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug --stacktrace`. **BUILD SUCCESSFUL**, 4 phút 41 giây, 54 task (39 executed, 15 up-to-date).
- XML kết quả hiện tại tại `app/build/test-results/testDebugUnitTest/`: **67 suite, 371 PASS, 0 FAIL, 0 ERROR, 0 SKIPPED**. Trong đó MBF512 mới: 16 PASS; `FaceEmbeddingConverterTest`: 7 PASS; `FaceSimilarityCalculatorTest`: 14 PASS; `FaceDuplicateDetectionTest`: 9 PASS. Các test database/đồng bộ/bảo mật hiện có nằm trong lần chạy toàn bộ này; không xóa hoặc skip test.
- Trước khi Gradle hoàn tất đã chạy độc lập JUnitCore trên class vừa compile: 46 PASS, 0 FAIL, 0 SKIPPED (16 mới + 30 regression 192D). Đây là tập con, không cộng thêm vào 371.
- `assembleDebug`: PASS, APK tại `app/build/outputs/apk/debug/app-debug.apk`. `lintDebug`: PASS, **0 lỗi, 654 warning** toàn dự án; xem `app/build/reports/lint-results-debug.html` và XML tương ứng. Không có baseline lint trước sửa để phân loại chắc chắn toàn bộ warning. Không sửa ngoài phạm vi để che warning. Gradle có cảnh báo deprecated API, không strip được một số thư viện ONNX, vẫn build thành công.
- `git diff --check`: PASS; `git --no-pager diff --stat` rỗng vì toàn bộ 6 file thêm mới chưa được stage. `git status --short` xác nhận chỉ có 4 class production, 1 file test và báo cáo này là file mới; không có file tracked bị sửa. Không chạy clean bổ sung vì bộ kiểm tra yêu cầu đã thành công.
- Test mới bao phủ float bit round-trip (cả signed zero), byte kỳ vọng độc lập, null/sai chiều dài, NaN/±Infinity/zero, norm hai phía 1e-12, subnormal/MAX_VALUE, cosine hướng và scale, threshold với sai số tính toán, matcher chọn best/tie/exclude/invalid/no-match, defensive copy và regression 192D với sinh viên cũ giả lập. Biên validation thực tế là zero; giá trị 1e-12 không còn tạo hai contract khác nhau.
- Vector test hoàn toàn tổng hợp; chưa xác minh độ chính xác nhận diện bằng khuôn mặt thật, model calibration, camera/liveness, migration MBF512 hoặc GitHub Actions. Không ghi dữ liệu sinh trắc thực tế vào test/log/báo cáo.
