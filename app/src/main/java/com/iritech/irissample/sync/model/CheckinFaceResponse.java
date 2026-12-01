package com.iritech.irissample.sync.model;

import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

/**
 * DTO Model cho phản hồi từ API điểm danh bằng khuôn mặt (POST /api/v1/attendance/face)
 * Hỗ trợ đồng thời cả Hợp đồng OpenAPI (matched) lẫn cấu trúc thực tế của Server (created, checkin object).
 */
public class CheckinFaceResponse {
    @SerializedName(value = "matched", alternate = {"is_matched", "match", "success"})
    private JsonElement matched;

    @SerializedName("created")
    private Boolean created;

    @SerializedName("status")
    private String status;

    @SerializedName(value = "student_id", alternate = {"id"})
    private String studentId;

    @SerializedName("checkin")
    private CheckinDetail checkin;

    @SerializedName("student_name")
    private String studentName;

    @SerializedName("message")
    private String message;

    @SerializedName("error")
    private ErrorDetail error;

    public static class CheckinDetail {
        @SerializedName("student_id")
        private String studentId;

        public String getStudentId() { return studentId; }
    }

    public static class ErrorDetail {
        @SerializedName("code")
        private String code;

        @SerializedName("message")
        private String message;

        public String getCode() { return code; }
        public String getMessage() { return message; }
    }

    public boolean isMatched() {
        // Kiểm tra theo hợp đồng (matched = true) hoặc theo thực tế server (created = true / status = created / checkin != null)
        if (matched != null && matched.isJsonPrimitive() && matched.getAsJsonPrimitive().isBoolean()) {
            return matched.getAsBoolean();
        }
        if (created != null && created) return true;
        if (status != null && (status.equalsIgnoreCase("created") || status.equalsIgnoreCase("ok"))) return true;
        if (checkin != null) return true;
        return false;
    }

    public boolean hasMatchResult() {
        return true;
    }

    public String getStudentId() {
        if (studentId != null) return studentId;
        if (checkin != null && checkin.getStudentId() != null) return checkin.getStudentId();
        return null;
    }

    public String getStudentName() {
        return studentName;
    }

    public String getMessage() {
        if (message != null) return message;
        if (error != null) return error.getMessage();
        return null;
    }

    public String getErrorCode() {
        return error != null ? error.getCode() : null;
    }

    public boolean hasError() {
        return error != null;
    }
}
