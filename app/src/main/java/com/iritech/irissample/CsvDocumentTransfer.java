package com.iritech.irissample;

import android.content.Context;
import java.io.IOException;
import java.io.OutputStream;

/** Guards each write and records completion only after the provider closes successfully. */
final class CsvDocumentTransfer {
    interface Output { OutputStream open() throws IOException; }
    interface Guard { boolean active(); }
    interface Start { LocalOperationAudit.Operation begin(LocalOperationAudit audit); }
    interface Writer { void write(OutputStream output) throws IOException; }

    static void require(Guard guard) {
        if (!guard.active() || Thread.currentThread().isInterrupted())
            throw new SecurityException("Export session changed");
    }

    static void write(Context context, Output output, Guard guard, Start start, Writer writer) throws IOException {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            LocalOperationAudit.Operation operation = null;
            boolean success = false;
            try {
                synchronized (DatabaseWriteLock.class) {
                    require(guard);
                    operation = start.begin(audit);
                }
                require(guard);
                try (OutputStream destination = output.open()) {
                    if (destination == null) throw new IOException("Export output unavailable");
                    require(guard);
                    OutputStream checked = new OutputStream() {
                        @Override public void write(int value) throws IOException {
                            require(guard); destination.write(value);
                        }
                        @Override public void write(byte[] bytes, int offset, int count) throws IOException {
                            require(guard); destination.write(bytes, offset, count);
                        }
                    };
                    writer.write(checked);
                    require(guard); destination.flush();
                }
                require(guard);
                success = true;
            } finally { if (operation != null) audit.finish(operation, success); }
        }
    }
}
