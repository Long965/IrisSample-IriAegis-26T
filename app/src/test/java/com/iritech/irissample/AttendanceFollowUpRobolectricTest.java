package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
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
import org.robolectric.shadows.ShadowDialog;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

import static org.junit.Assert.*;

/** Số bạn bị cảnh báo ở danh sách môn, ngày vắng, chưa điểm danh hôm nay, email nhắc. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AttendanceFollowUpRobolectricTest {
    private static final String TEACHER = "teacher.follow@example.test";
    private DatabaseHelper helper;
    private SQLiteDatabase db;

    @Before public void setUp() {
        reset();
        helper = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(helper.insertSuperAdmin("super.follow@example.test", "test-only-password",
                "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.follow@example.test");
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "Teacher", null, null, null,
                null, null, "GV-FOLLOW"));
        String teacherId = helper.getAdminIdByEmail(TEACHER);
        assertTrue(helper.createSubject("OWN", "Owned", null, teacherId, teacherId) != -1);
        db = helper.getWritableDatabase();
        db.execSQL("UPDATE subjects SET " + DatabaseHelper.COL_SUBJECT_SEMESTER_START + "='01/01/2020', "
                + DatabaseHelper.COL_SUBJECT_SEMESTER_END + "='31/12/2099'");
        AccessPolicy.signIn(TEACHER);
    }

    @After public void tearDown() {
        reset();
    }

    private void reset() {
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void absentDaysAreTheSessionsTheStudentMissedInDateOrder() {
        student("A", "An", null);
        student("B", "Binh", null);
        checkin("A", "02/10/2026");
        checkin("A", "01/11/2026");
        checkin("A", "03/10/2026");
        checkin("B", "03/10/2026");

        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", null, null);

        assertEquals("[02/10/2026, 01/11/2026]", row(summary, "B").absentDays.toString());
        assertTrue(row(summary, "A").absentDays.isEmpty());
    }

    @Test public void tappingAStudentListsTheMissedDays() {
        student("A", "An", null);
        student("B", "Binh", null);
        checkin("A", "02/10/2026");
        AttendanceWarningActivity activity = open(AttendanceWarningActivity.class);
        RecyclerView list = activity.findViewById(R.id.recyclerWarning);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 1920);

        list.findViewHolderForAdapterPosition(0).itemView.performClick(); // Binh vắng nhiều nhất

        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals("02/10/2026 • Vắng", dialog.getListView().getAdapter().getItem(0).toString());
    }

    @Test public void reminderEmailGoesBlindCopyToWarnedStudentsOnly() {
        student("A", "An", "an@example.test");
        student("B", "Binh", "binh@example.test");
        checkin("A", "02/10/2026");
        AttendanceWarningActivity activity = open(AttendanceWarningActivity.class);

        Shadows.shadowOf(activity).clickMenuItem(R.id.action_warning_remind);

        Intent mail = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_SENDTO, mail.getAction());
        assertEquals("mailto", mail.getData().getScheme());
        assertArrayEquals(new String[]{"binh@example.test"}, mail.getStringArrayExtra(Intent.EXTRA_BCC));
        assertNull(mail.getStringArrayExtra(Intent.EXTRA_EMAIL));
        assertTrue(mail.getStringExtra(Intent.EXTRA_SUBJECT).contains("Owned"));
    }

    @Test public void reminderNamesStudentsWithoutEmailBeforeComposing() {
        student("A", "An", "an@example.test");
        student("B", "Binh", "binh@example.test");
        student("C", "Chi", null);
        checkin("A", "02/10/2026");
        AttendanceWarningActivity activity = open(AttendanceWarningActivity.class);

        Shadows.shadowOf(activity).clickMenuItem(R.id.action_warning_remind);

        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        assertTrue(dialogMessage().contains("Chi"));
    }

    @Test public void reminderDoesNothingWhenNobodyIsWarned() {
        student("A", "An", "an@example.test");
        checkin("A", "02/10/2026");
        AttendanceWarningActivity activity = open(AttendanceWarningActivity.class);

        Shadows.shadowOf(activity).clickMenuItem(R.id.action_warning_remind);

        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void notCheckedInTodayListsStudentsEvenBeforeAnyoneChecksIn() {
        student("A", "An", null);
        student("B", "Binh", null);
        AttendanceManagementActivity activity = open(AttendanceManagementActivity.class);

        activity.findViewById(R.id.btnMissingToday).performClick();
        String before = dialogMessage();
        assertTrue(before, before.contains("An") && before.contains("Binh"));

        checkin("A", new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT).format(new Date()));
        activity.findViewById(R.id.btnMissingToday).performClick();
        String after = dialogMessage();
        assertTrue(after, !after.contains("An (A)") && after.contains("Binh (B)"));
    }

    @Test public void subjectCardShowsHowManyStudentsAreWarned() {
        student("A", "An", null);
        student("B", "Binh", null);
        checkin("A", "02/10/2026");
        RuntimeEnvironment.getApplication().getSharedPreferences("demo_data", android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("seeded", true).commit(); // không tự tạo môn mẫu
        MainActivity activity = open(MainActivity.class);
        activity.findViewById(R.id.btnMonHoc).performClick();

        RecyclerView list = activity.findViewById(R.id.recyclerSubjects);
        list.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 1080, 1920);
        assertFalse("finished", activity.isFinishing());
        assertEquals("items", 1, list.getAdapter().getItemCount());
        TextView warning = list.findViewHolderForAdapterPosition(0).itemView
                .findViewById(R.id.txtAttendanceWarning);

        assertEquals(View.VISIBLE, warning.getVisibility());
        assertEquals("1 quá 20%", warning.getText().toString());
    }

    private static String dialogMessage() {
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull("no dialog shown", dialog);
        return ((TextView) dialog.findViewById(android.R.id.message)).getText().toString();
    }

    private <T extends android.app.Activity> T open(Class<T> type) {
        T activity = Robolectric.buildActivity(type, new Intent().putExtra("subject_id", "OWN")
                .putExtra("USER_EMAIL", TEACHER))
                .setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return activity;
    }

    private static AttendanceSummary.Row row(AttendanceSummary summary, String id) {
        for (AttendanceSummary.Row row : summary.rows) if (row.studentId.equals(id)) return row;
        throw new AssertionError("Missing " + id);
    }

    private void student(String id, String name, String email) {
        ContentValues values = new ContentValues();
        values.put("student_id", id);
        values.put("full_name", name);
        values.put("email", email);
        db.insertOrThrow("students", null, values);
        ContentValues enrollment = new ContentValues();
        enrollment.put("student_id", id);
        enrollment.put("subject_id", "OWN");
        enrollment.put("enrollment_status", "Enrolled");
        db.insertOrThrow("enrollments", null, enrollment);
    }

    private void checkin(String studentId, String date) {
        ContentValues values = new ContentValues();
        values.put("student_id", studentId);
        values.put("subject_id", "OWN");
        values.put("checkin_date", date);
        values.put("checkin_time", "07:00:00");
        db.insertOrThrow("checkin_history", null, values);
    }
}
