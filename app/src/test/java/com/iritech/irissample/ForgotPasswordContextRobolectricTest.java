package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.EditText;
import com.google.gson.JsonObject;
import com.iritech.irissample.network.ApiClient;
import com.iritech.irissample.network.ApiService;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.Implements;
import static org.junit.Assert.*;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, shadows = ForgotPasswordContextRobolectricTest.Api.class)
public class ForgotPasswordContextRobolectricTest {
    private Context context;
    private AndroidSyncPrefs prefs;
    private final List<ActivityController<ForgotPasswordActivity>> controllers = new ArrayList<>();

    @Implements(ApiClient.class) public static class Api {
        static final List<Pending> requests = new ArrayList<>();
        @Implementation protected static ApiService createPasswordReset(String serverUrl) {
            return (ApiService) Proxy.newProxyInstance(ApiService.class.getClassLoader(),
                    new Class<?>[]{ApiService.class}, (proxy, method, args) -> {
                        if (!method.getName().equals("requestPasswordReset")) {
                            throw new AssertionError(method.getName());
                        }
                        Pending pending = new Pending();
                        requests.add(pending);
                        return pending.call;
                    });
        }
    }

    /** Cancellation may race a response already queued on the UI thread. */
    static final class Pending {
        Callback<JsonObject> callback;
        boolean cancelled;
        @SuppressWarnings("unchecked") final Call<JsonObject> call = (Call<JsonObject>) Proxy.newProxyInstance(
                Call.class.getClassLoader(), new Class<?>[]{Call.class}, (proxy, method, args) -> {
                    switch (method.getName()) {
                        case "enqueue": callback = (Callback<JsonObject>) args[0]; return null;
                        case "cancel": cancelled = true; return null;
                        case "isCanceled": return cancelled;
                        default: throw new AssertionError(method.getName());
                    }
                });
        void succeed() {
            JsonObject body = new JsonObject();
            body.addProperty("message", "Synthetic success");
            callback.onResponse(call, Response.success(body));
        }
        void fail() { callback.onFailure(call, new java.io.IOException("isolated test failure")); }
    }

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        AccessPolicy.signOut();
        StudentSession.clear();
        Api.requests.clear();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true);
        prefs.setServerUrl("https://recovery.example.invalid/");
        prefs.setServerAccountId("qa-account");
        prefs.setScopeSignature("qa-scope");
    }

    @After public void tearDown() {
        for (ActivityController<ForgotPasswordActivity> controller : controllers) {
            if (!controller.get().isDestroyed()) controller.pause().stop().destroy();
        }
        AccessPolicy.signOut();
        StudentSession.clear();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private ActivityController<ForgotPasswordActivity> open() {
        ActivityController<ForgotPasswordActivity> controller = Robolectric.buildActivity(
                ForgotPasswordActivity.class).setup();
        controllers.add(controller);
        ((EditText) controller.get().findViewById(R.id.editTextEmail)).setText("recovery@example.invalid");
        ((EditText) controller.get().findViewById(R.id.editTextResetCode)).setText("test-code");
        return controller;
    }
    private void send(ForgotPasswordActivity activity) {
        activity.findViewById(R.id.buttonSendResetLink).performClick();
    }
    private void verify(ForgotPasswordActivity activity) {
        activity.findViewById(R.id.buttonVerifyResetCode).performClick();
    }
    private void noNavigation(ForgotPasswordActivity activity) {
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void changedServerBeforeRequestSendsNothing() {
        ForgotPasswordActivity activity = open().get();
        prefs.setServerUrl("https://other.example.invalid/");
        send(activity);
        assertTrue(Api.requests.isEmpty());
        assertTrue(activity.isFinishing());
    }
    @Test public void lateRequestAfterModeChangeDoesNotRevealCodeForm() {
        ForgotPasswordActivity activity = open().get();
        send(activity);
        prefs.setServerMode(false);
        Api.requests.get(0).succeed();
        assertTrue(activity.isFinishing());
        assertNotEquals(View.VISIBLE, activity.findViewById(R.id.buttonVerifyResetCode).getVisibility());
        noNavigation(activity);
    }
    @Test public void lateVerificationDoesNotReplaceNewSession() {
        ForgotPasswordActivity activity = open().get();
        send(activity);
        Api.requests.get(0).succeed();
        ((EditText) activity.findViewById(R.id.editTextResetCode)).setText("test-code");
        AccessPolicy.signIn("another@example.invalid");
        verify(activity);
        noNavigation(activity);
        assertTrue(activity.isFinishing());
        assertEquals("another@example.invalid", AccessPolicy.email());
    }
    @Test public void emailEditInvalidatesOldRequestEvenIfItsFailureArrives() {
        ForgotPasswordActivity activity = open().get();
        send(activity);
        Pending old = Api.requests.get(0);
        ((EditText) activity.findViewById(R.id.editTextEmail)).setText("other@example.invalid");
        assertTrue(old.cancelled);
        old.fail();
        assertNotEquals(View.VISIBLE, activity.findViewById(R.id.textViewError).getVisibility());
        send(activity);
        Api.requests.get(1).succeed();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.buttonVerifyResetCode).getVisibility());
    }
    @Test public void editedCodeIsPassedLocallyWithoutVerificationRequest() {
        ForgotPasswordActivity activity = open().get();
        send(activity);
        Api.requests.get(0).succeed();
        ((EditText) activity.findViewById(R.id.editTextResetCode)).setText("replacement-code");
        verify(activity);
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals("replacement-code", next.getStringExtra("token"));
        assertEquals(1, Api.requests.size());
        assertTrue(PasswordRecoveryContext.matches(context, next.getBundleExtra("password_recovery_context")));
    }
    @Test public void destroyedScreenIgnoresQueuedResponse() {
        ActivityController<ForgotPasswordActivity> controller = open();
        send(controller.get());
        Pending old = Api.requests.get(0);
        controller.pause().stop().destroy();
        assertTrue(old.cancelled);
        old.succeed();
        noNavigation(controller.get());
    }
    @Test public void recreationPreservesOriginalScope() {
        ActivityController<ForgotPasswordActivity> original = open();
        send(original.get());
        Bundle state = new Bundle();
        original.pause().saveInstanceState(state).stop().destroy();
        prefs.setScopeSignature("different-scope");
        ActivityController<ForgotPasswordActivity> restored = Robolectric.buildActivity(
                ForgotPasswordActivity.class).create(state);
        controllers.add(restored);
        assertTrue(restored.get().isFinishing());
        assertTrue(Api.requests.get(0).cancelled);
    }
    @Test public void launchGapCannotRebaseResetOntoDifferentServer() {
        ForgotPasswordActivity activity = open().get();
        send(activity);
        Api.requests.get(0).succeed();
        ((EditText) activity.findViewById(R.id.editTextResetCode)).setText("test-code");
        verify(activity);
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ResetPasswordActivity.class.getName(), next.getComponent().getClassName());
        prefs.setServerUrl("https://other.example.invalid/");
        ActivityController<ResetPasswordActivity> reset = Robolectric.buildActivity(ResetPasswordActivity.class, next).create();
        assertTrue(reset.get().isFinishing());
        reset.destroy();
    }
    @Test public void unchangedVerificationKeepsRecipientAndStartsResetOnlyOnce() {
        ForgotPasswordActivity activity = open().get();
        send(activity);
        Api.requests.get(0).succeed();
        ((EditText) activity.findViewById(R.id.editTextResetCode)).setText("test-code");
        verify(activity);
        Intent next = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals("recovery@example.invalid", next.getStringExtra("email"));
        assertTrue(next.getBooleanExtra("server_reset", false));
        verify(activity);
        noNavigation(activity);
        assertEquals(1, Api.requests.size());
    }
}
