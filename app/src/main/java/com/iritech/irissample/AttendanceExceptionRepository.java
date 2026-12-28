package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.*;

/** Local supervised exception queue. Evidence/reasons stay private and never enter audit metadata. */
final class AttendanceExceptionRepository {
    static final String ATTENDANCE = "ATTENDANCE", FACE_UPDATE = "FACE_UPDATE";
    private final Context context;
    private final String subject;
    private final ExistingStudentEnrollmentRepository identity;
    static final class Row {
        String id, student, kind, reason, day, status, note, actor;
        long created;
    }
    AttendanceExceptionRepository(Context context, String subject, Bundle captured) {
        this.context = context.getApplicationContext(); this.subject = subject;
        identity = new ExistingStudentEnrollmentRepository(this.context, subject, captured);
    }
    boolean authorized() {
        return subject != null && !subject.trim().isEmpty() && identity.sameIdentity()
                && !new AndroidSyncPrefs(context).isServerMode()
                && AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subject);
    }
    private void require() { if (!authorized()) throw new SecurityException(); }
    private boolean enrolled(SQLiteDatabase db, String student) {
        try (Cursor c = db.rawQuery("SELECT 1 FROM enrollments e JOIN students s ON s.student_id=e.student_id "
                + "WHERE e.subject_id=? AND e.student_id=? AND e.enrollment_status='Enrolled' AND s.deleted_at IS NULL", new String[]{subject,student})) { return c.moveToFirst(); }
    }
    static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS local_attendance_exceptions (request_id TEXT PRIMARY KEY,subject_id TEXT NOT NULL,"
                + "student_id TEXT NOT NULL,kind TEXT NOT NULL CHECK(kind IN ('ATTENDANCE','FACE_UPDATE')),reason TEXT NOT NULL,"
                + "evidence BLOB NOT NULL,evidence_hash TEXT NOT NULL,day TEXT NOT NULL,created_at INTEGER NOT NULL,created_by TEXT NOT NULL)");
        db.execSQL("CREATE INDEX IF NOT EXISTS local_exception_course ON local_attendance_exceptions(subject_id,created_at)");
        db.execSQL("CREATE TABLE IF NOT EXISTS local_attendance_exception_decisions (request_id TEXT PRIMARY KEY "
                + "REFERENCES local_attendance_exceptions(request_id),decision TEXT NOT NULL CHECK(decision IN ('APPROVED','REJECTED')),"
                + "note TEXT NOT NULL,decided_at INTEGER NOT NULL,decided_by TEXT NOT NULL)");
        // Preserve append-only evidence, but never expose it to a new class reusing the code.
        db.execSQL("CREATE TABLE IF NOT EXISTS local_retired_requests (request_id TEXT PRIMARY KEY)");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS retire_class_requests AFTER DELETE ON subjects BEGIN "
                + "INSERT OR IGNORE INTO local_retired_requests SELECT request_id FROM local_attendance_exceptions "
                + "WHERE subject_id=OLD.subject_id; END");
        db.execSQL("CREATE VIEW IF NOT EXISTS current_class_requests AS SELECT * FROM local_attendance_exceptions r "
                + "WHERE NOT EXISTS (SELECT 1 FROM local_retired_requests t WHERE t.request_id=r.request_id)");
        for (String table : new String[]{"local_attendance_exceptions","local_attendance_exception_decisions"}) {
            db.execSQL("CREATE TRIGGER IF NOT EXISTS "+table+"_immutable_update BEFORE UPDATE ON "+table+" BEGIN SELECT RAISE(ABORT,'Exception is append only'); END");
            db.execSQL("CREATE TRIGGER IF NOT EXISTS "+table+"_immutable_delete BEFORE DELETE ON "+table+" BEGIN SELECT RAISE(ABORT,'Exception is append only'); END");
        }
    }
    static String today() {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd",Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh")); return format.format(new Date());
    }
    private String actor(SQLiteDatabase db) {
        try (Cursor c = db.rawQuery("SELECT admin_id FROM admin WHERE email=?",new String[]{AccessPolicy.email()})) {
            if (!c.moveToFirst()) throw new SecurityException(); return c.getString(0);
        }
    }
    private static String digest(byte[] bytes) {
        try {
            byte[] value = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder s = new StringBuilder(); for (byte b:value) s.append(String.format(Locale.ROOT,"%02x",b&255)); return s.toString();
        } catch (java.security.NoSuchAlgorithmException error) { throw new IllegalStateException(error); }
    }
    private static String note(String value, int minimum) {
        if (value == null || value.trim().length()<minimum || value.trim().length()>1000) throw new IllegalArgumentException();
        return value.trim();
    }
    String submit(String student, String kind, String reason, byte[] evidence) {
        reason = note(reason,10);
        if (!(ATTENDANCE.equals(kind)||FACE_UPDATE.equals(kind)) || evidence==null || evidence.length<100 || evidence.length>262144)
            throw new IllegalArgumentException();
        android.graphics.BitmapFactory.Options bounds = new android.graphics.BitmapFactory.Options(); bounds.inJustDecodeBounds=true;
        android.graphics.BitmapFactory.decodeByteArray(evidence,0,evidence.length,bounds);
        if (bounds.outWidth<32 || bounds.outHeight<32 || bounds.outWidth>1024 || bounds.outHeight>1024) throw new IllegalArgumentException();
        synchronized (DatabaseWriteLock.class) {
            require(); SQLiteDatabase db=DatabaseHelper.getInstance(context).getWritableDatabase();
            if (!enrolled(db,student)) throw new SecurityException();
            db.beginTransaction();
            try {
                String id=UUID.randomUUID().toString(); ContentValues row=new ContentValues();
                row.put("request_id",id); row.put("subject_id",subject); row.put("student_id",student); row.put("kind",kind);
                row.put("reason",reason); row.put("evidence",evidence); row.put("evidence_hash",digest(evidence));
                row.put("day",today()); row.put("created_at",System.currentTimeMillis()); row.put("created_by",actor(db));
                db.insertOrThrow("local_attendance_exceptions",null,row);
                TransactionalOperationAudit.record(context,db,TransactionalOperationAudit.Action.EXCEPTION_SUBMIT,id,subject);
                require(); db.setTransactionSuccessful(); return id;
            } finally { db.endTransaction(); }
        }
    }
    List<Row> list(int offset) {
        if (offset<0) throw new IllegalArgumentException();
        synchronized (DatabaseWriteLock.class) {
            require(); List<Row> result=new ArrayList<>();
            try (Cursor c=DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT r.request_id,r.student_id,r.kind,r.reason,r.day,r.created_at,COALESCE(d.decision,'PENDING'),d.note,d.decided_by "
                    + "FROM current_class_requests r LEFT JOIN local_attendance_exception_decisions d ON d.request_id=r.request_id "
                    + "WHERE r.subject_id=? ORDER BY r.created_at DESC,r.request_id LIMIT 50 OFFSET ?",new String[]{subject,String.valueOf(offset)})) {
                while(c.moveToNext()) { Row r=new Row(); r.id=c.getString(0);r.student=c.getString(1);r.kind=c.getString(2);r.reason=c.getString(3);
                    r.day=c.getString(4);r.created=c.getLong(5);r.status=c.getString(6);r.note=c.getString(7);r.actor=c.getString(8);result.add(r); }
            }
            require(); return result;
        }
    }
    byte[] evidence(String id) {
        synchronized (DatabaseWriteLock.class) {
            require();
            try(Cursor c=DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT evidence,evidence_hash FROM current_class_requests WHERE request_id=? AND subject_id=?",new String[]{id,subject})) {
                if(!c.moveToFirst()) throw new IllegalArgumentException(); byte[] bytes=c.getBlob(0);
                if(!digest(bytes).equals(c.getString(1))) throw new IllegalStateException(); return bytes;
            }
        }
    }
    void decide(String id, boolean approve, String explanation) {
        explanation=note(explanation,10);
        synchronized(DatabaseWriteLock.class) {
            require(); SQLiteDatabase db=DatabaseHelper.getInstance(context).getWritableDatabase(); db.beginTransaction();
            try {
                String student,kind,day; long submitted;
                try(Cursor c=db.rawQuery("SELECT student_id,kind,day,created_at FROM current_class_requests r WHERE request_id=? AND subject_id=? "
                        + "AND NOT EXISTS(SELECT 1 FROM local_attendance_exception_decisions d WHERE d.request_id=r.request_id)",new String[]{id,subject})) {
                    if(!c.moveToFirst()) throw new IllegalStateException(); student=c.getString(0);kind=c.getString(1);day=c.getString(2);submitted=c.getLong(3);
                }
                if(approve && (!enrolled(db,student) || !AccessPolicy.canEditStudent(DatabaseHelper.getInstance(context),subject,student))) throw new SecurityException();
                if(approve && ATTENDANCE.equals(kind)) {
                    String date = DatabaseHelper.dateKey(day);
                    String requestSlot = AttendanceRecorder.currentSlot(db, subject, date, new java.util.Date(submitted));
                    if (!today().equals(day) || !requestSlot.equals(AttendanceRecorder.currentSlot(db, subject, date, new java.util.Date())))
                        throw new IllegalStateException("Yêu cầu thuộc ca trước, không thể ghi vào ca hiện tại.");
                    if (!AttendanceRecorder.record(context, student, subject)) throw new IllegalStateException();
                }
                ContentValues row=new ContentValues();row.put("request_id",id);row.put("decision",approve?"APPROVED":"REJECTED");
                row.put("note",explanation);row.put("decided_at",System.currentTimeMillis());row.put("decided_by",actor(db));
                db.insertOrThrow("local_attendance_exception_decisions",null,row);
                TransactionalOperationAudit.record(context,db,approve?TransactionalOperationAudit.Action.EXCEPTION_APPROVE:TransactionalOperationAudit.Action.EXCEPTION_REJECT,id,subject);
                require(); db.setTransactionSuccessful();
            } finally { db.endTransaction(); }
        }
    }
}
