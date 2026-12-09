package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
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
import org.robolectric.shadows.ShadowToast;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29, shadows = PasswordResetContextRobolectricTest.Api.class)
public class PasswordResetContextRobolectricTest {
    private static final String EMAIL = "recovery_scope@example.invalid";
    private static final String OTHER = "recovery_other@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;
    private final List<ActivityController<ResetPasswordActivity>> controllers = new ArrayList<>();

    @Implements(ApiClient.class) public static class Api {
        static final List<Pending> requests = new ArrayList<>();
        @Implementation protected static ApiService createPasswordReset(String serverUrl) {
            return (ApiService) Proxy.newProxyInstance(ApiService.class.getClassLoader(),
                    new Class<?>[]{ApiService.class}, (proxy, method, args) -> {
                        if (!method.getName().equals("resetPassword")) throw new AssertionError(method.getName());
                        Pending pending = new Pending();
                        requests.add(pending);
                        return pending.call;
                    });
        }
    }

    /** Deliberately delivers even after cancellation to exercise a racing network callback. */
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
    }

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        AccessPolicy.signOut();
        StudentSession.clear();
        Api.requests.clear();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL, "old-test-only", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        assertTrue(db.insertSuperAdmin(OTHER, "other-test-only", "QA", "", "", "", null, ""));
        AccessPolicy.signOut();
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true);
        prefs.setServerUrl("https://recovery.example.invalid/");
        prefs.setServerAccountId("qa-account");
        prefs.setScopeSignature("qa-scope");
    }

    @After public void tearDown() {
        for (ActivityController<ResetPasswordActivity> controller : controllers) {
            if (!controller.get().isDestroyed()) controller.pause().stop().destroy();
        }
        AccessPolicy.signOut();
        StudentSession.clear();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private Intent intent(String email) {
        return new Intent(context, ResetPasswordActivity.class).putExtra("server_reset", true)
                .putExtra("email", email).putExtra("token", "test-only-code");
    }
    private ActivityController<ResetPasswordActivity> open() {
        ActivityController<ResetPasswordActivity> controller = Robolectric.buildActivity(
                ResetPasswordActivity.class, intent(EMAIL)).setup();
        controllers.add(controller);
        return controller;
    }
    private void submit(ResetPasswordActivity activity) {
        ((EditText) activity.findViewById(R.id.editTextNewPassword)).setText("new-test-only");
        ((EditText) activity.findViewById(R.id.editTextConfirmPassword)).setText("new-test-only");
        activity.findViewById(R.id.buttonResetPassword).performClick();
    }
    private void unchanged() {
        assertTrue(db.verifyAdminPassword(EMAIL, "old-test-only"));
        assertTrue(db.verifyAdminPassword(OTHER, "other-test-only"));
    }

    @Test public void changedServerBeforeSubmitDoesNotSendReset() {
        ResetPasswordActivity activity = open().get();
        prefs.setServerUrl("https://different.example.invalid/");
        submit(activity);
        assertTrue(Api.requests.isEmpty());
        assertTrue(activity.isFinishing());
        unchanged();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void changedModeDoesNotFallBackToLocalReset() {
        ResetPasswordActivity activity = open().get();
        prefs.setServerMode(false);
        submit(activity);
        assertTrue(Api.requests.isEmpty());
        assertTrue(activity.isFinishing());
        unchanged();
    }
    @Test public void lateSuccessAfterServerChangeDoesNotTouchCacheOrNavigate() {
        ResetPasswordActivity activity = open().get();
        submit(activity);
        prefs.setServerUrl("https://different.example.invalid/");
        Api.requests.get(0).succeed();
        unchanged();
        assertTrue(activity.isFinishing());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void lateSuccessDoesNotReplaceNewlySignedInSession() {
        ResetPasswordActivity activity = open().get();
        submit(activity);
        AccessPolicy.signIn(OTHER);
        Api.requests.get(0).succeed();
        unchanged();
        assertEquals(OTHER, AccessPolicy.email());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void newIntentInvalidatesOldRequestAndRecipient() {
        ActivityController<ResetPasswordActivity> controller = open();
        submit(controller.get());
        Pending old = Api.requests.get(0);
        controller.newIntent(intent(OTHER));
        assertTrue(old.cancelled);
        old.succeed();
        unchanged();
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());
        submit(controller.get());
        Api.requests.get(1).succeed();
        assertTrue(db.verifyAdminPassword(EMAIL, "old-test-only"));
        assertTrue(db.verifyAdminPassword(OTHER, "other-test-only"));
    }
    @Test public void recreationKeepsOriginalScope() {
        ActivityController<ResetPasswordActivity> original = open();
        Bundle state = new Bundle();
        original.pause().saveInstanceState(state).stop().destroy();
        prefs.setScopeSignature("different-scope");
        ActivityController<ResetPasswordActivity> restored = Robolectric.buildActivity(
                ResetPasswordActivity.class, intent(EMAIL)).create(state);
        controllers.add(restored);
        assertTrue(restored.get().isFinishing());
        assertTrue(Api.requests.isEmpty());
        unchanged();
    }
    @Test public void unchangedUnauthenticatedContextNavigatesWithoutChangingLocalCache() {
        ResetPasswordActivity activity = open().get();
        submit(activity);
        Api.requests.get(0).succeed();
        assertTrue(db.verifyAdminPassword(EMAIL, "old-test-only"));
        assertTrue(db.verifyAdminPassword(OTHER, "other-test-only"));
        assertEquals(LoginActivity.class.getName(), Shadows.shadowOf(activity)
                .getNextStartedActivity().getComponent().getClassName());
    }
    @Test public void remoteSuccessDoesNotWriteLocalCache() {
        ResetPasswordActivity activity = open().get();
        db.getWritableDatabase().execSQL("CREATE TRIGGER reject_reset_cache BEFORE UPDATE OF password ON admin "
                + "BEGIN SELECT RAISE(ABORT, 'isolated cache failure'); END");
        submit(activity);
        Api.requests.get(0).succeed();
        unchanged();
        assertEquals("Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại.", ShadowToast.getTextOfLatestToast());
        assertEquals(LoginActivity.class.getName(), Shadows.shadowOf(activity)
                .getNextStartedActivity().getComponent().getClassName());
    }
}
