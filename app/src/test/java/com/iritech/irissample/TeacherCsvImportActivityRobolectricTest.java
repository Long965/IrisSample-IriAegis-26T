package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import androidx.lifecycle.ViewModelProvider;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TeacherCsvImportActivityRobolectricTest {
    private static final String SUPER = "teacher-csv-super@example.invalid";
    private static final String OTHER = "teacher-csv-other@example.invalid";
    private static final String ROW = "email,full_name,password\nnew@example.invalid,New QA,synthetic-secret\n";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;
    private ActivityController<TeacherCsvImportActivity> controller;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertSuperAdmin(OTHER, "test-only-password", "Other QA", "", "", "", null, ""));
    }
    @After public void cleanup() throws Exception {
        close(); AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void close() throws Exception {
        if (controller == null) return;
        TeacherCsvImportViewModel model = model();
        controller.pause().stop().destroy();
        model.worker.awaitTermination(20, TimeUnit.SECONDS);
        controller = null;
    }
    private TeacherCsvImportActivity open() {
        controller = Robolectric.buildActivity(TeacherCsvImportActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).setup();
        return controller.get();
    }
    private TeacherCsvImportViewModel model() {
        return new ViewModelProvider(controller.get()).get(TeacherCsvImportViewModel.class);
    }
    private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private void waitWorker() throws Exception { model().worker.submit(() -> {}).get(20, TimeUnit.SECONDS); idle(); }
    private Uri csv(String content) throws Exception {
        File file = File.createTempFile("teacher-csv-qa-", ".csv", context.getCacheDir());
        file.deleteOnExit(); Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        return Uri.fromFile(file);
    }
    private void deliver(Uri uri) { controller.get().onActivityResult(1, Activity.RESULT_OK, new Intent().setData(uri)); }
    private void preview(String content) throws Exception { deliver(csv(content)); waitWorker(); }
    private AlertDialog dialog() { return ShadowAlertDialog.getLatestAlertDialog(); }
    private String message() { return Shadows.shadowOf(dialog()).getMessage().toString(); }
    private void click(int button) { dialog().getButton(button).performClick(); idle(); }
    private int count() {
        try (Cursor rows = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM admin WHERE role='ADMIN'", null)) {
            assertTrue(rows.moveToFirst()); return rows.getInt(0);
        }
    }

    @Test public void pickerIsOpenableAndCancelWritesNothing() {
        TeacherCsvImportActivity screen = open();
        Intent picker = Shadows.shadowOf(screen).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
        assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
        screen.onActivityResult(1, Activity.RESULT_CANCELED, null);
        assertTrue(screen.isFinishing()); assertEquals(0, count());
    }

    @Test public void previewShowsPhysicalErrorsWithoutCredentialsAndCancelNeverWrites() throws Exception {
        open(); preview(ROW + "\nbad-email,Private Name,private-cell\n");
        assertEquals(0, count()); assertTrue(message().contains("Dòng hợp lệ: 1"));
        assertTrue(message().contains("Dòng 4:"));
        assertFalse(message().contains("synthetic-secret")); assertFalse(message().contains("private-cell"));
        assertFalse(message().contains("new@example.invalid")); assertFalse(message().contains("Private Name"));
        click(AlertDialog.BUTTON_NEGATIVE); assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }

    @Test public void confirmationUsesOriginalPreviewOnceAndDoesNotOverwriteExisting() throws Exception {
        assertTrue(db.insertAdmin("old@example.invalid", "test-only-password", "Original QA", "", "", "", null, "", null));
        open(); Uri source = csv(ROW + "old@example.invalid,Replacement QA,synthetic-secret\n");
        deliver(source); waitWorker(); assertEquals(1, count());
        Files.write(new File(source.getPath()).toPath(),
                "email,full_name,password\nchanged@example.invalid,Changed QA,synthetic-secret\n".getBytes(StandardCharsets.UTF_8));
        click(AlertDialog.BUTTON_POSITIVE); waitWorker(); model().confirm(); deliver(source); waitWorker();
        assertEquals(2, count()); assertTrue(db.isEmailExists("new@example.invalid"));
        assertFalse(db.isEmailExists("changed@example.invalid")); assertTrue(message().contains("Thêm mới: 1"));
        try (Cursor row = db.getAdminByEmail("old@example.invalid")) {
            assertTrue(row.moveToFirst()); assertEquals("Original QA", row.getString(row.getColumnIndexOrThrow("full_name")));
        }
    }

    @Test public void rotationDuringParsingAndPreviewRetainsOneConfirmation() throws Exception {
        open(); TeacherCsvImportViewModel original = model(); CountDownLatch release = new CountDownLatch(1);
        original.worker.submit(() -> { try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        try { deliver(csv(ROW)); controller.recreate(); assertSame(original, model()); }
        finally { release.countDown(); }
        waitWorker(); assertEquals(0, count()); assertTrue(message().contains("Dòng hợp lệ: 1"));
        controller.recreate(); assertEquals(0, count());
        click(AlertDialog.BUTTON_POSITIVE); waitWorker(); assertEquals(1, count());
        controller.recreate(); model().confirm(); waitWorker(); assertEquals(1, count());
        assertTrue(message().contains("Thêm mới: 1"));
    }

    @Test public void rotationDuringQueuedCommitDoesNotRepeatInsert() throws Exception {
        open(); preview(ROW); CountDownLatch release = new CountDownLatch(1);
        model().worker.submit(() -> { try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        try { click(AlertDialog.BUTTON_POSITIVE); controller.recreate(); assertEquals(0, count()); }
        finally { release.countDown(); }
        waitWorker(); assertEquals(1, count()); assertTrue(message().contains("Thêm mới: 1"));
    }

    @Test public void identityAndPermissionChangesDenyPreviewConfirmation() throws Exception {
        for (int change = 0; change < 10; change++) {
            open(); preview(ROW); changeIdentity(change);
            click(AlertDialog.BUTTON_POSITIVE); waitWorker();
            assertTrue("change " + change, controller.get().isFinishing());
            // Demotion itself turns the fixture Super into an ADMIN; the import must add no rows.
            assertEquals("change " + change, change == 8 ? 1 : 0, count());
            close(); restoreIdentity();
        }
    }

    @Test public void identityChangesBeforePickerReturnsNeverReadOrWrite() throws Exception {
        for (int change = 0; change < 10; change++) {
            open(); changeIdentity(change); deliver(csv(ROW));
            assertTrue(controller.get().isFinishing()); assertFalse(model().started);
            assertEquals("change " + change, change == 8 ? 1 : 0, count());
            close(); restoreIdentity();
        }
    }
    private void changeIdentity(int which) {
        switch (which) {
            case 0: AccessPolicy.signOut(); break;
            case 1: AccessPolicy.signIn(OTHER); break;
            case 2: prefs.setServerUrl("https://other.example.invalid"); break;
            case 3: prefs.setServerAccountId("other-account"); break;
            case 4: prefs.setScopeSignature("other-scope"); break;
            case 5: prefs.setServerMode(true); break;
            case 6: prefs.setScopeInvalid(true); break;
            case 7: prefs.setAccountTransitionPending(true); break;
            case 9: prefs.clearAuthSession(); break;
            case 8: db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{SUPER}); break;
        }
    }
    private void restoreIdentity() {
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        db.getWritableDatabase().execSQL("UPDATE admin SET role='SUPER_ADMIN' WHERE email=?", new Object[]{SUPER});
        AccessPolicy.signIn(SUPER);
    }

    @Test public void headerOnlyAndInvalidOnlyHaveNoConfirmAction() throws Exception {
        open(); preview("email,full_name,password\n"); assertEquals(0, count());
        assertEquals(android.view.View.GONE, dialog().getButton(AlertDialog.BUTTON_NEGATIVE).getVisibility());
        click(AlertDialog.BUTTON_POSITIVE); assertTrue(controller.get().isFinishing()); close();
        open(); preview("email,full_name,password\ninvalid,QA,synthetic-secret\n");
        assertTrue(message().contains("Dòng hợp lệ: 0")); click(AlertDialog.BUTTON_POSITIVE); assertEquals(0, count());
    }

    @Test public void malformedOrUnreadableFileNeverWrites() throws Exception {
        open(); preview("student_id,full_name\nBAD,QA\n"); assertTrue(controller.get().isFinishing()); close();
        open(); deliver(Uri.fromFile(new File(context.getCacheDir(), "missing-teacher.csv"))); waitWorker();
        assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }

    @Test public void processLossRequiresRetryAndOldIdentitySurvivesRecreation() throws Exception {
        open(); preview(ROW); Bundle saved = new Bundle(); controller.saveInstanceState(saved); close();
        controller = Robolectric.buildActivity(TeacherCsvImportActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).create(saved).start().resume().visible();
        assertTrue(controller.get().isFinishing()); assertFalse(model().started); assertEquals(0, count()); close();
        open(); prefs.setServerUrl("https://other.example.invalid"); controller.recreate();
        assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }
}
