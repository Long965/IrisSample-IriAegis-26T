package com.iritech.irissample.sync.model;

import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

/**
 * DTO Model cho phản hồi từ API điểm danh bằng khuôn mặt (POST /api/v1/attendance/face)
 */
public class CheckinFaceResponse {
    @SerializedName("matched")
    private JsonElement matched;

    @SerializedName("student_id")
    private String studentId;

    @SerializedName("student_name")
    private String studentName;

    @SerializedName("message")
    private String message;

    @SerializedName("error")
    private ErrorDetail error;

    public static class ErrorDetail {
        @SerializedName("code")
        private String code;

        @SerializedName("message")
        private String message;

        public String getCode() { return code; }
        public String getMessage() { return message; }
    }

    public boolean isMatched() {
        return hasMatchResult() && matched.getAsBoolean();
    }

    public boolean hasMatchResult() {
        return matched != null && matched.isJsonPrimitive() && matched.getAsJsonPrimitive().isBoolean();
    }

    public String getStudentId() {
        return studentId;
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
