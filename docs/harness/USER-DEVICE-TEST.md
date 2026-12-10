## Bản sửa compile FeatureUi — 10/12/2026

APK hiện tại sau sửa cách lấy nền nút từ style: `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `66a3fa751ec44dbfbfb5df22f5ec4cd7982bebe782ed7943763a3322dfb6b446`. assembleDebug/Java compile đạt; thay hash lịch sử bên dưới. Chưa kiểm tra thiết bị; các kết quả134/75 bên dưới thuộc mã nguồn trước sửa nhỏ này. Bản vá cho checkout khác: `artifacts/phase1/feature-ui-resource-20261210.patch`; không tự sửa thư mục D:/Source-Code vì thư mục đó không có trong workspace này.

## Liên thiết bị — bổ sung 10/12/2026 (thiết bị/live server NOT RUN)

Đọc [CROSS-DEVICE-COLLABORATION.md](CROSS-DEVICE-COLLABORATION.md). Chỉ dùng tài khoản/dữ liệu thử và backend staging được nhóm backend chuẩn bị; tác vụ này chưa chạy migration thật hay vận hành điện thoại/emulator. Bản bàn giao READY_FOR_USER_DEVICE_TEST:134 kiểm thử Android liên quan/75 backend local đạt; build/lint thành công,0 lỗi/696 cảnh báo. Đây không phải nghiệm thu thiết bị. APK `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `eccf713c37d3b2aa7075a5689ab8a7591dc62cc020fc9610ee4979c9a206640c`; thay các hash lịch sử bên dưới. Mã mới chưa commit/push. Chi tiết nguồn/bằng chứng và giới hạn trong HANDOFF.md.

- [ ] Backend có mã mới và migration additive sau `20261210_student_context_qr`. Capability revision chỉ bật khi bảng collaboration tồn tại. Backend cũ/chưa migration phải giữ outbox, không đẩy Student bằng cơ chế cũ. QR Student có bộ xác minh riêng vẫn phải tắt nếu thiếu trusted liveness/model/Redis.
- [ ] Hai điện thoại đều cập nhật, cùng có quyền sửa sinh viên thử: tải cùng bản gốc, sửa khác trường khi offline, đồng bộ máy A rồi B. B giữ bản sửa và hiện cần hợp nhất; so sánh Gốc/Trên máy/Server, xác nhận và đối chiếu tên/email/phone. Cùng sửa một trường phải xem lại, không tự ghi đè. Máy thứ ba sửa trong khi đang xem: server409, giữ hàng đợi. Thử mất mạng sau commit, đổi phiên/server, thu hồi quyền, bản gốc chưa có, dòng payload trống, và mật khẩu/ảnh/xóa không bị mất do hợp nhất hồ sơ.
- [ ] Giảng viên mở buổi online trước, chọn Tự liên kết lượt nhóm/Kiosk tiếp theo, chuyển Local cùng email và cùng mã môn/sinh viên. Trong cửa sổ điểm danh, tắt mạng và quét thật. Local thành công phải có nguồn + hàng đợi gắn đúng buổi; không báo đã online. Quay lại đúng tài khoản server, bật mạng và quan sát hàng đợi riêng trong Công cụ liên thiết bị chuyển SYNCED sau biên nhận. Thử mạng đứt sau commit: cùng UUID/nội dung, không trùng. Đối chiếu kết quả buổi và audit nguồn.
- [ ] Dừng/hết cửa sổ liên kết: lượt Local mới không bị gán sang buổi khác. Hai buổi cùng ngày không được tự đoán từ ngày; giới hạn Local một lượt/môn/ngày vẫn áp dụng. Lượt lịch sử cũ/điểm danh thủ công không được gán nguồn Face. Chọn lô thủ công có một người sai roster/kết quả trùng phải rollback toàn lô. Nguồn đã dùng không chuyển sang buổi khác. Buổi đóng/đổi phiên bản → REVIEW, cho xem lại/gỡ liên kết bị từ chối; lịch sử cũ vẫn còn.
- [ ] Sinh viên trên máy riêng: tạo ngoại lệ trong buổi đang mở, ảnh tại lớp + lý do. Tải Yêu cầu của tôi; sinh viên khác không thấy. Giảng viên có quyền đọc ảnh/lý do và duyệt/từ chối với ghi chú. Duyệt điểm danh phải ghi MANUAL + phiên bản + lịch sử + audit, không giả FACE/liveness. Duyệt cập nhật mặt không tự thay mẫu, chỉ dẫn tới quy trình chỉnh sửa có bảo vệ. Thử từ chối quyền camera, ảnh lỗi, lý do ngắn, gửi lặp cùng UUID,3 pending, mạng đứt, rút môn/đổi giảng viên, hai giảng viên cùng duyệt và kết quả đổi trong khi xem.
- [ ] Kiểm tra màn hình hẹp/chữ lớn/scroll bàn phím, xoay/ra nền/đổi tài khoản khi tải và khi xem ảnh. Dữ liệu/ảnh phiên trước không được hiện; trạng thái đã gỡ/chờ gửi/cần xem lại/đã đồng bộ phân biệt rõ.
- [ ] Iris thật vẫn BLOCKED: cung cấp đúng vendor SDK/license/ABI/thiết bị và tài liệu trước khi tích hợp/test enrollment, chất lượng, mắt trái/phải, duplicate/matching, hotplug và audit/template protection. Các thư viện UBSan/Gradle wrapper trong repo không phải SDK Iris. Face/JVM không thay thế nghiệm thu Iris.

## Ngữ cảnh sinh viên + backend QR local — đợt trước 10/12/2026

