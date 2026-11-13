"""Create the team handoff report for the Group 1 / Group 2 integration."""

from pathlib import Path

from docx import Document
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml import OxmlElement
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor


OUTPUT = Path(__file__).with_name("Bao-cao-chi-tiet-tich-hop-Nhom-1-Nhom-2.docx")
doc = Document()
section = doc.sections[0]
section.top_margin = Cm(2.1)
section.bottom_margin = Cm(1.9)
section.left_margin = Cm(2.25)
section.right_margin = Cm(2.25)

styles = doc.styles
styles["Normal"].font.name = "Arial"
styles["Normal"].font.size = Pt(10.5)
styles["Normal"].paragraph_format.space_after = Pt(5)
for name, size in (("Title", 19), ("Heading 1", 14), ("Heading 2", 11.5)):
    styles[name].font.name = "Arial"
    styles[name].font.size = Pt(size)
    styles[name].font.color.rgb = RGBColor(17, 70, 94)


def p(text="", *, bold_prefix=None, style=None):
    paragraph = doc.add_paragraph(style=style)
    if bold_prefix and text.startswith(bold_prefix):
        paragraph.add_run(bold_prefix).bold = True
        paragraph.add_run(text[len(bold_prefix):])
    else:
        paragraph.add_run(text)
    return paragraph


def bullet(text):
    return p(text, style="List Bullet")


def number(text):
    return p(text, style="List Number")


def table(headers, rows, widths=None):
    t = doc.add_table(rows=1, cols=len(headers))
    t.style = "Table Grid"
    t.alignment = WD_TABLE_ALIGNMENT.CENTER
    for i, header in enumerate(headers):
        cell = t.rows[0].cells[i]
        cell.text = header
        for run in cell.paragraphs[0].runs:
            run.bold = True
            run.font.color.rgb = RGBColor(255, 255, 255)
        shade = OxmlElement("w:shd")
        shade.set(qn("w:fill"), "145779")
        cell._tc.get_or_add_tcPr().append(shade)
    for row in rows:
        cells = t.add_row().cells
        for i, value in enumerate(row):
            cells[i].text = str(value)
    if widths:
        for row in t.rows:
            for i, width in enumerate(widths):
                row.cells[i].width = Cm(width)
    doc.add_paragraph()
    return t


title = doc.add_paragraph(style="Title")
title.alignment = WD_ALIGN_PARAGRAPH.CENTER
title.add_run("BÁO CÁO TÍCH HỢP NHÓM 1 VÀ NHÓM 2")
subtitle = doc.add_paragraph()
subtitle.alignment = WD_ALIGN_PARAGRAPH.CENTER
subtitle.add_run("Backend Flask + PostgreSQL ↔ ứng dụng Android + SQLite tạm").bold = True
date = doc.add_paragraph("Cập nhật: 13/11/2026  |  Dùng để trao đổi trong nhóm")
date.alignment = WD_ALIGN_PARAGRAPH.CENTER

doc.add_heading("1. Đọc nhanh trong một phút", level=1)
p("Nhóm 1 phụ trách backend và PostgreSQL. Nhóm 2 phụ trách ứng dụng Android. Hai bên đã nối với nhau bằng REST API: app gửi/nhận JSON qua backend; chỉ backend truy cập PostgreSQL.")
diagram = p("[Máy A: App + SQLite]  →  [REST API / Backend]  →  [PostgreSQL chung]  →  [REST API]  →  [Máy B: App + SQLite]")
diagram.alignment = WD_ALIGN_PARAGRAPH.CENTER
diagram.runs[0].bold = True
p("Trong Server Mode, PostgreSQL là nơi lưu dữ liệu chung. SQLite trên mỗi điện thoại chỉ giúp mở màn hình nhanh, dùng tạm khi mất mạng và giữ các thay đổi đang chờ gửi. Một thay đổi chỉ xuất hiện trên máy khác sau khi backend đã nhận và máy đó kéo dữ liệu mới về.")
table(
    ["Phần", "Nằm ở đâu", "Vai trò"],
    [
        ("Nhóm 1", "backend/", "Flask API, PostgreSQL/pgvector, Redis và worker"),
        ("Nhóm 2 đã tích hợp", "android/", "Ứng dụng Android có Server Mode, SQLite và đồng bộ"),
        ("Bản app khác", "app/ ở gốc", "Không phải bản Android đã nối backend; không có mục Cấu hình máy chủ"),
    ],
)

