package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.*;

/** Reconcile against the last acknowledged calendar. Absence reasons stay on this device. */
final class AttendanceCalendarSync {
    private static final Set<String> active = new HashSet<>();
    private final Activity screen;
    private final String subject, course, key, pending;
    private final SharedPreferences prefs;
    private final ExistingStudentEnrollmentRepository actor;
    private final long revision;
    private CalendarFacts local, base, remote;
    private int version;
    private final int retry;

    static void publish(Activity screen, String subject, boolean changed) {
        start(screen, subject, changed, 0);
    }

    private static void start(Activity screen, String subject, boolean changed, int retry) {
        AndroidSyncPrefs auth = new AndroidSyncPrefs(screen);
        if (!auth.isServerMode() || auth.getServerAccountId() == null || subject == null) return;
        SQLiteDatabase db = DatabaseHelper.getInstance(screen).getReadableDatabase();
        String course = uuid(db, subject);
        if (course == null) return;
        AttendanceCalendarSync sync = new AttendanceCalendarSync(screen, subject, course, auth, changed, retry);
        if (!TermApi.allowed(screen, subject, false) || !active.add(sync.key)) return;
        TermApi.request(screen, subject, "attendance-calendar", null, sync::received);
    }

    private AttendanceCalendarSync(Activity screen, String subject, String course, AndroidSyncPrefs auth,
                                   boolean changed, int retry) {
        this.screen = screen;
        this.subject = subject;
        this.course = course;
        this.retry = retry;
        actor = new ExistingStudentEnrollmentRepository(screen, subject, ExistingStudentEnrollmentRepository.identity(screen));
        prefs = screen.getSharedPreferences("calendar_sync", Context.MODE_PRIVATE);
        key = auth.getServerUrl() + "\n" + auth.getServerAccountId() + "\n" + course;
        pending = "pending:" + key;
        revision = prefs.getLong(pending, 0) + (changed ? 1 : 0);
        if (changed) prefs.edit().putLong(pending, revision).apply();
    }

    private static String uuid(SQLiteDatabase db, String subject) {
        try (Cursor c = db.rawQuery("SELECT uuid FROM subjects WHERE subject_id=?", new String[]{subject})) {
            return c.moveToFirst() ? c.getString(0) : null;
        }
    }

    private CalendarFacts snapshot(SQLiteDatabase db) {
        CalendarFacts data = new CalendarFacts();
        String[] args = {subject};
        try (Cursor c = db.rawQuery("SELECT day FROM local_class_sessions WHERE subject_id=?", args)) {
            while (c.moveToNext()) data.sessions.add(c.getString(0));
        }
        try (Cursor c = db.rawQuery("SELECT student_id,day FROM local_join_dates WHERE subject_id=?", args)) {
            while (c.moveToNext()) data.joined.put(c.getString(0), c.getString(1));
        }
        for (Map.Entry<String,Map<String,String>> item : AttendanceAdjustments.excused(db, subject).entrySet())
            data.excused.put(item.getKey(), new TreeSet<>(item.getValue().keySet()));
        data.ignored.addAll(AttendanceAdjustments.ignoredDays(db, subject));
        return data;
    }

    private boolean current() {
        return actor.sameIdentity() && TermApi.allowed(screen, subject, false)
                && course.equals(uuid(DatabaseHelper.getInstance(screen).getReadableDatabase(), subject));
    }

    private void received(JSONObject result, String error) {
        try {
            if (error != null || result == null || !current() || !course.equals(result.getString("course"))) {
                fail();
                return;
            }
            version = result.getInt("version");
            remote = CalendarFacts.read(result.getJSONObject("data"));
            local = snapshot(DatabaseHelper.getInstance(screen).getReadableDatabase());
            String saved = prefs.getString("base:" + key, null);
            base = saved == null ? new CalendarFacts() : CalendarFacts.read(new JSONObject(saved));
            // A response may be lost after the server committed our POST. Rebase later
            // edits on the local snapshot that generated it, not on an older acknowledgement.
            String sent = prefs.getString("sent:" + key, null);
            if (sent != null && sent.equals(remote.json().toString())) {
                String source = prefs.getString("source:" + key, null);
                base = source == null ? new CalendarFacts() : CalendarFacts.read(new JSONObject(source));
            }
            List<String> conflicts = new ArrayList<>();
            CalendarFacts merged = CalendarFacts.merge(base, local, remote, conflicts, false);
            if (conflicts.isEmpty()) {
                submit(merged);
            } else if (!screen.isFinishing() && !screen.isDestroyed()) {
                active.remove(key);
                new AlertDialog.Builder(screen).setTitle("Ngày ghi danh khác nhau")
                        .setMessage("Mã sinh viên · Trên máy / Máy chủ\n" + android.text.TextUtils.join("\n", conflicts))
                        .setPositiveButton("Giữ trên máy", (d,w) -> choose(true))
                        .setNegativeButton("Dùng máy chủ", (d,w) -> choose(false))
                        .setNeutralButton("Để sau", null).show();
            } else fail();
        } catch (RuntimeException | JSONException e) { fail(); }
    }

