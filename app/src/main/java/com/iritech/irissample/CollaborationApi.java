package com.iritech.irissample;
import com.google.gson.JsonObject;
import retrofit2.Call;
import retrofit2.http.*;
import okhttp3.*;
interface CollaborationApi {
    @GET("api/v1/sync/revision-capabilities") Call<JsonObject> capabilities();
    @GET("api/v1/subjects/{s}/students/{id}/revision") Call<JsonObject> revision(@Path("s") String subject,@Path("id") String student);
    @PUT("api/v1/subjects/{s}/students/{id}/revision") Call<JsonObject> merge(@Path("s") String subject,@Path("id") String student,@Body JsonObject body);
    @POST("api/v1/subjects/{s}/sessions/{id}/local-imports") Call<JsonObject> imports(@Path("s") String subject,@Path("id") String session,@Body JsonObject body);
    @GET("api/v1/subjects/{s}/exceptions") Call<JsonObject> exceptions(@Path("s") String subject,@Query("offset") int offset);
    @GET("api/v1/subjects/{s}/exceptions/{id}/evidence") Call<ResponseBody> evidence(@Path("s") String subject,@Path("id") String request);
    @POST("api/v1/subjects/{s}/exceptions/{id}/decision") Call<JsonObject> decide(@Path("s") String subject,@Path("id") String request,@Body JsonObject body);
    @GET("api/v1/student/me/exceptions") Call<JsonObject> ownExceptions(@Query("offset") int offset);
    @GET("api/v1/student/me/sessions") Call<JsonObject> ownSessions(@Query("offset") int offset,@Query("limit") int limit);
    @Multipart @POST("api/v1/student/me/exceptions") Call<JsonObject> submit(
        @Part("request_id") RequestBody id,@Part("subject_id") RequestBody subject,@Part("session_id") RequestBody session,
        @Part("kind") RequestBody kind,@Part("reason") RequestBody reason,@Part MultipartBody.Part photo);
}