doc.add_heading("2. Trước và sau khi tích hợp", level=1)
table(
    ["Trước", "Sau"],
    [
        ("Android lưu dữ liệu vào SQLite riêng trên từng máy; backend có PostgreSQL với cấu trúc khác.",
         "Android gọi REST API để gửi thay đổi lên PostgreSQL và kéo dữ liệu chung về SQLite tạm."),
        ("Dữ liệu của máy A không tự xuất hiện trên máy B.",
         "Khi backend nhận thay đổi, máy B có thể kéo về; màn hình danh sách đang mở kiểm tra mỗi 30 giây."),
        ("Chưa có một đường đăng nhập và đồng bộ thống nhất.",
         "Server Mode dùng JWT, tự làm mới token khi gặp 401 và chạy đồng bộ sau đăng nhập."),
    ],
)
p("Hai cơ sở dữ liệu không cần có schema giống hệt nhau. API chuyển các trường nghiệp vụ cần chia sẻ giữa hai bên. App không chứa tên đăng nhập/mật khẩu PostgreSQL.")

doc.add_heading("3. Dữ liệu chạy như thế nào?", level=1)
doc.add_heading("Ví dụ: máy A thêm môn học", level=2)
for step in (
    "Máy A ghi môn học vào SQLite và tạo một việc chờ gửi trong sync_outbox.",
    "App gọi POST /api/v1/sync/push, gửi JSON kèm JWT đến backend.",
    "Backend kiểm tra dữ liệu, ghi vào PostgreSQL và trả kết quả; việc chờ gửi được đánh dấu xong.",
    "Máy B đang mở danh sách môn học hỏi GET /api/v1/sync/status mỗi 30 giây. Khi có seq mới, máy B gọi /sync/pull, cập nhật SQLite và tải lại danh sách.",
):
    number(step)
doc.add_heading("Nếu mất mạng", level=2)
p("Người dùng vẫn thấy thay đổi trong SQLite của chính máy mình. Việc đó còn ở trạng thái chờ gửi hoặc lỗi; máy khác chưa thấy. Khi có mạng, app gửi lại. Màn hình chính hiển thị số việc chờ/lỗi, và nút Đồng bộ ngay có thể thử lại.")
doc.add_heading("Khi mới chuyển sang Server Mode", level=2)
p("Dữ liệu SQLite cũ được đưa vào hàng đợi đúng một lần. Các lần đăng nhập hoặc bấm Đồng bộ sau đó chỉ gửi thay đổi mới, tránh đẩy lại dữ liệu cũ và ghi đè PostgreSQL. Khi đổi sang URL server khác, app kiểm tra việc chưa gửi, xóa cache của server cũ, đặt lại con trỏ kéo dữ liệu và yêu cầu đăng nhập lại.")

doc.add_heading("4. Sáu bảng dùng chung", level=1)
table(
    ["Bảng", "Ý nghĩa dễ hiểu", "Cách ghép dữ liệu / lưu ý"],
    [
        ("admin", "Tài khoản quản trị", "Dùng admin_id hoặc email; phải có tài khoản server để đăng nhập. Mật khẩu không đi qua sync."),
        ("subjects", "Môn học", "Ghép bằng subject_id."),
        ("students", "Sinh viên", "Ghép bằng student_id; không gửi mật khẩu điểm danh hoặc vector khuôn mặt."),
        ("enrollments", "Sinh viên đăng ký môn", "Ghép bằng student_id + subject_id; cần có sinh viên và môn trước."),
        ("checkin_history", "Lịch sử điểm danh", "Ghép bằng UUID; ID tự tăng riêng ở mỗi database."),
        ("email_recipients", "Người nhận email báo cáo", "Ghép bằng subject_id + email_address."),
    ],
)
p("Thứ tự đẩy dữ liệu: admin → subjects → students → enrollments → checkin_history → email_recipients. Thứ tự này giúp các bản ghi liên quan có dữ liệu cha trước.")
p("Không sao chép nguyên database. Nội dung file ảnh, mật khẩu, token, reset token và vector sinh trắc học không nằm trong đồng bộ sáu bảng. photo_path chỉ là đường dẫn chữ, không chuyển file ảnh.")

