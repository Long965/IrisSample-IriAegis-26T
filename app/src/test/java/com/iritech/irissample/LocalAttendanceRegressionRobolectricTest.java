package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Looper;
import com.iritech.irissample.database.face.FaceDatabase;
import java.lang.reflect.Field;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Exercises the production Activity result handlers; no camera/Liveness success is claimed. */
@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 34)
public class LocalAttendanceRegressionRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private static final String EMAIL = "local-qa@example.test";

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        db.getWritableDatabase().execSQL("INSERT INTO admin(admin_id,email,password,role,full_name) VALUES('A',?,'unused','SUPER_ADMIN','QA')", new Object[]{EMAIL});
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('M','Math')");
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S','Student')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S','M','Enrolled')");
        AccessPolicy.signIn(EMAIL);
    }
    @After public void cleanup() {
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void set(Object activity, String name, Object value) throws Exception {
        Field field = activity.getClass().getDeclaredField(name); field.setAccessible(true); field.set(activity, value);
    }
    private void drain(Object activity, String fieldName) throws Exception {
        Field field = activity.getClass().getDeclaredField(fieldName); field.setAccessible(true);
        ((ExecutorService) field.get(activity)).submit(() -> {}).get(20, TimeUnit.SECONDS);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private int rows() {
        try (Cursor cursor = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM checkin_history", null)) {
            assertTrue(cursor.moveToFirst()); return cursor.getInt(0);
        }
    }
    private Intent matched(String id) {
        return new Intent().putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, true)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, id);
    }
    @Test public void studentListRechecksEnrollmentAndPermissionAfterCapture() throws Exception {
        Intent intent = new Intent().putExtra("subject_id", "M").putExtra("USER_EMAIL", EMAIL);
        try (org.robolectric.android.controller.ActivityController<StudentListActivity> controller =
                     Robolectric.buildActivity(StudentListActivity.class, intent).setup()) {
            StudentListActivity activity = controller.get();
            db.getWritableDatabase().delete("enrollments", null, null);
            set(activity, "pendingLocalStudentId", "S");
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("S")); drain(activity, "attendanceWorker");
            assertEquals(0, rows());
            db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S','M','Enrolled')");
            AccessPolicy.signOut();
            set(activity, "pendingLocalStudentId", "S");
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("S")); drain(activity, "attendanceWorker");
            assertEquals(0, rows());
        }
    }
    @Test public void studentListUsesSameIdempotentWriterAndChecksResultId() throws Exception {
        Intent intent = new Intent().putExtra("subject_id", "M").putExtra("USER_EMAIL", EMAIL);
        try (org.robolectric.android.controller.ActivityController<StudentListActivity> controller =
                     Robolectric.buildActivity(StudentListActivity.class, intent).setup()) {
            StudentListActivity activity = controller.get();
            set(activity, "pendingLocalStudentId", "S");
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("OTHER")); drain(activity, "attendanceWorker");
            assertEquals(0, rows());
            set(activity, "pendingLocalStudentId", "S");
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("S")); drain(activity, "attendanceWorker");
            set(activity, "pendingLocalStudentId", "S");
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("S")); drain(activity, "attendanceWorker");
            assertEquals(1, rows());
        }
    }
    @Test public void studentListPendingCameraIdentitySurvivesRecreationAndIsConsumedOnce() throws Exception {
        Intent intent = new Intent().putExtra("subject_id", "M").putExtra("USER_EMAIL", EMAIL);
        Bundle state = new Bundle();
        try (org.robolectric.android.controller.ActivityController<StudentListActivity> controller =
                     Robolectric.buildActivity(StudentListActivity.class, intent).setup()) {
            set(controller.get(), "pendingLocalStudentId", "S"); controller.get().onSaveInstanceState(state);
        }
        try (org.robolectric.android.controller.ActivityController<StudentListActivity> controller =
                     Robolectric.buildActivity(StudentListActivity.class, intent).create(state).start().resume()) {
            StudentListActivity activity = controller.get();
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("S")); drain(activity, "attendanceWorker");
            assertEquals(1, rows());
            activity.onActivityResult(1002, Activity.RESULT_OK, matched("S")); drain(activity, "attendanceWorker");
            assertEquals(1, rows());
        }
    }
}
