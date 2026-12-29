package com.iritech.irissample;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import java.util.UUID;

/**
 * Môn học mẫu để xem thử cảnh báo chuyên cần. Mọi dòng mẫu có uuid bắt đầu bằng "demo-" để xóa
 * đúng chỗ, không đụng dữ liệu thật và không bao giờ gửi lên máy chủ.
 */
public final class DemoData {
    static final String SUBJECT_ID = "DEMO01";
    private static final String MARK = "demo-";
    private static final int SESSIONS = 10;
    private static final String[] NAMES = {
            "Nguyễn Văn An", "Trần Thị Bình", "Lê Minh Châu",
            "Phạm Quốc Dũng", "Hoàng Thu Hà", "Vũ Đức Khang"};
    /** Số buổi vắng của từng sinh viên: hai bạn ổn, hai bạn sắp quá, hai bạn quá 20%. */
    private static final int[] ABSENT = {0, 1, 2, 2, 3, 5};

    private DemoData() { }

    static boolean exists(DatabaseHelper helper) {
        try (Cursor cursor = helper.getReadableDatabase().rawQuery(
                "SELECT 1 FROM subjects WHERE subject_id=? AND uuid LIKE '" + MARK + "%'",
                new String[]{SUBJECT_ID})) {
            return cursor.moveToFirst();
        }
    }

    /** Trả về false nếu mã môn mẫu đã được dùng. */
    static boolean create(DatabaseHelper helper, String instructorId) {
        SQLiteDatabase db = helper.getWritableDatabase();
        try (Cursor cursor = db.rawQuery("SELECT 1 FROM subjects WHERE subject_id=?",
                new String[]{SUBJECT_ID})) {
            if (cursor.moveToFirst()) return false;
        }
        remove(helper); // sinh viên mẫu có thể còn sót từ bản cũ
        helper.applyRemote(() -> {
            ContentValues subject = row();
            subject.put("subject_id", SUBJECT_ID);
            subject.put("subject_name", "Môn mẫu (dữ liệu thử)");
            subject.put(DatabaseHelper.COL_SUBJECT_CREATED_BY, instructorId);
            subject.put("instructor_id", instructorId);
            subject.put("subject_status", DatabaseHelper.STATUS_ASSIGNED);
            subject.put(DatabaseHelper.COL_SUBJECT_SEMESTER_START, day(-30));
            subject.put(DatabaseHelper.COL_SUBJECT_SEMESTER_END, day(60));
            db.insertOrThrow("subjects", null, subject);

            for (int i = 0; i < NAMES.length; i++) {
                String id = "DEMO-SV0" + (i + 1);
                ContentValues student = row();
                student.put("student_id", id);
                student.put("full_name", NAMES[i]);
                student.put("email", "sv0" + (i + 1) + "@example.com");
                db.insertOrThrow("students", null, student);

                ContentValues enrollment = row();
                enrollment.put("student_id", id);
                enrollment.put("subject_id", SUBJECT_ID);
                enrollment.put("enrollment_status", "Enrolled");
                db.insertOrThrow("enrollments", null, enrollment);

                // Buổi cũ nhất đứng đầu; bạn này vắng ABSENT[i] buổi gần nhất.
                for (int session = 0; session < SESSIONS - ABSENT[i]; session++) {
                    ContentValues checkin = row();
                    checkin.put("student_id", id);
                    checkin.put("subject_id", SUBJECT_ID);
                    checkin.put("checkin_time", "07:00:00");
                    checkin.put("checkin_date", AttendanceDate.toIso(day(-2 * (SESSIONS - session))));
                    db.insertOrThrow("checkin_history", null, checkin);
                }
            }
        });
        return true;
    }

    /** Xóa môn mẫu, sinh viên mẫu và mọi thứ phát sinh từ chúng khi dùng thử. */
    static void remove(DatabaseHelper helper) {
        SQLiteDatabase db = helper.getWritableDatabase();
        String demoStudents = "(SELECT student_id FROM students WHERE uuid LIKE '" + MARK + "%')";
        String demoSubjects = "(SELECT subject_id FROM subjects WHERE uuid LIKE '" + MARK + "%')";
        String linked = "student_id IN " + demoStudents + " OR subject_id IN " + demoSubjects;
        String[][] targets = {
                {"email_recipients", "subject_id IN " + demoSubjects},
                {"checkin_history", linked},
                {"enrollments", linked},
                {"students", "uuid LIKE '" + MARK + "%'"},
                {"subjects", "uuid LIKE '" + MARK + "%'"}};
        helper.applyRemote(() -> {
            for (String[] target : targets) {
                db.execSQL("DELETE FROM sync_outbox WHERE uuid IN (SELECT uuid FROM " + target[0]
                        + " WHERE " + target[1] + ")");
            }
            for (String local : new String[]{"local_attendance_excused", "local_attendance_ignored_days",
                    "local_attendance_plan", "local_spot_checks"})
                db.delete(local, "subject_id IN " + demoSubjects, null);
            for (String[] target : targets) db.delete(target[0], target[1], null);
        });
    }

    private static ContentValues row() {
        ContentValues values = new ContentValues();
        values.put("uuid", MARK + UUID.randomUUID());
        values.put("updated_at", System.currentTimeMillis());
        return values;
    }

    private static String day(int offset) {
        Calendar calendar = Calendar.getInstance();
        calendar.add(Calendar.DAY_OF_YEAR, offset);
        return new SimpleDateFormat("dd/MM/yyyy", Locale.US).format(calendar.getTime());
    }
}