doc.add_heading("5. Những chỗ đã sửa và nối giữa hai nhóm", level=1)
doc.add_heading("Ở backend Nhóm 1", level=2)
for item in (
    "Dùng Flask API làm cửa duy nhất để Android đọc/ghi PostgreSQL; các API đăng nhập, làm mới JWT và đồng bộ được nối với app.",
    "Nhận dữ liệu sáu bảng từ Android, xử lý khác biệt về UUID, khóa nghiệp vụ, thời gian cập nhật và quan hệ giữa các bảng.",
    "Sửa thao tác xóa: Android có thể gửi DELETE chỉ kèm UUID; server xóa mềm và gửi thông tin xóa cho máy khác khi pull.",
    "Bỏ lỗi đăng nhập bằng chính chuỗi SHA-256 của mật khẩu. Android vẫn gửi mật khẩu người dùng nhập qua API; backend kiểm tra hash lưu trong DB.",
):
    bullet(item)
doc.add_heading("Ở Android Nhóm 2", level=2)
for item in (
    "Màn hình Cấu hình máy chủ có URL Flask, Standalone/Server, Kiểm tra kết nối, Đồng bộ ngay và công tắc tự động đồng bộ 15 phút/lần.",
    "Đồng bộ ngay sau đăng nhập, thêm/sửa/xóa môn học hoặc sinh viên, nhập CSV và ghi điểm danh. Khi app trở lại màn hình trước, app cũng yêu cầu làm mới dữ liệu.",
    "Danh sách môn học và sinh viên đang mở kiểm tra /sync/status mỗi 30 giây; khi có thay đổi thì kéo về và tải lại giao diện.",
    "Chỉ nhập dữ liệu SQLite cũ một lần; hiển thị việc chờ/lỗi, cho phép thử lại và không trộn cache của hai server khác nhau.",
    "Khởi tạo TokenAuthenticator để thử làm mới JWT khi API trả 401.",
):
    bullet(item)

doc.add_heading("6. Mục trong ảnh bạn gửi có ở đâu?", level=1)
p("Có trong bản app đã tích hợp tại android/. Tại trang Đăng nhập, bấm Cấu hình máy chủ; sau khi vào trang chính có thêm mục Cấu hình máy chủ trong menu. APK cuối đã được kiểm tra trực tiếp phần manifest và layout đóng gói, có đủ các nút, ô và công tắc trong ảnh.")
p("Dòng Server Mode trong bản mới ghi: “Server Mode (PostgreSQL qua API, SQLite tạm)”. Đây là cách gọi rõ hơn so với ảnh cũ “SQLite + Flask”; chức năng kết nối vẫn là trang đó.")
p("Lưu ý quan trọng: nếu mở dự án ở thư mục gốc và chạy app/ thì sẽ không thấy mục này. Hãy mở android/ trong Android Studio và chạy APK của dự án đó.")

doc.add_heading("7. Đã kiểm tra được gì?", level=1)
table(
    ["Hạng mục", "Kết quả", "Bằng chứng / giới hạn"],
    [
        ("Backend và PostgreSQL", "ĐẠT", "API, PostgreSQL, Redis, worker chạy; /health trả HTTP 200."),
        ("Test backend", "ĐẠT", "81/81 test pass, không còn xfail."),
        ("Test và build Android", "ĐẠT", "33/33 unit test pass; assembleDebug tạo APK thành công."),
        ("Luồng đồng bộ API ↔ app", "ĐÃ KIỂM TRA", "Trước bản sửa cuối: đã thử server → emulator, app → server, 6 bảng và xóa mềm."),
        ("Có màn hình như ảnh trong APK", "ĐẠT Ở MỨC APK", "Manifest và layout của APK chứa đủ mục; chưa chụp lại màn hình trên APK cuối."),
        ("Hai điện thoại thật", "CHƯA THỬ", "Chưa có hai thiết bị để đo thực tế chu kỳ 30 giây."),
    ],
)
p("Emulator trên máy kiểm tra bị ANR ở nhiều tiến trình hệ thống và mất kết nối khi thử mở màn hình ở bản cuối. Vì vậy không ghi nhận bước kiểm tra trực tiếp giao diện là đã pass, dù APK đã chứa đầy đủ màn hình.")

