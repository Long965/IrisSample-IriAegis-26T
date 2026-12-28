package com.iritech.irissample;

import android.content.Intent;
import android.view.MenuItem;
import android.view.View;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.fakes.RoboMenuItem;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NavigationStateRobolectricTest {
    @Before public void setUp() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        AuthorizedTestSession.start(RuntimeEnvironment.getApplication());
        assertTrue(DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).insertAdmin(
                "qa@example.invalid", "test-only-password", "QA Teacher", null, null, null, null, null, "GV-QA"));
        AccessPolicy.signIn("qa@example.invalid");
    }

    @After public void cleanup() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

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

    @Test public void courseTabIsHostedInMainActivity() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.cardMonHoc).performClick());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.tabCourses).getVisibility());
        assertEquals(View.GONE, activity.findViewById(R.id.tabHome).getVisibility());
        assertNotNull(activity.getSupportFragmentManager().findFragmentByTag("subjects_tab"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void courseTabRetainsSearchWhenSwitchingTabs() {
        DatabaseHelper db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        String adminId = db.getAdminIdByEmail("qa@example.invalid");
        assertTrue(db.createSubject("MATH-101", "Giải tích", null, adminId, adminId) > 0);
        MainActivity activity = main("ADMIN");
        activity.findViewById(R.id.navCourses).performClick();
        android.widget.EditText search = activity.findViewById(R.id.editSearchSubject);
        search.setText("giai tich");
        androidx.recyclerview.widget.RecyclerView list = activity.findViewById(R.id.recyclerSubjects);
        assertEquals(1, list.getAdapter().getItemCount());
        activity.findViewById(R.id.navMe).performClick();
        activity.findViewById(R.id.navCourses).performClick();
        assertEquals("giai tich", search.getText().toString());
        assertEquals(1, list.getAdapter().getItemCount());
    }

    @Test public void managementRowsHaveBordersAndUseFullWidth() {
        MainActivity activity = main("ADMIN");
        com.google.android.material.card.MaterialCardView homeCourses = activity.findViewById(R.id.cardMonHoc);
        com.google.android.material.card.MaterialCardView homeStudents = activity.findViewById(R.id.cardSinhVien);
        assertEquals(0f, homeCourses.getCardElevation(), 0f);
        assertEquals(0f, homeStudents.getCardElevation(), 0f);
        assertTrue(homeCourses.getStrokeWidth() > 0);
        assertTrue(homeStudents.getStrokeWidth() > 0);
        float density = activity.getResources().getDisplayMetrics().density;
        android.widget.LinearLayout rows = activity.findViewById(R.id.homeStatistics);
        assertEquals(android.widget.LinearLayout.VERTICAL, rows.getOrientation());
        assertEquals(3, rows.getChildCount());
        assertEquals(R.id.cardQuanLyAdmin, rows.getChildAt(0).getId());
        assertSame(homeStudents, rows.getChildAt(1));
        assertSame(homeCourses, rows.getChildAt(2));
        android.widget.LinearLayout.LayoutParams coursesParams =
                (android.widget.LinearLayout.LayoutParams) homeCourses.getLayoutParams();
        android.widget.LinearLayout.LayoutParams studentsParams =
                (android.widget.LinearLayout.LayoutParams) homeStudents.getLayoutParams();
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, coursesParams.width);
        assertEquals(android.view.ViewGroup.LayoutParams.MATCH_PARENT, studentsParams.width);
        assertEquals(activity.getResources().getDimensionPixelSize(R.dimen.ui_spacing_sm),
                studentsParams.bottomMargin);
        android.widget.TextView summary = activity.findViewById(R.id.dashboardSummary);
        if (summary.getVisibility() == View.VISIBLE) assertTrue(summary.getText().toString().contains("SV đang học"));

        com.google.android.material.card.MaterialCardView adminCard =
                activity.findViewById(R.id.cardQuanLyAdmin);
        com.google.android.material.card.MaterialCardView mockCheckinCard =
                activity.findViewById(R.id.cardMockCheckin);
        assertTrue(adminCard.getStrokeWidth() > 0);
        assertTrue(mockCheckinCard.getStrokeWidth() > 0);
        assertNull(adminCard.getChildAt(0).getBackground());
        assertNull(mockCheckinCard.getChildAt(0).getBackground());

        View subjectItem = android.view.LayoutInflater.from(activity)
                .inflate(R.layout.item_subject, null, false);
        com.google.android.material.card.MaterialCardView subjectCard =
                (com.google.android.material.card.MaterialCardView) subjectItem;
        assertEquals(0f, subjectCard.getCardElevation(), 0f);
        assertTrue(subjectCard.getStrokeWidth() > 0);
        float expectedRadius = activity.getResources().getDimension(R.dimen.ui_card_radius)
                / activity.getResources().getDisplayMetrics().density;
        assertEquals(expectedRadius,
                subjectCard.getRadius() / activity.getResources().getDisplayMetrics().density, 0.1f);

        View studentScreen = android.view.LayoutInflater.from(activity)
                .inflate(R.layout.activity_student_list, null, false);
        android.widget.ListView studentsList = studentScreen.findViewById(R.id.listViewStudents);
        assertEquals(Math.round(8f * density), studentsList.getDividerHeight());
        assertEquals(android.graphics.Color.TRANSPARENT,
                ((android.graphics.drawable.ColorDrawable) studentsList.getDivider()).getColor());
    }

    @Test public void teacherOpensStudentsFromAssignedCoursesInTerm() {
        MainActivity activity = main("ADMIN");
        assertEquals("Sinh viên trong kỳ", activity.<android.widget.TextView>findViewById(R.id.homeStudentsLabel).getText().toString());
        assertEquals("Môn học phụ trách", activity.<android.widget.TextView>findViewById(R.id.homeCoursesLabel).getText().toString());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.cardSinhVien).getVisibility());
        assertTrue(activity.findViewById(R.id.cardSinhVien).performClick());
        Intent opened = nextScreen(activity, StudentListActivity.class);
        assertNotNull(opened);
        assertEquals(StudentListActivity.QUICK_ACTIVE, opened.getIntExtra(StudentListActivity.EXTRA_QUICK_FILTER, -1));
    }

    @Test public void superAdminManagementShowsAllThreeRowsAndAllStudents() {
        AuthorizedTestSession.start(RuntimeEnvironment.getApplication());
        MainActivity activity = Robolectric.buildActivity(MainActivity.class,
                new Intent().putExtra("USER_EMAIL", AccessPolicy.email())).setup().get();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.cardQuanLyAdmin).getVisibility());
        assertEquals("Quản lý sinh viên", activity.<android.widget.TextView>findViewById(R.id.homeStudentsLabel).getText().toString());
        assertEquals("Quản lý môn học", activity.<android.widget.TextView>findViewById(R.id.homeCoursesLabel).getText().toString());
        assertTrue(activity.findViewById(R.id.cardSinhVien).performClick());
        Intent opened = nextScreen(activity, StudentListActivity.class);
        assertNotNull(opened);
        assertEquals(StudentListActivity.QUICK_ALL, opened.getIntExtra(StudentListActivity.EXTRA_QUICK_FILTER, StudentListActivity.QUICK_ALL));
    }

    @Test public void teacherCanOpenDemoMenu() {
        MainActivity activity = main("ADMIN");
        assertEquals(View.VISIBLE, activity.findViewById(R.id.cardMockCheckin).getVisibility());
        assertTrue(activity.findViewById(R.id.cardMockCheckin).performClick());
        assertNotNull(nextScreen(activity, MockCheckinActivity.class));
    }

    @Test public void adminMenuIsHiddenForRegularAdmin() {
        MainActivity activity = main("ADMIN");
        assertEquals(View.GONE, activity.findViewById(R.id.cardQuanLyAdmin).getVisibility());
    }

    @Test public void repeatedCourseTabClicksStayInPlace() {
        MainActivity activity = main("ADMIN");
        for (int i = 0; i < 10; i++) {
            activity.findViewById(R.id.cardMonHoc).performClick();
            activity.findViewById(R.id.btnMonHoc).performClick();
        }
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertEquals(View.VISIBLE, activity.findViewById(R.id.tabCourses).getVisibility());
    }

    @Test public void firstDestinationWinsWhenDifferentCardsAreClickedTogether() {
        MainActivity activity = main("ADMIN");
        activity.findViewById(R.id.cardMonHoc).performClick();
        activity.findViewById(R.id.cardSinhVien).performClick();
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
            activity.findViewById(R.id.cardMonHoc).performClick();
            assertEquals(View.VISIBLE, activity.findViewById(R.id.tabCourses).getVisibility());
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());

            controller.pause().stop().restart().start().resume();
            activity.onOptionsItemSelected(new RoboMenuItem(R.id.action_profile));
            assertNotNull(nextScreen(activity, ProfileActivity.class));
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
        activity.findViewById(R.id.cardMonHoc).performClick();
        assertEquals(View.VISIBLE, activity.findViewById(R.id.tabCourses).getVisibility());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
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

    @Test public void dashboardScheduleUsesCapturedIdentityAndNavigationLock() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.openSchedule).performClick());
        assertTrue(activity.findViewById(R.id.openSchedule).performClick());
        Intent opened = nextScreen(activity, SmartScheduleActivity.class);
        assertNotNull(opened);
        assertEquals("qa@example.invalid", opened.getBundleExtra("identity").getString("email"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void dashboardSyncCenterUsesCapturedIdentityAndNavigationLock() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.openSyncCenter).performClick());
        assertTrue(activity.findViewById(R.id.openSyncCenter).performClick());
        Intent opened = nextScreen(activity, SyncCenterActivity.class);
        assertNotNull(opened);
        assertEquals("qa@example.invalid", opened.getBundleExtra("identity").getString("email"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void allStudentsImportDoesNotInventSubjectId() {
        AuthorizedTestSession.start(RuntimeEnvironment.getApplication());
        String email = "all_students_super_qa@example.invalid";
        DatabaseHelper db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        if (db.getAdminRole(email) == null) {
            assertTrue(db.insertSuperAdmin(email, "test-only-password", "QA Admin", "", "", "", null, ""));
        }
        AccessPolicy.signIn(email);
        StudentListActivity activity = Robolectric.buildActivity(StudentListActivity.class,
                new Intent(RuntimeEnvironment.getApplication(), StudentListActivity.class)
                        .putExtra("USER_EMAIL", email)).setup().get();
        StudentListTestAwait.loaded(activity);
        assertTrue(activity.findViewById(R.id.btnImportCsv).performClick());
        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ImportCsvActivity.class.getName(), opened.getComponent().getClassName());
        assertFalse(opened.hasExtra("subject_id"));
        assertEquals(email, opened.getStringExtra("USER_EMAIL"));
    }
}
