
package com.iritech.irissample.auth;

import android.content.Context;

import com.google.gson.JsonParseException;
import com.google.gson.stream.MalformedJsonException;
import com.iritech.irissample.network.ApiError;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.api.SyncApiFactory;

import java.net.SocketTimeoutException;
import java.util.concurrent.TimeUnit;

import okhttp3.OkHttpClient;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

public class AuthRepository {

    private final AuthApi authApi;
    private final AuthTokenStore tokens = new AuthTokenStore.Memory();
    private LoginResponse pendingIdentity;
    private LoginResponse faceChallenge;
    private Call<LoginResponse> verification;

    public AuthRepository(Context context) {


        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);

        String serverUrl = prefs.getServerUrl();

        if (serverUrl == null || serverUrl.trim().isEmpty()) {
            throw new IllegalStateException(
                    "Chưa cấu hình địa chỉ máy chủ"
            );
        }

        serverUrl = SyncApiFactory.normalizeAndValidateBaseUrl(serverUrl);

        OkHttpClient client = new OkHttpClient.Builder()
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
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

        discard();
        LoginRequest request = new LoginRequest(email, password);

        authApi.login(request).enqueue(new Callback<LoginResponse>() {

            @Override
            public void onResponse(
                    Call<LoginResponse> call,
                    Response<LoginResponse> response
            ) {

                LoginResponse body = response.body();

                if (body != null && (body.requiresFaceVerification || present(body.faceVerifyToken))) {
                    if (response.code() == 200 && body.requiresFaceVerification && body.admin != null
                            && validIdentity(body) && present(body.faceVerifyToken)
                            && !present(body.accessToken) && !present(body.refreshToken)) {
                        faceChallenge = body;
                        callback.onFaceRequired(body.admin.adminId);
                    } else {
                        discard();
                        callback.onError("Phiên xác thực khuôn mặt không hợp lệ. Hãy đăng nhập lại.");
                    }
                    return;
                }
                if (response.isSuccessful()
                        && body != null
                        && body.accessToken != null
                        && !body.accessToken.trim().isEmpty()
                        && validIdentity(body)) {

                    pendingIdentity = body;
                    tokens.setAuthToken(body.accessToken);
                    tokens.setRefreshToken(body.refreshToken);
                    callback.onSuccess(body);

                } else {
                    discard();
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
        default void onFaceRequired(String adminId) {
            onError("Cần xác thực khuôn mặt trước khi đăng nhập.");
        }
        void onSuccess(LoginResponse response);
        void onError(String message);
    }


    private static boolean present(String value) {
        return value != null && !value.trim().isEmpty();
    }

    /** Consume a challenge once. Only a confirmed identity can proceed to /auth/me. */
    public void verifyFace(byte[] jpeg, LoginCallback callback) {
        LoginResponse challenge = faceChallenge;
        faceChallenge = null;
        if (challenge == null || jpeg == null || jpeg.length == 0 || jpeg.length > 5 * 1024 * 1024) {
            callback.onError("Phiên xác thực hoặc ảnh không hợp lệ. Hãy đăng nhập lại.");
            return;
        }
        RequestBody image = RequestBody.create(okhttp3.MediaType.parse("image/jpeg"),
                okio.ByteString.of(jpeg));
        verification = authApi.verifyFace("Bearer " + challenge.faceVerifyToken,
                MultipartBody.Part.createFormData("image", "face.jpg", image));
        verification.enqueue(new Callback<LoginResponse>() {
            @Override public void onResponse(Call<LoginResponse> call, Response<LoginResponse> response) {
                if (call != verification) return;
                verification = null;
                LoginResponse result = response.body();
                LoginResponse.AdminInfo expected = challenge.admin;
                if (response.code() != 200 || result == null || result.requiresFaceVerification
                        || !result.verified || !result.matched || !"MATCHED".equals(result.status)
                        || result.admin == null || !validIdentity(result)
                        || !expected.adminId.equals(result.verifiedAdminId)
                        || !expected.adminId.equals(result.admin.adminId)
                        || !expected.email.equals(result.admin.email) || !expected.role.equals(result.admin.role)
                        || !present(result.accessToken) || !present(result.refreshToken)
                        || challenge.faceVerifyToken.equals(result.accessToken)
                        || challenge.faceVerifyToken.equals(result.refreshToken)) {
                    discard();
                    String hint = ApiError.faceHint(ApiError.faceReason(ApiError.parse(response)));
                    callback.onError(hint != null ? hint : response.code() == 429 ? loginError(429)
                            : "Không xác thực được khuôn mặt. Vui lòng đăng nhập lại.");
                    return;
                }
                pendingIdentity = result;
                tokens.setAuthToken(result.accessToken);
                tokens.setRefreshToken(result.refreshToken);
                callback.onSuccess(result);
            }

            @Override public void onFailure(Call<LoginResponse> call, Throwable failure) {
                if (call != verification) return;
                verification = null;
                discard();
                callback.onError(loginFailure(failure));
            }
        });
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
                                && matchesLogin(response.body())) {

                            callback.onSuccess(response.body());

                        } else {
                            discard();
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
    public void discard() {
        if (verification != null) verification.cancel();
        verification = null;
        faceChallenge = null;
        pendingIdentity = null;
        tokens.clearAuthSession();
    }

    private static boolean validIdentity(LoginResponse body) {
        if (body.student != null) return body.admin == null && body.student.isValid();
        return body.admin != null && validStaff(body.admin.adminId, body.admin.email,
                body.admin.fullName, body.admin.role);
    }

    private boolean matchesLogin(MeResponse me) {
        LoginResponse login = pendingIdentity;
        if (login == null) return false;
        if (login.student != null) return me.admin == null && login.student.matches(me.student);
        return me.student == null && me.admin != null
                && validStaff(me.admin.adminId, me.admin.email, me.admin.fullName, me.admin.role)
                && login.admin.adminId.equals(me.admin.adminId)
                && login.admin.email.equals(me.admin.email)
                && login.admin.role.equals(me.admin.role);
    }

    private static boolean validStaff(String id, String email, String name, String role) {
        return id != null && !id.trim().isEmpty() && email != null && !email.trim().isEmpty()
                && name != null && !name.trim().isEmpty()
                && ("ADMIN".equals(role) || "SUPER_ADMIN".equals(role));
    }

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
        if (code == 401) return "Tài khoản hoặc mật khẩu không hợp lệ trên máy chủ đã chọn.";
        if (code == 403) return "Máy chủ từ chối đăng nhập. Hãy kiểm tra quyền truy cập với quản trị viên.";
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