doc.add_heading("8. Cách cả nhóm chạy lại", level=1)
doc.add_heading("Nhóm 1: bật server", level=2)
for step in (
    "Trong backend/, tạo .env từ .env.example và đặt mật khẩu PostgreSQL cùng SECRET_KEY riêng.",
    "Chạy docker compose up -d --build; chạy migration bằng flask db upgrade và seed_admin.py.",
    "Mở http://localhost:5000/health; nếu có {\"status\":\"healthy\"} là backend đã lên.",
):
    number(step)
doc.add_heading("Nhóm 2: chạy app", level=2)
for step in (
    "Mở android/ trong Android Studio, dùng JDK 17. Không mở app/ ở gốc cho bài tích hợp này.",
    "Vào Cấu hình máy chủ. Emulator cùng máy dùng http://10.0.2.2:5000/; điện thoại thật dùng IP LAN của máy backend và cổng 5000.",
    "Bấm Kiểm tra kết nối, lưu URL, chọn Server Mode, đăng nhập bằng tài khoản đã seed rồi bấm Đồng bộ ngay nếu cần.",
):
    number(step)
doc.add_heading("Nghiệm thu máy A và máy B", level=2)
for step in (
    "Cho hai máy kết nối cùng backend, đăng nhập Server Mode và mở danh sách môn học trên máy B.",
    "Tạo hoặc sửa một môn học trên máy A; xác nhận bản ghi xuất hiện trong PostgreSQL và máy B cập nhật trong chu kỳ hỏi 30 giây.",
    "Lặp lại với sinh viên, xóa và điểm danh; thử mất mạng để thấy việc chờ gửi, rồi nối mạng và kiểm tra gửi lại.",
):
    number(step)

doc.add_heading("9. Việc cần nhớ khi bàn giao", level=1)
for item in (
    "Mã tích hợp và báo cáo hiện nằm trong workspace này, chưa commit/push lên GitHub. Hai nhóm cần thống nhất nhánh nhận mã trước khi bàn giao chính thức.",
    "Mỗi máy phải trỏ đúng một URL backend; URL 10.0.2.2 chỉ dùng cho emulator trên cùng máy. Điện thoại thật phải dùng IP LAN mà điện thoại truy cập được.",
    "Chu kỳ 30 giây chỉ áp dụng khi đang mở danh sách môn học/sinh viên. Đồng bộ nền của WorkManager chạy theo chu kỳ 15 phút; khi có thao tác ghi app cũng yêu cầu đồng bộ ngay.",
    "Môi trường kiểm tra dùng HTTP cục bộ; khi triển khai ngoài mạng tin cậy cần cấu hình HTTPS. Dữ liệu thử nghiệm hiện nằm trong PostgreSQL cục bộ, không phải dữ liệu thật.",
):
    bullet(item)

doc.add_heading("10. File để nhóm tự xem mã", level=1)
table(
    ["Nơi xem", "Chức năng chính"],
    [
        ("backend/server/app/routes.py", "API đăng nhập, danh sách và các endpoint đồng bộ"),
        ("backend/server/app/auth.py", "Kiểm tra mật khẩu và JWT"),
        ("backend/server/app/repositories/sync_repository.py", "Ghi/đọc thay đổi sáu bảng trong PostgreSQL"),
        ("android/app/src/main/java/com/iritech/irissample/ServerSettingsActivity.java", "Trang Cấu hình máy chủ"),
        ("android/app/src/main/java/com/iritech/irissample/DatabaseHelper.java", "SQLite, hàng đợi và cache"),
        ("android/app/src/main/java/com/iritech/irissample/sync/", "REST API, JWT và WorkManager đồng bộ"),
        ("docs/integration-backend-android.md", "Hướng dẫn kỹ thuật và lệnh chạy chi tiết"),
    ],
)

footer = section.footer.paragraphs[0]
footer.alignment = WD_ALIGN_PARAGRAPH.CENTER
footer.add_run("Tích hợp Nhóm 1 + Nhóm 2  |  13/11/2026")

doc.save(OUTPUT)
print(OUTPUT)
