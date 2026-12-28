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
        int totalStudents, missingCount, unassignedCount;
        long lastSync;
        /** Môn đang trong kì có sinh viên vắng quá mức / chưa có khuôn mặt, theo thứ tự tên môn. */
        final java.util.List<Attention> absent = new java.util.ArrayList<>();
        final java.util.List<Attention> withoutFace = new java.util.ArrayList<>();
        /** Môn chưa nhập đủ ngày kì nên không được đếm: mã môn và tên môn. */
        final java.util.Map<String, String> undated = new java.util.LinkedHashMap<>();
        /** Số ngày chưa sao lưu; -1 là không cần nhắc, 0 là chưa sao lưu lần nào. */
        int backupDays = -1;
        Snapshot(long subjects, long students, long instructors, boolean global) {
            this.subjects = subjects;
            this.students = students;
            this.instructors = instructors;
            this.global = global;
        }
    }

    static final class Attention {
        final String subjectId, name;
        final int students;
        Attention(String subjectId, String name, int students) {
            this.subjectId = subjectId;
            this.name = name;
            this.students = students;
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
            android.database.sqlite.SQLiteDatabase db = helper.getReadableDatabase();
            {
                // Chỉ đếm môn có đủ ngày kì và đang học; môn thiếu ngày được nhắc riêng.
                ActiveCourses courses = ActiveCourses.load(helper);
                long instructors = -1;
                if (global) try (Cursor rows = db.rawQuery("SELECT COUNT(*) FROM admin WHERE role='ADMIN'", null)) {
                    if (!rows.moveToFirst()) throw new IllegalStateException("Missing dashboard snapshot");
                    instructors = rows.getLong(0);
                }
                Snapshot result = new Snapshot(courses.ids.size(), courses.students(db).size(), instructors, global);
                result.undated.putAll(courses.undated);
                result.lastSync = new com.iritech.irissample.sync.data.AndroidSyncPrefs(context).getLastSyncTime();
                java.util.Set<String> missing = StudentListRepository.missingFaces(context, db);
                java.util.Set<String> scopedMissing = new java.util.HashSet<>();
                if (global) {
                    result.totalStudents = (int) android.database.DatabaseUtils.longForQuery(db,
                            "SELECT COUNT(*) FROM students WHERE deleted_at IS NULL", null);
                    result.unassignedCount = (int) android.database.DatabaseUtils.longForQuery(db,
                            "SELECT COUNT(*) FROM students s WHERE deleted_at IS NULL AND NOT EXISTS "
                            + "(SELECT 1 FROM enrollments e WHERE e.student_id=s.student_id "
                            + "AND e.enrollment_status='Enrolled')", null);
                }
                java.util.Set<String> current = new java.util.TreeSet<>(courses.ids);
                for (String subject : current) {
                    if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subject)) continue;
                    String name = AttendanceSummary.subjectName(helper, subject);
                    int over = AttendanceSummary.of(helper, subject).count(AttendanceSummary.Level.DANGER);
                    if (over > 0) result.absent.add(new Attention(subject, name, over));
                    int count = 0;
                    try (Cursor rows = db.rawQuery("SELECT DISTINCT student_id FROM enrollments e WHERE subject_id=? "
                            + "AND e.enrollment_status='Enrolled'", new String[]{subject})) {
                        while (rows.moveToNext()) if (missing.contains(rows.getString(0))) {
                            scopedMissing.add(rows.getString(0));
                            count++;
                        }
                    }
                    if (count > 0) result.withoutFace.add(new Attention(subject, name, count));
                }
                result.missingCount = global ? missing.size() : scopedMissing.size();
                result.backupDays = BackupReminder.overdueDays(context, helper);
                if (!authorized()) throw new SecurityException();
                return result;
            }
        }
    }
}
