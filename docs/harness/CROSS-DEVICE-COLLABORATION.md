# Công cụ liên thiết bị — 10/12/2026

Trạng thái: **READY_FOR_USER_DEVICE_TEST**. Android Java/XML và backend Flask local đã có mã. Android134 kiểm thử liên quan/13 bộ JVM/Robolectric đạt, không lỗi hoặc bỏ qua; build/lint chạy riêng thành công,0 lỗi/696 cảnh báo. Backend75 kiểm thử SQLite/mock/DDL/spec đạt. Đối chiếu603 tệp Android,49 tệp backend và4 tệp iOS không đổi. Xem `artifacts/phase1/collaboration-20261210-summary.json`. Lượt kiểm thử finish hoàn thành trước khi dừng tiến trình lint thiếu heap; exit1 của lượt đó vẫn được giữ, không coi toàn lượt đạt. Lượt build/lint riêng exit0 xác nhận cùng mã nguồn.

Chưa triển khai server, chưa chạy migration thật, chưa thử hai điện thoại hoặc model/phần cứng/PostgreSQL đồng thời. Không thay đổi SDK/model/ngưỡng nhận diện. Nhánh `upgrade/iriaegis26t-main-sync-20261206`, chưa commit/push mới. APK `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `eccf713c37d3b2aa7075a5689ab8a7591dc62cc020fc9610ee4979c9a206640c`.

## Hợp nhất hồ sơ

Đối tượng hiện được hỗ trợ theo phiên bản: hồ sơ sinh viên (họ tên, email liên hệ, số điện thoại). Không phải công cụ hợp nhất mọi bảng/mật khẩu/sinh trắc học.

Android lưu sequence server và bản gốc các trường hồ sơ riêng. Mỗi dòng outbox mới chụp cố định phiên bản gốc qua trigger; một lần pull sau không thay đổi bản gốc đang chờ. Dòng cũ chưa có phiên bản dùng -1 và yêu cầu xem lại, không đoán phiên bản. Một dòng INSERT mới chưa có bản server dùng0.

Trước push có expected_seq, Android gọi GET `/api/v1/sync/revision-capabilities` và yêu cầu `IRIAEGIS_SYNC_REVISION_V1` được bật. Backend chỉ bật khi các bảng collaboration đã tồn tại. Server cũ/chưa migration: dừng trước push, giữ outbox. Backend mới khóa và kiểm tra phiên bản Student trước toàn bộ lô; xung đột không xác nhận bất kỳ dòng nào. Client cũ không gửi expected_seq vẫn dùng hợp đồng timestamp cũ: cần cập nhật cả hai điện thoại để có bảo vệ này.

Trong môn online → Công cụ liên thiết bị → Hợp nhất hồ sơ: chọn sinh viên, so sánh Gốc/Trên máy/Server. Trường chỉ server đổi được gợi ý lấy server; trường trên máy đổi giữ local; cả hai đổi cùng trường cần giảng viên xem và chọn giá trị cuối. PUT revision gửi expected_seq và UUID sự kiện; server từ chối nếu có lần sửa mới. Không có thao tác ghi đè bỏ qua phiên bản.

Sau biên nhận, Android kiểm tra outbox không bị sửa trong lúc chờ rồi cập nhật trường hồ sơ và điều kiện phiên bản trong giao dịch. Những dòng đã chứng minh chỉ sửa hồ sơ được giữ ID và chuyển thành patch chỉ gồm họ tên/email/phone + mã sinh viên. Ảnh hoặc vector cũ trong cache không bị tải lên kèm patch. Trigger theo dõi thay đổi ảnh/mẫu/mật khẩu; nếu còn các thay đổi này, tạo mới/xóa, payload media hoặc hàng đợi cũ chưa có dấu theo dõi, form hợp nhất từ chối và giữ dữ liệu cho quy trình quản trị tương ứng. Không dùng việc duyệt hồ sơ để tự duyệt thay đổi sinh trắc học.

## Nhóm/Kiosk Local → buổi online

Lượt nhóm/Kiosk **ghi sau nâng cấp** có UUID nguồn, sinh viên, môn, tài khoản giảng viên, loại nguồn và thời gian chụp. Nguồn và điểm danh Local được ghi cùng giao dịch; lỗi nguồn rollback cả điểm danh. Điểm danh thủ công và lịch sử cũ không được gán nguồn Face giả.

Sau khi đăng nhập server bằng chính email giảng viên và có các mã môn/sinh viên tương ứng, mở môn/buổi online → Công cụ liên thiết bị → Liên kết. Chọn rõ một buổi đang mở và các lượt nguồn; xem giờ UTC và xác nhận. App không tự tìm buổi bằng ngày (một ngày có thể nhiều buổi). Nguồn khác hệ thống/mã định danh cần đối chiếu trước, không suy diễn bằng tên.

Có thể chọn **Tự liên kết các lượt nhóm/Kiosk tiếp theo** trước khi chuyển sang Local. App lưu rõ buổi, server, tài khoản và phiên bản đã chọn; mỗi lượt mới cùng giảng viên, môn và cửa sổ thời gian tự tạo một mục hàng đợi. Hết cửa sổ hoặc dừng liên kết thì lượt Local mới vẫn được lưu nhưng không bị gán sang buổi khác. Quay lại đúng tài khoản server: chu kỳ đồng bộ bình thường sẽ đánh thức worker riêng, kể cả khi hàng đợi hồ sơ đang có lỗi. Không dùng token server để gửi khi người dùng còn ở chế độ Local.

Liên kết đóng băng server/tài khoản/phạm vi/buổi/phiên bản và nội dung. WorkManager đợi mạng rồi gửi, giữ nguyên UUID/nội dung khi thử lại. Backend chưa hỗ trợ thì giữ PENDING để retry, không gửi vào endpoint cũ. Server kiểm tra chính giảng viên giám sát, quyền hiện tại, enrollment và roster chốt lần mở đầu, buổi OPEN/version, thời gian chụp thuộc cửa sổ tự động và sau khi buổi được mở. Không ghi đè kết quả đã có. Lô chọn thủ công1–50 là một giao dịch; một người sai thì toàn lô không ghi. Tự liên kết ghi một mục cho mỗi nguồn, có thể có kết quả gửi khác nhau giữa các mục.

Kết quả lưu FACE dựa trên xác nhận của ứng dụng giảng viên được tin cậy, tương tự luồng FACE giảng viên hiện có; server không nhận ảnh/mẫu để tái xác minh sinh trắc học cho luồng nhập này. Có audit `LOCAL_FACE_IMPORT` và nguồn riêng. Đây không phải server chứng minh liveness/Iris.

Hàng đợi tách PENDING/SYNCED/REVIEW. Chỉ biên nhận đúng sự kiện/buổi/toàn bộ nguồn mới chuyển SYNCED. Lỗi409/403/404/422 cần xem lại; có thể gỡ liên kết bị từ chối và chọn lại, vẫn giữ bản ghi liên kết cũ. Server luôn chặn nguồn đã dùng ở buổi khác. Lỗi mạng giữ nguyên để retry; không hiển thị thành công offline. Giới hạn Local cũ một lượt/môn/ngày vẫn tồn tại.

## Ngoại lệ giữa hai điện thoại

Sinh viên → Tạo yêu cầu ngoại lệ → chọn buổi đang mở trong danh sách của chính mình → chọn điểm danh/cập nhật mặt → chụp ảnh và lý do10–1000 ký tự → gửi. Request UUID cố định cho cùng nội dung; retry không tạo thêm yêu cầu. Backend lấy danh tính từ token, kiểm tra enrollment/roster, giới hạn3 yêu cầu chưa duyệt/tài khoản/buổi. Ảnh JPEG/PNG32–1024px, tối đa256KiB, được giải mã và mã hóa lại để bỏ metadata; chỉ giảng viên hiện có quyền mới xem được ảnh qua endpoint có audit/no-store.

Giảng viên → môn/buổi online → Công cụ liên thiết bị → Duyệt yêu cầu. Xem ảnh/lý do, tải kết quả buổi mới nhất, chọn trạng thái hoặc từ chối và nhập ghi chú. Duyệt điểm danh dùng phương thức MANUAL, kiểm tra phiên bản buổi/kết quả, ghi kết quả + lịch sử + quyết định + audit trong một giao dịch. Không tuyên bố ảnh minh chứng đạt liveness. Duyệt cập nhật mặt chỉ mở lối vào quy trình chỉnh sửa có bảo vệ; không tự thay embedding. Sinh viên bấm Yêu cầu của tôi để đọc quyết định; chưa có push notification.

Ảnh/lý do được lưu trong DB nghiệp vụ riêng, không ghi vào log/audit payload/outbox. Màn hình FLAG_SECURE; ảnh tạm trong RAM. Triển khai thật cần HTTPS, quyền truy cập DB/backup và chính sách lưu/xóa minh chứng của đơn vị. Không tự áp dụng chính sách xóa dữ liệu ngoài phạm vi đã duyệt.

## API bổ sung

| Phương thức | Đường dẫn dưới /api/v1 | Vai trò |
|---|---|---|
| GET | /sync/revision-capabilities | Staff |
| GET/PUT | /subjects/{subject}/students/{student}/revision | Staff phụ trách |
| POST | /subjects/{subject}/sessions/{session}/local-imports | Staff giám sát nguồn |
| GET/POST | /student/me/exceptions | Student của chính mình |
| GET | /subjects/{subject}/exceptions?offset=0 | Staff phụ trách |
| GET | /subjects/{subject}/exceptions/{request}/evidence | Staff phụ trách, audit |
| POST | /subjects/{subject}/exceptions/{request}/decision | Staff phụ trách |

Migration additive `20261210_collaboration`, sau `20261210_student_context_qr`, chưa áp dụng vào DB thật. PostgreSQL tạo trigger chống UPDATE/DELETE lịch sử. SQLite/mock không xác nhận khóa đồng thời/trigger PostgreSQL.

## Iris thật

Kiểm kê workspace: module `:iris` và `:iricapture+` bị tắt trong settings.gradle; import/capture/license vendor trong MainActivity bị comment. Không tìm thấy vendor SDK aar/jar hoặc native Iris .so. Gradle wrapper jar không phải SDK. Không được bỏ comment là coi như tích hợp thành công.

Cần SDK/API/version/ABI có bản quyền, thiết bị và tài liệu vendor đúng bộ. Sau khi có mới nối enrollment/matching/quality/license/USB, lưu template riêng và test phần cứng. Không sinh template giả, không dùng Face512 thay Iris, không đổi has_iris qua sync để giả trạng thái. Iris thật hiện BLOCKED; mô phỏng/JVM không xác nhận tính năng này.
