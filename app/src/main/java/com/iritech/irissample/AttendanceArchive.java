package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.DatabaseUtils;
import android.database.sqlite.SQLiteDatabase;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.Arrays;
import java.util.List;

/** Preserve local annotations across cache eviction, never across reused course or enrollment IDs. */
final class AttendanceArchive {
    static final String TABLE = "private_attendance_archive";
    private static final List<String> TABLES = Arrays.asList("local_class_sessions", "local_join_dates",
            "local_attendance_excused", "local_attendance_ignored_days", "local_attendance_plan",
            "local_spot_checks");

    private AttendanceArchive() { }

    static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE + " (server TEXT NOT NULL,account TEXT NOT NULL,"
                + "course_uuid TEXT NOT NULL,enrollment_uuid TEXT,kind TEXT NOT NULL,payload TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS archive_owner ON " + TABLE + "(server,account)");
    }

    // Both operations run in the same transaction as the corresponding cache delete or pull.
    static void save(Context context, SQLiteDatabase db) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        String account = prefs.getServerAccountId();
        if (account == null || account.isEmpty()) return;
        for (String table : TABLES) {
            boolean member = table.equals("local_join_dates") || table.equals("local_attendance_excused")
                    || table.equals("local_spot_checks");
            String query = "SELECT s.uuid," + (member ? "e.uuid" : "NULL") + ",a.* FROM " + table
                    + " a JOIN subjects s ON s.subject_id=a.subject_id"
                    + (member ? " JOIN enrollments e ON e.subject_id=a.subject_id AND e.student_id=a.student_id" : "");
            try (Cursor rows = db.rawQuery(query, null)) {
                while (rows.moveToNext()) {
                    if (rows.isNull(0) || rows.getString(0).isEmpty()
                            || member && (rows.isNull(1) || rows.getString(1).isEmpty()))
                        throw new IllegalStateException("Chưa xác định được lớp cần lưu.");
                    JSONObject payload = new JSONObject();
                    for (int i = 2; i < rows.getColumnCount(); i++)
                        payload.put(rows.getColumnName(i), rows.getString(i));
                    db.execSQL("INSERT INTO " + TABLE + " VALUES(?,?,?,?,?,?)", new Object[]{
                            prefs.getServerUrl(), account, rows.getString(0), rows.getString(1), table, payload.toString()});
                }
            } catch (JSONException error) { throw new IllegalStateException(error); }
        }
    }

    static void restore(Context context, SQLiteDatabase db) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        String account = prefs.getServerAccountId();
        if (!prefs.isServerMode() || account == null || account.isEmpty()
                || prefs.isScopeInvalid() || prefs.isAccountTransitionPending()) return;
        // Enrollments and courses may arrive on separate pages. Consume only matched rows.
        String query = "SELECT a.rowid,a.kind,a.payload,s.subject_id,e.student_id FROM " + TABLE + " a"
                + " JOIN subjects s ON s.uuid=a.course_uuid LEFT JOIN enrollments e"
                + " ON e.uuid=a.enrollment_uuid AND e.subject_id=s.subject_id"
                + " WHERE a.server=? AND a.account=? AND (a.enrollment_uuid IS NULL OR e.uuid IS NOT NULL)";
        java.util.List<Long> consumed = new java.util.ArrayList<>();
        try (Cursor rows = db.rawQuery(query, new String[]{prefs.getServerUrl(), account})) {
            while (rows.moveToNext()) {
                String table = rows.getString(1);
                if (!TABLES.contains(table)) continue;
                JSONObject payload = new JSONObject(rows.getString(2));
                if (!rows.getString(3).equals(payload.getString("subject_id"))
                        || payload.has("student_id") && !payload.getString("student_id").equals(rows.getString(4))) continue;
                ContentValues values = new ContentValues();
                java.util.Iterator<String> keys = payload.keys();
                while (keys.hasNext()) {
                    String key = keys.next();
                    if (!key.matches("[a-z_]+")) throw new IllegalStateException("Invalid attendance column");
                    values.put(key, payload.getString(key));
                }
                db.insertWithOnConflict(table, null, values, SQLiteDatabase.CONFLICT_IGNORE);
                consumed.add(rows.getLong(0));
            }
        } catch (JSONException error) { throw new IllegalStateException(error); }
        for (long id : consumed) db.delete(TABLE, "rowid=?", new String[]{Long.toString(id)});
    }

    // Archives belong to other accounts on this installation, never to an exported backup.
    static void retainOnRestore(SQLiteDatabase original, SQLiteDatabase restored) {
        install(restored);
        restored.delete(TABLE, null, null);
        if (original == null || !exists(original)) return;
        try (Cursor rows = original.rawQuery("SELECT * FROM " + TABLE, null)) {
            while (rows.moveToNext()) {
                ContentValues row = new ContentValues();
                DatabaseUtils.cursorRowToContentValues(rows, row);
                restored.insertOrThrow(TABLE, null, row);
            }
        }
    }

    static boolean exists(SQLiteDatabase db) {
        return DatabaseUtils.longForQuery(db, "SELECT count(*) FROM sqlite_master WHERE type='table' AND name=?",
                new String[]{TABLE}) != 0;
    }
}
