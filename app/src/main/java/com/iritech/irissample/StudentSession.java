package com.iritech.irissample;

import android.content.Context;
import com.google.gson.Gson;
import com.iritech.irissample.auth.AuthTokenStore;
import com.iritech.irissample.auth.RefreshTokenRequest;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.auth.TokenAuthenticator;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** Phiên sinh viên chỉ nằm trong bộ nhớ: tắt app là phải đăng nhập lại, không ghi gì vào kho đồng bộ của giảng viên. */
final class StudentSession {
    private static StudentSession active;
    // Non-credential nonce distinguishes even a fresh login to the same account.
    final String qrIdentity = java.util.UUID.randomUUID().toString();
    final String studentId;
    final String fullName;
    final String server;
    private final String configuredServer;
    private final long generation;
    private final AuthTokenStore tokens = new SessionTokens();
    private final OkHttpClient refreshClient;
    final OkHttpClient client;

    private StudentSession(AndroidSyncPrefs prefs, StudentIdentity identity, String access, String refresh) {
        studentId = identity.studentId;
        fullName = identity.fullName;
        server = SyncApiFactory.normalizeAndValidateBaseUrl(prefs.getServerUrl());
        configuredServer = prefs.getServerUrl();
        generation = prefs.getSessionGeneration();
        tokens.setAuthToken(access); tokens.setRefreshToken(refresh);
        refreshClient = new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).build();
        client = refreshClient.newBuilder().authenticator(new TokenAuthenticator(tokens, server, refreshClient))
                .addInterceptor(chain -> {
                    String accessToken = tokens.getAuthToken();
                    if (accessToken == null) throw new IOException("Student session ended");
                    return chain.proceed(chain.request().newBuilder()
                            .header("Authorization", "Bearer " + accessToken).build());
                }).build();
    }

    static void login(Context context, StudentIdentity identity, String access, String refresh,
                      ServerSessionCoordinator.CurrentAttempt current) {
        if (identity == null || !identity.isValid() || access == null || access.trim().isEmpty())
            throw new IllegalArgumentException("Invalid Student session");
        synchronized (SyncWorkScheduler.class) {
            if (!current.isCurrent()) return;
            // logout() cho qua khi giảng viên đã hết phiên, nên phải tự chặn ở đây:
            // thay đổi của giảng viên không được nằm lại dưới phiên của sinh viên.
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            if (prefs.getAuthToken().trim().isEmpty()) {
                SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
                int unsent = repo.getPendingCount() + repo.getFailedCount();
                if (unsent > 0) throw new ServerSessionCoordinator.UnsentChanges(unsent);
            }
            // Còn phiên giảng viên thì gửi nốt bằng chính phiên đó; gửi không hết sẽ ném UnsentChanges.
            ServerSessionCoordinator.logout(context);
            // Phiên đọc địa chỉ máy chủ lúc tạo, nên phải kiểm tra sau khi tạo: kiểm tra trước thì địa chỉ
            // đổi ở giữa sẽ gắn token của máy chủ cũ vào địa chỉ mới.
            StudentSession opened = new StudentSession(new AndroidSyncPrefs(context), identity, access, refresh);
            if (!current.isCurrent()) return;
            synchronized (StudentSession.class) {
                signOut();
                active = opened;
            }
        }
    }

    static synchronized StudentSession current(Context context) {
        if (active == null) return null;
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        if (!prefs.isServerMode() || !active.configuredServer.equals(prefs.getServerUrl())
                || active.generation != prefs.getSessionGeneration() || AccessPolicy.email() != null
                || active.tokens.getAuthToken() == null) {
            clear();
        }
        return active;
    }

    static synchronized void clear() {
        if (active != null) {
            active.tokens.clearAuthSession();
            active.client.dispatcher().cancelAll();
            active.refreshClient.dispatcher().cancelAll();
        }
        active = null;
    }

    /** Đăng xuất: đóng phiên trên máy ngay cả khi mất mạng, rồi mới cố báo máy chủ hủy token. */
    static synchronized void signOut() {
        StudentSession ended = active;
        if (ended == null) return;
        String access = ended.tokens.getAuthToken(), refresh = ended.tokens.getRefreshToken();
        clear(); // hủy các request cũ trước, để không hủy nhầm request đăng xuất bên dưới
        if (access == null) return;
        Request request = new Request.Builder().url(ended.server + "api/v1/auth/logout")
                .header("Authorization", "Bearer " + access)
                .post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"),
                        new Gson().toJson(new RefreshTokenRequest(refresh)))).build();
        ended.refreshClient.newCall(request).enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException offline) { }
            @Override public void onResponse(Call call, Response response) { response.close(); }
        });
    }

    /** Đã đóng là đóng hẳn: lượt làm mới token đang chạy dở không mở lại được phiên. */
    private static final class SessionTokens implements AuthTokenStore {
        private String access, refresh;
        private boolean closed;
        public synchronized String getAuthToken() { return access; }
        public synchronized String getRefreshToken() { return refresh; }
        public synchronized void setAuthToken(String value) { if (!closed) access = value; }
        public synchronized void setRefreshToken(String value) { if (!closed) refresh = value; }
        public synchronized void clearAuthSession() { closed = true; access = null; refresh = null; }
    }
}
