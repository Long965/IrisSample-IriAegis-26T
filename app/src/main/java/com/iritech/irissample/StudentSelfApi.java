package com.iritech.irissample;

import java.util.List;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Query;

/** API của chính sinh viên; máy chủ lấy mã sinh viên từ phiên đăng nhập, không nhận từ app. */
interface StudentSelfApi {
    @GET("api/v1/student/me") Call<ProfileResponse> profile();
    @PATCH("api/v1/student/me") Call<ProfileResponse> updateContact(@Body Contact contact);
    @GET("api/v1/student/me/courses") Call<CoursePage> courses(@Query("offset") int offset);
    @GET("api/v1/student/me/history") Call<HistoryPage> history(@Query("offset") int offset, @Query("subject_id") String subjectId);
    @retrofit2.http.Headers("X-Attendance-Basis: recorded")
    @GET("api/v1/student/me/attendance-summary") Call<Summary> summary();
    @POST("api/v1/student/me/change-password") Call<Void> changePassword(@Body Passwords passwords);

    class ProfileResponse { Profile student; }
    class Profile { String student_id, full_name, class_name, email, phone, login_email; }
    class Contact {
        final String email, phone;
        Contact(String email, String phone) { this.email = email; this.phone = phone; }
    }
    class Passwords {
        final String old_password, new_password;
        Passwords(String oldPassword, String newPassword) { old_password = oldPassword; new_password = newPassword; }
    }
    class CoursePage { List<Course> items; boolean has_more; int limit, offset; Integer total; }
    class Course {
        String subject_id, subject_name, time_slot, semester_start_date, semester_end_date, instructor_name;
        String description;
        Integer credits;
    }
    class HistoryPage { List<History> items; boolean has_more; int limit, offset; Integer total; }
    class History { String subject_id, subject_name, checkin_date, checkin_time; }
    class Summary { String student_id; List<CourseSummary> items; }
    class CourseSummary {
        String subject_id, subject_name;
        Integer total_sessions, present_count, absent_count, excused_count;
        Double absence_rate;
        Double attendance_rate;
    }
}
