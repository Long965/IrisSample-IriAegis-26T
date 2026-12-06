package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;

/** Counts from the current local dataset, scoped to the captured staff principal. */
final class DashboardRepository {
    static final class Snapshot {
        final long subjects, students, instructors;
        final boolean global;
        DashboardSessionSummary sessions;
        boolean online;
        Snapshot(long subjects, long students, long instructors, boolean global) {
            this.subjects = subjects;
            this.students = students;
            this.instructors = instructors;
            this.global = global;
        }
    }

    private final Context context;
    private final ExistingStudentEnrollmentRepository identity;
    private final Bundle captured;
    private final long generation;
    private final okhttp3.Interceptor transport;

    DashboardRepository(Context context, Bundle captured) {
        this(context, captured, null);
    }

    DashboardRepository(Context context, Bundle captured, okhttp3.Interceptor transport) {
        this.context = context.getApplicationContext();
        this.captured = new Bundle(captured);
        this.generation = new com.iritech.irissample.sync.data.AndroidSyncPrefs(this.context).getSessionGeneration();
        this.transport = transport;
        identity = new ExistingStudentEnrollmentRepository(this.context, null, captured);
    }

    boolean authorized() {
        return generation == new com.iritech.irissample.sync.data.AndroidSyncPrefs(context).getSessionGeneration()
                && identity.sameIdentity() && AccessPolicy.can(DatabaseHelper.getInstance(context),
                AccessPolicy.Action.SUBJECT_LIST, null);
    }

    boolean canPublish(Snapshot snapshot) {
        synchronized (DatabaseWriteLock.class) {
            return snapshot != null && authorized() && snapshot.global == "SUPER_ADMIN".equals(
                    DatabaseHelper.getInstance(context).getAdminRole(AccessPolicy.email()));
        }
    }

    Snapshot load() {
        Snapshot snapshot = loadLocal();
        snapshot.online = captured.getBoolean("serverMode");
        if (snapshot.online) {
            try { snapshot.sessions = onlineSummary(snapshot.global); }
            catch (Exception unavailable) { snapshot.sessions = null; }
        }
        if (!canPublish(snapshot)) throw new SecurityException();
        return snapshot;
    }

    private interface Api {
        @retrofit2.http.GET("api/v1/dashboard/session-summary")
        retrofit2.Call<DashboardSessionSummary> summary();
    }

    private DashboardSessionSummary onlineSummary(boolean global) throws java.io.IOException {
        com.iritech.irissample.auth.AuthTokenStore tokens =
                com.iritech.irissample.auth.AuthTokenStore.persisted(context);
        okhttp3.OkHttpClient.Builder builder = new okhttp3.OkHttpClient.Builder()
                .connectTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
                .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .writeTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
                .retryOnConnectionFailure(false).followRedirects(false).followSslRedirects(false)
                .addInterceptor(chain -> {
                    String token = tokens.getAuthToken();
                    if (!authorized() || token == null || token.isEmpty()) throw new java.io.IOException("Session changed");
                    return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer " + token).build());
                });
        if (transport != null) builder.addInterceptor(transport);
        Api api = new retrofit2.Retrofit.Builder()
                .baseUrl(com.iritech.irissample.sync.api.SyncApiFactory.normalizeAndValidateBaseUrl(captured.getString("server")))
                .client(builder.build()).addConverterFactory(retrofit2.converter.gson.GsonConverterFactory.create())
                .build().create(Api.class);
        retrofit2.Response<DashboardSessionSummary> response = api.summary().execute();
        if (!response.isSuccessful() || response.body() == null) {
            if (response.errorBody() != null) response.errorBody().close();
            throw new java.io.IOException("Dashboard unavailable");
        }
        DashboardSessionSummary summary = response.body();
        summary.validate(captured.getString("account"), global);
        if (!authorized()) throw new SecurityException();
        return summary;
    }

    private Snapshot loadLocal() {
        synchronized (DatabaseWriteLock.class) {
            if (!authorized()) throw new SecurityException();
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            boolean global = "SUPER_ADMIN".equals(helper.getAdminRole(AccessPolicy.email()));
            String scope = global ? "" : " WHERE s.instructor_id=?";
            String[] args = global ? null : new String[]{helper.getAdminIdByEmail(AccessPolicy.email())};
            // One statement gives a consistent snapshot. A student shared by courses counts once.
            String sql = "SELECT (SELECT COUNT(*) FROM subjects s" + scope + "),"
                    + "(SELECT COUNT(DISTINCT st.student_id) FROM students st "
                    + (global ? "WHERE st.deleted_at IS NULL" :
                        "JOIN enrollments e ON e.student_id=st.student_id "
                        + "JOIN subjects s ON s.subject_id=e.subject_id "
                        + "WHERE st.deleted_at IS NULL AND s.instructor_id=?") + "),"
                    + (global ? "(SELECT COUNT(*) FROM admin WHERE role='ADMIN')" : "NULL");
            String[] queryArgs = global ? null : new String[]{args[0], args[0]};
            try (Cursor rows = helper.getReadableDatabase().rawQuery(sql, queryArgs)) {
                if (!rows.moveToFirst()) throw new IllegalStateException("Missing dashboard snapshot");
                Snapshot result = new Snapshot(rows.getLong(0), rows.getLong(1),
                        global ? rows.getLong(2) : -1, global);
                if (!authorized()) throw new SecurityException();
                return result;
            }
        }
    }
}
