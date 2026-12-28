package com.iritech.irissample;

import android.content.Context;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.BufferedReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TeacherCsvImportRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private static final String HEADER = "email,full_name,password,phone,admin_code\n";
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication(); AccessPolicy.signOut();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("csv-super@example.invalid", "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn("csv-super@example.invalid");
    }
    @After public void cleanup() {
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private TeacherCsvParser.Result parse(String csv) throws Exception {
        return TeacherCsvParser.parse(new BufferedReader(new StringReader(csv)));
    }
    private String row(String email, String code) { return email + ",QA,test-only-password,," + code + "\n"; }
    private TeacherCsvImport.Result save(TeacherCsvParser.Result preview) {
        return TeacherCsvImport.save(preview, db, () -> true, (done, total) -> {}, value -> {});
    }
    @Test public void parsesBomQuotedNamesAndOptionalColumnsWithoutWrites() throws Exception {
        TeacherCsvParser.Result preview = parse("\uFEFFEMAIL,full_name,password\r\na@example.invalid,\"QA, \"\"Name\"\"\",test-only-password\r\n");
        assertEquals(1, preview.rows.size()); assertEquals(0, preview.invalid);
        assertEquals("QA, \"Name\"", preview.rows.get(0).name);
        assertEquals("", preview.rows.get(0).code); assertFalse(db.isEmailExists("a@example.invalid"));
    }
    @Test public void malformedRowsHavePhysicalLineNumbersAndNoCellContentsInErrors() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + "\n" + "private@example.invalid,QA,private-marker,bad,GV123456789\n"
                + "\"unclosed\n" + "missing,columns\n" + row("valid@example.invalid", "GV123456789"));
        assertEquals(3, preview.invalid); assertEquals(1, preview.rows.size());
        assertTrue(preview.errors.get(0).startsWith("Dòng 3:"));
        assertEquals(6, preview.rows.get(0).line);
        assertFalse(preview.errors.toString().contains("private"));
        assertFalse(preview.errors.toString().contains("unclosed"));
    }
    @Test public void rejectsWrongHeaderAndOversizedLineBeforeAnyWrite() throws Exception {
        assertEquals(TeacherCsvParser.INVALID_HEADER, assertThrows(IllegalArgumentException.class,
                () -> parse("student_id,full_name\nS1,QA")).getMessage());
        String large = new String(new char[StudentCsvParser.MAX_LINE_CHARS + 1]).replace('\0', 'x');
        assertEquals(StudentCsvParser.LINE_TOO_LONG, assertThrows(IllegalArgumentException.class,
                () -> parse(HEADER + row("before@example.invalid", "") + large)).getMessage());
        assertFalse(db.isEmailExists("before@example.invalid"));
    }
    @Test public void duplicateEmailAndCodeNeverReplaceFirstValidRow() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + row("a@example.invalid", "GV123456789")
                + row("a@example.invalid", "GV987654321") + row("b@example.invalid", "GV123456789"));
        assertEquals(1, preview.rows.size()); assertEquals(2, preview.invalid);
        TeacherCsvImport.Result result = save(preview);
        assertEquals(1, result.added); assertEquals(2, result.failed); assertFalse(db.isEmailExists("b@example.invalid"));
    }
    @Test public void previewRemovesExistingEmailAndCodeWithoutCreatingRemainingAccount() throws Exception {
        assertTrue(db.insertAdmin("existing@example.invalid", "test-only-password", "Original", null, null, null, null, null, "GV123456789"));
        TeacherCsvParser.Result preview = parse(HEADER + row("existing@example.invalid", "")
                + row("other@example.invalid", "GV123456789") + row("new@example.invalid", ""));
        TeacherCsvImport.validateExisting(preview, db, () -> true);
        assertEquals(1, preview.rows.size()); assertEquals(2, preview.invalid);
        assertFalse(db.isEmailExists("new@example.invalid")); assertFalse(db.isEmailExists("other@example.invalid"));
    }
    @Test public void concurrentAccountAfterPreviewIsSkippedAtCommit() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + row("race@example.invalid", ""));
        TeacherCsvImport.validateExisting(preview, db, () -> true);
        assertTrue(db.insertAdmin("race@example.invalid", "test-only-password", "Original", null, null, null, null, null, null));
        TeacherCsvImport.Result result = save(preview);
        assertEquals(0, result.added); assertEquals(1, result.existing); assertEquals(0, result.failed);
        try (android.database.Cursor cursor = db.getAdminByEmail("race@example.invalid")) {
            assertTrue(cursor.moveToFirst());
            assertEquals("Original", cursor.getString(cursor.getColumnIndexOrThrow("full_name")));
        }
    }
    @Test public void deniedPreviewAndCommitMakeNoWrites() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + row("denied@example.invalid", ""));
        assertEquals(TeacherCsvImport.PERMISSION_CHANGED, assertThrows(IllegalStateException.class,
                () -> TeacherCsvImport.validateExisting(preview, db, () -> false)).getMessage());
        TeacherCsvImport.Result result = TeacherCsvImport.save(preview, db, () -> false,
                (done, total) -> fail("No row processed"), value -> fail("No notification"));
        assertEquals(0, result.added); assertEquals(1, result.failed); assertFalse(db.isEmailExists("denied@example.invalid"));
    }
    @Test public void revokedPermissionReportsPartialCommitAndActualProgress() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + row("first@example.invalid", "") + row("second@example.invalid", ""));
        AtomicBoolean allowed = new AtomicBoolean(true); List<Integer> progress = new ArrayList<>();
        TeacherCsvImport.Result result = TeacherCsvImport.save(preview, db, allowed::get,
                (done, total) -> { assertEquals(2, total); progress.add(done); allowed.set(false); }, value -> {});
        assertEquals(1, result.added); assertEquals(1, result.failed);
        assertEquals(java.util.Arrays.asList(1), progress);
        assertTrue(db.isEmailExists("first@example.invalid")); assertFalse(db.isEmailExists("second@example.invalid"));
        assertTrue(result.summary().contains(TeacherCsvImport.PERMISSION_CHANGED));
    }
    @Test public void notificationFailureDoesNotMisreportCommittedAccount() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + row("notify@example.invalid", ""));
        TeacherCsvImport.Result result = TeacherCsvImport.save(preview, db, () -> true,
                (done, total) -> assertEquals(total, done), value -> { throw new IllegalStateException("private-marker"); });
        assertEquals(1, result.added); assertEquals(0, result.failed);
        assertTrue(db.isEmailExists("notify@example.invalid")); assertFalse(result.summary().contains("private-marker"));
    }
    @Test public void notificationsRequireAcknowledgementAndCurrentIdentity() throws Exception {
        TeacherCsvParser.Result preview = parse(HEADER + row("sent@example.invalid", "")
                + row("pending@example.invalid", "") + row("failed@example.invalid", ""));
        List<TeacherCsvParser.Row> inserted = new ArrayList<>();
        TeacherCsvImport.save(preview, db, () -> true, (n, total) -> {}, inserted::add);
        assertEquals(3, inserted.size());
        db.getWritableDatabase().execSQL("DELETE FROM sync_outbox WHERE table_name='admin' AND uuid IN "
                + "(SELECT uuid FROM admin WHERE email='sent@example.invalid')");
        db.getWritableDatabase().execSQL("UPDATE sync_outbox SET status='FAILED' WHERE table_name='admin' AND uuid IN "
                + "(SELECT uuid FROM admin WHERE email='failed@example.invalid')");
        List<String> sent = new ArrayList<>();
        TeacherCsvImport.Notification notify = row -> sent.add(row.email);
        assertEquals(0, TeacherCsvImport.notifySynced(inserted, db, false, () -> true, notify));
        assertEquals(0, TeacherCsvImport.notifySynced(inserted, db, true, () -> false, notify));
        assertEquals(1, TeacherCsvImport.notifySynced(inserted, db, true, () -> true, notify));
        assertEquals(java.util.Collections.singletonList("sent@example.invalid"), sent);
    }

    @Test public void physicalRowLimitAppliesEvenToBlankData() throws Exception {
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < StudentCsvParser.MAX_DATA_ROWS; i++) csv.append('\n');
        assertEquals(0, parse(csv.toString()).rows.size());
        assertEquals(StudentCsvParser.TOO_MANY_ROWS, assertThrows(IllegalArgumentException.class,
                () -> parse(csv + "\n")).getMessage());
    }
}
