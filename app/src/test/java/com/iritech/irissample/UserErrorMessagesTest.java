package com.iritech.irissample;

import com.google.gson.JsonObject;
import java.net.ConnectException;
import java.net.SocketTimeoutException;
import okhttp3.ResponseBody;
import org.junit.Test;
import retrofit2.Response;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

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

    @Test public void emailErrorsFollowContractCodesInBothBodyShapes() {
        assertEquals("Máy chủ chưa cấu hình gửi email.", UserErrorMessages.emailError(resetError(503, "EMAIL_NOT_CONFIGURED")));
        assertEquals("Tài khoản không có quyền gửi email này.", UserErrorMessages.emailError(resetError(403, "FORBIDDEN")));
        assertEquals("Người nhận hoặc nội dung email không hợp lệ.", UserErrorMessages.emailError(resetError(422, "VALIDATION_ERROR")));
        assertEquals("Phiên đăng nhập đã hết hạn. Hãy đăng nhập lại.", UserErrorMessages.emailError(Response.error(401,
                ResponseBody.create(null, "{\"error\":\"INVALID_TOKEN\",\"message\":\"x\"}"))));
        assertEquals("Máy chủ không gửi được email. Vui lòng thử lại sau.", UserErrorMessages.emailError(
                Response.error(502, ResponseBody.create(null, "<html></html>"))));
    }

    @Test public void recoveryDistinguishesConfigurationDeliveryAndInvalidToken() {
        assertEquals("Máy chủ chưa cấu hình gửi email đặt lại mật khẩu.",
                UserErrorMessages.passwordResetError(resetError(503, "EMAIL_NOT_CONFIGURED"), true));
        assertEquals("Máy chủ chưa thể gửi email đặt lại mật khẩu. Vui lòng thử lại sau.",
                UserErrorMessages.passwordResetError(resetError(503, "RESET_REQUEST_FAILED"), true));
        assertTrue(UserErrorMessages.passwordResetError(resetError(400, "INVALID_RESET_TOKEN"), false)
                .contains("đã hết hạn hoặc đã được sử dụng"));
        assertEquals("Quá nhiều yêu cầu. Vui lòng thử lại sau.",
                UserErrorMessages.passwordResetError(resetError(429, "RATE_LIMITED"), true));
        assertEquals("Máy chủ chưa thể đặt lại mật khẩu. Vui lòng thử lại sau.",
                UserErrorMessages.passwordResetError(
                        Response.error(502, ResponseBody.create(null, "<html>Bad gateway</html>")), false));
    }

    @Test public void recoveryHandlesContractValidationAndServerFailures() {
        assertEquals("Email không hợp lệ.",
                UserErrorMessages.passwordResetError(resetError(422, "VALIDATION_ERROR"), true));
        assertTrue(UserErrorMessages.passwordResetError(resetError(422, "VALIDATION_ERROR"), false)
                .contains("kiểm tra email, mã và mật khẩu"));
        assertTrue(UserErrorMessages.passwordResetError(resetError(422, "INVALID_PASSWORD"), false)
                .contains("ít nhất 6 ký tự"));
        assertEquals("Mật khẩu xác nhận không khớp.",
                UserErrorMessages.passwordResetError(resetError(422, "PASSWORD_MISMATCH"), false));
        assertTrue(UserErrorMessages.passwordResetError(resetError(400, "INVALID_JSON"), false)
                .contains("không đọc được dữ liệu"));
        assertEquals("Máy chủ chưa thể đặt lại mật khẩu. Vui lòng thử lại sau.",
                UserErrorMessages.passwordResetError(resetError(500, "RESET_FAILED"), false));
        assertTrue(UserErrorMessages.passwordResetError(resetError(404, "UNKNOWN"), true)
                .contains("không hỗ trợ API đặt lại mật khẩu"));
        assertTrue(UserErrorMessages.passwordResetFailure(new SocketTimeoutException()).contains("phản hồi quá chậm"));
        assertTrue(UserErrorMessages.passwordResetFailure(new ConnectException()).contains("kết nối mạng"));
    }

    @Test public void recoveryRequiresHttp200AndStringMessage() {
        JsonObject body = new JsonObject();
        body.addProperty("message", 1);
        assertTrue(UserErrorMessages.passwordResetError(Response.success(body), true).contains("không hợp lệ"));
        body.addProperty("message", "OK");
        assertTrue(UserErrorMessages.passwordResetError(Response.success(201, body), false).contains("không hợp lệ"));
        assertNull(UserErrorMessages.passwordResetError(Response.success(body), false));
    }

    private static Response<JsonObject> resetError(int status, String code) {
        return Response.error(status, ResponseBody.create(null, "{\"error\":{\"code\":\"" + code + "\"}}"));
    }
}
