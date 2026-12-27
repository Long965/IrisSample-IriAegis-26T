package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.widget.Toast;

/** Checks the actual course roster, independent of search, pagination and today's filters. */
public final class AttendanceRoster {
    private AttendanceRoster() {}
    static final String HINT = "Môn chưa có sinh viên. Mở danh sách môn học để thêm hoặc nhập sinh viên.";

    public static boolean hasStudents(Context context, String subjectId) {
        if (subjectId == null || subjectId.trim().isEmpty()) return false;
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)) return false;
        try (Cursor rows = helper.getReadableDatabase().rawQuery(
                "SELECT 1 FROM enrollments e JOIN students s ON s.student_id=e.student_id "
                        + "WHERE e.subject_id=? AND e.enrollment_status='Enrolled' AND s.deleted_at IS NULL LIMIT 1",
                new String[]{subjectId})) {
            return rows.moveToFirst();
        }
    }

    public static boolean requireStudents(Context context, String subjectId) {
        if (hasStudents(context, subjectId)) return true;
        AppNotice.makeText(context, HINT, Toast.LENGTH_LONG).show();
        return false;
    }
}
