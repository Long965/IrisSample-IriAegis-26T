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

    @POST("api/v1/auth/password-reset/request")
    Call<JsonObject> requestPasswordReset(@Body JsonObject request);

    @POST("api/v1/auth/password-reset/verify")
    Call<JsonObject> verifyPasswordReset(@Body JsonObject request);

    @POST("api/v1/auth/password-reset/confirm")
    Call<JsonObject> confirmPasswordReset(@Body JsonObject request);

    @POST("api/v1/email/report")
    Call<JsonObject> sendReportEmail(@Body JsonObject request);

    @POST("api/v1/email/account-notification")
    Call<JsonObject> sendAccountNotification(@Body JsonObject request);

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
            @retrofit2.http.Part okhttp3.MultipartBody.Part photo
    );
}
