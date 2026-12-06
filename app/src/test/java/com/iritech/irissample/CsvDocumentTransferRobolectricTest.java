package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CsvDocumentTransferRobolectricTest {
    private static final String EMAIL = "csv-delivery@example.invalid";
    private Context context;
    private AndroidSyncPrefs prefs;
    private StudentListRepository roster;
    private ExistingStudentEnrollmentRepository identity;
    private Intent intent;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerAccountId(null); prefs.setServerUrl("");
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db"); deleteAudit();
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin(EMAIL,
                "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        roster = new StudentListRepository(context, null, ExistingStudentEnrollmentRepository.identity(context));
        identity = new ExistingStudentEnrollmentRepository(context, null, ExistingStudentEnrollmentRepository.identity(context));
        intent = new Intent().putExtra("USER_EMAIL", EMAIL);
    }
    private void deleteAudit() {
        android.database.sqlite.SQLiteDatabase.deleteDatabase(new File(context.getNoBackupFilesDir(), "local-operation-audit.db"));
    }
    @After public void cleanup() {
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db"); deleteAudit();
    }
    private List<LocalOperationAudit.Row> rows() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) { return audit.read(0, 100); }
    }
    private void write(CsvDocumentTransfer.Output output, CsvDocumentTransfer.Writer writer) throws IOException {
        CsvDocumentTransfer.write(context, output, roster::authorized, audit -> audit.beginRosterExport(roster), writer);
    }
    private void outcome(String result) {
        List<LocalOperationAudit.Row> rows = rows();
        assertEquals(2, rows.size()); assertEquals(result, rows.get(0).result);
        assertEquals("STARTED", rows.get(1).result);
        assertEquals(rows.get(0).operationId, rows.get(1).operationId);
        assertEquals(DatabaseHelper.getInstance(context).getAdminIdByEmail(EMAIL), rows.get(0).actorId);
    }
    @Test public void rosterSuccessIsRecordedAfterCloseWithDirectoryTarget() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream() {
            @Override public void close() {
                assertEquals(1, rows().size()); assertEquals("STARTED", rows().get(0).result);
            }
        };
        write(() -> bytes, out -> out.write("synthetic CSV".getBytes(StandardCharsets.UTF_8)));
        assertEquals("synthetic CSV", bytes.toString("UTF-8")); outcome("SUCCESS");
        assertEquals("STUDENT_ROSTER_EXPORT", rows().get(0).action);
        assertEquals("STUDENT_DIRECTORY", rows().get(0).targetType);
        assertEquals("ALL_STUDENTS", rows().get(0).targetId);
    }
    @Test public void templateUsesRestrictedEntryAndOnlyTemplateTarget() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        CsvDocumentTransfer.write(context, () -> bytes, identity::sameIdentity,
                audit -> audit.beginTemplateExport(intent, identity),
                out -> out.write(CsvTemplateActivity.TEMPLATE.getBytes(StandardCharsets.UTF_8)));
        assertEquals(CsvTemplateActivity.TEMPLATE, bytes.toString("UTF-8")); outcome("SUCCESS");
        assertEquals("STUDENT_TEMPLATE_EXPORT", rows().get(0).action);
        assertEquals("TEMPLATE", rows().get(0).targetType); assertEquals("STUDENT_CSV", rows().get(0).targetId);
    }
    @Test public void closeFailureNeverRecordsSuccess() throws Exception {
        try {
            write(() -> new ByteArrayOutputStream() {
                @Override public void close() throws IOException { throw new IOException("synthetic provider failure"); }
            }, out -> out.write(1));
            fail();
        } catch (IOException expected) { outcome("FAILURE"); }
    }
    @Test public void nullProviderRecordsFailure() throws Exception {
        try { write(() -> null, out -> out.write(1)); fail(); }
        catch (IOException expected) { outcome("FAILURE"); }
    }
    @Test public void changedGenerationBeforeOpeningDoesNotTouchProviderOrAudit() throws Exception {
        prefs.restoreServerSession("", "", "", false);
        try { write(() -> { fail("Provider opened"); return null; }, out -> out.write(1)); fail(); }
        catch (SecurityException expected) { assertTrue(rows().isEmpty()); }
    }
    @Test public void signOutInsideProviderOpenPreventsBytes() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try { write(() -> { AccessPolicy.signOut(); return bytes; }, out -> out.write(1)); fail(); }
        catch (SecurityException expected) {
            assertEquals(0, bytes.size());
            AccessPolicy.signIn(EMAIL);
            outcome("FAILURE");
        }
    }
    @Test public void roleRevocationBetweenRowsStopsFurtherWrites() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try {
            write(() -> bytes, out -> {
                out.write(1);
                DatabaseHelper.getInstance(context).getWritableDatabase().execSQL(
                        "UPDATE admin SET role='STUDENT' WHERE email=?", new Object[]{EMAIL});
                out.write(2);
            });
            fail();
        } catch (SecurityException expected) {
            assertArrayEquals(new byte[]{1}, bytes.toByteArray());
            DatabaseHelper.getInstance(context).getWritableDatabase().execSQL(
                    "UPDATE admin SET role='SUPER_ADMIN' WHERE email=?", new Object[]{EMAIL});
            outcome("FAILURE");
        }
    }
    @Test public void generationChangeDuringCloseRecordsFailure() throws Exception {
        try {
            write(() -> new ByteArrayOutputStream() {
                @Override public void close() { prefs.restoreServerSession("", "", "", false); }
            }, out -> out.write(1));
            fail();
        } catch (SecurityException expected) { outcome("FAILURE"); }
    }
    @Test public void studentActionsCannotBypassTypedAuthorization() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            for (LocalOperationAudit.Action action : new LocalOperationAudit.Action[]{
                    LocalOperationAudit.Action.STUDENT_ROSTER_EXPORT, LocalOperationAudit.Action.STUDENT_TEMPLATE_EXPORT}) {
                try { audit.begin(action); fail(); } catch (IllegalArgumentException expected) { }
            }
            AccessPolicy.signOut();
            try { audit.beginTemplateExport(intent, identity); fail(); } catch (SecurityException expected) { }
        }
        AccessPolicy.signIn(EMAIL);
        assertTrue(rows().isEmpty());
    }
}
