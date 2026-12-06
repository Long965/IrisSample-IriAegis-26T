package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

/** Local demo records never participate in attendance.db, its outbox, or reports. */
final class DemoAttendanceStore extends SQLiteOpenHelper {
    private final Context context;
    DemoAttendanceStore(Context context) {
        super(context.getApplicationContext(), "demo_attendance.db", null, 1);
        this.context = context.getApplicationContext();
    }
    @Override public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE checkins(owner_email TEXT NOT NULL,student_id TEXT NOT NULL,"
                + "subject_id TEXT NOT NULL,checkin_date TEXT NOT NULL,checkin_time TEXT NOT NULL,"
                + "PRIMARY KEY(owner_email,student_id,subject_id,checkin_date))");
    }
    @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        throw new IllegalStateException("Unsupported demo schema upgrade");
    }
    private boolean allowed(String subjectId) {
        return AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subjectId);
    }
    boolean record(String studentId, String subjectId, String date, String time) {
        if (!allowed(subjectId) || !MockCheckinActivity.isValidCheckinTime(time)) return false;
        try (Cursor row = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                "SELECT 1 FROM enrollments e JOIN students s ON s.student_id=e.student_id WHERE s.deleted_at IS NULL AND e.student_id=? AND e.subject_id=?", new String[]{studentId, subjectId})) {
            if (!row.moveToFirst()) return false;
        }
        ContentValues values = new ContentValues();
        values.put("owner_email", AccessPolicy.email()); values.put("student_id", studentId);
        values.put("subject_id", subjectId); values.put("checkin_date", date); values.put("checkin_time", time);
        return getWritableDatabase().insertWithOnConflict("checkins", null, values, SQLiteDatabase.CONFLICT_REPLACE) != -1;
    }
    String time(String studentId, String subjectId, String date) {
        if (!allowed(subjectId)) return null;
        try (Cursor row = getReadableDatabase().rawQuery(
                "SELECT checkin_time FROM checkins WHERE owner_email=? AND student_id=? AND subject_id=? AND checkin_date=?",
                new String[]{AccessPolicy.email(), studentId, subjectId, date})) {
            return row.moveToFirst() ? row.getString(0) : null;
        }
    }
    int clear(String subjectId, String date) {
        if (!allowed(subjectId)) return 0;
        return getWritableDatabase().delete("checkins", "owner_email=? AND subject_id=? AND checkin_date=?",
                new String[]{AccessPolicy.email(), subjectId, date});
    }
}
