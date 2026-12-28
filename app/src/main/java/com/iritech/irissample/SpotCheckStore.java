package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import java.text.SimpleDateFormat;
import java.util.HashSet;
import java.util.Set;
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
        final String studentId, name, result, method, slot;
        Item(String studentId, String name, String result, String method, String slot) {
            this.slot = slot;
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

    private static String currentSlot(SQLiteDatabase db, String subject) {
        Date now = new Date();
        SimpleDateFormat day = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
        day.setTimeZone(SmartSchedulePlanner.ZONE);
        return AttendanceRecorder.currentSlot(db, subject, day.format(now), now);
    }

    private static Set<String> present(SQLiteDatabase db, String subject, String slot) {
        Set<String> ids = new HashSet<>();
        String day = slot.substring(0, 8);
        for (AttendanceSummary.Row row : AttendanceSummary.load(db, subject, day, day).rows)
            if (row.firstTimes.containsKey(slot)) ids.add(row.studentId);
        return ids;
    }

    static int draw(Context context, String subjectId, int count, Random random) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            String slot = currentSlot(db, subjectId);
            Set<String> eligible = present(db, subjectId, slot);
            try (Cursor rows = db.rawQuery("SELECT student_id FROM local_spot_checks WHERE subject_id=? AND day=?",
                    new String[]{subjectId, slot})) {
                while (rows.moveToNext()) eligible.remove(rows.getString(0));
            }
            List<String> pool = new ArrayList<>(eligible);
            Collections.shuffle(pool, random);
            int picked = Math.min(count, pool.size());
            db.beginTransaction();
            try {
                for (int i = 0; i < picked; i++) save(db, subjectId, slot, pool.get(i), PENDING, "");
                db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
            return picked;
        }
    }

    static boolean mark(Context context, String subjectId, String studentId, String result, String method, String expectedSlot) {
        synchronized (DatabaseWriteLock.class) {
            SQLiteDatabase db = writable(context, subjectId);
            String slot = currentSlot(db, subjectId);
            if (!slot.equals(expectedSlot) || !present(db, subjectId, slot).contains(studentId)) return false;
            ContentValues values = new ContentValues();
            values.put("result", result);
            values.put("method", method);
            values.put("checked_at", System.currentTimeMillis());
            values.put("checked_by", AccessPolicy.email());
            return db.update("local_spot_checks", values, "subject_id=? AND day=? AND student_id=?",
                    new String[]{subjectId, slot, studentId}) == 1;
        }
    }

    static List<Item> items(SQLiteDatabase db, String subjectId) {
        List<Item> items = new ArrayList<>();
        String slot = currentSlot(db, subjectId);
        Set<String> eligible = present(db, subjectId, slot);
        try (Cursor rows = db.rawQuery("SELECT c.student_id,s.full_name,c.result,c.method "
                + "FROM local_spot_checks c JOIN students s ON s.student_id=c.student_id "
                + "WHERE c.subject_id=? AND c.day=? ORDER BY 2,1", new String[]{subjectId, slot})) {
            while (rows.moveToNext()) if (eligible.contains(rows.getString(0)))
                items.add(new Item(rows.getString(0), rows.getString(1), rows.getString(2), rows.getString(3), slot));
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
        db.insertOrThrow("local_spot_checks", null, row);
    }

    private static SQLiteDatabase writable(Context context, String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId))
            throw new SecurityException("Không có quyền kiểm tra lớp này");
        return helper.getWritableDatabase();
    }
}
