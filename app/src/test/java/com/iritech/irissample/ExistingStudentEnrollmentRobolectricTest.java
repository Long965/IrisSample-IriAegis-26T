package com.iritech.irissample;

import android.app.AlertDialog;
import android.content.Intent;
import android.widget.ListView;
import android.widget.EditText;
import android.os.Looper;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class ExistingStudentEnrollmentRobolectricTest {
    private static final String EMAIL = "enroll@example.invalid";
    private org.robolectric.android.controller.ActivityController<StudentListActivity> controller;
    private DatabaseHelper db;

    @Before public void setup() {
        com.iritech.irissample.database.face.FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        for (String id : new String[]{"S1", "S2", "S3"}) {
            db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES(?, 'Same Name')", new Object[]{id});
        }
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S1','QA','Enrolled')");
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut();
        com.iritech.irissample.database.face.FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private StudentListActivity launch() {
        controller = Robolectric.buildActivity(StudentListActivity.class,
                new Intent().putExtra("USER_EMAIL", EMAIL).putExtra("subject_id", "QA")).setup();
        StudentListTestAwait.loaded(controller.get());
        return controller.get();
    }

    @Test public void subjectOffersExistingStudentsAndKeepsManualCreation() {
        StudentListActivity activity = launch();
        activity.findViewById(R.id.btnAddStudent).performClick();
        AlertDialog options = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull("Subject should offer manual creation and existing students", options);
        assertEquals(2, options.getListView().getCount());
        options.getListView().performItemClick(null, 0, 0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Intent intent = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(AddStudentActivity.class.getName(), intent.getComponent().getClassName());
        assertEquals("QA", intent.getStringExtra("subject_id"));
    }

    @Test public void existingPickerExcludesEnrolledAndPreservesSelectionWhileSearching() throws Exception {
        StudentListActivity activity = launch();
        activity.findViewById(R.id.btnAddStudent).performClick();
        AlertDialog options = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(options);
        options.getListView().performItemClick(null, 1, 1);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog picker = awaitPicker();
        android.view.View previous = picker.findViewById(R.id.enrollmentPrevious);
        android.view.View next = picker.findViewById(R.id.enrollmentNext);
        android.widget.LinearLayout.LayoutParams previousParams =
                (android.widget.LinearLayout.LayoutParams) previous.getLayoutParams();
        android.widget.LinearLayout.LayoutParams nextParams =
                (android.widget.LinearLayout.LayoutParams) next.getLayoutParams();
        assertEquals(activity.getResources().getDimensionPixelSize(R.dimen.ui_spacing_sm),
                previousParams.getMarginEnd() + nextParams.getMarginStart());
        assertEquals(previousParams.weight, nextParams.weight, 0f);
        assertEquals(previousParams.height, nextParams.height);
        ListView list = picker.findViewById(android.R.id.list);
        assertEquals(2, list.getCount());
        assertFalse(list.getAdapter().getItem(0).toString().contains("S1"));
        list.performItemClick(null, 0, 0);
        EditText search = picker.findViewById(android.R.id.input);
        search.setText("S3");
        assertEquals(1, list.getCount());
        list.performItemClick(null, 0, 0);
        search.setText("");
        assertTrue(list.isItemChecked(0));
        assertTrue(list.isItemChecked(1));
        assertTrue(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
    }

    @Test public void addingExistingStudentsOnlyCreatesMemberships() throws Exception {
        StudentListActivity activity = launch();
        ExistingStudentEnrollmentDialog.show(activity, "QA");
        AlertDialog picker = awaitPicker();
        ListView list = picker.findViewById(android.R.id.list);
        list.performItemClick(null, 0, 0);
        list.performItemClick(null, 1, 1);
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        for (int attempt = 0; attempt < 6000 && picker.isShowing(); attempt++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertFalse("Enrollment should finish", picker.isShowing());
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT (SELECT COUNT(*) FROM students), (SELECT COUNT(*) FROM enrollments WHERE subject_id='QA')", null)) {
            assertTrue(rows.moveToFirst());
            assertEquals(3, rows.getInt(0));
            assertEquals(3, rows.getInt(1));
        }
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id='S2'", null)) {
            assertTrue(rows.moveToFirst());
            assertEquals("Same Name", rows.getString(0));
        }
    }

    @Test public void selectionSurvivesPageSearchAndEmptyResultsAndSavesBothPages() throws Exception {
        for (int i = 4; i <= 22; i++) {
            db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES(?, 'Đặng An')",
                    new Object[]{String.format(java.util.Locale.ROOT, "S%02d", i)});
        }
        StudentListActivity activity = launch();
        ExistingStudentEnrollmentDialog.show(activity, "QA");
        AlertDialog picker = awaitPicker();
        ListView list = picker.findViewById(android.R.id.list);
        assertEquals(20, list.getCount());
        assertFalse(picker.findViewById(R.id.enrollmentPrevious).isEnabled());
        list.performItemClick(null, 0, 0);
        picker.findViewById(R.id.enrollmentNext).performClick();
        assertEquals(1, list.getCount());
        assertFalse(picker.findViewById(R.id.enrollmentNext).isEnabled());
        String lastLabel = list.getAdapter().getItem(0).toString();
        list.performItemClick(null, 0, 0);
        picker.findViewById(R.id.enrollmentPrevious).performClick();
        assertTrue(list.isItemChecked(0));
        EditText search = picker.findViewById(android.R.id.input);
        search.setText("no-such-student");
        assertEquals(0, list.getCount());
        assertTrue(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        assertFalse(picker.findViewById(R.id.enrollmentNext).isEnabled());
        search.setText("dang an");
        assertEquals("Vietnamese search must ignore accents", 19, list.getCount());
        search.setText("");
        assertEquals(20, list.getCount());
        assertTrue(list.isItemChecked(0));
        picker.findViewById(R.id.enrollmentNext).performClick();
        assertEquals(lastLabel, list.getAdapter().getItem(0).toString());
        assertTrue(list.isItemChecked(0));
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        awaitDismissed(picker);
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM enrollments WHERE subject_id='QA'", null)) {
            assertTrue(rows.moveToFirst());
            assertEquals("Only two selected memberships are added", 3, rows.getInt(0));
        }
    }

    @Test public void permissionRevokedBeforeSaveDoesNotEnrollAnySelection() throws Exception {
        StudentListActivity activity = launch();
        ExistingStudentEnrollmentDialog.show(activity, "QA");
        AlertDialog picker = awaitPicker();
        ListView list = picker.findViewById(android.R.id.list);
        list.performItemClick(null, 0, 0);
        AccessPolicy.signOut();
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        awaitDismissed(picker);
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM enrollments WHERE subject_id='QA'", null)) {
            assertTrue(rows.moveToFirst());
            assertEquals(1, rows.getInt(0));
        }
    }

    private AlertDialog awaitPicker() throws Exception {
        for (int attempt = 0; attempt < 1000; attempt++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            ExistingStudentEnrollmentDialog fragment = (ExistingStudentEnrollmentDialog) controller.get()
                    .getSupportFragmentManager().findFragmentByTag(ExistingStudentEnrollmentDialog.TAG);
            if (fragment != null && fragment.getDialog() != null) {
                AlertDialog picker = (AlertDialog) fragment.getDialog();
                EditText search = picker.findViewById(android.R.id.input);
                if (search != null && search.isEnabled()) return picker;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Picker should finish loading");
    }

    @Test public void rotationRestoresSearchPageAndSelectedIdentities() throws Exception {
        for (int i = 4; i <= 43; i++) {
            db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES(?, 'Student')",
                    new Object[]{String.format(java.util.Locale.ROOT, "S%02d", i)});
        }
        ExistingStudentEnrollmentDialog.show(launch(), "QA");
        AlertDialog picker = awaitPicker();
        ListView list = picker.findViewById(android.R.id.list);
        list.performItemClick(null, 0, 0);
        ((EditText) picker.findViewById(android.R.id.input)).setText("Student");
        picker.findViewById(R.id.enrollmentNext).performClick();
        list.performItemClick(null, 1, 1);
        String selectedLabel = list.getAdapter().getItem(1).toString();
        controller.recreate();
        picker = awaitPicker();
        list = picker.findViewById(android.R.id.list);
        assertEquals("Student", ((EditText) picker.findViewById(android.R.id.input)).getText().toString());
        assertEquals(selectedLabel, list.getAdapter().getItem(1).toString());
        assertTrue(list.isItemChecked(1));
        assertTrue(picker.findViewById(R.id.enrollmentPrevious).isEnabled());
        ((EditText) picker.findViewById(android.R.id.input)).setText("");
        assertTrue(((ListView) picker.findViewById(android.R.id.list)).isItemChecked(0));
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        awaitDismissed(picker);
        assertMembershipCount(3);
    }

    @Test public void initialQueryWaitsOffMainAndRejectsRevokedIdentity() throws Exception {
        StudentListActivity activity = launch();
        AlertDialog picker;
        synchronized (DatabaseWriteLock.class) {
            ExistingStudentEnrollmentDialog.show(activity, "QA");
            picker = (AlertDialog) ((ExistingStudentEnrollmentDialog) activity.getSupportFragmentManager()
                    .findFragmentByTag(ExistingStudentEnrollmentDialog.TAG)).getDialog();
            assertFalse("Main thread returns while worker waits for the DB monitor",
                    picker.findViewById(android.R.id.input).isEnabled());
            assertEquals(0, ((ListView) picker.findViewById(android.R.id.list)).getCount());
            AccessPolicy.signOut();
        }
        awaitDismissed(picker);
        assertMembershipCount(1);
    }

    @Test public void rotationDuringSaveRetainsSingleOperationAndDeliversToNewActivity() throws Exception {
        StudentListActivity activity = launch();
        ExistingStudentEnrollmentDialog.show(activity, "QA");
        AlertDialog picker = awaitPicker();
        ((ListView) picker.findViewById(android.R.id.list)).performItemClick(null, 0, 0);
        synchronized (DatabaseWriteLock.class) {
            picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            controller.recreate();
            picker = (AlertDialog) ((ExistingStudentEnrollmentDialog) controller.get().getSupportFragmentManager()
                    .findFragmentByTag(ExistingStudentEnrollmentDialog.TAG)).getDialog();
            assertFalse(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            assertFalse(picker.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled());
        }
        awaitDismissed(picker);
        assertMembershipCount(2);
        StudentListTestAwait.loaded(controller.get());
        assertEquals("New host receives the result and reloads students", 2, controller.get().studentIds.size());
    }

    @Test public void emptySingleFullPageAndTenThousandCandidatesHaveAccurateBounds() throws Exception {
        StudentListActivity activity = launch();
        for (int count : new int[]{0, 1, 20, 10000}) {
            android.database.sqlite.SQLiteDatabase sql = db.getWritableDatabase();
            sql.beginTransaction();
            try {
                sql.execSQL("DELETE FROM students WHERE student_id!='S1'");
                for (int i = 0; i < count; i++) {
                    sql.execSQL("INSERT INTO students(student_id,full_name) VALUES(?, 'Boundary')",
                            new Object[]{String.format(java.util.Locale.ROOT, "B%05d", i)});
                }
                sql.setTransactionSuccessful();
            } finally { sql.endTransaction(); }
            ExistingStudentEnrollmentDialog.show(activity, "QA");
            AlertDialog picker = awaitPicker();
            ListView list = picker.findViewById(android.R.id.list);
            assertEquals(Math.min(20, count), list.getCount());
            assertFalse(picker.findViewById(R.id.enrollmentPrevious).isEnabled());
            assertEquals(count > 20, picker.findViewById(R.id.enrollmentNext).isEnabled());
            if (count == 10000) {
                list.performItemClick(null, 0, 0);
                ((EditText) picker.findViewById(android.R.id.input)).setText("B09999");
                assertEquals(1, list.getCount());
                list.performItemClick(null, 0, 0);
                ((EditText) picker.findViewById(android.R.id.input)).setText("");
                assertEquals(20, list.getCount());
                assertTrue(list.isItemChecked(0));
                assertTrue(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            }
            ((ExistingStudentEnrollmentDialog) activity.getSupportFragmentManager()
                    .findFragmentByTag(ExistingStudentEnrollmentDialog.TAG)).dismissNow();
        }
        assertMembershipCount(1);
    }

    private void assertMembershipCount(int expected) {
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM enrollments WHERE subject_id='QA'", null)) {
            assertTrue(rows.moveToFirst());
            assertEquals(expected, rows.getInt(0));
        }
    }

    private void awaitDismissed(AlertDialog picker) throws Exception {
        for (int attempt = 0; attempt < 6000 && picker.isShowing(); attempt++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            Thread.sleep(10);
        }
        assertFalse("Enrollment should finish", picker.isShowing());
    }

    @Test public void adminCanChooseForOwnedSubjectButCannotChooseForOtherSubject() throws Exception {
        String admin = "enroll-admin@example.invalid";
        assertTrue(db.insertAdmin(admin, "test-only-password", "Admin", null, null, null, null, null, "ENROLL-QA"));
        String ownerId = db.getAdminIdByEmail(admin);
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=?,created_by=? WHERE subject_id='QA'",
                new Object[]{ownerId, ownerId});
        AccessPolicy.signIn(admin);
        controller = Robolectric.buildActivity(StudentListActivity.class,
                new Intent().putExtra("USER_EMAIL", admin).putExtra("subject_id", "QA")).setup();
        StudentListTestAwait.loaded(controller.get());
        ExistingStudentEnrollmentDialog.show(controller.get(), "QA");
        AlertDialog picker = awaitPicker();
        assertNotNull(picker.findViewById(android.R.id.list));
        ((ExistingStudentEnrollmentDialog) controller.get().getSupportFragmentManager()
                .findFragmentByTag(ExistingStudentEnrollmentDialog.TAG)).dismissNow();
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=NULL,created_by=NULL WHERE subject_id='QA'");
        StudentListTestAwait.loaded(controller.get());
        ExistingStudentEnrollmentDialog.show(controller.get(), "QA");
        assertFalse(picker.isShowing());
    }
    @Test public void conflictKeepsPickerSelectionAndAllowsRetry() throws Exception {
        db.getWritableDatabase().execSQL("UPDATE subjects SET time_slot='Thứ 2 - 7:00 đến 9:00' WHERE subject_id='QA'");
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,time_slot) VALUES('OTHER','Other','Thứ 2 - 8:00 đến 10:00')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S2','OTHER','Enrolled')");
        StudentListActivity activity=launch();
        ExistingStudentEnrollmentDialog.show(activity,"QA");
        AlertDialog picker=awaitPicker();
        ListView candidates=picker.findViewById(android.R.id.list);
        candidates.performItemClick(null,0,0);
        candidates.performItemClick(null,1,1);
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        for(int i=0;i<6000&&!picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled();i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle(); Thread.sleep(10);
        }
        assertTrue(picker.isShowing());
        assertTrue(picker.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
        assertTrue(candidates.isItemChecked(0));
        assertTrue(candidates.isItemChecked(1));
        assertMembershipCount(1);
        candidates.performItemClick(null,0,0);
        picker.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        awaitDismissed(picker);
        assertMembershipCount(2);
    }}
