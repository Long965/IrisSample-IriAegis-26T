package com.iritech.irissample.network;

import android.os.Handler;
import android.os.Looper;

import com.iritech.irissample.sync.api.SyncApiFactory;

import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class ApiClient {
    private static final OkHttpClient PASSWORD_RESET_CLIENT = clientBuilder()
            .retryOnConnectionFailure(false)
            .followRedirects(false)
            .followSslRedirects(false)
            .build();

    public static ApiService create(String baseUrl) {
        return retrofitBuilder(baseUrl, clientBuilder().build()).build().create(ApiService.class);
    }

    public static ApiService createPasswordReset(String serverUrl) {
        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            throw new IllegalArgumentException("Chưa cấu hình máy chủ");
        }
        Handler mainThread = new Handler(Looper.getMainLooper());
        return retrofitBuilder(SyncApiFactory.normalizeAndValidateBaseUrl(serverUrl), PASSWORD_RESET_CLIENT)
                .callbackExecutor(mainThread::post)
                .build()
                .create(ApiService.class);
    }

    private static OkHttpClient.Builder clientBuilder() {
        return new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(15, TimeUnit.SECONDS)
                .writeTimeout(15, TimeUnit.SECONDS);
    }

    private static Retrofit.Builder retrofitBuilder(String baseUrl, OkHttpClient client) {
        return new Retrofit.Builder()
                .baseUrl(baseUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create());
    }
}