    private void choose(boolean here) {
        if (!active.add(key)) return;
        submit(CalendarFacts.merge(base, local, remote, new ArrayList<>(), here));
    }

    private void submit(CalendarFacts merged) {
        try {
            if (!current()) { fail(); return; }
            if (revision != prefs.getLong(pending, 0)) { restart(); return; }
            JSONObject data = merged.json();
            if (data.toString().equals(remote.json().toString())) {
                finish(merged, version);
                return;
            }
            JSONObject request = new JSONObject().put("course", course).put("version", version).put("data", data);
            prefs.edit().putString("sent:" + key, data.toString())
                    .putString("source:" + key, local.json().toString()).apply();
            TermApi.request(screen, subject, "attendance-calendar", request, (result, error) -> {
                if ("STALE_CALENDAR".equals(error) && retry < 2) restart();
                else if (error != null || result == null || result.optInt("version") < 1) fail();
                else finish(merged, result.optInt("version"));
            });
        } catch (JSONException | RuntimeException e) { fail(); }
    }

    private void restart() {
        active.remove(key);
        if (current()) start(screen, subject, false, retry + 1);
    }

    private void finish(CalendarFacts merged, int savedVersion) {
        try {
            synchronized (DatabaseWriteLock.class) {
                if (!current()) { fail(); return; }
                SQLiteDatabase db = DatabaseHelper.getInstance(screen).getWritableDatabase();
                db.beginTransaction();
                try {
                    if (!snapshot(db).json().toString().equals(local.json().toString())) {
                        restart();
                        return;
                    }
                    apply(db, merged);
                    db.setTransactionSuccessful();
                } finally { db.endTransaction(); }
                prefs.edit().putInt(key, savedVersion).putString("base:" + key, merged.json().toString())
                        .remove("sent:" + key).remove("source:" + key).remove(pending).apply();
            }
            active.remove(key);
            if (screen instanceof AttendanceWarningActivity && !screen.isFinishing() && !screen.isDestroyed())
                ((AttendanceWarningActivity) screen).load();
        } catch (RuntimeException | JSONException e) { fail(); }
    }

    private void apply(SQLiteDatabase db, CalendarFacts merged) {
        updateDays(db, "local_class_sessions", local.sessions, merged.sessions);
        for (String day : local.sessions) {
            if (day.length() == 14 && !merged.sessions.contains(day))
                AttendanceAdjustments.moveChecks(db, subject, day);
        }
        updateDays(db, "local_attendance_ignored_days", local.ignored, merged.ignored);
        for (String sid : local.joined.keySet()) if (!merged.joined.containsKey(sid))
            db.delete("local_join_dates","subject_id=? AND student_id=?",new String[]{subject,sid});
        for (String sid : merged.joined.keySet()) if (!merged.joined.get(sid).equals(local.joined.get(sid)))
            db.execSQL("INSERT OR REPLACE INTO local_join_dates(subject_id,student_id,day) VALUES(?,?,?)",
                    new Object[]{subject,sid,merged.joined.get(sid)});
        for (String sid : local.excused.keySet()) for (String day : local.exemptions(sid))
            if (!merged.exemptions(sid).contains(day))
                db.delete("local_attendance_excused","subject_id=? AND student_id=? AND day=?",new String[]{subject,sid,day});
        for (String sid : merged.excused.keySet()) for (String day : merged.exemptions(sid))
            if (!local.exemptions(sid).contains(day))
                db.execSQL("INSERT INTO local_attendance_excused(subject_id,student_id,day,reason,created_at,created_by) VALUES(?,?,?,?,?,?)",
                        new Object[]{subject,sid,day,"Đã duyệt trên máy chủ",System.currentTimeMillis(),"server"});
    }

    private void updateDays(SQLiteDatabase db, String table, Set<String> before, Set<String> after) {
        for (String day : before) if (!after.contains(day))
            db.delete(table, "subject_id=? AND day=?", new String[]{subject,day});
        for (String day : after) if (!before.contains(day))
            db.execSQL("INSERT INTO " + table + "(subject_id,day,created_at,created_by) VALUES(?,?,?,?)",
                    new Object[]{subject,day,System.currentTimeMillis(),"server"});
    }

    private void fail() {
        active.remove(key);
        if (actor.sameIdentity()) AppNotice.makeText(screen.getApplicationContext(),
                "Chưa đồng bộ lịch chuyên cần. Dữ liệu trên máy được giữ lại. Mở lại Cảnh báo chuyên cần để thử lại.",
                Toast.LENGTH_LONG).show();
    }
}
