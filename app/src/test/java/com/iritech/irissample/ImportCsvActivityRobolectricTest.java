package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Looper;
import com.iritech.irissample.database.face.FaceDatabase;
import java.io.File;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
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
public class ImportCsvActivityRobolectricTest {
    private static final String SUPER_EMAIL = "csv_super_qa@example.invalid";

    @Before public void setUp() {
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(RuntimeEnvironment.getApplication())
                .insertSuperAdmin(SUPER_EMAIL, "test-only-password", "QA Admin", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER_EMAIL);
    }

    @After public void tearDown() {
        AccessPolicy.signOut();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private void deliverAndWait(ImportCsvActivity activity, Uri uri) throws Exception {
        activity.onActivityResult(1, Activity.RESULT_OK, new Intent().setData(uri));
        waitForWorker(activity);
    }

    private void waitForWorker(ImportCsvActivity activity) throws Exception {
        Field field = ImportCsvActivity.class.getDeclaredField("worker");
        field.setAccessible(true);
        ((ExecutorService) field.get(activity)).submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private android.app.AlertDialog dialog() {
        return org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
    }

    private void confirmAndWait(ImportCsvActivity activity) throws Exception {
        dialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        // AlertDialog posts its button callback to the main Handler before it queues worker work.
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        waitForWorker(activity);
    }

    private int countStudents() {
        try (Cursor rows = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).getAllStudents()) {
            return rows.getCount();
        }
    }

    private Uri csv(String contents) throws Exception {
        return csv(contents.getBytes(StandardCharsets.UTF_8));
    }

    private Uri csv(byte[] contents) throws Exception {
        File file = File.createTempFile("qa_student_", ".csv", RuntimeEnvironment.getApplication().getCacheDir());
        file.deleteOnExit();
        Files.write(file.toPath(), contents);
        return Uri.fromFile(file);
    }

    @Test public void bothEntryPointsRejectCorruptionBeforeAnyDatabaseOrOutboxWrite() throws Exception {
        ImportCsvActivity importer = authorizedActivity();
        StudentManagementActivity management = Robolectric.buildActivity(StudentManagementActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER_EMAIL)).get();
        Field dbField = StudentManagementActivity.class.getDeclaredField("dbHelper"); dbField.setAccessible(true);
        dbField.set(management, DatabaseHelper.getInstance(management));
        Field email = StudentManagementActivity.class.getDeclaredField("currentUserEmail"); email.setAccessible(true);
        email.set(management, SUPER_EMAIL);
        java.lang.reflect.Method method = StudentManagementActivity.class.getDeclaredMethod("openCsvPicker");
        method.setAccessible(true);
        Field worker = StudentManagementActivity.class.getDeclaredField("studentWorker"); worker.setAccessible(true);
        android.database.sqlite.SQLiteDatabase db = DatabaseHelper.getInstance(importer).getWritableDatabase();
        db.execSQL("INSERT INTO students(student_id,full_name) VALUES('OLD','Đỗ Thị Ánh')");
        long outboxBefore;
        try (Cursor count = db.rawQuery("SELECT COUNT(*) FROM sync_outbox", null)) {
            assertTrue(count.moveToFirst()); outboxBefore = count.getLong(0);
        }
        byte[] prefix = (StudentCsvEncodingTest.csv("NEW") + "BAD,").getBytes(StandardCharsets.UTF_8);
        byte[] malformed = java.util.Arrays.copyOf(prefix, prefix.length + 1);
        malformed[prefix.length] = (byte) 0xC3;
        for (byte[] bytes : new byte[][]{malformed, StudentCsvEncodingTest.windows1258Fixture(),
                (StudentCsvEncodingTest.csv("NEW") + "BAD,\uFFFD\n").getBytes(StandardCharsets.UTF_8)}) {
            Uri uri = csv(bytes);
            deliverAndWait(importer, uri);
            assertEquals("Lỗi import CSV: " + StudentCsvReader.ENCODING_ERROR,
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertTrue(importer.isFinishing());
            importer.onDestroy();
            importer = authorizedActivity();
            method.invoke(management);
            Intent launched = Shadows.shadowOf(management).getNextStartedActivityForResult().intent;
            assertEquals(ImportCsvActivity.class.getName(), launched.getComponent().getClassName());
            assertEquals(SUPER_EMAIL, launched.getStringExtra("USER_EMAIL"));
            ImportCsvActivity fromManagement = Robolectric.buildActivity(ImportCsvActivity.class, launched).setup().get();
            deliverAndWait(fromManagement, uri);
            assertEquals("Lỗi import CSV: " + StudentCsvReader.ENCODING_ERROR,
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertTrue(fromManagement.isFinishing());
            fromManagement.onDestroy();
            try (Cursor rows = db.rawQuery("SELECT student_id,full_name FROM students", null)) {
                assertEquals(1, rows.getCount()); assertTrue(rows.moveToFirst());
                assertEquals("OLD", rows.getString(0)); assertEquals("Đỗ Thị Ánh", rows.getString(1));
            }
            try (Cursor count = db.rawQuery("SELECT COUNT(*) FROM sync_outbox", null)) {
                assertTrue(count.moveToFirst()); assertEquals(outboxBefore, count.getLong(0));
            }
        }
        ((ExecutorService) worker.get(management)).shutdownNow();
        importer.onDestroy();
    }

    private ImportCsvActivity authorizedActivity() {
        return Robolectric.buildActivity(ImportCsvActivity.class,
                new Intent(RuntimeEnvironment.getApplication(), ImportCsvActivity.class)
                        .putExtra("USER_EMAIL", SUPER_EMAIL)).setup().get();
    }

    @Test public void determinateCommitProgressSurvivesRecreation() throws Exception {
        org.robolectric.android.controller.ActivityController<ImportCsvActivity> controller =
                Robolectric.buildActivity(ImportCsvActivity.class,
                        new Intent(RuntimeEnvironment.getApplication(), ImportCsvActivity.class)
                                .putExtra("USER_EMAIL", SUPER_EMAIL)).setup();
        CsvImportViewModel model = new androidx.lifecycle.ViewModelProvider(controller.get()).get(CsvImportViewModel.class);
        model.started = true;
        ((androidx.lifecycle.MutableLiveData<CsvImportViewModel.State>) model.state())
                .setValue(new CsvImportViewModel.State(3, 8));
        Field field = ImportCsvActivity.class.getDeclaredField("progress");
        field.setAccessible(true);
        android.app.ProgressDialog progress = (android.app.ProgressDialog) field.get(controller.get());
        assertFalse(progress.isIndeterminate());
        assertEquals(8, progress.getMax());
        assertEquals(3, progress.getProgress());
        controller.recreate();
        progress = (android.app.ProgressDialog) field.get(controller.get());
        assertTrue(progress.isShowing());
        assertFalse(progress.isIndeterminate());
        assertEquals(8, progress.getMax());
        assertEquals(3, progress.getProgress());
        assertEquals(0, countStudents());
        controller.pause().stop().destroy();
    }

    @Test public void importsQuotedVietnameseNameAndKeepsFirstDuplicate() throws Exception {
        ImportCsvActivity activity = authorizedActivity();
        deliverAndWait(activity, csv("student_id,full_name,phone,email,photo_path\n"
                + "QA_S1,\"Nguyễn, An\",0912345678,a@example.invalid,\n"
                + "QA_S1,Changed,0912345679,b@example.invalid,\n"));
        assertEquals(0, countStudents());
        assertTrue(Shadows.shadowOf(dialog()).getMessage().toString().contains("Dòng 3:"));
        confirmAndWait(activity);
        try (Cursor rows = DatabaseHelper.getInstance(activity).getAllStudents()) {
            assertEquals(1, rows.getCount());
            assertTrue(rows.moveToFirst());
            assertEquals("Nguyễn, An", rows.getString(rows.getColumnIndexOrThrow(DatabaseHelper.COL_FULL_NAME)));
            assertEquals("QA_S1", rows.getString(rows.getColumnIndexOrThrow(DatabaseHelper.COL_STUDENT_ID)));
            assertEquals("0912345678", rows.getString(rows.getColumnIndexOrThrow(DatabaseHelper.COL_PHONE)));
            assertEquals("a@example.invalid", rows.getString(rows.getColumnIndexOrThrow(DatabaseHelper.COL_EMAIL)));
        }
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Activity.RESULT_OK, Shadows.shadowOf(activity).getResultCode());
    }

    @Test public void headerOnlyReturnsAfterResultAndUnreadableFileReturnsToCaller() throws Exception {
        ImportCsvActivity activity = authorizedActivity();
        deliverAndWait(activity, csv("student_id,full_name\n"));
        assertFalse(activity.isFinishing());
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog()
                .getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(activity.isFinishing());
        activity = authorizedActivity();
        deliverAndWait(activity, Uri.fromFile(new File(activity.getCacheDir(), "missing_qa.csv")));
        assertTrue(activity.isFinishing());
        try (Cursor rows = DatabaseHelper.getInstance(activity).getAllStudents()) {
            assertEquals(0, rows.getCount());
        }
    }

    @Test public void missingIdentityCannotOpenStudentImport() {
        ImportCsvActivity activity = Robolectric.buildActivity(ImportCsvActivity.class).setup().get();
        assertTrue(activity.isFinishing());
    }

    @Test public void rotationDuringImportDeliversOneResultToNewActivity() throws Exception {
        org.robolectric.android.controller.ActivityController<ImportCsvActivity> controller = Robolectric.buildActivity(
                ImportCsvActivity.class, new Intent().putExtra("USER_EMAIL", SUPER_EMAIL)).setup();
        Field field = ImportCsvActivity.class.getDeclaredField("worker"); field.setAccessible(true);
        ExecutorService worker = (ExecutorService) field.get(controller.get());
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        worker.submit(() -> { try { release.await(10, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        controller.get().onActivityResult(1, Activity.RESULT_OK,
                new Intent().setData(csv("student_id,full_name\nROTATE,Rotate\n")));
        ImportCsvActivity old = controller.get();
        controller.recreate();
        assertNotSame(old, controller.get());
        release.countDown();
        worker.submit(() -> {}).get(20, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        android.app.AlertDialog result = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(result.isShowing());
        assertTrue(Shadows.shadowOf(result).getMessage().toString().contains("Dòng hợp lệ: 1"));
        assertEquals(0, countStudents());
        // Recreation while waiting for confirmation must retain the same preview without writing.
        controller.recreate();
        assertEquals(0, countStudents());
        confirmAndWait(controller.get());
        assertTrue(Shadows.shadowOf(dialog()).getMessage().toString().contains("Thêm mới: 1"));
        dialog().getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Activity.RESULT_OK, Shadows.shadowOf(controller.get()).getResultCode());
        assertTrue(controller.get().isFinishing());
        try (Cursor rows = DatabaseHelper.getInstance(controller.get()).getAllStudents()) { assertEquals(1, rows.getCount()); }
        controller.pause().stop().destroy();
    }
    @Test public void managementEntryPointKeepsValidRowsAndReportsPhysicalErrors() throws Exception {
        org.robolectric.android.controller.ActivityController<StudentManagementActivity> management =
                Robolectric.buildActivity(StudentManagementActivity.class,
                        new Intent().putExtra("USER_EMAIL", SUPER_EMAIL)).setup();
        management.get().findViewById(R.id.btnImportCsv).performClick();
        Intent intent = Shadows.shadowOf(management.get()).getNextStartedActivityForResult().intent;
        assertEquals(ImportCsvActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals(SUPER_EMAIL, intent.getStringExtra("USER_EMAIL"));
        ImportCsvActivity activity = Robolectric.buildActivity(ImportCsvActivity.class, intent).setup().get();
        deliverAndWait(activity, csv("student_id,full_name,phone,email\n"
                + "SV300,\"Nguyễn, Văn An\",0912345678,an@gmail.com\n"
                + "BAD,Invalid,abc123xyz,test@\n"
                + "SV301,\"Lê \"\"Minh\"\", Khoa\",0912345679,khoa@gmail.com\n"));
        assertEquals(0, countStudents());
        assertTrue(Shadows.shadowOf(dialog()).getMessage().toString().contains("Dòng 3:"));
        confirmAndWait(activity);
        try (Cursor rows = DatabaseHelper.getInstance(activity).getAllStudents()) {
            assertEquals(2, rows.getCount());
            java.util.Map<String, String[]> actual = new java.util.HashMap<>();
            while (rows.moveToNext()) actual.put(rows.getString(rows.getColumnIndexOrThrow("student_id")),
                    new String[]{rows.getString(rows.getColumnIndexOrThrow("full_name")),
                            rows.getString(rows.getColumnIndexOrThrow("phone")), rows.getString(rows.getColumnIndexOrThrow("email"))});
            assertArrayEquals(new String[]{"Nguyễn, Văn An", "0912345678", "an@gmail.com"}, actual.get("SV300"));
            assertArrayEquals(new String[]{"Lê \"Minh\", Khoa", "0912345679", "khoa@gmail.com"}, actual.get("SV301"));
        }
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        String message = Shadows.shadowOf(dialog).getMessage().toString();
        assertTrue(message.contains("Dòng 3:")); assertTrue(message.contains("Thêm mới: 2"));
        management.pause().stop().destroy();
    }

    @Test public void cancellingPreviewNeverWritesOrDisplaysCredentials() throws Exception {
        ImportCsvActivity activity = authorizedActivity();
        deliverAndWait(activity, csv("student_id,full_name,checkin_password\nCANCEL,Cancel,synthetic-secret\n"));
        assertEquals(0, countStudents());
        assertFalse(Shadows.shadowOf(dialog()).getMessage().toString().contains("synthetic-secret"));
        dialog().getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(activity.isFinishing());
        assertEquals(Activity.RESULT_CANCELED, Shadows.shadowOf(activity).getResultCode());
        assertEquals(0, countStudents());
    }

    @Test public void changedPrincipalOrRevokedRoleCannotConfirmPreview() throws Exception {
        ImportCsvActivity activity = authorizedActivity();
        deliverAndWait(activity, csv("student_id,full_name\nDENIED,Denied\n"));
        AccessPolicy.signOut();
        confirmAndWait(activity);
        assertTrue(activity.isFinishing());
        assertEquals(0, countStudents());

        AccessPolicy.signIn(SUPER_EMAIL);
        activity = authorizedActivity();
        deliverAndWait(activity, csv("student_id,full_name\nREVOKED,Revoked\n"));
        android.content.ContentValues values = new android.content.ContentValues();
        values.put("role", "ADMIN");
        DatabaseHelper.getInstance(activity).getWritableDatabase().update("admin", values,
                "email=?", new String[]{SUPER_EMAIL});
        confirmAndWait(activity);
        assertEquals(0, countStudents());
    }

    @Test public void confirmationUsesPreviewOnceEvenIfFileChanges() throws Exception {
        ImportCsvActivity activity = authorizedActivity();
        Uri source = csv("student_id,full_name\nORIGINAL,Original\n");
        deliverAndWait(activity, source);
        Files.write(new File(source.getPath()).toPath(),
                "student_id,full_name\nREPLACEMENT,Replacement\n".getBytes(StandardCharsets.UTF_8));
        CsvImportViewModel model = new androidx.lifecycle.ViewModelProvider(activity).get(CsvImportViewModel.class);
        confirmAndWait(activity);
        model.confirm(activity); // Repeated callback must not enqueue another import.
        waitForWorker(activity);
        assertEquals(1, countStudents());
        try (Cursor rows = DatabaseHelper.getInstance(activity).getAllStudents()) {
            assertTrue(rows.moveToFirst());
            assertEquals("ORIGINAL", rows.getString(rows.getColumnIndexOrThrow("student_id")));
        }
    }

    @Test public void oversizedFileRejectsWholePreviewWithoutWritingEarlierValidRows() throws Exception {
        ImportCsvActivity activity = authorizedActivity();
        String oversized = new String(new char[StudentCsvParser.MAX_LINE_CHARS + 1]).replace('\0', 'x');
        deliverAndWait(activity, csv("student_id,full_name\nVALID,Valid\n" + oversized));
        assertTrue(activity.isFinishing());
        assertEquals(0, countStudents());
        assertEquals(StudentCsvParser.LINE_TOO_LONG,
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
    }
}
