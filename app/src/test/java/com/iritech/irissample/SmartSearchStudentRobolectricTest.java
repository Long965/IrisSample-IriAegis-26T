package com.iritech.irissample;

import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
public class SmartSearchStudentRobolectricTest {
    private static StudentSelfApi api;
    private OkHttpClient transport;
    private ActivityController<TestActivity> controller;
    private int status = 200;
    private final java.util.List<String> offsets = new java.util.concurrent.CopyOnWriteArrayList<>();
    public static class TestActivity extends SmartSearchActivity {
        @Override protected StudentSelfApi createStudentApi(StudentSession session) { return api; }
    }
    @Before public void setup() {
        var context = RuntimeEnvironment.getApplication();
        StudentSession.clear(); AccessPolicy.signOut(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true); prefs.setServerUrl("http://127.0.0.1:5000/");
        StudentIdentity identity = new StudentIdentity();
        identity.accountId = "A1"; identity.studentId = "S1"; identity.email = "student@example.invalid";
        identity.fullName = "Own Student"; identity.role = "STUDENT";
        StudentSession.login(context, identity, "fixture-access", "fixture-refresh", () -> true);
        transport = new OkHttpClient.Builder().addInterceptor(chain -> {
            assertEquals("/api/v1/student/me/courses", chain.request().url().encodedPath());
            String offset = chain.request().url().queryParameter("offset"); offsets.add(offset);
            boolean second = "1".equals(offset);
            String json = "{\"items\":[{\"subject_id\":\"" + (second ? "C2" : "C1")
                    + "\",\"subject_name\":\"" + (second ? "Own Android" : "Own Maths")
                    + "\"}],\"limit\":1,\"has_more\":" + !second + "}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(status)
                    .message("fixture").body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        }).build();
        api = new Retrofit.Builder().baseUrl("http://127.0.0.1:5000/").client(transport)
                .callbackExecutor(command -> new android.os.Handler(Looper.getMainLooper()).post(command))
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        StudentSession.clear(); transport.dispatcher().cancelAll(); api = null;
        AccessPolicy.signOut(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }
    private TestActivity launch() {
        controller = Robolectric.buildActivity(TestActivity.class).setup(); return controller.get();
    }
    private static Button button(View view, String label) {
        if (view instanceof Button && label.equals(((Button) view).getText().toString())) return (Button) view;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) {
            Button result = button(((ViewGroup) view).getChildAt(i), label); if (result != null) return result;
        }
        return null;
    }
    private static String text(View view) {
        StringBuilder output = new StringBuilder();
        if (view instanceof TextView) output.append(((TextView) view).getText());
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
            output.append(text(((ViewGroup) view).getChildAt(i))).append('\n');
        return output.toString();
    }
    private void await(String expected) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (text(controller.get().getWindow().getDecorView()).contains(expected)) return;
            Thread.sleep(15);
        } while (System.nanoTime() < deadline);
        fail("Student search response not delivered");
    }
    @Test public void studentPaginationAndOwnHistoryActionUseExistingRoutesOnApi23() throws Exception {
        TestActivity activity = launch(); await("Hiển thị");
        View root = activity.getWindow().getDecorView();
        ((EditText) activity.findViewById(R.id.smartSearchQuery)).setText("Android");
        button(root, activity.getString(R.string.search_student_more)).performClick();
        await("Own Android");
        assertEquals(java.util.Arrays.asList("0", "1"), offsets);
        ((EditText) activity.findViewById(R.id.smartSearchQuery)).setText("lịch sử điểm danh");
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(300, java.util.concurrent.TimeUnit.MILLISECONDS);
        String history = activity.getString(R.string.search_open, activity.getString(R.string.search_history));
        await(history);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        button(root, history).performClick();
        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(StudentSelfActivity.class.getName(), opened.getComponent().getClassName());
        assertEquals(2, opened.getIntExtra("initial_tab", -1));
    }
    @Test public void expiredStudentSessionCannotKeepSearchScreenOpen() throws Exception {
        TestActivity activity = launch(); await("Hiển thị");
        StudentSession.clear(); controller.pause().resume();
        assertTrue(activity.isFinishing());
    }
    @Test public void serverErrorShowsRetryWithoutPretendingDataWasLoaded() throws Exception {
        status = 503; launch(); await("Không tải được dữ liệu");
        status = 200;
        button(controller.get().getWindow().getDecorView(), controller.get().getString(R.string.search_retry)).performClick();
        await("Hiển thị"); assertTrue(offsets.size() >= 2);
    }
}
