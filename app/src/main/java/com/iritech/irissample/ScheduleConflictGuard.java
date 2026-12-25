package com.iritech.irissample;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;

/** Must run on the caller's transaction connection, before mutations and audit. */
public final class ScheduleConflictGuard {
    private ScheduleConflictGuard() { }
    public static final class Conflict extends IllegalArgumentException {
        private final int resource;
        private final Object[] arguments;
        private Conflict(int resource, String message, Object... arguments) {
            super(message); this.resource = resource; this.arguments = arguments;
        }
        public String message(android.content.Context context) { return context.getString(resource, arguments); }
    }
    private interface Query { Cursor run(String sql, String[] args); }
    public static void enrollment(SupportSQLiteDatabase db, String student, String subject) {
        enrollment((sql,args) -> db.query(sql,args), student, subject);
    }
    private static void enrollment(Query db, String student, String subject) {
        try (Cursor existing = db.run("SELECT 1 FROM enrollments WHERE student_id=? AND subject_id=?",new String[]{student,subject})) {
            if (existing.moveToFirst()) return;
        }
        try (Cursor target = db.run("SELECT time_slot,semester_start_date,semester_end_date FROM subjects WHERE subject_id=?", new String[]{subject})) {
            if (!target.moveToFirst()) return;
            try (Cursor others = db.run("SELECT s.time_slot,s.semester_start_date,s.semester_end_date,s.subject_id FROM subjects s JOIN enrollments e ON e.subject_id=s.subject_id WHERE e.student_id=? AND e.enrollment_status IN ('Enrolled','Not Enrolled') AND s.subject_id<>?", new String[]{student,subject})) {
                while (others.moveToNext()) if (overlaps(target.getString(0),target.getString(1),target.getString(2),others.getString(0),others.getString(1),others.getString(2),others.getString(3)))
                    throw new Conflict(R.string.schedule_conflict_student, "Không thể ghi danh sinh viên " + student + ": trùng lịch học.", student);
            }
        }
    }
    private static boolean overlaps(String a,String af,String at,String b,String bf,String bt,String other) {
        try { return ScheduleOverlap.overlaps(a,af,at,b,bf,bt); }
        catch (IllegalArgumentException invalid) {
            // Lỗi nằm ở môn khác thì phải nói rõ môn nào, người dùng mới biết chỗ mà sửa.
            if (ScheduleOverlap.valid(a,af,at)) throw new Conflict(R.string.schedule_conflict_invalid_other,
                    "Chưa kiểm tra được trùng lịch: môn " + other + " có lịch học hoặc ngày học kì không hợp lệ. Hãy sửa môn đó trước.", other);
            throw new Conflict(R.string.schedule_conflict_invalid, invalid.getMessage());
        }
    }
    public static void subject(SQLiteDatabase db, String id, String slot, String from, String to, String instructor) {
        subject(db,id,slot,from,to,instructor,true);
    }
    private static void subject(SQLiteDatabase db, String id, String slot, String from, String to, String instructor, boolean checkStudents) {
        if (instructor != null) {
            try (Cursor others = db.rawQuery("SELECT time_slot,semester_start_date,semester_end_date,subject_id FROM subjects WHERE instructor_id=? AND subject_id<>?",new String[]{instructor,id})) {
                while (others.moveToNext()) if (overlaps(slot,from,to,others.getString(0),others.getString(1),others.getString(2),others.getString(3)))
                    throw new Conflict(R.string.schedule_conflict_instructor, "Không thể lưu môn học: giảng viên đã có lịch dạy trùng thời gian.");
            }
        }
        if (!checkStudents) return;
        try (Cursor others = db.rawQuery("SELECT DISTINCT b.student_id,s.time_slot,s.semester_start_date,s.semester_end_date,s.subject_id FROM enrollments a JOIN enrollments b ON a.student_id=b.student_id JOIN students st ON st.student_id=b.student_id JOIN subjects s ON s.subject_id=b.subject_id WHERE a.subject_id=? AND b.subject_id<>? AND a.enrollment_status IN ('Enrolled','Not Enrolled') AND b.enrollment_status IN ('Enrolled','Not Enrolled') AND st.deleted_at IS NULL",new String[]{id,id})) {
            while (others.moveToNext()) if (overlaps(slot,from,to,others.getString(1),others.getString(2),others.getString(3),others.getString(4)))
                throw new Conflict(R.string.schedule_conflict_student, "Không thể lưu lịch: sinh viên " + others.getString(0) + " bị trùng lịch học.", others.getString(0));
        }
    }
    public static void update(SQLiteDatabase db, String id, String slot, String instructor) {
        try (Cursor old = db.rawQuery("SELECT time_slot,semester_start_date,semester_end_date,instructor_id FROM subjects WHERE subject_id=?",new String[]{id})) {
            if (!old.moveToFirst()) return;
            if (ScheduleOverlap.sameSlot(slot,old.getString(0)) && java.util.Objects.equals(instructor,old.getString(3))) return;
            subject(db,id,slot,old.getString(1),old.getString(2),instructor,!ScheduleOverlap.sameSlot(slot,old.getString(0)));
        }
    }
    public static void assignment(SQLiteDatabase db, String id, String instructor) {
        if (instructor == null) return;
        try (Cursor old = db.rawQuery("SELECT time_slot FROM subjects WHERE subject_id=?",new String[]{id})) {
            if (old.moveToFirst()) update(db,id,old.getString(0),instructor);
        }
    }
}
