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
            String scope = global ? "" : " WHERE instructor_id=?";
            String[] args = global ? null : new String[]{helper.getAdminIdByEmail(AccessPolicy.email())};
            android.database.sqlite.SQLiteDatabase db = helper.getReadableDatabase();
            {
                // Only courses whose semester covers today count, using the same date rules as the timetable.
                long now = System.currentTimeMillis();
                java.util.List<String> active = new java.util.ArrayList<>();
                try (Cursor rows = db.rawQuery("SELECT subject_id,semester_start_date,semester_end_date FROM subjects"
                        + scope, args)) {
                    while (rows.moveToNext())
                        if (SmartSchedulePlanner.inSemester(rows.getString(1), rows.getString(2), now))
                            active.add(rows.getString(0));
                }
                // A student shared by several active courses counts once.
                java.util.Set<String> students = new java.util.HashSet<>();
                if (!active.isEmpty()) try (Cursor rows = db.rawQuery("SELECT e.student_id,e.subject_id FROM enrollments e "
                        + "JOIN students st ON st.student_id=e.student_id WHERE st.deleted_at IS NULL", null)) {
                    java.util.Set<String> open = new java.util.HashSet<>(active);
                    while (rows.moveToNext()) if (open.contains(rows.getString(1))) students.add(rows.getString(0));
                }
                long instructors = -1;
                if (global) try (Cursor rows = db.rawQuery("SELECT COUNT(*) FROM admin WHERE role='ADMIN'", null)) {
                    if (!rows.moveToFirst()) throw new IllegalStateException("Missing dashboard snapshot");
                    instructors = rows.getLong(0);
                }
                Snapshot result = new Snapshot(active.size(), students.size(), instructors, global);
                if (!authorized()) throw new SecurityException();
                return result;
            }
        }
    }
}
