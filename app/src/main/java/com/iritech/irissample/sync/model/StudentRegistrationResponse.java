package com.iritech.irissample.sync.model;

import com.google.gson.annotations.SerializedName;

/**
 * DTO Model cho phản hồi từ API đăng ký / cập nhật ảnh sinh viên online (POST /api/v1/students)
 * Tuân thủ 100% đặc tả StudentMutationResponse trong OpenAPI v1.1.0 mới nhất:
 * {
 *   "status": "created",
 *   "message": "...",
 *   "student": { "student_id": "...", "full_name": "...", "email": "...", "photo_path": "..." }
 * }
 */
public class StudentRegistrationResponse {
    @SerializedName("status")
    private String status;

    @SerializedName("message")
    private String message;

    @SerializedName("student")
    private StudentDetail student;

    public static class StudentDetail {
        @SerializedName("student_id")
        private String studentId;

        @SerializedName("full_name")
        private String fullName;

        @SerializedName("email")
        private String email;

        @SerializedName("photo_path")
        private String photoPath;

        public String getStudentId() { return studentId; }
        public String getFullName() { return fullName; }
        public String getEmail() { return email; }
        public String getPhotoPath() { return photoPath; }
    }

    public String getStudentId() {
        if (student != null && student.getStudentId() != null) return student.getStudentId();
        return null;
    }

    public String getFullName() {
        if (student != null && student.getFullName() != null) return student.getFullName();
        return null;
    }

    public String getEmail() {
        if (student != null && student.getEmail() != null) return student.getEmail();
        return null;
    }

    public String getPhotoPath() {
        if (student != null && student.getPhotoPath() != null) return student.getPhotoPath();
        return null;
    }

    public String getMessage() { return message; }
    public String getStatus() { return status; }
}
