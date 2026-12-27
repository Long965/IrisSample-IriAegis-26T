package com.iritech.irissample;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.iritech.irissample.auth.TokenAuthenticator;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.Response;

/** Online projections only. The existing sync pull remains the owner of local enrollments. */
final class SubjectRemote {
    static final String CONFIRM = "Chỉ hủy ghi danh sinh viên khỏi môn học hiện tại? Các lượt điểm danh trước đây vẫn được lưu, "
            + "nhưng sinh viên không còn nằm trong báo cáo chuyên cần hiện tại của môn.";
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
    private final Context app;
    private final ExistingStudentEnrollmentRepository actor;
    private final AndroidSyncPrefs prefs;
    private final String subject;
    private final AccessPolicy.Action action;

    SubjectRemote(Context context, String subject, AccessPolicy.Action action) {
        app = context.getApplicationContext();
        this.subject = subject;
        this.action = action;
        prefs = new AndroidSyncPrefs(app);
        actor = new ExistingStudentEnrollmentRepository(app, subject, ExistingStudentEnrollmentRepository.identity(app));
    }

    boolean allowed() {
        return prefs.isServerMode() && actor.sameIdentity()
                && AccessPolicy.can(DatabaseHelper.getInstance(app), action, subject);
    }

    private Call request(String student, int offset) {
        if (!allowed()) throw new SecurityException();
        String base = SyncApiFactory.normalizeAndValidateBaseUrl(prefs.getServerUrl());
        Request request = subjectRequest(base, subject, student, offset).newBuilder()
                .header("Authorization", "Bearer " + prefs.getAuthToken()).build();
        return CLIENT.newBuilder().authenticator(new TokenAuthenticator(app, base))
                .addNetworkInterceptor(chain -> {
                    if (!allowed()) throw new IOException("Session changed");
                    return chain.proceed(chain.request());
                }).build().newCall(request);
    }

    static Request subjectRequest(String base, String subject, String student, int offset) {
        if (student != null && subject == null) throw new IllegalArgumentException();
        HttpUrl.Builder url = HttpUrl.get(base + "api/v1/subjects").newBuilder();
        if (subject != null) url.addPathSegment(segment(subject));
        if (student != null) url.addPathSegment("students").addPathSegment(segment(student));
        if (subject == null) url.addQueryParameter("limit", "100").addQueryParameter("offset", Integer.toString(offset));
        Request.Builder request = new Request.Builder().url(url.build()).header("Cache-Control", "no-store");
        if (student != null) request.method("DELETE", null);
        return request.build();
    }

    private static String segment(String id) {
        if (id.trim().isEmpty() || ".".equals(id) || "..".equals(id)) throw new IllegalArgumentException();
        return id;
    }

    static final class UnenrollException extends IllegalStateException {
        UnenrollException(String message) { super(message); }
    }

    /** Must run outside the SQLite lock. A 204 has no JSON body to parse. */
    void unenroll(String student) {
        if (student == null || subject == null || action != AccessPolicy.Action.STUDENT_UNENROLL)
            throw new IllegalArgumentException();
        try (Response result = request(student, 0).execute()) {
            if (result.code() != 204) throw new IOException();
        } catch (IOException | IllegalArgumentException failure) {
            throw new UnenrollException("Máy chủ chưa xác nhận hủy ghi danh. Hãy tải lại danh sách.");
        }
        if (!allowed()) throw new SecurityException();
        // Never enqueue another DELETE via the offline outbox.
        if (!SyncWorkScheduler.syncNow(app).isSuccess()) {
            SyncWorkScheduler.triggerSyncIfServerMode(app);
            throw new UnenrollException("Đã hủy ghi danh trên máy chủ. Danh sách sẽ cập nhật khi đồng bộ.");
        }
    }

    interface Counts { void update(Map<String, Integer> counts, int nextOffset); }

