package com.iritech.irissample;

import android.content.Context;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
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
public class DashboardRepositoryRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private String teacher;
    private AndroidSyncPrefs prefs;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin("super@example.invalid", "test-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("teacher@example.invalid", "test-password", "Teacher", "", "", "", null, "", "GV1"));
        assertTrue(db.insertAdmin("other@example.invalid", "test-password", "Other", "", "", "", null, "", "GV2"));
        teacher = db.getAdminIdByEmail("teacher@example.invalid");
        assertTrue(db.createSubject("A", "First", null, teacher, teacher) > 0);
        assertTrue(db.createSubject("B", "Second", null, teacher, teacher) > 0);
        assertTrue(db.createSubject("C", "Other", null, teacher, db.getAdminIdByEmail("other@example.invalid")) > 0);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES"
                + "('S1','Shared'),('S2','Withdrawn'),('S3','Other'),('S4','No enrollment'),('S5','Deleted')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES"
                + "('S1','A'),('S1','B'),('S2','A'),('S3','C'),('S5','A')");
        db.getWritableDatabase().execSQL("UPDATE enrollments SET enrollment_status='Enrolled'");
        db.getWritableDatabase().execSQL("UPDATE students SET deleted_at=1 WHERE student_id='S5'");
    }

    @After public void cleanup() {
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    private DashboardRepository repository() {
        return new DashboardRepository(context, ExistingStudentEnrollmentRepository.identity(context));
    }

    private static String summaryJson(String actor) {
        return "{\"scope\":\"GLOBAL\",\"actor_id\":\"" + actor + "\","
                + "\"denominator\":\"FIRST_OPEN_ROSTER_ALL_STATUSES\","
                + "\"total_sessions\":3,\"opened_sessions\":2,"
                + "\"states\":{\"DRAFT\":1,\"OPEN\":1,\"CLOSED\":1},"
                + "\"eligible_entries\":2,\"present_entries\":1,\"present_percent\":50.0,"
                + "\"counts\":{\"ON_TIME\":1,\"LATE\":0,\"ABSENT\":0,\"EXCUSED\":0,\"UNRECORDED\":1}}";
    }

    @Test public void onlineSummaryUsesScopedEndpointAndNeverChangesLocalCounts() {
        prefs.setServerMode(true); prefs.setServerUrl("https://example.invalid/");
        prefs.setServerAccountId("super"); prefs.setScopeSignature("scope"); prefs.setAuthToken("synthetic-access");
        DashboardRepository repo = new DashboardRepository(context,
                ExistingStudentEnrollmentRepository.identity(context), chain -> {
                    assertEquals("/api/v1/dashboard/session-summary", chain.request().url().encodedPath());
                    assertNull(chain.request().url().query());
                    assertEquals("Bearer synthetic-access", chain.request().header("Authorization"));
                    return new okhttp3.Response.Builder().request(chain.request())
                            .protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                            .body(okhttp3.ResponseBody.create(okhttp3.MediaType.get("application/json"), summaryJson("super"))).build();
                });
        DashboardRepository.Snapshot result = repo.load();
        assertTrue(result.online); assertNotNull(result.sessions);
        assertEquals(3, result.subjects); assertEquals(3, result.students);
        assertEquals(Long.valueOf(2), result.sessions.eligible_entries);
        assertEquals(Double.valueOf(50), result.sessions.present_percent);
    }

    @Test public void wrongPrincipalOnlineProjectionIsUnavailableRatherThanZero() {
        prefs.setServerMode(true); prefs.setServerUrl("https://example.invalid/");
        prefs.setServerAccountId("super"); prefs.setScopeSignature("scope"); prefs.setAuthToken("synthetic-access");
        DashboardRepository repo = new DashboardRepository(context,
                ExistingStudentEnrollmentRepository.identity(context), chain -> new okhttp3.Response.Builder()
                        .request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1).code(200).message("OK")
                        .body(okhttp3.ResponseBody.create(okhttp3.MediaType.get("application/json"), summaryJson("other"))).build());
        DashboardRepository.Snapshot result = repo.load();
        assertTrue(result.online); assertNull(result.sessions);
        assertEquals(3, result.subjects);
    }

    @Test public void summaryRejectsBadDenominatorsCountsAndFalseZeroPercent() {
        com.google.gson.Gson gson = new com.google.gson.Gson();
        DashboardSessionSummary value = gson.fromJson(summaryJson("super"), DashboardSessionSummary.class);
        value.validate("super", true);
        value.counts.put("UNRECORDED", 2L);
        assertThrows(IllegalArgumentException.class, () -> value.validate("super", true));
        DashboardSessionSummary zero = gson.fromJson(summaryJson("super"), DashboardSessionSummary.class);
        for (String key : zero.counts.keySet()) zero.counts.put(key, 0L);
        zero.eligible_entries = 0L; zero.present_entries = 0L; zero.present_percent = null;
        zero.validate("super", true);
        zero.present_percent = 0.0;
        assertThrows(IllegalArgumentException.class, () -> zero.validate("super", true));
        assertThrows(SecurityException.class, () -> zero.validate("super", false));
    }

    @Test public void superCountsOnlyStudentsEnrolledInActiveCoursesAndAdminAccounts() {
        DashboardRepository.Snapshot result = repository().load();
        assertTrue(result.global);
        assertEquals(3, result.subjects); assertEquals(3, result.students); assertEquals(2, result.instructors);
    }

    @Test public void endedFutureAndMalformedSemestersAreNotCurrent() {
        db.getWritableDatabase().execSQL("UPDATE subjects SET semester_start_date='01/01/2000',"
                + "semester_end_date='31/03/2000' WHERE subject_id='A'");
        db.getWritableDatabase().execSQL("UPDATE subjects SET semester_start_date='01/01/2999' WHERE subject_id='B'");
        db.getWritableDatabase().execSQL("UPDATE subjects SET semester_end_date='not-a-date' WHERE subject_id='C'");
        DashboardRepository.Snapshot result = repository().load();
        assertEquals(0, result.subjects); assertEquals(0, result.students);
        db.getWritableDatabase().execSQL("UPDATE subjects SET semester_start_date='01/01/2000',"
                + "semester_end_date='31/12/2999' WHERE subject_id='B'");
        result = repository().load();
        assertEquals(1, result.subjects); assertEquals(1, result.students);
    }

    @Test public void teacherCountsDistinctCurrentMembersOnlyInOwnCourses() {
        AccessPolicy.signIn("teacher@example.invalid");
        DashboardRepository.Snapshot result = repository().load();
        assertFalse(result.global);
        assertEquals(2, result.subjects); assertEquals(2, result.students); assertEquals(-1, result.instructors);
        assertEquals(2, result.missingCount);
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.unenrollStudentFromSubject("S2", "A"));
        AccessPolicy.signIn("teacher@example.invalid");
        assertEquals(1, repository().load().students);
    }

    @Test public void zeroCoursesGivesRealZeroAndReassignmentRefreshesScope() {
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.assignInstructor("A", null));
        assertTrue(db.assignInstructor("B", null));
        AccessPolicy.signIn("teacher@example.invalid");
        DashboardRepository.Snapshot result = repository().load();
        assertEquals(0, result.subjects); assertEquals(0, result.students);
        AccessPolicy.signIn("other@example.invalid");
        result = repository().load();
        assertEquals(1, result.subjects); assertEquals(1, result.students);
    }

    @Test public void capturedPrincipalCannotReadAfterSwitchOrLogout() {
        DashboardRepository captured = repository();
        AccessPolicy.signIn("teacher@example.invalid");
        assertThrows(SecurityException.class, captured::load);
        AccessPolicy.signOut();
        assertThrows(SecurityException.class, captured::load);
    }

    @Test public void changedServerOrRevokedScopeCannotReadOldSnapshot() {
        DashboardRepository captured = repository();
        prefs.setServerUrl("https://changed.example.invalid");
        assertThrows(SecurityException.class, captured::load);
        captured = repository();
        prefs.setScopeInvalid(true);
        assertThrows(SecurityException.class, captured::load);
    }

    @Test public void currentRoleIsReadFromDatabaseRatherThanIntentOrCapturedRole() {
        DashboardRepository captured = repository();
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email='super@example.invalid'");
        DashboardRepository.Snapshot result = captured.load();
        assertFalse(result.global); assertEquals(0, result.subjects); assertEquals(0, result.students);
        db.getWritableDatabase().execSQL("UPDATE admin SET role='UNKNOWN' WHERE email='super@example.invalid'");
        assertThrows(SecurityException.class, captured::load);
    }

    @Test public void queuedGlobalSnapshotIsRejectedAfterRoleDemotionOrIdentityChange() {
        DashboardRepository captured = repository();
        DashboardRepository.Snapshot global = captured.load();
        assertTrue(captured.canPublish(global));
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email='super@example.invalid'");
        assertFalse(captured.canPublish(global));
        DashboardRepository.Snapshot scoped = captured.load();
        assertTrue(captured.canPublish(scoped));
        AccessPolicy.signIn("teacher@example.invalid");
        assertFalse(captured.canPublish(scoped));
        AccessPolicy.signOut();
        assertFalse(captured.canPublish(global));
        assertFalse(captured.canPublish(null));
    }
}
