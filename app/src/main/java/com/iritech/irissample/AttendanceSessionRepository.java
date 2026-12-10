package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import com.iritech.irissample.auth.AuthTokenStore;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import retrofit2.http.Body;
import retrofit2.http.GET;
import retrofit2.http.POST;
import retrofit2.http.Path;
import retrofit2.http.Query;
import retrofit2.http.Streaming;

/** Online authoritative sessions; never changes legacy daily records or queues offline writes. */
final class AttendanceSessionRepository {
    private final Context context;
    private final AndroidSyncPrefs prefs;
    private final String subjectId;
    private final Bundle identity;
    private final Api api;
    private final CollaborationApi collaboration;
    CollaborationApi collaboration() { requireAccess(); return collaboration; }
    private final boolean teacherReport;

    static Bundle identity(Context context) {
        Bundle value = ExistingStudentEnrollmentRepository.identity(context);
        value.putLong("generation", new AndroidSyncPrefs(context).getSessionGeneration());
        return value;
    }

    AttendanceSessionRepository(Context context, String subjectId, Bundle identity) {
        this(context, subjectId, identity, null);
    }

    AttendanceSessionRepository(Context context, String subjectId, Bundle identity, okhttp3.Interceptor transport) {
        this(context, subjectId, identity, transport, false);
    }

    AttendanceSessionRepository(Context context, String subjectId, Bundle identity,
            okhttp3.Interceptor transport, boolean teacherReport) {
        this.context = context.getApplicationContext();
        this.teacherReport = teacherReport;
        this.subjectId = subjectId;
        this.identity = new Bundle(identity);
        prefs = new AndroidSyncPrefs(this.context);
        AuthTokenStore tokens = AuthTokenStore.persisted(this.context);
        OkHttpClient.Builder builder = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .addInterceptor(chain -> {
                    if (!authorized()) throw new IOException("Session changed");
                    String token = tokens.getAuthToken();
                    if (token == null || token.isEmpty()) throw new IOException("Session changed");
                    return chain.proceed(chain.request().newBuilder()
                            .header("Authorization", "Bearer " + token).build());
                });
        if (transport != null) builder.addInterceptor(transport);
        OkHttpClient client = builder.build();
        String server = identity.getString("server");
        if (server == null || server.trim().isEmpty()) throw new IllegalArgumentException("Missing server");
        Retrofit retrofit = new Retrofit.Builder().baseUrl(SyncApiFactory.normalizeAndValidateBaseUrl(server))
                .callbackExecutor(command -> new android.os.Handler(android.os.Looper.getMainLooper()).post(command))
                .client(client).addConverterFactory(GsonConverterFactory.create()).build();
        api=retrofit.create(Api.class);
        collaboration=retrofit.create(CollaborationApi.class);
    }

