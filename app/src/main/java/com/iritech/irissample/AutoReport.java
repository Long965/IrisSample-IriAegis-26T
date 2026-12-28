package com.iritech.irissample;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Tự gửi báo cáo của buổi vừa xong bằng API send-report sẵn có. Tắt theo mặc định; chỉ gửi tới đúng
 * danh sách người nhận mà người dùng đã xem và đồng ý lúc bật.
 */
final class AutoReport {
    private static final String PREFS = "auto_report";

    private AutoReport() { }

    /** Gắn với tài khoản máy chủ, đổi tài khoản thì không dùng lại sự đồng ý cũ. */
    private static String key(Context context, String subjectId) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        return prefs.getServerUrl() + "\n" + prefs.getServerAccountId() + "\n" + subjectId;
    }

    static String classIdentity(Context context, String subjectId) {
        try (Cursor row = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                "SELECT uuid,instructor_id FROM subjects WHERE subject_id=?", new String[]{subjectId})) {
            if (!row.moveToFirst() || android.text.TextUtils.isEmpty(row.getString(0))) return null;
            return key(context, subjectId) + "\n" + row.getString(0) + "\n" + row.getString(1);
        }
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String[] recipients(Context context, String subjectId) {
        String scope = key(context, subjectId);
        String identity = classIdentity(context, subjectId);
        if (identity == null || !identity.equals(prefs(context).getString("class\n" + scope, null)))
            return new String[0];
        String saved = prefs(context).getString(scope, "");
        return saved.isEmpty() ? new String[0] : saved.split("\n");
    }

    static boolean anyEnabled(Context context) {
        AndroidSyncPrefs session = new AndroidSyncPrefs(context);
        if (!session.isServerMode() || session.getServerAccountId() == null) return false;
        String prefix = key(context, "");
        for (String saved : prefs(context).getAll().keySet())
            if (saved.startsWith(prefix) && enabled(context, saved.substring(prefix.length()))) return true;
        return false;
    }

    static boolean enabled(Context context, String subjectId) {
        return subjectId != null && recipients(context, subjectId).length > 0;
    }

    static boolean enable(Context context, String subjectId, String[] recipients, String expectedClass) {
        if (recipients.length == 0 || recipients.length > 20) throw new IllegalArgumentException("Chọn từ 1 đến 20 người nhận");
        if (expectedClass == null || !expectedClass.equals(classIdentity(context, subjectId))) return false;
        String scope = key(context, subjectId);
        prefs(context).edit().putString(scope, android.text.TextUtils.join("\n", recipients))
                .putString("class\n" + scope, expectedClass).apply();
        return true;
    }

    static void disable(Context context, String subjectId) {
        String scope = key(context, subjectId);
        prefs(context).edit().remove(scope).remove("class\n" + scope).apply();
    }

    private static boolean authorized(Context context, String email, String subjectId) {
        return new AndroidSyncPrefs(context).isServerMode() && enabled(context, subjectId)
                && "SUPER_ADMIN".equals(DatabaseHelper.getInstance(context).getAdminRole(email));
    }

    static java.util.Set<String> recorded(Context context, String subjectId, String date) {
        AttendanceSummary summary = AttendanceSummary.load(
                DatabaseHelper.getInstance(context).getReadableDatabase(), subjectId, date, date);
        java.util.Set<String> slots = new java.util.TreeSet<>();
        for (AttendanceSummary.Row row : summary.rows) slots.addAll(row.firstTimes.keySet());
        return slots;
    }

    static boolean due(Context context, String email, String subjectId, String date) {
        if (!authorized(context, email, subjectId)) return false;
        String identity = classIdentity(context, subjectId);
        for (String slot : recorded(context, subjectId, date))
            if (!sent(context, identity, date, slot)) return true;
        return false;
    }

    private static boolean sent(Context context, String identity, String date, String slot) {
        // Respect confirmations from the old whole-day sender during an upgrade.
        return date.equals(prefs(context).getString("sent\n" + identity, null))
                || "SENT".equals(prefs(context).getString("delivery\n" + identity + "\n" + slot, ""));
    }

    static final class Outcome {
        boolean retry;
        String message = "";
    }

    static Outcome sendAfterClass(Context context, String subjectId, long start) {
        Outcome outcome = new Outcome();
        SimpleDateFormat day = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        day.setTimeZone(SmartSchedulePlanner.ZONE);
        String date = day.format(new Date(start));
        String email = SmartScheduleReminders.email(context);
        String identity = classIdentity(context, subjectId);
        if (identity == null || !authorized(context, email, subjectId)) return outcome;
        String[] recipients = recipients(context, subjectId);
        // Pull server QR check-ins before deciding that a class is empty.
        if (!SyncWorkScheduler.syncNow(context).isSuccess()) {
            outcome.retry = true;
            outcome.message = "\nChưa gửi được báo cáo do chưa đồng bộ xong.";
            return outcome;
        }
        for (String slot : recorded(context, subjectId, date)) {
            if (!identity.equals(classIdentity(context, subjectId))
                    || !java.util.Objects.equals(email, SmartScheduleReminders.email(context))
                    || !authorized(context, email, subjectId)
                    || !java.util.Arrays.equals(recipients, recipients(context, subjectId))) break;
            if (sent(context, identity, date, slot)) continue;
            String legacy = prefs(context).getString("delivery\n" + identity + "\n" + date, "");
            if ("PENDING".equals(legacy) || "UNKNOWN".equals(legacy)) {
                outcome.message = "\nLần gửi cũ chưa rõ kết quả. Hãy kiểm tra hộp thư.";
                break;
            }
            outcome.message += sendSlot(context, subjectId, identity, date, slot, recipients, outcome);
        }
        return outcome;
    }

    private static String sendSlot(Context context, String subjectId, String identity, String date,
                                    String slot, String[] recipients, Outcome outcome) {
        String delivery = "delivery\n" + identity + "\n" + slot;
        String jobKey = "job\n" + delivery;
        String existingJob = prefs(context).getString(jobKey, null);
        // A restart before persisting the job id replays the same idempotent request.
        String deliveryId = java.util.UUID.nameUUIDFromBytes(
                delivery.getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString();
        CountDownLatch finished = new CountDownLatch(1);
        String[] error = {"máy chủ chưa trả lời"};
        EmailService.sendSubjectReport(context, subjectId, date, date, recipients, slot, deliveryId, existingJob, new EmailService.EmailCallback() {
            @Override public void onAccepted(String id) {
                prefs(context).edit().putString(jobKey, id).commit();
            }
            @Override public void onSuccess() {
                prefs(context).edit().putString(delivery, "SENT").remove(jobKey).commit();
                error[0] = null;
                finished.countDown();
            }
            @Override public void onError(String message) { finishFailure(message, "FAILED", true); }
            @Override public void onUnknown(String message) { finishFailure(message, "UNKNOWN", false); }
            private void finishFailure(String message, String state, boolean clearJob) {
                SharedPreferences.Editor editor = prefs(context).edit().putString(delivery, state);
                if (clearJob) editor.remove(jobKey);
                editor.commit();
                error[0] = message;
                finished.countDown();
            }
        });
        try {
            if (!finished.await(90, TimeUnit.SECONDS)) outcome.retry = true;
        } catch (InterruptedException stopped) {
            outcome.retry = true;
            Thread.currentThread().interrupt();
        }
        if ("UNKNOWN".equals(prefs(context).getString(delivery, ""))) outcome.retry = true;
        return error[0] == null ? "\nĐã gửi báo cáo tới " + recipients.length + " người nhận."
                : "\nChưa gửi được báo cáo: " + error[0];
    }
}
