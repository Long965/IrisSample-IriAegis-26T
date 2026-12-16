package com.iritech.irissample.network;

import com.google.gson.JsonObject;

import retrofit2.Call;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;

public interface  ApiService {
    @GET("health")
    Call<JsonObject> checkHealth();

    @POST("api/v1/auth/password-reset/request")
    Call<JsonObject> requestPasswordReset(@Body JsonObject request);

    @POST("api/v1/auth/password-reset/confirm")
    Call<JsonObject> resetPassword(@Body JsonObject request);
}
