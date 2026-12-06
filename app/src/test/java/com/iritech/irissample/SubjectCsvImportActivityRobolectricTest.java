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
public class SubjectCsvImportActivityRobolectricTest {
    private static final String SUPER = "subject-csv-super@example.invalid";
    private static final String OTHER = "subject-csv-other@example.invalid";
    private static final String ROW = "subject_id,subject_name\nNEW01,New QA\n";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;
    private ActivityController<SubjectCsvImportActivity> controller;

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
        SubjectCsvImportViewModel model = model();
        controller.pause().stop().destroy();
        model.worker.awaitTermination(20, TimeUnit.SECONDS);
        controller = null;
    }
    private SubjectCsvImportActivity open() {
        controller = Robolectric.buildActivity(SubjectCsvImportActivity.class,
                new Intent().putExtra("USER_EMAIL", AccessPolicy.email())).setup();
        return controller.get();
    }
    private SubjectCsvImportViewModel model() {
        return new ViewModelProvider(controller.get()).get(SubjectCsvImportViewModel.class);
    }
    private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private void waitWorker() throws Exception { model().worker.submit(() -> {}).get(20, TimeUnit.SECONDS); idle(); }
    private Uri csv(String content) throws Exception {
        File file = File.createTempFile("subject-csv-qa-", ".csv", context.getCacheDir());
        file.deleteOnExit(); Files.write(file.toPath(), content.getBytes(StandardCharsets.UTF_8));
        return Uri.fromFile(file);
    }
    private void deliver(Uri uri) { controller.get().onActivityResult(1, Activity.RESULT_OK, new Intent().setData(uri)); }
    private void preview(String content) throws Exception { deliver(csv(content)); waitWorker(); }
    private AlertDialog dialog() { return ShadowAlertDialog.getLatestAlertDialog(); }
    private String message() { return Shadows.shadowOf(dialog()).getMessage().toString(); }
    private void click(int button) { dialog().getButton(button).performClick(); idle(); }
    private int count() {
        try (Cursor rows = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM subjects", null)) {
            assertTrue(rows.moveToFirst()); return rows.getInt(0);
        }
    }
    private boolean exists(String id) {
        try (Cursor row = db.getReadableDatabase().rawQuery("SELECT 1 FROM subjects WHERE subject_id=?", new String[]{id})) {
            return row.moveToFirst();
        }
    }
    private String signInAdmin() {
        String email = "subject-csv-admin@example.invalid";
        assertTrue(db.insertAdmin(email, "test-only-password", "Admin QA", "", "", "", null, "", "GV-CSV"));
        AccessPolicy.signIn(email);
        return email;
    }

    @Test public void adminChoicesSurviveRotationAndOnlyFinalConfirmationWrites() throws Exception {
        String admin = signInAdmin(); open();
        preview("subject_id,subject_name,instructor_id\nSELF01,Private Subject,private-target\nSKIP01,Other Private,private-target\n");
        assertTrue(message().contains("2")); assertFalse(message().contains("private-target"));
        assertFalse(message().contains("Private Subject")); assertEquals(0, count());
        click(AlertDialog.BUTTON_POSITIVE); assertEquals(0, count());
        assertTrue(message().contains("3"));
        controller.recreate(); assertTrue(message().contains("3"));
        click(AlertDialog.BUTTON_NEGATIVE); assertEquals(0, count());
        assertTrue(message().contains("Dòng hợp lệ: 1"));
        controller.recreate(); assertEquals(0, count());
        click(AlertDialog.BUTTON_POSITIVE); waitWorker();
        assertEquals(1, count()); assertTrue(exists("SELF01")); assertFalse(exists("SKIP01"));
        assertTrue(message().contains("Bỏ qua theo lựa chọn: 1"));
        try (Cursor row = db.getReadableDatabase().rawQuery("SELECT instructor_id FROM subjects WHERE subject_id='SELF01'", null)) {
            assertTrue(row.moveToFirst()); assertEquals(db.getAdminIdByEmail(admin), row.getString(0));
        }
    }

    @Test public void adminCanCancelAfterChoicesOrSkipAllWithoutWrites() throws Exception {
        signInAdmin(); open();
        String data = "subject_id,subject_name,instructor_id\nNEW01,Private QA,private-target\n";
        preview(data); click(AlertDialog.BUTTON_POSITIVE);
        click(AlertDialog.BUTTON_NEGATIVE); assertEquals(0, count()); close();
        open(); preview(data); click(AlertDialog.BUTTON_NEGATIVE);
        assertTrue(message().contains("Dòng hợp lệ: 0"));
        assertEquals(android.view.View.GONE, dialog().getButton(AlertDialog.BUTTON_NEGATIVE).getVisibility());
        click(AlertDialog.BUTTON_POSITIVE); assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }

    @Test public void changedServerOrPromotedAdminCannotChooseOrConfirmOldPlan() throws Exception {
        String admin = signInAdmin(); open();
        String data = "subject_id,subject_name,instructor_id\nNEW01,Private QA,private-target\n";
        preview(data); prefs.setServerUrl("https://other.example.invalid");
        click(AlertDialog.BUTTON_POSITIVE); assertTrue(controller.get().isFinishing()); assertEquals(0, count()); close();
        prefs.setServerUrl(""); open(); preview(data); click(AlertDialog.BUTTON_POSITIVE);
        db.getWritableDatabase().execSQL("UPDATE admin SET role='SUPER_ADMIN' WHERE email=?", new Object[]{admin});
        click(AlertDialog.BUTTON_POSITIVE); waitWorker();
        assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }

    @Test public void queuedCommitRechecksIdentityBeforeWriting() throws Exception {
        open(); preview(ROW); CountDownLatch release = new CountDownLatch(1);
        model().worker.submit(() -> { try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); } });
        try { click(AlertDialog.BUTTON_POSITIVE); prefs.setScopeInvalid(true); }
        finally { release.countDown(); }
        waitWorker(); assertEquals(0, count()); assertTrue(message().contains(SubjectCsvImport.PERMISSION_CHANGED));
        assertTrue(message().contains("Thêm mới: 0"));
    }

    @Test public void pickerIsOpenableAndCancelWritesNothing() {
        SubjectCsvImportActivity screen = open();
        Intent picker = Shadows.shadowOf(screen).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
        assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
        screen.onActivityResult(1, Activity.RESULT_CANCELED, null);
        assertTrue(screen.isFinishing()); assertEquals(0, count());
    }

    @Test public void previewShowsPhysicalErrorsWithoutCredentialsAndCancelNeverWrites() throws Exception {
        open(); preview(ROW + "\n!bad,Private Name\n");
        assertEquals(0, count()); assertTrue(message().contains("Dòng hợp lệ: 1"));
        assertTrue(message().contains("Dòng 4:"));
        assertFalse(message().contains("NEW01")); assertFalse(message().contains("Private Name"));
        assertFalse(message().contains("New QA"));
        click(AlertDialog.BUTTON_NEGATIVE); assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }

    @Test public void confirmationUsesOriginalPreviewOnceAndDoesNotOverwriteExisting() throws Exception {
        String actor = db.getAdminIdByEmail(SUPER);
        assertTrue(db.createSubject("OLD01", "Original QA", null, actor, actor) > 0);
        open(); Uri source = csv(ROW + "OLD01,Replacement QA\n");
        deliver(source); waitWorker(); assertEquals(1, count());
        Files.write(new File(source.getPath()).toPath(),
                "subject_id,subject_name\nCHANGED01,Changed QA\n".getBytes(StandardCharsets.UTF_8));
        click(AlertDialog.BUTTON_POSITIVE); waitWorker(); model().confirm(); deliver(source); waitWorker();
        assertEquals(2, count()); assertTrue(exists("NEW01"));
        assertFalse(exists("CHANGED01")); assertTrue(message().contains("Thêm mới: 1"));
        try (Cursor row = db.getReadableDatabase().rawQuery("SELECT subject_name FROM subjects WHERE subject_id='OLD01'", null)) {
            assertTrue(row.moveToFirst()); assertEquals("Original QA", row.getString(0));
        }
    }

    @Test public void rotationDuringParsingAndPreviewRetainsOneConfirmation() throws Exception {
        open(); SubjectCsvImportViewModel original = model(); CountDownLatch release = new CountDownLatch(1);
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
            // Role changes must not add subjects.
            assertEquals("change " + change, 0, count());
            close(); restoreIdentity();
        }
    }

    @Test public void identityChangesBeforePickerReturnsNeverReadOrWrite() throws Exception {
        for (int change = 0; change < 10; change++) {
            open(); changeIdentity(change); deliver(csv(ROW));
            assertTrue(controller.get().isFinishing()); assertFalse(model().started);
            assertEquals("change " + change, 0, count());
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
        open(); preview("subject_id,subject_name\n"); assertEquals(0, count());
        assertEquals(android.view.View.GONE, dialog().getButton(AlertDialog.BUTTON_NEGATIVE).getVisibility());
        click(AlertDialog.BUTTON_POSITIVE); assertTrue(controller.get().isFinishing()); close();
        open(); preview("subject_id,subject_name\n!invalid,QA\n");
        assertTrue(message().contains("Dòng hợp lệ: 0")); click(AlertDialog.BUTTON_POSITIVE); assertEquals(0, count());
    }

    @Test public void malformedOrUnreadableFileNeverWrites() throws Exception {
        open(); preview("student_id,full_name\nBAD,QA\n"); assertTrue(controller.get().isFinishing()); close();
        open(); deliver(Uri.fromFile(new File(context.getCacheDir(), "missing-teacher.csv"))); waitWorker();
        assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }

    @Test public void processLossRequiresRetryAndOldIdentitySurvivesRecreation() throws Exception {
        open(); preview(ROW); Bundle saved = new Bundle(); controller.saveInstanceState(saved); close();
        controller = Robolectric.buildActivity(SubjectCsvImportActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).create(saved).start().resume().visible();
        assertTrue(controller.get().isFinishing()); assertFalse(model().started); assertEquals(0, count()); close();
        open(); prefs.setServerUrl("https://other.example.invalid"); controller.recreate();
        assertTrue(controller.get().isFinishing()); assertEquals(0, count());
    }
}
