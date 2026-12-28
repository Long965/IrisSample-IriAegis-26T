package com.iritech.irissample;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.database.sqlite.SQLiteDatabase;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Arrays;
import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AttendanceAdjustmentsRobolectricTest {
    private static final String OWNER = "owner.adjust@example.test", OTHER = "other.adjust@example.test";
    private Context context;
    private SQLiteDatabase db;

    @Before public void setUp() {
        reset();
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin("super.adjust@example.test", "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.adjust@example.test");
        assertTrue(helper.insertAdmin(OWNER, "test-only-password", "Owner", null, null, null, null, null, "GV-1"));
        assertTrue(helper.insertAdmin(OTHER, "test-only-password", "Other", null, null, null, null, null, "GV-2"));
        String owner = helper.getAdminIdByEmail(OWNER);
        assertTrue(helper.createSubject("OWN", "Owned", null, owner, owner) != -1);
        db = helper.getWritableDatabase();
        for (String id : new String[]{"A", "B"}) {
            db.execSQL("INSERT INTO students(student_id,full_name) VALUES(?,?)", new Object[]{id, id});
            db.execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,'OWN','Enrolled')", new Object[]{id});
        }
        AccessPolicy.signIn(OWNER);
        for (int day = 1; day <= 4; day++) checkin("A", day);
        checkin("B", 1); // B vắng 3/4 buổi
    }

    @After public void tearDown() { reset(); }

    private void reset() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private void checkin(String student, int day) {
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES(?,'OWN',?,'08:00:00')",
                new Object[]{student, String.format(java.util.Locale.ROOT, "%02d/10/2026", day)});
    }

    private AttendanceSummary summary() { return AttendanceSummary.load(db, "OWN", null, null); }

    @Test public void excusedDayStaysInTheTotalButIsNotAnAbsence() {
        AttendanceAdjustments.excuse(context, "OWN", "B", "02/10/2026", "Ốm có giấy");

        AttendanceSummary.Row row = summary().row("B");

        assertEquals(4, row.total);
        assertEquals(2, row.absent());
        assertEquals(50, row.absentPercent());
        assertEquals(Arrays.asList("03/10/2026", "04/10/2026"), row.absentDays);
        assertEquals(Collections.singletonMap("02/10/2026", "Ốm có giấy"), row.excusedDays);

        AttendanceAdjustments.unexcuse(context, "OWN", "B", "02/10/2026");
        assertEquals(3, summary().row("B").absent());
    }

    @Test public void everyAbsenceExcusedClearsTheWarning() {
        for (int day = 2; day <= 4; day++)
            AttendanceAdjustments.excuse(context, "OWN", "B", "0" + day + "/10/2026", "Đi thi");

        assertEquals(AttendanceSummary.Level.OK, summary().row("B").level());
        assertEquals("", summary().warningText());
    }

    @Test public void excuseForADayTheStudentAttendedChangesNothing() {
        AttendanceAdjustments.excuse(context, "OWN", "A", "02/10/2026", "Nhập nhầm");

        assertEquals(4, summary().row("A").attended);
        assertEquals(0, summary().row("A").absent());
        assertEquals(0, summary().row("A").excused());
    }

    @Test public void ignoredDayIsNotASessionAndCanBeRestored() {
        AttendanceAdjustments.setIgnored(context, "OWN", "04/10/2026", true);

        assertEquals(3, summary().totalSessions);
        assertEquals(2, summary().row("B").absent());
        assertEquals(3, summary().row("A").attended);
        assertEquals(Collections.singletonList("04/10/2026"), summary().ignoredDays);

        AttendanceAdjustments.setIgnored(context, "OWN", "04/10/2026", false);
        assertEquals(4, summary().totalSessions);
        assertEquals(Collections.emptyList(), summary().ignoredDays);
    }

    @Test public void onlyTheTeacherOfTheCourseMayAdjustAndAReasonIsRequired() {
        assertThrows(IllegalArgumentException.class,
                () -> AttendanceAdjustments.excuse(context, "OWN", "B", "02/10/2026", "  "));
        assertThrows(IllegalArgumentException.class,
                () -> AttendanceAdjustments.excuse(context, "OWN", "NOBODY", "02/10/2026", "Ốm"));
        AccessPolicy.signIn(OTHER);
        assertThrows(SecurityException.class,
                () -> AttendanceAdjustments.excuse(context, "OWN", "B", "02/10/2026", "Ốm"));
        assertThrows(SecurityException.class,
                () -> AttendanceAdjustments.setIgnored(context, "OWN", "04/10/2026", true));
    }

    @Test public void confirmedEmptyDayAndSecondShiftRespectJoiningAndExcuses() {
        db.execSQL("UPDATE subjects SET semester_start_date='01/10/2026',semester_end_date='31/10/2026'");
        db.execSQL("INSERT INTO local_mutation_events(event_id,scope,actor_id,action,target_id,subject_id,occurred_at,result) "
                + "VALUES('evt','LOCAL_DEVICE','teacher','STUDENT_ENROLL','B','OWN',strftime('%s','2026-10-03')*1000,'SUCCESS')");
        AttendanceAdjustments.addSession(context, "OWN", "05/10/2026");
        AttendanceAdjustments.addSession(context, "OWN", "04/10/2026 13:00");
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) "
                + "VALUES('A','OWN','04/10/2026','13:10:00'),('A','OWN','04/10/2026','13:12:00')");
        assertEquals(6, summary().totalSessions);
        assertEquals(5, summary().row("A").attended);
        assertEquals(4, summary().row("B").total);
        AttendanceAdjustments.excuse(context, "OWN", "B", "04/10/2026 13:00", "Ốm");
        assertEquals(3, summary().row("B").absent());
        AttendanceAdjustments.setIgnored(context, "OWN", "04/10/2026 13:00", true);
        assertEquals(4, summary().row("A").attended);
        assertEquals(3, summary().row("B").total);
    }

    @Test public void mergeRestoresFirstScanAndManualJoinDateIsReversible() {
        db.execSQL("UPDATE subjects SET semester_start_date='01/10/2026',semester_end_date='31/10/2026'");
        AttendanceAdjustments.addSession(context, "OWN", "04/10/2026 13:00");
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) "
                + "VALUES('B','OWN','04/10/2026','13:06:00')");
        AttendanceAdjustments.setJoinDate(context, "OWN", "B", "04/10/2026");
        assertEquals(2, summary().row("B").total);
        assertEquals(1, summary().row("B").absent());
        AttendanceAdjustments.mergeShift(context, "OWN", "04/10/2026 13:00");
        assertEquals(1, summary().row("B").total);
        assertEquals(0, summary().row("B").absent());
        AttendanceAdjustments.setJoinDate(context, "OWN", "B", null);
        assertEquals(4, summary().row("B").total);
        assertThrows(IllegalArgumentException.class, () -> AttendanceAdjustments.key("31/02/2026"));
    }

    @Test public void mergingShiftMovesChecksAndPreservesCompletedDraws() {
        db.execSQL("UPDATE subjects SET semester_start_date='01/10/2026',semester_end_date='31/10/2026'");
        AttendanceAdjustments.addSession(context, "OWN", "04/10/2026 13:00");
        db.execSQL("INSERT INTO local_spot_checks VALUES "
                + "('OWN','20261004','A','PRESENT','MANUAL',1,'QA'),"
                + "('OWN','20261004 13:00','A','PENDING','',2,'QA'),"
                + "('OWN','20261004 13:00','B','MISSING','MANUAL',3,'QA')");
        AttendanceAdjustments.mergeShift(context, "OWN", "04/10/2026 13:00");
        AttendanceAdjustments.addSession(context, "OWN", "04/10/2026 13:00");
        try (android.database.Cursor rows = db.rawQuery(
                "SELECT day,result FROM local_spot_checks WHERE subject_id='OWN' ORDER BY student_id", null)) {
            assertEquals(2, rows.getCount());
            assertTrue(rows.moveToFirst());
            assertEquals("20261004", rows.getString(0));
            assertEquals("PRESENT", rows.getString(1));
            assertTrue(rows.moveToNext());
            assertEquals("20261004", rows.getString(0));
            assertEquals("MISSING", rows.getString(1));
        }
    }
}