**GPS/Wi-Fi/camera/PAD/thiết bị/backend thật: NOT RUN.** APK mới nhất `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `d5c6a7b0a59473400106ba87e1852e568abca257b2cb59d60f3080f6cf192108`; thay mọi hash cũ bên dưới. Android38 test/7 bộ JVM/Robolectric liên quan đạt, build/lint exit0,0 lỗi/695 cảnh báo; backend62 test SQLite/pure/DDL/mock đạt. Bộ Android93 test trước đó trùng phần lớn, không cộng thành tổng nghiệm thu. Đọc [STUDENT-CONTEXT-QR.md](STUDENT-CONTEXT-QR.md). Mã chưa commit/push. Backend có route local và migration chưa áp dụng DB thật; QR mặc định tắt khi thiếu trusted verifier/model512/Redis. Không dùng verifier giả trong test để bật tính năng thật.

1. **Giảng viên Local:** nhập nhiều BSSID Mesh đúng/sai/trùng khác hoa thường/quá32; RSSI trống hoặc-100..-20; GPS/WIFI/BOTH/ANY. Kiểm tra tọa độ/sai số/radius, lưu theo đúng tài khoản/server/môn. ANY cho một nhánh hợp lệ, nhưng cờ mock không được qua nhánh Wi-Fi. Đọc lý do cụ thể. GPS/BSSID trên máy giảng viên không được dùng thay bằng chứng trên máy sinh viên.
2. **Cấu hình server:** dùng tài khoản thử có quyền, Tải trước → chỉnh → Lưu lên server. So lại qua API; không tự thay Local. Hai máy cùng sửa phải báo version conflict và tải lại; tài khoản khác/Student không được chỉnh. Thử override cấp buổi qua API, đổi GV, gỡ enrollment, đóng/mở lại buổi, đổi chính sách khi đang cầm QR: ticket/exchange cũ phải bị từ chối. Giao diện hiện sửa cấp môn, override cấp buổi do API quản lý.
3. **Khi backend chưa hoàn thiện:** Student/Teacher QR phải báo chưa sẵn sàng, không mở camera để tự điểm danh hoặc tạo kết quả Local giả. Backend team hoàn thiện trusted verifier và môi trường thử theo STUDENT-CONTEXT-QR.md trước khi thử nhánh bật.
4. **Máy sinh viên Android12+ và máy cũ:** cấp/từ chối/thu hồi quyền vị trí chính xác, chỉ cấp gần đúng, tắt Location, mất Wi-Fi, đổi node Mesh, Wi-Fi không có internet, RSSI yếu, tín hiệu quá30 giây, hai mạng cùng kết nối. Kiểm tra BSSID bị che/không có, callback mất mạng, rời/quay lại màn và xoay máy: không dùng cache/callback cũ thành bằng chứng mới. Không có theo dõi nền; khi policy OFF payload signals phải rỗng, không gửi tọa độ/BSSID.
5. **Trước và sau camera:** policy phải do server cấp đúng contract/version; thiếu/sai policy không được mặc định OFF. Ngoài vùng/thiếu dữ liệu trước camera phải chặn. Sau chụp với policy bật, trở lại QR → đợi tín hiệu mới → Kiểm tra lại ngữ cảnh và gửi. Di chuyển khỏi phòng hoặc đổi mạng trong lúc chụp phải được đánh giá lại. Thử mock location, sai số lớn và tuổi âm/tương lai; không coi cơ chế này chống được mọi kiểu Fake GPS/root.
6. **Ghi và retry:** với bộ dữ liệu thử/provider thật, chỉ báo thành công sau Face512 và liveness độc lập phía server, GPS/BSSID đạt và giao dịch đã commit. Thử sai mặt, video/ảnh giả, proof sai tài khoản/exchange/event/ảnh/hết hạn, exchange90 giây, ticket20 giây, request quá2MB và rate limit. Mất phản hồi rồi retry phải giữ event/ảnh/context, không ghi trùng; thay nội dung cùng event phải conflict. Một lỗi không được để result/audit lưu dở. Kết quả session giữ method FACE, receipt QR_FACE và audit STUDENT/QR_COMMIT riêng; kiểm tra liên kết này, không giả actor GV.
7. **Nhật ký và đo thực tế:** đối chiếu dữ liệu buổi học/report và số audit, không lưu tọa độ/BSSID/ảnh/vector/token vào log. Nhóm backend kiểm tra PostgreSQL concurrency/advisory locks, Redis thật và triển khai migration trên DB thử riêng. Đo thời gian/bắt chớp mắt/độ chính xác với thiết bị thật; headless không xác nhận những kết quả đó.

## Tối ưu nhóm live — bản trước 10/12/2026

**Camera/model/PAD/TTS/hiệu năng/thiết bị: NOT RUN.** APK working tree mới nhất `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `6f764bd72dc2b63138edeb55dc161c86e332b3222bee7e5a3eba7d27e36ec22b`; thay mọi hash cũ bên dưới.57 test/9 bộ JVM/Robolectric đạt, build/lint exit0,0 lỗi lint/691 cảnh báo. Chưa commit/push mới. Xem [LIVE-GROUP-REFINEMENT.md](LIVE-GROUP-REFINEMENT.md); phần live đầu tiên bên dưới là lịch sử, yêu cầu giữ mọi mặt trong khung không còn áp dụng cho danh sách chờ mới.

1. Môn Local → Công cụ điểm danh → Điểm danh nhóm → Quét nhóm live. Kiểm tra khung xám khi mặt nhỏ/nghiêng, vàng khi đã khóa cần chớp mắt, đỏ khi chưa qua passive, xanh khi đạt. Kiểm tra tọa độ khi xoay máy; hiện chỉ mở camera sau.
2. Gom2–5 người, cho người đạt rời khung: tên phải còn tối đa15 giây từ lần đạt gần nhất, ghi rõ đã rời khung; hết hạn phải mất, không lưu được bằng tên hết hạn. Loại một người: không tự thêm lại đến khi Làm lại. Kiểm tra danh sách trong hộp duyệt trước khi xác nhận; hủy không ghi dữ liệu.
3. Sau khi khóa3 quan sát, mất mặt/đổi tracking/nhảy vị trí/hết cửa sổ8 giây phải yêu cầu nhận diện lại; thử hai mặt nhận cùng ID, model lỗi và mặt có passive thất bại. Trùng/nhập nhằng không được mượn bằng chứng. Thử chuyển người tại cùng vị trí để đánh giá giới hạn tracking, không giả định chống gian lận tuyệt đối.
4. Kính lóa/không bắt được blink: nút tên ở vàng → Xác thực riêng, đúng sinh viên/môn. Hủy, sai khuôn mặt hoặc chỉ chụp ảnh không được ghi; thành công mới ghi riêng. Bằng chứng nhóm phải xóa khi rời màn. Thử quay lại, đổi quyền/ngữ cảnh và ra nền trong lúc xử lý.
5. Nhóm có một người trùng ngày hoặc bị gỡ lớp phải rollback cả nhóm; không để lưu dở. TTS chỉ đọc khi đã ghi thành công, không đọc thành công khi rollback. Thử máy không có giọng Việt, thu hồi quyền camera, GPS/BSSID không đạt và mở lại màn hình.
6. Dùng dữ liệu thử được phép để đo CPU/FPS/độ trễ/nhiệt/RAM, khả năng bắt chớp mắt ở tốc độ lấy mẫu thực tế, ảnh giấy/điện thoại/video phát lại cạnh người thật. Chưa có số đo70–80%/30FPS/2giây hoặc chứng nhận PAD. Ghi Local theo ngày, không tự sinh kết quả buổi online.

## Quét nhóm live kết hợp — bản trước 10/12/2026

