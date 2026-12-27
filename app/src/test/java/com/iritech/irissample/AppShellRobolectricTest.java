package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.view.View;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Home tabs and the teacher / super admin difference in the app shell. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AppShellRobolectricTest {
    private static final String SUPER = "shell_super_qa@example.invalid";
    private static final String TEACHER = "shell_teacher_qa@example.invalid";
    private Context context;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        DatabaseHelper db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "QA Admin", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "QA Teacher", "", "", "", null, "", "QA01"));
    }

    @After public void tearDown() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @Test public void superAdminSeesManagementOnHomeAndBackupInMeTab() {
        MainActivity home = home(SUPER).get();
        assertEquals(View.GONE, home.findViewById(R.id.tabMe).getVisibility());
        View management = home.findViewById(R.id.cardQuanLyAdmin);
        View today = home.findViewById(R.id.tabHome);
        View me = home.findViewById(R.id.tabMe);
        assertNull(me.findViewById(R.id.cardQuanLyAdmin));
        assertSame(management, today.findViewById(R.id.cardQuanLyAdmin));
        assertNull(today.findViewById(R.id.openSyncCenter));
        assertNotNull(me.findViewById(R.id.openSyncCenter));
        assertNull(today.findViewById(R.id.openSchedule));
        assertNotNull(me.findViewById(R.id.openSchedule));
        assertNull(me.findViewById(R.id.switchSchedule));
        assertNull(me.findViewById(R.id.scheduleLeadRow));
        assertNotNull(me.findViewById(R.id.cardMockCheckin));
        assertNull(today.findViewById(R.id.cardMockCheckin));
        home.findViewById(R.id.navMe).performClick();
        assertEquals(View.VISIBLE, home.findViewById(R.id.tabMe).getVisibility());
        assertEquals(View.VISIBLE, management.getVisibility());
        assertEquals(View.VISIBLE, home.findViewById(R.id.openBackup).getVisibility());
    }

    @Test public void scheduleSwitchTurnsRemindersOnAndOff() {
        org.robolectric.Shadows.shadowOf(org.robolectric.RuntimeEnvironment.getApplication())
                .grantPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        try {
            androidx.work.WorkManager.initialize(org.robolectric.RuntimeEnvironment.getApplication(),
                    new androidx.work.Configuration.Builder().build());
        } catch (IllegalStateException alreadyInitialized) { /* another test in this JVM did it */ }
        AccessPolicy.signIn(TEACHER);
        try (ActivityController<SmartScheduleActivity> controller = Robolectric.buildActivity(
                SmartScheduleActivity.class, SmartScheduleActivity.intent(context)).setup()) {
            SmartScheduleActivity schedule = controller.get();
            androidx.appcompat.widget.SwitchCompat toggle = schedule.findViewById(R.id.switchSchedule);
            View lead = schedule.findViewById(R.id.scheduleLeadRow);
            assertFalse(toggle.isChecked());
            assertTrue(lead.isEnabled());
            lead.performClick();
            android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
            assertTrue(dialog.isShowing());
            org.robolectric.Shadows.shadowOf(dialog).clickOnItem(3);
            assertEquals(30, SmartScheduleReminders.lead(schedule));
            assertEquals(schedule.getString(R.string.schedule_lead_value, 30),
                    schedule.<android.widget.TextView>findViewById(R.id.scheduleLeadValue).getText().toString());
            assertFalse(toggle.isChecked());
            toggle.performClick();
            assertTrue(SmartScheduleReminders.enabled(schedule, SmartScheduleReminders.scope(schedule)));
            toggle.performClick();
            assertFalse(SmartScheduleReminders.enabled(schedule, SmartScheduleReminders.scope(schedule)));
            assertTrue(lead.isEnabled());
            assertEquals(30, SmartScheduleReminders.lead(schedule));
        }
    }

    @Test public void deniedNotificationsKeepScheduleOff() {
        AccessPolicy.signIn(TEACHER);
        org.robolectric.Shadows.shadowOf(RuntimeEnvironment.getApplication())
                .denyPermissions(android.Manifest.permission.POST_NOTIFICATIONS);
        try (ActivityController<SmartScheduleActivity> controller = Robolectric.buildActivity(
                SmartScheduleActivity.class, SmartScheduleActivity.intent(context)).setup()) {
            SmartScheduleActivity schedule = controller.get();
            androidx.appcompat.widget.SwitchCompat toggle = schedule.findViewById(R.id.switchSchedule);
            toggle.performClick();
            assertFalse(toggle.isChecked());
            schedule.onRequestPermissionsResult(71, new String[]{android.Manifest.permission.POST_NOTIFICATIONS},
                    new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
            assertFalse(toggle.isChecked());
            assertTrue(schedule.findViewById(R.id.scheduleLeadRow).isEnabled());
        }
    }

    @Test public void teacherDoesNotSeeManagementOrBackup() {
        MainActivity home = home(TEACHER).get();
        home.findViewById(R.id.navMe).performClick();
        assertEquals(View.GONE, home.findViewById(R.id.cardQuanLyAdmin).getVisibility());
        assertEquals(View.GONE, home.findViewById(R.id.openBackup).getVisibility());
    }

    @Test public void courseListBottomBarCanSwitchTheHomeTab() {
        ActivityController<MainActivity> home = home(TEACHER);
        home.newIntent(new Intent(context, MainActivity.class).putExtra("show_me", true));
        assertEquals(View.VISIBLE, home.get().findViewById(R.id.tabMe).getVisibility());
        home.newIntent(new Intent(context, MainActivity.class).putExtra("show_me", false));
        assertEquals(View.VISIBLE, home.get().findViewById(R.id.tabHome).getVisibility());
    }

    @Test public void superAdminCanOpenAddTeacherScreen() {
        AccessPolicy.signIn(SUPER);
        RegisterAdminActivity screen = Robolectric.buildActivity(RegisterAdminActivity.class,
                new Intent(context, RegisterAdminActivity.class).putExtra("SUPER_ADMIN_EMAIL", SUPER))
                .setup().get();
        assertFalse(screen.isFinishing());
        assertNotNull(screen.findViewById(R.id.editTextEmail));
    }

    private ActivityController<MainActivity> home(String email) {
        AccessPolicy.signIn(email);
        return Robolectric.buildActivity(MainActivity.class, new Intent(context, MainActivity.class)
                .putExtra("USER_EMAIL", email)).setup();
    }
}
