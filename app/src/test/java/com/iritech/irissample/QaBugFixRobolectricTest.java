package com.iritech.irissample;

import static org.junit.Assert.*;

import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.TextView;

import com.iritech.irissample.database.face.FaceDatabase;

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
import org.robolectric.shadows.ShadowPowerManager;

import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;

/** Các lỗi tìm được trong đợt kiểm thử 25/12/2026. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class QaBugFixRobolectricTest {
    private static final String SUPER = "super.qa@example.test", TEACHER = "teacher.qa@example.test";
    private static final String DAY = "01/10/2026";
    private final Context context = RuntimeEnvironment.getApplication();
    private DatabaseHelper helper;
    private SQLiteDatabase db;
    private String teacherId;

    @Before public void setUp() {
        reset();
        context.getSharedPreferences("demo_data", Context.MODE_PRIVATE).edit().putBoolean("seeded", true).commit();
        helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(SUPER, "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "Teacher", null, null, null, null, null, "GV-QA"));
        teacherId = helper.getAdminIdByEmail(TEACHER);
        db = helper.getWritableDatabase();
        assertTrue(helper.createSubject("OWN", "Owned", null, teacherId, teacherId) != -1);
        AccessPolicy.signIn(TEACHER);
    }

    @After public void tearDown() { reset(); }

    private void reset() {
        AccessPolicy.signOut();
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    private void student(String id, boolean enrolled) {
        db.execSQL("INSERT INTO students(student_id,full_name) VALUES(?,?)", new Object[]{id, "Tên " + id});
        if (enrolled) db.execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,'OWN','Enrolled')", new Object[]{id});
    }

    private void checkin(String student, String day) {
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES(?,'OWN',?,'08:00:00')",
                new Object[]{student, day});
    }

    private int count(String sql) {
        try (Cursor cursor = db.rawQuery(sql, null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        }
    }

    private Object call(Object target, Class<?> type, String name) throws Exception {
        Method method = type.getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(target);
    }

    private void set(Object target, Class<?> type, String name, Object value) throws Exception {
        Field field = type.getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test public void aNewSubjectDoesNotInheritNotesOfTheDeletedOneWithTheSameCode() {
        student("A", true);
        checkin("A", DAY);
        AttendanceAdjustments.excuse(context, "OWN", "A", "02/10/2026", "Ốm");
        AttendanceAdjustments.setIgnored(context, "OWN", DAY, true);
        assertTrue(AutoReport.enable(context, "OWN", new String[]{"parent@example.test"}, AutoReport.classIdentity(context, "OWN")));

        assertTrue(helper.deleteSubject("OWN"));
        assertTrue(helper.createSubject("OWN", "Lớp mới", null, teacherId, teacherId) != -1);

        assertTrue(AttendanceAdjustments.ignoredDays(db, "OWN").isEmpty());
        assertTrue(AttendanceAdjustments.excused(db, "OWN").isEmpty());
        assertFalse(AutoReport.enabled(context, "OWN"));
    }

    @Test public void deletingTheDemoSubjectFromTheListLeavesNoDemoStudents() {
        assertTrue(DemoData.create(helper, teacherId));
        assertTrue(helper.deleteSubject(DemoData.SUBJECT_ID));

        assertEquals(0, count("SELECT COUNT(*) FROM students WHERE student_id LIKE 'DEMO-%'"));
        assertTrue(DemoData.create(helper, teacherId));
    }

    @Test public void demoCanBeCreatedAgainOverStudentsLeftByAnOlderVersion() {
        assertTrue(DemoData.create(helper, teacherId));
        db.execSQL("DELETE FROM checkin_history");
        db.execSQL("DELETE FROM enrollments");
        db.execSQL("DELETE FROM subjects WHERE subject_id='DEMO01'");

        assertTrue(DemoData.create(helper, teacherId));
        assertEquals(6, count("SELECT COUNT(*) FROM students WHERE student_id LIKE 'DEMO-%'"));
    }

    @Test public void reportCountsAbsencesOfTheCurrentClassOnly() throws Exception {
        for (String id : new String[]{"A", "B", "C"}) student(id, true);
        student("LEFT", false);
        db.execSQL("UPDATE students SET deleted_at=1 WHERE student_id='C'");
        checkin("A", DAY);
        checkin("LEFT", DAY); // đã rời lớp nhưng từng điểm danh

        Set<String> absent = new HashSet<>();
        try (Cursor cursor = helper.getAbsentStudents("OWN", DAY, DAY)) {
            while (cursor.moveToNext()) absent.add(cursor.getString(0));
        }
        assertEquals(java.util.Collections.singleton("B"), absent);

        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class,
                new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", TEACHER)).setup().get();
        set(activity, AttendanceManagementActivity.class, "isSemesterMode", false);
        set(activity, AttendanceManagementActivity.class, "filterStartDate", DAY);
        set(activity, AttendanceManagementActivity.class, "filterEndDate", DAY);
        call(activity, AttendanceManagementActivity.class, "calculateAndShowChart");
        assertEquals("2 SV", row(activity, "txtStatRow1"));
        assertEquals("1 SV", row(activity, "txtStatRow4"));
    }

    private String row(AttendanceManagementActivity activity, String name) throws Exception {
        Field field = AttendanceManagementActivity.class.getDeclaredField(name);
        field.setAccessible(true);
        return ((TextView) field.get(activity)).getText().toString();
    }

    private AddStudentActivity addStudent() {
        return Robolectric.buildActivity(AddStudentActivity.class,
                new Intent().putExtra("subject_id", "OWN")).setup().get();
    }

    private void chooseCamera(AddStudentActivity activity) {
        activity.findViewById(R.id.cardAvatar).performClick();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        Shadows.shadowOf(dialog).clickOnItem(0);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    @Test public void cameraAsksForTheStudentCodeInsteadOfClosingSilently() {
        AddStudentActivity activity = addStudent();
        chooseCamera(activity);

        assertNotNull(((EditText) activity.findViewById(R.id.edtStudentId)).getError());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivityForResult());
    }

    @Test public void savingACodeOwnedByAnotherClassSaysWhatToDo() {
        student("OTHERS", false);
        AddStudentActivity activity = addStudent();
        EditText id = activity.findViewById(R.id.edtStudentId);
        id.setText("OTHERS");
        ((EditText) activity.findViewById(R.id.edtStudentName)).setText("Nguyễn Văn An");
        ((EditText) activity.findViewById(R.id.edtCheckinPassword)).setText("test-only");
        activity.findViewById(R.id.btnSaveStudent).performClick();

        assertNotNull("bấm Lưu mà không có phản hồi", id.getError());
        assertTrue(id.getError().toString().contains(activity.getString(R.string.student_choose_existing)));
    }

    @Test public void homeKeepsTheScreenOnOnlyWhileItIsVisible() {
        ShadowPowerManager.clearWakeLocks();
        MainActivity activity = Robolectric.buildActivity(MainActivity.class,
                new Intent().putExtra("USER_EMAIL", TEACHER)).setup().get();

        android.os.PowerManager.WakeLock lock = ShadowPowerManager.getLatestWakeLock();
        assertTrue("giữ màn hình sáng cả khi đã rời app", lock == null || !lock.isHeld());
        assertNotEquals(0, activity.getWindow().getAttributes().flags
                & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Test public void loginEmailIgnoresLetterCase() {
        assertTrue(helper.isEmailExists("Teacher.QA@Example.test"));
        assertEquals(TEACHER, helper.storedAdminEmail("Teacher.QA@Example.test"));
        assertEquals("nobody@example.test", helper.storedAdminEmail("nobody@example.test"));
    }

    @Test public void cancellingTheFirstRestoreNeverLeavesABlankScreen() throws Exception {
        LoginActivity activity = Robolectric.buildActivity(LoginActivity.class).get();
        File backup = new File(context.getCacheDir(), "qa-backup.db");
        assertTrue(backup.exists() || backup.createNewFile());
        Method show = LoginActivity.class.getDeclaredMethod("showRestorePasswordDialog", File.class, BackupRestoreHelper.class);
        show.setAccessible(true);
        activity.setTheme(R.style.AppTheme_Login);
        ShadowDialog.reset();
        show.invoke(activity, backup, new BackupRestoreHelper(activity));
        androidx.appcompat.app.AlertDialog password = (androidx.appcompat.app.AlertDialog) ShadowDialog.getLatestDialog();
        assertFalse("bấm ra ngoài không được đóng", Shadows.shadowOf(password).isCancelable());
        password.getButton(androidx.appcompat.app.AlertDialog.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        assertNotSame(password, ShadowDialog.getLatestDialog());
        assertTrue(ShadowDialog.getLatestDialog().isShowing());
    }

    @Test public void faceResultWithoutAPendingAccountDoesNotSignIn() throws Exception {
        AccessPolicy.signOut();
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
                android.Manifest.permission.CAMERA, android.Manifest.permission.READ_EXTERNAL_STORAGE,
                android.Manifest.permission.WRITE_EXTERNAL_STORAGE, android.Manifest.permission.READ_PHONE_STATE,
                android.Manifest.permission.ACCESS_NETWORK_STATE);
        LoginActivity activity = Robolectric.buildActivity(LoginActivity.class).setup().get();
        activity.onActivityResult(300, android.app.Activity.RESULT_OK,
                new Intent().putExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, true));

        assertFalse(activity.isFinishing());
        assertNull("không được đăng nhập khi không biết tài khoản", AccessPolicy.email());

        ShadowDialog.reset();
        activity.onActivityResult(300, android.app.Activity.RESULT_CANCELED, null);
        assertNull("không mở đường vào bằng PIN khi không biết tài khoản", ShadowDialog.getLatestDialog());
    }

    private void markDisabledAndCheckedIn() {
        for (String id : new String[]{"A", "GONE"}) {
            student(id, true);
            checkin(id, vietnamToday());
        }
        db.execSQL("UPDATE students SET deleted_at=1 WHERE student_id='GONE'");
    }

    private static String vietnamToday() {
        java.text.SimpleDateFormat day = new java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.ROOT);
        day.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return day.format(new java.util.Date());
    }

    @Test public void semesterCsvSkipsDisabledStudentsLikeTheScreenDoes() throws Exception {
        markDisabledAndCheckedIn();
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class,
                new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", TEACHER)).setup().get();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        Method write = AttendanceManagementActivity.class.getDeclaredMethod("writeSemesterModeCsv", java.io.OutputStream.class);
        write.setAccessible(true);
        write.invoke(activity, out);
        String csv = out.toString("UTF-8");
        assertTrue(csv, csv.contains("Tên A"));
        assertFalse(csv, csv.contains("Tên GONE"));
    }

    @Test public void spotCheckNeverPicksADisabledStudent() {
        markDisabledAndCheckedIn();
        assertEquals(1, SpotCheckStore.draw(context, "OWN", 5, new java.util.Random(1)));
        assertEquals(0, count("SELECT COUNT(*) FROM local_spot_checks WHERE student_id='GONE'"));
    }

    @Test public void reportOpensOnTheVietnamDayWhateverTheDeviceZone() throws Exception {
        java.util.TimeZone before = java.util.TimeZone.getDefault();
        try {
            // Hai múi giờ cách nhau 26 tiếng: luôn có ít nhất một múi lệch ngày so với Việt Nam.
            for (String zone : new String[]{"Etc/GMT+12", "Pacific/Kiritimati"}) {
                java.util.TimeZone.setDefault(java.util.TimeZone.getTimeZone(zone));
                AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class,
                        new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", TEACHER)).setup().get();
                Field day = AttendanceManagementActivity.class.getDeclaredField("singleDaySelectedDate");
                day.setAccessible(true);
                assertEquals(vietnamToday(), day.get(activity));
            }
        } finally {
            java.util.TimeZone.setDefault(before);
        }
    }

    @Test public void subjectCodesDifferingOnlyInLetterCaseAreTheSameSubject() throws Exception {
        assertEquals(-1, helper.createSubject("own", "Trùng mã", null, teacherId, teacherId));
        assertEquals(1, count("SELECT COUNT(*) FROM subjects"));
        Method exists = SubjectCsvImport.class.getDeclaredMethod("exists", DatabaseHelper.class, String.class);
        exists.setAccessible(true);
        assertEquals("nhập CSV phải báo mã đã tồn tại", true, exists.invoke(null, helper, "own"));
    }

    @Test public void anInvalidOldScheduleIsReportedWithItsSubjectCode() {
        db.execSQL("UPDATE subjects SET time_slot='lịch cũ sai' WHERE subject_id='OWN'");
        ScheduleConflictGuard.Conflict teacherSide = assertThrows(ScheduleConflictGuard.Conflict.class,
                () -> helper.createSubject("NEW", "Mới", "Thứ 2 - 7:00 đến 9:00", teacherId, teacherId));
        assertTrue(teacherSide.getMessage(), teacherSide.getMessage().contains("OWN"));
        assertTrue(teacherSide.message(context), teacherSide.message(context).contains("OWN"));

        student("A", true);
        db.execSQL("UPDATE enrollments SET enrollment_status='Enrolled'");
        db.execSQL("INSERT INTO subjects(subject_id,subject_name,time_slot) VALUES('B','B','Thứ 2 - 7:00 đến 9:00')");
        ScheduleConflictGuard.Conflict studentSide = assertThrows(ScheduleConflictGuard.Conflict.class,
                () -> ScheduleConflictGuard.enrollment(
                        FaceDatabase.getInstance(context).getOpenHelper().getWritableDatabase(), "A", "B"));
        assertTrue(studentSide.getMessage(), studentSide.getMessage().contains("OWN"));
    }

    @Test public void importedRecipientWithoutANameGetsTheDefaultName() throws Exception {
        AccessPolicy.signIn(SUPER);
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class,
                new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", SUPER)).setup().get();
        android.net.Uri uri = android.net.Uri.parse("content://qa.example/recipients.csv");
        Shadows.shadowOf(context.getContentResolver()).registerInputStream(uri, new java.io.ByteArrayInputStream(
                "email,name\nparent@example.test,\n".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        Method read = AttendanceManagementActivity.class.getDeclaredMethod("importEmailsFromCsv", android.net.Uri.class);
        read.setAccessible(true);
        read.invoke(activity, uri);
        Field list = AttendanceManagementActivity.class.getDeclaredField("emailRecipientList");
        list.setAccessible(true);
        java.util.List<?> recipients = (java.util.List<?>) list.get(activity);
        assertEquals(1, recipients.size());
        assertEquals("Người nhận", ((com.iritech.irissample.model.EmailRecipient) recipients.get(0)).getRecipientName());
    }

    @Test public void warningFilterSurvivesRecreation() {
        student("A", true);
        Intent intent = new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", TEACHER);
        org.robolectric.android.controller.ActivityController<AttendanceWarningActivity> first =
                Robolectric.buildActivity(AttendanceWarningActivity.class, intent).setup();
        first.get().<FilterChips>findViewById(R.id.warningChips).chipAt(1).performClick();
        android.os.Bundle state = new android.os.Bundle();
        first.saveInstanceState(state).pause().stop().destroy();

        AttendanceWarningActivity again = Robolectric.buildActivity(AttendanceWarningActivity.class, intent)
                .create(state).start().restoreInstanceState(state).resume().get();
        assertTrue(again.<FilterChips>findViewById(R.id.warningChips).chipAt(1).isSelected());
    }
}