**Device/camera/model/PAD/hiệu năng: NOT RUN.** APK mới nhất `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `9ec37950a7caadf6a81898388094706f1029b8904ffd1ad1241bcb0c9e7048af`, thay hash các mục cũ bên dưới. Bản working tree chứa cả nâng cấp giọng nói/điểm; chưa commit/push mới.40 kiểm thử JVM/Robolectric liên quan, build và lint đạt; không phải kiểm tra camera/model thật.

Mở môn Local → Công cụ điểm danh → Điểm danh nhóm → **Quét nhóm live · Giảng viên giám sát**. Làm theo [LIVE-GROUP-CHECKIN.md](LIVE-GROUP-CHECKIN.md): giữ1–5 mặt rõ, chớp mắt, chỉ xác nhận khi tất cả mặt hiện tại xanh. Thử mất/đổi tracking, mắt thiếu xác suất, unknown/duplicate, một người không chớp/giả/trùng ngày/bị gỡ lớp; cả nhóm phải không lưu dở. Thử ảnh giấy/video/màn hình có chớp mắt cạnh người thật, khoảng cách/ánh sáng, xoay/overlay, background/camera/model lỗi, quyền và GPS/BSSID. Đo độ trễ/tỉ lệ sai trên đúng APK; không tuyên bố chống replay/deepfake tuyệt đối hay3–5 người/2s. Luồng liveness từng người ở màn trước vẫn là lựa chọn khi live chưa đạt; chưa có đồng bộ Local sang buổi online.

## Giọng nói / tham số / điểm chuyên cần — bản mới 10/12/2026

**Tất cả kiểm tra thiết bị của phần này: NOT RUN.** Bản mới nằm trong working tree, chưa commit/push sau bản4f04e1ba. APK `app/build/outputs/apk/debug/app-debug.apk`, SHA256 `45885da44b50cbd70d7e2420d1135fc3d9923557f8831eb0e14d1ff9c02935d6`; đây là APK mới thay bản hash bên dưới.129 kiểm thử JVM/Robolectric, build và lint đã đạt trong phạm vi headless, không phải kiểm tra micro/camera/thiết bị.

Làm theo [ASSISTANT-VOICE-GRADES.md](ASSISTANT-VOICE-GRADES.md): thử quyền micro lần đầu/từ chối/thu hồi, nhận dạng trên máy và hộp thoại đồng ý trước dịch vụ có thể gửi audio qua mạng; sửa câu trước khi xác nhận, xoay/ra nền/đổi phiên khi đang nghe. Thử “Xem chuyên cần môn Android tuần này”, “Xuất PDF môn Android tháng này”, môn/sinh viên trùng tên và bị thu hồi quyền; đọc ngữ nghĩa ngày UTC của báo cáo online. Tự tính trọng số1/.75/.5/0, đổi trọng số theo môn/tài khoản, trường hợp chưa ghi/toàn vắng/Local thiếu phân loại; đối chiếu cùng dữ liệu trên phân tích/PDF/CSV mới. Thử provider hủy/lỗi/đổi phiên khi xuất, nhật ký và trình đọc PDF/CSV thật. Thẻ lớp hiện tại/sắp học đã có trên đầu Dashboard, cần kiểm tra nhấn đúng môn và trường hợp trùng lịch.

## Bản tích hợp sau merge — 2026-12-10

Nhánh `upgrade/iriaegis26t-main-sync-20261206`, merge `5f8e36e6`. APK debug: `app/build/outputs/apk/debug/app-debug.apk`; SHA256 `1b93ee663c5ddf32c193e53f3fc3f6b9a8071c5e591cd51dde3fa652c1cb84ee`. Đã kiểm tra headless/build/lint; **các mục thiết bị bên dưới đều NOT RUN**. Dùng tài khoản/dữ liệu thử và backend thử, không dùng dữ liệu sản xuất.

- [ ] Thử trợ lý/tìm kiếm và các lối vào Dashboard/menu/môn học với đúng quyền; back, xoay màn hình, chữ lớn, bàn phím và trạng thái rỗng/lỗi không mất nội dung hay mở sai hồ sơ.
- [ ] Thử camera nhóm/kiosk, từng người hoàn thành liveness/anti-spoof, hủy/sai người/trùng; giọng nói chỉ sau khi lưu thành công. Thử quyền camera/GPS/Wi-Fi, ra/vào ngữ cảnh và đưa app ra nền.
- [ ] Thử ngoại lệ Local kèm ảnh/lý do/duyệt/từ chối và đối chiếu audit; biểu đồ/cảnh báo/email soạn sẵn/PDF phải khớp dữ liệu thật của bộ thử.
- [ ] Thử lịch học/nhắc giờ/Doze và Sync Center với sửa hồ sơ Student thử có sẵn khi offline rồi nối mạng lại; đối chiếu hàng đợi và phản hồi server, không coi điểm danh Local là kết quả buổi online tự đồng bộ.
- [ ] QR phải báo chưa hỗ trợ khi backend còn thiếu; sau khi nhóm backend hoàn thành hợp đồng, thử hai máy, hết hạn/replay/retry và xác minh khuôn mặt/liveness phía server. Không tuyên bố chống chuyển tiếp trực tiếp hoàn toàn.
- [ ] Iris thật và các kiểm tra backend/hệ điều hành khác cần môi trường tương ứng, chưa được nghiệm thu bởi các kiểm tra headless. Các kịch bản chi tiết tiếp theo vẫn áp dụng.

## PDF + QR - 2026-12-10 (NOT RUN / kiểm tra trên máy người dùng)

Các mục dưới đây chưa được chạy trên điện thoại. Kiểm tra JVM/mock/native graphics được ghi riêng trong `artifacts/phase1/pdf-qr-20261210-checkpoint.md`; không thay thế kiểm tra camera hay backend thật.

1. **PDF Local:** vào môn > Công cụ điểm danh > Báo cáo PDF. Điền đơn vị/học kỳ, khoảng ngày ISO và ngưỡng tham khảo; chọn nơi lưu bằng trình chọn file Android. So lại số ngày phân biệt/có ghi nhận với lịch sử thật của bộ dữ liệu thử. Local phải ghi rõ “thiếu bản ghi”, không tự biến thành vắng chính thức. Thử dữ liệu rỗng, tên dài, nhiều trang, hủy lưu và lỗi nhà cung cấp file. Mở PDF bằng trình đọc khác: tiếng Việt, biểu đồ, bảng, QR, đầu/chân trang phải rõ. PDF hiện là bản raster để xem/in, CSV vẫn dùng cho xử lý dữ liệu.
2. **PDF online/đối chiếu:** trong môn/buổi học online mở Báo cáo PDF, so với báo cáo server và tất cả trang kết quả; ABSENT/có phép/chưa ghi nhận tách riêng. Lưu file .sha256, dùng UUID báo cáo để mở lại PDF gốc bằng chức năng đối chiếu trong cùng tài khoản/server/môn. File gốc phải khớp; sửa một byte phải khác; máy/tài khoản chưa có dấu vân tay gốc phải báo chưa có dữ liệu đối chiếu. QR chứa ID + hash dữ liệu, hash của cả PDF nằm ở bản lưu riêng/file .sha256; không coi đây là chữ ký số/chứng nhận của trường. Xuất/dừng lỗi phải có kết quả nhật ký đúng.
3. **QR khi chưa có backend:** tài khoản Student > Tự điểm danh bằng QR; giảng viên > chọn buổi OPEN > QR tự điểm danh. Backend hiện tại chưa có API/verifier theo hợp đồng mới: phải báo chưa hỗ trợ, không tự phát mã Local, mở camera nhận diện hoặc ghi nhận thành công. Local PDF và các chức năng Local khác vẫn hoạt động riêng.
4. **QR sau khi nhóm backend hoàn thiện:** chỉ bật `enabled=true` sau khi đáp ứng `docs/harness/DYNAMIC-QR-BACKEND-CONTRACT.md`, đặc biệt bằng chứng liveness xác minh độc lập phía server. Dùng tài khoản thử riêng trên hai máy: mã server cấp đổi 15-30 giây, rời màn hình giảng viên thì ẩn. Student quét bằng camera sau rồi thực hiện liveness/anti-spoof bằng camera trước. Chỉ hiện thành công sau kết quả server đúng sinh viên/môn/buổi/event. Kiểm tra QR sai/hết hạn, buổi đóng khi đang chụp, sai khuôn mặt, ảnh/video giả, hủy và từ chối quyền camera, mất mạng, phản hồi sai binding, xoay máy trong capture/upload, gửi lại cùng event, trùng/đua song song, đăng xuất/đổi server. Ảnh QR preview không được lưu; ảnh khuôn mặt tạm dùng cache riêng và được xóa sau đọc/hủy trả kết quả. Process death yêu cầu đăng nhập/quét lại; không có hàng đợi điểm danh offline.
5. **Giới hạn chống gian lận:** QR còn hạn vẫn có thể chuyển tiếp trực tiếp. GPS/BSSID đang cài trên máy giảng viên không chứng minh vị trí máy Student; cần chính sách/bằng chứng server riêng nếu nhóm triển khai. Ảnh crop và boolean từ app không phải bằng chứng active liveness từ xa. Không tuyên bố chống điểm danh hộ triệt để hoặc hiệu năng lớp 50 người khi chưa đo.

## New app extensions — 2026-12-10 (NOT RUN / user device checks)

Build/JVM evidence is recorded separately in artifacts/phase1/app-extensions-20261210-checkpoint.md. These checks have not been executed on a device by Codex. No emulator/device was launched or operated.

1. **Classroom context:** open a specific course as authorized staff > Công cụ điểm danh > Ngữ cảnh lớp học, configure GPS radius, Wi-Fi BSSID or BOTH, capture current signals and save. Check inside/outside radius including inaccurate/stale GPS, disabled location/Wi-Fi, denied/approximate-only permission, redacted BSSID and Android version differences. BOTH requires both signals. Check updates continue during foreground liveness and stop when backgrounded. Check another course/account/server has its own settings. OFF preserves existing flow. This validates the teacher device only, not each remote Student or a server-enforced geofence. GPS/mock flags and BSSID cannot guarantee spoof resistance. No coordinates/BSSID should enter reports/logs.
2. **Group preview (Local):** enroll existing MBF512 references, enter course > Công cụ điểm danh > group check-in, grant camera permission, take a clear image of 1–5 people. Check orientation, bounds/name/cosine label, unknown faces, duplicate identity and ambiguous matches, bad light, too-small faces, >5 faces and camera failure. Preview must not write attendance. Select each candidate and complete the existing individual liveness/anti-spoof/match flow; cancellation/wrong identity must not record. Check exact student/course/day, duplicate rejection, revoked enrollment/session/account and context changes before final write. No bulk photo-only biometric success or 2–3 second claim. Face is not Iris.
3. **Supervised kiosk:** teacher enables and confirms kiosk; verify it switches to the front camera used by individual liveness and returns to rear camera when disabled; exactly one clear candidate should enter individual liveness without a Student password. Only a successful committed attendance write should produce Vietnamese speech. Check unavailable Vietnamese TTS voice, cancel/fail, duplicate, screen lock/background/return and consecutive different people. Check no queued write or speech from a stale account, and actual latency/thermal/battery/camera behavior. Multi-person/unknown frame must not auto-record.
4. **Online insights:** course session screen > analytics. Compare every report page and four UTC weekly percentages against actual server session reports; check explicit ABSENT-only thresholds (20% default, adjustable 1–100), EXCUSED and UNRECORDED, zero data, changing reports, retry and incomplete/mismatched pages. Missing data must not produce conclusions. Check chart/text at large font. Advisory only, not an exam-exclusion rule. Preview email text, select recipients in the email app and send only manually; no automatic mail/API call. No email app must show a clear message.
5. **Controlled exceptions (Local teacher device):** course > Công cụ điểm danh > verification exception, enter enrolled student, choose manual attendance or face update, reason >=10 chars, capture a new thumbnail, submit. Check no attendance/template change on submission. Open evidence, add decision note >=10 chars and confirm approval/rejection. Manual approval must be same local day, still authorized/enrolled, context-valid and not already checked in; decision, attendance and local audit must all commit together. Reject must not record attendance. Repeated approval must fail. FACE_UPDATE approval alone must not alter templates; open the existing edit form, verify identity and re-enroll through the existing protected flow. Check local mutation audit EXCEPTION_SUBMIT/APPROVE/REJECT plus existing face-save/attendance events. Only metadata goes into audit; photos/reasons stay in private app DB. Check stale session/role/course, cancellation, rotation (unsaved evidence requires recapture), camera app absent/denied, full storage, database reopen/backup and large text. This is not submission from a Student phone; remote API integration remains absent. Local evidence/audit is not server-signed or tamper-proof against control of the device.

## Trợ lý và tìm kiếm — 09/12/2026

**READY_FOR_USER_DEVICE_TEST.** Bản cuối:54 ca JVM/Robolectric PASS; assembleDebug/lintDebug PASS,exit0,0 lỗi lint/666 cảnh báo. Đây không phải bằng chứng nghiệm thu thiết bị. APK: app/build/outputs/apk/debug/app-debug.apk; SHA256 c9ff4d0108eb613ff12e5141ca6c121ee70278c10816a8b26bcc58aa4b82687e. Chưa cài bởi tác vụ này. Chỉ dùng dữ liệu/tài khoản thử. Hướng dẫn demo: ASSISTANT-DEMO.md. Các ghi chú “chưa có APK/chưa có trợ lý” bên dưới là lịch sử bản tìm kiếm đầu, đã được bản cuối thay thế.

Cập nhật phạm vi: người dùng yêu cầu **không thêm/sửa API của nhóm khác**. Trợ lý hiện dùng bộ phân loại ý định TF-IDF trên điện thoại, không gọi mô hình ngôn ngữ qua backend. Thử “Nhờ trợ lý” → đề xuất → nhấn xác nhận để mở hồ sơ, tìm môn/sinh viên, mở lịch sử/kết quả Student hoặc hướng dẫn xuất báo cáo. Đây là trợ lý giới hạn sáu ý định, không phải chatbot sinh văn bản. Câu mẫu/kịch bản và thuật toán trong ASSISTANT-DEMO.md. Trạng thái kiểm tra cuối xem HANDOFF.md; ghi chú “chưa tích hợp” ở đoạn lịch sử bên dưới áp dụng bản tìm kiếm ban đầu trước thay đổi này.

- [ ] “Cho tôi mở hồ sơ của tôi”: chỉ mở sau khi nhấn xác nhận, đúng tài khoản hiện tại.
- [ ] “Tìm môn Lập trình Android” / “Tìm sinh viên Nguyễn Văn An”: xác nhận tìm, kết quả theo dữ liệu/quyền; nếu dữ liệu thử không có phải hiện rỗng.
- [ ] Student: “Tôi muốn mở lịch sử điểm danh” mở đúng tab lịch sử; “Cho tôi xem kết quả theo buổi” mở đúng tab kết quả.
- [ ] Yêu cầu xóa/sửa, xem lịch sử người khác, lọc tuần/tháng hoặc câu chưa rõ phải báo ngoài phạm vi; không tự thực hiện thao tác ghi hay giả số liệu.
- [ ] Đổi tài khoản/server hoặc quay lại màn hình sau khi quyền thay đổi: không dùng đề xuất/kết quả phiên cũ.

Trạng thái: mã tìm kiếm ban đầu đã thêm; **chưa có APK được xác minh riêng cho thay đổi này**. Lượt Android build/test của phần tìm kiếm đã dừng để tránh trùng tác vụ merge/build VS Code đang chạy. Chỉ có 4 kiểm tra thuật toán JVM độc lập PASS. Trợ lý dùng mô hình ngôn ngữ, hiểu khoảng ngày và tóm tắt AI **chưa tích hợp**; API nhận diện khuôn mặt hiện có không thay thế API ngôn ngữ. Không gọi phần tìm kiếm theo quy tắc là AI.

Sau khi merge hoàn tất và build/kiểm tra Android được xác minh, người dùng thử trên môi trường dữ liệu kiểm thử:

- [ ] Mở nút “Trợ lý và tìm kiếm” từ trang chính giảng viên/quản trị và màn hình sinh viên.
- [ ] Tìm tên/mã có và không dấu, đảo thứ tự từ, nhập thiếu một ký tự; kiểm tra kết quả đúng, rỗng và xem thêm.
- [ ] Giảng viên chỉ thấy môn phụ trách và sinh viên đang được phép xem; thu hồi phân công rồi thử mở kết quả cũ.
- [ ] Student chỉ thấy môn của mình từ API; thử tải thêm môn, mất mạng, lỗi máy chủ và hết phiên. Không hiện dữ liệu bộ nhớ staff.
- [ ] Mở kết quả môn/sinh viên/chức năng đúng màn hình; Student xem chi tiết môn và đúng tab hồ sơ/lịch sử/kết quả.
- [ ] Đổi tài khoản/server, đăng xuất, xoay màn hình và quay lại trong lúc tải: không hiện kết quả của phiên trước.
- [ ] Kiểm tra bàn phím, màn hình hẹp, chữ lớn, TalkBack và nút tìm trên bàn phím.
- [ ] Câu lệnh ngoài phạm vi không tự sửa/xóa/điểm danh/gửi email; trợ lý chưa được quảng bá là đã kết nối mô hình AI.

Tất cả mục thiết bị trên: **NOT RUN / DEFERRED_TO_USER**. Không có thao tác thiết bị/emulator trong lượt tìm kiếm này.

## Đồng bộ toàn bộ giao diện — 09/12/2026

Trạng thái: **READY_FOR_USER_UI_TEST**; kiểm tra trên thiết bị vẫn **NOT RUN / DEFERRED_TO_USER**. Phần triển khai và kiểm tra JVM/build/lint đã hoàn tất; xem kết quả và mã APK cuối trong HANDOFF.md. Có 932 ca JVM được đối chiếu theo bằng chứng mới nhất, gồm lượt xác minh cuối 42 ca PASS; đây không phải một lượt chạy lại toàn bộ trên mã cuối. Ảnh render JVM chỉ là bằng chứng bố cục, không phải ảnh chụp hay nghiệm thu thiết bị.

- [ ] So sánh giao diện đăng nhập/khôi phục, hồ sơ, giảng viên/tài khoản, sinh viên, môn học, buổi học/báo cáo, audit, sao lưu và cấu hình: cùng bảng màu, kiểu tiêu đề, lề, thẻ, nhãn và ô nhập. Kiểm tra đúng màn được cấp quyền cho từng vai trò Local/Server/Student.
- [ ] Thử màn hình hẹp, xoay ngang và cỡ chữ lớn: đọc được nhãn dài, cuộn tới hết form khi có bàn phím, nút cùng hàng không bị cắt chữ; dropdown tên giảng viên dài không tràn màn hình.
- [ ] Lịch môn học: cuộn hàng thứ/giờ khi thiếu chỗ, chọn được cả bảy ngày và giờ tùy chỉnh; chọn/bỏ chọn, giờ kết thúc và lịch đã lưu vẫn đúng.
- [ ] Kiểm tra trạng thái tải, rỗng, mất mạng/lỗi và thử lại; thông báo rỗng không để thẻ trống, thông báo mới phải xuất hiện. Tab, bộ lọc, phân trang và lựa chọn giữ đúng trạng thái sau khi quay lại/xoay màn hình.
- [ ] Mở các dialog xác nhận, nhập liệu, chọn sinh viên và CSV: chữ/nút đọc được, nội dung cuộn được, Hủy/Xác nhận đúng hành vi; trường mật khẩu vẫn che và thao tác đang chạy không gửi lặp.
- [ ] Đối chiếu màu Đúng giờ/Đi muộn/Vắng giữa danh sách, thống kê và biểu đồ; số liệu phải lấy từ dữ liệu thật trong đúng phạm vi quyền, không thay đổi do việc chỉnh giao diện.
- [ ] Camera, Face/liveness, nhà cung cấp tệp, TalkBack và Iris thật vẫn phải kiểm tra riêng theo các mục bên dưới. Việc đồng bộ giao diện không chứng minh các phần này đã được nghiệm thu.

## Button consistency follow-up - 2026-12-09 (device NOT RUN)

- [ ] Compare primary/secondary buttons in Student accounts, sessions/reports, Student profile, account directory, audit and existing XML forms: typography, padding, rounded corners and disabled colors should match.
- [ ] Check paired actions at narrow width and large font; long labels wrap without clipping, with equal row heights.
- [ ] Press/focus enabled actions to check ripple feedback. Verify loading/disabled actions cannot submit twice; actions recover after completion/error.
- [ ] Dashboard label reads Sinh viên; selected Student rows use teal and the same corner radius as normal rows.

## Modern redesign acceptance - 2026-12-06

NOT RUN / device visual acceptance:
- Home: new overview/workspace layout, role-dependent cards, long actual summaries, scrolling, menu/profile/settings/logout routes. No simulated counts added.
- Course/Student/staff lists: light headers, readable search/filter states, disabled actions, long names and selected/batch rows.
- Account, session, audit and Student detail/self: light app bars, visible back icon, standalone section headings, paging and empty/error states.
- Forms/login/recovery/settings/backup: flat semantic buttons, keyboard visibility, error/disabled/loading states, file providers and dialogs.
- Normal/large fonts, narrow phone and landscape; TalkBack, camera/Face and real Iris remain separate user checks.

## UI consistency follow-up - 2026-12-06

NOT RUN / user visual checks after updated APK (installed emulator-5554 via -r, data preserved):
- At normal and large system font: login/server settings, Student management, course card actions, Add/Edit Course, staff profile/detail and backup actions have readable labels and evenly aligned buttons.
- Check save/cancel, camera/gallery, import/template and attendance/export pairs after long labels wrap; check disabled appearance and tap feedback.
- Recheck account/server/local audit Previous/Next rows, selected modes, disabled paging and long labels.
- Recheck actual keyboard, landscape and scroll access; source/JVM rendering does not certify these.

## User-reported instructor popup overflow - 2026-12-06

- [ ] Reopen Add/Edit Course on Medium_Phone after the installed fix; open instructor dropdown with long names. Check both popup edges stay within the app, long names wrap, selection remains correct, and the edit heading says Edit Course.
- [ ] Repeat with large font and landscape. Installation PASS; actual visual acceptance remains NOT RUN by agent.

## Full UI review follow-up - 2026-12-06 (device checks NOT RUN)

- [ ] Local mode: course detail explains why online session/report actions are disabled; legacy history still opens. Student profile explains that account provisioning/reset requires server login.
- [ ] Server mode: those actions remain reachable for the approved role and scope; revoked or changed sessions remain denied.
- [ ] Session/report toolbar title follows mode; roster filter scrolls with keyboard and large fonts.
- [ ] Audit: applied-filter count stays visible when collapsed; expansion/draft/applied values survive rotation.
- [ ] Disabled buttons are distinct and cannot submit; local audit selected mode is clear.
- [ ] Enrollment dialogs fit short/landscape screens; export/template row and scrollable profile tabs stay readable.

## UI follow-up - 2026-12-06 (NOT RUN on device)

- [ ] Courses: open session management and report from course detail; back button, long course IDs and scrolling remain usable.
- [ ] Sessions: create, open, close/reopen, filter roster, Face entry, reasoned correction/history and report/export; check keyboard and large text.
- [ ] Student account: provision/reset form, labels, disabled/loading/error states; password fields remain masked.
- [ ] Student own profile: tabs, course/session cards, contact editing, pagination and logout.
- [ ] Admin: account search/status, empty results, confirmation reason and pagination.
- [ ] Audit: expand/collapse filters, apply and page results, open detail; local transfer/mutation tabs and back navigation.
- [ ] Check narrow screens, Android status/navigation bars, font scaling and TalkBack. Build/headless checks cannot certify visual acceptance.

# Kiểm thử sau bàn giao IriAegis 26T

## Bổ sung sau khi nhận main ngày 06/12/2026

Kết quả trước merge bên dưới chỉ là lịch sử. Xem [bằng chứng sau merge](../../artifacts/phase1/main-integration-20261206.md) để chọn đúng APK và kết quả kiểm tra. Các mục thiết bị sau đều **NOT RUN**, do người dùng kiểm thử:

- [ ] Face/liveness mới từ main: chụp, nhận diện, từ chối liveness không đạt, thử lại và xoay màn hình; kiểm tra riêng luồng local, server và điểm danh vào buổi đã chọn.
- [ ] Ảnh sinh viên: thêm/thay/xóa ảnh, đồng bộ hai chiều, offline rồi có mạng lại; ảnh đã xóa không tự khôi phục từ cache cũ.
- [ ] CSV: UTF-8 có/không BOM giữ nguyên dấu tiếng Việt; tệp sai encoding phải bị từ chối toàn bộ trước khi ghi dữ liệu/outbox, từ cả hai lối vào import; xác nhận/hủy preview.
- [ ] Chuyển tài khoản giảng viên sang Student khi token cũ không còn và còn dữ liệu chưa đồng bộ: chặn chuyển, giữ dữ liệu. Logout khi không có token vẫn được phép theo main; không đồng nghĩa dữ liệu đã đồng bộ.
- [ ] Trên backend thử riêng, kiểm tra migration hội tụ hai lịch sử Face/photo và tài khoản/buổi học/audit, rồi kiểm tra PostgreSQL/Redis thực tế. Agent chưa chạy migration lên DB thật.


Status: **READY_FOR_USER_DEVICE_TEST** (2026-12-06). All device checklist items remain **NOT RUN / DEFERRED_TO_USER**. Real Iris remains **MISSING/BLOCKED**. Codex has not operated an emulator/device.

Actual permitted results: Android853 tests,0 failures/errors/skips; debug build/lint exit0 (660 warnings). Backend189 tests +33 subtests PASS, SQLite/mock. [Final evidence and APK SHA256](../../artifacts/phase1/p6-final-verification-handoff.md).
Đối chiếu triển khai và bằng chứng: [ma trận yêu cầu](../../artifacts/phase1/p6-final-acceptance-reconciliation.md), [checkpoint](HANDOFF.md), [ledger](../../artifacts/phase1/EXECUTION-LEDGER.md). Không cộng số test ở các lượt chạy chồng nhau thành tổng số ca riêng biệt.

## Chuẩn bị môi trường của anh

- Dùng máy ảo/thiết bị thử và backend/database thử riêng; dữ liệu sinh viên giả lập, ba tài khoản thử do Super Admin cấp theo luồng hiện có. Không đưa dữ liệu thật vào báo cáo lỗi.
- APK debug dự kiến ở `app/build/outputs/apk/debug/app-debug.apk`; chỉ dùng bản sau lượt build đã xác nhận. Khi báo lỗi, ghi build/hash, Android/API, ABI, màn hình/font, vai trò, bước tái hiện, kết quả mong đợi/thực tế. Che tên/email, token, mật khẩu, ảnh và dữ liệu sinh trắc trong ảnh/log.
- Tách chế độ local và server. Tài khoản Student dùng email/mật khẩu, không có đăng nhập Student offline. Chạy kiểm tra server với endpoint thử đúng cấu hình; mạng nội bộ debug không chứng minh TLS release.
- Trước thử nâng cấp/restore, giữ bản sao mã hóa của dữ liệu thử và xác nhận khả năng phục hồi. Không reset dữ liệu để che lỗi migration.

## Đăng nhập, tài khoản và phân quyền

- [ ] Student: đăng nhập, xem/sửa thông tin liên hệ; không sửa mã SV, lớp/môn, quyền, kết quả hay sinh trắc. Không mở được hồ sơ/lịch sử của Student khác bằng đường dẫn hoặc request đổi ID.
- [ ] Super Admin cấp/reset tài khoản Student; mật khẩu cũ/token cũ bị xử lý đúng sau reset/vô hiệu hóa. Kiểm tra lỗi email, mã trùng, mật khẩu không hợp lệ và đường gửi reset với SMTP thử.
- [ ] Giáo viên chỉ xem/sửa môn và sinh viên trong phạm vi phụ trách. Thử truy cập trực tiếp màn hình/API ngoài quyền, đổi phân công khi màn hình đang mở, gỡ liên kết cuối rồi quay lại hồ sơ.
- [ ] Giáo viên không quản lý tài khoản giảng viên, xóa toàn bộ hồ sơ SV, đổi cấu hình hệ thống hoặc sao lưu/khôi phục toàn hệ thống.
- [ ] Super Admin tìm/lọc/thêm/sửa/kích hoạt/vô hiệu hóa giảng viên, phân công/đổi giảng viên. Chặn xóa/vô hiệu hóa Super Admin hoạt động cuối cùng.
- [ ] Chuyển tài khoản/server/chế độ trong khi tải dữ liệu, refresh token, xem ảnh, export/restore: kết quả cũ không xuất hiện trong phiên mới. Logout lúc offline có dữ liệu chưa đồng bộ phải báo lỗi và giữ dữ liệu/phiên để xử lý tiếp.

## Danh sách, hồ sơ, môn học và Dashboard

- [ ] Tìm tên tiếng Việt có/không dấu và mã SV; kết hợp lọc môn, sắp xếp, phân trang, tổng số kết quả. Hai môn trùng tên vẫn chọn đúng ID. Thử danh sách rỗng và môn bị xóa khi đang chọn.
- [ ] Nhấn tên/avatar/nút chi tiết phải đúng SV; tab thông tin, môn, điểm danh, Iris hiển thị đúng. Thêm/gỡ môn, chọn nhiều SV và gán hàng loạt không tạo trùng hoặc xóa hồ sơ.
- [ ] Môn học: tìm kiếm, lọc giảng viên/đã-chưa phân công, số SV, lịch, card chi tiết, roster, CSV, buổi học và báo cáo đi đúng màn hình/phạm vi.
- [ ] Student thấy môn/lịch/lịch sử/thống kê của mình; lịch sử legacy và buổi thực tế được phân biệt. Gỡ khỏi môn không làm mất lịch sử buổi đã tham gia.
- [ ] Ba Dashboard dùng dữ liệu thử có thể tính đối chiếu: 0/1/nhiều môn, SV rút môn, buổi tương lai. Số liệu phải đúng scope; không coi Face là Iris hay trạng thái chưa có dữ liệu là số 0 đã xác minh.
- [ ] Xoay màn hình, trở về, tải chậm/lỗi/offline/retry khi đang tìm, chọn, đổi trang/tab. Không mất lựa chọn hợp lệ, hiển thị dữ liệu lẫn SV hay mở nhiều màn khi nhấn liên tiếp.

## Buổi học, Face và báo cáo

- [ ] Tạo nhiều buổi cùng môn/ngày; mở, đóng rồi **mở lại buổi đã đóng**. Mở lại giữ đúng buổi/roster/kết quả, không tạo thêm buổi hay làm tăng mẫu số.
- [ ] Roster được chốt ở lần mở đầu. Thêm/gỡ SV sau đó không đổi roster/thống kê buổi cũ. SV ngoài roster không được ghi kết quả; buổi tương lai không được tự tính vắng.
- [ ] Face tự động theo luồng cũ, chọn đúng môn/buổi đang mở trước khi nhận diện. Chỉ tài khoản GV có quyền/Super Admin gửi được kết quả; server đang tin xác nhận của ứng dụng GV theo quyết định đã duyệt, không tự xác minh sinh trắc.
- [ ] Nhận diện thất bại/sai người/ngoài roster, buổi đóng, đổi quyền hoặc đổi phiên giữa chừng: không ghi kết quả sai. Thử nhấn liên tục, gửi lại cùng sự kiện, timeout/mất mạng rồi thử lại: không tạo trùng kết quả.
- [ ] Đúng giờ/đi muộn theo quy tắc cũ. Sửa kết quả cần lý do, lưu actor/thời gian/lịch sử, không sửa âm thầm. Demo không ghi vào điểm danh/báo cáo chính thức.
- [ ] Lọc roster theo tên/mã/trạng thái, sắp xếp, chuyển trang với hơn 20 SV; tổng hợp toàn buổi không đổi theo bộ lọc. Xoay màn hình và xóa lọc trả đúng danh sách.
- [ ] Báo cáo theo SV/môn/GV (Super Admin)/buổi/khoảng ngày; chỉ buổi đủ điều kiện, mẫu số theo roster chốt; có mặt = đúng giờ + muộn; chưa ghi nhận khác vắng; roster rỗng không tạo tỷ lệ giả.
- [ ] Hồ sơ SV → báo cáo môn hiện tại/legacy và “Tra cứu báo cáo ở môn khác”. Với SV đã rút môn, kết quả buổi cũ vẫn truy cập được trong quyền hợp lệ. Danh mục môn tra cứu không phải bằng chứng SV từng học môn đó. GV bị gỡ phạm vi phải bị chặn.
- [ ] CSV báo cáo khớp bộ lọc và số liệu hiển thị; giữ tiếng Việt, dấu phẩy/ngoặc kép và không biến giá trị thành công thức bảng tính.

## CSV, audit, backup và nâng cấp dữ liệu

- [ ] Tải mẫu/chọn tệp/preview/xác nhận/progress/kết quả thực commit: UTF-8/BOM, ô thiếu, mã trùng, dữ liệu sai, tệp quá lớn, lỗi từng dòng. Bản ghi cũ không bị tự ghi đè; số đã commit khớp báo cáo tiến độ.
- [ ] Hủy/chọn tệp khác/xoay màn hình/đổi tài khoản khi preview hoặc import/export; không commit hai lần, lẫn phiên hoặc ghi audit thành công khi chưa hoàn tất.
- [ ] Document provider: lưu CSV, chia sẻ, hủy, lỗi quyền/bộ nhớ, quay lại sau xoay. Chuẩn bị được attachment không đồng nghĩa người nhận đã nhận tệp.
- [ ] Audit thêm/sửa/xóa/import/export/correction/backup/restore đúng actor/action/target/time/result; chỉ người có quyền xem. Nhật ký local được phân biệt với audit server; bản ghi STARTED không tự coi là thành công.
- [ ] Backup mã hóa thủ công và restore bản sao: sai mật khẩu, tệp hỏng, khác server/account, pending sync, gián đoạn/provider cancellation. Kiểm tra số lượng/ID/UUID/quan hệ/lịch sử/outbox trước-sau; không rò ảnh/cache của phiên cũ.
- [ ] Nâng cấp fixture SQLite thật từ 20/21/22/23/24 lên 25 trên thiết bị: giữ chủ sở hữu/phân công, enrollment, legacy attendance, outbox/cursor/UUID và dữ liệu Room. Lỗi migration phải rollback, không xóa/reset. Headless fixture đã chạy riêng không thay bước thiết bị này.
- [ ] OS cloud backup/device transfer không chuyển dữ liệu private ngoài luồng backup mã hóa được phép. Kiểm tra trên OS/provider thực tế; không suy từ XML rules ra thành công thực tế.

## Giao diện và hiệu năng

- [ ] 320/360/411dp, font 1.0/1.3/2.0, xoay nếu màn hỗ trợ, bàn phím mở, nội dung tiếng Việt dài: chữ/nút/dialog không bị cắt hoặc chồng, thao tác cuộn và quay lại được, trạng thái loading/empty/error/success rõ ràng.
- [ ] TalkBack/focus/content description, độ tương phản và vùng chạm; không dùng màu làm tín hiệu duy nhất.
- [ ] Đo cùng thiết bị/build/dataset được phép với 100/1.000/10.000 SV: tải/tìm/lọc/trang, avatar, import, truy vấn và Face. Ghi p50/p95, bộ nhớ, crash/ANR/leak, số dòng, điều kiện mạng; không công bố phần trăm cải thiện khi chưa có baseline so sánh.

## Cần môi trường riêng ngoài máy ảo Android

- [ ] **NOT RUN:** Linux container Python3.12/Gunicorn/gevent/RQ, Redis và PostgreSQL thật. Thử Alembic migration trên bản sao, rollback/backup, concurrent session/result retry và last-Super invariant qua API; SQLite/mock không chứng minh lock PostgreSQL. Không có bảo đảm last-Super khi sửa SQL trực tiếp ngoài service.
- [ ] **NOT RUN:** TLS/proxy/release transport, Redis ACL/internal access, CI trên runner thật. Release hiện chủ động chặn build đến khi có cấu hình khóa ký release riêng; APK debug chưa phải bản phát hành.
- [ ] **MISSING / BLOCKED:** Iris thật cần SDK/license/phần cứng hợp lệ và phần tích hợp còn thiếu. Sau khi có: enrollment/re-enrollment, đồng ý/xác nhận danh tính, mắt trái/phải, chất lượng, trùng, matching thành công/thất bại, USB/ABI/hotplug, offline/gián đoạn, bảo vệ template và audit. Máy ảo và Face không chứng minh các yêu cầu này.

## Ghi kết quả

Đánh từng mục PASS/FAIL/BLOCKED/NOT RUN với bằng chứng thực tế; khi FAIL ghi bước tái hiện và log đã che thông tin. Chỉ đánh PASS sau khi chạy trên đúng bản build. Bàn giao code và headless checks không phải nghiệm thu thiết bị hoặc xác nhận sẵn sàng production.
## Smart Schedule + Sync Center — user device checks (2026-12-10)

All items below are NOT RUN on a device. Use synthetic accounts/students and a test backend; no production writes are requested by this checklist. Headless evidence is separate.

- Open Dashboard as an assigned teacher. Check current class and upcoming class within 60 minutes (including after midnight); overlapping classes must remain individually selectable. Open the full eight-day schedule; a class that ended within ten minutes remains reachable for review/closing. Confirm multi-weekday, Sunday, overnight, semester start/end and malformed schedule handling, including a phone timezone other than Vietnam. Super Admin schedule shows their own teaching assignment only.
- Tap a class: Local opens its existing student list; server mode opens its existing attendance-session screen. Attendance authorization, liveness/anti-spoof and existing time-window rules must still apply. Reassign/remove/change the timetable while the screen is open and verify a stale card cannot open unauthorized attendance.
- Reminders start OFF. Enable in Lịch học thông minh; test notification allow/deny/channel-blocked on Android 13+, app background/restart, reboot and battery saver/Doze. Expect best-effort reminders ten minutes before and at class end, with generic lock-screen content. Delayed/obsolete reminders should be suppressed; class-end reminders never automatically close attendance. A notification may require login first. Verify disabling, logout/account/server/mode/scope switch suppress old work; a new login needs opt-in again.
- In server mode open Trung tâm đồng bộ from Dashboard or overflow menu. With a synthetic test account offline, edit an existing synthetic Student profile through the existing authorized edit form (for example its display name); this exercises real local outbox writes. New online registration and online face check-in remain network-dependent. Compare actual PENDING/FAILED queue counts (records, not students/check-ins) and network state. Tap Đồng bộ ngay offline, then restore Wi-Fi: confirm existing WorkManager waits for connectivity, real server acknowledgements reduce the queue, and counts/history refresh while this screen remains visible. Connecting to Wi-Fi alone does not prove server reachability. Do not simulate an offline attendance acknowledgement or infer that Local group/kiosk daily records become online session results.
- Test unreachable server, expired/revoked staff token, partial upload/failed row, retry, rotation, background/resume and rapid taps. Never display a false zero or success from a connection alone. Local mode must show Local, disable server sync and leave Local records untouched.
- Generate a genuine overlapping Student edit from two test devices. Only owned/enrolled editable Student profiles may appear in review; open the existing editor, review with the other teacher and sync using the existing timestamp-based protocol. No automatic merge, queue deletion or keep-local/keep-server resolution is implemented. Deferred parent dependencies alone must not be labelled confirmed conflicts. Check revoked assignment/deleted student/stale overlap before opening an editor.
- Recent history starts when this feature is installed, holds up to 30 results per server/account/scope (latest 10 shown), and contains metadata only. Verify no other account history, Student token, raw server error, photos or biometric data is visible. Test screen reader, large text, dark/system modes and scroll stability.