    Call counts(int offset, Counts receiver) {
        final Call call;
        try {
            call = request(null, offset);
        } catch (IllegalArgumentException | SecurityException invalid) {
            return null;
        }
        call.enqueue(new okhttp3.Callback() {
            @Override public void onFailure(Call ignored, IOException error) { /* keep local counts */ }
            @Override public void onResponse(Call ignored, Response response) {
                try (Response r = response) {
                    if (r.code() != 200 || r.body() == null) return;
                    JSONObject data = new JSONObject(r.body().string());
                    Map<String, Integer> result = parseCounts(data);
                    int next = nextOffset(data, offset);
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (call.isCanceled() || !allowed()) return;
                        receiver.update(result, next > offset ? next : -1);
                    });
                } catch (IOException | JSONException ignoredData) { /* keep local counts */ }
            }
        });
        return call;
    }

    static Map<String, Integer> parseCounts(JSONObject data) {
        Map<String, Integer> result = new HashMap<>();
        JSONArray rows = data.optJSONArray("items");
        if (rows == null) rows = data.optJSONArray("subjects");
        if (rows == null) rows = new JSONArray().put(data.optJSONObject("subject"));
        for (int i = 0; i < rows.length(); i++) {
            JSONObject row = rows.optJSONObject(i);
            if (row != null && row.opt("subject_id") instanceof String && row.opt("student_count") instanceof Integer
                    && row.optInt("student_count") >= 0) result.put(row.optString("subject_id"), row.optInt("student_count"));
        }
        return result;
    }

    static int nextOffset(JSONObject data, int offset) {
        JSONArray rows = data.optJSONArray("items");
        if (rows == null) rows = data.optJSONArray("subjects");
        if (rows == null || rows.length() == 0
                || data.optInt("offset", offset) != offset) return -1;
        int next = offset + rows.length();
        return data.optBoolean("has_more", next < data.optInt("total", 0)) ? next : -1;
    }

    static String summaryPath(String from, String to) {
        android.net.Uri.Builder path = new android.net.Uri.Builder().path("attendance-summary");
        if (from != null) path.appendQueryParameter("date_from", iso(from));
        if (to != null) path.appendQueryParameter("date_to", iso(to));
        return path.build().toString();
    }

    private static String iso(String date) {
        String key = DatabaseHelper.dateKey(date);
        if (!key.matches("[0-9]{8}")) throw new IllegalArgumentException();
        return key.substring(0, 4) + "-" + key.substring(4, 6) + "-" + key.substring(6);
    }

    static final class Summary {
        final int sessions;
        final Map<String, String> students = new HashMap<>();
        int present, absent;

        Summary(String subject, JSONObject data) throws JSONException {
            if (!subject.equals(data.getString("subject_id"))) throw new JSONException("Wrong subject");
            sessions = data.getInt("total_sessions");
            if (sessions < 0) throw new JSONException("Invalid sessions");
            JSONArray rows = data.getJSONArray("items");
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.getJSONObject(i);
                String student = row.getString("student_id");
                int yes = row.getInt("present_count"), no = row.getInt("absent_count");
                if (student.isEmpty() || students.containsKey(student) || yes < 0 || no < 0)
                    throw new JSONException("Invalid attendance");
                present += yes;
                absent += no;
                // An ongoing class can have a presence before it counts as a completed session.
                String rate = "Chưa có kết quả";
                if (!row.isNull("attendance_rate")) {
                    double value = row.getDouble("attendance_rate");
                    if (!(value >= 0 && value <= 1)) throw new JSONException("Invalid rate");
                    rate = String.format(Locale.getDefault(), "%.1f%%", value * 100);
                }
                students.put(student, "Có mặt " + yes + " buổi · Vắng " + no + " buổi\nTỷ lệ chuyên cần · " + rate);
            }
        }

        String label() {
            return "Máy chủ · " + sessions + " buổi đã kết thúc · " + students.size() + " SV\n"
                    + "Có mặt " + present + " lượt · Vắng " + absent + " lượt";
        }
    }
}
