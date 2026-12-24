package com.iritech.irissample;

/** Tên tiếng Việt cho các mã trong nhật ký; mã lạ thì giữ nguyên để không mất thông tin. */
final class AuditLabels {
    private AuditLabels() { }

    static String of(String code) {
        switch (code) {
            case "DATABASE_BACKUP": return "Sao lưu dữ liệu";
            case "DATABASE_RESTORE": return "Khôi phục dữ liệu";
            case "DATABASE_BACKUP_DELETE": return "Xóa bản sao lưu";
            case "DATABASE_BACKUP_DELETE_ALL": return "Xóa tất cả bản sao lưu";
            case "DATABASE_BACKUP_EXPORT": return "Lưu bản sao lưu ra ngoài";
            case "DATABASE_BACKUP_IMPORT": return "Nhập bản sao lưu";
            case "SESSION_REPORT_EXPORT": return "Xuất báo cáo buổi học";
            case "TEACHER_REPORT_EXPORT": return "Xuất báo cáo giảng viên";
            case "STUDENT_ROSTER_EXPORT": return "Xuất danh sách sinh viên";
            case "STUDENT_TEMPLATE_EXPORT": return "Lưu tệp mẫu sinh viên";
            case "LEGACY_ATTENDANCE_EXPORT": return "Xuất điểm danh ra CSV";
            case "LEGACY_ATTENDANCE_ATTACHMENT_PREPARE": return "Tạo tệp điểm danh gửi email";
            case "ATTENDANCE_PDF_EXPORT": return "Xuất điểm danh ra PDF";
            case "REPORT_CHECKSUM_EXPORT": return "Xuất mã kiểm tra báo cáo";
            case "ATTENDANCE_GRADE_CSV_EXPORT": return "Xuất điểm chuyên cần";
            case "STUDENT_CREATE": return "Thêm sinh viên";
            case "STUDENT_UPDATE": return "Sửa sinh viên";
            case "STUDENT_ENROLL": return "Ghi danh sinh viên";
            case "STUDENT_DISABLE": return "Ngừng sinh viên";
            case "STUDENT_UNENROLL": return "Xóa sinh viên khỏi môn";
            case "LEGACY_ATTENDANCE_RECORD": return "Điểm danh";
            case "ADMIN_CREATE": return "Thêm giảng viên";
            case "ADMIN_UPDATE": return "Sửa giảng viên";
            case "ADMIN_DELETE": return "Xóa giảng viên";
            case "STUDENT_FACE_SAVE": return "Lưu khuôn mặt sinh viên";
            case "STUDENT_FACE_DELETE": return "Xóa khuôn mặt sinh viên";
            case "ADMIN_FACE_SAVE": return "Lưu khuôn mặt giảng viên";
            case "ADMIN_FACE_DELETE": return "Xóa khuôn mặt giảng viên";
            case "SUBJECT_CREATE": return "Thêm môn học";
            case "SUBJECT_UPDATE": return "Sửa môn học";
            case "SUBJECT_ASSIGN": return "Phân công giảng viên";
            case "SUBJECT_DELETE": return "Xóa môn học";
            case "EXCEPTION_SUBMIT": return "Gửi trường hợp ngoại lệ";
            case "EXCEPTION_APPROVE": return "Duyệt trường hợp ngoại lệ";
            case "EXCEPTION_REJECT": return "Từ chối trường hợp ngoại lệ";
            case "STARTED": return "Bắt đầu";
            case "SUCCESS": return "Thành công";
            case "FAILURE": return "Thất bại";
            case "DATABASE": return "Dữ liệu";
            case "ATTENDANCE_DATABASE": return "Toàn bộ dữ liệu điểm danh";
            case "SUBJECT": return "Môn học";
            case "STUDENT_DIRECTORY": return "Sinh viên";
            case "ALL_STUDENTS": return "Tất cả";
            case "TEMPLATE": return "Tệp mẫu";
            case "STUDENT_CSV": return "Danh sách sinh viên";
            default: return code;
        }
    }
}
