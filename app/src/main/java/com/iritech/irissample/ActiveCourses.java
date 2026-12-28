package com.iritech.irissample;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Môn đang diễn ra trong phạm vi của người đăng nhập. Trang chủ và danh sách sinh viên dùng chung
 * cách đếm này để con số trên thẻ luôn khớp với danh sách mở ra.
 */
final class ActiveCourses {
    /** Đủ ngày kì và hôm nay nằm trong kì. */
    final Set<String> ids = new HashSet<>();
    /** Thiếu ngày bắt đầu hoặc kết thúc nên không biết còn học hay không: mã môn và tên môn. */
    final Map<String, String> undated = new LinkedHashMap<>();

    static ActiveCourses load(DatabaseHelper helper) {
        ActiveCourses result = new ActiveCourses();
        boolean global = "SUPER_ADMIN".equals(helper.getAdminRole(AccessPolicy.email()));
        String own = global ? null : helper.getAdminIdByEmail(AccessPolicy.email());
        if (!global && own == null) return result;
        long now = System.currentTimeMillis();
        try (Cursor rows = helper.getReadableDatabase().rawQuery(
                "SELECT subject_id,semester_start_date,semester_end_date,subject_name FROM subjects"
                        + (global ? "" : " WHERE instructor_id=?") + " ORDER BY subject_name,subject_id",
                global ? null : new String[]{own})) {
            while (rows.moveToNext()) {
                if (!SmartSchedulePlanner.inSemester(rows.getString(1), rows.getString(2), now)) continue;
                if (blank(rows.getString(1)) || blank(rows.getString(2)))
                    result.undated.put(rows.getString(0), rows.getString(3));
                else result.ids.add(rows.getString(0));
            }
        }
        return result;
    }

    /** Học nhiều môn đang diễn ra vẫn chỉ tính một lần. */
    Set<String> students(SQLiteDatabase db) {
        Set<String> students = new HashSet<>();
        if (ids.isEmpty()) return students;
        try (Cursor rows = db.rawQuery("SELECT e.student_id,e.subject_id FROM enrollments e "
                + "JOIN students st ON st.student_id=e.student_id WHERE e.enrollment_status='Enrolled' AND st.deleted_at IS NULL", null)) {
            while (rows.moveToNext()) if (ids.contains(rows.getString(1))) students.add(rows.getString(0));
        }
        return students;
    }

    private static boolean blank(String value) {
        return value == null || value.trim().isEmpty();
    }
}
