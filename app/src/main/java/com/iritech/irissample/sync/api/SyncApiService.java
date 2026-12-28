package com.iritech.irissample.sync.api;

import com.google.gson.JsonObject;
import com.iritech.irissample.sync.model.SyncPullResponse;
import com.iritech.irissample.sync.model.SyncPushRequest;
import com.iritech.irissample.sync.model.SyncPushResponse;
import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Query;

/**
 * Interface Retrofit định nghĩa các endpoints đồng bộ của Backend
 */
public interface SyncApiService {

    @POST("api/v1/sync/push")
    Call<SyncPushResponse> pushChanges(@Body SyncPushRequest request);

    @GET("api/v1/sync/pull?format=flat")
    Call<SyncPullResponse> pullChanges(
            @Query("after_seq") long afterSeq,
            @Query("limit") int limit
    );

    @GET("api/v1/sync/status")
    Call<JsonObject> getSyncStatus();

    /** Server reads attendance and selected recipients from its DB; answers 202 with a job_id. */
    @POST("api/v1/subjects/{subject_id}/send-report")
    Call<JsonObject> sendSubjectReport(@retrofit2.http.Path("subject_id") String subjectId,
                                       @Body JsonObject request);

    @GET("api/v1/subjects/{subject_id}/email-recipients")
    Call<JsonObject> listEmailRecipients(@retrofit2.http.Path("subject_id") String subjectId,
                                         @Query("limit") int limit, @Query("offset") int offset);

    @POST("api/v1/subjects/{subject_id}/email-recipients")
    Call<JsonObject> addEmailRecipient(@retrofit2.http.Path("subject_id") String subjectId,
                                       @Body JsonObject request);

    @retrofit2.http.PUT("api/v1/subjects/{subject_id}/email-recipients/{email_id}")
    Call<JsonObject> updateEmailRecipient(@retrofit2.http.Path("subject_id") String subjectId,
                                          @retrofit2.http.Path("email_id") int emailId,
                                          @Body JsonObject request);

    @retrofit2.http.DELETE("api/v1/subjects/{subject_id}/email-recipients/{email_id}")
    Call<Void> deleteEmailRecipient(@retrofit2.http.Path("subject_id") String subjectId,
                                    @retrofit2.http.Path("email_id") int emailId);

    @GET("api/v1/jobs/{job_id}")
    Call<JsonObject> getJob(@retrofit2.http.Path("job_id") String jobId);

    @POST("api/v1/email/account-notification")
    Call<JsonObject> sendAccountNotification(@Body JsonObject request);

    @retrofit2.http.Multipart
    @POST("api/v1/attendance/face/identify")
    Call<JsonObject> identifyFace(@retrofit2.http.Part("subject_id") okhttp3.RequestBody subjectId,
                                  @retrofit2.http.Part okhttp3.MultipartBody.Part image);

    @retrofit2.http.Multipart
    @POST("api/v1/attendance/face")
    Call<com.iritech.irissample.sync.model.CheckinFaceResponse> checkinFaceOnline(
            @retrofit2.http.Part("student_id") okhttp3.RequestBody studentId,
            @retrofit2.http.Part("subject_id") okhttp3.RequestBody subjectId,
            @retrofit2.http.Part("checkin_time") okhttp3.RequestBody checkinTime,
            @retrofit2.http.Part("checkin_date") okhttp3.RequestBody checkinDate,
            @retrofit2.http.Part("uuid") okhttp3.RequestBody uuid,
            @retrofit2.http.Part okhttp3.MultipartBody.Part image
    );

    @retrofit2.http.Multipart
    @POST("api/v1/students")
    Call<JsonObject> registerStudentOnline(
            @retrofit2.http.Part("student_id") okhttp3.RequestBody studentId,
            @retrofit2.http.Part("full_name") okhttp3.RequestBody fullName,
            @retrofit2.http.Part("email") okhttp3.RequestBody email,
            @retrofit2.http.Part("phone") okhttp3.RequestBody phone,
            @retrofit2.http.Part("subject_id") okhttp3.RequestBody subjectId,
            @retrofit2.http.Part("checkin_password") okhttp3.RequestBody checkinPassword,
            @retrofit2.http.Part("date_of_birth") okhttp3.RequestBody dateOfBirth,
            @retrofit2.http.Part okhttp3.MultipartBody.Part photo
    );
}
