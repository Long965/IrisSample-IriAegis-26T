package com.iritech.irissample;

import android.content.Context;
import com.iritech.irissample.auth.AuthTokenStore;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.auth.TokenAuthenticator;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;

/** Online Student session. Process death requires login; nothing enters the staff sync store. */
final class StudentSession {
    private static StudentSession active;
    final String studentId;
    final String server;
    private final String configuredServer;
    private final long generation;
    private final AuthTokenStore tokens = new SessionTokens();
    private final OkHttpClient refreshClient;
    final OkHttpClient client;

    private StudentSession(AndroidSyncPrefs prefs, StudentIdentity identity, String access, String refresh) {
        studentId = identity.studentId;
        server = SyncApiFactory.normalizeAndValidateBaseUrl(prefs.getServerUrl());
        configuredServer = prefs.getServerUrl();
        generation = prefs.getSessionGeneration();
        tokens.setAuthToken(access); tokens.setRefreshToken(refresh);
        refreshClient = new OkHttpClient.Builder().connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(20, TimeUnit.SECONDS).writeTimeout(20, TimeUnit.SECONDS).build();
        client = refreshClient.newBuilder().authenticator(new TokenAuthenticator(tokens, server, refreshClient))
                .addInterceptor(chain -> {
                    String accessToken = tokens.getAuthToken();
                    if (accessToken == null) throw new java.io.IOException("Student session ended");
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
            // Logout without a token is allowed, but switching to Student must not
            // strand pending staff changes behind an unrelated online identity.
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            if (prefs.getAuthToken().isEmpty()) {
                try (com.iritech.irissample.sync.data.SQLiteSyncRepository repo =
                             new com.iritech.irissample.sync.data.SQLiteSyncRepository(context)) {
                    if (repo.getPendingCount() > 0 || repo.getFailedCount() > 0)
                        throw new IllegalStateException("Unsent staff changes");
                }
            }
            // Reuse the existing safe logout contract: preserve unsent staff changes on failure.
            ServerSessionCoordinator.logout(context);
            if (!current.isCurrent()) return;
            synchronized (StudentSession.class) {
                clear();
                active = new StudentSession(new AndroidSyncPrefs(context), identity, access, refresh);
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

    /** Closing is final: an in-flight refresh cannot resurrect a logged-out session. */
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
