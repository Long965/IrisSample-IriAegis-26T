package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic intercepted reports only; no server/device or student data. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=23, application=android.app.Application.class)
public class AttendanceInsightsRobolectricTest {
    private static Interceptor transport;
    private Context context;
    private ActivityController<TestActivity> controller;
    private volatile int requests;
    private boolean duplicate, brokenFilter;
    public static class TestActivity extends AttendanceInsightsActivity {
        @Override protected AttendanceSessionRepository createRepository(String subject, Bundle identity) {
            return new AttendanceSessionRepository(this, subject, identity, transport);
        }
    }
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        AccessPolicy.signOut(); AuthorizedTestSession.start(context);
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        db.createSubject("INS", "Synthetic", null, db.getAdminIdByEmail(AccessPolicy.email()), null);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context); prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000/"); prefs.setServerAccountId("fixture");
        prefs.setScopeSignature("fixture"); prefs.setAuthToken("synthetic-access");
        transport = chain -> {
            requests++;
            assertEquals("GET", chain.request().method());
            HttpUrl url = chain.request().url(); int page = Integer.parseInt(url.queryParameter("page"));
            com.google.gson.JsonObject report = new com.google.gson.JsonObject();
            report.addProperty("subject_id", "INS"); report.addProperty("denominator", "FIRST_OPEN_ROSTER_ALL_STATUSES");
            report.addProperty("opened_sessions", 5); report.addProperty("total", 2); report.addProperty("page", page);
            report.addProperty("page_size", 20);
            com.google.gson.JsonObject filters = new com.google.gson.JsonObject();
            filters.addProperty("date_from", brokenFilter ? "1999-01-01" : url.queryParameter("date_from"));
            filters.addProperty("date_to", url.queryParameter("date_to"));
            filters.addProperty("timezone", "UTC"); filters.addProperty("field", "starts_at");
            report.add("filters", filters);
            com.google.gson.JsonObject row = new com.google.gson.JsonObject();
            row.addProperty("student_id", duplicate ? "S1" : "S" + page);
            row.addProperty("eligible_sessions", 5); row.addProperty("present_sessions", 1); row.addProperty("present_percent", 20d);
            com.google.gson.JsonObject counts = new com.google.gson.JsonObject();
            counts.addProperty("ON_TIME", 1); counts.addProperty("LATE", 0); counts.addProperty("ABSENT", page == 2 ? 1 : 0);
            counts.addProperty("EXCUSED", 0); counts.addProperty("UNRECORDED", page == 2 ? 3 : 4);
            row.add("counts", counts);
            com.google.gson.JsonArray rows = new com.google.gson.JsonArray(); rows.add(row); report.add("students", rows);
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("fixture")
                    .body(ResponseBody.create(MediaType.parse("application/json"), report.toString())).build();
        };
    }
    private void launch() {
        controller = Robolectric.buildActivity(TestActivity.class,
                AttendanceInsightsActivity.intent(context, "INS").setClass(context, TestActivity.class)).setup();
    }
    @Test public void explicitDateRangeIsAppliedWithoutFetchingUnrelatedWeeksAndGradesExcludeUnrecorded()throws Exception{
        controller=Robolectric.buildActivity(TestActivity.class,AttendanceInsightsActivity.intent(context,"INS")
                .putExtra("assistant_from","2026-12-01").putExtra("assistant_to","2026-12-10").setClass(context,TestActivity.class)).setup();
        waitFor(context.getString(R.string.insights_loaded));assertEquals(2,requests);
        assertTrue(screen().contains("5.00/10"));assertTrue(screen().contains("10.00/10"));
        assertTrue(screen().contains(context.getString(R.string.grade_notice)));
        assertTrue(screen().contains("2026-12-01 → 2026-12-10"));
    }
    @Test public void invalidNavigationRangeFailsBeforeRequest(){
        controller=Robolectric.buildActivity(TestActivity.class,AttendanceInsightsActivity.intent(context,"INS")
                .putExtra("assistant_from","2026-12-31").putExtra("assistant_to","2026-12-01").setClass(context,TestActivity.class)).create();
        assertTrue(controller.get().isFinishing());assertEquals(0,requests);
    }
    private String text(View view) {
        StringBuilder result = new StringBuilder();
        if (view instanceof TextView) result.append(((TextView)view).getText()).append('\n');
        if (view instanceof ViewGroup) for (int i=0; i<((ViewGroup)view).getChildCount(); i++) result.append(text(((ViewGroup)view).getChildAt(i)));
        return result.toString();
    }
    private String screen() { return text(controller.get().getWindow().getDecorView()); }
    private void waitFor(String target) throws Exception {
        long end = System.currentTimeMillis() + 15000;
        while (System.currentTimeMillis() < end) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (screen().contains(target)) return;
            Thread.sleep(20);
        }
        fail("Expected terminal UI: " + target);
    }
    @Test public void allPagesAndWeeksLoadedAndOnlyExplicitAbsenceWarned() throws Exception {
        launch(); waitFor(context.getString(R.string.insights_loaded)); assertEquals(10, requests);
        assertTrue(screen().contains("S2: ")); assertFalse(screen().contains("S1: "));
        assertTrue(screen().contains("20.00%"));
    }
    @Test public void duplicateAcrossPagesDoesNotProducePartialConclusion() throws Exception {
        duplicate = true; launch(); waitFor(context.getString(R.string.insights_error));
        assertEquals(2, requests); assertFalse(screen().contains("S1: "));
        assertFalse(screen().contains(context.getString(R.string.insights_email)));
    }
    @Test public void wrongEchoedDateFilterFailsClosed() throws Exception {
        brokenFilter = true; launch(); waitFor(context.getString(R.string.insights_error)); assertEquals(1, requests);
    }
    @Test public void signOutClosesInsightsOnResume() {
        launch(); AccessPolicy.signOut(); controller.pause().resume(); assertTrue(controller.get().isFinishing());
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
}
