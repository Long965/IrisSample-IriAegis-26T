package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import androidx.sqlite.db.SupportSQLiteDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.UUID;
import java.util.ArrayList;
import java.util.List;

/** Committed local mutations only. Uses the business transaction's connection, including Room.
 * Call after authorization and an actual mutation, before committing the enclosing transaction.
 * For actor deletion/rename, record before the write and require exactly one changed row;
 * both must remain in the same transaction so a failed write cannot leave a success event.
 * A rollback removes both mutation and event; this is not a log of failed attempts or server acceptance.
 * No field values, credentials, paths or biometric payloads belong here.
 */
public final class TransactionalOperationAudit {
    public enum Action { STUDENT_CREATE, STUDENT_UPDATE, STUDENT_ENROLL,
        STUDENT_DISABLE, STUDENT_UNENROLL, LEGACY_ATTENDANCE_RECORD,
        ADMIN_CREATE, ADMIN_UPDATE, ADMIN_DELETE,
        STUDENT_FACE_SAVE, STUDENT_FACE_DELETE, ADMIN_FACE_SAVE, ADMIN_FACE_DELETE,
        SUBJECT_CREATE, SUBJECT_UPDATE, SUBJECT_ASSIGN, SUBJECT_DELETE,
        EXCEPTION_SUBMIT, EXCEPTION_APPROVE, EXCEPTION_REJECT }
    private TransactionalOperationAudit() { }

    static final class Row {
        final String eventId, actorId, action, targetId, subjectId, result;
        final long timestamp;
        Row(Cursor c) {
            eventId = c.getString(0); actorId = c.getString(1); action = c.getString(2);
            targetId = c.getString(3); subjectId = c.getString(4);
            timestamp = c.getLong(5); result = c.getString(6);
        }
    }

    /** Bounded metadata projection. Local history can be restored with the business database. */
    static List<Row> read(Context context, int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 100) throw new IllegalArgumentException();
        synchronized (DatabaseWriteLock.class) {
            ExistingStudentEnrollmentRepository identity = new ExistingStudentEnrollmentRepository(
                    context, null, ExistingStudentEnrollmentRepository.identity(context));
            DatabaseHelper helper = DatabaseHelper.getInstance(context);
            requireReader(identity, helper);
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            String scope = "LOCAL_DEVICE";
            if (prefs.isServerMode()) {
                String actor = prefs.getServerAccountId();
                if (actor == null || actor.isEmpty()) throw new SecurityException("Missing server account");
                scope = serverScope(prefs.getServerUrl(), actor);
            }
            List<Row> result = new ArrayList<>();
            try (Cursor c = helper.getReadableDatabase().query("local_mutation_events",
                    new String[]{"event_id", "actor_id", "action", "target_id", "subject_id", "occurred_at", "result"},
                    "scope=?", new String[]{scope}, null, null, "sequence DESC", offset + "," + limit)) {
                while (c.moveToNext()) result.add(new Row(c));
            }
            requireReader(identity, helper);
            return result;
        }
    }

    private static void requireReader(ExistingStudentEnrollmentRepository identity, DatabaseHelper helper) {
        if (!identity.sameIdentity() || !AccessPolicy.can(helper, AccessPolicy.Action.BACKUP, null))
            throw new SecurityException("Mutation history requires an active Super Admin");
    }

    static void install(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE IF NOT EXISTS local_mutation_events ("
                + "sequence INTEGER PRIMARY KEY AUTOINCREMENT,event_id TEXT NOT NULL UNIQUE,"
                + "scope TEXT NOT NULL,actor_id TEXT NOT NULL,action TEXT NOT NULL,"
                + "target_id TEXT NOT NULL,subject_id TEXT,occurred_at INTEGER NOT NULL,"
                + "result TEXT NOT NULL CHECK(result='SUCCESS'))");
        db.execSQL("CREATE INDEX IF NOT EXISTS local_mutation_scope_sequence "
                + "ON local_mutation_events(scope,sequence)");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS local_mutation_no_update "
                + "BEFORE UPDATE ON local_mutation_events BEGIN SELECT RAISE(ABORT,'Audit is append only'); END");
        db.execSQL("CREATE TRIGGER IF NOT EXISTS local_mutation_no_delete "
                + "BEFORE DELETE ON local_mutation_events BEGIN SELECT RAISE(ABORT,'Audit is append only'); END");
    }

    public static void record(Context context, SupportSQLiteDatabase db, Action action,
                              String target, String subject) {
        record(context, new Connection() {
            public boolean inTransaction() { return db.inTransaction(); }
            public Cursor query(String sql, String[] args) { return db.query(sql, args); }
            public void execSQL(String sql, Object[] args) { db.execSQL(sql, args); }
        }, action, target, subject);
    }

    static void record(Context context, SQLiteDatabase db, Action action, String target, String subject) {
        record(context, new Connection() {
            public boolean inTransaction() { return db.inTransaction(); }
            public Cursor query(String sql, String[] args) { return db.rawQuery(sql, args); }
            public void execSQL(String sql, Object[] args) { db.execSQL(sql, args); }
        }, action, target, subject);
    }

    private interface Connection {
        boolean inTransaction();
        Cursor query(String sql, String[] args);
        void execSQL(String sql, Object[] args);
    }

    private static void record(Context context, Connection db, Action action, String target, String subject) {
        if (!db.inTransaction()) throw new IllegalStateException("Audit requires business transaction");
        // Remote replay/cache maintenance has its own server evidence; never attribute it to the user.
        try (Cursor suppressed = db.query("SELECT is_suppressed FROM sync_state WHERE id=1", new String[0])) {
            if (!suppressed.moveToFirst()) throw new IllegalStateException("Missing sync state");
            if (suppressed.getInt(0) != 0) return;
        }
        if (action == null || target == null || target.trim().isEmpty()) throw new IllegalArgumentException();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        String email = AccessPolicy.email();
        if (email == null || prefs.isAccountTransitionPending() || prefs.isScopeInvalid()
                || prefs.isServerMode() && prefs.getAuthToken().isEmpty())
            throw new SecurityException("Missing audit identity");
        String actor;
        try (Cursor rows = db.query("SELECT admin_id,role FROM admin WHERE email=?", new String[]{email})) {
            if (!rows.moveToFirst() || !("ADMIN".equals(rows.getString(1))
                    || "SUPER_ADMIN".equals(rows.getString(1))))
                throw new SecurityException("Missing audit actor");
            actor = rows.getString(0);
        }
        String scope = "LOCAL_DEVICE";
        if (prefs.isServerMode()) {
            actor = prefs.getServerAccountId();
            if (actor == null || actor.isEmpty()) throw new SecurityException("Missing server actor");
            scope = serverScope(prefs.getServerUrl(), actor);
        }
        db.execSQL("INSERT INTO local_mutation_events(event_id,scope,actor_id,action,target_id,"
                        + "subject_id,occurred_at,result) VALUES(?,?,?,?,?,?,?,'SUCCESS')",
                new Object[]{UUID.randomUUID().toString(), scope, actor, action.name(), target,
                        subject, System.currentTimeMillis()});
    }

    private static String serverScope(String url, String actor) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(
                    (url.trim().replaceAll("/+$", "") + "\n" + actor).getBytes(StandardCharsets.UTF_8));
            StringBuilder value = new StringBuilder("SERVER:");
            for (byte b : bytes) value.append(String.format(Locale.ROOT, "%02x", b & 255));
            return value.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }
}
