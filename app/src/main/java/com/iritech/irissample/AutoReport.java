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

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    static String[] recipients(Context context, String subjectId) {
        String saved = prefs(context).getString(key(context, subjectId), "");
        return saved.isEmpty() ? new String[0] : saved.split("\n");
    }

    static boolean enabled(Context context, String subjectId) {
        return recipients(context, subjectId).length > 0;
    }

    static void enable(Context context, String subjectId, String[] recipients) {
        if (recipients.length == 0 || recipients.length > 20) throw new IllegalArgumentException("Chọn từ 1 đến 20 người nhận");
        prefs(context).edit().putString(key(context, subjectId), android.text.TextUtils.join("\n", recipients)).apply();
    }

    static void disable(Context context, String subjectId) {
        prefs(context).edit().remove(key(context, subjectId)).apply();
    }

    /** Buổi này có nên gửi không; tách riêng để kiểm tra được mà không cần mạng. */
    static boolean due(Context context, String email, String subjectId, String date) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!new AndroidSyncPrefs(context).isServerMode() || !enabled(context, subjectId)
                || !"SUPER_ADMIN".equals(helper.getAdminRole(email))
                || date.equals(prefs(context).getString("sent\n" + key(context, subjectId), null))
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
        if (!due(context, SmartScheduleReminders.email(context), subjectId, date)) return "";
        // Máy chủ lập báo cáo từ dữ liệu của nó, nên phải đẩy hết lượt điểm danh lên trước.
        if (!SyncWorkScheduler.syncNow(context).isSuccess()) return "\nChưa gửi được báo cáo: chưa đồng bộ xong.";
        // Ghi nhận trước khi gửi: thà thiếu một email còn hơn gửi trùng khi worker chạy lại.
        prefs(context).edit().putString("sent\n" + key(context, subjectId), date).commit();
        String[] recipients = recipients(context, subjectId);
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
