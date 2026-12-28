package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.os.Bundle;
import com.iritech.irissample.database.StudentRepository;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/** Application-scoped worker operations; no Activity, credentials or biometric projection. */
final class ExistingStudentEnrollmentRepository {
    static final class Row {
        final String id, label;
        Row(String id, String label) { this.id = id; this.label = label; }
    }

    private final Context context;
    private final Bundle identity;
    private final String subjectId;

    static Bundle identity(Context context) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context.getApplicationContext());
        Bundle result = new Bundle();
        result.putString("email", AccessPolicy.email());
        result.putString("server", prefs.getServerUrl());
        result.putString("account", prefs.getServerAccountId());
        result.putString("scope", prefs.getScopeSignature());
        result.putBoolean("serverMode", prefs.isServerMode());
        result.putLong("generation", prefs.getSessionGeneration());
        result.putLong("localSessionRevision", AccessPolicy.sessionRevision());
        return result;
    }

    ExistingStudentEnrollmentRepository(Context context, String subjectId, Bundle identity) {
        this.context = context.getApplicationContext();
        this.subjectId = subjectId;
        this.identity = new Bundle(identity);
    }

    boolean sameIdentity() {
        Bundle current = identity(context);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        return identity.getString("email") != null
                && identity.containsKey("generation")
                && identity.getLong("generation") == current.getLong("generation")
                && identity.containsKey("localSessionRevision")
                && identity.getLong("localSessionRevision") == current.getLong("localSessionRevision")
                && Objects.equals(identity.getString("email"), current.getString("email"))
                && Objects.equals(identity.getString("server"), current.getString("server"))
                && Objects.equals(identity.getString("account"), current.getString("account"))
                && Objects.equals(identity.getString("scope"), current.getString("scope"))
                && identity.getBoolean("serverMode") == current.getBoolean("serverMode")
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && (!prefs.isServerMode() || !prefs.getAuthToken().isEmpty());
    }

    boolean authorized() {
        return sameIdentity() && AccessPolicy.can(DatabaseHelper.getInstance(context),
                AccessPolicy.Action.STUDENT_EDIT, subjectId);
    }

    private void requireAccess() {
        if (!authorized()) throw new SecurityException();
    }

    List<Row> load() {
        synchronized (DatabaseWriteLock.class) {
            requireAccess();
            ArrayList<Row> result = new ArrayList<>();
            try (Cursor rows = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT s.student_id,s.full_name FROM students s WHERE s.deleted_at IS NULL AND NOT EXISTS "
                            + "(SELECT 1 FROM enrollments e WHERE e.student_id=s.student_id AND e.subject_id=? AND e.enrollment_status='Enrolled') "
                            + "ORDER BY s.full_name,s.student_id", new String[]{subjectId})) {
                while (rows.moveToNext()) {
                    String id = rows.getString(0);
                    result.add(new Row(id, rows.getString(1) + "\n"
                            + context.getString(R.string.student_code_label, id)));
                }
            }
            requireAccess();
            return result;
        }
    }

    void save(List<String> ids) {
        synchronized (DatabaseWriteLock.class) {
            requireAccess();
            FaceDatabase database = FaceDatabase.getInstance(context);
            StudentRepository students = new StudentRepository(database);
            database.runInTransaction(() -> {
                // enrollExisting checks scope on this Room transaction's connection.
                // Opening DatabaseHelper here would read through another connection
                // while Room owns the write transaction.
                if (!sameIdentity()) throw new SecurityException();
                for (String id : ids) students.enrollExisting(id, subjectId);
                if (!sameIdentity()) throw new SecurityException();
            });
        }
        com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(context);
    }
}
