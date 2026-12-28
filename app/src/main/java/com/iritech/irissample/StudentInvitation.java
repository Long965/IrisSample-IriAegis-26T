package com.iritech.irissample;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

final class StudentInvitation {
    static final String SENT = "Đã tạo tài khoản và gửi email cho sinh viên.";
    static final String UNCONFIRMED = "Đã lưu hồ sơ. Máy chủ chưa xác nhận gửi email. Hãy nhờ quản trị viên kiểm tra.";
    static final String NO_DOB = "Đã lưu hồ sơ. Cần ngày sinh hợp lệ để cấp tài khoản.";
    static final String NO_EMAIL = "Đã lưu hồ sơ. Cần bổ sung email để cấp tài khoản.";
    static final String PENDING = "Đã lưu hồ sơ. Đang yêu cầu cấp tài khoản và gửi email.";
    private StudentInvitation() {}

    static String message(JsonObject result) {
        // Only legacy servers omit this field. Never provision twice on a partial success.
        if (result == null || !result.has("invitation_status")) return ServerFaceRequest.REGISTRATION_SUCCESS;
        JsonElement status = result.get("invitation_status");
        if (!status.isJsonPrimitive() || !status.getAsJsonPrimitive().isString()) return UNCONFIRMED;
        switch (status.getAsString()) {
            case "sent": return SENT;
            case "mail_failed": return "Đã tạo tài khoản nhưng gửi email lỗi. Liên hệ quản trị viên.";
            case "invalid_dob": return NO_DOB;
            case "no_email": return NO_EMAIL;
            case "conflict": return "Đã lưu hồ sơ. Tài khoản hoặc email đã tồn tại.";
            case "not_configured": return "Đã lưu hồ sơ. Máy chủ chưa cấu hình gửi email.";
            case "failed": return "Đã lưu hồ sơ. Hãy nhờ quản trị viên kiểm tra tài khoản.";
            default: return UNCONFIRMED;
        }
    }
}
