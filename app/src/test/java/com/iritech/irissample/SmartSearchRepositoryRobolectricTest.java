package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import org.robolectric.annotation.Config;
import java.util.List;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class SmartSearchRepositoryRobolectricTest {
    private Context context;
    private DatabaseHelper db;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        StudentSession.clear(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("super@example.invalid", "fixture-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("teacher@example.invalid", "fixture-password", "Teacher", "", "", "", null, "", "T01"));
        String teacher = db.getAdminIdByEmail("teacher@example.invalid");
        db.createSubject("OWN", "Lập trình Android", null, teacher, teacher);
        db.createSubject("OTHER", "Hidden Course", null, db.getAdminIdByEmail("super@example.invalid"), null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Nguyễn Văn Đạt'),('S2','Hidden Student'),('S3','Retained Student')");
        db.getWritableDatabase().execSQL("UPDATE students SET deleted_at=1 WHERE student_id='S3'");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','OWN'),('S2','OTHER'),('S3','OWN')");
    }
    @After public void cleanup() {
        StudentSession.clear(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }
    private SmartSearchRepository repository() {
        return new SmartSearchRepository(context, ExistingStudentEnrollmentRepository.identity(context),
                db.getAdminRole(AccessPolicy.email()));
    }
    private static boolean contains(List<SmartSearchEngine.Entry> rows, String id) {
        return rows.stream().anyMatch(row -> row.id.equals(id));
    }
    @Test public void teacherOnlySeesAssignedCoursesAndActiveEnrolledStudents() {
        AccessPolicy.signIn("teacher@example.invalid");
        List<SmartSearchEngine.Entry> rows = repository().load();
        assertEquals(2, rows.size()); assertTrue(contains(rows, "OWN")); assertTrue(contains(rows, "S1"));
        assertFalse(contains(rows, "OTHER")); assertFalse(contains(rows, "S2")); assertFalse(contains(rows, "S3"));
    }
    @Test public void superSeesAllActiveRowsAndDoesNotExposeDeletedStudents() {
        List<SmartSearchEngine.Entry> rows = repository().load();
        assertEquals(4, rows.size()); assertFalse(contains(rows, "S3"));
    }
    @Test public void staleIdentityAndRoleDowngradeFailClosed() {
        SmartSearchRepository old = repository();
        AccessPolicy.signIn("teacher@example.invalid");
        assertFalse(old.current()); assertThrows(SecurityException.class, old::load);
        SmartSearchRepository teacher = repository();
        db.getWritableDatabase().execSQL("UPDATE admin SET role='UNSUPPORTED' WHERE email='teacher@example.invalid'");
        assertFalse(teacher.current());
    }
    @Test public void resultTapRechecksRevokedOwnershipAndDeletedRows() {
        AccessPolicy.signIn("teacher@example.invalid");
        SmartSearchRepository repository = repository();
        List<SmartSearchEngine.Entry> rows = repository.load();
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=NULL WHERE subject_id='OWN'");
        for (SmartSearchEngine.Entry row : rows) assertFalse(repository.visible(row));
    }
    @Test public void activityRejectsMissingIdentityAndForgedRole() {
        try (var missing = Robolectric.buildActivity(SmartSearchActivity.class).create()) {
            assertTrue(missing.get().isFinishing());
        }
        Bundle identity = ExistingStudentEnrollmentRepository.identity(context);
        identity.putString("search_role", "ADMIN");
        try (var forged = Robolectric.buildActivity(SmartSearchActivity.class,
                new Intent(context, SmartSearchActivity.class).putExtra("search_identity", identity)).create()) {
            assertTrue(forged.get().isFinishing());
        }
    }

    private static Button button(View view, String label) {
        if (view instanceof Button && label.equals(((Button) view).getText().toString())) return (Button) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                Button result = button(group.getChildAt(i), label);
                if (result != null) return result;
            }
        }
        return null;
    }
    private static String text(View view) {
        StringBuilder output = new StringBuilder();
        if (view instanceof TextView) output.append(((TextView) view).getText());
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) output.append(text(group.getChildAt(i))).append('\n');
        }
        return output.toString();
    }
    private static void await(SmartSearchActivity activity, String expected) throws Exception {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(8);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (text(activity.getWindow().getDecorView()).contains(expected)) return;
            Thread.sleep(15);
        } while (System.nanoTime() < deadline);
        fail("Search/assistant result not delivered");
    }

    @Test public void assistantRequiresConfirmationAndPassesProfileIdentity() throws Exception {
        try (ActivityController<SmartSearchActivity> controller = Robolectric.buildActivity(
                SmartSearchActivity.class, SmartSearchActivity.intent(context)).setup()) {
            SmartSearchActivity activity = controller.get();
            await(activity, "Hiển thị");
            ((EditText) activity.findViewById(R.id.smartSearchQuery)).setText("Cho tôi mở hồ sơ của tôi");
            button(activity.getWindow().getDecorView(), context.getString(R.string.assistant_submit)).performClick();
            await(activity, "Mình đề xuất:");
            assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
            button(activity.getWindow().getDecorView(), context.getString(R.string.search_profile)).performClick();
            Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(opened); assertEquals(ProfileActivity.class.getName(), opened.getComponent().getClassName());
            assertEquals(AccessPolicy.email(), opened.getStringExtra("USER_EMAIL"));
            assertNotNull(opened.getBundleExtra(ProfileActivity.IDENTITY));
        }
    }

    @Test public void assistantEntitySearchFindsActualScopedStudentWithoutBackendChange() throws Exception {
        AccessPolicy.signIn("teacher@example.invalid");
        try (ActivityController<SmartSearchActivity> controller = Robolectric.buildActivity(
                SmartSearchActivity.class, SmartSearchActivity.intent(context)).setup()) {
            SmartSearchActivity activity = controller.get();
            await(activity, "Hiển thị");
            ((EditText) activity.findViewById(R.id.smartSearchQuery)).setText("Tìm sinh viên Nguyễn Văn Đạt");
            button(activity.getWindow().getDecorView(), context.getString(R.string.assistant_submit)).performClick();
            await(activity, "Mình đề xuất:");
            button(activity.getWindow().getDecorView(), context.getString(R.string.assistant_search_for, "nguyen van dat")).performClick();
            await(activity, "Sinh viên · S1");
            assertFalse(text(activity.getWindow().getDecorView()).contains("Hidden Student"));
            button(activity.getWindow().getDecorView(), context.getString(R.string.search_open, "Nguyễn Văn Đạt")).performClick();
            Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
            assertEquals("S1", opened.getStringExtra("student_id"));
            assertEquals(StudentDetailActivity.class.getName(), opened.getComponent().getClassName());
        }
    }
}
