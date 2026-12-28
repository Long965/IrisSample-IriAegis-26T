package com.iritech.irissample;

import android.content.Context;
import com.iritech.irissample.database.face.FaceDatabase;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class StudentDetailRepositoryRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("super@example.invalid", "test-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("teacher@example.invalid", "test-password", "Teacher", "", "", "", null, "", "TEACHER"));
        String teacherId = db.getAdminIdByEmail("teacher@example.invalid");
        db.createSubject("OWN", "Own", null, teacherId, teacherId);
        db.createSubject("OTHER", "Other", null, db.getAdminIdByEmail("super@example.invalid"), null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Student One'),('S2','Student Two')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('S1','OWN','Enrolled'),('S1','OTHER','Enrolled'),('S2','OTHER','Enrolled')");
        db.getWritableDatabase().execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) "
                + "VALUES('S1','OWN','02/12/2026','08:00:00'),('S1','OTHER','01/12/2026','09:00:00')");
    }
    @After public void cleanup() {
        worker.shutdownNow(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @Test public void teacherProjectionOnlyIncludesAssignedCoursesAndHistory() {
        AccessPolicy.signIn("teacher@example.invalid");
        StudentDetailRepository repository = new StudentDetailRepository(context, AccessPolicy.email());
        StudentDetailRepository.Profile profile = repository.load("S1");
        assertEquals(1, profile.courses.size()); assertEquals("OWN", profile.courses.get(0).id);
        assertEquals(1, profile.reportCourses.size()); assertEquals("OWN", profile.reportCourses.get(0).id);
        assertEquals(1, profile.history.size()); assertEquals("OWN", profile.history.get(0).courseId);
        assertThrows(SecurityException.class, () -> repository.load("S2"));
    }
    @Test public void superAdminCanViewRetainedHistoryAfterWithdrawal() {
        assertTrue(db.unenrollStudentFromSubject("S1", "OWN"));
        StudentDetailRepository.Profile profile = new StudentDetailRepository(context, AccessPolicy.email()).load("S1");
        assertEquals(1, profile.courses.size()); assertEquals(2, profile.history.size());
        assertEquals("02/12/2026", profile.history.get(0).date);
    }
    @Test public void identityChangeRejectsExistingRepository() {
        StudentDetailRepository repository = new StudentDetailRepository(context, AccessPolicy.email());
        AccessPolicy.signIn("teacher@example.invalid");
        assertFalse(repository.sameIdentity());
        assertThrows(SecurityException.class, () -> repository.load("S1"));
        assertThrows(SecurityException.class, () -> repository.changeMembership("S1", "OWN", false));
    }
    @Test public void disabledRetainedProfileCanLookUpCoursesWithoutLocalMembershipOrHistory() {
        db.createSubject("SNAPSHOT", "Snapshot only", null, db.getAdminIdByEmail("super@example.invalid"), null);
        db.getWritableDatabase().execSQL("UPDATE students SET deleted_at=1 WHERE student_id='S1'");
        StudentDetailRepository.Profile profile = new StudentDetailRepository(context, AccessPolicy.email()).load("S1");
        assertTrue(profile.disabled);
        assertTrue(profile.availableCourses.isEmpty());
        assertEquals(3, profile.reportCourses.size());
        assertEquals("SNAPSHOT", profile.reportCourses.get(2).id);
        assertEquals(2, profile.courses.size());
        assertEquals(2, profile.history.size());
    }
    @Test public void withdrawingLastAssignedMembershipRevokesTeacherProfileAccess() {
        AccessPolicy.signIn("teacher@example.invalid");
        StudentDetailRepository repository = new StudentDetailRepository(context, AccessPolicy.email());
        repository.changeMembership("S1", "OWN", false);
        assertThrows(SecurityException.class, () -> repository.load("S1"));
    }
    @Test public void addingMembershipPreservesProfileAndRejectsUnownedCourse() throws Exception {
        db.getWritableDatabase().execSQL("DELETE FROM enrollments WHERE student_id='S1' AND subject_id='OTHER'");
        StudentDetailRepository repository = new StudentDetailRepository(context, AccessPolicy.email());
        worker.submit(() -> repository.changeMembership("S1", "OTHER", true)).get(30, TimeUnit.SECONDS);
        StudentDetailRepository.Profile profile = repository.load("S1");
        assertEquals("Student One", profile.name); assertEquals(2, profile.courses.size());
        AccessPolicy.signIn("teacher@example.invalid");
        StudentDetailRepository teacher = new StudentDetailRepository(context, AccessPolicy.email());
        assertThrows(SecurityException.class, () -> teacher.changeMembership("S1", "OTHER", false));
    }
}
