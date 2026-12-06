package com.iritech.irissample;

import android.content.Context;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import okhttp3.ResponseBody;

/** Device-local file delivery evidence, separate from server CSV preparation. */
final class SessionReportDocumentTransfer {
    interface Output { OutputStream open() throws IOException; }
    interface Guard { boolean active(); }
    private final Context context;
    private final AttendanceSessionRepository repository;
    SessionReportDocumentTransfer(Context context, AttendanceSessionRepository repository) {
        this.context = context.getApplicationContext(); this.repository = repository;
    }
    private void requireAccess(Guard guard) {
        if (!guard.active() || Thread.currentThread().isInterrupted() || !repository.authorized())
            throw new SecurityException("Report session changed");
    }
    void copy(ResponseBody response, Output output, Guard guard) throws IOException {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            LocalOperationAudit.Operation operation = null;
            boolean success = false;
            try {
                try (ResponseBody owned = response) {
                    synchronized (DatabaseWriteLock.class) {
                        requireAccess(guard);
                        operation = audit.beginReportExport(repository);
                    }
                    try (InputStream in = owned.byteStream()) {
                        requireAccess(guard);
                        try (OutputStream out = output.open()) {
                            if (out == null) throw new IOException("Report output unavailable");
                            requireAccess(guard);
                            byte[] buffer = new byte[8192]; int count;
                            while ((count = in.read(buffer)) != -1) {
                                requireAccess(guard); out.write(buffer, 0, count);
                            }
                            requireAccess(guard); out.flush();
                        }
                    }
                }
                requireAccess(guard); // Includes close failures and identity changes during close.
                success = true;
            } finally { if (operation != null) audit.finish(operation, success); }
        }
    }
}
