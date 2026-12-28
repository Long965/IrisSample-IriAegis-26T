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
        /** Thiếu mẫu hợp lệ cho mô hình trên máy. */
        final Set<String> withoutFace = new HashSet<>();
        /** Chỉ có ở danh sách toàn trường: đang học ít nhất một môn đang diễn ra. */
        final Set<String> active = new HashSet<>();
        /** Chỉ có khi mở theo môn: giờ điểm danh hôm nay và chuyên cần trong kì của từng sinh viên. */
        final java.util.Map<String, String> checkinTimes = new java.util.HashMap<>();
        final java.util.Map<String, AttendanceSummary.Row> absences = new java.util.HashMap<>();
        final List<String> courseIds = new ArrayList<>(), courseLabels = new ArrayList<>();
        final java.util.Map<String, Set<String>> coursesByStudent = new java.util.HashMap<>();
        final java.util.Map<String, Integer> courseCounts = new java.util.HashMap<>();
        boolean countsInOwnScope;
    }

    // Validate the active model in one cursor. An avatar is not a check-in template.
    static Set<String> missingFaces(Context context, android.database.sqlite.SQLiteDatabase db) {
        boolean r50 = com.iritech.irissample.face.FaceModelConfig.isR50Active(context);
        boolean table = android.database.DatabaseUtils.longForQuery(db,
                "SELECT count(*) FROM sqlite_master WHERE type='table' AND name='face_embeddings_r50'", null) > 0;
        String vector = !r50 ? "s.embedding_512" : table ? "r.embedding_blob" : "NULL";
        String join = r50 && table ? " LEFT JOIN face_embeddings_r50 r ON r.entity_id=s.student_id AND r.user_type='students'" : "";
        Set<String> missing = new HashSet<>();
        try (Cursor c = db.rawQuery("SELECT s.student_id," + vector + " FROM students s" + join
                + " WHERE s.deleted_at IS NULL", null)) {
            while (c.moveToNext()) {
                if (c.isNull(1) || com.iritech.irissample.database.face.Mbf512EmbeddingConverter
                        .toMbf512(c.getBlob(1)) == null) missing.add(c.getString(0));
            }
        }
        return missing;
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
                        + "FROM students st LEFT JOIN enrollments e ON e.student_id=st.student_id AND e.enrollment_status='Enrolled' "
                        + "LEFT JOIN subjects s ON s.subject_id=e.subject_id WHERE st.deleted_at IS NULL "
                        + "GROUP BY st.student_id ORDER BY st.full_name,st.student_id"
                    : "SELECT st.student_id,st.full_name,st.photo_path,'' FROM students st "
                        + "JOIN enrollments e ON e.student_id=st.student_id AND e.enrollment_status='Enrolled' WHERE st.deleted_at IS NULL "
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
                        + "JOIN students st ON st.student_id=e.student_id WHERE e.enrollment_status='Enrolled' AND st.deleted_at IS NULL", null)) {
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
                    + "JOIN students st ON st.student_id=e.student_id WHERE e.enrollment_status='Enrolled' AND st.deleted_at IS NULL"
                    + countScope + " GROUP BY e.student_id", countArgs)) {
                while (rows.moveToNext()) result.courseCounts.put(rows.getString(0), rows.getInt(1));
            }
            result.withoutFace.addAll(missingFaces(context, db));
            result.withoutFace.retainAll(new HashSet<>(result.ids));
            if (subject == null) result.active.addAll(ActiveCourses.load(helper).students(db));
            if (subject != null) {
                java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.ROOT);
                date.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
                java.util.Date now = new java.util.Date();
                String slot = AttendanceRecorder.currentSlot(db, subject, date.format(now), now);
                try (Cursor rows = db.rawQuery("SELECT student_id,MIN(checkin_time) FROM checkin_history "
                        + "WHERE subject_id=? AND " + DatabaseHelper.sqlDateKey("checkin_date") + "=? AND COALESCE(checkin_time,'')>=? GROUP BY student_id",
                        new String[]{subject, slot.substring(0, 8), slot.length() == 8 ? "" : slot.substring(9)})) {
                    while (rows.moveToNext()) {
                        result.attended.add(rows.getString(0));
                        result.checkinTimes.put(rows.getString(0), rows.getString(1));
                    }
                }
                for (AttendanceSummary.Row row : AttendanceSummary.of(helper, subject).rows)
                    result.absences.put(row.studentId, row);
            }
            if (!authorized()) throw new SecurityException();
            return result;
        }
    }
}
