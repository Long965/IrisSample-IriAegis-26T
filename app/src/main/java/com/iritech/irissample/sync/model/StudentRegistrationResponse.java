package com.iritech.irissample.sync.model;

import com.google.gson.annotations.SerializedName;

/**
 * DTO Model cho phản hồi từ API đăng ký / cập nhật ảnh sinh viên online (POST /api/v1/students)
 */
public class StudentRegistrationResponse {
    @SerializedName("student_id")
    private String studentId;

    @SerializedName("full_name")
    private String fullName;

    @SerializedName("email")
    private String email;

    @SerializedName("photo_path")
    private String photoPath;

    @SerializedName("message")
    private String message;

    public String getStudentId() { return studentId; }
    public String getFullName() { return fullName; }
    public String getEmail() { return email; }
    public String getPhotoPath() { return photoPath; }
    public String getMessage() { return message; }
}
