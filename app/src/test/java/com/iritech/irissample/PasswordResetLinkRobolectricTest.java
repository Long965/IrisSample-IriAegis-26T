package com.iritech.irissample;

import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;
import com.google.android.material.textfield.TextInputLayout;
import com.google.gson.JsonParser;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import okio.BufferedSource;
import okio.Okio;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowToast;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, application = Application.class)
public class PasswordResetLinkRobolectricTest {
    private static final String EMAIL = "reset_qa@example.invalid";
    private static final String OLD_PASSWORD = "test-only-password";
    private static final String NEW_PASSWORD = "new-test-password";
    private static final String ACCEPTED_MESSAGE = "Nếu email tồn tại trong hệ thống, hướng dẫn đặt lại mật khẩu sẽ được gửi.";
    private DatabaseHelper db;
    private PasswordResetHelper resetHelper;
    private ServerSocket server;
    private ExecutorService serverWorker;
    private Future<?> serverTask;
    private final Queue<Request> requests = new ConcurrentLinkedQueue<>();
    private final Queue<Reply> replies = new ConcurrentLinkedQueue<>();

    @Before public void setUp() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, OLD_PASSWORD, "QA Admin", "", "", "", null, ""));
        resetHelper = new PasswordResetHelper(db);
    }

    @After public void tearDown() throws IOException {
        if (server != null) server.close();
        if (serverWorker != null) serverWorker.shutdownNow();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void invalidLinkDoesNotRevokeValidResetLink() {
        String validToken = resetHelper.createPasswordResetToken(EMAIL);
        assertNotNull(validToken);
        Intent invalidLink = new Intent(Intent.ACTION_VIEW,
                Uri.parse("irissample://reset-password?email=" + EMAIL + "&token=wrong"));

        Robolectric.buildActivity(ResetPasswordActivity.class, invalidLink).setup();

        assertTrue(resetHelper.isResetTokenValid(EMAIL, validToken));
    }

    @Test public void unavailableIrisResetExplainsLimitationWithoutReplacingEmailToken() {
        String validToken = resetHelper.createPasswordResetToken(EMAIL);
        ForgotPasswordActivity activity = Robolectric.buildActivity(ForgotPasswordActivity.class).setup().get();

        activity.findViewById(R.id.buttonResetWithIris).performClick();

        TextView error = activity.findViewById(R.id.textViewError);
        assertEquals(View.VISIBLE, error.getVisibility());
        assertTrue(error.getText().toString().contains("chưa khả dụng"));
        assertTrue(resetHelper.isResetTokenValid(EMAIL, validToken));
        assertNull(org.robolectric.Shadows.shadowOf(activity).getNextStartedActivity());
        assertNull(org.robolectric.Shadows.shadowOf(activity).getLastRequestedPermission());
    }

    @Test public void localEmailUnavailableDoesNotAdvertiseWorkingIrisReset() {
        ForgotPasswordActivity activity = Robolectric.buildActivity(ForgotPasswordActivity.class).setup().get();
        ((android.widget.EditText) activity.findViewById(R.id.editTextEmail)).setText(EMAIL);

        activity.findViewById(R.id.buttonSendResetLink).performClick();

        TextView error = activity.findViewById(R.id.textViewError);
        assertEquals(View.VISIBLE, error.getVisibility());
        assertTrue(error.getText().toString().contains("chưa khả dụng"));
        assertFalse(error.getText().toString().contains("đã đăng ký"));
    }
    @Test public void serverSendsOnlyContractRequestsAndValidatesTokenAtPasswordSubmission() throws Exception {
        ForgotPasswordActivity forgot = startServerFlow();
        View send = forgot.findViewById(R.id.buttonSendResetLink);
        View progress = forgot.findViewById(R.id.progressBar);
        EditText email = forgot.findViewById(R.id.editTextEmail);
        EditText token = forgot.findViewById(R.id.editTextResetCode);
        View next = forgot.findViewById(R.id.buttonVerifyResetCode);

        send.performClick();
        email.setText("invalid-email");
        send.performClick();
        assertNotNull(((TextInputLayout) forgot.findViewById(R.id.tilEmail)).getError());
        assertTrue(requests.isEmpty());

        email.setText(EMAIL);
        replies.add(new Reply(200, "{\"message\":\"Fixture accepted\"}"));
        send.performClick();
        assertEquals(View.VISIBLE, progress.getVisibility());
        assertFalse(email.isEnabled());
        send.performClick();
        awaitEnabled(send);
        assertEquals(View.GONE, progress.getVisibility());
        assertEquals(View.VISIBLE, token.getVisibility());
        assertEquals(ACCEPTED_MESSAGE, ShadowToast.getTextOfLatestToast());
        assertRequest("forgot-password", "{\"email\":\"" + EMAIL + "\"}");

        token.setText("https://email.example.invalid/reset?token=one&token=two");
        next.performClick();
        assertNotNull(token.getError());
        token.setText("https://email.example.invalid/reset?email=other%40example.invalid&token=one");
        next.performClick();
        assertNull(Shadows.shadowOf(forgot).getNextStartedActivity());
        token.setText("https://email.example.invalid/reset?email=reset_qa%40example.invalid&token=opaque%2B%2F%3D");
        next.performClick();
        next.performClick();
        Intent resetIntent = Shadows.shadowOf(forgot).getNextStartedActivity();
        assertNotNull(resetIntent);
        assertEquals("opaque+/=", resetIntent.getStringExtra("token"));
        assertNull(Shadows.shadowOf(forgot).getNextStartedActivity());
        assertTrue(requests.isEmpty());

        ResetPasswordActivity reset = Robolectric.buildActivity(ResetPasswordActivity.class, resetIntent).setup().get();
        EditText newPassword = reset.findViewById(R.id.editTextNewPassword);
        EditText confirm = reset.findViewById(R.id.editTextConfirmPassword);
        View submit = reset.findViewById(R.id.buttonResetPassword);
        newPassword.setText("short");
        confirm.setText("short");
        submit.performClick();
        assertNotNull(((TextInputLayout) reset.findViewById(R.id.tilNewPassword)).getError());
        newPassword.setText(NEW_PASSWORD);
        submit.performClick();
        assertNotNull(((TextInputLayout) reset.findViewById(R.id.tilConfirmPassword)).getError());
        assertTrue(requests.isEmpty());
        confirm.setText(NEW_PASSWORD);

        String body = "{\"email\":\"" + EMAIL + "\",\"token\":\"opaque+/=\",\"new_password\":\""
                + NEW_PASSWORD + "\",\"confirm_password\":\"" + NEW_PASSWORD + "\"}";
        replies.add(error(400, "INVALID_RESET_TOKEN"));
        submit.performClick();
        assertFalse(submit.isEnabled());
        submit.performClick();
        awaitEnabled(submit);
        assertTrue(((TextView) reset.findViewById(R.id.textViewError)).getText().toString().contains("đã được sử dụng"));
        assertNull(Shadows.shadowOf(reset).getNextStartedActivity());
        assertRequest("reset-password", body);

        replies.add(new Reply(200, "{\"message\":\"Fixture reset\"}"));
        submit.performClick();
        awaitEnabled(submit);
        assertRequest("reset-password", body);
        assertEquals(LoginActivity.class.getName(), Shadows.shadowOf(reset).getNextStartedActivity().getComponent().getClassName());
        assertTrue(db.verifyAdminPassword(EMAIL, OLD_PASSWORD));
        assertTrue(requests.isEmpty());
    }

    @Test public void serverRequestFailureResendAndDifferentEmailKeepGenericFeedback() throws Exception {
        ForgotPasswordActivity forgot = startServerFlow();
        View send = forgot.findViewById(R.id.buttonSendResetLink);
        EditText email = forgot.findViewById(R.id.editTextEmail);
        EditText token = forgot.findViewById(R.id.editTextResetCode);

        email.setText(EMAIL);
        replies.add(error(503, "RESET_REQUEST_FAILED"));
        send.performClick();
        awaitEnabled(send);
        assertEquals(View.GONE, token.getVisibility());
        assertTrue(((TextView) forgot.findViewById(R.id.textViewError)).getText().toString().contains("chưa thể gửi email"));
        assertRequest("forgot-password", "{\"email\":\"" + EMAIL + "\"}");

        replies.add(new Reply(200, "{\"message\":\"Fixture accepted\"}"));
        send.performClick();
        awaitEnabled(send);
        assertEquals(ACCEPTED_MESSAGE, ShadowToast.getTextOfLatestToast());
        assertRequest("forgot-password", "{\"email\":\"" + EMAIL + "\"}");

        replies.add(new Reply(200, "{\"message\":\"Fixture accepted again\"}"));
        send.performClick();
        awaitEnabled(send);
        assertRequest("forgot-password", "{\"email\":\"" + EMAIL + "\"}");

        String other = "unknown@example.invalid";
        email.setText(other);
        assertEquals(View.GONE, token.getVisibility());
        replies.add(new Reply(200, "{\"message\":\"Fixture uses different wording\"}"));
        send.performClick();
        awaitEnabled(send);
        assertEquals(ACCEPTED_MESSAGE, ShadowToast.getTextOfLatestToast());
        assertRequest("forgot-password", "{\"email\":\"" + other + "\"}");
        token.setText("opaque-Token_7abC");
        forgot.findViewById(R.id.buttonVerifyResetCode).performClick();
        assertEquals("opaque-Token_7abC", Shadows.shadowOf(forgot).getNextStartedActivity().getStringExtra("token"));
        assertTrue(requests.isEmpty());
    }

    private ForgotPasswordActivity startServerFlow() throws IOException {
        server = new ServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        serverWorker = Executors.newSingleThreadExecutor();
        serverTask = serverWorker.submit(() -> {
            while (!server.isClosed()) replyToRequest();
            return null;
        });
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true);
        prefs.setAuthToken("unrelated-test-session");
        prefs.setServerUrl("http://127.0.0.1:" + server.getLocalPort() + "/api/v1");
        return Robolectric.buildActivity(ForgotPasswordActivity.class).setup().get();
    }

    private void replyToRequest() throws IOException {
        try (Socket socket = server.accept()) {
            socket.setSoTimeout(5000);
            BufferedSource source = Okio.buffer(Okio.source(socket));
            String[] requestLine = source.readUtf8LineStrict().split(" ", 3);
            int length = 0;
            String authorization = null;
            for (String header = source.readUtf8LineStrict(); !header.isEmpty(); header = source.readUtf8LineStrict()) {
                int delimiter = header.indexOf(':');
                String name = header.substring(0, delimiter);
                String value = header.substring(delimiter + 1).trim();
                if (name.equalsIgnoreCase("Content-Length")) length = Integer.parseInt(value);
                if (name.equalsIgnoreCase("Authorization")) authorization = value;
            }
            requests.add(new Request(requestLine[0], requestLine[1], authorization, source.readUtf8(length)));
            Reply reply = replies.poll();
            if (reply == null) reply = error(500, "UNEXPECTED_TEST_REQUEST");
            byte[] bytes = reply.body().getBytes(StandardCharsets.UTF_8);
            String headers = "HTTP/1.1 " + reply.status() + " Test response\r\nContent-Type: application/json\r\n"
                    + "Content-Length: " + bytes.length + "\r\nConnection: close\r\n\r\n";
            socket.getOutputStream().write(headers.getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().write(bytes);
        }
    }

    private void awaitEnabled(View button) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (!button.isEnabled() && System.nanoTime() < deadline) {
            if (serverTask.isDone()) serverTask.get();
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertTrue("Request did not complete", button.isEnabled());
    }

    private void assertRequest(String operation, String json) {
        Request request = requests.poll();
        assertNotNull(request);
        assertEquals("POST", request.method());
        assertEquals("/api/v1/auth/" + operation, request.path());
        assertNull(request.authorization());
        JsonParser parser = new JsonParser();
        assertEquals(parser.parse(json), parser.parse(request.body()));
    }

    private static Reply error(int status, String code) {
        return new Reply(status, "{\"error\":{\"code\":\"" + code + "\",\"message\":\"Fixture error\"}}");
    }

    private record Reply(int status, String body) { }
    private record Request(String method, String path, String authorization, String body) { }
}
