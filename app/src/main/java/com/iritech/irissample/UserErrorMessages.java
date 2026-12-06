package com.iritech.irissample;

/** Only application validation messages are safe to display as error details. */
final class UserErrorMessages {
    private UserErrorMessages() { }

    static String from(Throwable error, String fallback) {
        if (error instanceof StudentCsvReader.EncodingException)
            return "Lỗi import CSV: " + StudentCsvReader.ENCODING_ERROR;
        return fromValidation(error == null ? null : error.getMessage(), fallback);
    }

    static String fromValidation(String message, String fallback) {
        if (message == null) return fallback;
        if (message.startsWith("Khuôn mặt đã tồn tại:")) return "Khuôn mặt đã được đăng ký cho tài khoản khác.";
        if (message.startsWith("File CSV có cột trùng tên: ")) return message;
        switch (message) {
            case "Thiếu mã hoặc tên sinh viên":
            case "Mã sinh viên trống":
            case "Mã sinh viên đã tồn tại":
            case "Email không hợp lệ":
            case "Email đã được sử dụng":
            case "Số điện thoại phải gồm 10 chữ số, bắt đầu bằng 0":
            case "Sinh viên không tồn tại":
            case "Sinh viên không còn tồn tại":
            case "Khuôn mặt không khớp với sinh viên hiện tại":
            case "Khuôn mặt không khớp với tài khoản hiện tại":
            case "Không thể đọc ảnh":
            case "Không thể tạo thư mục ảnh":
            case "File CSV rỗng":
            case "Thiếu cột student_id hoặc full_name":
            case "CSV sai định dạng":
            case "CSV thiếu dấu ngoặc kép":
            case StudentCsvParser.TOO_MANY_ROWS:
            case StudentCsvParser.LINE_TOO_LONG:
            case StudentCsvParser.DOCUMENT_TOO_LARGE:
                return message;
            default:
                return fallback;
        }
    }
}
