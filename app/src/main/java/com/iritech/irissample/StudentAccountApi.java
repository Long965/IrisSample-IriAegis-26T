package com.iritech.irissample;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.PATCH;
import retrofit2.http.POST;
import retrofit2.http.Path;

interface StudentAccountApi {
    @GET("api/v1/students/{id}/account") Call<Result> status(@Path("id") String id);
    @POST("api/v1/students/{id}/account") Call<Result> provision(@Path("id") String id, @Body Credentials body);
    @POST("api/v1/students/{id}/account/reset-password") Call<Result> reset(@Path("id") String id, @Body Credentials body);
    @PATCH("api/v1/students/{id}/account") Call<Result> setStatus(@Path("id") String id, @Body Status body);
    class Credentials {
        final String email, password;
        Credentials(String email, String password) { this.email = email; this.password = password; }
    }
    class Status {
        final String status;
        Status(String status) { this.status = status; }
    }
    class Result { Account account; }
    class Account { String student_id, email, status; }
}
