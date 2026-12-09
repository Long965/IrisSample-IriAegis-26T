package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Headless Android with intercepted transport; no server/device or biometric operation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class AttendanceSessionRobolectricTest {
    private static Interceptor transport;
    private Context context;
    private AndroidSyncPrefs prefs;
    private DatabaseHelper db;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private volatile int requests, posts;
    private volatile boolean failWrite;
    private volatile String state = "CLOSED", writeBody, writePath;
    private volatile String resultSubject = "QA";
    private volatile String reportSubject = "QA";
    private volatile boolean corruptReport;
    private volatile boolean corruptFilters;
    private volatile boolean corruptStudentFilter;
    private volatile HttpUrl lastReportUrl, lastCsvUrl;
    private volatile boolean wrongTeacher, wrongAssignment;
    private volatile int rosterSize;

    public static class TestActivity extends AttendanceSessionActivity {
        @Override protected AttendanceSessionRepository createRepository(String subject, Bundle identity) {
            return new AttendanceSessionRepository(this, subject, identity, transport,
                    getIntent().getBooleanExtra("teacher_report", false));
        }
    }
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        new java.io.File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();
        AccessPolicy.signOut(); db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("super@example.invalid", "fixture-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        prefs = new AndroidSyncPrefs(context); prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000/"); prefs.setServerAccountId("super");
        prefs.setScopeSignature("scope-one"); prefs.setAuthToken("synthetic-access");
        transport = chain -> {
            requests++;
            assertEquals("Bearer synthetic-access", chain.request().header("Authorization"));
            String path = chain.request().url().encodedPath();
            if ("POST".equals(chain.request().method())) {
                posts++; writePath = path; okio.Buffer buffer = new okio.Buffer();
                chain.request().body().writeTo(buffer); writeBody = buffer.readUtf8();
                if (failWrite) throw new IOException("Synthetic transport failure");
                state = "OPEN";
            }
            String json = path.endsWith("/session-report") ? report()
                    : path.endsWith("/session-report.csv") ? "student_id,eligible_sessions\nSYNTHETIC,2\n"
                    : path.endsWith("/results")
                    ? roster()
                    : path.endsWith("/state") ? "{\"session\":" + session("QA") + "}"
                    : "{\"sessions\":[" + session("QA") + "],\"page\":1,\"page_size\":20,\"total\":1}";
            if (path.endsWith("/session-report")) {
                lastReportUrl = chain.request().url();
                com.google.gson.JsonObject data = new com.google.gson.JsonParser().parse(json).getAsJsonObject();
                com.google.gson.JsonObject filters = new com.google.gson.JsonObject();
                filters.addProperty("date_from", corruptFilters ? "1999-01-01" : lastReportUrl.queryParameter("date_from"));
                filters.addProperty("date_to", lastReportUrl.queryParameter("date_to"));
                filters.addProperty("student_id", corruptStudentFilter ? "OTHER" : lastReportUrl.queryParameter("student_id"));
                filters.addProperty("session_id", lastReportUrl.queryParameter("session_id"));
                filters.addProperty("timezone", "UTC"); filters.addProperty("field", "starts_at");
                data.add("filters", filters); json = data.toString();
                if (path.startsWith("/api/v1/teachers/")) {
                    data.remove("subject_id");
                    data.addProperty("teacher_id", wrongTeacher ? "OTHER" : db.getAdminIdByEmail("super@example.invalid"));
                    data.addProperty("assignment_scope", wrongAssignment ? "HISTORICAL" : "CURRENT_COURSE_ASSIGNMENT");
                    json = data.toString();
                }
                if (lastReportUrl.queryParameter("session_id") != null) {
                    data.addProperty("opened_sessions", 1);
                    com.google.gson.JsonObject row = data.getAsJsonArray("students").get(0).getAsJsonObject();
                    row.addProperty("eligible_sessions", 1); row.addProperty("present_percent", 100.0);
                    row.getAsJsonObject("counts").addProperty("EXCUSED", 0); json = data.toString();
                }
            }
            if (path.endsWith("/session-report.csv")) lastCsvUrl = chain.request().url();
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(200).message("fixture").body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        };
    }
    private String report() {
        return "{\"subject_id\":\"" + reportSubject + "\",\"denominator\":\"FIRST_OPEN_ROSTER_ALL_STATUSES\","
                + "\"opened_sessions\":2,\"total\":1,\"page\":1,\"page_size\":20,\"students\":[{"
                + "\"student_id\":\"SYNTHETIC\",\"eligible_sessions\":2,\"present_sessions\":1,\"present_percent\":50.0,"
                + "\"counts\":{\"ON_TIME\":1,\"LATE\":0,\"ABSENT\":0,\"EXCUSED\":"
                + (corruptReport ? "0" : "1") + ",\"UNRECORDED\":0}}]}";
    }
    private String roster() {
        com.google.gson.JsonObject data = new com.google.gson.JsonObject();
        data.add("session", new com.google.gson.JsonParser().parse(session(resultSubject)));
        com.google.gson.JsonArray rows = new com.google.gson.JsonArray();
        com.google.gson.JsonObject counts = new com.google.gson.JsonObject();
        for (String status : new String[]{"ON_TIME", "LATE", "ABSENT", "EXCUSED", "UNRECORDED"})
            counts.addProperty(status, 0);
        for (int i = 0; i < rosterSize; i++) {
            String id = String.format(java.util.Locale.ROOT, "S%03d", i);
            String status = i == 44 ? "LATE" : "UNRECORDED";
            com.google.gson.JsonObject row = new com.google.gson.JsonObject();
            row.addProperty("student_id", id); row.addProperty("full_name", i == 44 ? "Đặng Ánh" : "An " + id);
            row.addProperty("status", status);
            if (i == 44) {
                com.google.gson.JsonObject result = new com.google.gson.JsonObject();
                result.addProperty("student_id", id); result.addProperty("session_id", "session-one");
                result.addProperty("status", status); result.addProperty("method", "FACE"); result.addProperty("version", 1);
                row.add("result", result);
            }
            rows.add(row); counts.addProperty(status, counts.get(status).getAsInt() + 1);
        }
        data.add("results", rows);
        com.google.gson.JsonObject summary = new com.google.gson.JsonObject();
        summary.addProperty("roster_count", rosterSize); summary.add("counts", counts); data.add("summary", summary);
        return data.toString();
    }
    @Test public void toolbarTracksReportModeAndReturnsToSessions() throws Exception {
        launch();
        androidx.appcompat.widget.Toolbar toolbar = activity.getWindow().getDecorView().findViewWithTag("feature-toolbar");
        assertEquals(activity.getString(R.string.session_title), toolbar.getTitle().toString());
        button(activity.getString(R.string.session_report)).performClick(); await();
        assertEquals(activity.getString(R.string.session_report), toolbar.getTitle().toString());
        button(activity.getString(R.string.session_report_back)).performClick(); await();
        assertEquals(activity.getString(R.string.session_title), toolbar.getTitle().toString());
    }

    @Test public void rosterFiltersWholeSnapshotBeforePagingAndSurvivesRecreation() throws Exception {
        rosterSize = 45; launch(); select();
        assertNotNull(rosterRow("S000")); assertNull(rosterRow("S044"));
        activity.getWindow().getDecorView().findViewWithTag("roster-next").performClick();
        assertNotNull(rosterRow("S020")); assertNull(rosterRow("S000"));
        applyRosterFilter("dang", 2, 3);
        assertNotNull(rosterRow("S044")); assertNull(rosterRow("S020"));
        assertNull(activity.getWindow().getDecorView().findViewWithTag("roster-next"));
        assertNull(activity.getWindow().getDecorView().findViewWithTag("roster-previous"));
        controller.recreate(); activity = controller.get(); await();
        assertNotNull(rosterRow("S044")); assertNull(rosterRow("S000"));
        applyRosterFilter("S044", 5, 0); // An unrecorded-only filter must exclude this late result.
        assertNull(rosterRow("S044")); assertNull(rosterRow("S000"));
        assertEquals(0, posts);
    }
    @Test public void rosterSortPagingAndClearKeepRowsAndActionsTogether() throws Exception {
        rosterSize = 45; launch(); select(); applyRosterFilter("", 0, 3);
        assertNotNull(rosterRow("S044")); assertNotNull(rosterRow("S025")); assertNull(rosterRow("S024"));
        activity.getWindow().getDecorView().findViewWithTag("roster-next").performClick();
        assertNotNull(rosterRow("S024")); assertNull(rosterRow("S044"));
        applyRosterFilter("S00", 5, 2);
        assertNotNull(rosterRow("S000")); assertNotNull(rosterRow("S009")); assertNull(rosterRow("S010"));
        button(activity.getString(R.string.session_roster_filter)).performClick();
        androidx.appcompat.app.AlertDialog filter = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        filter.getButton(android.content.DialogInterface.BUTTON_NEUTRAL).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(rosterRow("S000")); assertNotNull(rosterRow("S019")); assertNull(rosterRow("S020"));
        assertNotNull(activity.getWindow().getDecorView().findViewWithTag("roster-next"));
        assertEquals(0, posts);
    }
    private View rosterRow(String id) { return activity.getWindow().getDecorView().findViewWithTag("roster-student-" + id); }
    private void applyRosterFilter(String query, int status, int sort) {
        button(activity.getString(R.string.session_roster_filter)).performClick();
        androidx.appcompat.app.AlertDialog filter = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        ((android.widget.EditText) filter.getWindow().getDecorView().findViewWithTag("roster-query")).setText(query);
        ((android.widget.Spinner) filter.getWindow().getDecorView().findViewWithTag("roster-status")).setSelection(status);
        ((android.widget.Spinner) filter.getWindow().getDecorView().findViewWithTag("roster-sort")).setSelection(sort);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        filter.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private String session(String subject) {
        return "{\"session_id\":\"session-one\",\"subject_id\":\"" + subject + "\",\"title\":\"Session fixture\","
                + "\"starts_at\":\"2026-12-04T00:00:00Z\",\"ends_at\":\"2026-12-04T01:00:00Z\","
                + "\"opened_at\":\"2026-12-04T00:00:00Z\",\"state\":\"" + state + "\",\"version\":2}";
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        transport = null; AccessPolicy.signOut(); FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        new java.io.File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
    }
    private AttendanceSessionRepository repository() {
        return new AttendanceSessionRepository(context, "QA", AttendanceSessionRepository.identity(context), transport);
    }
    private AttendanceSessionRepository teacherRepository() {
        return new AttendanceSessionRepository(context, db.getAdminIdByEmail("super@example.invalid"),
                AttendanceSessionRepository.identity(context), transport, true);
    }
    private void launchTeacher() throws Exception {
        controller = Robolectric.buildActivity(TestActivity.class,
                AttendanceSessionActivity.teacherReportIntent(context, db.getAdminIdByEmail("super@example.invalid"))
                        .setClass(context, TestActivity.class));
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.setup(); activity = controller.get(); await();
    }
    @Test public void teacherReportHasChartAndExportWithoutCourseManagement() throws Exception {
        launchTeacher();
        assertTrue(lastReportUrl.encodedPath().startsWith("/api/v1/teachers/"));
        assertNotNull(activity.getWindow().getDecorView().findViewWithTag("session-report-chart"));
        assertNotNull(button(activity.getString(R.string.session_report_export)));
        assertNull(button(activity.getString(R.string.session_report_back)));
        assertEquals(0, posts);
        try (ResponseBody csv = teacherRepository().exportReport("2026-01-01", null, "SYNTHETIC", null).execute().body()) {
            assertNotNull(csv); assertTrue(csv.string().contains("SYNTHETIC"));
        }
        assertTrue(lastCsvUrl.encodedPath().startsWith("/api/v1/teachers/"));
        assertEquals("2026-01-01", lastCsvUrl.queryParameter("date_from"));
        assertEquals("SYNTHETIC", lastCsvUrl.queryParameter("student_id"));
    }
    @Test public void teacherReportRejectsWrongTarget() throws Exception {
        wrongTeacher = true; launchTeacher();
        assertNull(button(activity.getString(R.string.session_report_export)));
        assertNull(activity.getWindow().getDecorView().findViewWithTag("session-report-chart"));
    }
    @Test public void teacherReportRejectsWrongAssignmentScope() throws Exception {
        wrongAssignment = true; launchTeacher();
        assertNull(button(activity.getString(R.string.session_report_export)));
    }
    @Test public void teacherReportIsReadOnlyAndRevokedRoleBlocksPendingTransmission() throws Exception {
        AttendanceSessionRepository repo = teacherRepository(); assertTrue(repo.authorized());
        assertThrows(SecurityException.class, () -> repo.list(1));
        assertThrows(SecurityException.class, () -> repo.create(new AttendanceSessionRepository.Create("X", "a", "b")));
        retrofit2.Call<AttendanceSessionRepository.Report> call = repo.report(1);
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email='super@example.invalid'");
        assertFalse(repo.authorized()); assertThrows(IOException.class, call::execute); assertEquals(0, requests);
    }
    private void launch() throws Exception {
        controller = Robolectric.buildActivity(TestActivity.class,
                AttendanceSessionActivity.intent(context,"QA").setClass(context,TestActivity.class));
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.setup(); activity = controller.get(); await();
    }
    @Test public void profileStudentFilterLoadsImmediatelyAndSurvivesRecreation() throws Exception {
        controller = Robolectric.buildActivity(TestActivity.class,
                AttendanceSessionActivity.reportIntent(context, "QA").putExtra("report_student", "SYNTHETIC")
                        .setClass(context, TestActivity.class));
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.setup(); activity = controller.get(); await();
        assertEquals("SYNTHETIC", lastReportUrl.queryParameter("student_id"));
        assertNotNull(button(activity.getString(R.string.session_report_export)));
        controller.recreate(); activity = controller.get(); await();
        assertEquals("SYNTHETIC", lastReportUrl.queryParameter("student_id"));
    }
    private void await() throws Exception { until(() -> activity.isFinishing() || activity.findViewById(R.id.sessionReload).isEnabled()); }
    private void until(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do { Shadows.shadowOf(Looper.getMainLooper()).idle(); if (condition.getAsBoolean()) return; Thread.sleep(10); }
        while (System.nanoTime() < deadline);
        fail("Session operation did not finish");
    }
    private Button button(View root, String text) {
        if (root instanceof Button && ((Button)root).getText().toString().contains(text)) return (Button) root;
        if (root instanceof ViewGroup) for (int i=0;i<((ViewGroup)root).getChildCount();i++) {
            Button value = button(((ViewGroup)root).getChildAt(i),text); if (value != null) return value;
        }
        return null;
    }
    private Button button(String text) { return button(activity.getWindow().getDecorView(),text); }
    private void select() throws Exception { button("Session fixture").performClick(); await(); }
    private void reopen() throws Exception {
        button(activity.getString(R.string.session_reopen)).performClick();
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick(); await();
    }
    @Test public void missingCourseDeniedEvenForSuperAdmin() {
        AttendanceSessionRepository repo = new AttendanceSessionRepository(context,"missing",AttendanceSessionRepository.identity(context),transport);
        assertFalse(repo.authorized()); assertThrows(SecurityException.class, () -> repo.list(1)); assertEquals(0,requests);
    }
    @Test public void scopeChangeDeniesPreviouslyCreatedCallAtTransmission() throws Exception {
        retrofit2.Call<AttendanceSessionRepository.SessionList> call = repository().list(1);
        prefs.setScopeSignature("scope-two");
        assertThrows(IOException.class,call::execute); assertEquals(0,requests);
    }
    @Test public void identityChangeDisablesRepository() {
        AttendanceSessionRepository repo = repository(); assertTrue(repo.authorized());
        prefs.setServerAccountId("other"); assertFalse(repo.authorized());
    }
    @Test public void offlineCannotCreateOrList() {
        AttendanceSessionRepository repo = repository(); prefs.setServerMode(false);
        assertThrows(SecurityException.class, () -> repo.create(new AttendanceSessionRepository.Create("X","start","end")));
        assertThrows(SecurityException.class, () -> repo.list(1)); assertEquals(0,requests);
    }
    @Test public void wrongCourseCannotBeMutated() {
        AttendanceSessionRepository.Session row = new AttendanceSessionRepository.Session();
        row.session_id="other"; row.subject_id="OTHER";
        assertThrows(IllegalArgumentException.class, () -> repository().state(row,"OPEN")); assertEquals(0,requests);
    }
    @Test public void faceAssertionCarriesOnlyEventAndCapturedSessionVersion() throws Exception {
        AttendanceSessionRepository.Session row = new AttendanceSessionRepository.Session();
        row.session_id="session-one"; row.subject_id="QA"; row.state="OPEN"; row.version=2;
        repository().face(row,"SYNTHETIC").execute();
        assertEquals("/api/v1/subjects/QA/sessions/session-one/results/SYNTHETIC/face",writePath);
        com.google.gson.JsonObject payload = new com.google.gson.JsonParser().parse(writeBody).getAsJsonObject();
        assertEquals(2,payload.size()); assertEquals(2,payload.get("expected_session_version").getAsInt());
        java.util.UUID.fromString(payload.get("event_id").getAsString());
        row.state="CLOSED";
        assertThrows(IllegalArgumentException.class, () -> repository().face(row,"SYNTHETIC"));
        assertEquals(1,posts);
    }
    @Test public void scopeChangeRejectsPendingFaceBeforeTransmission() throws Exception {
        AttendanceSessionRepository.Session row = new AttendanceSessionRepository.Session();
        row.session_id="session-one"; row.subject_id="QA"; row.state="OPEN"; row.version=2;
        retrofit2.Call<AttendanceSessionRepository.CorrectionReply> call=repository().face(row,"SYNTHETIC");
        prefs.setScopeSignature("changed"); assertThrows(IOException.class,call::execute);
        assertEquals(0,posts);
    }
    @Test public void unsolicitedFaceSuccessCannotWriteSession() throws Exception {
        launch(); select();
        activity.onActivityResult(72,android.app.Activity.RESULT_OK,new android.content.Intent()
                .putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED,true)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,"SYNTHETIC"));
        Shadows.shadowOf(Looper.getMainLooper()).idle(); assertEquals(0,posts);
    }
    @Test public void differentStudentFaceResultIsDiscarded() throws Exception {
        state="OPEN"; launch(); select();
        java.lang.reflect.Field selected=AttendanceSessionActivity.class.getDeclaredField("selected"); selected.setAccessible(true);
        java.lang.reflect.Field pending=AttendanceSessionActivity.class.getDeclaredField("faceSession"); pending.setAccessible(true);
        pending.set(activity,selected.get(activity));
        java.lang.reflect.Field student=AttendanceSessionActivity.class.getDeclaredField("faceStudent"); student.setAccessible(true);
        student.set(activity,"SYNTHETIC");
        activity.onActivityResult(72,android.app.Activity.RESULT_OK,new android.content.Intent()
                .putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED,true)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,"OTHER"));
        Shadows.shadowOf(Looper.getMainLooper()).idle(); assertEquals(0,posts);
        assertFalse(button(activity.getString(R.string.session_close)).isEnabled());
    }
    @Test public void closedSessionCanReopenWithExpectedVersion() throws Exception {
        launch(); select(); assertNotNull(button(activity.getString(R.string.session_reopen)));
        reopen(); assertEquals(1,posts); assertTrue(writePath.endsWith("/session-one/state"));
        com.google.gson.JsonObject body = new com.google.gson.JsonParser().parse(writeBody).getAsJsonObject();
        assertEquals(2,body.size()); assertEquals("OPEN",body.get("state").getAsString());
        assertEquals(2,body.get("expected_version").getAsInt());
        assertNotNull(button(activity.getString(R.string.session_close)));
    }
    @Test public void failedWriteRequiresReadReloadAndNeverReplays() throws Exception {
        launch(); select(); failWrite=true; reopen(); assertEquals(1,posts);
        assertFalse(button(activity.getString(R.string.session_reopen)).isEnabled());
        activity.findViewById(R.id.sessionReload).performClick(); await(); assertEquals(1,posts);
        assertTrue(button(activity.getString(R.string.session_reopen)).isEnabled());
    }
    @Test public void mismatchedResultsDoNotShowManagementActions() throws Exception {
        resultSubject="OTHER"; launch(); select();
        assertNull(button(activity.getString(R.string.session_reopen))); assertEquals(0,posts);
    }
    @Test public void losingIdentityFinishesAndClearsScreenOnResume() throws Exception {
        launch(); select(); controller.pause(); AccessPolicy.signOut(); controller.resume();
        assertTrue(activity.isFinishing()); assertNull(button("Session fixture")); assertEquals(0,posts);
    }
    @Test public void reportShowsFrozenRosterDenominatorAndUsesDocumentPicker() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        assertTrue(allText(activity.getWindow().getDecorView()).contains("SYNTHETIC"));
        assertTrue(allText(activity.getWindow().getDecorView()).contains(
                activity.getString(R.string.session_report_denominator)));
        com.github.mikephil.charting.charts.PieChart chart = activity.getWindow().getDecorView()
                .findViewWithTag("session-report-chart");
        assertNotNull(chart);
        assertEquals(2f, chart.getData().getYValueSum(), 0f);
        assertEquals(2, chart.getData().getDataSet().getEntryCount());
        assertTrue(chart.getContentDescription().toString().contains("SYNTHETIC"));
        assertFalse(chart.isUsePercentValuesEnabled());
        button(activity.getString(R.string.session_report_export)).performClick();
        android.content.Intent picker = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
        assertEquals(android.content.Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
        assertEquals("text/csv", picker.getType()); assertEquals(0, posts);
    }
    @Test public void wrongCourseReportDoesNotExposeExport() throws Exception {
        reportSubject="OTHER"; launch();
        button(activity.getString(R.string.session_report)).performClick(); await();
        assertNull(button(activity.getString(R.string.session_report_export)));
        assertFalse(allText(activity.getWindow().getDecorView()).contains("SYNTHETIC"));
        assertNull(activity.getWindow().getDecorView().findViewWithTag("session-report-chart"));
    }
    @Test public void exportWritesServerCsvToChosenDestination() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        java.io.ByteArrayOutputStream destination = new java.io.ByteArrayOutputStream();
        android.net.Uri uri = android.net.Uri.parse("content://session-test/report.csv");
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, destination);
        button(activity.getString(R.string.session_report_export)).performClick();
        activity.onActivityResult(71, android.app.Activity.RESULT_OK, new android.content.Intent().setData(uri));
        await();
        assertEquals("student_id,eligible_sessions\nSYNTHETIC,2\n", destination.toString("UTF-8"));
        assertTrue(allText(activity.getWindow().getDecorView()).contains(activity.getString(R.string.session_report_export_saved)));
        assertEquals(0, posts);
    }
    @Test public void destinationCloseFailureDoesNotClaimSaved() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        android.net.Uri uri = android.net.Uri.parse("content://session-test/failing.csv");
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, new java.io.ByteArrayOutputStream() {
            @Override public void close() throws IOException { throw new IOException("Synthetic close failure"); }
        });
        button(activity.getString(R.string.session_report_export)).performClick();
        activity.onActivityResult(71, android.app.Activity.RESULT_OK, new android.content.Intent().setData(uri));
        await();
        assertTrue(allText(activity.getWindow().getDecorView()).contains(activity.getString(R.string.session_report_export_failed)));
        assertFalse(allText(activity.getWindow().getDecorView()).contains(activity.getString(R.string.session_report_export_saved)));
    }
    @Test public void inconsistentReportCountsAreRejected() throws Exception {
        corruptReport=true; launch();
        button(activity.getString(R.string.session_report)).performClick(); await();
        assertNull(button(activity.getString(R.string.session_report_export)));
        assertFalse(allText(activity.getWindow().getDecorView()).contains("SYNTHETIC"));
    }
    @Test public void exportRechecksIdentityAtTransmission() throws Exception {
        retrofit2.Call<ResponseBody> call = repository().exportReport();
        prefs.setScopeSignature("scope-two");
        assertThrows(IOException.class,call::execute); assertEquals(0,requests);
    }
    private void chooseDate(int label, int year, int month, int day) throws Exception {
        button(activity.getString(label, "")).performClick();
        android.app.DatePickerDialog picker = (android.app.DatePickerDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        picker.getDatePicker().updateDate(year, month - 1, day);
        picker.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick(); await();
    }
    @Test public void dateRangePersistsAndCsvUsesSameBounds() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        chooseDate(R.string.session_report_from, 2020, 2, 29);
        chooseDate(R.string.session_report_to, 2020, 3, 1);
        assertEquals("2020-02-29", lastReportUrl.queryParameter("date_from"));
        assertEquals("2020-03-01", lastReportUrl.queryParameter("date_to"));
        controller.recreate(); activity = controller.get(); await();
        assertEquals("2020-02-29", lastReportUrl.queryParameter("date_from"));
        java.io.ByteArrayOutputStream destination = new java.io.ByteArrayOutputStream();
        android.net.Uri uri = android.net.Uri.parse("content://session-test/filtered.csv");
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, destination);
        button(activity.getString(R.string.session_report_export)).performClick();
        activity.onActivityResult(71, android.app.Activity.RESULT_OK, new android.content.Intent().setData(uri)); await();
        assertEquals("2020-02-29", lastCsvUrl.queryParameter("date_from"));
        assertEquals("2020-03-01", lastCsvUrl.queryParameter("date_to"));
        assertTrue(destination.size() > 0);
        button(activity.getString(R.string.session_report_clear_dates)).performClick(); await();
        assertNull(lastReportUrl.queryParameter("date_from")); assertNull(lastReportUrl.queryParameter("date_to"));
    }
    @Test public void reversedDateRangeDoesNotRequestAndMismatchedFiltersAreRejected() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        chooseDate(R.string.session_report_from, 2020, 3, 1);
        int before = requests;
        chooseDate(R.string.session_report_to, 2020, 2, 29);
        assertEquals(before, requests);
        assertTrue(allText(activity.getWindow().getDecorView()).contains(activity.getString(R.string.session_report_invalid_dates)));
        corruptFilters = true; activity.findViewById(R.id.sessionReload).performClick(); await();
        assertFalse(button(activity.getString(R.string.session_report_export)).isEnabled());
    }
    @Test public void recreatedDocumentPickerResultDoesNotExportAnotherRange() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        button(activity.getString(R.string.session_report_export)).performClick();
        controller.recreate(); activity = controller.get(); await();
        activity.onActivityResult(71, android.app.Activity.RESULT_OK,
                new android.content.Intent().setData(android.net.Uri.parse("content://session-test/stale.csv")));
        assertNull(lastCsvUrl);
    }
    private void chooseStudent(String id) throws Exception {
        Button filter = button("Sinh viên:"); assertNotNull("Student filter must be available", filter);
        filter.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        android.widget.EditText input = findInput(dialog.getWindow().getDecorView());
        assertNotNull(input); input.setText(id);
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick(); await();
        assertFalse("Confirmed student filter must dismiss the dialog", dialog.isShowing());
    }
    private android.widget.EditText findInput(View view) {
        if (view instanceof android.widget.EditText) return (android.widget.EditText) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            android.widget.EditText input = findInput(((ViewGroup) view).getChildAt(i));
            if (input != null) return input;
        }
        return null;
    }
    @Test public void identityFiltersPersistAndExportSameSelection() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        chooseStudent("SYNTHETIC");
        assertEquals("SYNTHETIC", lastReportUrl.queryParameter("student_id"));
        Button sessionFilter = button("Buổi học:"); assertNotNull(sessionFilter); sessionFilter.performClick(); await();
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        Button choice = button(dialog.getWindow().getDecorView(), "Session fixture"); assertNotNull(choice);
        choice.performClick(); await();
        assertEquals("session-one", lastReportUrl.queryParameter("session_id"));
        controller.recreate(); activity = controller.get(); await();
        assertEquals("SYNTHETIC", lastReportUrl.queryParameter("student_id"));
        assertEquals("session-one", lastReportUrl.queryParameter("session_id"));
        java.io.ByteArrayOutputStream destination = new java.io.ByteArrayOutputStream();
        android.net.Uri uri = android.net.Uri.parse("content://session-test/identity.csv");
        Shadows.shadowOf(context.getContentResolver()).registerOutputStream(uri, destination);
        button(activity.getString(R.string.session_report_export)).performClick();
        activity.onActivityResult(71, android.app.Activity.RESULT_OK, new android.content.Intent().setData(uri)); await();
        assertEquals("SYNTHETIC", lastCsvUrl.queryParameter("student_id"));
        assertEquals("session-one", lastCsvUrl.queryParameter("session_id"));
        button("Xóa bộ lọc sinh viên/buổi học").performClick(); await();
        assertNull(lastReportUrl.queryParameter("student_id")); assertNull(lastReportUrl.queryParameter("session_id"));
    }
    @Test public void identityFilterEchoMismatchDisablesExport() throws Exception {
        launch(); button(activity.getString(R.string.session_report)).performClick(); await();
        chooseStudent("SYNTHETIC");
        corruptStudentFilter = true; activity.findViewById(R.id.sessionReload).performClick(); await();
        assertFalse(button(activity.getString(R.string.session_report_export)).isEnabled());
    }
    private String allText(View view) {
        StringBuilder value = new StringBuilder();
        if (view instanceof TextView) value.append(((TextView)view).getText());
        if (view instanceof ViewGroup) for(int i=0; i<((ViewGroup)view).getChildCount(); i++)
            value.append('\n').append(allText(((ViewGroup)view).getChildAt(i)));
        return value.toString();
    }
}
