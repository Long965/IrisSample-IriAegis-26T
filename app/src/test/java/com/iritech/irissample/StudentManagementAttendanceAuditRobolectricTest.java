package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import com.iritech.irissample.database.face.FaceDatabase;
import java.io.File;
import java.nio.file.Files;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic camera results only: no camera, model or device is operated. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StudentManagementAttendanceAuditRobolectricTest {
    private static final String EMAIL = "callback-qa@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private ActivityController<StudentManagementActivity> controller;
    private StudentManagementActivity activity;
    private File reference;

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        reference = new File(context.getCacheDir(), "synthetic-reference.jpg");
        Files.write(reference.toPath(), new byte[]{1});
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,time_slot) VALUES('QA','QA',?)",
                new Object[]{"Thứ 2 - 07:00 đến 09:00"});
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name,photo_path) VALUES('S1','QA',?)",
                new Object[]{reference.getAbsolutePath()});
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','QA')");
        controller = Robolectric.buildActivity(StudentManagementActivity.class,
                new Intent(context, StudentManagementActivity.class).putExtra("USER_EMAIL", EMAIL)).setup();
        activity = controller.get();
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        if (reference != null) reference.delete();
    }

    private void launch() throws Exception {
        java.lang.reflect.Method method = StudentManagementActivity.class.getDeclaredMethod(
                "completePasswordCheckin", String.class, String.class, String.class, String.class);
        method.setAccessible(true);
        method.invoke(activity, "QA", "QA", "S1", "QA");
        assertNotNull("Reference fixture must reach camera launch", Shadows.shadowOf(activity).getNextStartedActivityForResult());
    }

    private void result() {
        activity.onActivityResult(300, Activity.RESULT_OK,
                new Intent().putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, true)
                        .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, "S1"));
    }

    private int count(String table) {
        try (Cursor rows = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            assertTrue(rows.moveToFirst()); return rows.getInt(0);
        }
    }

    @Test public void acceptedResultWritesScopedAuditExactlyOnce() throws Exception {
        launch(); result(); result();
        assertEquals(1, count("checkin_history"));
        assertEquals(1, count("local_mutation_events"));
        try (Cursor rows = db.getReadableDatabase().rawQuery(
                "SELECT actor_id,action,target_id,subject_id FROM local_mutation_events", null)) {
            assertTrue(rows.moveToFirst()); assertEquals(db.getAdminIdByEmail(EMAIL), rows.getString(0));
            assertEquals("LEGACY_ATTENDANCE_RECORD", rows.getString(1));
            assertEquals("S1", rows.getString(2)); assertEquals("QA", rows.getString(3));
        }
    }

    @Test public void sameEmailNewSessionRejectsOldCameraResult() throws Exception {
        launch(); AccessPolicy.signOut(); AccessPolicy.signIn(EMAIL); result();
        assertEquals(0, count("checkin_history"));
    }

    @Test public void anotherRequestOnSameDayDoesNotDuplicateAttendanceOrAudit() throws Exception {
        launch(); result(); launch(); result();
        assertEquals(1, count("checkin_history")); assertEquals(1, count("local_mutation_events"));
    }

    @Test public void enrollmentPhotoPayloadIsNotAcceptedAsCheckin() throws Exception {
        launch(); activity.onActivityResult(300, Activity.RESULT_OK,
                new Intent().putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, true)
                        .putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, "synthetic-path"));
        result(); assertEquals(0, count("checkin_history"));
    }

    @Test public void recreatedActivityDoesNotAcceptUnrestoredRequest() throws Exception {
        launch();
        // Mở mới hoàn toàn (không có trạng thái đã lưu) thì kết quả cũ không được nhận.
        activity = Robolectric.buildActivity(StudentManagementActivity.class, activity.getIntent()).setup().get();
        result();
        assertEquals(0, count("checkin_history")); assertEquals(0, count("local_mutation_events"));
    }

    @Test public void permissionRevocationRejectsCameraResult() throws Exception {
        launch(); db.getWritableDatabase().execSQL("UPDATE admin SET role='STUDENT' WHERE email=?", new Object[]{EMAIL});
        result(); assertEquals(0, count("checkin_history"));
    }

    @Test public void removedEnrollmentRejectsCameraResult() throws Exception {
        launch(); db.getWritableDatabase().execSQL("DELETE FROM enrollments");
        result(); assertEquals(0, count("checkin_history"));
    }

    @Test public void canceledRequestCannotBeReplayed() throws Exception {
        launch(); activity.onActivityResult(300, Activity.RESULT_CANCELED, null); result();
        assertEquals(0, count("checkin_history"));
    }

    @Test public void unmatchedRequestCannotBeReplayed() throws Exception {
        launch(); activity.onActivityResult(300, Activity.RESULT_OK, new Intent()); result();
        assertEquals(0, count("checkin_history"));
    }

    @Test public void unrequestedResultDoesNotWrite() {
        result(); assertEquals(0, count("checkin_history"));
    }

    @Test public void unavailableAuditRollsBackAttendanceWithoutCrashingCallback() throws Exception {
        launch(); db.getWritableDatabase().execSQL("CREATE TRIGGER deny_callback_audit BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'Synthetic failure'); END");
        result(); assertEquals(0, count("checkin_history")); assertEquals(0, count("local_mutation_events"));
    }
}
