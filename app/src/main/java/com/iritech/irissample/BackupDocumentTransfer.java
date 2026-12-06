package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/** Audits actual document copying, separately from database creation/restoration. */
final class BackupDocumentTransfer {
    interface Input { InputStream open() throws IOException; }
    interface Output { OutputStream open() throws IOException; }
    private final Context context;
    private final ExistingStudentEnrollmentRepository identity;
    BackupDocumentTransfer(Context context, Bundle captured) {
        this.context = context.getApplicationContext();
        identity = new ExistingStudentEnrollmentRepository(this.context, null, captured);
    }
    void requireAccess() {
        synchronized (DatabaseWriteLock.class) {
            if (!identity.sameIdentity() || !AccessPolicy.can(DatabaseHelper.getInstance(context),
                    AccessPolicy.Action.BACKUP, null)) throw new SecurityException("Backup session changed");
        }
    }
    void copy(boolean exporting, File local, Input input, Output output) throws IOException {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            LocalOperationAudit.Operation operation;
            synchronized (DatabaseWriteLock.class) {
                requireAccess();
                if (exporting && !new BackupRestoreHelper(context).isOwnedBackup(local))
                    throw new SecurityException("Not an owned backup");
                operation = audit.begin(exporting ? LocalOperationAudit.Action.DATABASE_BACKUP_EXPORT
                        : LocalOperationAudit.Action.DATABASE_BACKUP_IMPORT);
            }
            boolean success = false;
            try {
                requireAccess();
                try (InputStream in = input.open()) {
                    if (in == null) throw new IOException("Backup input unavailable");
                    requireAccess();
                    try (OutputStream out = output.open()) {
                        if (out == null) throw new IOException("Backup output unavailable");
                        requireAccess();
                        byte[] buffer = new byte[8192];
                        int n;
                        while ((n = in.read(buffer)) != -1) {
                            requireAccess();
                            out.write(buffer, 0, n);
                        }
                        requireAccess();
                    }
                }
                requireAccess(); // Includes both streams' close failures and session changes during close.
                success = true;
            } finally { audit.finish(operation, success); }
        }
    }
}
