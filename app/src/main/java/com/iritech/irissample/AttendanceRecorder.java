package com.iritech.irissample;

import android.content.Context;
import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Single transactional writer used after face verification. */
final class AttendanceRecorder {
    static String currentSlot(SQLiteDatabase db, String subject, String day, Date now) {
        SimpleDateFormat clock = new SimpleDateFormat("HH:mm", Locale.ROOT);
        clock.setTimeZone(SmartSchedulePlanner.ZONE);
        try (Cursor c = db.rawQuery("SELECT day FROM local_class_sessions WHERE subject_id=? "
                + "AND day>=? AND day<=? ORDER BY day DESC LIMIT 1",
                new String[]{subject, day, day + " " + clock.format(now)})) {
            return c.moveToFirst() ? c.getString(0) : day;
        }
    }

    static boolean alreadyRecorded(SQLiteDatabase db, String subject, String student, String slot) {
        try (Cursor c = db.rawQuery("SELECT 1 FROM checkin_history WHERE student_id=? AND subject_id=? AND "
                + DatabaseHelper.sqlDateKey("checkin_date") + "=? AND COALESCE(checkin_time,'')>=? LIMIT 1",
                new String[]{student, subject, slot.substring(0, 8), slot.length() == 8 ? "" : slot.substring(9)})) {
            return c.moveToFirst();
        }
    }

    static boolean record(Context context, String studentId, String subjectId) {
        if (studentId == null || studentId.trim().isEmpty()
                || subjectId == null || subjectId.trim().isEmpty())
            throw new IllegalArgumentException("Thiếu sinh viên hoặc môn học");
        synchronized (com.iritech.irissample.DatabaseWriteLock.class) {
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)
                    || !AccessPolicy.canEditStudent(helper, subjectId, studentId))
                throw new SecurityException("Không có quyền điểm danh");
            SimpleDateFormat date = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
            SimpleDateFormat time = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
            date.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
            time.setTimeZone(date.getTimeZone());
            Date now = new Date();
            SQLiteDatabase db = helper.getWritableDatabase();
            db.beginTransaction();
            try {
                try (Cursor enrolled = db.rawQuery("SELECT 1 FROM enrollments e JOIN students s ON s.student_id=e.student_id WHERE s.deleted_at IS NULL AND e.enrollment_status='Enrolled' AND e.student_id=? AND e.subject_id=?",
                        new String[]{studentId, subjectId})) {
                    if (!enrolled.moveToFirst()) throw new IllegalStateException("Sinh viên không thuộc môn học");
                }
                String slot = currentSlot(db, subjectId, DatabaseHelper.dateKey(date.format(now)), now);
                if (AttendanceAdjustments.ignoredDays(db, subjectId).contains(slot))
                    throw new IllegalStateException("Ca này đã bị loại khỏi thống kê. Hãy khôi phục trước khi điểm danh.");
                if (alreadyRecorded(db, subjectId, studentId, slot)) return false;
                ContentValues row = new ContentValues();
                row.put("student_id", studentId); row.put("subject_id", subjectId);
                row.put("checkin_date", date.format(now)); row.put("checkin_time", time.format(now));
                db.insertOrThrow("checkin_history", null, row);
                TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.LEGACY_ATTENDANCE_RECORD, studentId, subjectId);
                db.setTransactionSuccessful();
                return true;
            } finally { db.endTransaction(); }
        }
    }
}
