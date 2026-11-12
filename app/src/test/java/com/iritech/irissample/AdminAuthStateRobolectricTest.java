package com.iritech.irissample;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.Intent;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowActivity;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class AdminAuthStateRobolectricTest {
    private static final String EMAIL = "qa_state@example.invalid";

    @Before public void setUp() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        DatabaseHelper db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA Admin", "", "", "", null, ""));
        assertTrue(db.markFirstLoginComplete(EMAIL));
    }

    @After public void tearDown() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private MainActivity launch() {
        Intent intent = new Intent().putExtra("USER_ROLE", "SUPER_ADMIN").putExtra("USER_EMAIL", EMAIL);
        MainActivity activity = Robolectric.buildActivity(MainActivity.class, intent).setup().get();
        KeyguardManager keyguard = (KeyguardManager) activity.getSystemService(Activity.KEYGUARD_SERVICE);
        Shadows.shadowOf(keyguard).setIsDeviceSecure(true);
        android.hardware.biometrics.BiometricManager biometric =
                activity.getSystemService(android.hardware.biometrics.BiometricManager.class);
        ((org.robolectric.shadows.ShadowBiometricManager) org.robolectric.shadow.api.Shadow.extract(biometric))
                .setCanAuthenticate(false);
        return activity;
    }

    private ShadowActivity.IntentForResult nextCredentialRequest(MainActivity activity) {
        ShadowActivity.IntentForResult next;
        while ((next = Shadows.shadowOf(activity).getNextStartedActivityForResult()) != null) {
            if (next.requestCode == 6) return next;
        }
        return null;
    }

    @Test public void secureDeviceRequestsPinAndCancellationAllowsFreshAttempt() {
        MainActivity activity = launch();
        assertTrue(activity.findViewById(R.id.cardQuanLyAdmin).performClick());
        assertNotNull(nextCredentialRequest(activity));
        activity.onActivityResult(6, Activity.RESULT_CANCELED, null);
        assertTrue(activity.findViewById(R.id.cardQuanLyAdmin).performClick());
        assertNotNull(nextCredentialRequest(activity));
    }

    @Test public void unrelatedActivityResultNeverOpensAdmin() {
        MainActivity activity = launch();
        activity.onActivityResult(1234, Activity.RESULT_OK, null);
        Intent next;
        while ((next = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            assertTrue(next.getComponent() == null
                    || !AdminListActivity.class.getName().equals(next.getComponent().getClassName()));
        }
    }
}
