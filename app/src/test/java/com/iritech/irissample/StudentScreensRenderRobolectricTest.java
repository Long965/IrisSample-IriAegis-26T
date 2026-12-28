package com.iritech.irissample;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatDelegate;
import com.iritech.irissample.auth.StudentIdentity;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.TimeUnit;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

/** Chụp các màn hình sinh viên để xem giao diện; chỉ dùng dữ liệu giả, không gọi máy chủ thật. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class StudentScreensRenderRobolectricTest {
    private static final String ME = "/api/v1/student/me", SERVER = "http://127.0.0.1:1/";
    /** Thứ Hai 07/12/2026 09:00 giờ Việt Nam: môn C1 (08:00 – 10:00) đang học. */
    private static final long NOW = java.time.Instant.parse("2026-12-07T02:00:00Z").toEpochMilli();
    private static final String CHECKIN_1 = "{\"subject_id\":\"C1\",\"subject_name\":\"Lập trình thiết bị di động nâng cao\","
            + "\"checkin_date\":\"07/12/2026\",\"checkin_time\":\"08:01\"}";
    private static final String CHECKIN_2 = "{\"subject_id\":\"C2\",\"subject_name\":\"Cơ sở dữ liệu\","
            + "\"checkin_date\":\"2026-12-03\",\"checkin_time\":\"13:35\"}";
    private static final String CHECKIN_3 = "{\"subject_id\":\"C1\",\"subject_name\":\"Lập trình thiết bị di động nâng cao\","
            + "\"checkin_date\":\"30/11/2026\",\"checkin_time\":\"08:04\"}";

    private static StudentSelfApi api;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private OkHttpClient client;
    private int nightMode;

    public static class TestActivity extends StudentSelfActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_StudentDetail);
            super.onCreate(state);
        }
        @Override protected StudentSelfApi createApi(StudentSession session) { return api; }
        @Override protected long now() { return NOW; }
    }

    @Before public void setup() {
        nightMode = AppCompatDelegate.getDefaultNightMode();
        android.content.Context context = RuntimeEnvironment.getApplication();
        StudentSession.clear(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        AccessPolicy.clearSession(context);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true); prefs.setServerUrl(SERVER);
        StudentIdentity identity = new StudentIdentity();
        identity.accountId = "A1"; identity.studentId = "S1"; identity.email = "student@example.invalid";
        identity.fullName = "Nguyễn Minh An"; identity.role = "STUDENT";
        StudentSession.login(context, identity, "test-access", "test-refresh", () -> true);
        client = new OkHttpClient.Builder().addInterceptor(chain -> {
            String body = answer(chain.request().url());
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(body == null ? 404 : 200).message("fixture")
                    .body(ResponseBody.create(MediaType.parse("application/json; charset=utf-8"), body == null ? "{}" : body)).build();
        }).build();
        api = new Retrofit.Builder().baseUrl(SERVER).client(client)
                .callbackExecutor(command -> new android.os.Handler(Looper.getMainLooper()).post(command))
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        StudentSession.clear(); client.dispatcher().cancelAll(); api = null;
        AppCompatDelegate.setDefaultNightMode(nightMode);
        AccessPolicy.clearSession(RuntimeEnvironment.getApplication());
        DatabaseHelper.resetInstance(); RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private static String answer(HttpUrl url) {
        switch (url.encodedPath()) {
            case ME + "/courses":
                return "{\"items\":["
                        + course("C1", "Lập trình thiết bị di động nâng cao", "Thứ 2 - 08:00 đến 10:00", "Trần Thị Bích Ngọc") + ","
                        + course("C2", "Cơ sở dữ liệu", "Thứ 5 - 13:30 đến 15:30", "Lê Văn Bình") + ","
                        + course("C3", "Tiếng Anh chuyên ngành", "Thứ 2 - 13:00 đến 15:00", "Phạm Thu Hà") + ","
                        + course("C4", "Kỹ thuật phần mềm", "Thứ 3, Thứ 6 - 07:30 đến 09:30", "Đỗ Quang Huy")
                        + "],\"limit\":50,\"has_more\":false}";
            case ME + "/history":
                return "{\"items\":[" + CHECKIN_1 + ("C1".equals(url.queryParameter("subject_id")) ? "" : "," + CHECKIN_2)
                        + "," + CHECKIN_3 + "],\"limit\":50,\"has_more\":false}";
            case ME + "/attendance-summary":
                return "{\"student_id\":\"S1\",\"items\":[" + summary("C1", 14, 12) + "," + summary("C2", 13, 11) + ","
                        + summary("C3", 14, 13) + "," + summary("C4", 26, 22) + "]}";
            case ME:
                return "{\"student\":{\"student_id\":\"S1\",\"full_name\":\"Nguyễn Minh An\",\"class_name\":\"CNTT-K18A\","
                        + "\"login_email\":\"student@example.invalid\",\"email\":\"contact@example.invalid\",\"phone\":\"0000000000\"}}";
            default: return null;
        }
    }
    private static String course(String id, String name, String slot, String teacher) {
        return "{\"subject_id\":\"" + id + "\",\"subject_name\":\"" + name + "\",\"time_slot\":\"" + slot
                + "\",\"semester_start_date\":\"01/09/2026\",\"semester_end_date\":\"31/12/2026\",\"instructor_name\":\"" + teacher + "\"}";
    }
    private static String summary(String id, int total, int present) {
        return "{\"subject_id\":\"" + id + "\",\"total_sessions\":" + total + ",\"present_count\":" + present
                + ",\"absent_count\":" + (total - present) + "}";
    }

    @Test public void rendersLight() throws Exception { render(false); }
    @Test public void rendersNight() throws Exception { render(true); }

    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        AppCompatDelegate.setDefaultNightMode(night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        String folder = night ? "night" : "light";
        controller = Robolectric.buildActivity(TestActivity.class).setup(); activity = controller.get(); await();
        View home = activity.findViewById(android.R.id.content);
        assertTrue(shows(home, activity.getString(R.string.home_now)));
        assertTrue(shows(home, "Quét mã điểm danh"));
        assertTrue(shows(home, "Xem môn học"));
        assertEquals(View.GONE, activity.findViewById(R.id.studentHomeScan).getVisibility());
        QrFlowRobolectricTest.save(activity, night, "home");
        save(folder, "home");
        click(R.id.studentNavCourses); save(folder, "courses");
        click(R.id.studentCourseHistory); save(folder, "history-subject"); // thẻ đầu tiên là môn C1
        click(R.id.studentNavMe); save(folder, "me");
        click(R.id.studentMeHistory); save(folder, "history");
        click(R.id.studentNavMe);
        click(R.id.studentMeProfile); save(folder, "profile");
        click(R.id.studentNavMe);
        click(R.id.studentMePassword);
        for (int id : new int[]{R.id.studentPasswordOld, R.id.studentPasswordNew, R.id.studentPasswordConfirm})
            activity.<EditText>findViewById(id).setText("synthetic");
        save(folder, "password");
    }
    private void click(int id) throws Exception {
        View view = activity.findViewById(id);
        assertNotNull("Missing " + activity.getResources().getResourceEntryName(id), view);
        assertTrue(view.performClick()); await();
    }
    private boolean quiet() {
        return client.dispatcher().runningCallsCount() == 0 && client.dispatcher().queuedCallsCount() == 0;
    }
    private void await() throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (quiet()) {
                // Kết quả được gửi về trước khi lượt gọi kết thúc, nên chạy thêm một lượt là nhận đủ.
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                assertFalse("Screen closed itself", activity.isFinishing());
                if (quiet() && activity.findViewById(R.id.studentSelfLoading).getVisibility() == View.GONE) return;
            }
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("Screen did not finish loading");
    }
    private void save(String folderName, String name) throws Exception {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(800 * density);
        View screen = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, width, height);
        File folder = new File("../artifacts/phase1/student-role-renders/" + folderName);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        screen.draw(new Canvas(bitmap));
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
        // Lỗi khi vẽ bị màn hình đổi thành thông báo "Không thể tải dữ liệu", nên phải kiểm tra riêng.
        assertFalse(name + " shows the error page", shows(screen, activity.getString(R.string.student_self_error)));
    }
    private static boolean shows(View view, String text) {
        if (view.getVisibility() != View.VISIBLE) return false;
        if (view instanceof TextView && text.contentEquals(((TextView) view).getText())) return true;
        if (view instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++)
            if (shows(((ViewGroup) view).getChildAt(i), text)) return true;
        return false;
    }
}
