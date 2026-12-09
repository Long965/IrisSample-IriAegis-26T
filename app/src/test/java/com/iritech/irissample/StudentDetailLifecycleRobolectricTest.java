package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.app.DatePickerDialog;
import android.os.Bundle;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Spinner;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.tabs.TabLayout;
import com.iritech.irissample.database.face.FaceDatabase;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

/** Headless screen/lifecycle checks; no emulator or Iris hardware is involved. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class StudentDetailLifecycleRobolectricTest {
    private static final String EMAIL = "profile@example.invalid";
    private ActivityController<StudentDetailActivity> controller;
    private DatabaseHelper db;

    @Before public void setup() {
        Context context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL, "fixture-only", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        student("S1");
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private void student(String id) {
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "INSERT INTO students(student_id,full_name,uuid) VALUES(?, 'Profile Fixture', ?)",
                new Object[]{id, "profile-fixture-" + id}));
    }

    private StudentDetailActivity launch(String id, String email) {
        controller = Robolectric.buildActivity(StudentDetailActivity.class,
                new Intent().putExtra("student_id", id).putExtra("USER_EMAIL", email)).setup();
        return controller.get();
    }

    private StudentDetailViewModel model() {
        return new ViewModelProvider(controller.get()).get(StudentDetailViewModel.class);
    }

    private void await(BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 6000; i++) {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (condition.getAsBoolean()) return;
            Thread.sleep(10);
        }
        fail("Profile background operation did not finish");
    }

    private void loaded() throws Exception {
        await(() -> model().state().getValue() != null && !model().state().getValue().loading);
    }

    private String content() { return text(controller.get().findViewById(R.id.studentDetailContent)); }
    private String text(View view) {
        StringBuilder result = new StringBuilder();
        if (view instanceof TextView) result.append(((TextView) view).getText()).append('\n');
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) result.append(text(group.getChildAt(i)));
        }
        return result.toString();
    }

    private void tab(int position) {
        ((TabLayout) controller.get().findViewById(R.id.studentDetailTabs)).getTabAt(position).select();
    }

    private void historyFixture() {
        db.applyRemote(() -> {
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,uuid) "
                    + "VALUES('A','Same Course','profile-course-A'),('B','Same Course','profile-course-B')");
            db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,uuid) "
                    + "VALUES('S1','A','profile-enrollment-A')");
            // B has retained history but no current enrollment. All rows are synthetic.
            for (int i = 0; i < 51; i++) {
                db.getWritableDatabase().execSQL("INSERT INTO checkin_history"
                        + "(student_id,subject_id,checkin_date,checkin_time,uuid) VALUES('S1','A',?,?,?)",
                        new Object[]{i % 2 == 0 ? "02/12/2026" : "2026-12-02",
                                String.format(java.util.Locale.ROOT, "08:%02d:00", i), "profile-history-A-" + i});
            }
            db.getWritableDatabase().execSQL("INSERT INTO checkin_history"
                    + "(student_id,subject_id,checkin_date,checkin_time,uuid) VALUES"
                    + "('S1','B','01/12/2026','09:00:00','profile-history-B-1'),"
                    + "('S1','B','2026-12-03','10:00:00','profile-history-B-2')");
        });
    }

    private void click(String label) {
        ViewGroup group = controller.get().findViewById(R.id.studentDetailContent);
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof android.widget.Button
                    && ((TextView) child).getText().toString().equals(label)) {
                child.performClick(); return;
            }
        }
        fail("Missing control: " + label);
    }

    private void course(String id) {
        ViewGroup group = controller.get().findViewById(R.id.studentDetailContent);
        for (int i = 0; i < group.getChildCount(); i++) {
            if (!(group.getChildAt(i) instanceof Spinner)) continue;
            Spinner spinner = (Spinner) group.getChildAt(i);
            for (int position = 0; position < spinner.getCount(); position++) {
                if (spinner.getItemAtPosition(position).toString().startsWith(id + " · ")) {
                    spinner.setSelection(position);
                    Shadows.shadowOf(Looper.getMainLooper()).idle(); return;
                }
            }
        }
        fail("Missing history course: " + id);
    }

    private void date(boolean from, int day) {
        ViewGroup group = controller.get().findViewById(R.id.studentDetailContent);
        for (int i = 0; i < group.getChildCount(); i++) {
            View child = group.getChildAt(i);
            if (child instanceof android.widget.Button && ((TextView) child).getText().toString()
                    .startsWith(from ? "Từ ngày:" : "Đến ngày:")) {
                child.performClick();
                DatePickerDialog picker = (DatePickerDialog) ShadowAlertDialog.getLatestAlertDialog();
                picker.getDatePicker().updateDate(2026, 11, day);
                picker.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
                // AlertDialog dispatches the button listener through its main-thread Handler.
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                return;
            }
        }
        fail("Missing date control");
    }

    @Test public void localProfileExplainsOnlineAccountManagement() throws Exception {
        launch("S1", EMAIL); loaded();
        assertTrue(content().contains(controller.get().getString(R.string.feature_student_account_online)));
        assertFalse(content().contains(controller.get().getString(R.string.student_account_title)));
    }

    @Test @Config(application = android.app.Application.class)
    public void onlineProfileKeepsAccountManagementEntry() throws Exception {
        com.iritech.irissample.sync.data.AndroidSyncPrefs online =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        online.setServerMode(true); online.setAuthToken("synthetic-profile-access");
        assertFalse(launch("S1", EMAIL).isFinishing()); loaded();
        assertTrue(content().contains(controller.get().getString(R.string.student_account_title)));
        assertFalse(content().contains(controller.get().getString(R.string.feature_student_account_online)));
    }

    @Test public void historyFiltersBeforePagingAndRetainsWithdrawnCourseById() throws Exception {
        historyFixture(); launch("S1", EMAIL); loaded(); tab(2);
        assertTrue(content().contains("Đã ghi nhận: 53 lượt điểm danh"));
        assertTrue(content().contains("Trang 1/2"));
        click("Trang sau");
        assertTrue(content().contains("Trang 2/2"));
        course("B");
        assertTrue(content().contains("Đã ghi nhận: 2 lượt điểm danh"));
        assertTrue(content().contains("Trang 1/1"));
        assertTrue(content().contains("2026-12-03  ·  10:00:00"));
        assertTrue(content().contains("01/12/2026  ·  09:00:00"));
        assertFalse(content().contains("08:50:00"));
        course("A");
        assertTrue(content().contains("Đã ghi nhận: 51 lượt điểm danh"));
        assertTrue(content().contains("Trang 1/2"));
        assertTrue(content().indexOf("08:50:00") < content().indexOf("08:49:00"));
        click("Trang sau");
        assertTrue(content().contains("08:00:00"));
        assertFalse(content().contains("08:01:00"));
    }

    @Test @Config(application = android.app.Application.class)
    public void sessionReportLinksUseStudentAndStableCourseIncludingRetainedHistory() throws Exception {
        historyFixture();
        com.iritech.irissample.sync.data.AndroidSyncPrefs online =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        online.setServerMode(true); online.setAuthToken("synthetic-profile-access");
        launch("S1", EMAIL); loaded(); tab(2);
        click("Báo cáo buổi học · B · Same Course");
        Intent report = Shadows.shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull(report);
        assertEquals(AttendanceSessionActivity.class.getName(), report.getComponent().getClassName());
        assertEquals("B", report.getStringExtra("subject_id"));
        assertEquals("S1", report.getStringExtra("report_student"));
        assertTrue(report.getBooleanExtra("report_mode", false));
        click("Báo cáo buổi học · A · Same Course");
        assertEquals("A", Shadows.shadowOf(controller.get()).getNextStartedActivity().getStringExtra("subject_id"));
    }

    @Test public void offlineProfileExplainsSessionReportAvailability() throws Exception {
        historyFixture(); launch("S1", EMAIL); loaded(); tab(2);
        assertTrue(content().contains("Báo cáo buổi học cần chế độ máy chủ"));
        assertFalse(content().contains("Báo cáo buổi học · A"));
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());
    }
    @Test @Config(application = android.app.Application.class)
    public void disabledProfileLooksUpSessionOnlyCourseWithoutClaimingLocalEnrollment() throws Exception {
        db.applyRemote(() -> {
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name,uuid) VALUES('C','Snapshot only','profile-course-C')");
            db.getWritableDatabase().execSQL("UPDATE students SET deleted_at=1 WHERE student_id='S1'");
        });
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true); prefs.setAuthToken("synthetic-profile-access");
        launch("S1", EMAIL); loaded(); tab(2);
        assertTrue(model().state().getValue().profile.courses.isEmpty());
        assertTrue(model().state().getValue().profile.history.isEmpty());
        click(controller.get().getString(R.string.student_detail_session_lookup));
        android.app.AlertDialog dialog = (android.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertEquals(1, dialog.getListView().getCount());
        assertTrue(dialog.getListView().getItemAtPosition(0).toString().startsWith("C"));
        assertEquals(View.VISIBLE, dialog.getListView().getVisibility());
        dialog.getListView().performItemClick(null, 0, 0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Intent report = Shadows.shadowOf(controller.get()).getNextStartedActivity();
        assertNotNull(report);
        assertEquals("C", report.getStringExtra("subject_id"));
        assertEquals("S1", report.getStringExtra("report_student"));
        assertTrue(report.getBooleanExtra("report_mode", false));
    }

    @Test @Config(application = android.app.Application.class)
    public void sessionOnlyLookupRechecksIdentityWhenChoosingCourse() throws Exception {
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "INSERT INTO subjects(subject_id,subject_name,uuid) VALUES('C','Snapshot only','profile-course-C')"));
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true); prefs.setAuthToken("synthetic-profile-access");
        launch("S1", EMAIL); loaded(); tab(2);
        click(controller.get().getString(R.string.student_detail_session_lookup));
        android.app.AlertDialog dialog = (android.app.AlertDialog)
                org.robolectric.shadows.ShadowDialog.getLatestDialog();
        prefs.setServerMode(false);
        dialog.getListView().performItemClick(null, 0, 0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());
    }

    @Test @Config(application = android.app.Application.class)
    public void sessionReportClickRechecksModeAfterRendering() throws Exception {
        historyFixture();
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true); prefs.setAuthToken("synthetic-profile-access");
        launch("S1", EMAIL); loaded(); tab(2);
        prefs.setServerMode(false);
        click("Báo cáo buổi học · A · Same Course");
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());
    }

    @Test @Config(application = android.app.Application.class)
    public void sessionReportClickRejectsCourseDeletedAfterRendering() throws Exception {
        historyFixture();
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
        prefs.setServerMode(true); prefs.setAuthToken("synthetic-profile-access");
        launch("S1", EMAIL); loaded(); tab(2);
        db.applyRemote(() -> {
            db.getWritableDatabase().execSQL("DELETE FROM checkin_history WHERE subject_id='A'");
            db.getWritableDatabase().execSQL("DELETE FROM enrollments WHERE subject_id='A'");
            db.getWritableDatabase().execSQL("DELETE FROM subjects WHERE subject_id='A'");
        });
        click("Báo cáo buổi học · A · Same Course");
        assertNull(Shadows.shadowOf(controller.get()).getNextStartedActivity());
    }

    @Test public void mixedLegacyAndIsoDatesUseInclusiveBoundsAndRejectReversedRange() throws Exception {
        historyFixture(); launch("S1", EMAIL); loaded(); tab(2);
        date(true, 2); date(false, 2);
        assertTrue(content().contains("Đã ghi nhận: 51 lượt điểm danh"));
        assertTrue(content().contains("Từ ngày: 02/12/2026"));
        assertTrue(content().contains("Đến ngày: 02/12/2026"));
        date(false, 1);
        assertTrue(content().contains("Đến ngày: 02/12/2026"));
        assertTrue(content().contains("Đã ghi nhận: 51 lượt điểm danh"));
        course("B");
        assertTrue(content().contains("Đã ghi nhận: 0 lượt điểm danh"));
        assertTrue(content().contains("Chưa có kết quả trong khoảng đã chọn."));
        click("Xóa bộ lọc ngày");
        assertTrue(content().contains("Đã ghi nhận: 2 lượt điểm danh"));
    }

    @Test public void historyCourseDateAndPageSurviveRecreationTogether() throws Exception {
        historyFixture(); launch("S1", EMAIL); loaded(); tab(2);
        course("A"); date(true, 2); date(false, 2); click("Trang sau");
        controller.recreate(); loaded();
        assertEquals(2, ((TabLayout) controller.get().findViewById(R.id.studentDetailTabs)).getSelectedTabPosition());
        assertTrue(content().contains("Đã ghi nhận: 51 lượt điểm danh"));
        assertTrue(content().contains("Trang 2/2"));
        assertTrue(content().contains("Từ ngày: 02/12/2026"));
        assertTrue(content().contains("Đến ngày: 02/12/2026"));
        assertTrue(content().contains("08:00:00"));
        assertFalse(content().contains("08:01:00"));
    }

    @Test public void emptyCoursesAndHistoryAndUnknownIrisAreExplicitAcrossTabs() throws Exception {
        launch("S1", EMAIL); loaded();
        assertNull(model().state().getValue().error);
        assertTrue(content().contains("Mã sinh viên: S1"));
        tab(1); assertTrue(content().contains("Chưa có môn học trong phạm vi xem."));
        tab(2); assertTrue(content().contains("Đã ghi nhận: 0 lượt điểm danh"));
        assertTrue(content().contains("Chưa có kết quả trong khoảng đã chọn."));
        tab(3); assertTrue(content().contains("Mắt trái: Chưa có thông tin xác nhận"));
        assertTrue(content().contains("Mắt phải: Chưa có thông tin xác nhận"));
        assertFalse(content().contains("Profile Fixture"));
    }

    @Test public void pendingLoadSurvivesRecreationAndRetainsSelectedTab() throws Exception {
        synchronized (DatabaseWriteLock.class) {
            launch("S1", EMAIL);
            assertTrue(model().state().getValue().loading);
            tab(2);
            assertTrue(content().contains("Đang tải hồ sơ"));
            StudentDetailViewModel before = model();
            controller.recreate();
            assertSame(before, model());
            assertEquals(2, ((TabLayout) controller.get().findViewById(R.id.studentDetailTabs)).getSelectedTabPosition());
            assertTrue(model().state().getValue().loading);
        }
        loaded();
        assertTrue(content().contains("Đã ghi nhận: 0 lượt điểm danh"));
        assertEquals(View.GONE, controller.get().findViewById(R.id.studentDetailLoading).getVisibility());
    }

    @Test public void missingProfileShowsErrorAndRetryLoadsRestoredProfile() throws Exception {
        launch("MISSING", EMAIL); loaded();
        assertNotNull(model().state().getValue().error);
        assertNull(model().state().getValue().profile);
        assertFalse(content().contains("Mã sinh viên:"));
        ViewGroup content = controller.get().findViewById(R.id.studentDetailContent);
        assertEquals(2, content.getChildCount());
        student("MISSING");
        content.getChildAt(1).performClick();
        loaded();
        assertNull(model().state().getValue().error);
        assertTrue(content().contains("Mã sinh viên: MISSING"));
    }

    @Test public void signOutWhileLoadingCannotPublishProfile() throws Exception {
        synchronized (DatabaseWriteLock.class) {
            launch("S1", EMAIL);
            assertTrue(model().state().getValue().loading);
            AccessPolicy.signOut();
        }
        loaded();
        assertNull(model().state().getValue().profile);
        assertNull(model().state().getValue().avatar);
        assertNotNull(model().state().getValue().error);
        assertFalse(content().contains("Mã sinh viên:"));
        controller.pause().resume();
        assertTrue(controller.get().isFinishing());
    }

    @Test public void missingIdCanSaveStateAfterEarlyRejection() {
        assertTrue(launch(null, EMAIL).isFinishing());
        controller.saveInstanceState(new Bundle());
    }

    @Test public void mismatchedIdentityCanSaveStateAfterEarlyRejection() {
        assertTrue(launch("S1", "other@example.invalid").isFinishing());
        controller.saveInstanceState(new Bundle());
    }
}
