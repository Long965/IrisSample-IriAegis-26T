package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.widget.CompoundButton;
import com.iritech.irissample.database.face.FaceDatabase;
import java.lang.reflect.Method;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LocalAttendanceDateRobolectricTest {
    private Context context;
    private DatabaseHelper helper;
    private final ExecutorService workers = Executors.newFixedThreadPool(2);
    private String localToday, isoToday, yesterday;
    private static final String EMAIL = "date-qa@example.test";

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        helper = DatabaseHelper.getInstance(context);
        helper.getWritableDatabase().execSQL("INSERT INTO admin(admin_id,email,role,full_name) VALUES('A',?,'SUPER_ADMIN','QA')", new Object[]{EMAIL});
        for (String id : new String[]{"M1", "M2"}) helper.getWritableDatabase().execSQL(
                "INSERT INTO subjects(subject_id,subject_name) VALUES(?,?)", new Object[]{id, id});
        for (String id : new String[]{"S1", "S2"}) {
            helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES(?,?)", new Object[]{id, id});
            for (String subject : new String[]{"M1", "M2"}) helper.getWritableDatabase().execSQL(
                    "INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,?,'Enrolled')", new Object[]{id, subject});
        }
        AccessPolicy.signIn(EMAIL);
        Calendar now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        SimpleDateFormat local = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        SimpleDateFormat iso = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        local.setTimeZone(now.getTimeZone()); iso.setTimeZone(now.getTimeZone());
        localToday = local.format(now.getTime()); isoToday = iso.format(now.getTime());
        now.add(Calendar.DAY_OF_MONTH, -1); yesterday = iso.format(now.getTime());
    }
    @After public void cleanup() throws Exception {
        workers.shutdown(); assertTrue(workers.awaitTermination(20, TimeUnit.SECONDS));
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void seed(String student, String subject, String date) {
        helper.getWritableDatabase().execSQL(
                "INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES(?,?,?,'08:00:00')",
                new Object[]{student, subject, date});
    }
    private boolean record(String student, String subject) throws Exception {
        return workers.submit(() -> AttendanceRecorder.record(context, student, subject)).get(20, TimeUnit.SECONDS);
    }
    private List<String> history() {
        List<String> rows = new ArrayList<>();
        try (Cursor c = helper.getReadableDatabase().rawQuery("SELECT * FROM checkin_history ORDER BY checkin_id", null)) {
            while (c.moveToNext()) {
                List<String> values = new ArrayList<>();
                for (int i = 0; i < c.getColumnCount(); i++) values.add(c.getColumnName(i) + "=" + c.getString(i));
                rows.add(values.toString());
            }
        }
        return rows;
    }
    @Test public void isoHistoryRejectsLocalRepeat() throws Exception {
        seed("S1", "M1", isoToday); List<String> before = history();
        assertFalse(record("S1", "M1")); assertEquals(before, history());
    }
    @Test public void localHistoryRejectsLocalRepeat() throws Exception {
        seed("S1", "M1", localToday); List<String> before = history();
        assertFalse(record("S1", "M1")); assertEquals(before, history());
    }
    @Test public void mixedExistingDuplicatesArePreservedWithoutAnotherInsert() throws Exception {
        seed("S1", "M1", isoToday); seed("S1", "M1", localToday);
        List<String> before = history(); assertFalse(record("S1", "M1")); assertEquals(before, history());
    }
    @Test public void differentDayAllowsNewLocalRecord() throws Exception {
        seed("S1", "M1", yesterday); assertTrue(record("S1", "M1")); assertEquals(2, history().size());
        try (Cursor c = helper.getReadableDatabase().rawQuery("SELECT checkin_date FROM checkin_history ORDER BY checkin_id DESC LIMIT 1", null)) {
            assertTrue(c.moveToFirst()); assertEquals(isoToday, c.getString(0));
        }
    }
    @Test public void differentSubjectIsIndependent() throws Exception {
        seed("S1", "M1", isoToday); assertTrue(record("S1", "M2")); assertEquals(2, history().size());
    }
    @Test public void newOfflineAttendanceUsesIsoWithoutRewritingLegacyRows() throws Exception {
        seed("S2", "M1", localToday);
        List<String> before = history();
        assertTrue(record("S1", "M1"));
        assertEquals(before, history().subList(0, before.size()));
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT checkin_date FROM checkin_history WHERE student_id='S1'", null)) {
            assertTrue(c.moveToFirst()); assertEquals(isoToday, c.getString(0));
        }
    }
    @Test public void uiReceiptKeepsDisplayDateWhileStoredRecordIsIso() throws Exception {
        AttendanceRecorder.Receipt receipt = workers.submit(
                () -> AttendanceRecorder.recordReceipt(context, "S1", "M1")).get(20, TimeUnit.SECONDS);
        assertNotNull(receipt); assertEquals(localToday, receipt.date);
        try (Cursor c = helper.getReadableDatabase().rawQuery(
                "SELECT checkin_date,checkin_time FROM checkin_history WHERE student_id='S1'", null)) {
            assertTrue(c.moveToFirst()); assertEquals(isoToday, c.getString(0)); assertEquals(receipt.time, c.getString(1));
        }
    }
    @Test public void overnightClassDaySurvivesIsoNormalizationAtYearAndLeapBoundaries() {
        android.database.sqlite.SQLiteDatabase db = helper.getWritableDatabase();
        db.execSQL("UPDATE subjects SET time_slot='Thứ 2, Thứ 3, Thứ 4, Thứ 5, Thứ 6, Thứ 7, Chủ nhật - 22:00 đến 01:00' WHERE subject_id='M1'");
        for (int[] day : new int[][]{{2026,Calendar.DECEMBER,31},{2028,Calendar.FEBRUARY,28},{2028,Calendar.FEBRUARY,29}}) {
            Calendar now = Calendar.getInstance(SmartSchedulePlanner.ZONE, Locale.ROOT);
            now.clear(); now.set(day[0],day[1],day[2],23,59);
            String classDay = AttendanceDate.formatVietnam(now.getTime());
            String slot = AttendanceRecorder.currentSlot(db, "M1", DatabaseHelper.dateKey(classDay), now.getTime());
            assertEquals(classDay, AttendanceRecorder.storageDay(slot));
            now.add(Calendar.MINUTE,6);
            String nextDay = AttendanceDate.formatVietnam(now.getTime());
            assertNotEquals(classDay,nextDay);
            slot = AttendanceRecorder.currentSlot(db, "M1", DatabaseHelper.dateKey(nextDay), now.getTime());
            assertEquals(classDay, AttendanceRecorder.storageDay(slot));
        }
    }
    @Test public void differentStudentIsIndependent() throws Exception {
        seed("S1", "M1", isoToday); assertTrue(record("S2", "M1")); assertEquals(2, history().size());
    }
    @Test public void concurrentRequestsCommitExactlyOneRecord() throws Exception {
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        Callable<Boolean> request = () -> {
            ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS));
            return AttendanceRecorder.record(context, "S1", "M1");
        };
        Future<Boolean> a = workers.submit(request), b = workers.submit(request);
        assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
        int successes = (a.get(20, TimeUnit.SECONDS) ? 1 : 0) + (b.get(20, TimeUnit.SECONDS) ? 1 : 0);
        assertEquals(1, successes); assertEquals(1, history().size());
    }
    @Test public void successfulInsertPreservesEveryExistingHistoryValueAndSchema() throws Exception {
        seed("S1", "M1", yesterday); seed("S2", "M1", isoToday); seed("S2", "M1", localToday);
        List<String> before = history(); int version = helper.getReadableDatabase().getVersion();
        assertTrue(record("S1", "M2"));
        assertEquals(before, history().subList(0, before.size()));
        assertEquals(before.size() + 1, history().size()); assertEquals(version, helper.getReadableDatabase().getVersion());
    }
    @Test public void localListPrecheckAndNotAttendedFilterRecognizeIsoHistory() throws Exception {
        seed("S1", "M1", isoToday);
        try (org.robolectric.android.controller.ActivityController<StudentListActivity> controller = Robolectric.buildActivity(
                StudentListActivity.class, new Intent().putExtra("USER_EMAIL", EMAIL).putExtra("subject_id", "M1")).setup()) {
            StudentListActivity activity = controller.get();
            Method method = StudentListActivity.class.getDeclaredMethod("hasStudentCheckedInToday", String.class, String.class);
            method.setAccessible(true); assertEquals(true, method.invoke(activity, "S1", localToday));
            ((CompoundButton) activity.findViewById(R.id.switchFilterAttendance)).setChecked(true);
            assertEquals(1, activity.adapter.getCount()); assertEquals("S2", activity.adapter.getStudentId(0));
        }
    }

    @Test public void duplicateProtectionUsesConfirmedShiftBoundary() throws Exception {
        seed("S1", "M1", isoToday);
        String key = DatabaseHelper.dateKey(localToday);
        android.database.sqlite.SQLiteDatabase db = helper.getWritableDatabase();
        db.execSQL("INSERT INTO local_class_sessions VALUES('M1',?,1,'QA')",new Object[]{key+" 13:00"});
        Calendar now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        now.set(Calendar.HOUR_OF_DAY, 13);
        String slot = AttendanceRecorder.currentSlot(db, "M1", key, now.getTime());
        assertEquals(key + " 13:00",slot);
        assertFalse(AttendanceRecorder.alreadyRecorded(db, "M1", "S1", slot));
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES('S1','M1',?,'13:00:00')",new Object[]{isoToday});
        assertTrue(AttendanceRecorder.alreadyRecorded(db, "M1", "S1", slot));
    }

    @Test public void overnightShiftUsesClassDayAndBothBoundaries() {
        android.database.sqlite.SQLiteDatabase db = helper.getWritableDatabase();
        db.execSQL("UPDATE subjects SET time_slot='Thứ 2 - 22:00 đến 01:00' WHERE subject_id='M1'");
        db.execSQL("INSERT INTO local_class_sessions VALUES('M1','20240108 23:30',1,'QA'),('M1','20240108 00:20',1,'QA')");
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES"
                + "('S1','M1','08/01/2024','23:40:00'),('S1','M1','08/01/2024','00:05:00')");
        Calendar now = Calendar.getInstance(SmartSchedulePlanner.ZONE, Locale.ROOT);
        now.clear();
        now.set(2024, Calendar.JANUARY, 9, 0, 5);
        String slot = AttendanceRecorder.currentSlot(db, "M1", "20240109", now.getTime());
        assertEquals("20240108 23:30", slot);
        assertEquals("2024-01-08", AttendanceRecorder.storageDay(slot));
        assertTrue(AttendanceRecorder.alreadyRecorded(db, "M1", "S1", slot));
        assertFalse(AttendanceRecorder.alreadyRecorded(db, "M1", "S1", "20240108"));
        assertFalse(AttendanceRecorder.alreadyRecorded(db, "M1", "S1", "20240108 00:20"));
        assertEquals("23:40:00", AttendanceSummary.load(db, "M1", null, null).row("S1").firstTimes.get(slot));
    }
}
