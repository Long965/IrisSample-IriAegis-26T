package com.iritech.irissample;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.MalformedJsonException;
import com.iritech.irissample.network.ApiError;

import java.io.EOFException;
import java.net.SocketTimeoutException;

import retrofit2.Response;

/** Only application validation messages are safe to display as error details. */
final class UserErrorMessages {
    static final String PASSWORD_RESET_SERVER_URL = "Hãy kiểm tra địa chỉ trong Cấu hình máy chủ.";
    private static final String PASSWORD_RESET_BAD_RESPONSE = "Phản hồi đặt lại mật khẩu từ máy chủ không hợp lệ.";
    private static final String RESET_REQUEST_FAILED =
            "Máy chủ chưa thể gửi email đặt lại mật khẩu. Vui lòng thử lại sau.";
    private static final String RESET_FAILED = "Máy chủ chưa thể đặt lại mật khẩu. Vui lòng thử lại sau.";

    private UserErrorMessages() { }

    static String passwordResetError(Response<JsonObject> response, boolean requestingToken) {
        if (response.isSuccessful()) {
            JsonObject body = response.body();
            JsonElement message = body == null ? null : body.get("message");
            if (response.code() == 200 && message != null && message.isJsonPrimitive()
                    && message.getAsJsonPrimitive().isString() && !message.getAsString().trim().isEmpty()) {
                return null;
            }
            return PASSWORD_RESET_BAD_RESPONSE;
        }
        switch (ApiError.code(response)) {
            case "EMAIL_NOT_CONFIGURED":
                return "Máy chủ chưa cấu hình gửi email đặt lại mật khẩu.";
            case "EMAIL_SEND_FAILED":
            case "RESET_REQUEST_FAILED":
                return RESET_REQUEST_FAILED;
            case "RESET_FAILED":
                return RESET_FAILED;
            case "RATE_LIMITED":
                return "Quá nhiều yêu cầu. Vui lòng thử lại sau.";
            case "INVALID_RESET_CODE":
            case "INVALID_RESET_TOKEN":
                return "Mã đặt lại mật khẩu không đúng, đã hết hạn hoặc đã được sử dụng. "
                        + "Hãy quay lại để sửa mã hoặc yêu cầu mã mới.";
            case "INVALID_PASSWORD":
                return "Mật khẩu mới không hợp lệ. Hãy nhập ít nhất 6 ký tự.";
            case "PASSWORD_MISMATCH":
                return "Mật khẩu xác nhận không khớp.";
            case "VALIDATION_ERROR":
                return requestingToken ? "Email không hợp lệ." : "Hãy kiểm tra email, mã và mật khẩu đã nhập.";
            case "INVALID_JSON":
                return "Máy chủ không đọc được dữ liệu đặt lại mật khẩu. Vui lòng thử lại.";
        }
        int status = response.code();
        if (status == 404 || status == 405) {
            return "Máy chủ đã chọn không hỗ trợ API đặt lại mật khẩu. " + PASSWORD_RESET_SERVER_URL;
        }
        if (status == 429) return "Quá nhiều yêu cầu. Vui lòng thử lại sau.";
        if (status >= 500) return requestingToken ? RESET_REQUEST_FAILED : RESET_FAILED;
        if (status == 422) return "Dữ liệu đặt lại mật khẩu không hợp lệ. Hãy kiểm tra thông tin đã nhập.";
        return requestingToken ? "Không thể yêu cầu mã. Vui lòng thử lại."
                : "Không thể đặt lại mật khẩu. Vui lòng thử lại.";
    }

