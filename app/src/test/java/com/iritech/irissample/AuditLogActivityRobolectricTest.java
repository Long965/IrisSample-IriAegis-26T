package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.widget.*;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class AuditLogActivityRobolectricTest {
    static okhttp3.Interceptor transport;
    private Context context;
    private AndroidSyncPrefs prefs;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private volatile Request request;
    private volatile boolean malformed;
    private volatile int code = 200;
    private volatile int sends;
    private volatile String detailTarget = "STUDENTS", detailAction = "SYNC_CREATE", detailHistory = "null";
    private volatile boolean mismatchDetail;
    public static class TestActivity extends AuditLogActivity {
        @Override protected AdminStatusRepository createRepository(Bundle identity) {
            return new AdminStatusRepository(this, identity, transport);
        }
    }
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("super@example.invalid", "fixture-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        prefs = new AndroidSyncPrefs(context); prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000/"); prefs.setServerAccountId("super");
        prefs.setScopeSignature("scope-one"); prefs.setAuthToken("synthetic-access");
        prefs.setAccountTransitionPending(false); prefs.setScopeInvalid(false);
        transport = chain -> {
            request = chain.request(); sends++;
            boolean detail = request.url().encodedPath().contains("/audit-events/");
            int offset = detail ? 0 : Integer.parseInt(request.url().queryParameter("offset"));
            int count = offset == 0 ? 100 : 1;
            StringBuilder items = new StringBuilder();
            for (int i = 0; i < count; i++) {
                if (i > 0) items.append(',');
                items.append("{\"event_id\":\"event-").append(offset + i).append("\",\"request_id\":\"request-one\",\"actor_type\":\"ADMIN\",\"actor_id\":\"super\",\"action\":\"SYNC_CREATE\",\"target_type\":\"STUDENTS\",\"target_id\":\"synthetic-student\",\"result\":\"SUCCESS\",\"occurred_at\":\"2026-12-05T00:00:00Z\"}");
            }
            String json = malformed ? "{}" : "{\"items\":[" + items + "],\"total\":101,\"limit\":100,\"offset\":" + offset + ",\"count\":" + count + ",\"has_more\":" + (offset == 0) + "}";
            json = json.replace("STUDENTS", detailTarget).replace("SYNC_CREATE", detailAction);
            if (detail && !malformed) {
                com.google.gson.JsonObject event = new com.google.gson.Gson().fromJson(json, com.google.gson.JsonObject.class)
                        .getAsJsonArray("items").get(0).getAsJsonObject();
                if (mismatchDetail) event.addProperty("event_id", "other-event");
                json = "{\"event\":" + event + ",\"detail\":" + detailHistory + "}";
            }
            return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code)
                    .message("fixture").body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        };
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        transport = null;
    }
    private void launch(Bundle saved) {
        controller = Robolectric.buildActivity(TestActivity.class, AuditLogActivity.intent(context).setClass(context, TestActivity.class));
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.create(saved).start().resume().visible(); activity = controller.get();
    }
    private void until(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do { Shadows.shadowOf(Looper.getMainLooper()).idle(); if (condition.getAsBoolean()) return; Thread.sleep(10); }
        while (System.nanoTime() < deadline);
        fail("Audit operation did not finish");
    }
    private LinearLayout rows() { return activity.findViewById(R.id.auditRows); }
    private Button button(int id) { return activity.findViewById(id); }
    private EditText input(String key) { return activity.getWindow().getDecorView().findViewWithTag(key); }
    @Test public void rejectedScreenCanSaveStateBeforeFilterUiExists() {
        AccessPolicy.signOut(); launch(null);
        assertTrue(activity.isFinishing());
        controller.saveInstanceState(new Bundle());
    }

    @Test public void expandedFiltersAndAppliedCountSurviveRecreation() throws Exception {
        launch(null); until(() -> button(R.id.auditReload).isEnabled());
        Button toggle = activity.getWindow().getDecorView().findViewWithTag("audit-filter-toggle");
        android.view.View fields = activity.getWindow().getDecorView().findViewWithTag("audit-filter-fields");
        assertEquals(android.view.View.GONE, fields.getVisibility());
        toggle.performClick(); input("action").setText("SYNC_CREATE");
        button(R.id.auditReload).performClick(); until(() -> button(R.id.auditReload).isEnabled());
        assertEquals(activity.getString(R.string.feature_audit_filters_hide_count, 1), toggle.getText().toString());
        Bundle saved = new Bundle(); controller.saveInstanceState(saved).pause().stop().destroy(); controller = null;
        launch(saved); until(() -> button(R.id.auditReload).isEnabled());
        fields = activity.getWindow().getDecorView().findViewWithTag("audit-filter-fields");
        assertEquals(android.view.View.VISIBLE, fields.getVisibility());
        assertEquals("SYNC_CREATE", input("action").getText().toString());
        toggle = activity.getWindow().getDecorView().findViewWithTag("audit-filter-toggle");
        toggle.performClick();
        assertEquals(activity.getString(R.string.feature_audit_filters_count, 1), toggle.getText().toString());
    }

    @Test public void exactFiltersPaginationAndDraftsSurviveRecreation() throws Exception {
        launch(null); until(() -> rows().getChildCount() == 100);
        assertEquals("/api/v1/audit-events", request.url().encodedPath());
        assertEquals("Bearer synthetic-access", request.header("Authorization"));
        assertTrue(((TextView)rows().getChildAt(0)).getText().toString().contains("SYNC_CREATE"));
        assertFalse(rows().getChildAt(0).isSaveEnabled());
        input("action").setText("SYNC_CREATE"); input("date_from").setText("2026-12-05");
        button(R.id.auditReload).performClick(); until(() -> button(R.id.auditNext).isEnabled());
        assertEquals("SYNC_CREATE", request.url().queryParameter("action"));
        assertEquals("2026-12-05", request.url().queryParameter("date_from"));
        button(R.id.auditNext).performClick(); until(() -> rows().getChildCount() == 1);
        assertEquals("100", request.url().queryParameter("offset")); assertFalse(button(R.id.auditNext).isEnabled());
        input("action").setText("UNAPPLIED_DRAFT");
        Bundle saved = new Bundle(); controller.saveInstanceState(saved).pause().stop().destroy(); controller = null;
        launch(saved); until(() -> rows().getChildCount() == 1);
        assertEquals("100", request.url().queryParameter("offset"));
        assertEquals("SYNC_CREATE", request.url().queryParameter("action"));
        assertEquals("UNAPPLIED_DRAFT", input("action").getText().toString());
        button(R.id.auditPrevious).performClick(); until(() -> rows().getChildCount() == 100);
        assertEquals("0", request.url().queryParameter("offset"));
    }
    @Test public void malformedOrHttpFailureClearsPreviouslyDisplayedEvents() throws Exception {
        launch(null); until(() -> rows().getChildCount() == 100);
        malformed = true; button(R.id.auditReload).performClick(); until(() -> button(R.id.auditReload).isEnabled());
        assertEquals(0, rows().getChildCount()); assertFalse(button(R.id.auditNext).isEnabled());
        assertEquals(activity.getString(R.string.audit_unknown), ((TextView)activity.findViewById(R.id.auditMessage)).getText().toString());
        malformed = false; code = 500; button(R.id.auditReload).performClick(); until(() -> button(R.id.auditReload).isEnabled());
        assertEquals(0, rows().getChildCount());
    }
    @Test public void changedScopeClosesAndClearsLoadedEvents() throws Exception {
        launch(null); until(() -> rows().getChildCount() == 100);
        prefs.setScopeSignature("scope-two"); controller.pause().resume();
        assertTrue(activity.isFinishing()); assertEquals(0, rows().getChildCount());
    }
    @Test public void serverPermissionDenialClosesScreen() throws Exception {
        code = 403; launch(null); until(() -> activity.isFinishing()); assertEquals(0, rows().getChildCount());
    }
    @Test public void invalidFilterDoesNotTransmitOrRetainPreviousEvents() throws Exception {
        launch(null); until(() -> rows().getChildCount() == 100);
        int before = sends; input("actor_type").setText("TOO_LONG_ACTOR_TYPE"); button(R.id.auditReload).performClick();
        assertEquals(before, sends); assertEquals(0, rows().getChildCount());
    }
    private android.app.Dialog dialog() { return org.robolectric.shadows.ShadowDialog.getLatestDialog(); }
    private String detailMessage() { return ((TextView)dialog().findViewById(android.R.id.message)).getText().toString(); }
    @Test public void detailPermissionDenialClosesScreenAndClearsRows() throws Exception {
        launch(null); until(() -> rows().getChildCount() == 100);
        code = 403; rows().getChildAt(0).performClick(); until(() -> activity.isFinishing());
        assertEquals(0, rows().getChildCount()); assertFalse(dialog().isShowing());
    }
    @Test public void detailShowsReasonAndIsDismissedOnScopeChange() throws Exception {
        detailTarget = "SESSION_RESULT_EVENT"; detailAction = "SESSION_RESULT_CORRECT";
        detailHistory = "{\"session_id\":\"session-one\",\"student_id\":\"S1\",\"reason\":\"Synthetic review\","
                + "\"before_status\":\"LATE\",\"before_method\":\"FACE\",\"after_status\":\"EXCUSED\",\"after_method\":\"MANUAL\",\"version\":2}";
        launch(null); until(() -> rows().getChildCount() == 100);
        rows().getChildAt(0).performClick(); until(() -> detailMessage().contains("Synthetic review"));
        assertTrue(detailMessage().contains("FACE")); assertTrue(detailMessage().contains("EXCUSED"));
        assertEquals("/api/v1/audit-events/event-0", request.url().encodedPath());
        assertTrue((dialog().getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_SECURE) != 0);
        prefs.setScopeSignature("scope-two"); controller.pause().resume();
        assertTrue(activity.isFinishing()); assertFalse(dialog().isShowing()); assertEquals(0, rows().getChildCount());
    }
    @Test public void detailRejectsMismatchedResponseAndDoesNotSurviveBackground() throws Exception {
        launch(null); until(() -> rows().getChildCount() == 100);
        rows().getChildAt(0).performClick(); until(() -> detailMessage().equals(activity.getString(R.string.audit_detail_none)));
        dialog().dismiss(); mismatchDetail = true;
        rows().getChildAt(0).performClick(); until(() -> detailMessage().equals(activity.getString(R.string.audit_detail_unknown)));
        controller.pause().stop(); assertFalse(dialog().isShowing());
    }
}
