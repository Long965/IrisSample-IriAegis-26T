package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Bundle;
import android.os.Looper;
import android.text.InputType;
import android.text.method.PasswordTransformationMethod;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatDelegate;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.database.face.FaceDatabase;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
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
    private int nightMode;
    private volatile String status = "NONE", body, postPath, returnedStudent = "S1";
    private volatile int posts, patches, responseCode = 200;
    private volatile boolean unavailable;
    private static boolean realApi;
    private volatile java.util.concurrent.CountDownLatch holdWrite;
    private volatile String writeStatus, returnedEmail = "student@example.invalid";

    public static class TestActivity extends StudentAccountActivity {
        @Override protected void onCreate(Bundle state) {
            setTheme(R.style.AppTheme_StudentDetail);
            super.onCreate(state);
        }
        @Override protected StudentAccountApi createApi() { return realApi ? onMainThread(super.createApi()) : api; }
    }

    @Before public void setup() {
        nightMode = AppCompatDelegate.getDefaultNightMode();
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
            String method = chain.request().method();
            boolean post = "POST".equals(method);
            boolean patch = "PATCH".equals(method);
            if (post || patch) {
                okio.Buffer buffer = new okio.Buffer(); chain.request().body().writeTo(buffer);
                body = buffer.readUtf8(); postPath = chain.request().url().encodedPath();
                if (post) posts++; else patches++;
                if (holdWrite != null) {
                    try { holdWrite.await(5, TimeUnit.SECONDS); }
                    catch (InterruptedException interrupted) { throw new java.io.IOException("Interrupted"); }
                }
                if (unavailable) throw new java.io.IOException("Synthetic transport failure");
                if (responseCode >= 200 && responseCode < 300) {
                    if (writeStatus != null) {
                        status = writeStatus;
                    } else if (patch) {
                        com.google.gson.JsonObject req = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
                        status = req.get("status").getAsString();
                    } else {
                        status = "ACTIVE";
                    }
                }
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
        client.dispatcher().cancelAll(); api = null; realApi = false; AccessPolicy.signOut();
        AppCompatDelegate.setDefaultNightMode(nightMode);
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void launch() throws Exception {
        Intent intent = StudentAccountActivity.intent(context,"S1").setClass(context, TestActivity.class);
        controller = Robolectric.buildActivity(TestActivity.class,intent);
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
    private Button toggle() { return activity.findViewById(R.id.studentAccountToggle); }
    private CheckBox showPassword() { return activity.findViewById(R.id.studentAccountShowPassword); }
    private View credentialsForm() { return (View) field(R.id.studentAccountEmail).getParent(); }
    private String message() { return ((TextView)activity.findViewById(R.id.studentAccountMessage)).getText().toString(); }
    private void credentials(String secret, String repeat) {
        field(R.id.studentAccountEmail).setText("student@example.invalid");
        field(R.id.studentAccountPassword).setText(secret); field(R.id.studentAccountConfirmation).setText(repeat);
    }
    private void submit() throws Exception {
        save().performClick(); until(() -> activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled());
    }

    @Test public void provisionSendsOnlyLoginCredentialsAndClearsSecret() throws Exception {
        launch();
        assertEquals(View.GONE, toggle().getVisibility());
        credentials("synthetic-password", "synthetic-password"); submit();
        assertEquals(1, posts); assertEquals("/api/v1/students/S1/account", postPath);
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(2,json.size()); assertEquals("student@example.invalid",json.get("email").getAsString());
        assertEquals("synthetic-password",json.get("password").getAsString());
        assertEquals("",field(R.id.studentAccountPassword).getText().toString());
        assertEquals("",field(R.id.studentAccountConfirmation).getText().toString());
        assertFalse(field(R.id.studentAccountEmail).isEnabled());
        assertEquals(activity.getString(R.string.student_account_reset),save().getText().toString());
        assertEquals(View.VISIBLE, toggle().getVisibility());
        assertEquals(activity.getString(R.string.student_account_lock), toggle().getText().toString());
    }
    @Test public void resetSendsPasswordOnlyAndCannotChangeEmail() throws Exception {
        status="ACTIVE"; launch(); assertFalse(field(R.id.studentAccountEmail).isEnabled());
        credentials("synthetic-new-password", "synthetic-new-password"); submit();
        assertTrue(postPath.endsWith("/reset-password"));
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(1,json.size()); assertTrue(json.has("password"));
    }
    @Test public void showPasswordCheckboxTogglesBothFields() throws Exception {
        launch();
        showPassword().setChecked(true);
        assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                field(R.id.studentAccountPassword).getInputType());
        assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
                field(R.id.studentAccountConfirmation).getInputType());
        showPassword().setChecked(false);
        assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                field(R.id.studentAccountPassword).getInputType());
        assertEquals(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD,
                field(R.id.studentAccountConfirmation).getInputType());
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
        status="DISABLED"; launch();
        assertFalse(save().isEnabled());
        assertEquals(View.GONE, credentialsForm().getVisibility());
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
    @Test public void lockRequiresConfirmationAndDisablesAccount() throws Exception {
        status = "ACTIVE"; launch();
        assertEquals(View.VISIBLE, toggle().getVisibility());
        assertEquals(activity.getString(R.string.student_account_lock), toggle().getText().toString());
        toggle().performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(0, patches);
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog); assertTrue(dialog.isShowing());
        int before = patches;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        until(() -> patches > before && (activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled()));
        assertEquals(1, patches); assertEquals(0, posts);
        assertEquals("/api/v1/students/S1/account", postPath);
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(1, json.size()); assertEquals("DISABLED", json.get("status").getAsString());
        assertEquals(View.GONE, credentialsForm().getVisibility());
        assertFalse(save().isEnabled());
        assertEquals(View.VISIBLE, toggle().getVisibility());
        assertTrue(toggle().isEnabled());
        assertEquals(activity.getString(R.string.student_account_unlock), toggle().getText().toString());
        assertEquals(activity.getString(R.string.student_account_locked), message());
    }
    @Test public void cancelLockConfirmationSendsNothing() throws Exception {
        status = "ACTIVE"; launch();
        toggle().performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog); assertTrue(dialog.isShowing());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(dialog.isShowing());
        assertEquals(0, patches); assertEquals(0, posts);
        assertTrue(save().isEnabled());
        assertEquals(activity.getString(R.string.student_account_lock), toggle().getText().toString());
    }
    @Test public void unlockDisabledAccountWorksWithoutDialog() throws Exception {
        status = "DISABLED"; launch();
        assertEquals(View.GONE, credentialsForm().getVisibility());
        assertEquals(View.VISIBLE, toggle().getVisibility());
        assertEquals(activity.getString(R.string.student_account_unlock), toggle().getText().toString());
        int before = patches;
        toggle().performClick();
        until(() -> patches > before && (activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled()));
        assertNull(ShadowDialog.getLatestDialog());
        assertEquals(1, patches); assertEquals(0, posts);
        assertEquals("/api/v1/students/S1/account", postPath);
        com.google.gson.JsonObject json = new com.google.gson.JsonParser().parse(body).getAsJsonObject();
        assertEquals(1, json.size()); assertEquals("ACTIVE", json.get("status").getAsString());
        assertEquals(View.VISIBLE, credentialsForm().getVisibility());
        assertTrue(save().isEnabled());
        assertFalse(field(R.id.studentAccountEmail).isEnabled());
        assertEquals(activity.getString(R.string.student_account_reset), save().getText().toString());
        assertEquals(activity.getString(R.string.student_account_lock), toggle().getText().toString());
        assertEquals(activity.getString(R.string.student_account_unlocked), message());
    }
    @Test public void lockUnsupported405KeepsStateUnchanged() throws Exception {
        status = "ACTIVE"; launch();
        responseCode = 405;
        toggle().performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog); assertTrue(dialog.isShowing());
        int before = patches;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        until(() -> patches > before && (activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled()));
        assertEquals(1, patches);
        assertEquals(activity.getString(R.string.student_account_lock_unsupported), message());
        assertEquals(View.VISIBLE, credentialsForm().getVisibility());
        assertTrue(save().isEnabled());
        assertEquals(View.VISIBLE, toggle().getVisibility());
        assertTrue(toggle().isEnabled());
        assertEquals(activity.getString(R.string.student_account_lock), toggle().getText().toString());
    }
    @Test public void lockOnMissingAccountReportsMissingInsteadOfUnsupported() throws Exception {
        status = "ACTIVE"; launch();
        responseCode = 404;
        toggle().performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        until(() -> patches == 1 && activity.findViewById(R.id.studentAccountRetry).isEnabled());
        assertEquals(activity.getString(R.string.student_account_missing), message());
        assertFalse(save().isEnabled());
        assertEquals(View.GONE, toggle().getVisibility());
    }
    @Test public void studentMissingOnServerIsExplainedOnLoad() throws Exception {
        responseCode = 404; launch();
        assertEquals(activity.getString(R.string.student_account_missing), message());
        assertFalse(save().isEnabled());
    }
    @Test public void serverErrorOnLoadDoesNotMentionPasswordResult() throws Exception {
        responseCode = 503; launch();
        assertEquals(activity.getString(R.string.student_account_load_failed), message());
        assertFalse(save().isEnabled());
    }
    @Test public void rejectedCredentialsKeepFormUsable() throws Exception {
        launch(); responseCode = 422; credentials("valid-password", "valid-password"); submit();
        assertEquals(activity.getString(R.string.student_account_rejected), message());
        assertEquals("student@example.invalid", field(R.id.studentAccountEmail).getText().toString());
        assertEquals("", field(R.id.studentAccountPassword).getText().toString());
        assertTrue(save().isEnabled());
        responseCode = 200; credentials("valid-password", "valid-password"); submit();
        assertEquals(2, posts);
        assertEquals(activity.getString(R.string.student_account_saved), message());
    }
    @Test public void passwordLongerThanServerLimitIsNotSent() throws Exception {
        launch();
        String longest = new String(new char[128]).replace('\0', 'a');
        credentials(longest + "a", longest + "a"); submit();
        assertEquals(activity.getString(R.string.student_account_long_password),
                String.valueOf(field(R.id.studentAccountPassword).getError()));
        assertEquals(0, posts);
        credentials(longest, longest); submit();
        assertEquals(1, posts);
    }
    @Test public void credentialsAreExcludedFromAutofill() throws Exception {
        launch();
        for (int id : new int[]{R.id.studentAccountEmail, R.id.studentAccountPassword, R.id.studentAccountConfirmation})
            assertEquals(View.IMPORTANT_FOR_AUTOFILL_NO, field(id).getImportantForAutofill());
    }
    @Test public void recreationDuringWriteReportsUnconfirmedResultOnce() throws Exception {
        launch(); holdWrite = new java.util.concurrent.CountDownLatch(1);
        credentials("valid-password", "valid-password"); save().performClick();
        until(() -> posts == 1);
        controller.recreate(); activity = controller.get();
        holdWrite.countDown();
        until(() -> activity.findViewById(R.id.studentAccountRetry).isEnabled());
        assertEquals(activity.getString(R.string.student_account_unknown), message());
        assertEquals("", field(R.id.studentAccountPassword).getText().toString());
        reload();
        assertNotEquals(activity.getString(R.string.student_account_unknown), message());
        assertEquals(1, posts);
    }
    @Test public void expiredAccessTokenIsRefreshedAndWriteIsRepeated() throws Exception {
        try (TokenServer server = new TokenServer()) {
            useRealApi(server); launch();
            assertEquals(activity.getString(R.string.student_account_none), message());
            server.accepted = "renewed-access";
            credentials("valid-password", "valid-password"); submit();
            assertEquals(activity.getString(R.string.student_account_saved), message());
            assertEquals(java.util.Arrays.asList("GET /api/v1/students/S1/account", "POST /api/v1/students/S1/account",
                    "POST /api/v1/auth/refresh", "POST /api/v1/students/S1/account"), server.requests);
            assertEquals("renewed-access", prefs.getAuthToken());
            assertEquals("renewed-refresh", prefs.getRefreshToken());
        }
    }
    @Test public void rejectedRefreshShowsNoticeAndCloses() throws Exception {
        try (TokenServer server = new TokenServer()) {
            server.accepted = "renewed-access"; server.refreshAllowed = false;
            useRealApi(server); launch();
            assertTrue(activity.isFinishing());
            assertEquals(activity.getString(R.string.student_account_denied),
                    org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
            assertEquals("", prefs.getAuthToken());
        }
    }
    /**
     * Trên điện thoại Retrofit tự trả kết quả về luồng chính; trên JVM nó gọi thẳng từ luồng mạng.
     * Chuyển lại về luồng chính để client thật chạy giống trên điện thoại.
     */
    private static StudentAccountApi onMainThread(StudentAccountApi real) {
        return (StudentAccountApi) java.lang.reflect.Proxy.newProxyInstance(StudentAccountApi.class.getClassLoader(),
                new Class<?>[]{StudentAccountApi.class},
                (proxy, method, args) -> mainThreadCall((retrofit2.Call<?>) method.invoke(real, args)));
    }
    @SuppressWarnings("unchecked")
    private static retrofit2.Call<Object> mainThreadCall(retrofit2.Call<?> source) {
        retrofit2.Call<Object> real = (retrofit2.Call<Object>) source;
        android.os.Handler main = new android.os.Handler(Looper.getMainLooper());
        return (retrofit2.Call<Object>) java.lang.reflect.Proxy.newProxyInstance(retrofit2.Call.class.getClassLoader(),
                new Class<?>[]{retrofit2.Call.class}, (proxy, method, args) -> {
                    if (!"enqueue".equals(method.getName())) return method.invoke(real, args);
                    retrofit2.Callback<Object> callback = (retrofit2.Callback<Object>) args[0];
                    real.enqueue(new retrofit2.Callback<Object>() {
                        @Override public void onResponse(retrofit2.Call<Object> call, retrofit2.Response<Object> response) {
                            main.post(() -> callback.onResponse(call, response));
                        }
                        @Override public void onFailure(retrofit2.Call<Object> call, Throwable error) {
                            main.post(() -> callback.onFailure(call, error));
                        }
                    });
                    return null;
                });
    }
    private void useRealApi(TokenServer server) {
        realApi = true;
        prefs.setServerUrl("http://127.0.0.1:" + server.socket.getLocalPort() + "/");
        prefs.setRefreshToken("synthetic-refresh");
    }
    /** Máy chủ giả trên máy này: chỉ nhận token đang hợp lệ, để chạy đúng client thật của màn hình. */
    private static final class TokenServer implements AutoCloseable {
        final java.net.ServerSocket socket = new java.net.ServerSocket(0, 5, java.net.InetAddress.getByName("127.0.0.1"));
        final List<String> requests = java.util.Collections.synchronizedList(new ArrayList<>());
        volatile String accepted = "synthetic-access";
        volatile boolean refreshAllowed = true;

        TokenServer() throws java.io.IOException {
            Thread worker = new Thread(() -> {
                while (!socket.isClosed()) {
                    try (java.net.Socket peer = socket.accept()) { answer(peer); }
                    catch (java.io.IOException closed) { /* đóng máy chủ hoặc client ngắt kết nối */ }
                }
            }, "test-token-server");
            worker.setDaemon(true); worker.start();
        }
        private void answer(java.net.Socket peer) throws java.io.IOException {
            peer.setSoTimeout(5000);
            java.io.InputStream in = peer.getInputStream();
            StringBuilder head = new StringBuilder();
            int next;
            while (head.indexOf("\r\n\r\n") < 0 && (next = in.read()) >= 0) head.append((char) next);
            String[] lines = head.toString().split("\r\n");
            int length = 0; String authorization = "";
            for (String line : lines) {
                String lower = line.toLowerCase(java.util.Locale.ROOT);
                if (lower.startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
                if (lower.startsWith("authorization:")) authorization = line.substring(14).trim();
            }
            for (int i = 0; i < length; i++) if (in.read() < 0) break;
            String request = lines[0].replace(" HTTP/1.1", "");
            requests.add(request);
            int code = 200; String json;
            if (request.endsWith("/auth/refresh")) {
                code = refreshAllowed ? 200 : 401;
                json = "{\"access_token\":\"renewed-access\",\"refresh_token\":\"renewed-refresh\"}";
            } else {
                if (!authorization.equals("Bearer " + accepted)) code = 401;
                json = "{\"account\":{\"student_id\":\"S1\"," + (request.startsWith("GET")
                        ? "\"status\":\"NONE\",\"email\":null}}"
                        : "\"status\":\"ACTIVE\",\"email\":\"student@example.invalid\"}}");
            }
            if (code != 200) json = "{}";
            peer.getOutputStream().write(("HTTP/1.1 " + code + " Fixture\r\nContent-Type: application/json\r\nContent-Length: "
                    + json.length() + "\r\nConnection: close\r\n\r\n" + json).getBytes("US-ASCII"));
        }
        @Override public void close() throws java.io.IOException { socket.close(); }
    }
    @Test public void mismatchedReturnedStatusOnLockIsNotAccepted() throws Exception {
        status = "ACTIVE"; launch();
        writeStatus = "ACTIVE";
        toggle().performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(dialog); assertTrue(dialog.isShowing());
        int before = patches;
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        until(() -> patches > before && (activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled()));
        assertEquals(1, patches);
        assertEquals(activity.getString(R.string.student_account_unknown), message());
        assertFalse(save().isEnabled());
        assertFalse(toggle().isEnabled());
        assertEquals(View.GONE, toggle().getVisibility());
    }
    @Test public void passwordWithLeadingOrTrailingSpacesIsRejectedWithoutSending() throws Exception {
        launch();
        credentials(" valid-password", " valid-password");
        submit();
        assertEquals(activity.getString(R.string.student_account_password_spaces),
                String.valueOf(field(R.id.studentAccountPassword).getError()));
        field(R.id.studentAccountPassword).setError(null);
        credentials("valid-password ", "valid-password ");
        submit();
        assertEquals(activity.getString(R.string.student_account_password_spaces),
                String.valueOf(field(R.id.studentAccountPassword).getError()));
        assertEquals(0, posts);
        assertEquals(0, patches);
    }
    @Test public void passwordFieldsAreMaskedByDefault() throws Exception {
        launch();
        assertFalse(showPassword().isChecked());
        assertTrue(field(R.id.studentAccountPassword).getTransformationMethod() instanceof PasswordTransformationMethod);
        assertTrue(field(R.id.studentAccountConfirmation).getTransformationMethod() instanceof PasswordTransformationMethod);
    }

    // ---- renders for visual review ----

    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void rendersLight() throws Exception { render(false); }
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) public void rendersNight() throws Exception { render(true); }

    private void reload() throws Exception {
        activity.findViewById(R.id.studentAccountRetry).performClick();
        until(() -> activity.isFinishing() || activity.findViewById(R.id.studentAccountRetry).isEnabled());
    }
    private static void collect(View view, List<TextView> out) {
        if (view.getVisibility() != View.VISIBLE) return;
        if (view instanceof TextView) out.add((TextView) view);
        if (view instanceof ViewGroup)
            for (int i = 0; i < ((ViewGroup) view).getChildCount(); i++) collect(((ViewGroup) view).getChildAt(i), out);
    }
    private void render(boolean night) throws Exception {
        RuntimeEnvironment.setQualifiers("w320dp-h800dp-" + (night ? "night" : "notnight") + "-xhdpi");
        AppCompatDelegate.setDefaultNightMode(night ? AppCompatDelegate.MODE_NIGHT_YES : AppCompatDelegate.MODE_NIGHT_NO);
        String folder = night ? "night" : "light";
        status = "NONE";
        launch();
        assertEquals(night ? Configuration.UI_MODE_NIGHT_YES : Configuration.UI_MODE_NIGHT_NO,
                activity.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK);
        assertEquals(activity.getString(R.string.student_account_none), message());
        save(folder, "account-none");

        status = "ACTIVE";
        reload();
        assertEquals(activity.getString(R.string.student_account_active), message());
        save(folder, "account-active");

        status = "DISABLED";
        reload();
        assertEquals(activity.getString(R.string.student_account_disabled), message());
        save(folder, "account-disabled");
    }
    private void save(String folderName, String name) throws Exception {
        float density = activity.getResources().getDisplayMetrics().density;
        int width = Math.round(320 * density), height = Math.round(800 * density);
        View screen = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        screen.layout(0, 0, width, height);
        List<TextView> visibleTexts = new ArrayList<>();
        collect(screen, visibleTexts);
        for (TextView view : visibleTexts) if (view.getLayout() != null && view.length() > 0)
            assertTrue(name + ": text cut off vertically: " + view.getText(), view.getHeight()
                    >= view.getLayout().getHeight() + view.getCompoundPaddingTop() + view.getCompoundPaddingBottom());
        File folder = new File("../artifacts/phase1/student-role-renders/" + folderName);
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        screen.draw(new Canvas(bitmap));
        try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
        }
        bitmap.recycle();
    }
}
