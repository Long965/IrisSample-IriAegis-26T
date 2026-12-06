package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import java.io.IOException;

/** Legacy report delivery; attachment success means preparation, never email delivery. */
final class LegacyAttendanceCsvTransfer {
    static boolean allowed(Context context, Intent intent, String subject, Bundle identity,
                           boolean attachment) {
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        return identity != null && subject != null && !subject.isEmpty()
                && AccessPolicy.matchesIntentEmail(intent)
                && new ExistingStudentEnrollmentRepository(context, subject, identity).sameIdentity()
                && AccessPolicy.can(db, AccessPolicy.Action.ATTENDANCE, subject)
                && (!attachment || AccessPolicy.can(db, AccessPolicy.Action.EMAIL_SEND, subject));
    }

    static void write(Context context, Intent intent, String subject, Bundle identity,
                      boolean attachment, CsvDocumentTransfer.Guard lifecycle,
                      CsvDocumentTransfer.Output output, CsvDocumentTransfer.Writer writer)
            throws IOException {
        Intent capturedIntent = new Intent(intent);
        Bundle capturedIdentity = identity == null ? null : new Bundle(identity);
        CsvDocumentTransfer.write(context, output,
                () -> lifecycle.active() && allowed(context, capturedIntent, subject, capturedIdentity, attachment),
                audit -> audit.beginLegacyExport(capturedIntent, subject, capturedIdentity, attachment), writer);
    }
}
