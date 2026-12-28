package com.iritech.irissample;

import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.shadows.ShadowDialog;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

/** Headless own-data UI contract; intercepted HTTP and synthetic data only, no device or live server. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29)
public class StudentSelfRobolectricTest {
    private static final String ME = "/api/v1/student/me";
    /** Nothing listens here, so the best-effort logout request can never reach a real server. */
    private static final String SERVER = "http://127.0.0.1:1/", OTHER_SERVER = "http://127.0.0.1:2/";
    private static final String OLD = "synthetic-old", NEW = "synthetic-new";
    private static final String SUMMARY = "{\"student_id\":\"S1\",\"items\":["
            + "{\"subject_id\":\"C1\",\"total_sessions\":47,\"present_count\":3,\"absent_count\":44},"
            + "{\"subject_id\":\"C2\",\"total_sessions\":39,\"present_count\":0,\"absent_count\":39}]}";
    private static final String DETAILS = "\"class_name\":\"CNTT-K18A\",\"login_email\":\"student@example.invalid\","
            + "\"email\":\"contact@example.invalid\",\"phone\":\"0000000000\"";
    private static final int OFFLINE = -1;

    /** Monday, one hour before the synthetic Monday class C1. */
    private static final long MONDAY_7H = vietnamTime("2026-12-07 07:00");

    private static StudentSelfApi api;
    private static volatile long now;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private AndroidSyncPrefs prefs;
    private OkHttpClient client;
    private int nightMode;
    /** "METHOD path?query" of every request, in order. */
    private final List<String> requests = new ArrayList<>();
    private volatile int status = 200, summaryStatus = 200, historyStatus = 200, passwordStatus = 200;
    private volatile String profileStudent = "S1", summary = SUMMARY, writeBody;
    /** Appended to the two synthetic courses and the two synthetic check-ins; each item starts with a comma. */
    private volatile String moreCourses = "", moreHistory = "", secondPage = "";
    /** Class name and contact values of the synthetic profile. */
    private volatile String details = DETAILS;
    private volatile boolean empty;
    /** While set, the server has received a write but does not answer it. */
    private volatile CountDownLatch heldWrite;

    public static class TestActivity extends StudentSelfActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_StudentDetail); // same theme as the manifest entry of the real screen
            super.onCreate(state);
        }
        @Override protected StudentSelfApi createApi(StudentSession session) { return api; }
        @Override protected long now() { return now; }
    }

    @Before public void setup() {
        nightMode = AppCompatDelegate.getDefaultNightMode();
        now = MONDAY_7H;
        StudentSession.clear();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        RuntimeEnvironment.getApplication().getSharedPreferences("attendance_sync_preferences",0)
                .edit().clear().commit();
        AccessPolicy.clearSession(RuntimeEnvironment.getApplication());
        prefs = new AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true); prefs.setServerUrl(SERVER);
        StudentIdentity identity = new StudentIdentity();
        identity.accountId="A1"; identity.studentId="S1"; identity.email="student@example.invalid";
        identity.fullName="Nguyễn Minh An"; identity.role="STUDENT";
        StudentSession.login(RuntimeEnvironment.getApplication(), identity, "test-access", "test-refresh", () -> true);
        client = new OkHttpClient.Builder().addInterceptor(chain -> respond(chain.request())).build();
        api = new Retrofit.Builder().baseUrl(SERVER).client(client)
                .callbackExecutor(command -> new android.os.Handler(Looper.getMainLooper()).post(command))
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }

    private Response respond(Request request) throws IOException {
        if (request.body() != null) {
            okio.Buffer buffer = new okio.Buffer(); request.body().writeTo(buffer); writeBody = buffer.readUtf8();
        }
        String path = request.url().encodedPath(), query = request.url().encodedQuery();
        synchronized (requests) { requests.add(request.method() + " " + path + (query == null ? "" : "?" + query)); }
        String offset = request.url().queryParameter("offset"), body;
        int code = status;
        if (path.equals(ME + "/courses")) {
            body = "{\"items\":" + (empty ? "[]" : "["
                    + "{\"subject_id\":\"C1\",\"subject_name\":\"Lập trình thiết bị di động nâng cao\",\"time_slot\":\"Thứ 2 - 08:00 đến 10:00\","
                    + "\"semester_start_date\":\"01/09/2026\",\"semester_end_date\":\"31/12/2026\",\"instructor_name\":\"Trần Thị Bích Ngọc\"},"
                    + "{\"subject_id\":\"C2\",\"subject_name\":\"Cơ sở dữ liệu\",\"time_slot\":\"Thứ 5 - 13:30 đến 15:30\","
                    + "\"semester_start_date\":\"2026-09-07\",\"semester_end_date\":\"2027-01-15\",\"instructor_name\":\"Lê Văn Bình\"}" + moreCourses + "]")
                    + ",\"limit\":2,\"has_more\":" + (!empty && !"2".equals(offset)) + "}";
            if ("2".equals(offset) && !secondPage.isEmpty())
                body = "{\"items\":[" + secondPage + "],\"limit\":2,\"has_more\":false}";
        } else if (path.equals(ME + "/history")) {
            body = "{\"items\":" + (empty ? "[]" : "["
                    + "{\"subject_id\":\"C1\",\"subject_name\":\"Lập trình thiết bị di động nâng cao\",\"checkin_date\":\"03/12/2026\",\"checkin_time\":\"08:01\"},"
                    + "{\"subject_id\":\"NO-NAME-9\",\"checkin_date\":\"2026-12-02\",\"checkin_time\":\"13:35\"}" + moreHistory + "]")
                    + ",\"limit\":50,\"has_more\":" + (!empty && !"50".equals(offset)) + "}";
            if (status == 200) code = historyStatus;
        } else if (path.equals(ME + "/attendance-summary")) {
            body = summary; if (status == 200) code = summaryStatus;
        } else if (path.equals(ME + "/change-password")) {
            body = "{}"; code = passwordStatus;
        } else if (path.equals(ME)) {
            body = "{\"student\":{\"student_id\":\"" + profileStudent + "\",\"full_name\":\"Nguyễn Minh An\"," + details + "}}";
        } else {
            body = "{}"; code = 404;
        }
        CountDownLatch held = heldWrite;
        if (held != null && !request.method().equals("GET")) try {
            if (!held.await(10, TimeUnit.SECONDS)) throw new IOException("Held write was never released");
        } catch (InterruptedException interrupted) { throw new IOException(interrupted); }
        if (code == OFFLINE) throw new IOException("Synthetic transport failure");
        return new Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(code).message("fixture")
                .body(ResponseBody.create(MediaType.parse("application/json; charset=utf-8"), body)).build();
    }

    @After public void cleanup() {
        releaseWrite();
        if (controller != null) controller.pause().stop().destroy();
        StudentSession.clear(); client.dispatcher().cancelAll(); api=null;
        AppCompatDelegate.setDefaultNightMode(nightMode);
        AccessPolicy.clearSession(RuntimeEnvironment.getApplication());
        DatabaseHelper.resetInstance(); RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        // Every test: only principal-derived paths, never a student id, never the removed sessions call.
        for (String request : sent("")) {
            String path = request.substring(request.indexOf(' ') + 1);
            assertTrue(request, path.equals(ME) || path.startsWith(ME + "/"));
            assertFalse(request, path.contains("student_id") || path.contains("/sessions"));
        }
    }

    // ---- helpers ----

    private void launch() throws Exception {
        controller=Robolectric.buildActivity(TestActivity.class).setup(); activity=controller.get(); await();
    }
    private void launchCourses() throws Exception { launch(); page(R.id.studentNavCourses); }
    private static long vietnamTime(String text) {
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ROOT);
        format.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        try { return format.parse(text).getTime(); }
        catch (java.text.ParseException impossible) { throw new AssertionError(impossible); }
    }
    private void recreate() throws Exception { controller.recreate(); activity=controller.get(); await(); }

    /** Done when no request is in flight, its callback has run and the main request is no longer loading. */
    private void await() throws Exception {
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (activity.isFinishing()) return;
            if (quiet()) {
                // The callback is posted before the call leaves the dispatcher, so one more idle delivers it.
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                if (activity.isFinishing()) return;
                if (quiet() && activity.findViewById(R.id.studentSelfLoading).getVisibility()==View.GONE) return;
            }
            Thread.sleep(10);
        } while(System.nanoTime()<deadline);
        fail("Own-data response did not finish");
    }
    /** Presses a save button and stops once the server has the request but has not answered. */
    private void startHeldWrite(View save) throws Exception {
        heldWrite = new CountDownLatch(1);
        int before = patches() + posts();
        save.performClick();
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
        while (patches() + posts() == before) {
            assertTrue("Write was not sent", System.nanoTime() < deadline);
            Thread.sleep(10);
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void releaseWrite() {
        CountDownLatch held = heldWrite; heldWrite = null;
        if (held != null) held.countDown();
    }
    private void fillPasswords() {
        fill(R.id.studentPasswordOld, OLD); fill(R.id.studentPasswordNew, NEW); fill(R.id.studentPasswordConfirm, NEW);
    }
    @SuppressWarnings("deprecation")
    private void assertBackIgnored(int fieldOfOpenForm) {
        activity.onBackPressed(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(activity.isFinishing()); assertNotNull("Form was closed", activity.findViewById(fieldOfOpenForm));
        assertMessage(R.string.student_self_contact_saving);
    }
    private boolean quiet() {
        return client.dispatcher().runningCallsCount() == 0 && client.dispatcher().queuedCallsCount() == 0;
    }
    private void page(int nav) throws Exception { open(nav); assertTab(nav); }
    private void open(int view) throws Exception { activity.findViewById(view).performClick(); await(); }
    private void openHistory() throws Exception {
        page(R.id.studentNavMe); open(R.id.studentMeHistory); assertSubScreen(R.string.row_history, R.id.studentNavMe);
    }
    private void assertTitle(int title) {
        assertEquals(activity.getString(title), String.valueOf(((Toolbar) activity.findViewById(R.id.studentSelfToolbar)).getTitle()));
    }
    private void assertTab(int nav) {
        assertSelected(nav); assertTitle(R.string.modern_brand);
        assertEquals(View.VISIBLE, activity.findViewById(R.id.studentSelfNav).getVisibility());
        assertNull("Tabs have no back arrow", ((Toolbar) activity.findViewById(R.id.studentSelfToolbar)).getNavigationIcon());
    }
    private void assertSubScreen(int title, int nav) {
        assertSelected(nav); assertTitle(title);
        assertEquals(View.GONE, activity.findViewById(R.id.studentSelfNav).getVisibility());
        assertNotNull("Sub-screens have a back arrow", ((Toolbar) activity.findViewById(R.id.studentSelfToolbar)).getNavigationIcon());
    }
    private void assertSelected(int nav) {
        for (int id : new int[]{R.id.studentNavHome, R.id.studentNavCourses, R.id.studentNavMe})
            assertEquals(activity.getResources().getResourceEntryName(id), id == nav, activity.findViewById(id).isSelected());
    }
    private static void collect(View view, List<TextView> out) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) out.add((TextView) view);
        if (view instanceof ViewGroup)
            for (int i=0;i<((ViewGroup)view).getChildCount();i++) collect(((ViewGroup)view).getChildAt(i), out);
    }
    private List<TextView> texts() {
        List<TextView> result = new ArrayList<>(); collect(activity.findViewById(R.id.studentSelfContent), result);
        return result;
    }
    private String text() {
        StringBuilder result=new StringBuilder();
        for (TextView view : texts()) result.append(view.getText()).append('\n');
        return result.toString();
    }
    private void assertShows(String expected) { assertTrue(expected + " not in:\n" + text(), text().contains(expected)); }
    private void assertHides(String unexpected) { assertFalse(unexpected + " in:\n" + text(), text().contains(unexpected)); }
    private void assertShows(int label) { assertShows(activity.getString(label)); }
    private TextView action(int label) {
        for (TextView view : texts())
            if (view.hasOnClickListeners() && view.getText().toString().equals(activity.getString(label))) return view;
        return null;
    }
    private void click(int label) throws Exception {
        TextView view = action(label);
        assertNotNull("Missing action " + activity.getString(label) + " in:\n" + text(), view);
        view.performClick(); await();
    }
    @SuppressWarnings("deprecation")
    private void back() throws Exception { activity.onBackPressed(); await(); }
    private void assertMessage(int label) {
        assertEquals(activity.getString(label),
                ((TextView)activity.findViewById(R.id.studentSelfMessage)).getText().toString());
    }
    private void assertLogin() {
        assertTrue(activity.isFinishing()); assertNull(StudentSession.current(activity));
        Intent next=Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull("Login was not opened", next);
        assertEquals(LoginActivity.class.getName(),next.getComponent().getClassName());
    }
    private List<String> sent(String prefix) {
        List<String> result = new ArrayList<>();
        synchronized (requests) { for (String request : requests) if (request.startsWith(prefix)) result.add(request); }
        return result;
    }
    private int patches() { return sent("PATCH ").size(); }
    private int posts() { return sent("POST ").size(); }
    private void assertLast(String list, int offset) {
        List<String> all = sent("GET " + ME + "/" + list);
        assertFalse(list + " was never requested", all.isEmpty());
        assertEquals("GET " + ME + "/" + list + "?offset=" + offset, all.get(all.size()-1));
    }
    private void assertCatalogFetched() {
        List<String> calls = sent("GET " + ME + "/courses");
        assertEquals("GET " + ME + "/courses?offset=0", calls.get(calls.size() - 2));
        assertLast("courses", 2);
        assertNull(action(R.string.student_self_previous));
    }

    @Test public void laterPageIsIncludedInScheduleAndSearch() throws Exception {
        secondPage = course("C3", "Tiếng Anh", "Thứ 2 - 06:00 đến 07:30").substring(1);
        now = vietnamTime("2026-12-07 06:30");
        launch();
        assertEquals("Tiếng Anh", homeText(R.id.homeClass));
        assertEquals("3", homeText(R.id.studentHomeCourses));
        page(R.id.studentNavCourses);
        assertCourses("C1", "C2");
        fill(R.id.studentCourseSearch, "tiếng");
        assertCourses("C3");
    }

    private String field(int id) { return ((EditText)activity.findViewById(id)).getText().toString(); }
    private void fill(int id, String value) { ((EditText)activity.findViewById(id)).setText(value); }

    private void edit(String email, String phone) throws Exception {
        openProfile(); click(R.string.student_self_edit_contact);
        assertSubScreen(R.string.student_self_edit_contact, R.id.studentNavMe);
        fill(R.id.studentContactEmail, email); fill(R.id.studentContactPhone, phone);
    }
    private void openProfile() throws Exception { page(R.id.studentNavMe); open(R.id.studentMeProfile); }
    private void openPassword() throws Exception {
        page(R.id.studentNavMe); open(R.id.studentMePassword);
        assertSubScreen(R.string.student_self_change_password, R.id.studentNavMe);
        assertNotNull(activity.findViewById(R.id.studentPasswordOld));
    }
    private void submitPassword(String old, String next, String confirm) throws Exception {
        fill(R.id.studentPasswordOld, old); fill(R.id.studentPasswordNew, next); fill(R.id.studentPasswordConfirm, confirm);
        activity.findViewById(R.id.studentPasswordSave).performClick(); await();
    }
    private void assertPasswordFieldsEmpty() {
        assertEquals("", field(R.id.studentPasswordOld)); assertEquals("", field(R.id.studentPasswordNew));
        assertEquals("", field(R.id.studentPasswordConfirm));
    }
    private void assertMePage() {
        assertNull(activity.findViewById(R.id.studentContactEmail)); assertNull(activity.findViewById(R.id.studentPasswordOld));
        assertTab(R.id.studentNavMe);
        assertEquals("Nguyễn Minh An\n" + activity.getString(R.string.student_me_role, "S1"), homeText(R.id.studentMePerson));
        assertEquals("NA", ring(R.id.personRing));
        for (int row : new int[]{R.id.studentMeProfile, R.id.studentMePassword, R.id.studentMeHistory, R.id.studentSelfLogout})
            assertTrue(activity.findViewById(row).isClickable());
    }
    private void assertProfile() {
        assertNull(activity.findViewById(R.id.studentContactEmail)); assertSubScreen(R.string.row_openprofile, R.id.studentNavMe);
        assertShows("Nguyễn Minh An"); assertNotNull(action(R.string.student_self_edit_contact));
    }

    /** What the ring says; "" when it has no number. */
    private String ring(int id) { return ring(activity.findViewById(id)); }
    private static String ring(View ring) {
        CharSequence spoken = ring.getContentDescription(); String text = spoken == null ? "" : spoken.toString();
        assertEquals("Only a ring with a number is read aloud", text.isEmpty() ? View.IMPORTANT_FOR_ACCESSIBILITY_NO
                : View.IMPORTANT_FOR_ACCESSIBILITY_YES, ring.getImportantForAccessibility());
        return text;
    }

    // ---- pages ----

    @Test public void listPagesShowOwnDataAndPagingUsesOffsets() throws Exception {
        launch(); assertTab(R.id.studentNavHome); page(R.id.studentNavCourses);
        assertShows("C1"); assertShows("Lập trình thiết bị di động nâng cao");
        assertShows("Thứ 2 - 08:00 đến 10:00"); assertShows("Trần Thị Bích Ngọc");
        assertNull(action(R.string.student_self_previous));
        click(R.string.student_self_next); assertLast("courses", 2); assertNull(action(R.string.student_self_next));
        click(R.string.student_self_previous); assertCatalogFetched();

        openHistory(); assertLast("history", 0);
        assertShows("Lập trình thiết bị di động nâng cao"); assertShows("03/12/2026 • 08:01");
        assertShows("NO-NAME-9"); // no subject_name: the code is shown instead

        int before = sent("").size(); page(R.id.studentNavMe); assertMePage();
        assertEquals("The account tab needs no network", before, sent("").size());
        assertShows(activity.getString(R.string.student_me_version, BuildConfig.VERSION_NAME));
        open(R.id.studentMeProfile); assertProfile(); assertShows("S1"); assertShows("CNTT-K18A"); assertShows("student@example.invalid");
        assertShows("contact@example.invalid"); assertShows("0000000000");
        assertEquals(0, patches() + posts());
    }
    @Test public void isoDatesAreShownDayFirst() throws Exception {
        launchCourses(); assertShows("01/09/2026"); assertShows("31/12/2026"); // already day first: unchanged
        assertShows("07/09/2026"); assertShows("15/01/2027"); assertHides("2026-09-07"); assertHides("2027-01-15");
        openHistory(); assertShows("02/12/2026"); assertHides("2026-12-02");
    }
    @Test public void legacySummaryWithoutRateKeepsPresentCountOnly() throws Exception {
        launchCourses();
        assertShows(activity.getString(R.string.student_self_present_count, 3));
        assertShows(activity.getString(R.string.student_self_present_count, 0));
        for (String hidden : new String[]{"44", "47", "39"}) assertHides(hidden);
    }
    @Test public void serverSummaryUsesServerRateWithoutAssumingTotalSessionsIncludesCurrentClass() throws Exception {
        summary = "{\"student_id\":\"S1\",\"items\":["
                + "{\"subject_id\":\"C1\",\"total_sessions\":2,\"present_count\":2,\"absent_count\":1,\"attendance_rate\":0.6667},"
                + "{\"subject_id\":\"C2\",\"total_sessions\":0,\"present_count\":0,\"absent_count\":0,\"attendance_rate\":null}]}";
        launchCourses();
        assertShows("Vắng 1 buổi");
        assertShows("66,7%");
        assertHides("0,0%");
    }
    @Test public void allExcusedSessionsShowNoFalseZeroAttendanceRate() throws Exception {
        summary = "{\"student_id\":\"S1\",\"items\":["
                + "{\"subject_id\":\"C1\",\"total_sessions\":2,\"present_count\":0,\"absent_count\":0,"
                + "\"excused_count\":2,\"absence_rate\":0,\"attendance_rate\":null}]}";
        launchCourses();
        assertShows("Có phép 2 buổi");
        assertShows("Vắng không phép 0,0%");
        assertHides("Có mặt 0,0%");
    }
    @Test public void missingProfileValuesSayNotUpdated() throws Exception {
        details = "\"class_name\":null,\"login_email\":\"student@example.invalid\",\"email\":null,\"phone\":\"  \"";
        launch(); openProfile(); assertProfile();
        String missing = activity.getString(R.string.student_self_missing); int count = 0;
        for (TextView view : texts()) if (missing.contentEquals(view.getText())) count++;
        assertEquals("Contact email and phone in:\n" + text(), 2, count);
        assertHides(activity.getString(R.string.student_self_class, "")); // no class: the line is left out
    }
    @Test public void studentWithoutNameIsGreetedByRole() throws Exception {
        // Sign-in refuses a blank name, so this fallback can only be reached by clearing the field directly.
        java.lang.reflect.Field name = StudentSession.class.getDeclaredField("fullName"); name.setAccessible(true);
        name.set(StudentSession.current(RuntimeEnvironment.getApplication()), "  "); launch();
        assertEquals("Xin chào, Sinh viên", homeText(R.id.studentHomeGreeting));
        page(R.id.studentNavMe); assertEquals("Sinh viên", homeText(R.id.personName)); assertEquals("SV", ring(R.id.personRing));
    }
    @Test public void unusableSummaryLeavesCoursesWithoutPresentCount() throws Exception {
        String presentLabel = RuntimeEnvironment.getApplication().getString(R.string.student_self_present_count, 0).split("0")[0];
        String nullCounts = "{\"student_id\":\"S1\",\"items\":[{\"subject_id\":\"C1\",\"total_sessions\":null,"
                + "\"present_count\":null,\"absent_count\":null}]}";
        Object[][] cases = {{401, SUMMARY}, {404, SUMMARY}, {500, SUMMARY}, {OFFLINE, SUMMARY}, {200, nullCounts},
                {200, SUMMARY.replace("\"S1\"", "\"OTHER\"")}};
        for (int i = 0; i < cases.length; i++) {
            summaryStatus = (Integer) cases[i][0]; summary = (String) cases[i][1];
            if (i == 0) launchCourses(); else { page(R.id.studentNavMe); page(R.id.studentNavCourses); }
            assertShows("Lập trình thiết bị di động nâng cao"); assertShows("Cơ sở dữ liệu");
            assertHides(presentLabel); assertEquals("–", ring(R.id.studentCourseRing)); assertHides(activity.getString(R.string.student_self_error));
            assertFalse(activity.isFinishing()); assertNotNull(StudentSession.current(activity));
        }
        assertFalse(sent("GET " + ME + "/attendance-summary").isEmpty());
    }
    @Test public void mismatchedProfileCannotRenderAnotherStudent() throws Exception {
        profileStudent="OTHER"; launch(); openProfile();
        assertHides("Nguyễn Minh An"); assertShows(R.string.student_self_error);
    }
    @Test public void errorsCanRetryAndEmptyPagesAreExplicit() throws Exception {
        status=503; launch(); assertShows(R.string.student_self_error);
        status=OFFLINE; click(R.string.student_self_retry); assertShows(R.string.student_self_error);
        status=200; click(R.string.student_self_retry); assertShows("Cơ sở dữ liệu");
        assertHides(activity.getString(R.string.student_self_error));
        empty=true;
        openHistory(); assertShows(R.string.self_empty_history);
        page(R.id.studentNavCourses); assertShows(R.string.student_self_empty);
    }
    @Test public void pageOffsetsAreIndependentAndSurviveSwitchRecreationAndRetry() throws Exception {
        launchCourses(); click(R.string.student_self_next);
        openHistory(); click(R.string.student_self_next); assertLast("history", 50);
        recreate(); assertSubScreen(R.string.row_history, R.id.studentNavMe); assertLast("history", 50); assertShows("03/12/2026");
        click(R.string.student_self_previous); assertLast("history", 0); click(R.string.student_self_next);
        openHistory(); assertLast("history", 0); // opened again: starts from the newest

        status=503; page(R.id.studentNavCourses); status=200; click(R.string.student_self_retry); assertLast("courses", 2);
        recreate(); assertTab(R.id.studentNavCourses); assertLast("courses", 2);
        click(R.string.student_self_previous); assertCatalogFetched();
        page(R.id.studentNavMe); recreate(); assertMePage();
        open(R.id.studentMeProfile); recreate(); assertProfile();
    }
    @Test public void backClimbsFromFormsToTabToHomeThenCloses() throws Exception {
        launch(); edit("draft@example.invalid", "111"); back(); assertProfile();
        assertHides("draft@example.invalid"); back(); assertMePage();
        openPassword(); back(); assertMePage();
        openHistory(); back(); assertMePage();
        back(); assertFalse(activity.isFinishing()); assertTab(R.id.studentNavHome);
        open(R.id.studentHomePresentCard); assertSubScreen(R.string.row_history, R.id.studentNavHome);
        back(); assertTab(R.id.studentNavHome);
        page(R.id.studentNavCourses); back(); assertTab(R.id.studentNavHome);
        back(); assertTrue(activity.isFinishing()); assertEquals(0, patches() + posts());
        assertNotNull("Back is not a sign-out", StudentSession.current(activity));
    }
    @Test public void abandonedDraftIsNotShownAgainAfterRecreation() throws Exception {
        launch(); edit("draft@example.invalid", "111"); recreate(); back(); assertProfile();
        click(R.string.student_self_edit_contact); assertEquals("contact@example.invalid", field(R.id.studentContactEmail));
    }
    @Test public void darkSwitchChangesTheSharedAppSetting() throws Exception {
        launch(); page(R.id.studentNavMe);
        SwitchCompat dark = activity.findViewById(R.id.studentMeDark); assertFalse(dark.isChecked());
        dark.performClick();
        assertTrue(IrisApplication.isDarkModeEnabled(RuntimeEnvironment.getApplication()));
        assertEquals(AppCompatDelegate.MODE_NIGHT_YES, AppCompatDelegate.getDefaultNightMode());
    }
    @Test public void darkSwitchShowsTheSavedSetting() throws Exception {
        IrisApplication.setDarkModeEnabled(RuntimeEnvironment.getApplication(), true);
        launch(); page(R.id.studentNavMe); assertTrue(((SwitchCompat) activity.findViewById(R.id.studentMeDark)).isChecked());
        assertEquals(Configuration.UI_MODE_NIGHT_YES,
                activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
    }

    // ---- course filters and per-course history ----

    private void filterSamples() {
        moreCourses = course("C3", "Tiếng Anh chuyên ngành", "Thứ 2 - 13:00 đến 15:00")
                + course("C5", "Môn kỳ trước", "Thứ 2 - 09:00 đến 11:00")
                        .replace("01/09/2026", "01/02/2026").replace("31/12/2026", "30/06/2026");
    }
    private void assertChips(int selected, int all, int term, int today) {
        FilterChips chips = activity.findViewById(R.id.studentCourseChips);
        String[] labels = {activity.getString(R.string.student_course_all, all),
                activity.getString(R.string.student_course_term, term), activity.getString(R.string.student_course_today, today)};
        for (int i = 0; i < labels.length; i++) {
            assertEquals(labels[i], chips.chipAt(i).getText().toString());
            assertEquals(labels[i], i == selected, chips.chipAt(i).isSelected());
        }
    }
    private void pick(int chip) { ((FilterChips) activity.findViewById(R.id.studentCourseChips)).chipAt(chip).performClick(); }
    private void assertCourses(String... codes) {
        String list = homeText(R.id.studentCourseList);
        for (String code : new String[]{"C1", "C2", "C3", "C5"})
            assertEquals(code + " in:\n" + list, java.util.Arrays.asList(codes).contains(code),
                    java.util.Arrays.asList(list.split("\n")).contains(code));
    }
    @Test public void searchAndChipsFilterLoadedCoursesTogether() throws Exception {
        filterSamples(); launchCourses(); int before = sent("").size();
        assertChips(0, 4, 3, 2); assertCourses("C1", "C2", "C3", "C5");
        pick(1); assertChips(1, 4, 3, 2); assertCourses("C1", "C2", "C3");
        pick(2); assertChips(2, 4, 3, 2); assertCourses("C1", "C3");
        fill(R.id.studentCourseSearch, " TIẾNG "); assertChips(2, 1, 1, 1); assertCourses("C3");
        fill(R.id.studentCourseSearch, "c2"); assertChips(2, 1, 1, 0); assertCourses();
        assertEquals(activity.getString(R.string.student_course_none), homeText(R.id.studentCourseList));
        pick(0); assertCourses("C2");
        fill(R.id.studentCourseSearch, ""); assertChips(0, 4, 3, 2); assertCourses("C1", "C2", "C3", "C5");
        assertEquals("Filtering must not call the server", before, sent("").size());
    }
    @Test public void searchAndChipSurviveRecreation() throws Exception {
        filterSamples(); launchCourses(); pick(2); fill(R.id.studentCourseSearch, "tiếng"); recreate();
        assertTab(R.id.studentNavCourses); assertEquals("tiếng", field(R.id.studentCourseSearch));
        assertChips(2, 1, 1, 1); assertCourses("C3");
    }
    @Test public void courseIsMarkedFromFifteenMinutesBeforeUntilItEnds() throws Exception {
        String marked = RuntimeEnvironment.getApplication().getString(R.string.student_course_now, "Thứ 2 - 08:00 đến 10:00");
        String[] times = {"07:44", "07:45", "09:59", "10:00"}; boolean[] expected = {false, true, true, false};
        launch();
        for (int i = 0; i < times.length; i++) {
            now = vietnamTime("2026-12-07 " + times[i]); page(R.id.studentNavCourses);
            assertEquals(times[i], expected[i], homeText(R.id.studentCourseList).contains(marked));
        }
        assertChips(0, 2, 2, 1); // a class that has ended still counts as today
    }
    @Test public void courseRingsCountSessionsAndOnlyTheCurrentTimeIsBold() throws Exception {
        now = vietnamTime("2026-12-07 08:00"); launchCourses();
        ViewGroup list = activity.findViewById(R.id.studentCourseList); assertEquals(2, list.getChildCount());
        View current = list.getChildAt(0), other = list.getChildAt(1);
        assertEquals("3 buổi", ring(current.findViewById(R.id.studentCourseRing)));
        assertEquals("0 buổi", ring(other.findViewById(R.id.studentCourseRing)));
        for (View card : new View[]{current, other}) {
            assertEquals(R.drawable.iris_head, Shadows.shadowOf(
                    card.findViewById(R.id.studentCourseHead).getBackground()).getCreatedFromResId());
            assertEquals(View.GONE, card.findViewById(R.id.studentCourseDivider).getVisibility());
            TextView time = card.findViewById(R.id.studentCourseTime);
            // Legacy Robolectric shadows getStyle(), while SDK 29 isBold() reads mStyle directly.
            android.graphics.Typeface face = time.getTypeface();
            boolean bold = face != null && (face.getStyle() & android.graphics.Typeface.BOLD) != 0;
            assertEquals(card == current, bold || time.getPaint().isFakeBoldText());
            String subject = card.<TextView>findViewById(R.id.studentCourseId).getText().toString();
            int ink = activity.getColor(CourseTone.forSubject(subject).ink);
            for (int id : new int[]{R.id.studentCourseName, R.id.studentCourseTime, R.id.studentCourseTeacher,
                    R.id.studentCourseDates, R.id.studentCoursePresent})
                assertEquals(ink, card.<TextView>findViewById(id).getCurrentTextColor());
        }
    }
    @Test public void courseHistoryIsFilteredKeepsSubjectAndGoesBackToCourses() throws Exception {
        String history = "GET " + ME + "/history?offset=", name = "Lập trình thiết bị di động nâng cao";
        launchCourses(); open(R.id.studentCourseHistory); // the first card is C1
        assertSubScreen(R.string.row_history, R.id.studentNavCourses);
        assertEquals("Heading", name, texts().get(0).getText().toString());
        assertEquals(history + "0&subject_id=C1", lastHistory());
        // The course name is the heading, so each row is titled by its date.
        assertRow(1, "03/12/2026", "08:01"); assertRow(2, "02/12/2026", "13:35");
        click(R.string.student_self_next); assertEquals(history + "50&subject_id=C1", lastHistory());
        recreate(); assertEquals(history + "50&subject_id=C1", lastHistory());
        assertEquals("Heading", name, texts().get(0).getText().toString());
        back(); assertTab(R.id.studentNavCourses); assertCatalogFetched();
        openHistory(); assertEquals("All courses again", history + "0", lastHistory());
        assertRow(0, name, "03/12/2026 • 08:01"); assertRow(1, "NO-NAME-9", "02/12/2026 • 13:35");
    }
    private void assertRow(int child, String title, String hint) {
        View row = ((ViewGroup) activity.findViewById(R.id.studentSelfContent)).getChildAt(child);
        assertEquals(title, ((TextView) row.findViewById(R.id.studentRowTitle)).getText().toString());
        assertEquals(hint, ((TextView) row.findViewById(R.id.studentRowHint)).getText().toString());
    }
    private String lastHistory() { List<String> all = sent("GET " + ME + "/history"); return all.get(all.size() - 1); }

    // ---- home ----

    private static String course(String id, String name, String slot) {
        return ",{\"subject_id\":\"" + id + "\",\"subject_name\":\"" + name + "\",\"time_slot\":"
                + (slot == null ? "null" : "\"" + slot + "\"")
                + ",\"semester_start_date\":\"01/09/2026\",\"semester_end_date\":\"31/12/2026\",\"instructor_name\":\"Phạm Thu Hà\"}";
    }
    private static String checkin(String name) {
        return ",{\"subject_id\":\"H\",\"subject_name\":\"" + name + "\",\"checkin_date\":\"01/12/2026\",\"checkin_time\":\"07:32\"}";
    }
    private String homeText(int id) {
        List<TextView> shown = new ArrayList<>(); collect(activity.findViewById(id), shown);
        StringBuilder result = new StringBuilder();
        for (TextView view : shown) result.append(result.length() == 0 ? "" : "\n").append(view.getText());
        return result.toString();
    }
    private void assertBanner(int phase, String name, String time) {
        assertEquals(activity.getString(phase), homeText(R.id.homePhase));
        assertEquals(name, homeText(R.id.homeClass)); assertEquals(time, homeText(R.id.homeTime));
        assertEquals(phase == R.string.home_now ? "Quét mã điểm danh" : activity.getString(R.string.student_home_action),
                homeText(R.id.homeAction));
    }

    @Test public void qrHomeEntryRemainsAvailableAndSuccessfulScanRefreshesSummaryAndHistory() throws Exception {
        launch();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.studentHomeScan).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.studentHomeOpenCourses).getVisibility());
        open(R.id.studentHomeScan);
        org.robolectric.shadows.ShadowActivity.IntentForResult outside =
                Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(outside);
        assertEquals(QrScanActivity.class.getName(), outside.intent.getComponent().getClassName());
        controller.pause();
        controller.resume();
        await();
        now = vietnamTime("2026-12-07 09:00");
        page(R.id.studentNavHome);
        assertEquals("Quét mã điểm danh", homeText(R.id.homeAction));
        assertEquals(View.GONE, activity.findViewById(R.id.studentHomeScan).getVisibility());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.studentHomeOpenCourses).getVisibility());
        int qrLabels = 0;
        for (TextView view : texts()) if ("Quét mã điểm danh".contentEquals(view.getText())) qrLabels++;
        assertEquals(1, qrLabels);
        int summaries = sent("GET " + ME + "/attendance-summary").size();
        int histories = sent("GET " + ME + "/history").size();
        open(R.id.studentHomeBanner);
        open(R.id.studentHomeBanner);
        org.robolectric.shadows.ShadowActivity.IntentForResult launch =
                Shadows.shadowOf(activity).getNextStartedActivityForResult();
        assertNotNull(launch);
        assertEquals(QrScanActivity.class.getName(), launch.intent.getComponent().getClassName());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
        controller.pause();
        activity.onActivityResult(launch.requestCode, android.app.Activity.RESULT_OK, null);
        controller.resume();
        await();
        assertTrue(sent("GET " + ME + "/attendance-summary").size() > summaries);
        assertTrue(sent("GET " + ME + "/history").size() > histories);
        open(R.id.studentHomeOpenCourses);
        assertTab(R.id.studentNavCourses);
    }

    @Test public void homeBannerFollowsTheClockAndListStartsAfterIt() throws Exception {
        String mobile = "Lập trình thiết bị di động nâng cao", database = "Cơ sở dữ liệu";
        launch(); assertTab(R.id.studentNavHome);
        assertEquals("Xin chào, Nguyễn Minh An", homeText(R.id.studentHomeGreeting)); assertEquals("08:00 Hôm nay", ring(R.id.homeRing));
        assertBanner(R.string.home_next, mobile, "Hôm nay, 08:00 – 10:00 • còn 1 giờ\nTrần Thị Bích Ngọc");
        String week = homeText(R.id.studentHomeWeek);
        assertFalse("First class is repeated in the list:\n" + week, week.contains(mobile));
        assertEquals(database + "\nThứ 5, 10/12 • 13:30 – 15:30", week);

        now = vietnamTime("2026-12-07 08:00"); page(R.id.studentNavHome);
        assertBanner(R.string.home_now, mobile, "Hôm nay, 08:00 – 10:00 • tan lớp sau 2 giờ\nTrần Thị Bích Ngọc");
        assertEquals("120 phút nữa tan", ring(R.id.homeRing));
        now = vietnamTime("2026-12-07 09:59"); page(R.id.studentNavHome); assertEquals("1 phút nữa tan", ring(R.id.homeRing));

        now = vietnamTime("2026-12-07 10:00"); page(R.id.studentNavHome); // just ended
        assertBanner(R.string.home_next, database, "Thứ 5, 10/12, 13:30 – 15:30 • còn 3 ngày\nLê Văn Bình");
        assertEquals("13:30 Thứ 5, 10/12", ring(R.id.homeRing));
        assertEquals("", homeText(R.id.studentHomeWeek)); assertEquals("", homeText(R.id.studentHomeWeekTitle));

        now = vietnamTime("2026-12-09 23:00"); page(R.id.studentNavHome);
        assertBanner(R.string.home_next, database, "Ngày mai, 13:30 – 15:30 • còn 14 giờ 30 phút\nLê Văn Bình");
    }
    @Test public void homeIsReloadedAfterTheAppWasInTheBackground() throws Exception {
        launch(); controller.pause().stop(); now = vietnamTime("2026-12-07 08:00"); controller.start().resume(); await();
        assertEquals(activity.getString(R.string.home_now), homeText(R.id.homePhase));
    }
    @Test public void homeWithoutClassInSevenDaysSaysSo() throws Exception {
        now = vietnamTime("2027-03-01 07:00"); launch(); assertNoClass();
        assertEquals("2", homeText(R.id.studentHomeCourses));
        empty = true; page(R.id.studentNavHome); assertNoClass(); assertEquals("0", homeText(R.id.studentHomeCourses));
    }
    private void assertNoClass() {
        assertEquals(activity.getString(R.string.student_home_empty), homeText(R.id.homeClass));
        assertEquals("", homeText(R.id.homePhase)); assertEquals("", homeText(R.id.homeTime));
        assertEquals("", homeText(R.id.studentHomeWeekTitle)); assertEquals("", ring(R.id.homeRing));
    }
    @Test public void malformedTimeSlotsAreLeftOutOfTheSchedule() throws Exception {
        moreCourses = course("B1", "Lịch sai một", "Thứ 2, 08:00 - 10:00") + course("B2", "Lịch sai hai", "Thứ 9 - 08:00 đến 10:00")
                + course("B3", "Lịch sai ba", null);
        launch(); assertHides("Lịch sai"); assertEquals("5", homeText(R.id.studentHomeCourses));
        assertEquals("Lập trình thiết bị di động nâng cao", homeText(R.id.homeClass));
        assertTrue(homeText(R.id.studentHomeWeek).contains("Cơ sở dữ liệu"));
    }
    @Test public void homeStaysUsableWhenExtrasFail() throws Exception {
        launch();
        for (int code : new int[]{404, 500, 401, OFFLINE}) {
            summaryStatus = code; historyStatus = code; page(R.id.studentNavHome); assertHomeWithoutExtras();
        }
        summaryStatus = 200; historyStatus = 200; summary = SUMMARY.replace("\"S1\"", "\"OTHER\""); empty = false;
        page(R.id.studentNavHome); assertEquals("—", homeText(R.id.studentHomePresent));
    }
    private void assertHomeWithoutExtras() {
        assertEquals("Lập trình thiết bị di động nâng cao", homeText(R.id.homeClass));
        assertEquals("—", homeText(R.id.studentHomePresent)); assertEquals("", homeText(R.id.studentHomeRecentTitle));
        assertHides(activity.getString(R.string.student_self_error));
        assertFalse(activity.isFinishing()); assertNotNull(StudentSession.current(activity));
    }
    @Test public void damagedCheckinRowDoesNotCrashHome() throws Exception {
        moreHistory = ",null"; launch();
        assertFalse(activity.isFinishing());
        assertEquals("Lập trình thiết bị di động nâng cao", homeText(R.id.homeClass));
    }
    @Test public void homeShowsTotalPresentAndAtMostThreeCheckins() throws Exception {
        summary = SUMMARY.replace("\"present_count\":0", "\"present_count\":4");
        moreHistory = checkin("Lượt thứ ba") + checkin("Lượt thứ tư");
        launch(); assertEquals("7", homeText(R.id.studentHomePresent));
        String recent = homeText(R.id.studentHomeRecent);
        assertTrue(recent, recent.contains("03/12/2026 • 08:01") && recent.contains("NO-NAME-9") && recent.contains("Lượt thứ ba"));
        assertFalse(recent, recent.contains("Lượt thứ tư"));
        assertEquals(activity.getString(R.string.student_home_recent), homeText(R.id.studentHomeRecentTitle));
        for (String hidden : new String[]{"44", "47", "39"}) assertHides(hidden);
    }
    @Test public void homeCardsOpenTheirPagesAndRecreationKeepsHome() throws Exception {
        launch(); open(R.id.studentHomeCoursesCard); assertTab(R.id.studentNavCourses);
        click(R.string.student_self_next); page(R.id.studentNavHome); assertCatalogFetched();
        open(R.id.studentHomeBanner); assertTab(R.id.studentNavCourses); assertCatalogFetched();
        page(R.id.studentNavHome); recreate(); assertTab(R.id.studentNavHome);
        assertEquals("Lập trình thiết bị di động nâng cao", homeText(R.id.homeClass));
        open(R.id.studentHomePresentCard); assertSubScreen(R.string.row_history, R.id.studentNavHome); assertLast("history", 0);
    }

    // ---- session ----

    @Test public void expiredSessionReturnsToLogin() throws Exception { status=401; launch(); assertLogin(); }
    @Test public void forbiddenPageReturnsToLogin() throws Exception {
        launch(); status=403; open(R.id.studentNavCourses); assertLogin();
    }
    @Test public void changedServerInvalidatesResumedScreen() throws Exception {
        launch(); controller.pause(); prefs.setServerUrl(OTHER_SERVER); controller.resume(); assertLogin();
    }
    @Test public void logoutAsksFirstThenDropsStudentSession() throws Exception {
        launch(); page(R.id.studentNavMe);
        activity.findViewById(R.id.studentSelfLogout).performClick(); await();
        assertTrue(ShadowDialog.getLatestDialog() instanceof AlertDialog);
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(dialog.isShowing()); assertFalse(activity.isFinishing()); assertNotNull(StudentSession.current(activity));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); await();
        assertLogin(); assertEquals("",prefs.getAuthToken()); assertNull(AccessPolicy.email());
    }

    // ---- contact form ----

    @Test public void contactSaveSendsOnlyContactFieldsAndReturnsToOwnProfile() throws Exception {
        launch(); edit(" new@example.invalid ", " 012345 "); click(R.string.student_self_save_contact);
        assertProfile();
        JsonObject body = new JsonParser().parse(writeBody).getAsJsonObject();
        assertEquals(2, body.entrySet().size()); assertEquals("new@example.invalid", body.get("email").getAsString());
        assertEquals("012345", body.get("phone").getAsString()); assertEquals(1, patches());
        assertNotNull(StudentSession.current(activity)); assertNull(AccessPolicy.email());
    }
    @Test public void clearContactTransmitsExplicitEmptyValues() throws Exception {
        launch(); edit("", ""); click(R.string.student_self_save_contact);
        assertProfile(); assertEquals("{\"email\":\"\",\"phone\":\"\"}", writeBody);
    }
    @Test public void invalidContactNeverSendsWrite() throws Exception {
        launch(); edit("invalid", "111"); click(R.string.student_self_save_contact);
        assertMessage(R.string.student_self_contact_invalid); assertEquals(0, patches());
    }
    @Test public void failedContactWriteRetainsDraftForManualRetry() throws Exception {
        launch(); edit("draft@example.invalid", "222"); status=503; click(R.string.student_self_save_contact);
        assertMessage(R.string.student_self_contact_failed); assertEquals(1, patches());
        assertEquals("draft@example.invalid", field(R.id.studentContactEmail)); assertEquals("222", field(R.id.studentContactPhone));
        status=200; click(R.string.student_self_save_contact); assertProfile(); assertEquals(2, patches());
    }
    @Test public void recreationKeepsContactDraftWithoutSubmittingIt() throws Exception {
        launch(); edit("draft@example.invalid", "222"); recreate(); assertSelected(R.id.studentNavMe);
        assertEquals("draft@example.invalid", field(R.id.studentContactEmail)); assertEquals("222", field(R.id.studentContactPhone));
        assertEquals(0, patches());
    }
    @Test public void changedServerRejectsContactWrite() throws Exception {
        launch(); edit("draft@example.invalid", "222"); prefs.setServerUrl(OTHER_SERVER);
        click(R.string.student_self_save_contact); assertLogin(); assertEquals(0, patches());
    }
    @Test public void unauthorizedContactWriteClearsSession() throws Exception {
        launch(); edit("draft@example.invalid", "222"); status=401;
        click(R.string.student_self_save_contact); assertLogin(); assertEquals(1, patches());
    }

    // ---- password form ----

    @Test public void changedPasswordIsSentOnceAndRequiresNewLogin() throws Exception {
        launch(); openPassword(); submitPassword(OLD, NEW, NEW);
        assertLogin(); assertEquals(1, posts());
        assertEquals("POST " + ME + "/change-password", sent("POST ").get(0));
        JsonObject body = new JsonParser().parse(writeBody).getAsJsonObject();
        assertEquals(2, body.entrySet().size()); assertEquals(OLD, body.get("old_password").getAsString());
        assertEquals(NEW, body.get("new_password").getAsString());
    }
    @Test public void invalidPasswordsAreRejectedLocally() throws Exception {
        launch(); openPassword();
        submitPassword(OLD, "12345", "12345"); assertMessage(R.string.student_self_password_short);
        submitPassword(OLD, NEW, NEW + "x"); assertMessage(R.string.student_self_password_mismatch);
        submitPassword(OLD, " " + NEW, " " + NEW); assertMessage(R.string.student_self_password_short);
        submitPassword(OLD, OLD, OLD); assertMessage(R.string.student_self_password_same);
        submitPassword(OLD, NEW + " ", NEW + " "); assertMessage(R.string.student_self_password_short);
        assertEquals(0, posts()); assertNotNull(StudentSession.current(activity));
    }
    @Test public void newPasswordMayHaveAtMost128Characters() throws Exception {
        String longest = "x".repeat(128);
        launch(); openPassword();
        submitPassword(OLD, longest + "x", longest + "x"); assertMessage(R.string.student_self_password_short);
        assertEquals(0, posts());
        passwordStatus = 400; submitPassword(OLD, longest, longest);
        assertMessage(R.string.student_self_password_wrong); assertEquals(1, posts());
    }
    @Test public void backIsIgnoredWhileContactIsBeingSaved() throws Exception {
        launch(); edit("new@example.invalid", "222"); startHeldWrite(action(R.string.student_self_save_contact));
        assertBackIgnored(R.id.studentContactEmail);
        releaseWrite(); await(); assertProfile(); assertEquals(1, patches());
    }
    @Test public void backIsIgnoredWhilePasswordIsBeingSavedAndWorksAgainAfterFailure() throws Exception {
        launch(); openPassword(); fillPasswords(); passwordStatus = 500;
        startHeldWrite(activity.findViewById(R.id.studentPasswordSave)); assertBackIgnored(R.id.studentPasswordOld);
        releaseWrite(); await(); assertMessage(R.string.student_self_password_failed); assertEquals(1, posts());
        back(); assertMePage();
    }
    @Test public void recreationDuringPasswordChangeNeverResendsAndRevokedSessionOpensLogin() throws Exception {
        launch(); openPassword(); fillPasswords();
        startHeldWrite(activity.findViewById(R.id.studentPasswordSave));
        controller.recreate(); activity = controller.get(); // not recreate(): it would wait for the held write
        releaseWrite(); await();
        assertFalse(activity.isFinishing()); assertPasswordFieldsEmpty(); assertEquals(1, posts());
        assertMessage(R.string.student_self_password_unknown);
        assertNull("The destroyed screen must not navigate", Shadows.shadowOf(activity).peekNextStartedActivity());
        back(); assertMePage(); status = 401; open(R.id.studentMeProfile); assertLogin(); assertEquals(1, posts());
    }
    @Test public void failedPasswordChangeExplainsClearsFieldsAndNeverRetriesItself() throws Exception {
        launch(); openPassword();
        int[][] cases = {{400, R.string.student_self_password_wrong}, {404, R.string.student_self_password_unsupported},
                {405, R.string.student_self_password_unsupported}, {500, R.string.student_self_password_failed},
                {502, R.string.student_self_password_unknown},
                {504, R.string.student_self_password_unknown}, {OFFLINE, R.string.student_self_password_unknown}};
        for (int i = 0; i < cases.length; i++) {
            passwordStatus = cases[i][0]; submitPassword(OLD, NEW, NEW);
            assertMessage(cases[i][1]); assertPasswordFieldsEmpty(); assertEquals(i + 1, posts());
            assertFalse(activity.isFinishing()); assertNotNull(StudentSession.current(activity));
        }
        recreate(); assertEquals("Recreation must not resend", cases.length, posts());
    }
    @Test public void unauthorizedPasswordChangeClearsSession() throws Exception {
        launch(); openPassword(); passwordStatus=403; submitPassword(OLD, NEW, NEW); assertLogin(); assertEquals(1, posts());
    }
    @Test public void showPasswordUnmasksAndIsNotRestoredOnRecreation() throws Exception {
        launch(); openPassword(); assertMasked(true); assertFalse(showPassword().isChecked());
        fill(R.id.studentPasswordNew, NEW);
        showPassword().performClick(); assertMasked(false); assertEquals(NEW, field(R.id.studentPasswordNew));
        showPassword().performClick(); assertMasked(true); assertEquals(NEW, field(R.id.studentPasswordNew));
        showPassword().performClick(); assertMasked(false);
        recreate(); assertFalse(showPassword().isChecked()); assertMasked(true);
    }
    private CheckBox showPassword() {
        for (TextView view : texts()) if (view instanceof CheckBox) {
            assertEquals(activity.getString(R.string.student_self_password_show), view.getText().toString());
            return (CheckBox) view;
        }
        throw new AssertionError("Missing show-password box");
    }
    private void assertMasked(boolean masked) {
        for (int id : new int[]{R.id.studentPasswordOld, R.id.studentPasswordNew, R.id.studentPasswordConfirm})
            assertEquals(activity.getResources().getResourceEntryName(id) + " masked", masked,
                    ((EditText)activity.findViewById(id)).getTransformationMethod() instanceof PasswordTransformationMethod);
    }
    @Test public void screenIsSecureOnlyWhilePasswordFormIsOpen() throws Exception {
        launch(); assertSecure(false);
        openHistory(); assertSecure(false);
        edit("draft@example.invalid", "111"); assertSecure(false); back();
        openPassword(); assertSecure(true);
        recreate(); assertSecure(true);
        back(); assertMePage(); assertSecure(false);
    }
    private void assertSecure(boolean secure) {
        assertEquals("FLAG_SECURE", secure, (activity.getWindow().getAttributes().flags
                & WindowManager.LayoutParams.FLAG_SECURE) != 0);
    }
    @Test public void recreationKeepsPasswordFormButNeverThePasswords() throws Exception {
        launch(); openPassword(); fillPasswords();
        recreate(); assertSelected(R.id.studentNavMe);
        assertNotNull("Password form should stay open", activity.findViewById(R.id.studentPasswordOld));
        assertPasswordFieldsEmpty(); assertEquals(0, posts());
    }

    // ---- renders for visual review ----

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void rendersLight() throws Exception { render(false); }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void rendersNight() throws Exception { render(true); }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void rendersHomeWithLargestFont() throws Exception {
        homeSamples();
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-notnight-xhdpi"); RuntimeEnvironment.setFontScale(2f);
        AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_NO);
        launch(); assertEquals(2f, activity.getResources().getConfiguration().fontScale, 0.01f);
        save("light", "home-font-200", 2000);
    }
    private void homeSamples() {
        moreCourses = course("C3", "Tiếng Anh chuyên ngành", "Thứ 2 - 13:00 đến 15:00")
                + course("C4", "Kỹ thuật phần mềm", "Thứ 3, Thứ 6 - 07:30 đến 09:30");
        moreHistory = checkin("Tiếng Anh chuyên ngành");
    }

    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        AppCompatDelegate.setDefaultNightMode(night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        homeSamples(); launch();
        assertEquals(night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO,
                activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
        String folder = night ? "night" : "light";
        save(folder, "home");
        page(R.id.studentNavCourses); save(folder, "courses");
        openHistory(); save(folder, "history");
        page(R.id.studentNavMe); save(folder, "me");
        open(R.id.studentMeProfile); assertProfile(); save(folder, "profile");
        openPassword(); fillPasswords(); assertMasked(true); save(folder, "password");
    }
    private void save(String folderName, String name) throws Exception { save(folderName, name, 800); }
    private void save(String folderName, String name, int heightDp) throws Exception {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(heightDp * density);
        View screen = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, width, height);
        List<TextView> shown = texts(); collect(activity.findViewById(R.id.studentSelfNav), shown);
        for (TextView view : shown) if (view.length() > 0) assertNotClipped(name, view);
        File folder = new File("../artifacts/phase1/student-role-renders/" + folderName);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        screen.draw(new Canvas(bitmap));
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
    }
    private static void assertNotClipped(String name, TextView view) {
        String text = name + ": text is clipped: " + view.getText();
        android.text.Layout layout = view.getLayout();
        assertNotNull(text, layout);
        assertTrue(text, view.getHeight() >= layout.getHeight() + view.getCompoundPaddingTop() + view.getCompoundPaddingBottom());
        if (view instanceof EditText) return; // scrolls sideways
        int available = view.getWidth() - view.getCompoundPaddingLeft() - view.getCompoundPaddingRight();
        for (int line = 0; line < layout.getLineCount(); line++) {
            assertEquals(text, 0, layout.getEllipsisCount(line));
            assertTrue(text, layout.getLineMax(line) <= available + 1);
        }
    }
}
