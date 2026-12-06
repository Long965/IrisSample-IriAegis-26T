package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** One authorized, application-context snapshot for the legacy student list. */
final class StudentListRepository {
    static final class Snapshot {
        final List<String> ids = new ArrayList<>(), names = new ArrayList<>(),
                subjects = new ArrayList<>(), photos = new ArrayList<>();
        final Set<String> attended = new HashSet<>();
        final List<String> courseIds = new ArrayList<>(), courseLabels = new ArrayList<>();
        final java.util.Map<String, Set<String>> coursesByStudent = new java.util.HashMap<>();
        final java.util.Map<String, Integer> courseCounts = new java.util.HashMap<>();
        boolean countsInOwnScope;
    }

    private final Context context;
    private final String subject;
    private final ExistingStudentEnrollmentRepository identity;

    StudentListRepository(Context context, String subject, Bundle captured) {
        this.context = context.getApplicationContext();
        this.subject = subject;
        identity = new ExistingStudentEnrollmentRepository(this.context, subject, captured);
    }

    String exportSubjectId() { return subject; }

    boolean authorized() {
        return identity.sameIdentity() && AccessPolicy.can(DatabaseHelper.getInstance(context),
                subject == null ? AccessPolicy.Action.STUDENT_GLOBAL_VIEW
                        : AccessPolicy.Action.STUDENT_VIEW, subject);
    }

    Snapshot load() {
        synchronized (DatabaseWriteLock.class) {
            if (!authorized()) throw new SecurityException();
            Snapshot result = new Snapshot();
            android.database.sqlite.SQLiteDatabase db = DatabaseHelper.getInstance(context).getReadableDatabase();
            String query = subject == null
                    ? "SELECT st.student_id,st.full_name,st.photo_path,GROUP_CONCAT(s.subject_name, ', ') "
                        + "FROM students st LEFT JOIN enrollments e ON e.student_id=st.student_id "
                        + "LEFT JOIN subjects s ON s.subject_id=e.subject_id WHERE st.deleted_at IS NULL "
                        + "GROUP BY st.student_id ORDER BY st.full_name,st.student_id"
                    : "SELECT st.student_id,st.full_name,st.photo_path,'' FROM students st "
                        + "JOIN enrollments e ON e.student_id=st.student_id WHERE st.deleted_at IS NULL "
                        + "AND e.subject_id=? ORDER BY st.full_name,st.student_id";
            try (Cursor rows = db.rawQuery(query, subject == null ? null : new String[]{subject})) {
                while (rows.moveToNext()) {
                    result.ids.add(rows.getString(0));
                    result.names.add(rows.getString(1));
                    result.photos.add(rows.getString(2));
                    String subjects = rows.getString(3);
                    result.subjects.add(subjects == null ? "Chưa có môn học" : subjects);
                }
            }
            if (subject == null) {
                // Read memberships once; filter by stable course ID, never by a concatenated name.
                try (Cursor rows = db.rawQuery("SELECT e.student_id,e.subject_id FROM enrollments e "
                        + "JOIN students st ON st.student_id=e.student_id WHERE st.deleted_at IS NULL", null)) {
                    while (rows.moveToNext()) {
                        String studentId = rows.getString(0);
                        Set<String> courses = result.coursesByStudent.get(studentId);
                        if (courses == null) {
                            courses = new HashSet<>();
                            result.coursesByStudent.put(studentId, courses);
                        }
                        courses.add(rows.getString(1));
                    }
                }
                try (Cursor rows = db.rawQuery("SELECT subject_id,subject_name FROM subjects "
                        + "ORDER BY subject_name,subject_id", null)) {
                    while (rows.moveToNext()) {
                        result.courseIds.add(rows.getString(0));
                        result.courseLabels.add(rows.getString(1) + " (" + rows.getString(0) + ")");
                    }
                }
            }
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            result.countsInOwnScope = !"SUPER_ADMIN".equals(helper.getAdminRole(AccessPolicy.email()));
            String countScope = result.countsInOwnScope ? " AND s.instructor_id=?" : "";
            String[] countArgs = result.countsInOwnScope
                    ? new String[]{helper.getAdminIdByEmail(AccessPolicy.email())} : null;
            // Count memberships, not comma-separated labels (course names may contain commas).
            try (Cursor rows = db.rawQuery("SELECT e.student_id,COUNT(DISTINCT e.subject_id) "
                    + "FROM enrollments e JOIN subjects s ON s.subject_id=e.subject_id "
                    + "JOIN students st ON st.student_id=e.student_id WHERE st.deleted_at IS NULL"
                    + countScope + " GROUP BY e.student_id", countArgs)) {
                while (rows.moveToNext()) result.courseCounts.put(rows.getString(0), rows.getInt(1));
            }
            if (subject != null) {
                java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT);
                date.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
                try (Cursor rows = db.rawQuery("SELECT student_id FROM checkin_history "
                        + "WHERE subject_id=? AND " + DatabaseHelper.sqlDateKey("checkin_date") + "=?",
                        new String[]{subject, date.format(new java.util.Date())})) {
                    while (rows.moveToNext()) result.attended.add(rows.getString(0));
                }
            }
            if (!authorized()) throw new SecurityException();
            return result;
        }
    }
}
