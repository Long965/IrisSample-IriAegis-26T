package com.iritech.irissample;

import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import java.util.concurrent.TimeUnit;

/** Nhắc sao lưu khi dữ liệu chỉ nằm trên máy; nối máy chủ rồi thì không cần. */
final class BackupReminder {
    static final int REMIND_AFTER_DAYS = 14;
    private static final String KEY = "last_backup_at";

    private BackupReminder() { }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("backup_reminder", Context.MODE_PRIVATE);
    }

    static void markDone(Context context) {
        prefs(context).edit().putLong(KEY, System.currentTimeMillis()).apply();
    }

    /** -1: chưa cần nhắc; 0: có dữ liệu điểm danh mà chưa sao lưu lần nào; còn lại là số ngày đã qua. */
    static int overdueDays(Context context, DatabaseHelper helper) {
        if (new AndroidSyncPrefs(context).isServerMode()
                || !AccessPolicy.can(helper, AccessPolicy.Action.BACKUP, null)) return -1;
        long last = prefs(context).getLong(KEY, 0);
        if (last == 0) {
            try (Cursor any = helper.getReadableDatabase().rawQuery(
                    "SELECT 1 FROM checkin_history WHERE subject_id<>? LIMIT 1", new String[]{DemoData.SUBJECT_ID})) {
                return any.moveToFirst() ? 0 : -1;
            }
        }
        long days = TimeUnit.MILLISECONDS.toDays(System.currentTimeMillis() - last);
        return days >= REMIND_AFTER_DAYS ? (int) days : -1;
    }
}
