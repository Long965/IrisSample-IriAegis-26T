package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Profile projections deliberately exclude credentials and biometric templates. */
final class StudentDetailRepository {
    static final class Course {
        final String id, name, teacher, schedule;
        Course(String id, String name, String teacher, String schedule) {
            this.id = id; this.name = name; this.teacher = teacher; this.schedule = schedule;
        }
        @Override public String toString() { return id + " · " + name; }
    }
    static final class Checkin {
        final String courseId, courseName, date, time;
        Checkin(String courseId, String courseName, String date, String time) {
            this.courseId = courseId; this.courseName = courseName; this.date = date; this.time = time;
        }
    }
    static final class Profile {
        String id, name, email, phone, photo;
        boolean disabled, superAdmin;
        final List<Course> courses = new ArrayList<>();
        final List<Course> availableCourses = new ArrayList<>();
        final List<Course> reportCourses = new ArrayList<>();
        final List<Checkin> history = new ArrayList<>();
        /** Mã môn -> chuyên cần trong kì và các buổi được tính của môn đó. */
        final java.util.Map<String, AttendanceSummary.Row> absences = new java.util.HashMap<>();
        final java.util.Map<String, List<String>> sessionDays = new java.util.HashMap<>();
    }

    private final Context context;
    private final String email, server, account, scope;
    private final boolean serverMode;

    StudentDetailRepository(Context context, String email) {
        this.context = context.getApplicationContext();
        this.email = email;
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(this.context);
        server = prefs.getServerUrl(); account = prefs.getServerAccountId();
        scope = prefs.getScopeSignature(); serverMode = prefs.isServerMode();
    }

    boolean sameIdentity() {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        return email != null && Objects.equals(email, AccessPolicy.email())
                && serverMode == prefs.isServerMode() && Objects.equals(server, prefs.getServerUrl())
                && Objects.equals(account, prefs.getServerAccountId()) && Objects.equals(scope, prefs.getScopeSignature())
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && (!serverMode || !prefs.getAuthToken().isEmpty());
    }

    private boolean requireRead(DatabaseHelper helper, String studentId) {
        if (!sameIdentity()) throw new SecurityException("Phiên làm việc đã thay đổi. Vui lòng mở lại hồ sơ.");
        String role = helper.getAdminRole(email);
        if ("SUPER_ADMIN".equals(role)) return true;
        if ("ADMIN".equals(role)) {
            try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                    "SELECT 1 FROM enrollments e JOIN subjects s ON s.subject_id=e.subject_id "
                            + "WHERE e.student_id=? AND e.enrollment_status='Enrolled' AND s.instructor_id=? LIMIT 1",
                    new String[]{studentId, helper.getAdminIdByEmail(email)})) {
                if (cursor.moveToFirst()) return false;
            }
        }
        throw new SecurityException("Bạn không có quyền xem hồ sơ sinh viên này.");
    }

    Profile load(String studentId) {
        synchronized (DatabaseWriteLock.class) {
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            boolean superAdmin = requireRead(helper, studentId);
            SQLiteDatabase db = helper.getReadableDatabase();
            Profile result = new Profile();
            result.superAdmin = superAdmin;
            try (Cursor row = db.rawQuery("SELECT student_id,full_name,email,phone,photo_path,deleted_at "
                    + "FROM students WHERE student_id=?", new String[]{studentId})) {
                if (!row.moveToFirst()) throw new IllegalStateException("Không tìm thấy hồ sơ sinh viên.");
                result.id = row.getString(0); result.name = row.getString(1); result.email = row.getString(2);
                result.phone = row.getString(3); result.photo = row.getString(4); result.disabled = !row.isNull(5);
            }
            String teacherId = helper.getAdminIdByEmail(email);
            String scopeSql = superAdmin ? "" : " AND s.instructor_id=?";
            String[] args = superAdmin ? new String[]{studentId} : new String[]{studentId, teacherId};
            String courseColumns = "SELECT s.subject_id,s.subject_name,a.full_name,s.time_slot FROM subjects s "
                    + "LEFT JOIN admin a ON a.admin_id=s.instructor_id ";
            // Session snapshots live on the server; current enrollment/legacy checkins cannot enumerate them.
            try (Cursor rows = db.rawQuery(courseColumns + "WHERE 1=1" + scopeSql
                    + " ORDER BY s.subject_name,s.subject_id", superAdmin ? null : new String[]{teacherId})) {
                while (rows.moveToNext()) result.reportCourses.add(course(rows));
            }
            try (Cursor rows = db.rawQuery(courseColumns
                    + "WHERE EXISTS(SELECT 1 FROM enrollments e WHERE e.subject_id=s.subject_id AND e.student_id=? AND e.enrollment_status='Enrolled')"
                    + scopeSql + " ORDER BY s.subject_name,s.subject_id", args)) {
                while (rows.moveToNext()) result.courses.add(course(rows));
            }
            for (Course course : result.courses) {
                if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, course.id)) continue;
                AttendanceSummary summary = AttendanceSummary.of(helper, course.id);
                AttendanceSummary.Row absence = summary.row(studentId);
                if (absence == null) continue;
                result.absences.put(course.id, absence);
                java.util.List<String> eligible = new java.util.ArrayList<>();
                for (String day : summary.sessionDays) if (absence.eligible(day)) eligible.add(day);
                result.sessionDays.put(course.id, eligible);
            }
            if (!result.disabled) {
                try (Cursor rows = db.rawQuery(courseColumns
                        + "WHERE NOT EXISTS(SELECT 1 FROM enrollments e WHERE e.subject_id=s.subject_id AND e.student_id=? AND e.enrollment_status='Enrolled')"
                        + scopeSql + " ORDER BY s.subject_name,s.subject_id", args)) {
                    while (rows.moveToNext()) result.availableCourses.add(course(rows));
                }
            }
            try (Cursor rows = db.rawQuery("SELECT h.subject_id,s.subject_name,h.checkin_date,h.checkin_time "
                    + "FROM checkin_history h JOIN subjects s ON s.subject_id=h.subject_id WHERE h.student_id=?"
                    + scopeSql + " ORDER BY " + DatabaseHelper.sqlDateKey("h.checkin_date")
                    + " DESC,h.checkin_time DESC", args)) {
                while (rows.moveToNext()) result.history.add(new Checkin(rows.getString(0), rows.getString(1),
                        rows.getString(2), rows.getString(3)));
            }
            return result;
        }
    }

    void changeMembership(String studentId, String subjectId, boolean enroll) {
        if (!enroll && serverMode) {
            requireRead(DatabaseHelper.getInstance(context), studentId);
            new SubjectRemote(context, subjectId, AccessPolicy.Action.STUDENT_UNENROLL).unenroll(studentId);
            return;
        }
        synchronized (DatabaseWriteLock.class) {
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            requireRead(helper, studentId);
            if (enroll) FaceRepository.getInstance(context).students().enrollExisting(studentId, subjectId);
            else if (!helper.unenrollStudentFromSubject(studentId, subjectId))
                throw new IllegalStateException("Sinh viên không còn được ghi danh trong môn học này.");
        }
        com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(context);
    }

    private static Course course(Cursor row) {
        return new Course(row.getString(0), row.getString(1), row.getString(2), row.getString(3));
    }
}