    boolean authorized() {
        return subjectId != null && !subjectId.trim().isEmpty()
                && identity.getBoolean("serverMode") && prefs.isServerMode()
                && identity.getLong("generation", -1) == prefs.getSessionGeneration()
                && identity.getString("email") != null
                && Objects.equals(identity.getString("email"), AccessPolicy.email())
                && Objects.equals(identity.getString("server"), prefs.getServerUrl())
                && Objects.equals(identity.getString("account"), prefs.getServerAccountId())
                && Objects.equals(identity.getString("scope"), prefs.getScopeSignature())
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && prefs.getAuthToken() != null && !prefs.getAuthToken().isEmpty()
                && (teacherReport
                    ? teacherExists() && AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ADMIN_MANAGE, null)
                    : subjectExists() && AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subjectId));
    }

    String reportTargetId() { return subjectId; }
    boolean isTeacherReport() { return teacherReport; }

    private boolean teacherExists() {
        try (Cursor row = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                "SELECT 1 FROM admin WHERE admin_id = ? AND role IN ('ADMIN','SUPER_ADMIN')", new String[]{subjectId})) {
            return row.moveToFirst();
        }
    }

    private boolean subjectExists() {
        try (Cursor row = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                "SELECT 1 FROM subjects WHERE subject_id = ?", new String[]{subjectId})) {
            return row.moveToFirst();
        }
    }

    private void requireAccess() { if (!authorized()) throw new SecurityException("Session changed"); }
    private void requireCourse() {
        requireAccess();
        if (teacherReport) throw new SecurityException("Report is read only");
    }
    Call<SessionList> list(int page) { requireCourse(); return api.list(subjectId, page, 20); }
    Call<SessionReply> create(Create body) { requireCourse(); return api.create(subjectId, body); }
    Call<SessionReply> state(Session row, String target) {
        requireAccess(); requireSession(row);
        if ("OPEN".equals(target) && AttendanceContextGuard.check(context, subjectId) != AttendanceContextPolicy.Verdict.PASS)
            throw new IllegalArgumentException("Classroom context not verified");
        return api.state(subjectId, row.session_id, new StateChange(target, row.version));
    }
    Call<Results> results(Session row) {
        requireAccess(); requireSession(row); return api.results(subjectId, row.session_id);
    }
    Call<CorrectionReply> correct(Session row, ResultRow student, String status, String reason) {
        requireAccess(); requireSession(row);
        if (student == null || student.student_id == null) throw new IllegalArgumentException("Missing student");
        return api.correct(subjectId, row.session_id, student.student_id,
                new Correction(status, reason, student.result == null ? 0 : student.result.version));
    }
    Call<History> history(Session row, String studentId) {
        requireAccess(); requireSession(row); return api.history(subjectId, row.session_id, studentId);
    }
    Call<CorrectionReply> face(Session row, String studentId) {
        requireAccess(); requireSession(row);
        if (AttendanceContextGuard.check(context, subjectId) != AttendanceContextPolicy.Verdict.PASS)
            throw new IllegalArgumentException("Classroom context not verified");
        if (!"OPEN".equals(row.state) || studentId == null || studentId.isEmpty())
            throw new IllegalArgumentException("Missing open session/student");
        return api.face(subjectId, row.session_id, studentId, new FaceAssertion(row.version));
    }
    Call<Report> report(int page) { return report(page, null, null); }
    Call<Report> report(int page, String from, String to) { return report(page, from, to, null, null); }
    Call<Report> report(int page, String from, String to, String student, String session) {
        requireAccess(); return teacherReport ? api.teacherReport(subjectId, page, 20, from, to, student, session)
                : api.report(subjectId, page, 20, from, to, student, session);
    }
    Call<okhttp3.ResponseBody> exportReport() { return exportReport(null, null); }
    Call<okhttp3.ResponseBody> exportReport(String from, String to) { return exportReport(from, to, null, null); }
    Call<okhttp3.ResponseBody> exportReport(String from, String to, String student, String session) {
        requireAccess(); return teacherReport ? api.exportTeacherReport(subjectId, from, to, student, session)
                : api.exportReport(subjectId, from, to, student, session);
    }
    private void requireSession(Session row) {
        requireCourse();
        if (row == null || row.session_id == null || !subjectId.equals(row.subject_id))
            throw new IllegalArgumentException("Wrong course");
    }

    Call<DynamicQrProtocol.Capabilities> qrCapabilities() { requireCourse(); return api.qrCapabilities(); }
    Call<DynamicQrProtocol.ContextResponse> contextPolicy(){requireAccess();return api.contextPolicy(subjectId);}
    Call<DynamicQrProtocol.ContextResponse> saveContextPolicy(int version,AttendanceContextPolicy.Policy policy){
        requireAccess();if(!policy.valid())throw new IllegalArgumentException();return api.saveContextPolicy(subjectId,new DynamicQrProtocol.ContextUpdate(version,policy));}
    Call<DynamicQrProtocol.Ticket> qrTicket(Session row) {
        requireAccess(); requireSession(row);
        if(!"OPEN".equals(row.state))throw new IllegalStateException("Session is not open");
        if(AttendanceContextGuard.check(context,subjectId)!=AttendanceContextPolicy.Verdict.PASS)
            throw new SecurityException("Classroom context required");
        return api.qrTicket(subjectId,row.session_id,new DynamicQrProtocol.TicketRequest(row.version));
    }

    interface Api {
        @GET("api/v1/subjects/{s}/context-policy") Call<DynamicQrProtocol.ContextResponse> contextPolicy(@Path("s") String subject);
        @retrofit2.http.PUT("api/v1/subjects/{s}/context-policy") Call<DynamicQrProtocol.ContextResponse> saveContextPolicy(@Path("s") String subject,@Body DynamicQrProtocol.ContextUpdate body);
        @GET("api/v1/attendance/qr/capabilities") Call<DynamicQrProtocol.Capabilities> qrCapabilities();
        @POST("api/v1/subjects/{s}/sessions/{id}/qr/tickets") Call<DynamicQrProtocol.Ticket> qrTicket(
                @Path("s") String subject,@Path("id") String session,@Body DynamicQrProtocol.TicketRequest body);
        @GET("api/v1/teachers/{t}/session-report") Call<Report> teacherReport(@Path("t") String teacher,
                @Query("page") int page, @Query("page_size") int size,
                @Query("date_from") String from, @Query("date_to") String to,
                @Query("student_id") String student, @Query("session_id") String session);
        @Streaming @GET("api/v1/teachers/{t}/session-report.csv")
        Call<okhttp3.ResponseBody> exportTeacherReport(@Path("t") String teacher,
                @Query("date_from") String from, @Query("date_to") String to,
                @Query("student_id") String student, @Query("session_id") String session);
        @POST("api/v1/subjects/{s}/sessions/{id}/results/{student}/face") Call<CorrectionReply> face(
                @Path("s") String subject, @Path("id") String id, @Path("student") String student, @Body FaceAssertion body);
        @GET("api/v1/subjects/{s}/session-report") Call<Report> report(@Path("s") String subject,
                @Query("page") int page, @Query("page_size") int size,
                @Query("date_from") String from, @Query("date_to") String to,
                @Query("student_id") String student, @Query("session_id") String session);
        @Streaming @GET("api/v1/subjects/{s}/session-report.csv")
        Call<okhttp3.ResponseBody> exportReport(@Path("s") String subject,
                @Query("date_from") String from, @Query("date_to") String to,
                @Query("student_id") String student, @Query("session_id") String session);
        @GET("api/v1/subjects/{s}/sessions") Call<SessionList> list(@Path("s") String subject,
                @Query("page") int page, @Query("page_size") int size);
        @POST("api/v1/subjects/{s}/sessions") Call<SessionReply> create(@Path("s") String subject, @Body Create body);
        @POST("api/v1/subjects/{s}/sessions/{id}/state") Call<SessionReply> state(@Path("s") String subject,
                @Path("id") String id, @Body StateChange body);
        @GET("api/v1/subjects/{s}/sessions/{id}/results") Call<Results> results(@Path("s") String subject, @Path("id") String id);
        @POST("api/v1/subjects/{s}/sessions/{id}/results/{student}/corrections") Call<CorrectionReply> correct(
                @Path("s") String subject, @Path("id") String id, @Path("student") String student, @Body Correction body);
        @GET("api/v1/subjects/{s}/sessions/{id}/results/{student}/history") Call<History> history(
                @Path("s") String subject, @Path("id") String id, @Path("student") String student);
    }
    static final class Create {
        final String session_id = UUID.randomUUID().toString();
        final String title, starts_at, ends_at;
        Create(String title, String start, String end) { this.title = title; starts_at = start; ends_at = end; }
    }
    static final class StateChange {
        final String state; final int expected_version;
        StateChange(String state, int version) { this.state = state; expected_version = version; }
    }
    static final class Correction {
        final String event_id = UUID.randomUUID().toString();
        final String status, reason; final int expected_version;
        Correction(String status, String reason, int version) {
            this.status = status; this.reason = reason; expected_version = version;
        }
    }
    static final class FaceAssertion {
        final String event_id = UUID.randomUUID().toString();
        final int expected_session_version;
        FaceAssertion(int version) { expected_session_version = version; }
    }
    static final class Session {
        String session_id, subject_id, title, starts_at, ends_at, state, opened_at;
        int version;
    }
    static final class SessionList { List<Session> sessions; int total, page, page_size; }
    static final class SessionReply { Session session; }
    static final class Result { String session_id, student_id, status, method; int version; }
    static final class ResultRow { String student_id, full_name, status; Result result; }
    static final class Summary { int roster_count; Map<String, Integer> counts; }
    static final class Results { Session session; List<ResultRow> results; Summary summary; }
    static final class CorrectionReply { Result result; Event event; }
    static final class Event {
        String event_id, session_id, student_id, actor_id, reason, before_status, before_method,
                after_status, after_method, occurred_at;
        int version;
    }
    static final class History { List<Event> history; }
    static final class Report {
        String subject_id, teacher_id, assignment_scope, denominator;
        ReportFilters filters;
        int opened_sessions, total, page, page_size;
        List<ReportRow> students;

        void validate(String subject, int requestedPage) {
            validate(subject, requestedPage, null, null);
        }

        void validate(String subject, int requestedPage, String from, String to) {
            validate(subject, requestedPage, from, to, null, null);
        }

        void validate(String subject, int requestedPage, String from, String to, String student, String session) {
            validateScope(subject, false, requestedPage, from, to, student, session);
        }

        void validateScope(String target, boolean teacher, int requestedPage, String from, String to, String student, String session) {
            if (teacher ? !target.equals(teacher_id) || !"CURRENT_COURSE_ASSIGNMENT".equals(assignment_scope)
                    : !target.equals(subject_id)) throw new IllegalArgumentException("Wrong report scope");
            if ((from != null || to != null || student != null || session != null || filters != null)
                    && (filters == null || !java.util.Objects.equals(from, filters.date_from)
                    || !java.util.Objects.equals(to, filters.date_to) || !"UTC".equals(filters.timezone)
                    || !java.util.Objects.equals(student, filters.student_id)
                    || !java.util.Objects.equals(session, filters.session_id)
                    || !"starts_at".equals(filters.field)))
                throw new IllegalArgumentException("Wrong report filters");
            if (!"FIRST_OPEN_ROSTER_ALL_STATUSES".equals(denominator)
                    || opened_sessions < 0 || (session != null && opened_sessions > 1)
                    || (student != null && total > 1) || total < 0 || page != requestedPage || page_size != 20
                    || students == null || students.size() > page_size || students.size() > total)
                throw new IllegalArgumentException("Invalid report");
            java.util.HashSet<String> ids = new java.util.HashSet<>();
            for (ReportRow row : students) {
                if (row == null || row.student_id == null || !ids.add(row.student_id)
                        || (student != null && !student.equals(row.student_id))
                        || row.eligible_sessions < 1 || row.eligible_sessions > opened_sessions
                        || row.counts == null || row.counts.size() != 5 || row.present_percent == null)
                    throw new IllegalArgumentException("Invalid report row");
                long sum = 0;
                for (String code : new String[]{"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"}) {
                    Integer value = row.counts.get(code);
                    if (value == null || value < 0) throw new IllegalArgumentException("Invalid count");
                    sum += value;
                }
                if (sum != row.eligible_sessions || row.present_sessions != (long) row.counts.get("ON_TIME") + row.counts.get("LATE")
                        || Double.isNaN(row.present_percent) || Double.isInfinite(row.present_percent)
                        || Math.abs(row.present_percent - 100d * row.present_sessions / row.eligible_sessions) > .011)
                    throw new IllegalArgumentException("Invalid report totals");
            }
        }
    }
    static final class ReportFilters { String date_from, date_to, student_id, session_id, timezone, field; }
    static final class ReportRow {
        String student_id; int eligible_sessions, present_sessions;
        Double present_percent; Map<String, Integer> counts;
    }
}
