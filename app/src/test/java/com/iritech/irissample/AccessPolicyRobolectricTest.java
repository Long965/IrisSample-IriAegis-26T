package com.iritech.irissample;

import static org.junit.Assert.*;

import android.content.Intent;
import android.content.ContentValues;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class AccessPolicyRobolectricTest {
    private static final String SUPER = "policy_super@example.invalid";
    private static final String TEACHER = "policy_teacher@example.invalid";
    private DatabaseHelper db;

    @Before public void setUp() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super", "", "", "", null, ""));
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Teacher", null, null, null, null, null, "GV-QA"));
        String teacherId = db.getAdminIdByEmail(TEACHER);
        assertTrue(db.createSubject("OWN", "Owned", null, teacherId, teacherId) != -1);
        assertTrue(db.createSubject("OTHER", "Other", null, db.getAdminIdByEmail(SUPER), null) != -1);
    }

    @After public void tearDown() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void noSessionDeniesEveryActionEvenWhenIntentClaimsSuperAdmin() {
        for (AccessPolicy.Action action : AccessPolicy.Action.values()) {
            assertFalse(action.name(), AccessPolicy.can(db, action, "OWN"));
        }
        assertTrue(Robolectric.buildActivity(AdminListActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).setup().get().isFinishing());
    }

    @Test public void teacherCannotUseAnotherCourseIdOrGlobalStudentList() {
        AccessPolicy.signIn(TEACHER);
        for (AccessPolicy.Action action : new AccessPolicy.Action[]{
                AccessPolicy.Action.SUBJECT_VIEW, AccessPolicy.Action.SUBJECT_EDIT,
                AccessPolicy.Action.STUDENT_VIEW, AccessPolicy.Action.STUDENT_EDIT,
                AccessPolicy.Action.STUDENT_IMPORT, AccessPolicy.Action.STUDENT_UNENROLL,
                AccessPolicy.Action.ATTENDANCE}) {
            assertTrue(action.name(), AccessPolicy.can(db, action, "OWN"));
            assertFalse(action.name(), AccessPolicy.can(db, action, "OTHER"));
            assertFalse(action.name(), AccessPolicy.can(db, action, null));
        }
        assertFalse(AccessPolicy.can(db, AccessPolicy.Action.STUDENT_GLOBAL_VIEW, null));
        assertTrue(Robolectric.buildActivity(StudentListActivity.class,
                new Intent().putExtra("USER_EMAIL", TEACHER).putExtra("subject_id", "OTHER"))
                .setup().get().isFinishing());
    }

    @Test public void superAdminMayReadAnyCourseButCannotSendEmail() {
        AccessPolicy.signIn(SUPER);
        assertTrue(AccessPolicy.can(db, AccessPolicy.Action.STUDENT_VIEW, "OWN"));
        assertTrue(AccessPolicy.can(db, AccessPolicy.Action.STUDENT_VIEW, "OTHER"));
        assertTrue(AccessPolicy.can(db, AccessPolicy.Action.STUDENT_GLOBAL_VIEW, null));
        assertFalse(AccessPolicy.can(db, AccessPolicy.Action.EMAIL_SEND, "OWN"));
    }

    @Test public void forgedIntentEmailCannotOpenAnotherProfile() {
        AccessPolicy.signIn(TEACHER);
        assertTrue(Robolectric.buildActivity(ProfileActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).setup().get().isFinishing());
    }

    @Test public void teacherCannotOpenTeacherAdministrationOrBackup() {
        AccessPolicy.signIn(TEACHER);
        assertTrue(Robolectric.buildActivity(AdminListActivity.class,
                new Intent().putExtra("USER_EMAIL", TEACHER)).setup().get().isFinishing());
        assertTrue(Robolectric.buildActivity(BackupRestoreActivity.class,
                new Intent().putExtra("USER_EMAIL", TEACHER)).setup().get().isFinishing());
    }

    @Test public void superAdminCannotEditAnotherSuperAdminThroughTeacherScreen() {
        AccessPolicy.signIn(SUPER);
        assertTrue(Robolectric.buildActivity(AdminDetailActivity.class,
                new Intent().putExtra("SUPER_ADMIN_EMAIL", SUPER)
                        .putExtra("TARGET_ADMIN_EMAIL", SUPER)).setup().get().isFinishing());
    }

    @Test public void teacherCannotEditStudentOnlyEnrolledInAnotherCourse() {
        ContentValues student = new ContentValues();
        student.put(DatabaseHelper.COL_STUDENT_ID, "S1");
        student.put(DatabaseHelper.COL_FULL_NAME, "Student");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_STUDENTS, null, student);
        ContentValues enrollment = new ContentValues();
        enrollment.put(DatabaseHelper.COL_STUDENT_ID, "S1");
        enrollment.put(DatabaseHelper.COL_SUBJECT_ID, "OTHER");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_ENROLLMENTS, null, enrollment);
        AccessPolicy.signIn(TEACHER);
        assertFalse(AccessPolicy.canEditStudent(db, "OWN", "S1"));
        assertTrue(AccessPolicy.canEditStudent(db, "OWN", "NEW"));
        enrollment.put(DatabaseHelper.COL_SUBJECT_ID, "OWN");
        db.getWritableDatabase().insertOrThrow(DatabaseHelper.TABLE_ENROLLMENTS, null, enrollment);
        assertTrue(AccessPolicy.canEditStudent(db, "OWN", "S1"));
        AccessPolicy.signIn(SUPER);
        assertTrue(AccessPolicy.canEditStudent(db, null, "S1"));
    }
}
