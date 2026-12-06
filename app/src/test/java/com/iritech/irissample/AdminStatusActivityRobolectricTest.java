package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.widget.*;
import androidx.appcompat.app.AlertDialog;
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
public class AdminStatusActivityRobolectricTest {
    static okhttp3.Interceptor transport;
    private Context context;
    private AndroidSyncPrefs prefs;
    private ActivityController<TestActivity> controller;
    private TestActivity activity;
    private volatile int posts;
    private volatile boolean active = true, malformed;
    public static class TestActivity extends AdminStatusActivity {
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
            if (chain.request().method().equals("POST")) { posts++; active = false; }
            String admin = "{\"admin_id\":\"teacher\",\"email\":\"teacher@example.invalid\",\"role\":\"ADMIN\",\"is_active\":" + active + "}";
            String json = malformed ? "{}" : chain.request().method().equals("POST")
                    ? "{\"admin\":" + admin + ",\"changed\":true}"
                    : "{\"items\":[" + admin + "],\"total\":1,\"limit\":100,\"offset\":0,\"count\":1}";
            return new Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200)
                    .message("fixture").body(ResponseBody.create(MediaType.parse("application/json"), json)).build();
        };
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        transport = null;
    }
    private void launch() {
        controller = Robolectric.buildActivity(TestActivity.class,
                AdminStatusActivity.intent(context).setClass(context, TestActivity.class));
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.setup(); activity = controller.get();
    }
    private void until(BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        do { Shadows.shadowOf(Looper.getMainLooper()).idle(); if (condition.getAsBoolean()) return; Thread.sleep(10); }
        while (System.nanoTime() < deadline);
        fail("Status operation did not finish");
    }
    private LinearLayout rows() { return activity.findViewById(R.id.adminStatusRows); }
    @Test public void displaysServerStatusAndRequiresReasonBeforeConfirmedChange() throws Exception {
        launch(); assertNotNull("Server account list must exist", rows());
        until(() -> rows().getChildCount() == 1);
        Button row = (Button) rows().getChildAt(0);
        assertTrue(row.getText().toString().contains("teacher@example.invalid"));
        row.performClick(); Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        assertEquals(0, posts); assertTrue(dialog.isShowing());
        ((EditText)dialog.findViewById(android.R.id.edit)).setText("Reviewed account");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        until(() -> posts == 1 && rows().getChildCount() == 1);
        assertTrue(((Button)rows().getChildAt(0)).getText().toString().contains(activity.getString(R.string.admin_status_inactive)));
    }
    @Test public void malformedDirectoryDoesNotOfferStatusChange() throws Exception {
        malformed = true; launch(); assertNotNull(rows());
        until(() -> ((Button)activity.findViewById(R.id.adminStatusReload)).isEnabled());
        assertEquals(0, rows().getChildCount());
        assertEquals(activity.getString(R.string.admin_status_unknown), ((TextView)activity.findViewById(R.id.adminStatusMessage)).getText().toString());
    }
    @Test public void changedIdentityClosesScreen() {
        launch(); prefs.setScopeSignature("scope-two"); controller.pause().resume();
        assertTrue(activity.isFinishing()); assertEquals(0, posts);
    }
}
