package com.iritech.irissample;

import android.content.Intent;
import android.view.MenuItem;
import android.view.View;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.fakes.RoboMenuItem;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NavigationStateRobolectricTest {
    @After public void cleanup() { DatabaseHelper.resetInstance(); }

    private MainActivity main(String role) {
        Intent start = new Intent().putExtra("USER_EMAIL", "qa@example.invalid").putExtra("USER_ROLE", role);
        MainActivity activity = Robolectric.buildActivity(MainActivity.class, start).setup().get();
        discardStartupPermissionRequests(activity);
        return activity;
    }

    private void discardStartupPermissionRequests(MainActivity activity) {
        Intent started;
        while ((started = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", started.getAction());
        }
    }

    private void assertNoNewStoragePermissionRequest(MainActivity activity) {
        Intent requested;
        while ((requested = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", requested.getAction());
            String[] permissions = requested.getStringArrayExtra("android.content.pm.extra.REQUEST_PERMISSIONS_NAMES");
            assertNotNull(permissions);
            assertFalse(java.util.Arrays.asList(permissions)
                    .contains(android.Manifest.permission.WRITE_EXTERNAL_STORAGE));
        }
    }

    private Intent nextScreen(MainActivity activity, Class<?> screen) {
        Intent next;
        while ((next = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            if (next.getComponent() != null && screen.getName().equals(next.getComponent().getClassName())) return next;
        }
        return null;
    }

    @Test public void subjectMenuPassesSignedInEmail() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.cardMonHoc).performClick());
        Intent opened = nextScreen(activity, SubjectListActivity.class);
        assertNotNull(opened);
        assertEquals("qa@example.invalid", opened.getStringExtra("USER_EMAIL"));
    }

    @Test public void studentMenuPassesRoleAndEmail() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.cardSinhVien).performClick());
        Intent opened = nextScreen(activity, StudentListActivity.class);
        assertNotNull(opened);
        assertEquals("qa@example.invalid", opened.getStringExtra("USER_EMAIL"));
        assertEquals("ADMIN", opened.getStringExtra("USER_ROLE"));
    }

    @Test public void adminMenuIsHiddenForRegularAdmin() {
        MainActivity activity = main("ADMIN");
        assertEquals(View.GONE, activity.findViewById(R.id.cardQuanLyAdmin).getVisibility());
    }

    @Test public void repeatedSubjectClicksOpenOnlyOneScreen() {
        MainActivity activity = main("ADMIN");
        for (int i = 0; i < 10; i++) {
            activity.findViewById(R.id.cardMonHoc).performClick();
            activity.findViewById(R.id.btnMonHoc).performClick();
        }
        assertNotNull(nextScreen(activity, SubjectListActivity.class));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void firstDestinationWinsWhenDifferentCardsAreClickedTogether() {
        MainActivity activity = main("ADMIN");
        activity.findViewById(R.id.cardSinhVien).performClick();
        activity.findViewById(R.id.cardMonHoc).performClick();
        activity.findViewById(R.id.cardMockCheckin).performClick();
        MenuItem profile = new RoboMenuItem(R.id.action_profile);
        activity.onOptionsItemSelected(profile);

        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(StudentListActivity.class.getName(), opened.getComponent().getClassName());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void returningFromDestinationAllowsAnotherImmediateClick() {
        Intent intent = new Intent().putExtra("USER_ROLE", "ADMIN")
                .putExtra("USER_EMAIL", "qa@example.invalid");
        try (ActivityController<MainActivity> controller =
                     Robolectric.buildActivity(MainActivity.class, intent).setup()) {
            MainActivity activity = controller.get();
            discardStartupPermissionRequests(activity);
            activity.findViewById(R.id.cardMockCheckin).performClick();
            assertNotNull(nextScreen(activity, MockCheckinActivity.class));

            controller.pause().stop().restart().start().resume();
            activity.findViewById(R.id.cardMonHoc).performClick();
            assertNotNull(nextScreen(activity, SubjectListActivity.class));
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        }
    }

    @Test @Config(sdk = {29, 34})
    public void modernMenuNeverRequestsLegacyStoragePermission() {
        MainActivity activity = main("ADMIN");
        org.robolectric.shadows.ShadowActivity.PermissionsRequest initialRequest =
                Shadows.shadowOf(activity).getLastRequestedPermission();
        if (initialRequest != null) {
            assertFalse(java.util.Arrays.asList(initialRequest.requestedPermissions)
                    .contains(android.Manifest.permission.WRITE_EXTERNAL_STORAGE));
        }
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        activity.onRequestPermissionsResult(3,
                new String[]{android.Manifest.permission.READ_PHONE_STATE},
                new int[]{android.content.pm.PackageManager.PERMISSION_GRANTED});
        assertNoNewStoragePermissionRequest(activity);
    }

    @Test @Config(sdk = 28)
    public void legacyStorageDenialDoesNotRequestPermissionAgain() {
        MainActivity activity = main("ADMIN");
        activity.onRequestPermissionsResult(1,
                new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        assertNoNewStoragePermissionRequest(activity);
        activity.findViewById(R.id.cardSinhVien).performClick();
        assertNotNull(nextScreen(activity, StudentListActivity.class));
    }

    @Test public void cancelledStorageRequestDoesNotRequestPermissionAgain() {
        MainActivity activity = main("ADMIN");
        activity.onRequestPermissionsResult(1, new String[0], new int[0]);
        assertNoNewStoragePermissionRequest(activity);
    }

    @Test public void cameraDenialDoesNotRequestPermissionAgain() {
        MainActivity activity = main("ADMIN");
        activity.onRequestPermissionsResult(2,
                new String[]{android.Manifest.permission.CAMERA},
                new int[]{android.content.pm.PackageManager.PERMISSION_DENIED});
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void firstLoginUpdateOpensProfileOnOneClick() {
        MainActivity activity = main("ADMIN");
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(opened);
        assertEquals(ProfileActivity.class.getName(), opened.getComponent().getClassName());
        assertTrue(opened.getBooleanExtra("IS_FIRST_LOGIN", false));
        assertEquals("qa@example.invalid", opened.getStringExtra("USER_EMAIL"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void allStudentsImportDoesNotInventSubjectId() {
        StudentListActivity activity = Robolectric.buildActivity(StudentListActivity.class).setup().get();
        assertTrue(activity.findViewById(R.id.btnImportCsv).performClick());
        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ImportCsvActivity.class.getName(), opened.getComponent().getClassName());
        assertFalse(opened.hasExtra("subject_id"));
    }
}
