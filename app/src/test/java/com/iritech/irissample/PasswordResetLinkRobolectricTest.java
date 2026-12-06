package com.iritech.irissample;

import android.content.Intent;
import android.net.Uri;
import android.view.View;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class PasswordResetLinkRobolectricTest {
    private static final String EMAIL = "reset_qa@example.invalid";
    private PasswordResetHelper resetHelper;

    @Before public void setUp() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        DatabaseHelper db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA Admin", "", "", "", null, ""));
        resetHelper = new PasswordResetHelper(db);
    }

    @After public void tearDown() {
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
}
