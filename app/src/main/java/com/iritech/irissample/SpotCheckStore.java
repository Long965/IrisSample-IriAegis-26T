package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * Kiểm tra đột xuất: rút thăm vài sinh viên đã điểm danh hôm nay để gọi lại. Kết quả nằm ở bảng riêng,
 * không bao giờ sửa lượt điểm danh gốc. Chỉ lưu trên máy này.
 */
final class SpotCheckStore {
    static final String PENDING = "PENDING", PRESENT = "PRESENT", MISSING = "MISSING";
    static final String BY_FACE = "FACE", BY_HAND = "MANUAL";

    static final class Item {
        final String studentId, name, result, method;
        Item(String studentId, String name, String result, String method) {
            this.studentId = studentId;
            this.name = name;
            this.result = result;
            this.method = method;
        }
    }

    private SpotCheckStore() { }

    static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS local_spot_checks (subject_id TEXT NOT NULL,day TEXT NOT NULL,"
                + "student_id TEXT NOT NULL,result TEXT NOT NULL,method TEXT NOT NULL,checked_at INTEGER NOT NULL,"
                + "checked_by TEXT NOT NULL,PRIMARY KEY(subject_id,day,student_id))");
    }

    static String today() {
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        day.setTimeZone(SmartSchedulePlanner.ZONE);
        return day.format(new Date());
    }

    /** Rút thêm tối đa count người chưa bị gọi hôm nay; trả về số người rút được. */
    static int draw(Context context, String subjectId, int count, Random random) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            String day = today();
            List<String> pool = new ArrayList<>();
            try (Cursor rows = db.rawQuery("SELECT DISTINCT h.student_id FROM checkin_history h "
                    + "JOIN enrollments e ON e.student_id=h.student_id AND e.subject_id=h.subject_id "
                    + "JOIN students s ON s.student_id=h.student_id AND s.deleted_at IS NULL "
                    + "WHERE h.subject_id=? AND " + DatabaseHelper.sqlDateKey("h.checkin_date") + "=? "
                    + "AND h.student_id NOT IN (SELECT student_id FROM local_spot_checks WHERE subject_id=? AND day=?)",
                    new String[]{subjectId, day, subjectId, day})) {
                while (rows.moveToNext()) pool.add(rows.getString(0));
            }
            Collections.shuffle(pool, random);
            int picked = Math.min(count, pool.size());
            for (int i = 0; i < picked; i++) save(db, subjectId, day, pool.get(i), PENDING, "");
            return picked;
        }
    }

    static void mark(Context context, String subjectId, String studentId, String result, String method) {
        synchronized (DatabaseWriteLock.class) {
            save(writable(context, subjectId), subjectId, today(), studentId, result, method);
        }
    }

    static List<Item> items(SQLiteDatabase db, String subjectId) {
        List<Item> items = new ArrayList<>();
        try (Cursor rows = db.rawQuery("SELECT c.student_id,COALESCE(s.full_name,c.student_id),c.result,c.method "
                + "FROM local_spot_checks c LEFT JOIN students s ON s.student_id=c.student_id "
                + "WHERE c.subject_id=? AND c.day=? ORDER BY 2,1", new String[]{subjectId, today()})) {
            while (rows.moveToNext())
                items.add(new Item(rows.getString(0), rows.getString(1), rows.getString(2), rows.getString(3)));
        }
        return items;
    }

    private static void save(SQLiteDatabase db, String subjectId, String day, String studentId,
                             String result, String method) {
        ContentValues row = new ContentValues();
        row.put("subject_id", subjectId);
        row.put("day", day);
        row.put("student_id", studentId);
        row.put("result", result);
        row.put("method", method);
        row.put("checked_at", System.currentTimeMillis());
        row.put("checked_by", AccessPolicy.email());
        db.insertWithOnConflict("local_spot_checks", null, row, SQLiteDatabase.CONFLICT_REPLACE);
    }

    private static SQLiteDatabase writable(Context context, String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId))
            throw new SecurityException("Không có quyền kiểm tra lớp này");
        return helper.getWritableDatabase();
    }
}
