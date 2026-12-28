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
        db.execSQL("CREATE TABLE IF NOT EXISTS local_class_sessions (subject_id TEXT NOT NULL,"
                + "day TEXT NOT NULL,created_at INTEGER NOT NULL,created_by TEXT NOT NULL,"
                + "PRIMARY KEY(subject_id,day))");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_join_dates (subject_id TEXT NOT NULL,"
                + "student_id TEXT NOT NULL,day TEXT NOT NULL,PRIMARY KEY(subject_id,student_id))");
        // Only a real local enrollment supplies a reliable date. A sync/import of old server
        // memberships must never turn the download date into the first day of class.
        db.execSQL("CREATE TRIGGER IF NOT EXISTS local_join_record AFTER INSERT ON local_mutation_events "
                + "WHEN NEW.action='STUDENT_ENROLL' AND NEW.subject_id IS NOT NULL BEGIN "
                + "INSERT OR REPLACE INTO local_join_dates(subject_id,student_id,day) "
                + "VALUES(NEW.subject_id,NEW.target_id,strftime('%Y%m%d',NEW.occurred_at/1000,'unixepoch','+7 hours')); END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS local_join_remove AFTER DELETE ON enrollments BEGIN "
                + "DELETE FROM local_join_dates WHERE subject_id=OLD.subject_id AND student_id=OLD.student_id; END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS local_session_remove AFTER DELETE ON subjects BEGIN "
                + "DELETE FROM local_class_sessions WHERE subject_id=OLD.subject_id; END");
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

    static void setJoinDate(Context context, String subjectId, String studentId, String label) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            if (android.database.DatabaseUtils.longForQuery(db, "SELECT COUNT(*) FROM enrollments e "
                    + "JOIN students s ON s.student_id=e.student_id WHERE e.subject_id=? AND e.student_id=? "
                    + "AND e.enrollment_status='Enrolled' AND s.deleted_at IS NULL",
                    new String[]{subjectId, studentId}) != 1) throw new IllegalArgumentException("Sinh viên không thuộc lớp");
            if (label == null) {
                db.delete("local_join_dates", "subject_id=? AND student_id=?", new String[]{subjectId, studentId});
                return;
            }
            String date = key(label);
            java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT);
            clock.setTimeZone(SmartSchedulePlanner.ZONE);
            if (date.length() != 8 || date.compareTo(clock.format(new java.util.Date())) > 0)
                throw new IllegalArgumentException("Ngày ghi danh không được sau hôm nay");
            ContentValues row = new ContentValues();
            row.put("student_id", studentId);
            row.put("subject_id", subjectId);
            row.put("day", date);
            db.insertWithOnConflict("local_join_dates", null, row, SQLiteDatabase.CONFLICT_REPLACE);
        }
    }

    static void mergeShift(Context context, String subjectId, String label) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            String slot = key(label);
            if (slot.length() != 14) throw new IllegalArgumentException("Chọn ca bổ sung");
            String[] args = {subjectId, slot};
            db.beginTransaction();
            try {
                if (db.delete("local_class_sessions", "subject_id=? AND day=?", args) != 1)
                    throw new IllegalArgumentException("Ca không còn tồn tại");
                db.delete("local_attendance_ignored_days", "subject_id=? AND day=?", args);
                db.delete("local_attendance_excused", "subject_id=? AND day=?", args);
                moveChecks(db, subjectId, slot);
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    static void moveChecks(SQLiteDatabase db, String subjectId, String slot) {
        String[] args = {subjectId, slot};
        String previous = new ShiftClock(db, subjectId).previous(slot);
        // Keep a completed check over a pending draw. For ties keep the latest check.
        db.execSQL("INSERT OR REPLACE INTO local_spot_checks "
                + "(subject_id,day,student_id,result,method,checked_at,checked_by) "
                + "SELECT c.subject_id,?,c.student_id,c.result,c.method,c.checked_at,c.checked_by "
                + "FROM local_spot_checks c LEFT JOIN local_spot_checks p ON p.subject_id=c.subject_id "
                + "AND p.student_id=c.student_id AND p.day=? WHERE c.subject_id=? AND c.day=? AND "
                + "(p.student_id IS NULL OR (c.result!='PENDING' AND p.result='PENDING') "
                + "OR ((c.result='PENDING')=(p.result='PENDING') AND c.checked_at>=p.checked_at))",
                new Object[]{previous, previous, subjectId, slot});
        db.delete("local_spot_checks", "subject_id=? AND day=?", args);
    }

    static void addSession(Context context, String subjectId, String label) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            if (!AttendanceRoster.hasStudents(context, subjectId))
                throw new IllegalArgumentException(AttendanceRoster.HINT);
            String session = key(label);
            String date = session.substring(0, 8);
            String[] range = DatabaseHelper.getInstance(context).getSubjectSemesterRange(subjectId);
            if (range != null && range[0] != null && range[1] != null && !range[1].isEmpty() && (date.compareTo(DatabaseHelper.dateKey(range[0])) < 0
                    || date.compareTo(DatabaseHelper.dateKey(range[1])) > 0))
                throw new IllegalArgumentException("Ngày nằm ngoài học kỳ");
            java.text.SimpleDateFormat clock = new java.text.SimpleDateFormat("yyyyMMdd HH:mm", java.util.Locale.ROOT);
            clock.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
            if (new ShiftClock(db, subjectId).wallTime(session).compareTo(clock.format(new java.util.Date())) > 0)
                throw new IllegalArgumentException("Chưa đến giờ học");
            AttendanceSummary current = AttendanceSummary.of(DatabaseHelper.getInstance(context), subjectId);
            if (current.sessionDays.contains(label) || current.ignoredDays.contains(label))
                throw new IllegalArgumentException("Buổi học đã tồn tại");
            if (session.endsWith(" 00:00")) throw new IllegalArgumentException("Ca bổ sung phải sau đầu ngày");
            if (session.length() > 8 && !current.sessionDays.contains(label.substring(0, 10)))
                throw new IllegalArgumentException("Hãy thêm buổi đầu ngày trước");
            db.beginTransaction();
            try {
                if (session.length() > 8) {
                    db.insertWithOnConflict("local_class_sessions", null, stamp(subjectId, label.substring(0, 10)),
                            SQLiteDatabase.CONFLICT_IGNORE);
                }
                if (db.insertWithOnConflict("local_class_sessions", null, stamp(subjectId, label),
                        SQLiteDatabase.CONFLICT_IGNORE) == -1)
                    throw new IllegalArgumentException("Buổi học đã tồn tại");
                db.setTransactionSuccessful();
            } finally {
                db.endTransaction();
            }
        }
    }

    static String key(String date) {
        if (date == null) throw new IllegalArgumentException("Ngày không hợp lệ");
        String key = DatabaseHelper.dateKey(date.length() > 10 ? date.substring(0, 10) : date);
        if (key == null || !key.matches("\\d{8}")) throw new IllegalArgumentException("Ngày không hợp lệ");
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT);
        format.setLenient(false);
        if (format.parse(key, new java.text.ParsePosition(0)) == null)
            throw new IllegalArgumentException("Ngày không hợp lệ");
        if (date.length() > 10) {
            String suffix = date.substring(10);
            if (!suffix.matches(" ([01][0-9]|2[0-3]):[0-5][0-9]")) throw new IllegalArgumentException("Giờ không hợp lệ");
            key += suffix;
        }
        return key;
    }
}
