package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Điều chỉnh chuyên cần do giảng viên nhập: vắng có phép và buổi quét nhầm.
 * Chỉ lưu trên máy này, không đồng bộ và không sửa bảng checkin_history. Ngày lưu dạng yyyyMMdd.
 */
final class AttendanceAdjustments {
    static final int MAX_REASON = 300;
    static final int MAX_SESSIONS = 200;

    private AttendanceAdjustments() { }

    static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS local_attendance_excused (subject_id TEXT NOT NULL,"
                + "student_id TEXT NOT NULL,day TEXT NOT NULL,reason TEXT NOT NULL,created_at INTEGER NOT NULL,"
                + "created_by TEXT NOT NULL,PRIMARY KEY(subject_id,student_id,day))");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_attendance_ignored_days (subject_id TEXT NOT NULL,"
                + "day TEXT NOT NULL,created_at INTEGER NOT NULL,created_by TEXT NOT NULL,"
                + "PRIMARY KEY(subject_id,day))");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_attendance_plan (subject_id TEXT NOT NULL PRIMARY KEY,"
                + "sessions INTEGER NOT NULL)");
    }

    /** Tổng số buổi cả kì do giảng viên nhập; 0 là chưa nhập. */
    static int plannedSessions(SQLiteDatabase db, String subjectId) {
        try (Cursor row = db.rawQuery("SELECT sessions FROM local_attendance_plan WHERE subject_id=?",
                new String[]{subjectId})) {
            return row.moveToFirst() ? row.getInt(0) : 0;
        }
    }

    static void setPlannedSessions(Context context, String subjectId, int sessions) {
        if (sessions < 0 || sessions > MAX_SESSIONS) throw new IllegalArgumentException("Số buổi từ 1 đến " + MAX_SESSIONS);
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            if (sessions == 0) {
                db.delete("local_attendance_plan", "subject_id=?", new String[]{subjectId});
                return;
            }
            ContentValues row = new ContentValues();
            row.put("subject_id", subjectId);
            row.put("sessions", sessions);
            db.insertWithOnConflict("local_attendance_plan", null, row, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    static void excuse(Context context, String subjectId, String studentId, String date, String reason) {
        String why = reason == null ? "" : reason.trim();
        if (why.isEmpty() || why.length() > MAX_REASON) throw new IllegalArgumentException("Cần nhập lý do vắng có phép");
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            try (Cursor enrolled = db.rawQuery("SELECT 1 FROM enrollments WHERE subject_id=? AND student_id=?",
                    new String[]{subjectId, studentId})) {
                if (!enrolled.moveToFirst()) throw new IllegalArgumentException("Sinh viên không thuộc môn học");
            }
            ContentValues row = stamp(subjectId, date);
            row.put("student_id", studentId);
            row.put("reason", why);
            db.insertWithOnConflict("local_attendance_excused", null, row, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    static void unexcuse(Context context, String subjectId, String studentId, String date) {
        synchronized (DatabaseWriteLock.class) {
            writable(context, subjectId).delete("local_attendance_excused",
                    "subject_id=? AND student_id=? AND day=?", new String[]{subjectId, studentId, key(date)});
        }
    }

    static void setIgnored(Context context, String subjectId, String date, boolean ignored) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            if (ignored) {
                db.insertWithOnConflict("local_attendance_ignored_days", null, stamp(subjectId, date),
                        SQLiteDatabase.CONFLICT_REPLACE);
            } else {
                db.delete("local_attendance_ignored_days", "subject_id=? AND day=?",
                        new String[]{subjectId, key(date)});
            }
        }
    }

    /** Các ngày bị loại khỏi thống kê của môn. */
    static Set<String> ignoredDays(SQLiteDatabase db, String subjectId) {
        Set<String> days = new HashSet<>();
        try (Cursor rows = db.rawQuery("SELECT day FROM local_attendance_ignored_days WHERE subject_id=?",
                new String[]{subjectId})) {
            while (rows.moveToNext()) days.add(rows.getString(0));
        }
        return days;
    }

    /** Mã sinh viên -> (ngày -> lý do). */
    static Map<String, Map<String, String>> excused(SQLiteDatabase db, String subjectId) {
        Map<String, Map<String, String>> result = new HashMap<>();
        try (Cursor rows = db.rawQuery("SELECT student_id,day,reason FROM local_attendance_excused WHERE subject_id=?",
                new String[]{subjectId})) {
            while (rows.moveToNext()) {
                Map<String, String> days = result.get(rows.getString(0));
                if (days == null) result.put(rows.getString(0), days = new HashMap<>());
                days.put(rows.getString(1), rows.getString(2));
            }
        }
        return result;
    }

    private static SQLiteDatabase writable(Context context, String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId))
            throw new SecurityException("Không có quyền điều chỉnh chuyên cần");
        return helper.getWritableDatabase();
    }

    private static ContentValues stamp(String subjectId, String date) {
        ContentValues row = new ContentValues();
        row.put("subject_id", subjectId);
        row.put("day", key(date));
        row.put("created_at", System.currentTimeMillis());
        row.put("created_by", AccessPolicy.email());
        return row;
    }

    private static String key(String date) {
        String key = DatabaseHelper.dateKey(date);
        if (key == null || !key.matches("\\d{8}")) throw new IllegalArgumentException("Ngày không hợp lệ");
        return key;
    }
}
