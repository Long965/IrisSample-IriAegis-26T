package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import android.util.Log;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/** Device-local evidence, never a server-verified event. Excluded from database restore/export. */
final class LocalOperationAudit implements AutoCloseable {
    enum Action { DATABASE_BACKUP, DATABASE_RESTORE, DATABASE_BACKUP_DELETE, DATABASE_BACKUP_DELETE_ALL,
        DATABASE_BACKUP_EXPORT, DATABASE_BACKUP_IMPORT, SESSION_REPORT_EXPORT, TEACHER_REPORT_EXPORT,
        STUDENT_ROSTER_EXPORT, STUDENT_TEMPLATE_EXPORT,
        LEGACY_ATTENDANCE_EXPORT, LEGACY_ATTENDANCE_ATTACHMENT_PREPARE,
        ATTENDANCE_PDF_EXPORT, REPORT_CHECKSUM_EXPORT, ATTENDANCE_GRADE_CSV_EXPORT }
    static final class Operation {
        final String id, scope, actor, action, targetType, targetId;
        Operation(String scope, String actor, Action action) {
            this(scope, actor, action, "DATABASE", "ATTENDANCE_DATABASE");
        }
        Operation(String scope, String actor, Action action, String targetType, String targetId) {
            id = UUID.randomUUID().toString(); this.scope = scope;
            this.actor = actor; this.action = action.name();
            this.targetType = targetType; this.targetId = targetId;
        }
    }
    static final class Row {
        final String operationId, actorId, action, result, targetType, targetId;
        final long timestamp;
        Row(Cursor c) {
            operationId = c.getString(0); actorId = c.getString(1);
            action = c.getString(2); result = c.getString(3); timestamp = c.getLong(4);
            targetType = c.getString(5); targetId = c.getString(6);
        }
    }
    private final Context context;
    private final SQLiteOpenHelper helper;

