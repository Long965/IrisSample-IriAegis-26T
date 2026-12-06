package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import com.google.android.material.textfield.TextInputLayout;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Isolated SQLite registration, with only ancillary service launches mocked. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {AdminRegistrationCompletionRobolectricTest.Scheduler.class,
        AdminRegistrationCompletionRobolectricTest.Mail.class})
public class AdminRegistrationCompletionRobolectricTest {
    private static final String SUPER = "registration-super@example.invalid";
    private static final String NEW = "registration-new@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private RegisterAdminActivity screen;

    @Implements(SyncWorkScheduler.class) public static class Scheduler {
        static boolean fail;
        static int calls;
        @Implementation protected static void triggerSyncIfServerMode(Context context) {
            calls++;
            if (fail) throw new IllegalStateException("synthetic scheduler failure");
        }
    }
    @Implements(EmailService.class) public static class Mail {
        static boolean fail;
        static int calls;
        @Implementation protected static void sendAccountNotification(Context context, String event,
                String recipient, String name, String details) {
            calls++;
            if (fail) throw new IllegalStateException("synthetic notification failure");
        }
    }

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        Scheduler.fail = false; Scheduler.calls = 0; Mail.fail = false; Mail.calls = 0;
        db = DatabaseHelper.getInstance(context);
    }
    @After public void cleanup() {
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }

    private void prepare(boolean bootstrap) throws Exception {
        if (!bootstrap) {
            assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
            AccessPolicy.signIn(SUPER);
        }
        // Avoid unrelated hardware permissions/folder initialization in onCreate.
        screen = Robolectric.buildActivity(RegisterAdminActivity.class).get();
        set("dbHelper", db); set("isCreatingSuperAdmin", bootstrap);
        set("superAdminEmail", SUPER);
        set("screenIdentity", ExistingStudentEnrollmentRepository.identity(context));
        for (String name : new String[]{"editTextEmail", "editTextPassword", "editTextConfirmPassword",
                "editTextFullName", "editTextAdminCode", "editTextDob", "editTextPhone", "editTextDescription"}) {
            EditText input = new EditText(screen);
            input.setText(name.equals("editTextEmail") ? NEW : name.contains("Password") ? "test-only-password"
                    : name.equals("editTextFullName") ? "Synthetic QA" : name.equals("editTextAdminCode") ? "GV123456789" : "");
            set(name, input);
        }
        for (String name : new String[]{"tilEmail", "tilPassword", "tilConfirmPassword", "tilFullName"})
            set(name, new TextInputLayout(screen));
        set("textViewError", new TextView(screen));
        Spinner gender = new Spinner(screen);
        gender.setAdapter(new ArrayAdapter<>(screen, android.R.layout.simple_spinner_item, new String[]{"Nam"}));
        set("spinnerGender", gender);
    }
    private void set(String name, Object value) throws Exception {
        Field field = RegisterAdminActivity.class.getDeclaredField(name); field.setAccessible(true); field.set(screen, value);
    }
    private void register() throws Exception {
        Method method = RegisterAdminActivity.class.getDeclaredMethod("attemptRegister");
        method.setAccessible(true); method.invoke(screen);
        assertNotNull(db.getAdminIdByEmail(NEW));
        assertTrue(screen.isFinishing());
    }
    @Test public void schedulerFailureStillFinishesCreatedAdminAndAttemptsNotification() throws Exception {
        prepare(false); Scheduler.fail = true; register();
        assertEquals("ADMIN", db.getRoleByAdminId(db.getAdminIdByEmail(NEW)));
        assertEquals(1, Scheduler.calls); assertEquals(1, Mail.calls);
    }
    @Test public void notificationFailureStillFinishesCreatedAdmin() throws Exception {
        prepare(false); Mail.fail = true; register();
        assertEquals(1, Scheduler.calls); assertEquals(1, Mail.calls);
    }
    @Test public void schedulerFailureStillReturnsBootstrapToLoginWithoutMail() throws Exception {
        prepare(true); Scheduler.fail = true; register();
        assertEquals("SUPER_ADMIN", db.getRoleByAdminId(db.getAdminIdByEmail(NEW)));
        Intent next = Shadows.shadowOf(screen).getNextStartedActivity();
        assertNotNull(next); assertEquals(LoginActivity.class.getName(), next.getComponent().getClassName());
        assertEquals(1, Scheduler.calls); assertEquals(0, Mail.calls);
    }

    private void rejectStaleRegistration() throws Exception {
        Method method = RegisterAdminActivity.class.getDeclaredMethod("attemptRegister");
        method.setAccessible(true); method.invoke(screen);
        assertNull(db.getAdminIdByEmail(NEW));
        assertEquals(0, Scheduler.calls); assertEquals(0, Mail.calls);
        assertTrue(screen.isFinishing());
    }
    @Test public void anotherSuperCannotReuseOriginalRegistration() throws Exception {
        prepare(false);
        String replacement = "replacement-super@example.invalid";
        assertTrue(db.insertSuperAdmin(replacement, "test-only-password", "Replacement QA", "", "", "", null, ""));
        AccessPolicy.signIn(replacement);
        rejectStaleRegistration();
    }
    @Test public void changedScopeCannotReuseOriginalRegistration() throws Exception {
        prepare(false); new AndroidSyncPrefs(context).setScopeSignature("changed-synthetic-scope");
        rejectStaleRegistration();
    }
    @Test public void changedServerCannotReuseOriginalRegistration() throws Exception {
        prepare(false); new AndroidSyncPrefs(context).setServerUrl("https://changed.example.invalid");
        rejectStaleRegistration();
    }
    @Test public void changedAccountCannotReuseOriginalRegistration() throws Exception {
        prepare(false); new AndroidSyncPrefs(context).setServerAccountId("changed-synthetic-account");
        rejectStaleRegistration();
    }
    @Test public void pendingTransitionCannotReuseOriginalRegistration() throws Exception {
        prepare(false); new AndroidSyncPrefs(context).setAccountTransitionPending(true);
        rejectStaleRegistration();
    }
    @Test public void invalidScopeCannotReuseOriginalRegistration() throws Exception {
        prepare(false); new AndroidSyncPrefs(context).setScopeInvalid(true);
        rejectStaleRegistration();
    }
    @Test public void loggedOutSessionCannotReuseOriginalRegistration() throws Exception {
        prepare(false); AccessPolicy.signOut(); rejectStaleRegistration();
    }
    @Test public void bootstrapCannotFollowScopeChange() throws Exception {
        prepare(true); new AndroidSyncPrefs(context).setScopeSignature("changed-synthetic-scope");
        rejectStaleRegistration();
    }
    @Test public void bootstrapCannotFollowServerModeChange() throws Exception {
        prepare(true); new AndroidSyncPrefs(context).setServerMode(true);
        rejectStaleRegistration();
    }
    @Test public void bootstrapCannotCreateSecondSuperAfterAnotherFormWins() throws Exception {
        prepare(true);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Other bootstrap QA", "", "", "", null, ""));
        rejectStaleRegistration();
    }
    @Test public void recreationRetainsOriginalScopeAndRejectsChangedScopeBeforeInitialization() throws Exception {
        prepare(false);
        // Initialize the real saved-state lifecycle through the early-denial path,
        // without requesting SDK permissions or touching external storage.
        screen = Robolectric.buildActivity(RegisterAdminActivity.class).create(new Bundle()).get();
        set("screenIdentity", ExistingStudentEnrollmentRepository.identity(context));
        Bundle saved = new Bundle(); screen.onSaveInstanceState(saved);
        new AndroidSyncPrefs(context).setScopeSignature("changed-synthetic-scope");
        RegisterAdminActivity recreated = Robolectric.buildActivity(RegisterAdminActivity.class,
                new Intent(context, RegisterAdminActivity.class).putExtra("SUPER_ADMIN_EMAIL", SUPER))
                .create(saved).get();
        assertTrue(recreated.isFinishing());
        assertNull(db.getAdminIdByEmail(NEW));
    }
    @Test public void recreationWithoutOriginalIdentityFailsClosed() throws Exception {
        prepare(false);
        RegisterAdminActivity recreated = Robolectric.buildActivity(RegisterAdminActivity.class,
                new Intent(context, RegisterAdminActivity.class).putExtra("SUPER_ADMIN_EMAIL", SUPER))
                .create(new Bundle()).get();
        assertTrue(recreated.isFinishing());
        assertNull(db.getAdminIdByEmail(NEW));
    }

    @Test public void irisUnavailableDialogCannotMarkNewAdminEnrolled() throws Exception {
        prepare(false);
        org.robolectric.shadows.ShadowBuild.setFingerprint("generic/test-only");
        TextView status = new TextView(screen); set("textViewIrisStatus", status);
        set("buttonEnrollIris", new Button(screen));
        Method enroll = RegisterAdminActivity.class.getDeclaredMethod("enrollIrisForAdmin");
        enroll.setAccessible(true); enroll.invoke(screen);
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        register();
        assertFalse("No verified Iris template was captured", db.hasAdminEnrolledIris(NEW));
        assertFalse(status.getText().toString().contains("Đã ghi danh"));
    }

    @Test public void irisUnavailableIsExplicitForOtherBuildsToo() throws Exception {
        prepare(false);
        org.robolectric.shadows.ShadowBuild.setFingerprint("test-only/vendor-build");
        org.robolectric.shadows.ShadowBuild.setModel("Synthetic QA");
        org.robolectric.shadows.ShadowBuild.setHardware("synthetic-qa");
        set("textViewIrisStatus", new TextView(screen)); set("buttonEnrollIris", new Button(screen));
        Method enroll = RegisterAdminActivity.class.getDeclaredMethod("enrollIrisForAdmin");
        enroll.setAccessible(true); enroll.invoke(screen);
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("Unavailable SDK must not silently do nothing", dialog);
        register();
        assertFalse(db.hasAdminEnrolledIris(NEW));
    }
}
