
package com.iritech.irissample.auth;

import android.content.Context;

import com.google.gson.JsonParseException;
import com.google.gson.stream.MalformedJsonException;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.api.SyncApiFactory;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class AuthRepository {

    private final AuthApi authApi;
    private final AuthTokenStore tokens = new AuthTokenStore.Memory();

    public AuthRepository(Context context) {


        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);

        String serverUrl = prefs.getServerUrl();

        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            throw new IllegalStateException(
                    "Chưa cấu hình Server URL"
            );
        }

        serverUrl = SyncApiFactory.normalizeAndValidateBaseUrl(serverUrl);

        OkHttpClient client = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS)
                .writeTimeout(20, TimeUnit.SECONDS)
                .authenticator(
                        new TokenAuthenticator(tokens, serverUrl, new OkHttpClient.Builder()
                                .connectTimeout(10, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS)
                                .writeTimeout(20, TimeUnit.SECONDS).build())
                )
                .build();

        Retrofit retrofit = new Retrofit.Builder()
                .baseUrl(serverUrl)
                .client(client)
                .addConverterFactory(GsonConverterFactory.create())
                .build();

        authApi = retrofit.create(AuthApi.class);
    }

    public AuthRepository(Context context, AuthApi api) {
        this.authApi = api;
    }

    public void login(
            String email,
            String password,
            LoginCallback callback
    ) {

        LoginRequest request = new LoginRequest(email, password);

        authApi.login(request).enqueue(new Callback<LoginResponse>() {

            @Override
            public void onResponse(
                    Call<LoginResponse> call,
                    Response<LoginResponse> response
            ) {

                LoginResponse body = response.body();

                if (response.isSuccessful()
                        && body != null
                        && body.accessToken != null
                        && !body.accessToken.trim().isEmpty()
                        && body.admin != null) {

                    tokens.setAuthToken(body.accessToken);
                    tokens.setRefreshToken(body.refreshToken);
                    callback.onSuccess(body);

                } else {
                    callback.onError(loginError(response.code()));
                }
            }

            @Override
            public void onFailure(
                    Call<LoginResponse> call,
                    Throwable t
            ) {
                callback.onError(loginFailure(t));
            }
        });
    }

    public interface LoginCallback {
        void onSuccess(LoginResponse response);
        void onError(String message);
    }


    public void getCurrentUser(MeCallback callback) {

        String token = tokens.getAuthToken();

        if (token == null || token.trim().isEmpty()) {
            callback.onError("Chưa có JWT. Vui lòng đăng nhập lại.");
            return;
        }

        authApi.getCurrentUser("Bearer " + token)
                .enqueue(new Callback<MeResponse>() {

                    @Override
                    public void onResponse(
                            Call<MeResponse> call,
                            Response<MeResponse> response
                    ) {
                        if (response.isSuccessful()
                                && response.body() != null
                                && response.body().admin != null) {

                            callback.onSuccess(response.body());

                        } else {
                            callback.onError(httpError(response.code()));
                        }
                    }

                    @Override
                    public void onFailure(
                            Call<MeResponse> call,
                            Throwable t
                    ) {
                        callback.onError(
                                "Không thể kết nối máy chủ. Vui lòng thử lại."
                        );
                    }
                });
    }

    public String getAccessToken() { return tokens.getAuthToken(); }
    public String getRefreshToken() { return tokens.getRefreshToken(); }
    public void discard() { tokens.clearAuthSession(); }

    private static String loginFailure(Throwable failure) {
        if (failure instanceof SocketTimeoutException) {
            return "Máy chủ phản hồi quá chậm. Vui lòng thử lại.";
        }
        if (failure instanceof JsonParseException || failure instanceof MalformedJsonException) {
            return "Phản hồi đăng nhập từ máy chủ không hợp lệ.";
        }
        return "Không thể kết nối máy chủ. Hãy kiểm tra địa chỉ máy chủ và kết nối mạng.";
    }

    private static String loginError(int code) {
        if (code == 401 || code == 403) {
            return "Tài khoản hoặc mật khẩu không hợp lệ trên máy chủ đã chọn.";
        }
        if (code == 404 || code == 405) {
            return "Địa chỉ đã chọn không hỗ trợ đăng nhập. Hãy kiểm tra Cấu hình máy chủ.";
        }
        if (code == 429) return "Đã thử đăng nhập quá nhiều lần. Vui lòng đợi rồi thử lại.";
        if (code >= 200 && code < 300) return "Phản hồi đăng nhập từ máy chủ không hợp lệ.";
        return httpError(code);
    }

    private static String httpError(int code) {
        if (code == 401 || code == 403) return "Thông tin đăng nhập không hợp lệ hoặc đã hết hạn.";
        return "Máy chủ chưa thể xác thực tài khoản. Vui lòng thử lại.";
    }

    public interface MeCallback {
        void onSuccess(MeResponse response);
        void onError(String message);
    }

}
