package com.iritech.irissample;

import static org.junit.Assert.*;

import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Random;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TeacherToolsRobolectricTest {
    private static final String OWNER = "owner.tools@example.test", OTHER = "other.tools@example.test";
    private static final String SUPER = "super.tools@example.test";
    private Context context;
    private DatabaseHelper helper;
    private SQLiteDatabase db;

    @Before public void setUp() {
        reset();
        helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(SUPER, "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(helper.insertAdmin(OWNER, "test-only-password", "Owner", null, null, null, null, null, "GV-1"));
        assertTrue(helper.insertAdmin(OTHER, "test-only-password", "Other", null, null, null, null, null, "GV-2"));
        String owner = helper.getAdminIdByEmail(OWNER);
        assertTrue(helper.createSubject("OWN", "Owned", null, owner, owner) != -1);
        db = helper.getWritableDatabase();
        for (String id : new String[]{"A", "B", "C", "D"}) {
            db.execSQL("INSERT INTO students(student_id,full_name) VALUES(?,?)", new Object[]{id, "Name " + id});
            db.execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,'OWN','Enrolled')", new Object[]{id});
        }
        AccessPolicy.signIn(OWNER);
    }

    @After public void tearDown() { reset(); }

    private void reset() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        for (String prefs : new String[]{"auto_report", "backup_reminder", "attendance_sync_preferences"})
            context.getSharedPreferences(prefs, 0).edit().clear().commit();
    }

    private static String today() {
        SimpleDateFormat day = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        day.setTimeZone(SmartSchedulePlanner.ZONE);
        return day.format(new Date());
    }

    private void checkin(String student, String date) {
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES(?,'OWN',?,'08:00:00')",
                new Object[]{student, date});
    }

    private int count(String table) {
        try (android.database.Cursor rows = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            rows.moveToFirst();
            return rows.getInt(0);
        }
    }

    @Test public void spotCheckDrawsOnlyPresentStudentsOnceAndNeverTouchesAttendance() {
        checkin("A", today());
        checkin("B", today());
        checkin("C", "01/01/2020");

        assertEquals(1, SpotCheckStore.draw(context, "OWN", 1, new Random(1)));
        assertEquals("chỉ còn một bạn chưa bị gọi", 1, SpotCheckStore.draw(context, "OWN", 5, new Random(1)));
        assertEquals(0, SpotCheckStore.draw(context, "OWN", 5, new Random(1)));
        assertTrue(SpotCheckStore.mark(context, "OWN", "A", SpotCheckStore.MISSING, SpotCheckStore.BY_HAND, DatabaseHelper.dateKey(today())));

        List<SpotCheckStore.Item> items = SpotCheckStore.items(db, "OWN");
        assertEquals(2, items.size());
        assertEquals("A", items.get(0).studentId);
        assertEquals(SpotCheckStore.MISSING, items.get(0).result);
        assertEquals(SpotCheckStore.PENDING, items.get(1).result);
        assertEquals("điểm danh gốc giữ nguyên", 3, count("checkin_history"));
    }

    @Test public void spotChecksFollowCurrentRosterAndRejectStaleResults() {
        checkin("A", today());
        checkin("B", today());
        db.execSQL("UPDATE enrollments SET enrollment_status='Not Enrolled' WHERE student_id='B'");
        assertEquals(1, SpotCheckStore.draw(context, "OWN", 5, new Random(1)));
        String day = DatabaseHelper.dateKey(today());
        assertFalse(SpotCheckStore.mark(context, "OWN", "A", SpotCheckStore.PRESENT, SpotCheckStore.BY_FACE, day + " 01:00"));
        assertFalse(SpotCheckStore.mark(context, "OWN", "B", SpotCheckStore.PRESENT, SpotCheckStore.BY_HAND, day));
        AttendanceAdjustments.setIgnored(context, "OWN", today(), true);
        assertTrue(SpotCheckStore.items(db, "OWN").isEmpty());
        assertFalse(SpotCheckStore.mark(context, "OWN", "A", SpotCheckStore.PRESENT, SpotCheckStore.BY_HAND, day));
        AttendanceAdjustments.setIgnored(context, "OWN", today(), false);
        assertEquals(SpotCheckStore.PENDING, SpotCheckStore.items(db, "OWN").get(0).result);
    }

    @Test public void otherTeacherCannotSpotCheckOrPlan() {
        checkin("A", today());
        AccessPolicy.signIn(OTHER);
        assertThrows(SecurityException.class, () -> SpotCheckStore.draw(context, "OWN", 1, new Random(1)));
        assertThrows(SecurityException.class, () -> AttendanceAdjustments.setPlannedSessions(context, "OWN", 15));
    }

    @Test public void plannedSessionsTellHowManyAbsencesAreLeft() {
        for (int day = 1; day <= 4; day++) checkin("A", "0" + day + "/10/2026");
        checkin("B", "01/10/2026"); // vắng 3
        AttendanceAdjustments.setPlannedSessions(context, "OWN", 15); // 20% của 15 là 3 buổi

        assertEquals(15, AttendanceAdjustments.plannedSessions(db, "OWN"));
        AttendanceSummary summary = AttendanceSummary.load(db, "OWN", null, null);
        assertEquals(3, summary.row("A").absencesLeft(15));
        assertEquals(0, summary.row("B").absencesLeft(15));

        AttendanceAdjustments.setPlannedSessions(context, "OWN", 0);
        assertEquals(0, AttendanceAdjustments.plannedSessions(db, "OWN"));
    }

    @Test public void pdfSplitsLongClassesIntoPagesAndKeepsTheSignatureSpace() {
        List<String[]> rows = new ArrayList<>();
        for (int i = 0; i < 60; i++) rows.add(new String[]{"" + i, "SV" + i, "Tên", "08:00", "Đúng giờ", ""});
        AttendancePdf pdf = new AttendancePdf("BẢNG", "M", "GV", "hôm nay", "", new String[]{"1", "2", "3", "4", "5", "6"},
                new int[]{1, 1, 1, 1, 1, 1}, rows);
        assertEquals(3, pdf.pages());
        for (int page = 0; page < pdf.pages(); page++)
            pdf.draw(new Canvas(Bitmap.createBitmap(AttendancePdf.WIDTH, AttendancePdf.HEIGHT, Bitmap.Config.ARGB_8888)), page);
        assertEquals(1, new AttendancePdf("", "", "", "", "", new String[]{""}, new int[]{1}, new ArrayList<>()).pages());
    }

    @Test public void ignoredMorningDoesNotHideTheAfternoonReport() {
        String day = today();
        String key = DatabaseHelper.dateKey(day);
        checkin("A", day);
        db.execSQL("INSERT INTO local_class_sessions VALUES('OWN',?,1,'test')", new Object[]{key + " 13:00"});
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES('B','OWN',?,'14:00:00')",
                new Object[]{day});
        assertEquals(2, AutoReport.recorded(context, "OWN", day).size());
        AttendanceAdjustments.setIgnored(context, "OWN", day, true);
        assertEquals(java.util.Collections.singleton(key + " 13:00"), AutoReport.recorded(context, "OWN", day));
    }

    @Test public void autoReportNeedsConsentServerAndASuperAdminAndSkipsEmptyDays() {
        String day = today();
        checkin("A", day);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(true);
        assertFalse("chưa đồng ý thì không gửi", AutoReport.due(context, SUPER, "OWN", day));

        assertTrue(AutoReport.enable(context, "OWN", new String[]{"to@example.test"}, AutoReport.classIdentity(context, "OWN")));
        assertTrue(AutoReport.due(context, SUPER, "OWN", day));
        assertFalse("giảng viên thường không có quyền gửi", AutoReport.due(context, OWNER, "OWN", day));
        assertFalse("ngày không ai điểm danh", AutoReport.due(context, SUPER, "OWN", "01/01/2020"));
        AttendanceAdjustments.setIgnored(context, "OWN", day, true);
        assertFalse("buổi đã loại", AutoReport.due(context, SUPER, "OWN", day));
        AttendanceAdjustments.setIgnored(context, "OWN", day, false);
        prefs.setServerMode(false);
        assertFalse(AutoReport.due(context, SUPER, "OWN", day));
        prefs.setServerMode(true);
        AutoReport.disable(context, "OWN");
        assertFalse(AutoReport.due(context, SUPER, "OWN", day));
    }

    @Test public void reportConsentDoesNotFollowAReusedCodeOrStaleConfirmation() {
        String identity = AutoReport.classIdentity(context, "OWN");
        String[] recipients = {"old@example.test"};
        assertTrue(AutoReport.enable(context, "OWN", recipients, identity));
        db.execSQL("UPDATE subjects SET uuid='replacement' WHERE subject_id='OWN'");
        assertFalse(AutoReport.enabled(context, "OWN"));
        assertFalse(AutoReport.enable(context, "OWN", recipients, identity));
        assertEquals(0, AutoReport.recipients(context, "OWN").length);
    }

    @Test public void backupReminderOnlyForLocalDataOfTheSuperAdmin() {
        assertEquals("giảng viên không sao lưu được thì không nhắc", -1, BackupReminder.overdueDays(context, helper));
        AccessPolicy.signIn(SUPER);
        assertEquals("chưa có dữ liệu", -1, BackupReminder.overdueDays(context, helper));
        checkin("A", today());
        assertEquals(0, BackupReminder.overdueDays(context, helper));
        BackupReminder.markDone(context);
        assertEquals(-1, BackupReminder.overdueDays(context, helper));
        context.getSharedPreferences("backup_reminder", 0).edit().putLong("last_backup_at",
                System.currentTimeMillis() - java.util.concurrent.TimeUnit.DAYS.toMillis(20)).commit();
        assertEquals(20, BackupReminder.overdueDays(context, helper));
        new AndroidSyncPrefs(context).setServerMode(true);
        assertEquals(-1, BackupReminder.overdueDays(context, helper));
    }

    @Test public void shortcutsForwardOnlyKnownDestinations() {
        Intent target = new Intent();
        AppShortcuts.forward(new Intent("evil").putExtra(AppShortcuts.EXTRA, AppShortcuts.SCHEDULE), target);
        assertFalse(target.hasExtra(AppShortcuts.EXTRA));
        AppShortcuts.forward(new Intent(AppShortcuts.COURSES), target);
        assertEquals(AppShortcuts.COURSES, target.getStringExtra(AppShortcuts.EXTRA));
    }

    @Test public void remainingTimeReadsNaturally() {
        assertEquals("còn 45 phút", SchedulePanel.remaining(45 * 60_000L, false));
        assertEquals("còn 2 giờ 15 phút", SchedulePanel.remaining(135 * 60_000L, false));
        assertEquals("còn 3 giờ", SchedulePanel.remaining(180 * 60_000L, false));
        assertEquals("còn 2 ngày", SchedulePanel.remaining(2 * 1440 * 60_000L + 5, false));
        assertEquals("tan lớp sau 1 phút", SchedulePanel.remaining(1, true));
    }

    @Test public void homeListsClassesThatNeedAttentionAndOpensThem() {
        for (int day = 1; day <= 4; day++) checkin("A", "0" + day + "/10/2026");
        db.execSQL("UPDATE subjects SET semester_start_date='01/09/2026',semester_end_date='31/12/2099'");
        db.execSQL("UPDATE students SET photo_path='p.jpg' WHERE student_id IN('A','B','C')");
        DashboardRepository.Snapshot data = new DashboardRepository(context,
                ExistingStudentEnrollmentRepository.identity(context)).load();
        assertEquals(3, data.absent.get(0).students);
        assertEquals(4, data.withoutFace.get(0).students);

        android.app.Activity host = Robolectric.buildActivity(androidx.appcompat.app.AppCompatActivity.class,
                new Intent()).get();
        host.setTheme(R.style.AppTheme);
        View block = host.getLayoutInflater().inflate(R.layout.activity_main, null).findViewById(R.id.homeAttention);
        List<Intent> opened = new ArrayList<>();
        HomeAttention.show(host, block, data, opened::add, () -> { });
        ViewGroup rows = block.findViewById(R.id.homeAttentionRows);
        assertEquals(View.VISIBLE, block.getVisibility());
        assertEquals(2, rows.getChildCount());
        assertEquals("3 sinh viên vắng quá 20%",
                ((TextView) rows.getChildAt(0).findViewById(R.id.attentionTitle)).getText().toString());
        rows.getChildAt(0).performClick();
        rows.getChildAt(1).performClick();
        assertEquals(AttendanceWarningActivity.class.getName(), opened.get(0).getComponent().getClassName());
        assertEquals(StudentListActivity.QUICK_NO_FACE,
                opened.get(1).getIntExtra(StudentListActivity.EXTRA_QUICK_FILTER, -1));

        HomeAttention.show(host, block, null, opened::add, () -> { });
        assertEquals(View.GONE, block.getVisibility());
    }

    @Test public void coursesWithoutSemesterDatesAreRemindedInsteadOfCounted() {
        AccessPolicy.signIn(OWNER);
        assertEquals(4, dashboard().students);
        db.execSQL("UPDATE subjects SET semester_end_date=NULL");
        DashboardRepository.Snapshot data = dashboard();
        assertEquals(0, data.subjects);
        assertEquals(0, data.students);
        assertEquals(java.util.Collections.singletonMap("OWN", "Owned"), data.undated);

        assertThrows(IllegalArgumentException.class, () -> helper.updateSubjectSemester("OWN", "01/12/2020", ""));
        assertThrows(IllegalArgumentException.class, () -> helper.updateSubjectSemester("OWN", "02/12/2020", "01/12/2020"));
        AccessPolicy.signIn(OTHER);
        assertThrows(SecurityException.class, () -> helper.updateSubjectSemester("OWN", "01/01/2020", "31/12/2999"));
        AccessPolicy.signIn(OWNER);
        assertTrue(helper.updateSubjectSemester("OWN", "01/01/2020", "31/12/2999"));
        data = dashboard();
        assertEquals(1, data.subjects);
        assertEquals(4, data.students);
        assertTrue(data.undated.isEmpty());
    }

    @Test public void activeStudentListMatchesTheHomeCount() {
        db.execSQL("INSERT INTO students(student_id,full_name) VALUES('OLD','Graduated')");
        for (String who : new String[]{OWNER, SUPER, OTHER}) {
            AccessPolicy.signIn(who);
            StudentListRepository.Snapshot list = new StudentListRepository(context, null,
                    ExistingStudentEnrollmentRepository.identity(context)).load();
            assertEquals(5, list.ids.size());
            assertEquals(who, dashboard().students, list.active.size());
            assertFalse(list.active.contains("OLD"));
        }
    }

    private DashboardRepository.Snapshot dashboard() {
        return new DashboardRepository(context, ExistingStudentEnrollmentRepository.identity(context)).load();
    }

    @Test public void reportCountsExcusedSeparatelyAndLeavesIgnoredDayOut() {
        // Màn báo cáo mở theo ngày của máy, có thể khác ngày Việt Nam khi chạy trên CI.
        String day = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault()).format(new Date());
        checkin("A", day);
        AttendanceAdjustments.excuse(context, "OWN", "B", day, "Ốm");

        AttendanceManagementActivity activity = report();
        assertEquals("Vắng mặt (2)", chip(activity, 2));
        assertEquals("Có phép (1)", chip(activity, 3));
        assertTrue(activity.<TextView>findViewById(R.id.textReportAdjustments).getText().toString()
                .contains("Vắng có phép: 1 lượt"));
        AttendancePdf pdf = activity.pdf();
        assertEquals(4, pdf.rows.size());
        assertEquals("Có phép", pdf.rows.get(1)[4]);

        AttendanceAdjustments.setIgnored(context, "OWN", day, true);
        activity = report();
        assertTrue(activity.<TextView>findViewById(R.id.txtNoChartDataMessage).getText().toString()
                .contains("loại khỏi thống kê"));
    }

    private AttendanceManagementActivity report() {
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class,
                new Intent().putExtra("subject_id", "OWN").putExtra("USER_EMAIL", OWNER)).setup().get();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        return activity;
    }

    private static String chip(AttendanceManagementActivity activity, int index) {
        return ((FilterChips) activity.findViewById(R.id.reportStatusChips)).chipAt(index).getText().toString();
    }

    @Test public void globalMissingIncludesUnassignedButNeverCountsTwice() {
        AccessPolicy.signIn(SUPER);
        db.execSQL("INSERT INTO students(student_id,full_name) VALUES('U','Unassigned')");
        db.execSQL("UPDATE students SET photo_path='avatar.jpg' WHERE student_id='B'");
        db.execSQL("UPDATE subjects SET semester_start_date='01/09/2026',semester_end_date='31/12/2099'");
        db.execSQL("CREATE TABLE IF NOT EXISTS face_embeddings_r50(entity_id TEXT,user_type TEXT,embedding_blob BLOB,updated_at INTEGER)");
        float[] vector = new float[512];
        vector[0] = 1f;
        db.execSQL("INSERT INTO face_embeddings_r50(entity_id,user_type,embedding_blob,updated_at) VALUES('A','students',?,1)",
                new Object[]{com.iritech.irissample.database.face.Mbf512EmbeddingConverter.fromMbf512(vector)});
        db.execSQL("UPDATE enrollments SET enrollment_status='Not Enrolled' WHERE student_id='D'");
        DashboardRepository.Snapshot state = dashboard();
        assertEquals(5, state.totalStudents);
        assertEquals(3, state.students);
        assertEquals(4, state.missingCount);
        assertEquals(2, state.unassignedCount);
        AccessPolicy.signIn(OWNER);
        assertEquals(2, dashboard().missingCount);
    }
}
