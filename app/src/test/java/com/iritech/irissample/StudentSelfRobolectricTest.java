package com.iritech.irissample;

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.TextView;
import android.widget.EditText;
import com.google.android.material.tabs.TabLayout;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.ArrayList;
import java.util.List;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

/** Headless own-data UI contract; intercepted HTTP only, no device or live server. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29)
public class StudentSelfRobolectricTest {
    private static StudentSelfApi api;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private final List<String> paths = new ArrayList<>();
    private volatile int status = 200;
    private volatile String profileStudent = "S1";
    private volatile boolean empty;
    private volatile String patchBody;
    private volatile int patches;
    private AndroidSyncPrefs prefs;
    private OkHttpClient client;

    public static class TestActivity extends StudentSelfActivity {
        @Override protected StudentSelfApi createApi(StudentSession session) { return api; }
    }

    @Before public void setup() {
        StudentSession.clear();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        RuntimeEnvironment.getApplication().getSharedPreferences("attendance_sync_preferences",0)
                .edit().clear().commit();
        AccessPolicy.clearSession(RuntimeEnvironment.getApplication());
        prefs = new AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true); prefs.setServerUrl("http://127.0.0.1:5000/");
        StudentIdentity identity = new StudentIdentity();
        identity.accountId="A1"; identity.studentId="S1"; identity.email="student@example.invalid";
        identity.fullName="Own Student"; identity.role="STUDENT";
        StudentSession.login(RuntimeEnvironment.getApplication(), identity, "test-access", "test-refresh", () -> true);
        client = new OkHttpClient.Builder().addInterceptor(chain -> {
            if (chain.request().method().equals("PATCH")) {
                okio.Buffer buffer = new okio.Buffer(); chain.request().body().writeTo(buffer);
                patchBody = buffer.readUtf8(); patches++;
            }
            String path = chain.request().url().encodedPath();
            synchronized (paths) { paths.add(chain.request().url().encodedPath()
                    + (chain.request().url().encodedQuery() == null ? "" : "?" + chain.request().url().encodedQuery())); }
            String body;
            if (path.endsWith("/courses")) {
                boolean second = "2".equals(chain.request().url().queryParameter("offset"));
                body="{\"items\":"+(empty?"[]":"[{\"subject_id\":\"C1\",\"subject_name\":\"Own Course\",\"time_slot\":\"08:00\"}]")
                        +",\"limit\":2,\"has_more\":"+(!second && !empty)+"}";
            } else if (path.endsWith("/sessions")) {
                boolean second = "1".equals(chain.request().url().queryParameter("offset"));
                body="{\"student_id\":\""+profileStudent+"\",\"denominator\":\"FIRST_OPEN_ROSTER_ALL_STATUSES\","
                        +"\"summary\":{\"student_id\":\""+profileStudent+"\",\"eligible_sessions\":2,\"present_sessions\":1,\"present_percent\":50.0,"
                        +"\"counts\":{\"ON_TIME\":1,\"LATE\":0,\"ABSENT\":0,\"EXCUSED\":0,\"UNRECORDED\":1}},"
                        +"\"items\":[{\"session_id\":\"SESSION\",\"subject_id\":\"C1\",\"subject_name\":\"Own Session Course\","
                        +"\"title\":\"Own Session\",\"starts_at\":\"2026-12-04T08:00:00Z\",\"ends_at\":\"2026-12-04T10:00:00Z\","
                        +"\"state\":\"OPEN\",\"status\":\"UNRECORDED\"}],\"limit\":1,\"has_more\":"+!second+"}";
            } else if (path.endsWith("/history")) {
                boolean second = "50".equals(chain.request().url().queryParameter("offset"));
                body="{\"items\":[{\"subject_id\":\"C1\",\"checkin_date\":\"03/12/2026\",\"checkin_time\":\"08:01\"}],\"limit\":50,\"has_more\":"+!second+"}";
            } else {
                body="{\"student\":{\"student_id\":\""+profileStudent+"\",\"full_name\":\"Own Student\",\"login_email\":\"student@example.invalid\",\"email\":\"contact@example.invalid\",\"phone\":\"fixture-phone\",\"iris_status\":\"UNAVAILABLE\"}}";
            }
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(status).message("fixture").body(ResponseBody.create(MediaType.parse("application/json"),body)).build();
        }).build();
        api = new Retrofit.Builder().baseUrl("http://127.0.0.1:5000/").client(client)
                .callbackExecutor(command -> new android.os.Handler(Looper.getMainLooper()).post(command))
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        StudentSession.clear(); client.dispatcher().cancelAll(); api=null;
        AccessPolicy.clearSession(RuntimeEnvironment.getApplication());
        DatabaseHelper.resetInstance(); RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private void launch() throws Exception {
        controller=Robolectric.buildActivity(TestActivity.class).setup(); activity=controller.get(); await();
    }
    @Test public void assistantHistoryEntrySelectsOwnHistoryTab() throws Exception {
        controller = Robolectric.buildActivity(TestActivity.class,
                new Intent(RuntimeEnvironment.getApplication(), TestActivity.class).putExtra("initial_tab", 2)).setup();
        activity = controller.get(); await();
        assertEquals(2, ((TabLayout) activity.findViewById(R.id.studentSelfTabs)).getSelectedTabPosition());
        synchronized (paths) {
            assertTrue(paths.stream().anyMatch(path -> path.startsWith("/api/v1/student/me/history")));
            assertFalse(paths.stream().anyMatch(path -> path.startsWith("/api/v1/students")));
        }
    }
    private void await() throws Exception {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (activity.isFinishing() || activity.findViewById(R.id.studentSelfLoading).getVisibility()==View.GONE) return;
            Thread.sleep(10);
        } while(System.nanoTime()<deadline);
        fail("Own-data response did not finish");
    }
    private void tab(int index) throws Exception {
        ((TabLayout)activity.findViewById(R.id.studentSelfTabs)).getTabAt(index).select(); await();
    }
    private String text() {
        ViewGroup group=activity.findViewById(R.id.studentSelfContent); StringBuilder result=new StringBuilder();
        for(int i=0;i<group.getChildCount();i++) if(group.getChildAt(i) instanceof TextView)
            result.append(((TextView)group.getChildAt(i)).getText()).append('\n');
        return result.toString();
    }
    private void click(int label) throws Exception {
        ViewGroup group=activity.findViewById(R.id.studentSelfContent);
        for(int i=0;i<group.getChildCount();i++) {
            View view=group.getChildAt(i);
            if(view instanceof Button && ((Button)view).getText().equals(activity.getString(label))) {
                view.performClick(); await(); return;
            }
        }
        fail("Missing action "+label);
    }
    private void assertLogin() {
        assertTrue(activity.isFinishing()); assertNull(StudentSession.current(activity));
        Intent next=Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(LoginActivity.class.getName(),next.getComponent().getClassName());
    }

    private void edit(String email, String phone) throws Exception {
        click(R.string.student_self_edit_contact);
        ((EditText)activity.findViewById(R.id.studentContactEmail)).setText(email);
        ((EditText)activity.findViewById(R.id.studentContactPhone)).setText(phone);
    }
    private void until(java.util.function.BooleanSupplier done) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (done.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("Contact operation did not finish");
    }

    @Test public void contactSaveSendsOnlyContactFieldsAndReloadsOwnProfile() throws Exception {
        launch(); edit(" new@example.invalid ", " 012345 ");
        click(R.string.student_self_save_contact);
        until(() -> activity.findViewById(R.id.studentContactEmail) == null
                && text().contains("Own Student"));
        com.google.gson.JsonObject body = new com.google.gson.JsonParser().parse(patchBody).getAsJsonObject();
        assertEquals(2, body.size()); assertEquals("new@example.invalid", body.get("email").getAsString());
        assertEquals("012345", body.get("phone").getAsString()); assertEquals(1, patches);
        assertNotNull(StudentSession.current(activity)); assertNull(AccessPolicy.email());
    }
    @Test public void invalidContactNeverSendsWrite() throws Exception {
        launch(); edit("invalid", "fixture"); click(R.string.student_self_save_contact);
        assertTrue(text().contains(activity.getString(R.string.student_self_contact_invalid)));
        assertEquals(0, patches);
    }
    @Test public void failedContactWriteRetainsDraftForRetry() throws Exception {
        launch(); edit("draft@example.invalid", "draft-phone"); status=503;
        click(R.string.student_self_save_contact);
        until(() -> text().contains(activity.getString(R.string.student_self_contact_failed)));
        assertEquals("draft@example.invalid", ((EditText)activity.findViewById(R.id.studentContactEmail)).getText().toString());
        assertEquals("draft-phone", ((EditText)activity.findViewById(R.id.studentContactPhone)).getText().toString());
        status=200; click(R.string.student_self_save_contact);
        until(() -> activity.findViewById(R.id.studentContactEmail)==null && text().contains("Own Student"));
        assertEquals(2, patches);
    }
    @Test public void recreationKeepsDraftWithoutSubmittingIt() throws Exception {
        launch(); edit("draft@example.invalid", "draft-phone");
        controller.recreate(); activity=controller.get(); await();
        assertEquals("draft@example.invalid", ((EditText)activity.findViewById(R.id.studentContactEmail)).getText().toString());
        assertEquals("draft-phone", ((EditText)activity.findViewById(R.id.studentContactPhone)).getText().toString());
        assertEquals(0, patches);
    }
    @Test public void changedServerRejectsContactWrite() throws Exception {
        launch(); edit("draft@example.invalid", "draft-phone");
        prefs.setServerUrl("http://127.0.0.1:5001/"); click(R.string.student_self_save_contact);
        assertLogin(); assertEquals(0, patches);
    }
    @Test public void unauthorizedContactWriteClearsSession() throws Exception {
        launch(); edit("draft@example.invalid", "draft-phone"); status=401;
        click(R.string.student_self_save_contact); until(() -> activity.isFinishing()); assertLogin();
    }
    @Test public void clearContactTransmitsExplicitEmptyValues() throws Exception {
        launch(); edit("", ""); click(R.string.student_self_save_contact);
        until(() -> activity.findViewById(R.id.studentContactEmail)==null && text().contains("Own Student"));
        assertEquals("{\"email\":\"\",\"phone\":\"\"}", patchBody);
    }

    @Test public void ownTabsAndPagingUseOnlyPrincipalDerivedPaths() throws Exception {
        launch(); assertTrue(text().contains("Own Student")); assertTrue(text().contains("contact@example.invalid"));
        tab(1); assertTrue(text().contains("Own Course"));
        click(R.string.student_self_next); click(R.string.student_self_previous);
        assertEquals("Điểm danh của tôi", ((TabLayout) activity.findViewById(R.id.studentSelfTabs))
                .getTabAt(2).getText().toString());
        tab(2); assertTrue(text().contains("03/12/2026")); assertTrue(text().contains("08:01"));
        TabLayout tabs = activity.findViewById(R.id.studentSelfTabs);
        assertEquals(4, tabs.getTabCount());
        for (int i = 0; i < tabs.getTabCount(); i++)
            assertNotEquals(activity.getString(R.string.student_self_iris), tabs.getTabAt(i).getText());
        synchronized(paths) {
            assertTrue(paths.contains("/api/v1/student/me/courses?offset=2"));
            assertTrue(paths.contains("/api/v1/student/me/courses?offset=0"));
            for(String path:paths) { assertTrue(path.startsWith("/api/v1/student/me")); assertFalse(path.contains("student_id")); }
        }
    }
    @Test public void ownSessionsShowRealDenominatorAndRetainIndependentPage() throws Exception {
        launch(); tab(3);
        assertTrue(text().contains("Own Session Course"));
        assertTrue(text().contains("1/2"));
        assertTrue(text().contains(activity.getString(R.string.student_self_unrecorded)));
        assertTrue(text().contains(activity.getString(R.string.student_self_denominator)));
        click(R.string.student_self_next);
        tab(2); tab(3); controller.recreate(); activity=controller.get(); await();
        synchronized(paths) {
            assertEquals("/api/v1/student/me/sessions?offset=1", paths.get(paths.size()-1));
        }
        assertEquals(3, ((TabLayout)activity.findViewById(R.id.studentSelfTabs)).getSelectedTabPosition());
        assertEquals(0, patches);
    }
    @Test public void ownSessionsRejectMismatchedPrincipalProjection() throws Exception {
        launch(); profileStudent="S2"; tab(3);
        assertTrue(text().contains(activity.getString(R.string.student_self_error)));
        assertFalse(text().contains("Own Session"));
    }
    @Test public void mismatchedProfileCannotRenderAnotherStudent() throws Exception {
        profileStudent="OTHER"; launch(); assertFalse(text().contains("Own Student"));
        assertTrue(text().contains(activity.getString(R.string.student_self_error)));
    }
    @Test public void serverErrorCanRetryAndEmptyCoursesAreExplicit() throws Exception {
        status=503; launch(); assertTrue(text().contains(activity.getString(R.string.student_self_error)));
        status=200; click(R.string.student_self_retry); assertTrue(text().contains("Own Student"));
        empty=true; tab(1); assertTrue(text().contains(activity.getString(R.string.student_self_empty)));
    }
    @Test public void expiredSessionReturnsToLogin() throws Exception { status=401; launch(); assertLogin(); }
    @Test public void logoutDropsStudentSession() throws Exception {
        launch(); activity.findViewById(R.id.studentSelfLogout).performClick(); assertLogin();
        assertEquals("",prefs.getAuthToken()); assertNull(AccessPolicy.email());
    }
    @Test public void changedServerInvalidatesResumedScreen() throws Exception {
        launch(); controller.pause(); prefs.setServerUrl("http://127.0.0.1:5001/"); controller.resume(); assertLogin();
    }
    @Test public void recreationRetainsTabAndReloadsOwnHistory() throws Exception {
        launch(); tab(2); controller.recreate(); activity=controller.get(); await();
        assertEquals(2,((TabLayout)activity.findViewById(R.id.studentSelfTabs)).getSelectedTabPosition());
        assertTrue(text().contains("03/12/2026")); assertTrue(text().contains("08:01"));
    }
    @Test public void coursePageSurvivesTabSwitchAndRecreation() throws Exception {
        launch(); tab(1); click(R.string.student_self_next);
        tab(2); tab(1);
        synchronized(paths) { assertEquals("/api/v1/student/me/courses?offset=2", paths.get(paths.size()-1)); }
        controller.recreate(); activity=controller.get(); await();
        synchronized(paths) { assertEquals("/api/v1/student/me/courses?offset=2", paths.get(paths.size()-1)); }
        click(R.string.student_self_previous);
        synchronized(paths) { assertEquals("/api/v1/student/me/courses?offset=0", paths.get(paths.size()-1)); }
    }
    @Test public void historyPageIsIndependentFromCoursePageAndRetriesSamePage() throws Exception {
        launch(); tab(1); click(R.string.student_self_next);
        tab(2); click(R.string.student_self_next);
        status=503; tab(1); status=200; click(R.string.student_self_retry);
        synchronized(paths) { assertEquals("/api/v1/student/me/courses?offset=2", paths.get(paths.size()-1)); }
        tab(2); controller.recreate(); activity=controller.get(); await();
        synchronized(paths) { assertEquals("/api/v1/student/me/history?offset=50", paths.get(paths.size()-1)); }
        click(R.string.student_self_previous);
        synchronized(paths) { assertEquals("/api/v1/student/me/history?offset=0", paths.get(paths.size()-1)); }
    }
}
