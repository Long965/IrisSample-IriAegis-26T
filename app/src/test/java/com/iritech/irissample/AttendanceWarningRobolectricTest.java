package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.util.Locale;

import static org.junit.Assert.*;

/** Cảnh báo chuyên cần: tỉ lệ vắng theo số ngày môn học có ít nhất một lượt điểm danh. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AttendanceWarningRobolectricTest {
    private static final String TEACHER = "teacher.warning@example.test";
    private DatabaseHelper helper;
    private SQLiteDatabase db;

    @Before public void setUp() {
        reset();
        helper = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(helper.insertSuperAdmin("super.warning@example.test", "test-only-password",
                "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.warning@example.test");
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "Teacher", null, null, null,
                null, null, "GV-WARN"));
        String teacherId = helper.getAdminIdByEmail(TEACHER);
        assertTrue(helper.createSubject("OWN", "Owned", null, teacherId, teacherId) != -1);
        assertTrue(helper.createSubject("OTHER", "Other", null,
                helper.getAdminIdByEmail("super.warning@example.test"), null) != -1);
        db = helper.getWritableDatabase();
        // Môn mới tạo lấy học kì từ hôm nay; đặt cố định để dữ liệu tháng 10 nằm trong kì.
        db.execSQL("UPDATE subjects SET " + DatabaseHelper.COL_SUBJECT_SEMESTER_START + "='01/09/2026', "
                + DatabaseHelper.COL_SUBJECT_SEMESTER_END + "='31/12/2026'");
    }

    @After public void tearDown() {
        reset();
    }

    private void reset() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void absenceAboveTwentyPercentIsDangerAndNearItIsWarning() {
        student("A", "An");
        student("B", "Binh");
        student("C", "Chi");
        student("D", "Dung");
        for (int day = 1; day <= 10; day++) {
            checkin("A", day);
            if (day <= 8) checkin("B", day);   // vắng 2/10 = 20%: sắp quá
            if (day <= 7) checkin("C", day);   // vắng 3/10 = 30%: quá
            if (day <= 9) checkin("D", day);   // vắng 1/10 = 10%
        }

        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", null, null);

        assertEquals(10, summary.totalSessions);
        assertEquals("C", summary.rows.get(0).studentId); // vắng nhiều nhất đứng đầu
        assertRow(summary, "C", 7, 3, 30, AttendanceSummary.Level.DANGER);
        assertRow(summary, "B", 8, 2, 20, AttendanceSummary.Level.WARNING);
        assertRow(summary, "D", 9, 1, 10, AttendanceSummary.Level.OK);
        assertRow(summary, "A", 10, 0, 0, AttendanceSummary.Level.OK);
    }

    @Test public void deletedStudentIsNotListed() {
        student("A", "An");
        student("B", "Binh");
        checkin("A", 1);
        db.execSQL("UPDATE students SET deleted_at=1 WHERE student_id='B'");

        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", null, null);

        assertEquals(1, summary.rows.size());
        assertEquals("A", summary.rows.get(0).studentId);
    }

    @Test public void sameDayCountsOnceEvenFromTwoDevicesAndDateFormats() {
        student("A", "An");
        checkinRaw("A", "OWN", "01/10/2026");
        checkinRaw("A", "OWN", "2026-10-01");
        checkinRaw("A", "OWN", "01/10/2026");
        checkinRaw("A", "OTHER", "02/10/2026");

        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", null, null);

        assertEquals(1, summary.totalSessions);
        assertRow(summary, "A", 1, 0, 0, AttendanceSummary.Level.OK);
    }

    @Test public void onlyDaysInsideTheSemesterCount() {
        student("A", "An");
        checkinRaw("A", "OWN", "31/08/2026");
        checkinRaw("A", "OWN", "05/09/2026");

        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", "01/09/2026", "31/12/2026");

        assertEquals(1, summary.totalSessions);
    }

    @Test public void subjectWithoutAnySessionWarnsNobody() {
        student("A", "An");

        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", null, null);

        assertEquals(0, summary.totalSessions);
        assertRow(summary, "A", 0, 0, 0, AttendanceSummary.Level.OK);
    }

    @Test public void csvListsEveryStudentAndCannotStartAFormula() {
        student("A", "=HYPERLINK(\"x\");An");
        checkin("A", 1);

        String csv = AttendanceSummary.load(db, "OWN", null, null).toCsv("OWN", "Owned");

        assertTrue(csv.startsWith("﻿"));
        assertTrue(csv.contains("Mã Sinh Viên;Họ Tên;Email;Số buổi có mặt;Số buổi vắng;Số buổi có phép;Tổng số buổi;Tỉ lệ vắng;Cảnh báo\r\n"));
        assertTrue(csv.contains("A;\"'=HYPERLINK(\"\"x\"\");An\";;1;0;0;1;0%;\r\n"));
    }

    @Test public void screenShowsEveryEnrolledStudentAndExportsToAFile() {
        student("A", "An");
        student("B", "Binh");
        checkin("A", 1);
        AccessPolicy.signIn(TEACHER);

        AttendanceWarningActivity activity = open("OWN");

        RecyclerView list = activity.findViewById(R.id.recyclerWarning);
        assertEquals(2, list.getAdapter().getItemCount());
        assertEquals("Đã điểm danh 1 buổi", text(activity, R.id.textWarningSummary));
        assertEquals("Quá 20% (1)", chip(activity, 1).getText().toString());
        assertEquals("Sắp quá (0)", chip(activity, 2).getText().toString());
        Shadows.shadowOf(activity).clickMenuItem(R.id.action_warning_export);
        Intent picker = Shadows.shadowOf(activity).getNextStartedActivityForResult().intent;
        assertEquals(Intent.ACTION_CREATE_DOCUMENT, picker.getAction());
        assertTrue(picker.getStringExtra(Intent.EXTRA_TITLE).startsWith("ChuyenCan_OWN"));
    }

    @Test public void tabsShowOnlyStudentsAtThatLevel() {
        student("A", "An");
        student("B", "Binh");
        checkin("A", 1);
        AccessPolicy.signIn(TEACHER);
        AttendanceWarningActivity activity = open("OWN");
        RecyclerView list = activity.findViewById(R.id.recyclerWarning);

        chip(activity, 1).performClick();
        assertEquals(1, list.getAdapter().getItemCount());
        assertEquals(View.GONE, activity.findViewById(R.id.textWarningEmpty).getVisibility());

        chip(activity, 2).performClick();
        assertEquals(0, list.getAdapter().getItemCount());
        assertEquals("Không có sinh viên nào ở mức này", text(activity, R.id.textWarningEmpty));

        chip(activity, 0).performClick();
        assertEquals(2, list.getAdapter().getItemCount());
    }

    @Test public void teacherCannotOpenAnotherSubject() {
        AccessPolicy.signIn(TEACHER);

        assertTrue(open("OTHER").isFinishing());
    }

    @Test public void attendanceScreenHasAButtonOpeningTheWarningList() {
        AccessPolicy.signIn(TEACHER);
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class,
                new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", TEACHER)).setup().get();

        activity.findViewById(R.id.btnAttendanceWarning).performClick();

        Intent started = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(AttendanceWarningActivity.class.getName(), started.getComponent().getClassName());
        assertEquals("OWN", started.getStringExtra("subject_id"));
    }

    private static TextView chip(AttendanceWarningActivity activity, int index) {
        return ((FilterChips) activity.findViewById(R.id.warningChips)).chipAt(index);
    }

    private static String text(AttendanceWarningActivity activity, int id) {
        return ((TextView) activity.findViewById(id)).getText().toString();
    }

    private AttendanceWarningActivity open(String subjectId) {
        return Robolectric.buildActivity(AttendanceWarningActivity.class,
                new Intent().putExtra("subject_id", subjectId)).setup().get();
    }

    private void student(String id, String name) {
        ContentValues values = new ContentValues();
        values.put("student_id", id);
        values.put("full_name", name);
        db.insertOrThrow("students", null, values);
        ContentValues enrollment = new ContentValues();
        enrollment.put("student_id", id);
        enrollment.put("subject_id", "OWN");
        enrollment.put("enrollment_status", "Enrolled");
        db.insertOrThrow("enrollments", null, enrollment);
    }

    private void checkin(String studentId, int day) {
        checkinRaw(studentId, "OWN", String.format(Locale.ROOT, "%02d/10/2026", day));
    }

    private void checkinRaw(String studentId, String subjectId, String date) {
        ContentValues values = new ContentValues();
        values.put("student_id", studentId);
        values.put("subject_id", subjectId);
        values.put("checkin_date", date);
        values.put("checkin_time", "07:00:00");
        db.insertOrThrow("checkin_history", null, values);
    }

    private static void assertRow(AttendanceSummary summary, String id, int attended, int absent,
                                  int percent, AttendanceSummary.Level level) {
        for (AttendanceSummary.Row row : summary.rows) {
            if (!row.studentId.equals(id)) continue;
            assertEquals(id + " attended", attended, row.attended);
            assertEquals(id + " absent", absent, row.absent());
            assertEquals(id + " percent", percent, row.absentPercent());
            assertEquals(id + " level", level, row.level());
            return;
        }
        fail("Missing student " + id);
    }
}
