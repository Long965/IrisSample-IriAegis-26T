package com.iritech.irissample;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Looper;
import android.widget.Spinner;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StudentRosterExportRobolectricTest {
    private static final String EMAIL = "roster-qa@example.invalid", OTHER = "other-roster-qa@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;
    private ActivityController<StudentListActivity> controller;
    private StudentListActivity screen;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        deleteAudit();
        prefs = new AndroidSyncPrefs(context);
        resetIdentity();
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        assertTrue(db.insertSuperAdmin(OTHER, "test-only-password", "QA", "", "", "", null, ""));
        for (String id : new String[]{"A", "B"}) {
            ContentValues row = new ContentValues();
            row.put("subject_id", id); row.put("subject_name", "QA course " + id);
            db.getWritableDatabase().insertOrThrow("subjects", null, row);
        }
        for (int i = 0; i < 26; i++) {
            String id = String.format(java.util.Locale.ROOT, "QA%02d", i);
            ContentValues row = new ContentValues();
            row.put("student_id", id); row.put("full_name", "Nguyễn QA " + id);
            row.put("email", "private-contact@example.invalid");
            db.getWritableDatabase().insertOrThrow("students", null, row);
            ContentValues enrollment = new ContentValues();
            enrollment.put("student_id", id); enrollment.put("subject_id", i < 23 ? "A" : "B");
            enrollment.put("enrollment_status", "Enrolled");
            db.getWritableDatabase().insertOrThrow("enrollments", null, enrollment);
        }
    }
    private void resetIdentity() {
        AccessPolicy.signIn(EMAIL); prefs.setServerMode(false); prefs.setServerUrl("");
        prefs.setServerAccountId(null); prefs.setScopeSignature(null);
        prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
    }
    private void deleteAudit() {
        android.database.sqlite.SQLiteDatabase.deleteDatabase(
                new java.io.File(context.getNoBackupFilesDir(), "local-operation-audit.db"));
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        resetIdentity(); AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        deleteAudit();
    }
    private void launch(String subject) {
        Intent intent = new Intent(context, StudentListActivity.class).putExtra("USER_EMAIL", EMAIL);
        if (subject != null) intent.putExtra("subject_id", subject);
        controller = Robolectric.buildActivity(StudentListActivity.class, intent).setup();
        screen = controller.get(); StudentListTestAwait.loaded(screen);
    }
    @Test public void courseCsvActionsCollapseAndKeepSubject() {
        launch("A");
        openCsvActions();
        screen.findViewById(R.id.btnImportCsv).performClick();
        Intent request = Shadows.shadowOf(screen).getNextStartedActivityForResult().intent;
        assertEquals(ImportCsvActivity.class.getName(), request.getComponent().getClassName());
        assertEquals("A", request.getStringExtra("subject_id"));
        openCsvActions();
        screen.findViewById(R.id.btnCsvTemplate).performClick();
        assertFalse(screen.findViewById(R.id.layoutRosterFiles).isShown());
        Intent template = Shadows.shadowOf(screen).getNextStartedActivity();
        assertEquals(CsvTemplateActivity.class.getName(), template.getComponent().getClassName());
        assertEquals("A", template.getStringExtra("subject_id"));
    }

    @Test public void globalCsvActionsToggleWithoutCourseMenu() {
        launch(null);
        openCsvActions();
        assertFalse(screen.findViewById(R.id.btnCourseMore).isShown());
        screen.findViewById(R.id.btnRosterCsv).performClick();
        assertFalse(screen.findViewById(R.id.layoutRosterFiles).isShown());
    }

    private void openCsvActions() {
        assertTrue(screen.findViewById(R.id.btnRosterCsv).isShown());
        assertFalse(screen.findViewById(R.id.layoutRosterFiles).isShown());
        screen.findViewById(R.id.btnRosterCsv).performClick();
        for (int id : new int[]{R.id.btnImportCsv, R.id.btnExportRoster, R.id.btnCsvTemplate}) {
            assertTrue(screen.findViewById(id).isShown());
            assertTrue(screen.findViewById(id).isEnabled());
        }
    }

    private int picker() {
        openCsvActions();
        assertTrue(screen.findViewById(R.id.btnExportRoster).isEnabled());
        screen.findViewById(R.id.btnExportRoster).performClick();
        assertFalse(screen.findViewById(R.id.layoutRosterFiles).isShown());
        var request = Shadows.shadowOf(screen).getNextStartedActivityForResult();
        assertNotNull(request); assertEquals(Intent.ACTION_CREATE_DOCUMENT, request.intent.getAction());
        assertEquals("text/csv", request.intent.getType());
        assertTrue(request.intent.hasCategory(Intent.CATEGORY_OPENABLE));
        assertEquals("students.csv", request.intent.getStringExtra(Intent.EXTRA_TITLE));
        return request.requestCode;
    }
    private String complete(int request) throws Exception {
        Uri uri = Uri.parse("content://qa-roster-provider/list.csv");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, out);
        screen.onActivityResult(request, Activity.RESULT_OK, new Intent().setData(uri));
        awaitExport();
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }
    private void awaitExport() throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (!screen.rosterExport.busy()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("Roster export worker did not finish");
    }
    @Test public void exportsAllMatchingPagesInChosenOrderAndOnlyWhitelistedColumns() throws Exception {
        launch(null);
        ((Spinner) screen.findViewById(R.id.spinnerStudentSort)).setSelection(3);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ArrayList<String> expected = new ArrayList<>(screen.filteredStudentIds);
        assertEquals(26, expected.size()); assertEquals(20, screen.adapter.getCount());
        screen.findViewById(R.id.btnNextStudentPage).performClick();
        assertEquals(6, screen.adapter.getCount());
        int request = picker();
        // Changing search while the picker is open must not mutate its selected ID snapshot.
        screen.edtSearch.setText("QA00");
        String csv = complete(request);
        String[] rows = csv.split("\r\n");
        assertEquals(27, rows.length); assertEquals("\uFEFFstudent_id,full_name,subject_id", rows[0]);
        for (int i = 0; i < expected.size(); i++) assertTrue(rows[i + 1].startsWith(expected.get(i) + ","));
        assertFalse(csv.contains("private-contact")); assertFalse(csv.contains("password"));
        assertFalse(csv.contains("photo")); assertFalse(csv.contains("vector"));
        assertFalse(screen.rosterExport.busy());
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            var events = audit.read(0, 100);
            assertEquals(2, events.size()); assertEquals("SUCCESS", events.get(0).result);
            assertEquals("STUDENT_ROSTER_EXPORT", events.get(0).action);
            assertEquals("ALL_STUDENTS", events.get(0).targetId);
        }
        // Duplicate delivery cannot write a second destination.
        assertEquals("", complete(request));
    }
    @Test public void courseAndAccentSearchIntersectionExportsOnlyMatches() throws Exception {
        launch(null);
        Spinner courses = screen.findViewById(R.id.spinnerStudentCourse);
        courses.setSelection(1); Shadows.shadowOf(Looper.getMainLooper()).idle();
        screen.edtSearch.setText("nguyen qa QA0");
        assertEquals(10, screen.filteredStudentIds.size());
        String csv = complete(picker());
        assertEquals(11, csv.split("\r\n").length);
        assertTrue(csv.contains("QA09,")); assertFalse(csv.contains("QA23,"));
    }
    @Test public void courseRosterExportsScopeAndAttendanceFilter() throws Exception {
        ContentValues hit = new ContentValues(); hit.put("student_id", "QA00"); hit.put("subject_id", "A");
        java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ROOT);
        date.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        hit.put("checkin_date", date.format(new java.util.Date())); hit.put("checkin_time", "08:00:00");
        db.getWritableDatabase().insertOrThrow("checkin_history", null, hit);
        launch("A"); screen.switchFilterAttendance.setChecked(true);
        assertEquals(22, screen.filteredStudentIds.size());
        String csv = complete(picker()); assertEquals(23, csv.split("\r\n").length);
        assertFalse(csv.contains("QA00,")); assertFalse(csv.contains("QA23,")); assertTrue(csv.contains(",A\r\n"));
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            assertEquals("SUBJECT", audit.read(0, 100).get(0).targetType);
            assertEquals("A", audit.read(0, 100).get(0).targetId);
        }
    }
    @Test public void cancelledPickerWritesNothingAndAllowsRetry() throws Exception {
        launch(null); int request = picker();
        screen.onActivityResult(request, Activity.RESULT_CANCELED, null);
        assertFalse(screen.rosterExport.busy()); assertTrue(screen.findViewById(R.id.btnExportRoster).isEnabled());
        assertEquals("", complete(request));
        assertTrue(complete(picker()).startsWith("\uFEFF"));
    }
    @Test public void replacementPrincipalAndReturningLoginDenyOutput() throws Exception {
        launch(null); int request = picker(); AccessPolicy.signIn(OTHER);
        assertEquals("", complete(request));
        resetIdentity();
        // A new login must not revive a repository captured by the old screen.
        assertFalse(screen.rosterExport.authorized());
    }
    @Test public void replacementScopeDeniesOutput() throws Exception {
        launch(null); int request = picker(); prefs.setScopeSignature("replacement-scope");
        assertEquals("", complete(request));
    }
    @Test public void revokedCourseDoesNotOpenDestination() throws Exception {
        launch("A"); int request = picker();
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{EMAIL});
        assertEquals("", complete(request));
    }
    @Test public void removedMemberFailsWholeSelectionBeforeWriting() throws Exception {
        launch("A"); int request = picker();
        db.getWritableDatabase().execSQL("DELETE FROM enrollments WHERE student_id='QA00' AND subject_id='A'");
        assertEquals("", complete(request));
    }
    @Test public void providerErrorReportsFailureWithoutPrivatePath() throws Exception {
        launch(null); int request = picker();
        screen.onActivityResult(request, Activity.RESULT_OK,
                new Intent().setData(Uri.parse("file:///missing-private-roster-folder/list.csv")));
        awaitExport();
        assertEquals(context.getString(R.string.student_roster_failed),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        assertTrue(screen.findViewById(R.id.btnExportRoster).isEnabled());
    }
    @Test public void recreationRetainsOriginalSelectionAndDoesNotReopenPicker() throws Exception {
        launch(null); int request = picker(); StudentRosterExportModel original = screen.rosterExport;
        controller.recreate(); screen = controller.get(); StudentListTestAwait.loaded(screen);
        assertSame(original, screen.rosterExport);
        assertNull(Shadows.shadowOf(screen).getNextStartedActivityForResult());
        assertEquals(27, complete(request).split("\r\n").length);
    }
    @Test public void lostProcessStateDoesNotReplayExport() throws Exception {
        launch(null); int request = picker();
        Bundle saved = new Bundle(); controller.saveInstanceState(saved).pause().stop().destroy();
        controller = Robolectric.buildActivity(StudentListActivity.class,
                new Intent(context, StudentListActivity.class).putExtra("USER_EMAIL", EMAIL)).create(saved).start().resume().visible();
        screen = controller.get(); StudentListTestAwait.loaded(screen);
        assertEquals("", complete(request)); assertTrue(screen.findViewById(R.id.btnExportRoster).isEnabled());
    }
    @Test public void formulaNamesAndQuotedVietnameseRemainSingleSafeCells() throws Exception {
        db.getWritableDatabase().execSQL("UPDATE students SET full_name=? WHERE student_id='QA00'",
                new Object[]{"=SUM(1,2)\r\nNguyễn \"QA\""});
        launch(null); screen.edtSearch.setText("QA00");
        assertEquals("\uFEFFstudent_id,full_name,subject_id\r\nQA00,\"'=SUM(1,2)\r\nNguyễn \"\"QA\"\"\",\r\n", complete(picker()));
    }
}
