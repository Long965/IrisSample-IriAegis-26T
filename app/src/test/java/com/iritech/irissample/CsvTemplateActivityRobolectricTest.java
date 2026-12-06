package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import androidx.lifecycle.ViewModelProvider;
import com.iritech.irissample.database.face.FaceDatabase;
import java.io.BufferedReader;
import java.io.File;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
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
public class CsvTemplateActivityRobolectricTest {
    private static final String EMAIL = "template-qa@example.invalid";

    @Before public void setUp() {
        deleteAudit();
        var prefs = new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(RuntimeEnvironment.getApplication())
                .insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
    }

    @After public void tearDown() {
        AccessPolicy.signOut();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        deleteAudit();
    }

    private void deleteAudit() {
        android.database.sqlite.SQLiteDatabase.deleteDatabase(new File(
                RuntimeEnvironment.getApplication().getNoBackupFilesDir(), "local-operation-audit.db"));
    }

    private Intent entry() {
        return new Intent(RuntimeEnvironment.getApplication(), CsvTemplateActivity.class)
                .putExtra("USER_EMAIL", EMAIL);
    }

    @Test public void saveUsesDocumentPickerAndExportsOnlyImportableEmptyHeader() throws Exception {
        var controller = Robolectric.buildActivity(CsvTemplateActivity.class, entry()).setup();
        var activity = controller.get();
        var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Intent picker = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
        assertEquals("text/csv", picker.getType());
        assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
        File output = File.createTempFile("csv-template", ".csv", activity.getCacheDir());
        activity.onActivityResult(1, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(output)));
        var model = new ViewModelProvider(activity).get(CsvTemplateActivity.ExportModel.class);
        model.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        String csv = new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8);
        assertTrue(csv.startsWith("\uFEFFstudent_id,full_name,"));
        assertEquals(1, csv.lines().count());
        assertFalse(csv.contains(EMAIL));
        assertFalse(csv.contains("password"));
        var parsed = StudentCsvParser.parse(new BufferedReader(new StringReader(csv)));
        assertTrue(parsed.students.isEmpty());
        assertEquals(0, parsed.skipped);
        assertEquals(Boolean.TRUE, model.result.getValue());
        try (LocalOperationAudit audit = new LocalOperationAudit(activity)) {
            var events = audit.read(0, 100);
            assertEquals(2, events.size()); assertEquals("SUCCESS", events.get(0).result);
            assertEquals("STUDENT_TEMPLATE_EXPORT", events.get(0).action);
            assertEquals("STUDENT_CSV", events.get(0).targetId);
        }
        assertTrue(activity.isFinishing());
        controller.pause().stop().destroy();
    }

    @Test public void revokedIdentityBeforePickerResultCannotOverwriteDestination() throws Exception {
        var controller = Robolectric.buildActivity(CsvTemplateActivity.class, entry()).setup();
        var activity = controller.get();
        File output = File.createTempFile("csv-template-denied", ".csv", activity.getCacheDir());
        Files.write(output.toPath(), "untouched".getBytes(StandardCharsets.UTF_8));
        AccessPolicy.signOut();
        activity.onActivityResult(1, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(output)));
        assertEquals("untouched", new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8));
        assertTrue(activity.isFinishing());
        controller.pause().stop().destroy();
    }

    @Test public void cancellationAndMissingIdentityDoNotStartExport() {
        var denied = Robolectric.buildActivity(CsvTemplateActivity.class,
                new Intent(RuntimeEnvironment.getApplication(), CsvTemplateActivity.class)).setup();
        assertTrue(denied.get().isFinishing());
        assertNull(Shadows.shadowOf(denied.get()).getNextStartedActivityForResult());
        denied.pause().stop().destroy();
        var controller = Robolectric.buildActivity(CsvTemplateActivity.class, entry()).setup();
        controller.get().onActivityResult(1, Activity.RESULT_CANCELED, null);
        var model = new ViewModelProvider(controller.get()).get(CsvTemplateActivity.ExportModel.class);
        assertFalse(model.started);
        assertTrue(controller.get().isFinishing());
        controller.pause().stop().destroy();
    }

    @Test public void rotationRetainsQueuedExportAndRechecksIdentityBeforeOpeningFile() throws Exception {
        var controller = Robolectric.buildActivity(CsvTemplateActivity.class, entry()).setup();
        var activity = controller.get();
        var dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        var model = new ViewModelProvider(activity).get(CsvTemplateActivity.ExportModel.class);
        var release = new java.util.concurrent.CountDownLatch(1);
        model.worker.submit(() -> {
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        });
        File output = File.createTempFile("csv-template-rotation", ".csv", activity.getCacheDir());
        Files.write(output.toPath(), "untouched".getBytes(StandardCharsets.UTF_8));
        activity.onActivityResult(1, Activity.RESULT_OK, new Intent().setData(Uri.fromFile(output)));
        controller.recreate();
        assertSame(model, new ViewModelProvider(controller.get()).get(CsvTemplateActivity.ExportModel.class));
        AccessPolicy.signOut();
        release.countDown();
        model.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Boolean.FALSE, model.result.getValue());
        assertEquals("untouched", new String(Files.readAllBytes(output.toPath()), StandardCharsets.UTF_8));
        assertTrue(controller.get().isFinishing());
        controller.pause().stop().destroy();
    }

    @Test public void providerFailureIsReportedWithoutPrivatePathAndDoesNotReplay() throws Exception {
        var controller = Robolectric.buildActivity(CsvTemplateActivity.class, entry()).setup();
        var activity = controller.get();
        var model = new ViewModelProvider(activity).get(CsvTemplateActivity.ExportModel.class);
        activity.onActivityResult(1, Activity.RESULT_OK,
                new Intent().setData(Uri.parse("file:///missing-private-template-directory/template.csv")));
        model.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Boolean.FALSE, model.result.getValue());
        assertEquals(activity.getString(R.string.csv_template_failed),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        File other = File.createTempFile("csv-template-no-replay", ".csv", activity.getCacheDir());
        Files.write(other.toPath(), "untouched".getBytes(StandardCharsets.UTF_8));
        model.export(activity, entry(), Uri.fromFile(other));
        model.worker.submit(() -> {}).get(10, TimeUnit.SECONDS);
        assertEquals("untouched", new String(Files.readAllBytes(other.toPath()), StandardCharsets.UTF_8));
        controller.pause().stop().destroy();
    }
}
