package com.iritech.irissample;

import java.util.List;
import retrofit2.Call;
import retrofit2.http.GET;
import retrofit2.http.Query;
import retrofit2.http.PATCH;
import retrofit2.http.Body;

interface StudentSelfApi {
    @GET("api/v1/student/me") Call<ProfileResponse> profile();
    @PATCH("api/v1/student/me") Call<ProfileResponse> updateContact(@Body Contact contact);
    @GET("api/v1/student/me/courses") Call<CoursePage> courses(@Query("offset") int offset);
    @GET("api/v1/student/me/history") Call<HistoryPage> history(@Query("offset") int offset);

    @GET("api/v1/student/me/sessions") Call<SessionPage> sessions(@Query("offset") int offset);
    class SessionPage {
        String student_id, denominator;
        List<SessionRow> items;
        Summary summary;
        boolean has_more;
        int offset, limit;
    }
    class Summary {
        String student_id;
        int eligible_sessions, present_sessions;
        Double present_percent;
        java.util.Map<String, Integer> counts;
    }
    class SessionRow { String session_id, subject_id, subject_name, title, starts_at, ends_at, state, status, method; }
    class ProfileResponse { Profile student; }
    class Contact {
        final String email, phone;
        Contact(String email, String phone) { this.email = email; this.phone = phone; }
    }
    class Profile { String student_id, full_name, email, phone, login_email, iris_status; }
    class CoursePage { List<Course> items; boolean has_more; int offset, limit; }
    class Course { String subject_id, subject_name, time_slot, semester_start_date, semester_end_date; }
    class HistoryPage { List<History> items; boolean has_more; int offset, limit; }
    class History { String subject_id, checkin_date, checkin_time; }
}
