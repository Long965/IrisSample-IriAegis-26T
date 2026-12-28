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

    static boolean enabled(Context context, String subjectId) {
        return recipients(context, subjectId).length > 0;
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

    /** Buổi này có nên gửi không; tách riêng để kiểm tra được mà không cần mạng. */
    static boolean due(Context context, String email, String subjectId, String date) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!new AndroidSyncPrefs(context).isServerMode() || !enabled(context, subjectId)
                || !"SUPER_ADMIN".equals(helper.getAdminRole(email))
                || date.equals(prefs(context).getString("sent\n" + classIdentity(context, subjectId), null))
                || AttendanceAdjustments.ignoredDays(helper.getReadableDatabase(), subjectId)
                        .contains(DatabaseHelper.dateKey(date))) return false;
        try (Cursor any = helper.getReadableDatabase().rawQuery("SELECT 1 FROM checkin_history WHERE subject_id=? AND "
                + DatabaseHelper.sqlDateKey("checkin_date") + "=? LIMIT 1",
                new String[]{subjectId, DatabaseHelper.dateKey(date)})) {
            return any.moveToFirst();
        }
    }

    /** Chạy trên luồng nền của worker. Trả về dòng thêm vào thông báo, rỗng nếu không phải gửi. */
    static String sendAfterClass(Context context, String subjectId, long start) {
        SimpleDateFormat day = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        day.setTimeZone(SmartSchedulePlanner.ZONE);
        String date = day.format(new Date(start));
        String email = SmartScheduleReminders.email(context);
        String identity = classIdentity(context, subjectId);
        if (identity == null || !due(context, email, subjectId, date)) return "";
        String[] recipients = recipients(context, subjectId);
        // Máy chủ lập báo cáo từ dữ liệu của nó, nên phải đẩy hết lượt điểm danh lên trước.
        if (!SyncWorkScheduler.syncNow(context).isSuccess()) return "\nChưa gửi được báo cáo: chưa đồng bộ xong.";
        // Ghi nhận trước khi gửi: thà thiếu một email còn hơn gửi trùng khi worker chạy lại.
        synchronized (AutoReport.class) {
            if (!identity.equals(classIdentity(context, subjectId))
                    || !java.util.Objects.equals(email, SmartScheduleReminders.email(context))
                    || !due(context, email, subjectId, date)
                    || !java.util.Arrays.equals(recipients, recipients(context, subjectId))) return "";
            if (!prefs(context).edit().putString("sent\n" + identity, date).commit())
                return "\nChưa gửi báo cáo vì không lưu được trạng thái gửi.";
        }
        CountDownLatch finished = new CountDownLatch(1);
        String[] error = {"máy chủ chưa trả lời"};
        EmailService.sendSubjectReport(context, subjectId, date, date, recipients, new EmailService.EmailCallback() {
            @Override public void onSuccess() { error[0] = null; finished.countDown(); }
            @Override public void onError(String message) { error[0] = message; finished.countDown(); }
        });
        try {
            finished.await(3, TimeUnit.MINUTES);
        } catch (InterruptedException stopped) {
            Thread.currentThread().interrupt();
        }
        return error[0] == null ? "\nĐã gửi báo cáo tới " + recipients.length + " người nhận."
                : "\nChưa gửi được báo cáo: " + error[0];
    }
}
