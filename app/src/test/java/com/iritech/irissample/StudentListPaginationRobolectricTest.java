package com.iritech.irissample;

import android.content.Intent;
import android.os.Looper;
import android.widget.TextView;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class StudentListPaginationRobolectricTest {
    private static final String EMAIL = "paging@example.invalid";
    private DatabaseHelper db;
    private org.robolectric.android.controller.ActivityController<StudentListActivity> controller;

    @Before public void setup() {
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        db.applyRemote(() -> {
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('PAGE','Page')");
            for (int i = 0; i < 45; i++) {
                String id = String.format(java.util.Locale.ROOT, "S%02d", i);
                db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES(?, 'Test')", new Object[]{id});
                db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,'PAGE','Enrolled')", new Object[]{id});
            }
        });
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private StudentListActivity launch(boolean subject) {
        Intent intent = new Intent().putExtra("USER_EMAIL", EMAIL);
        if (subject) intent.putExtra("subject_id", "PAGE");
        controller = Robolectric.buildActivity(StudentListActivity.class, intent).setup();
        StudentListActivity activity = controller.get();
        activity.getWindow().getDecorView().layout(0, 0, 1080, 1920);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        StudentListTestAwait.loaded(activity);
        return activity;
    }

    private android.view.View control(StudentListActivity activity, String name) {
        int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
        assertNotEquals("Missing pagination control: " + name, 0, id);
        return activity.findViewById(id);
    }

    private void reload(StudentListActivity activity, String subject) throws Exception {
        java.lang.reflect.Method reload = StudentListActivity.class.getDeclaredMethod("reloadStudents", String.class);
        reload.setAccessible(true); reload.invoke(activity, subject);
        StudentListTestAwait.loaded(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private android.widget.Spinner selectCourse(StudentListActivity activity, String id) {
        android.widget.Spinner filter = (android.widget.Spinner) control(activity, "spinnerStudentCourse");
        for (int i = 0; i < filter.getCount(); i++) {
            if (filter.getItemAtPosition(i).toString().endsWith("(" + id + ")")) {
                filter.setSelection(i);
                Shadows.shadowOf(Looper.getMainLooper()).idle();
                return filter;
            }
        }
        throw new AssertionError("Missing course " + id);
    }

    private void addSecondCourse() {
        db.applyRemote(() -> {
            // Same name as PAGE: the filter must use IDs, not display names/substrings.
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('TWIN','Page')");
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('EMPTY','Empty')");
            for (int i = 24; i < 45; i++) {
                db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,'TWIN','Enrolled')",
                        new Object[]{String.format(java.util.Locale.ROOT, "S%02d", i)});
            }
        });
    }

    private void assertRowMetadata(StudentListActivity activity, android.view.View row, String count) {
        assertEquals(count, ((TextView) row.findViewById(R.id.tvStudentCourseCount)).getText().toString());
        assertEquals(activity.getString(R.string.student_row_iris_unknown),
                ((TextView) row.findViewById(R.id.tvStudentIrisStatus)).getText().toString());
    }

    @Test public void rowCountsUseMembershipIdsAndFollowRecycledRowsAcrossPages() {
        addSecondCourse();
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "DELETE FROM enrollments WHERE student_id='S00'"));
        StudentListActivity activity = launch(false);
        android.view.View row = activity.adapter.getView(0, null, activity.listViewStudents);
        assertRowMetadata(activity, row, "Số môn học: 0");
        row = activity.adapter.getView(1, row, activity.listViewStudents);
        assertRowMetadata(activity, row, "Số môn học: 1");
        selectCourse(activity, "TWIN");
        assertEquals("S24", activity.adapter.getStudentId(0));
        row = activity.adapter.getView(0, row, activity.listViewStudents);
        assertRowMetadata(activity, row, "Số môn học: 2");
        control(activity, "btnNextStudentPage").performClick();
        assertEquals("S44", activity.adapter.getStudentId(0));
        row = activity.adapter.getView(0, row, activity.listViewStudents);
        assertRowMetadata(activity, row, "Số môn học: 2");
        assertTrue(((TextView) row.findViewById(R.id.tvStudentCode)).getText().toString().contains("S44"));
    }

    @Test public void membershipOnlyRefreshUpdatesCountWithoutLosingPageOrRepeatingNotifications() throws Exception {
        StudentListActivity activity = launch(true);
        control(activity, "btnNextStudentPage").performClick();
        StudentAdapter original = activity.adapter;
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        original.registerDataSetObserver(new android.database.DataSetObserver() {
            @Override public void onChanged() { notifications.incrementAndGet(); }
        });
        // Scoped rows have unchanged name/code/subject labels: only the count changes.
        addSecondCourse();
        reload(activity, "PAGE");
        assertSame(original, activity.adapter);
        assertEquals("S20", activity.adapter.getStudentId(0));
        assertEquals(1, notifications.get());
        assertRowMetadata(activity, activity.adapter.getView(4, null, activity.listViewStudents), "Số môn học: 2");
        reload(activity, "PAGE");
        assertEquals(1, notifications.get());
    }

    @Test public void teacherCountsOnlyOwnedMembershipsAndDoesNotExposeOtherCourseChanges() throws Exception {
        String teacher = "counts@example.invalid";
        assertTrue(db.insertAdmin(teacher, "test-only-password", "Teacher", null, null, null, null, null, "GV-COUNTS"));
        String teacherId = db.getAdminIdByEmail(teacher);
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "UPDATE subjects SET instructor_id=? WHERE subject_id='PAGE'", new Object[]{teacherId}));
        AccessPolicy.signIn(teacher);
        controller = Robolectric.buildActivity(StudentListActivity.class,
                new Intent().putExtra("USER_EMAIL", teacher).putExtra("subject_id", "PAGE")).setup();
        StudentListActivity activity = controller.get();
        StudentListTestAwait.loaded(activity);
        activity.edtSearch.setText("S24");
        StudentAdapter original = activity.adapter;
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        original.registerDataSetObserver(new android.database.DataSetObserver() {
            @Override public void onChanged() { notifications.incrementAndGet(); }
        });
        assertRowMetadata(activity, original.getView(0, null, activity.listViewStudents), "Số môn đang phụ trách: 1");
        addSecondCourse();
        reload(activity, "PAGE");
        assertEquals(0, notifications.get());
        assertRowMetadata(activity, original.getView(0, null, activity.listViewStudents), "Số môn đang phụ trách: 1");
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "UPDATE subjects SET instructor_id=? WHERE subject_id='TWIN'", new Object[]{teacherId}));
        reload(activity, "PAGE");
        assertEquals(1, notifications.get());
        assertRowMetadata(activity, original.getView(0, null, activity.listViewStudents), "Số môn đang phụ trách: 2");
    }

    @Test public void courseFilterComposesWithSearchSortAndPaginationAndSurvivesRotation() throws Exception {
        addSecondCourse();
        StudentListActivity activity = launch(false);
        selectCourse(activity, "TWIN");
        assertEquals(21, activity.filteredStudentIds.size());
        assertEquals("S24", activity.adapter.getStudentId(0));
        control(activity, "btnNextStudentPage").performClick();
        assertEquals(1, activity.adapter.getCount());
        assertEquals("S44", activity.adapter.getStudentId(0));
        controller.recreate();
        activity = controller.get();
        StudentListTestAwait.loaded(activity);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertTrue(((android.widget.Spinner) control(activity, "spinnerStudentCourse"))
                .getSelectedItem().toString().endsWith("(TWIN)"));
        assertEquals("S44", activity.adapter.getStudentId(0));
        reload(activity, null);
        assertEquals("S44", activity.adapter.getStudentId(0));
        activity.edtSearch.setText("S3");
        assertEquals(10, activity.filteredStudentIds.size());
        assertFalse(control(activity, "btnPreviousStudentPage").isEnabled());
        ((android.widget.Spinner) control(activity, "spinnerStudentSort")).setSelection(3);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("S39", activity.adapter.getStudentId(0));
        activity.edtSearch.setText("");
        selectCourse(activity, "PAGE");
        assertEquals(45, activity.filteredStudentIds.size());
        assertEquals(45, new java.util.HashSet<>(activity.filteredStudentIds).size());
    }

    @Test public void emptyCourseAndRemovedFilterRecoverWithoutStaleResults() throws Exception {
        addSecondCourse();
        StudentListActivity activity = launch(false);
        selectCourse(activity, "EMPTY");
        assertEquals(0, activity.adapter.getCount());
        assertTrue(((TextView) control(activity, "tvEmptyMessage")).getText().toString().contains("phù hợp"));
        db.applyRemote(() -> db.getWritableDatabase().execSQL("DELETE FROM subjects WHERE subject_id='EMPTY'"));
        reload(activity, null);
        assertEquals(45, activity.filteredStudentIds.size());
        assertEquals(0, ((android.widget.Spinner) control(activity, "spinnerStudentCourse")).getSelectedItemPosition());
    }

    @Test public void scopedListDoesNotExposeOtherCourseFilterOptions() {
        addSecondCourse();
        StudentListActivity activity = launch(true);
        android.widget.Spinner filter = (android.widget.Spinner) control(activity, "spinnerStudentCourse");
        assertEquals(android.view.View.GONE, filter.getVisibility());
        assertEquals(0, filter.getCount());
        assertEquals(45, activity.filteredStudentIds.size());
    }

    @Test public void pagingAndSearchCoverAllStudents() {
        StudentListActivity activity = launch(false);
        assertEquals(20, activity.adapter.getCount());
        assertFalse(control(activity, "btnPreviousStudentPage").isEnabled());
        control(activity, "btnNextStudentPage").performClick();
        assertEquals("S20", activity.adapter.getStudentId(0));
        control(activity, "btnNextStudentPage").performClick();
        assertEquals(5, activity.adapter.getCount());
        assertFalse(control(activity, "btnNextStudentPage").isEnabled());
        activity.edtSearch.setText("S44");
        assertEquals(1, activity.adapter.getCount());
        assertFalse(control(activity, "btnPreviousStudentPage").isEnabled());
        activity.edtSearch.setText("No match");
        assertEquals(0, activity.adapter.getCount());
        assertFalse(control(activity, "btnNextStudentPage").isEnabled());
    }

    @Test public void unchangedGlobalRefreshKeepsPageAndDoesNotNotify() throws Exception {
        verifyRefresh(false);
    }

    @Test public void sortIsAppliedBeforePaginationAndSearchAndKeepsRowIdentity() {
        db.applyRemote(() -> db.getWritableDatabase().execSQL(
                "UPDATE students SET full_name='An' WHERE student_id='S44'"));
        StudentListActivity activity = launch(false);
        assertEquals("S44", activity.adapter.getStudentId(0));
        assertEquals("An", activity.adapter.getItem(0));
        control(activity, "btnNextStudentPage").performClick();
        ((android.widget.Spinner) control(activity, "spinnerStudentSort")).setSelection(3);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("S44", activity.adapter.getStudentId(0));
        assertEquals("An", activity.adapter.getItem(0));
        assertFalse(control(activity, "btnPreviousStudentPage").isEnabled());
        control(activity, "btnNextStudentPage").performClick();
        assertEquals("S24", activity.adapter.getStudentId(0));
        activity.edtSearch.setText("S0");
        assertEquals(10, activity.adapter.getCount());
        assertEquals("S09", activity.adapter.getStudentId(0));
        assertEquals("S00", activity.adapter.getStudentId(9));
    }

    @Test public void recreationRestoresQuerySortAndPageTogether() {
        StudentListActivity activity = launch(true);
        activity.edtSearch.setText("Test");
        activity.switchFilterAttendance.setChecked(true);
        ((android.widget.Spinner) control(activity, "spinnerStudentSort")).setSelection(3);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        control(activity, "btnNextStudentPage").performClick();
        assertEquals("S24", activity.adapter.getStudentId(0));
        controller.recreate();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        activity = controller.get();
        StudentListTestAwait.loaded(activity);
        assertEquals("Test", activity.edtSearch.getText().toString());
        assertTrue(activity.switchFilterAttendance.isChecked());
        assertEquals(3, ((android.widget.Spinner) control(activity, "spinnerStudentSort")).getSelectedItemPosition());
        assertEquals("S24", activity.adapter.getStudentId(0));
        assertTrue(control(activity, "btnPreviousStudentPage").isEnabled());
    }

    @Test public void sameNamesAcrossPagesAreDistinctStudentsWithoutDuplicateRows() {
        StudentListActivity activity = launch(false);
        java.util.Set<String> ids = new java.util.HashSet<>();
        do {
            for (int i = 0; i < activity.adapter.getCount(); i++) {
                assertTrue("A student must appear only once", ids.add(activity.adapter.getStudentId(i)));
            }
            if (!control(activity, "btnNextStudentPage").isEnabled()) break;
            control(activity, "btnNextStudentPage").performClick();
        } while (true);
        assertEquals(45, ids.size());
    }

    @Test public void rowsShowStudentCodeAndPageRange() {
        StudentListActivity activity = launch(false);
        android.view.View row = activity.adapter.getView(0, null, activity.listViewStudents);
        int codeId = activity.getResources().getIdentifier("tvStudentCode", "id", activity.getPackageName());
        assertNotEquals("Student code should distinguish identical names", 0, codeId);
        assertTrue(((TextView) row.findViewById(codeId)).getText().toString().contains("S00"));
        control(activity, "btnNextStudentPage").performClick();
        String range = ((TextView) control(activity, "tvStudentPageRange")).getText().toString();
        assertTrue(range.contains("21–40"));
        assertTrue(range.contains("45"));
    }

    @Test public void unchangedSubjectRefreshKeepsAdapterAndScroll() throws Exception {
        verifyRefresh(true);
    }

    @Test public void pendingInitialLoadSurvivesRotationAndUsesLatestSearch() {
        synchronized (DatabaseWriteLock.class) {
            controller = Robolectric.buildActivity(StudentListActivity.class,
                    new Intent().putExtra("USER_EMAIL", EMAIL)).setup();
            StudentListActivity activity = controller.get();
            assertTrue("Database wait must happen on the worker", activity.listModel.loading());
            assertNull(activity.adapter);
            assertFalse(control(activity, "btnNextStudentPage").isEnabled());
            activity.edtSearch.setText("S44");
            controller.recreate();
            assertEquals("S44", controller.get().edtSearch.getText().toString());
        }
        StudentListActivity activity = controller.get();
        StudentListTestAwait.loaded(activity);
        assertEquals(1, activity.adapter.getCount());
        assertEquals("S44", activity.adapter.getStudentId(0));
    }

    @Test public void revokedIdentityWhileLoadingCannotPublishStudents() {
        synchronized (DatabaseWriteLock.class) {
            controller = Robolectric.buildActivity(StudentListActivity.class,
                    new Intent().putExtra("USER_EMAIL", EMAIL)).setup();
            assertTrue(controller.get().listModel.loading());
            AccessPolicy.signOut();
        }
        StudentListActivity activity = controller.get();
        StudentListTestAwait.loaded(activity);
        assertTrue(activity.isFinishing());
        assertTrue(activity.studentIds.isEmpty());
        assertEquals(0, activity.adapter.getCount());
    }

    @Test public void attendanceSnapshotRefreshesAndRemainsSubjectScoped() throws Exception {
        StudentListActivity activity = launch(true);
        activity.switchFilterAttendance.setChecked(true);
        assertEquals(45, activity.filteredStudentIds.size());
        java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault());
        date.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        db.getWritableDatabase().execSQL(
                "INSERT INTO checkin_history(student_id,subject_id,checkin_date) VALUES('S00','PAGE',?)",
                new Object[]{date.format(new java.util.Date())});
        reload(activity, "PAGE");
        assertEquals(44, activity.filteredStudentIds.size());
        assertFalse(activity.filteredStudentIds.contains("S00"));
        assertTrue(activity.filteredStudentIds.contains("S01"));
        activity.switchFilterAttendance.setChecked(false);
        assertEquals(45, activity.filteredStudentIds.size());
    }

    @Test public void attendanceAcceptsBothDateFormatsWithoutCrossingDayOrCourse() throws Exception {
        java.util.TimeZone zone = java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
        java.util.Calendar day = java.util.Calendar.getInstance(zone);
        java.text.SimpleDateFormat legacy = new java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ROOT);
        java.text.SimpleDateFormat iso = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.ROOT);
        legacy.setTimeZone(zone);
        iso.setTimeZone(zone);
        String todayLegacy = legacy.format(day.getTime());
        String todayIso = iso.format(day.getTime());
        day.add(java.util.Calendar.DAY_OF_MONTH, -1);
        String yesterday = iso.format(day.getTime());
        day.add(java.util.Calendar.DAY_OF_MONTH, 2);
        String tomorrow = legacy.format(day.getTime());
        db.applyRemote(() -> {
            db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('OTHER','Other')");
            Object[][] rows = {
                    {"S00", "PAGE", todayLegacy}, {"S01", "PAGE", todayIso},
                    {"S01", "PAGE", todayIso}, {"S02", "OTHER", todayIso},
                    {"S03", "PAGE", yesterday}, {"S04", "PAGE", tomorrow}
            };
            for (Object[] row : rows) db.getWritableDatabase().execSQL(
                    "INSERT INTO checkin_history(student_id,subject_id,checkin_date) VALUES(?,?,?)", row);
        });
        StudentListActivity activity = launch(true);
        activity.switchFilterAttendance.setChecked(true);
        assertEquals(43, activity.filteredStudentIds.size());
        assertFalse(activity.filteredStudentIds.contains("S00"));
        assertFalse(activity.filteredStudentIds.contains("S01"));
        assertTrue(activity.filteredStudentIds.containsAll(java.util.Arrays.asList("S02", "S03", "S04")));
        assertEquals("S02", activity.adapter.getStudentId(0));
        controller.recreate();
        activity = controller.get();
        StudentListTestAwait.loaded(activity);
        assertTrue(activity.switchFilterAttendance.isChecked());
        assertEquals(43, activity.filteredStudentIds.size());
        activity.switchFilterAttendance.setChecked(false);
        assertEquals(45, activity.filteredStudentIds.size());
    }

    private String attendanceDate(String pattern, int offset) {
        java.util.Calendar day = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        day.add(java.util.Calendar.DAY_OF_MONTH, offset);
        java.text.SimpleDateFormat format = new java.text.SimpleDateFormat(pattern, java.util.Locale.ROOT);
        format.setTimeZone(day.getTimeZone());
        return format.format(day.getTime());
    }

    private void history(String student, String subject, String date) {
        db.getWritableDatabase().execSQL(
                "INSERT INTO checkin_history(student_id,subject_id,checkin_date) VALUES(?,?,?)",
                new Object[]{student, subject, date});
    }

    private long historyCount() {
        return android.database.DatabaseUtils.longForQuery(db.getReadableDatabase(),
                "SELECT COUNT(*) FROM checkin_history", null);
    }

    @Test public void recorderRejectsBothDateFormatsWithoutRewritingHistory() {
        String iso = attendanceDate("yyyy-MM-dd", 0);
        history("S00", "PAGE", iso);
        history("S01", "PAGE", attendanceDate("dd/MM/yyyy", 0));
        assertFalse(AttendanceRecorder.record(RuntimeEnvironment.getApplication(), "S00", "PAGE"));
        assertFalse(AttendanceRecorder.record(RuntimeEnvironment.getApplication(), "S01", "PAGE"));
        assertEquals(2, historyCount());
        assertEquals(iso, android.database.DatabaseUtils.stringForQuery(db.getReadableDatabase(),
                "SELECT checkin_date FROM checkin_history WHERE student_id='S00'", null));
    }

    @Test public void recorderKeepsStudentCourseAndDayBoundaries() {
        addSecondCourse();
        history("S00", "TWIN", attendanceDate("yyyy-MM-dd", 0));
        history("S01", "PAGE", attendanceDate("yyyy-MM-dd", -1));
        history("S02", "PAGE", attendanceDate("dd/MM/yyyy", 1));
        for (String student : new String[]{"S00", "S01", "S02", "S03"}) {
            assertTrue(AttendanceRecorder.record(RuntimeEnvironment.getApplication(), student, "PAGE"));
            assertFalse(AttendanceRecorder.record(RuntimeEnvironment.getApplication(), student, "PAGE"));
        }
        assertEquals(7, historyCount());
    }

    @Test public void identifyRejectsIsoDuplicateBeforeOpeningVerification() {
        history("S00", "PAGE", attendanceDate("yyyy-MM-dd", 0));
        StudentListActivity activity = launch(true);
        android.view.View row = activity.adapter.getView(0, null, activity.listViewStudents);
        row.findViewById(R.id.layoutRoot).performClick();
        control(activity, "btnIdentify").performClick();
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        TextView message = dialog.findViewById(android.R.id.message);
        assertTrue(message.getText().toString().contains("điểm danh"));
        assertTrue(message.getText().toString().contains("hôm nay"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
        assertEquals(1, historyCount());
    }

    private void verifyRefresh(boolean subject) throws Exception {
        StudentListActivity activity = launch(subject);
        control(activity, "btnNextStudentPage").performClick();
        StudentAdapter original = activity.adapter;
        java.util.concurrent.atomic.AtomicInteger notifications = new java.util.concurrent.atomic.AtomicInteger();
        original.registerDataSetObserver(new android.database.DataSetObserver() {
            @Override public void onChanged() { notifications.incrementAndGet(); }
        });
        activity.listViewStudents.setSelectionFromTop(6, -17);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        int first = activity.listViewStudents.getFirstVisiblePosition();
        reload(activity, subject ? "PAGE" : null);
        assertSame(original, activity.adapter);
        assertEquals(0, notifications.get());
        assertEquals(first, activity.listViewStudents.getFirstVisiblePosition());
        assertEquals(20, activity.adapter.getCount());
        assertTrue(((TextView) control(activity, "tvStudentPage")).getText().toString().contains("2/3"));
    }
}