    LocalOperationAudit(Context context) {
        this.context = context.getApplicationContext();
        // Separate private file survives attendance.db replacement; Android cloud backup excludes it.
        String file = new File(this.context.getNoBackupFilesDir(), "local-operation-audit.db").getPath();
        helper = new SQLiteOpenHelper(this.context, file, null, 2) {
            @Override public void onCreate(SQLiteDatabase db) {
                db.execSQL("CREATE TABLE events (sequence INTEGER PRIMARY KEY AUTOINCREMENT, "
                        + "event_id TEXT NOT NULL UNIQUE, operation_id TEXT NOT NULL, scope TEXT NOT NULL, "
                        + "actor_id TEXT NOT NULL, action TEXT NOT NULL, result TEXT NOT NULL "
                        + "CHECK(result IN ('STARTED','SUCCESS','FAILURE')), occurred_at INTEGER NOT NULL, "
                        + "target_type TEXT NOT NULL DEFAULT 'DATABASE', "
                        + "target_id TEXT NOT NULL DEFAULT 'ATTENDANCE_DATABASE', "
                        + "UNIQUE(operation_id,result))");
                db.execSQL("CREATE INDEX events_scope_sequence ON events(scope,sequence)");
                db.execSQL("CREATE TRIGGER events_no_update BEFORE UPDATE ON events "
                        + "BEGIN SELECT RAISE(ABORT,'Audit is append only'); END");
                db.execSQL("CREATE TRIGGER events_no_delete BEFORE DELETE ON events "
                        + "BEGIN SELECT RAISE(ABORT,'Audit is append only'); END");
            }
            @Override public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
                if (oldVersion == 1 && newVersion == 2) {
                    db.execSQL("ALTER TABLE events ADD COLUMN target_type TEXT NOT NULL DEFAULT 'DATABASE'");
                    db.execSQL("ALTER TABLE events ADD COLUMN target_id TEXT NOT NULL DEFAULT 'ATTENDANCE_DATABASE'");
                } else throw new IllegalStateException("Unsupported audit schema");
            }
        };
    }

    Operation begin(Action action) {
        synchronized (DatabaseWriteLock.class) {
            if (action == Action.SESSION_REPORT_EXPORT || action == Action.TEACHER_REPORT_EXPORT
                    || action == Action.STUDENT_ROSTER_EXPORT || action == Action.STUDENT_TEMPLATE_EXPORT
                    || action == Action.LEGACY_ATTENDANCE_EXPORT
                    || action == Action.LEGACY_ATTENDANCE_ATTACHMENT_PREPARE
                    || action == Action.ATTENDANCE_PDF_EXPORT || action == Action.REPORT_CHECKSUM_EXPORT || action == Action.ATTENDANCE_GRADE_CSV_EXPORT)
                throw new IllegalArgumentException("Report authorization required");
            DatabaseHelper database = DatabaseHelper.getInstance(context);
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            boolean bootstrap = action == Action.DATABASE_RESTORE && !prefs.isServerMode()
                    && !database.isSuperAdminExists();
            if (!bootstrap) requireAccess();
            String actor = bootstrap ? "DEVICE_SETUP" : prefs.isServerMode()
                    ? prefs.getServerAccountId() : database.getAdminIdByEmail(AccessPolicy.email());
            if (actor == null || actor.isEmpty()) throw new SecurityException("Missing audit actor");
            Operation operation = new Operation(scope(), actor, action);
            append(operation, "STARTED"); // Fail closed before performing the operation.
            return operation;
        }
    }

    Operation beginReportExport(AttendanceSessionRepository repository) {
        synchronized (DatabaseWriteLock.class) {
            if (repository == null || !repository.authorized())
                throw new SecurityException("Report session changed");
            String actor = new AndroidSyncPrefs(context).getServerAccountId();
            if (actor == null || actor.isEmpty()) throw new SecurityException("Missing audit actor");
            boolean teacher = repository.isTeacherReport();
            Operation operation = new Operation(scope(), actor,
                    teacher ? Action.TEACHER_REPORT_EXPORT : Action.SESSION_REPORT_EXPORT,
                    teacher ? "ADMIN" : "SUBJECT", repository.reportTargetId());
            append(operation, "STARTED");
            return operation;
        }
    }

    Operation beginPdfExport(AttendancePdfRepository repository,String reportId,boolean checksum) {
        synchronized(DatabaseWriteLock.class){
            if(repository==null)throw new SecurityException();repository.require();
            return beginStudentExport(checksum?Action.REPORT_CHECKSUM_EXPORT:Action.ATTENDANCE_PDF_EXPORT,
                    "PDF_REPORT",java.util.UUID.fromString(reportId).toString());
        }
    }

    Operation beginGradeCsvExport(AttendancePdfRepository repository,String reportId){
        synchronized(DatabaseWriteLock.class){
            if(repository==null)throw new SecurityException();repository.require();
            return beginStudentExport(Action.ATTENDANCE_GRADE_CSV_EXPORT,"GRADE_CSV_REPORT",java.util.UUID.fromString(reportId).toString());
        }
    }

    Operation beginRosterExport(StudentListRepository repository) {
        synchronized (DatabaseWriteLock.class) {
            if (repository == null || !repository.authorized()) throw new SecurityException("Roster session changed");
            String subject = repository.exportSubjectId();
            return beginStudentExport(Action.STUDENT_ROSTER_EXPORT,
                    subject == null ? "STUDENT_DIRECTORY" : "SUBJECT",
                    subject == null ? "ALL_STUDENTS" : subject);
        }
    }

    Operation beginTemplateExport(android.content.Intent intent, ExistingStudentEnrollmentRepository identity) {
        synchronized (DatabaseWriteLock.class) {
            if (identity == null || !identity.sameIdentity() || !CsvTemplateActivity.allowed(context, intent))
                throw new SecurityException("Template session changed");
            return beginStudentExport(Action.STUDENT_TEMPLATE_EXPORT, "TEMPLATE", "STUDENT_CSV");
        }
    }

    Operation beginLegacyExport(android.content.Intent intent, String subject, android.os.Bundle identity,
                                boolean attachment) {
        synchronized (DatabaseWriteLock.class) {
            if (!LegacyAttendanceCsvTransfer.allowed(context, intent, subject, identity, attachment))
                throw new SecurityException("Legacy report session changed");
            return beginStudentExport(attachment ? Action.LEGACY_ATTENDANCE_ATTACHMENT_PREPARE
                    : Action.LEGACY_ATTENDANCE_EXPORT, "SUBJECT", subject);
        }
    }

    private Operation beginStudentExport(Action action, String targetType, String targetId) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        String actor = prefs.isServerMode() ? prefs.getServerAccountId()
                : DatabaseHelper.getInstance(context).getAdminIdByEmail(AccessPolicy.email());
        if (actor == null || actor.isEmpty()) throw new SecurityException("Missing audit actor");
        Operation operation = new Operation(scope(), actor, action, targetType, targetId);
        append(operation, "STARTED");
        return operation;
    }

    void finish(Operation operation, boolean success) {
        // The actor/scope were captured before restore; do not attribute it to the restored account.
        try { append(operation, success ? "SUCCESS" : "FAILURE"); }
        catch (RuntimeException unavailable) {
            // STARTED without a terminal event means unknown outcome, never inferred success.
            // Do not report a completed restore as failed merely because evidence storage failed.
            Log.w("LocalOperationAudit", "Could not record operation outcome");
        }
    }

    List<Row> read(int offset, int limit) {
        if (offset < 0 || limit < 1 || limit > 100) throw new IllegalArgumentException();
        synchronized (DatabaseWriteLock.class) {
            requireAccess();
            List<Row> rows = new ArrayList<>();
            try (Cursor c = helper.getReadableDatabase().query("events",
                    new String[]{"operation_id", "actor_id", "action", "result", "occurred_at", "target_type", "target_id"},
                    "scope=?", new String[]{scope()}, null, null, "sequence DESC", offset + "," + limit)) {
                while (c.moveToNext()) rows.add(new Row(c));
            }
            return rows;
        }
    }

    private void requireAccess() {
        if (!new ExistingStudentEnrollmentRepository(context, null,
                ExistingStudentEnrollmentRepository.identity(context)).sameIdentity()
                || !AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.BACKUP, null))
            throw new SecurityException("Local audit requires an active Super Admin");
    }

    private String scope() {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        if (!prefs.isServerMode()) return "LOCAL_DEVICE";
        if (prefs.getServerAccountId().isEmpty()) throw new SecurityException("Missing server account");
        String namespace = prefs.getServerUrl().trim().replaceAll("/+$", "")
                + "\n" + prefs.getServerAccountId();
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(namespace.getBytes(StandardCharsets.UTF_8));
            StringBuilder result = new StringBuilder("SERVER:");
            for (byte b : hash) result.append(String.format(java.util.Locale.US, "%02x", b & 255));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }

    private void append(Operation operation, String result) {
        ContentValues row = new ContentValues();
        row.put("event_id", UUID.randomUUID().toString()); row.put("operation_id", operation.id);
        row.put("scope", operation.scope); row.put("actor_id", operation.actor);
        row.put("action", operation.action); row.put("result", result);
        row.put("target_type", operation.targetType); row.put("target_id", operation.targetId);
        row.put("occurred_at", System.currentTimeMillis());
        helper.getWritableDatabase().insertOrThrow("events", null, row);
    }

    @Override public void close() { helper.close(); }
}
