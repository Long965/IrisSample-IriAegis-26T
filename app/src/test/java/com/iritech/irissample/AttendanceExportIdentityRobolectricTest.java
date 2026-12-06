package com.iritech.irissample;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AttendanceExportIdentityRobolectricTest {
    private static final String EMAIL = "report-identity-qa@example.invalid";
    private static final String OTHER = "other-report-qa@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        deleteAudit();
        prefs = new AndroidSyncPrefs(context);
        resetIdentity();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        assertTrue(db.insertSuperAdmin(OTHER, "test-only-password", "QA", "", "", "", null, ""));
        ContentValues subject = new ContentValues();
        subject.put(DatabaseHelper.COL_SUBJECT_ID, "REPORT_QA");
        subject.put(DatabaseHelper.COL_SUBJECT_NAME, "QA report");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_SUBJECTS, null, subject);
        resetIdentity();
    }

    private void resetIdentity() {
        AccessPolicy.signIn(EMAIL);
        prefs.setServerMode(false);
        prefs.setServerUrl("");
        prefs.setServerAccountId(null);
        prefs.setScopeSignature(null);
        prefs.setScopeInvalid(false);
        prefs.setAccountTransitionPending(false);
    }

    @After public void tearDown() {
        deleteAudit();
        resetIdentity();
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    private Intent entry() {
        return new Intent(context, AttendanceManagementActivity.class)
                .putExtra("USER_EMAIL", EMAIL).putExtra("subject_id", "REPORT_QA");
    }

    private AttendanceManagementActivity exportScreen() throws Exception {
        AttendanceManagementActivity activity = Robolectric.buildActivity(
                AttendanceManagementActivity.class, entry()).get();
        set(activity, "dbHelper", db);
        set(activity, "currentSubjectId", "REPORT_QA");
        set(activity, "reportIdentity", ExistingStudentEnrollmentRepository.identity(context));
        set(activity, "singleDaySelectedDate", "2026-12-03");
        return activity;
    }

    @Test public void validIdentityOpensPickerAndWritesUtf8Report() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        invoke(activity, "openCreateDocumentPicker");
        Intent picker = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
        assertEquals("text/csv", picker.getType());
        File output = File.createTempFile("report-valid", ".csv", context.getCacheDir());
        try {
            activity.onActivityResult(104, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(output)));
            assertTrue(new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8).startsWith("\uFEFF"));
            assertEquals(Boolean.TRUE, get(activity, "isFileExported"));
            assertOutcome("LEGACY_ATTENDANCE_EXPORT", "SUCCESS");
        } finally { Files.deleteIfExists(output.toPath()); }
    }

    @Test public void replacementAuthorizedPrincipalAndLogoutCannotOverwriteFile() throws Exception {
        assertDenied(() -> AccessPolicy.signIn(OTHER));
        assertDenied(AccessPolicy::signOut);
    }

    @Test public void providerCanSupplyNonFileOutputStream() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        Uri uri = Uri.parse("content://qa-report-provider/report.csv");
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, output);
        activity.onActivityResult(104, Activity.RESULT_OK, new Intent().setData(uri));
        String csv = new String(output.toByteArray(), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("\uFEFF"));
        assertTrue(csv.contains("Mã Sinh Viên;Họ Tên;Email"));
        assertEquals(Boolean.TRUE, get(activity, "isFileExported"));
    }

    @Test public void providerFailureLeavesExportUnsuccessfulAndHidesPrivatePath() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        Uri uri = Uri.parse("file:///missing-private-report-directory/report.csv");
        activity.onActivityResult(104, Activity.RESULT_OK, new Intent().setData(uri));
        assertEquals(Boolean.FALSE, get(activity, "isFileExported"));
        assertEquals("Lỗi khi ghi tệp CSV!",
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        assertOutcome("LEGACY_ATTENDANCE_EXPORT", "FAILURE");
    }

    @Test public void providerCloseFailureCannotBecomeSuccessfulExport() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        Uri uri = Uri.parse("content://qa-report-provider/close.csv");
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri,
                new java.io.ByteArrayOutputStream() {
                    @Override public void close() throws java.io.IOException {
                        throw new java.io.IOException("synthetic close failure");
                    }
                });
        activity.onActivityResult(104, Activity.RESULT_OK, new Intent().setData(uri));
        assertEquals(Boolean.FALSE, get(activity, "isFileExported"));
        assertOutcome("LEGACY_ATTENDANCE_EXPORT", "FAILURE");
    }

    @Test public void generationChangeDuringProviderWriteStopsDelivery() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        Uri uri = Uri.parse("content://qa-report-provider/revoked.csv");
        java.io.ByteArrayOutputStream output = new java.io.ByteArrayOutputStream() {
            @Override public synchronized void write(byte[] bytes, int offset, int count) {
                super.write(bytes, offset, count);
                AccessPolicy.signOut();
            }
        };
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, output);
        activity.onActivityResult(104, Activity.RESULT_OK, new Intent().setData(uri));
        assertTrue(output.size() > 0);
        assertEquals(Boolean.FALSE, get(activity, "isFileExported"));
        AccessPolicy.signIn(EMAIL);
        assertOutcome("LEGACY_ATTENDANCE_EXPORT", "FAILURE");
    }

    @Test public void attachmentRecordsPreparationWithNoEmailDeliveryClaim() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        File output = File.createTempFile("report-attachment", ".csv", context.getCacheDir());
        try {
            Method method = AttendanceManagementActivity.class.getDeclaredMethod("writeAttachmentCsv", File.class);
            method.setAccessible(true);
            method.invoke(activity, output);
            assertTrue(new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8).startsWith("\uFEFF"));
            assertOutcome("LEGACY_ATTENDANCE_ATTACHMENT_PREPARE", "SUCCESS");
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        } finally { Files.deleteIfExists(output.toPath()); }
    }

    @Test public void restrictedAuditEntryCannotBypassLegacyAuthorization() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            for (LocalOperationAudit.Action action : new LocalOperationAudit.Action[]{
                    LocalOperationAudit.Action.LEGACY_ATTENDANCE_EXPORT,
                    LocalOperationAudit.Action.LEGACY_ATTENDANCE_ATTACHMENT_PREPARE}) {
                assertThrows(IllegalArgumentException.class, () -> audit.begin(action));
            }
            assertThrows(SecurityException.class, () -> audit.beginLegacyExport(entry(), "REPORT_QA",
                    null, false));
            assertTrue(audit.read(0, 100).isEmpty());
        }
    }

    private void deleteAudit() {
        android.database.sqlite.SQLiteDatabase.deleteDatabase(
                new File(context.getNoBackupFilesDir(), "local-operation-audit.db"));
    }

    private void assertOutcome(String action, String outcome) {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            java.util.List<LocalOperationAudit.Row> rows = audit.read(0, 100);
            assertEquals(2, rows.size());
            assertEquals(outcome, rows.get(0).result);
            assertEquals("STARTED", rows.get(1).result);
            assertEquals(rows.get(0).operationId, rows.get(1).operationId);
            for (LocalOperationAudit.Row row : rows) {
                assertEquals(action, row.action);
                assertEquals(db.getAdminIdByEmail(EMAIL), row.actorId);
                assertEquals("SUBJECT", row.targetType);
                assertEquals("REPORT_QA", row.targetId);
            }
        }
    }

    @Test public void serverAccountScopeAndSessionTransitionsCannotOverwriteFile() throws Exception {
        assertDenied(() -> prefs.setServerUrl("https://changed.example.invalid"));
        assertDenied(() -> prefs.setServerAccountId("changed-qa-account"));
        assertDenied(() -> prefs.setScopeSignature("changed-qa-scope"));
        assertDenied(() -> prefs.setServerMode(true));
        assertDenied(() -> prefs.setScopeInvalid(true));
        assertDenied(() -> prefs.setAccountTransitionPending(true));
    }

    @Test public void revokedCoursePermissionCannotOverwriteFile() throws Exception {
        assertDenied(() -> db.getWritableDatabase().execSQL(
                "UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{EMAIL}));
    }

    private void assertDenied(Runnable change) throws Exception {
        resetIdentity();
        AttendanceManagementActivity activity = exportScreen();
        invoke(activity, "openCreateDocumentPicker");
        assertNotNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
        File output = File.createTempFile("report-denied", ".csv", context.getCacheDir());
        try {
            Files.write(output.toPath(), "untouched".getBytes(StandardCharsets.UTF_8));
            change.run();
            activity.onActivityResult(104, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(output)));
            assertEquals("untouched", new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8));
            assertEquals(Boolean.FALSE, get(activity, "isFileExported"));
            assertTrue(activity.isFinishing());
            invoke(activity, "openCreateDocumentPicker");
            assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
        } finally { Files.deleteIfExists(output.toPath()); }
    }

    @Test public void missingOrMismatchedEntryIdentityFinishesBeforeLoadingReports() {
        for (Intent start : new Intent[]{new Intent().putExtra("subject_id", "REPORT_QA"),
                entry().putExtra("USER_EMAIL", OTHER)}) {
            var controller = Robolectric.buildActivity(AttendanceManagementActivity.class, start).create();
            assertTrue(controller.get().isFinishing());
            assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivityForResult());
            controller.destroy();
        }
    }

    @Test public void recreationPreservesOriginalScopeInsteadOfAdoptingReplacement() throws Exception {
        var controller = Robolectric.buildActivity(AttendanceManagementActivity.class, entry()).setup();
        assertFalse(controller.get().isFinishing());
        Bundle original = (Bundle) get(controller.get(), "reportIdentity");
        prefs.setScopeSignature("replacement-qa-scope");
        controller.recreate();
        Bundle restored = (Bundle) get(controller.get(), "reportIdentity");
        assertEquals(original.getString("scope"), restored.getString("scope"));
        assertTrue(controller.get().isFinishing());
        controller.pause().stop().destroy();
    }

    @Test public void cancellationDoesNotWriteOrMarkExported() throws Exception {
        AttendanceManagementActivity activity = exportScreen();
        File output = File.createTempFile("report-cancel", ".csv", context.getCacheDir());
        try {
            Files.write(output.toPath(), "untouched".getBytes(StandardCharsets.UTF_8));
            activity.onActivityResult(104, Activity.RESULT_CANCELED, new Intent().setData(Uri.fromFile(output)));
            assertEquals("untouched", new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8));
            assertEquals(Boolean.FALSE, get(activity, "isFileExported"));
        } finally { Files.deleteIfExists(output.toPath()); }
    }

    private static void set(Object target, String name, Object value) throws Exception {
        Field field = AttendanceManagementActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    private static Object get(Object target, String name) throws Exception {
        Field field = AttendanceManagementActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return field.get(target);
    }

    private static void invoke(Object target, String name) throws Exception {
        Method method = AttendanceManagementActivity.class.getDeclaredMethod(name);
        method.setAccessible(true);
        method.invoke(target);
    }
}
