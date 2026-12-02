package com.iritech.irissample.sync.model;

import com.google.gson.JsonElement;
import com.google.gson.annotations.SerializedName;

/**
 * DTO Model cho phản hồi từ API điểm danh bằng khuôn mặt (POST /api/v1/attendance/face)
 * Hỗ trợ đồng thời cả Hợp đồng OpenAPI legacy (matched) lẫn AttendanceResponse mới (created, status, checkin).
 */
public class CheckinFaceResponse {
    @SerializedName(value = "matched", alternate = {"is_matched", "match"})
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

        @SerializedName("subject_id")
        private String subjectId;

        @SerializedName("uuid")
        private String uuid;

        public String getStudentId() { return studentId; }
        public String getSubjectId() { return subjectId; }
        public String getUuid() { return uuid; }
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
        if (matched != null && matched.isJsonPrimitive() && matched.getAsJsonPrimitive().isBoolean()) {
            return matched.getAsBoolean();
        }
        if ((created != null && created) || (status != null && (status.equalsIgnoreCase("created") || status.equalsIgnoreCase("already_exists") || status.equalsIgnoreCase("ok")))) {
            return true;
        }
        if (checkin != null) return true;
        return false;
    }

    public boolean hasMatchResult() {
        if (matched != null && matched.isJsonPrimitive() && matched.getAsJsonPrimitive().isBoolean()) {
            return true;
        }
        if (created != null || status != null || checkin != null) {
            return true;
        }
        return false;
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
