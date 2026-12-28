package com.iritech.irissample;

import com.iritech.irissample.face.FaceModelConfig;

import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.view.View;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.shadows.ShadowAlertDialog;
import org.robolectric.annotation.Config;
import java.util.Arrays;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AttendanceReferenceRobolectricTest {
    private static final String SUPER_EMAIL = "attendance_ref_super_qa@example.invalid";
    private static final String SUBJECT_ID = "QA_REF_SUBJECT";

    private Context context;
    private android.content.SharedPreferences modelPrefs;
    private String previousModel;
    private DatabaseHelper db;

    @Before public void setUp() {
        context = RuntimeEnvironment.getApplication();
        // This suite seeds and asserts the legacy MBF column, not the separate R50 gallery.
        modelPrefs = context.getSharedPreferences("face_model_config", Context.MODE_PRIVATE);
        previousModel = modelPrefs.getString("active_512_model", null);
        FaceModelConfig.setActiveModel(context, FaceModelConfig.MODEL_MBF);
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER_EMAIL, "test-only-password", "QA Admin", "", "", "", null, ""));
        insertSubject();
        AccessPolicy.signIn(SUPER_EMAIL);
    }

    @After public void tearDown() {
        try {
            AccessPolicy.signOut();
            DatabaseHelper.resetInstance();
            context.deleteDatabase("attendance.db");
        } finally {
            if (modelPrefs != null) modelPrefs.edit().putString("active_512_model", previousModel).apply();
        }
    }

    @Test public void emptyCourseCanBeManagedButCannotStartAttendance() {
        assertFalse(AttendanceRoster.hasStudents(context, SUBJECT_ID));
        StudentListActivity activity = launchStudentList();
        assertFalse(activity.findViewById(R.id.btnIdentify).isEnabled());
        assertFalse(activity.findViewById(R.id.btnQrAttendance).isEnabled());
        assertTrue(Robolectric.buildActivity(StudentListActivity.class,
                StudentListActivity.checkinIntent(context, SUBJECT_ID)).create().get().isFinishing());
    }

    @Test public void rosterRejectsUnenrolledAndDisabledStudents() {
        insertStudent("QA_MEMBER", null);
        assertTrue(AttendanceRoster.hasStudents(context, SUBJECT_ID));
        assertFalse(AttendanceRoster.hasStudents(context, "OTHER"));
        db.getWritableDatabase().execSQL("UPDATE enrollments SET enrollment_status='Not Enrolled'");
        assertFalse(AttendanceRoster.hasStudents(context, SUBJECT_ID));
        db.getWritableDatabase().execSQL("UPDATE enrollments SET enrollment_status='Enrolled'");
        db.getWritableDatabase().execSQL("UPDATE students SET deleted_at=1");
        assertFalse(AttendanceRoster.hasStudents(context, SUBJECT_ID));
    }

    @Test public void searchWithoutResultsDoesNotDisableAttendanceForAnEnrolledCourse() {
        insertStudent("QA_MEMBER", null);
        StudentListActivity activity = launchStudentList();
        activity.edtSearch.setText("no-matching-student");
        assertEquals(0, activity.adapter.getCount());
        assertTrue(activity.findViewById(R.id.btnIdentify).isEnabled());
    }

    @Test public void studentWithoutReferenceCannotOpenAttendanceCamera() {
        insertStudent("QA_ATT_NO_REF", null);

        StudentListActivity activity = launchStudentList();
        selectFirstStudent(activity);
        assertTrue(activity.findViewById(R.id.btnIdentify).performClick());

        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        TextView message = dialog.findViewById(android.R.id.message);
        assertNotNull(message);
        assertTrue(message.getText().toString().contains("khuôn mặt tham chiếu"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
        assertEquals(0, countRows(DatabaseHelper.TABLE_CHECKIN_HISTORY));
        assertNull(studentColumn("QA_ATT_NO_REF", DatabaseHelper.COL_PHOTO_PATH));
        assertNull(studentColumn("QA_ATT_NO_REF", DatabaseHelper.COL_FACE_EMBEDDING));
    }

    @Test public void studentWithReferenceReachesPasswordStep() {
        insertStudent("QA_ATT_HAS_REF", vector());

        StudentListActivity activity = launchStudentList();
        selectFirstStudent(activity);
        assertTrue(activity.findViewById(R.id.btnIdentify).performClick());

        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        assertEquals("Nhập mật khẩu", Shadows.shadowOf(dialog).getTitle().toString());
    }

    @Test public void attendanceToolsPassCourseIdentityAndRejectRevokedSession() {
        StudentListActivity activity = launchStudentList();
        View tools = activity.findViewById(R.id.btnCourseMore);
        assertNotNull(tools); tools.performClick();
        androidx.appcompat.app.AlertDialog dialog = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getListView().performItemClick(null, 0, 0);
        Intent launched = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(AttendanceExceptionActivity.class.getName(), launched.getComponent().getClassName());
        assertEquals(SUBJECT_ID, launched.getStringExtra("subject_id")); assertNotNull(launched.getBundleExtra("identity"));
        tools.performClick(); dialog = (androidx.appcompat.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        AccessPolicy.signOut(); dialog.getListView().performItemClick(null, 0, 0);
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    private TextView findText(View view, String text) {
        if (view instanceof TextView && text.contentEquals(((TextView)view).getText())) return (TextView)view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup parent = (android.view.ViewGroup)view;
            for (int i = 0; i < parent.getChildCount(); i++) { TextView found = findText(parent.getChildAt(i), text); if (found != null) return found; }
        }
        return null;
    }

    private StudentListActivity launchStudentList() {
        Intent intent = new Intent(context, StudentListActivity.class)
                .putExtra("subject_id", SUBJECT_ID)
                .putExtra("USER_EMAIL", SUPER_EMAIL)
                .putExtra("USER_ROLE", "SUPER_ADMIN");
        StudentListActivity activity = Robolectric.buildActivity(StudentListActivity.class, intent).setup().get();
        StudentListTestAwait.loaded(activity);
        assertFalse(activity.isFinishing());
        return activity;
    }

    private void selectFirstStudent(StudentListActivity activity) {
        assertNotNull(activity.adapter);
        View row = activity.adapter.getView(0, null, activity.listViewStudents);
        row.findViewById(R.id.layoutRoot).performClick();
    }

    private void insertSubject() {
        ContentValues subject = new ContentValues();
        subject.put(DatabaseHelper.COL_SUBJECT_ID, SUBJECT_ID);
        subject.put(DatabaseHelper.COL_SUBJECT_NAME, "QA Reference Subject");
        subject.put(DatabaseHelper.COL_TIME_SLOT, "Thứ 2 - 7:00 đến 9:00");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_SUBJECTS, null, subject);
    }

    private void insertStudent(String studentId, float[] embedding) {
        ContentValues student = new ContentValues();
        student.put(DatabaseHelper.COL_STUDENT_ID, studentId);
        student.put(DatabaseHelper.COL_FULL_NAME, "QA " + studentId);
        student.put(DatabaseHelper.COL_CHECKIN_PASSWORD, "1234");
        if (embedding != null) {
            student.put(DatabaseHelper.COL_FACE_EMBEDDING_512,
                    com.iritech.irissample.database.face.Mbf512EmbeddingConverter.fromMbf512(embedding));
        }
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_STUDENTS, null, student);
        if (embedding != null) {
            com.iritech.irissample.database.face.R50Schema.ensure(db.getWritableDatabase()::execSQL);
            ContentValues r50 = new ContentValues();
            r50.put("entity_id", studentId);
            r50.put("user_type", "students");
            r50.put("full_name", "QA " + studentId);
            r50.put("embedding_blob", com.iritech.irissample.database.face.Mbf512EmbeddingConverter.fromMbf512(embedding));
            r50.put("updated_at", System.currentTimeMillis());
            db.getWritableDatabase().insertWithOnConflict("face_embeddings_r50", null, r50,
                    android.database.sqlite.SQLiteDatabase.CONFLICT_REPLACE);
        }

        ContentValues enrollment = new ContentValues();
        enrollment.put(DatabaseHelper.COL_STUDENT_ID, studentId);
        enrollment.put(DatabaseHelper.COL_SUBJECT_ID, SUBJECT_ID);
        enrollment.put(DatabaseHelper.COL_ENROLLMENT_STATUS, "Enrolled");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_ENROLLMENTS, null, enrollment);
    }

    private int countRows(String table) {
        try (Cursor cursor = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            return cursor.moveToFirst() ? cursor.getInt(0) : 0;
        }
    }

    private String studentColumn(String studentId, String column) {
        try (Cursor cursor = db.getReadableDatabase().rawQuery(
                "SELECT " + column + " FROM students WHERE student_id = ?", new String[]{studentId})) {
            if (!cursor.moveToFirst() || cursor.isNull(0)) return null;
            return cursor.getString(0);
        }
    }

    private static float[] vector() {
        float[] values = new float[com.iritech.irissample.database.face.Mbf512SimilarityCalculator.VECTOR_DIMENSION];
        Arrays.fill(values, 0.1f);
        values[0] = 0.5f;
        return values;
    }
}
