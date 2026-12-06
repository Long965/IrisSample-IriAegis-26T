package com.iritech.irissample;

import okhttp3.ResponseBody;
import org.junit.Test;
import retrofit2.Response;
import static org.junit.Assert.assertEquals;

public class UserErrorMessagesTest {
    @Test public void preservesValidationAndDuplicateHeaders() {
        assertEquals("Email không hợp lệ", UserErrorMessages.from(
                new IllegalArgumentException("Email không hợp lệ"), "Không thể lưu"));
        assertEquals("File CSV có cột trùng tên: full_name", UserErrorMessages.from(
                new IllegalArgumentException("File CSV có cột trùng tên: full_name"), "Không thể nhập"));
    }

    @Test public void hidesTechnicalDetailsAndHandlesMissingMessages() {
        assertEquals("Không thể lưu", UserErrorMessages.from(new Exception("SQL constraint failed"), "Không thể lưu"));
        assertEquals("Không thể lưu", UserErrorMessages.from(new Exception(), "Không thể lưu"));
        assertEquals("Không thể lưu", UserErrorMessages.from(null, "Không thể lưu"));
    }

    @Test public void recoveryDistinguishesConfigurationDeliveryAndInvalidCode() {
        assertEquals("Máy chủ chưa cấu hình gửi email đặt lại mật khẩu.",
                UserErrorMessages.passwordReset(resetError(503, "EMAIL_NOT_CONFIGURED"), "fallback"));
        assertEquals("Máy chủ không gửi được email đặt lại mật khẩu. Vui lòng thử lại.",
                UserErrorMessages.passwordReset(resetError(503, "EMAIL_SEND_FAILED"), "fallback"));
        assertEquals("Mã không hợp lệ hoặc đã hết hạn",
                UserErrorMessages.passwordReset(resetError(400, "INVALID_RESET_CODE"), "fallback"));
        assertEquals("Quá nhiều yêu cầu. Vui lòng thử lại sau.",
                UserErrorMessages.passwordReset(resetError(429, "RATE_LIMITED"), "fallback"));
        assertEquals("fallback", UserErrorMessages.passwordReset(
                Response.error(502, ResponseBody.create(null, "<html>Bad gateway</html>")), "fallback"));
    }

    private static Response<?> resetError(int status, String code) {
        return Response.error(status, ResponseBody.create(null, "{\"error\":{\"code\":\"" + code + "\"}}"));
    }
}
