package com.iritech.irissample;

import android.app.AlertDialog;
import android.content.Intent;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class MockCheckinAccessRobolectricTest {
    private static final String ADMIN_EMAIL = "demo_qa@example.invalid";

    @Before public void setUp() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(RuntimeEnvironment.getApplication())
                .insertSuperAdmin(ADMIN_EMAIL, "test-only-password", "QA Admin", "", "", "", null, ""));
        AccessPolicy.signIn(ADMIN_EMAIL);
    }

    @After public void tearDown() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void directLaunchWithoutSuperAdminIdentityIsRejected() {
        MockCheckinActivity activity = Robolectric.buildActivity(MockCheckinActivity.class).setup().get();
        assertTrue(activity.isFinishing());
    }

    @Test public void superAdminMustConfirmRealAttendanceChanges() {
        Intent intent = new Intent().putExtra("USER_EMAIL", ADMIN_EMAIL);
        MockCheckinActivity activity = Robolectric.buildActivity(MockCheckinActivity.class, intent).setup().get();
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertTrue(((android.widget.TextView) dialog.findViewById(android.R.id.message))
                .getText().toString().contains("dữ liệu điểm danh thật"));
        assertFalse(activity.isFinishing());
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        assertTrue(activity.isFinishing());
    }
}
