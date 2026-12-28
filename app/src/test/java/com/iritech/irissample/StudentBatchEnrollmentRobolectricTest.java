package com.iritech.irissample;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import androidx.lifecycle.ViewModelStore;
import androidx.lifecycle.ViewModelProvider;
import com.iritech.irissample.database.face.FaceDatabase;
import java.util.Arrays;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class StudentBatchEnrollmentRobolectricTest {
    private static final String EMAIL = "batch@example.invalid";
    private DatabaseHelper db;
    private org.robolectric.android.controller.ActivityController<StudentListActivity> controller;
    private final ViewModelStore models = new ViewModelStore();

    @Before public void setup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        db.applyRemote(() -> {
            // Remote rows carry UUIDs; applyRemote intentionally skips local UUID/outbox triggers.
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,uuid) VALUES('A','Same','batch-course-a'),('B','Same','batch-course-b')");
            for (int i = 0; i < 21; i++) {
                String id = String.format(java.util.Locale.ROOT, "S%02d", i);
                db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name,uuid) VALUES(?, 'Same Name', ?)", new Object[]{id, "batch-student-" + id});
            }
            db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status,uuid) VALUES('S00','A','Enrolled','batch-enrollment-s00-a')");
        });
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        models.clear(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private StudentListActivity launch(String subject) {
        Intent intent = new Intent().putExtra("USER_EMAIL", AccessPolicy.email());
        if (subject != null) intent.putExtra("subject_id", subject);
        controller = Robolectric.buildActivity(StudentListActivity.class, intent).setup();
        StudentListTestAwait.loaded(controller.get());
        return controller.get();
    }

    private void await(BooleanSupplier ready) throws Exception {
        for (int attempt = 0; attempt < 6000; attempt++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Background batch operation did not finish");
    }

    private CheckBox checkbox(StudentListActivity activity, int position) {
        return activity.adapter.getView(position, null, activity.listViewStudents).findViewById(R.id.checkStudentBatch);
    }

    private AlertDialog picker(StudentListActivity activity) throws Exception {
        activity.findViewById(R.id.btnStudentBatchAssign).performClick();
        StudentBatchEnrollmentDialog fragment = (StudentBatchEnrollmentDialog) activity.getSupportFragmentManager()
                .findFragmentByTag(StudentBatchEnrollmentDialog.TAG);
        assertNotNull(fragment);
        AlertDialog dialog = (AlertDialog) fragment.getDialog();
        await(() -> ((ListView) dialog.findViewById(android.R.id.list)).getCount() > 0);
        return dialog;
    }

    private void choose(AlertDialog dialog, String id) {
        ListView list = dialog.findViewById(android.R.id.list);
        for (int i = 0; i < list.getCount(); i++) {
            if (list.getItemAtPosition(i).toString().endsWith("(" + id + ")")) {
                list.performItemClick(null, i, i); return;
            }
        }
        fail("Missing target course " + id);
    }

    private int memberships(String subject) {
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM enrollments WHERE subject_id=?", new String[]{subject})) {
            assertTrue(rows.moveToFirst()); return rows.getInt(0);
        }
    }

    private StudentBatchEnrollmentViewModel model(String... ids) throws Exception {
        StudentBatchEnrollmentViewModel model = new ViewModelProvider(models,
                new ViewModelProvider.NewInstanceFactory()).get(StudentBatchEnrollmentViewModel.class);
        model.initialize(RuntimeEnvironment.getApplication(), ExistingStudentEnrollmentRepository.identity(
                RuntimeEnvironment.getApplication()), Arrays.asList(ids));
        await(() -> !model.state.getValue().loading);
        return model;
    }

    // Compare every stored profile column without putting profile values in assertion output.
    private java.util.List<Object> profiles() {
        java.util.List<Object> values = new java.util.ArrayList<>();
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT * FROM students ORDER BY student_id", null)) {
            while (rows.moveToNext()) {
                for (int column = 0; column < rows.getColumnCount(); column++) {
                    switch (rows.getType(column)) {
                        case android.database.Cursor.FIELD_TYPE_NULL: values.add(null); break;
                        case android.database.Cursor.FIELD_TYPE_INTEGER: values.add(rows.getLong(column)); break;
                        case android.database.Cursor.FIELD_TYPE_FLOAT: values.add(rows.getDouble(column)); break;
                        case android.database.Cursor.FIELD_TYPE_BLOB:
                            values.add(java.nio.ByteBuffer.wrap(rows.getBlob(column))); break;
                        default: values.add(rows.getString(column));
                    }
                }
            }
        }
        return values;
    }

    private void saveBatchAndPreserveProfiles(int count) throws Exception {
        String[] ids = new String[count];
        if (count <= 21) {
            for (int i = 0; i < count; i++) ids[i] = String.format(java.util.Locale.ROOT, "S%02d", i);
        } else {
            // Synthetic sandbox rows only; seed atomically so fixture cost is not the measured operation.
            db.applyRemote(() -> {
                android.database.sqlite.SQLiteDatabase sql = db.getWritableDatabase();
                sql.beginTransaction();
                try (android.database.sqlite.SQLiteStatement insert = sql.compileStatement(
                        "INSERT INTO students(student_id,full_name,email,phone,photo_path,checkin_password,uuid,updated_at)"
                                + " VALUES(?, 'Same Name', 'fixture@example.invalid', '000', 'fixture-photo', 'fixture-only', ?, 123)")) {
                    for (int i = 0; i < count; i++) {
                        ids[i] = String.format(java.util.Locale.ROOT, "L%05d", i);
                        insert.bindString(1, ids[i]); insert.bindString(2, "batch-large-" + ids[i]);
                        insert.executeInsert();
                    }
                    sql.setTransactionSuccessful();
                } finally { sql.endTransaction(); }
            });
        }
        java.util.List<Object> before = profiles();
        StudentBatchEnrollmentViewModel model = model(ids);
        model.save("B");
        await(() -> !model.state.getValue().saving);
        assertTrue("Batch did not save", model.state.getValue().saved);
        assertFalse(model.state.getValue().failed);
        assertEquals(count, memberships("B"));
        assertEquals(1, memberships("A"));
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT student_id FROM enrollments WHERE subject_id='B' ORDER BY student_id", null)) {
            for (String id : ids) { assertTrue(rows.moveToNext()); assertEquals(id, rows.getString(0)); }
            assertFalse(rows.moveToNext());
        }
        assertTrue("Batch modified student profiles", before.equals(profiles()));
    }

    @Test public void emptySelectionCannotOpenPickerOrSaveMemberships() throws Exception {
        StudentListActivity activity = launch(null);
        activity.findViewById(R.id.btnStudentBatchSelect).performClick();
        assertFalse(activity.findViewById(R.id.btnStudentBatchAssign).isEnabled());
        assertNull(activity.getSupportFragmentManager().findFragmentByTag(StudentBatchEnrollmentDialog.TAG));
        java.util.List<Object> before = profiles();
        StudentBatchEnrollmentViewModel model = model();
        model.save("B");
        assertFalse(model.state.getValue().saving);
        assertFalse(model.state.getValue().saved);
        assertFalse(model.state.getValue().failed);
        assertEquals(0, memberships("B")); assertEquals(1, memberships("A"));
        assertTrue("Empty batch modified student profiles", before.equals(profiles()));
    }

    @Test public void oneStudentBatchPreservesProfiles() throws Exception { saveBatchAndPreserveProfiles(1); }
    @Test public void twentyStudentBatchPreservesProfiles() throws Exception { saveBatchAndPreserveProfiles(20); }
    @Test public void twentyOneStudentBatchPreservesProfiles() throws Exception { saveBatchAndPreserveProfiles(21); }
    @Test public void tenThousandStudentBatchPreservesProfiles() throws Exception { saveBatchAndPreserveProfiles(10000); }

    @Test public void selectionSurvivesPagesEmptySearchCourseFilterAndRecreation() throws Exception {
        StudentListActivity activity = launch(null);
        assertEquals(View.GONE, checkbox(activity, 0).getVisibility());
        activity.findViewById(R.id.btnStudentBatchSelect).performClick();
        checkbox(activity, 0).performClick();
        activity.findViewById(R.id.btnNextStudentPage).performClick();
        assertEquals("S20", activity.adapter.getStudentId(0));
        checkbox(activity, 0).performClick();
        ((EditText) activity.findViewById(R.id.edtSearch)).setText("no-match");
        assertEquals(0, activity.adapter.getCount());
        assertTrue(activity.findViewById(R.id.btnStudentBatchAssign).isEnabled());
        ((EditText) activity.findViewById(R.id.edtSearch)).setText("");
        android.widget.Spinner courses = activity.findViewById(R.id.spinnerStudentCourse);
        courses.setSelection(1); Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(1, activity.adapter.getCount());
        assertTrue(checkbox(activity, 0).isChecked());
        controller.recreate(); activity = controller.get(); StudentListTestAwait.loaded(activity);
        assertTrue(checkbox(activity, 0).isChecked());
        assertEquals(activity.getString(R.string.student_batch_cancel, 2),
                ((TextView) activity.findViewById(R.id.btnStudentBatchSelect)).getText().toString());
        AlertDialog dialog = picker(activity);
        choose(dialog, "B"); dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        await(() -> !dialog.isShowing());
        assertEquals(2, memberships("B"));
        assertEquals(1, memberships("A"));
        assertEquals(View.GONE, activity.findViewById(R.id.btnStudentBatchAssign).getVisibility());
        try (android.database.Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM students WHERE full_name='Same Name'", null)) {
            assertTrue(rows.moveToFirst()); assertEquals(21, rows.getInt(0));
        }
    }

    @Test public void scopedListRetainsAttendanceSelectionWithoutBatchControls() {
        StudentListActivity activity = launch("A");
        assertEquals(View.GONE, activity.findViewById(R.id.layoutStudentBatch).getVisibility());
        assertEquals(View.GONE, checkbox(activity, 0).getVisibility());
    }

    @Test public void rotationDuringSaveRetainsOneOperationAndRefreshesNewHost() throws Exception {
        StudentListActivity activity = launch(null);
        activity.findViewById(R.id.btnStudentBatchSelect).performClick(); checkbox(activity, 0).performClick();
        AlertDialog dialog = picker(activity); choose(dialog, "B");
        synchronized (DatabaseWriteLock.class) {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
            controller.recreate();
            dialog = (AlertDialog) ((StudentBatchEnrollmentDialog) controller.get().getSupportFragmentManager()
                    .findFragmentByTag(StudentBatchEnrollmentDialog.TAG)).getDialog();
            assertFalse(dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled());
            assertFalse(dialog.getButton(AlertDialog.BUTTON_NEGATIVE).isEnabled());
        }
        AlertDialog retained = dialog;
        await(() -> !retained.isShowing());
        assertEquals(1, memberships("B"));
        assertEquals(View.GONE, controller.get().findViewById(R.id.btnStudentBatchAssign).getVisibility());
    }

    @Test public void repeatedStudentIdsAndExistingMembershipAreIdempotent() throws Exception {
        StudentBatchEnrollmentViewModel model = model("S00", "S00", "S01");
        model.save("A"); model.save("A");
        await(() -> !model.state.getValue().saving);
        assertTrue(model.state.getValue().saved); assertEquals(2, memberships("A"));
        assertEquals(0, memberships("B"));
    }

    @Test public void invalidStudentRollsBackWholeBatch() throws Exception {
        StudentBatchEnrollmentViewModel model = model("S01", "missing-student");
        model.save("B"); await(() -> !model.state.getValue().saving);
        assertTrue(model.state.getValue().failed);
        assertEquals(0, memberships("B")); assertEquals(1, memberships("A"));
    }

    @Test public void teacherOnlySeesOwnedCoursesAndOwnershipRevocationPreventsSave() throws Exception {
        String teacher = "batch-teacher@example.invalid";
        assertTrue(db.insertAdmin(teacher, "test-only-password", "QA", null, null, null, null, null, "BATCH-QA"));
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=? WHERE subject_id='B'",
                new Object[]{db.getAdminIdByEmail(teacher)});
        AccessPolicy.signIn(teacher);
        StudentBatchEnrollmentViewModel model = model("S01");
        assertEquals(1, model.state.getValue().courses.size());
        assertEquals("B", model.state.getValue().courses.get(0).id);
        model.save("A"); assertFalse(model.state.getValue().saving); assertEquals(1, memberships("A"));
        synchronized (DatabaseWriteLock.class) {
            model.save("B");
            db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=NULL WHERE subject_id='B'");
        }
        await(() -> !model.state.getValue().saving);
        assertTrue(model.state.getValue().failed); assertEquals(0, memberships("B"));
    }

    @Test public void revokedIdentityCannotPublishCoursesOrWriteMembership() throws Exception {
        StudentBatchEnrollmentViewModel model;
        synchronized (DatabaseWriteLock.class) {
            model = new ViewModelProvider(models, new ViewModelProvider.NewInstanceFactory())
                    .get(StudentBatchEnrollmentViewModel.class);
            model.initialize(RuntimeEnvironment.getApplication(), ExistingStudentEnrollmentRepository.identity(
                    RuntimeEnvironment.getApplication()), Arrays.asList("S01"));
            assertTrue(model.state.getValue().loading);
            AccessPolicy.signOut();
        }
        StudentBatchEnrollmentViewModel loading = model;
        await(() -> !loading.state.getValue().loading);
        assertTrue(model.state.getValue().failed); assertEquals(0, model.state.getValue().courses.size());
        model.save("B"); assertEquals(0, memberships("B"));
    }
}