    /** Message for a failed /email/report or /email/account-notification call, by contract error code. */
    static String emailError(Response<?> response) {
        switch (ApiError.code(response)) {
            case "EMAIL_NOT_CONFIGURED":
                return "Máy chủ chưa cấu hình gửi email.";
            case "EMAIL_SEND_FAILED":
                return "Máy chủ không gửi được email. Vui lòng thử lại sau.";
            case "FORBIDDEN":
                return "Tài khoản không có quyền gửi email này.";
            case "ACCOUNT_NOT_SYNCED":
                return "Tài khoản chưa đồng bộ với máy chủ.";
            case "RECIPIENTS_CHANGED":
                return "Danh sách người nhận đã thay đổi. Hãy kiểm tra lại trước khi gửi.";
            case "NO_RECIPIENTS":
                return "Môn học chưa có người nhận nào được chọn trên máy chủ.";
            case "SUBJECT_NOT_FOUND":
                return "Máy chủ không có môn học này. Hãy đồng bộ rồi thử lại.";
            case "JOB_NOT_FOUND":
                return "Máy chủ không còn tác vụ gửi báo cáo này.";
            case "VALIDATION_ERROR":
                return "Người nhận hoặc nội dung email không hợp lệ.";
            case "INVALID_TOKEN":
            case "MISSING_TOKEN":
            case "UNAUTHORIZED":
                return "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.";
        }
        int status = response.code();
        if (status == 401) return "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.";
        if (status == 404 || status == 405) return "Máy chủ đã chọn không hỗ trợ API gửi email.";
        if (status >= 500) return "Máy chủ không gửi được email. Vui lòng thử lại sau.";
        return "Không thể gửi email báo cáo. Vui lòng thử lại.";
    }

    /** Message for a failed /subjects/{id}/email-recipients call. */
    static String recipientError(String code, int status) {
        switch (code == null ? "" : code) {
            case "EMAIL_RECIPIENT_CONFLICT":
                return "Email này đã có trong danh sách người nhận trên máy chủ.";
            case "EMAIL_RECIPIENT_NOT_FOUND":
                return "Người nhận không còn trên máy chủ.";
            case "SUBJECT_NOT_FOUND":
                return "Máy chủ không có môn học này. Hãy đồng bộ rồi thử lại.";
            case "FORBIDDEN":
                return "Tài khoản không có quyền quản lý người nhận báo cáo.";
            case "VALIDATION_ERROR":
                return "Email người nhận không hợp lệ.";
            case "INVALID_TOKEN":
            case "MISSING_TOKEN":
            case "UNAUTHORIZED":
                return "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.";
            case "NETWORK_ERROR":
                return "Không kết nối được máy chủ.";
        }
        if (status == 401) return "Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.";
        if (status == 404 || status == 405) return "Máy chủ đã chọn không hỗ trợ API người nhận báo cáo.";
        return "Máy chủ không xử lý được yêu cầu người nhận. Vui lòng thử lại.";
    }

    static String passwordResetFailure(Throwable failure) {
        if (failure instanceof SocketTimeoutException) {
            return "Máy chủ phản hồi quá chậm. Vui lòng thử lại.";
        }
        if (failure instanceof RuntimeException || failure instanceof MalformedJsonException
                || failure instanceof EOFException) {
            return PASSWORD_RESET_BAD_RESPONSE;
        }
        return "Không kết nối được máy chủ. Hãy kiểm tra kết nối mạng và thử lại.";
    }

    static String from(Throwable error, String fallback) {
        if (error instanceof ScheduleConflictGuard.Conflict) return error.getMessage();
        if (error instanceof StudentCsvReader.EncodingException)
            return "Lỗi nhập CSV: " + StudentCsvReader.ENCODING_ERROR;
        return fromValidation(error == null ? null : error.getMessage(), fallback);
    }

    static String fromValidation(String message, String fallback) {
        if (message == null) return fallback;
        if (message.startsWith("Khuôn mặt đã tồn tại:")) return "Khuôn mặt đã được đăng ký cho tài khoản khác.";
        if (message.startsWith("Khuôn mặt trùng với giảng viên ")
                || message.startsWith("Khuôn mặt trùng với sinh viên ")) return message;
        if (message.startsWith("Tệp CSV có cột trùng tên: ")) return message;
        switch (message) {
            case StudentValidation.NAME_LETTER_REQUIRED:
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
            case "Tệp CSV rỗng":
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
