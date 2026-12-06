package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Looper;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.database.face.FaceDatabase;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import okhttp3.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;
import static org.junit.Assert.*;

/** Intercepted HTTP and headless Android only; never creates a live account. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class StudentAccountRobolectricTest {
    private static StudentAccountApi api;
    private Context context;
    private AndroidSyncPrefs prefs;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private OkHttpClient client;
    private volatile String status = "NONE", body, postPath, returnedStudent = "S1";
    private volatile int posts, responseCode = 200;
    private volatile boolean unavailable;
    private volatile String writeStatus, returnedEmail = "student@example.invalid";

    public static class TestActivity extends StudentAccountActivity {
        @Override protected StudentAccountApi createApi() { return api; }
    }

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences",0).edit().clear().commit();
        AccessPolicy.signOut();
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("super@example.invalid", "fixture-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("teacher@example.invalid", "fixture-password", "Teacher", "", "", "", null, "", "TEACHER"));
        prefs = new AndroidSyncPrefs(context); prefs.setServerMode(true); prefs.setServerUrl("http://127.0.0.1:5000/");
        prefs.setServerAccountId("super"); prefs.setScopeSignature("super-scope"); prefs.setAuthToken("synthetic-access");
        client = new OkHttpClient.Builder().addInterceptor(chain -> {
            boolean write = "POST".equals(chain.request().method());
            if (write) {
                okio.Buffer buffer = new okio.Buffer(); chain.request().body().writeTo(buffer);
                body = buffer.readUtf8(); postPath = chain.request().url().encodedPath(); posts++;
                if (unavailable) throw new java.io.IOException("Synthetic transport failure");
                if (responseCode == 200) status = writeStatus == null ? "ACTIVE" : writeStatus;
            }
            String response = "{\"account\":{\"student_id\":\"" + returnedStudent + "\",\"status\":\"" + status
                    + "\",\"email\":" + ("NONE".equals(status) ? "null" : "\"" + returnedEmail + "\"") + "}}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                    .code(responseCode).message("fixture").body(ResponseBody.create(MediaType.parse("application/json"), response)).build();
        }).build();
        api = new Retrofit.Builder().baseUrl("http://127.0.0.1:5000/").client(client)
                .callbackExecutor(command -> new android.os.Handler(Looper.getMainLooper()).post(command))
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentAccountApi.class);
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        client.dispatcher().cancelAll(); api = null; AccessPolicy.signOut();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void launch() throws Exception {
        Intent intent = StudentAccountActivity.intent(context,"S1").setClass(context, TestActivity.class);
        controller = Robolectric.buildActivity(TestActivity.class,intent);
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.setup(); activity = controller.get();
        until(() -> activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled());
    }
    private void until(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle(); if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        } while(System.nanoTime() < deadline);
        fail("Account operation did not finish");
    }
    private EditText field(int id) { return activity.findViewById(id); }
    private Button save() { return activity.findViewById(R.id.studentAccountSave); }
    private String message() { return ((TextView)activity.findViewById(R.id.studentAccountMessage)).getText().toString(); }
    private void credentials(String secret, String repeat) {
        field(R.id.studentAccountEmail).setText("student@example.invalid");
        field(R.id.studentAccountPassword).setText(secret); field(R.id.studentAccountConfirmation).setText(repeat);
    }
    private void submit() throws Exception {
        save().performClick(); until(() -> activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled());
    }

    @Test public void provisionSendsOnlyLoginCredentialsAndClearsSecret() throws Exception {
        launch(); credentials("synthetic-password", "synthetic-password"); submit();
        assertEquals(1, posts); assertEquals("/api/v1/students/S1/account", postPath);
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(2,json.size()); assertEquals("student@example.invalid",json.get("email").getAsString());
        assertEquals("synthetic-password",json.get("password").getAsString());
        assertEquals("",field(R.id.studentAccountPassword).getText().toString());
        assertEquals("",field(R.id.studentAccountConfirmation).getText().toString());
        assertFalse(field(R.id.studentAccountEmail).isEnabled());
        assertEquals(activity.getString(R.string.student_account_reset),save().getText().toString());
    }
    @Test public void resetSendsPasswordOnlyAndCannotChangeEmail() throws Exception {
        status="ACTIVE"; launch(); assertFalse(field(R.id.studentAccountEmail).isEnabled());
        credentials("synthetic-new-password", "synthetic-new-password"); submit();
        assertTrue(postPath.endsWith("/reset-password"));
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(1,json.size()); assertTrue(json.has("password"));
    }
    @Test public void invalidEmailShortPasswordAndMismatchNeverSend() throws Exception {
        launch(); credentials("valid-password", "valid-password"); field(R.id.studentAccountEmail).setText("invalid"); submit();
        credentials("short", "short"); submit(); credentials("valid-password", "different"); submit();
        assertEquals(0,posts);
    }
    @Test public void duplicateIsNotRetriedAndRequiresStatusReload() throws Exception {
        launch(); responseCode=409; credentials("valid-password","valid-password"); submit();
        assertEquals(1,posts); assertFalse(save().isEnabled());
        assertEquals(activity.getString(R.string.student_account_conflict),message());
        assertEquals("",field(R.id.studentAccountPassword).getText().toString());
    }
    @Test public void transportFailureDoesNotReplayWrite() throws Exception {
        launch(); unavailable=true; credentials("valid-password","valid-password"); submit();
        assertEquals(1,posts); assertFalse(save().isEnabled());
        assertEquals(activity.getString(R.string.student_account_unknown),message());
        unavailable=false; activity.findViewById(R.id.studentAccountRetry).performClick();
        until(() -> save().isEnabled()); assertEquals(1,posts);
    }
    @Test public void rotationDoesNotRestoreOrSubmitPassword() throws Exception {
        launch(); credentials("valid-password","valid-password"); controller.recreate(); activity=controller.get();
        until(() -> activity.findViewById(R.id.studentAccountRetry).isEnabled());
        assertEquals("",field(R.id.studentAccountPassword).getText().toString());
        assertEquals("",field(R.id.studentAccountConfirmation).getText().toString()); assertEquals(0,posts);
    }
    @Test public void changedServerBlocksSubmitAndRecreation() throws Exception {
        launch(); credentials("valid-password","valid-password"); prefs.setServerUrl("http://127.0.0.1:5001/");
        submit(); assertTrue(activity.isFinishing()); assertEquals(0,posts);
    }
    @Test public void teacherAndLocalModeCannotOpenManagement() throws Exception {
        AccessPolicy.signIn("teacher@example.invalid"); launch(); assertTrue(activity.isFinishing());
    }
    @Test public void localModeCannotOpenManagement() throws Exception {
        prefs.setServerMode(false); launch(); assertTrue(activity.isFinishing());
    }
    @Test public void disabledAndMismatchedStudentResponsesCannotEnableWrite() throws Exception {
        status="DISABLED"; launch(); assertFalse(save().isEnabled());
        returnedStudent="S2"; status="ACTIVE"; activity.findViewById(R.id.studentAccountRetry).performClick();
        until(() -> activity.findViewById(R.id.studentAccountRetry).isEnabled()); assertFalse(save().isEnabled());
    }
    @Test public void successfulWriteWithoutActiveAccountIsUncertain() throws Exception {
        launch(); writeStatus="NONE"; credentials("valid-password","valid-password"); submit();
        assertEquals(1,posts); assertFalse(save().isEnabled());
        assertEquals(activity.getString(R.string.student_account_unknown),message());
    }
    @Test public void activeResponseWithInvalidEmailCannotEnableReset() throws Exception {
        status="ACTIVE"; returnedEmail="invalid"; launch();
        assertFalse(save().isEnabled()); assertEquals(0,posts);
        assertEquals(activity.getString(R.string.student_account_unknown),message());
    }
    @Test public void forbiddenResponseClearsSecretAndDisablesMutation() throws Exception {
        launch(); responseCode=403; credentials("valid-password","valid-password"); submit();
        assertFalse(save().isEnabled()); assertEquals("",field(R.id.studentAccountPassword).getText().toString());
        assertEquals(activity.getString(R.string.student_account_denied),message());
    }
}
