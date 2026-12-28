package com.iritech.irissample;

import static org.junit.Assert.*;

import android.appwidget.AppWidgetManager;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Calendar;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NewTermWidgetBackupRobolectricTest {
    private static final String SUPER = "super.term@example.test", OWNER = "owner.term@example.test",
            OTHER = "other.term@example.test";
    private static final String SLOT = "Thứ 2 - 07:00 đến 09:00";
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
        assertTrue(helper.createSubject("CNTT-101", "Nhập môn", SLOT, owner, owner) != -1);
        db = helper.getWritableDatabase();
        db.execSQL("UPDATE subjects SET semester_start_date='01/09/2026',semester_end_date='31/12/2026'");
        for (String id : new String[]{"A", "B", "GONE"}) {
            db.execSQL("INSERT INTO students(student_id,full_name) VALUES(?,?)", new Object[]{id, "Name " + id});
            db.execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES(?,'CNTT-101','Enrolled')",
                    new Object[]{id});
        }
        db.execSQL("UPDATE students SET deleted_at='2026-01-01' WHERE student_id='GONE'");
        AccessPolicy.signIn(OWNER);
    }

    @After public void tearDown() { reset(); }

    private void reset() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("next_class_widget", 0).edit().clear().commit();
    }

    private int count(String sql) {
        try (Cursor rows = db.rawQuery(sql, null)) { rows.moveToFirst(); return rows.getInt(0); }
    }

    private String refused(String id, String from, String to, boolean students) {
        int before = count("SELECT COUNT(*) FROM subjects");
        try { helper.openNewTerm("CNTT-101", id, from, to, students); }
        catch (RuntimeException expected) {
            assertEquals("không được để lại lớp dở dang", before, count("SELECT COUNT(*) FROM subjects"));
            return expected.getClass().getSimpleName();
        }
        throw new AssertionError("phải bị từ chối");
    }

    @Test public void newTermKeepsScheduleAndLeavesOldClassAlone() {
        assertEquals("CNTT-101-K2", helper.suggestTermCode("CNTT-101"));
        helper.openNewTerm("CNTT-101", "CNTT-101-K2", "04/01/2027", "30/04/2027", false);
        try (Cursor row = db.rawQuery("SELECT subject_name,time_slot,instructor_id,semester_start_date,semester_end_date,"
                + "subject_status FROM subjects WHERE subject_id='CNTT-101-K2'", null)) {
            assertTrue(row.moveToFirst());
            assertEquals("Nhập môn", row.getString(0));
            assertEquals(SLOT, row.getString(1));
            assertEquals(helper.getAdminIdByEmail(OWNER), row.getString(2));
            assertEquals("04/01/2027", row.getString(3));
            assertEquals("30/04/2027", row.getString(4));
            assertEquals(DatabaseHelper.STATUS_ASSIGNED, row.getString(5));
        }
        assertEquals(0, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='CNTT-101-K2'"));
        assertEquals(3, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='CNTT-101'"));
        assertArrayEquals(new String[]{"01/09/2026", "31/12/2026"}, helper.getSubjectSemesterRange("CNTT-101"));
        assertEquals("CNTT-101-K3", helper.suggestTermCode("CNTT-101-K2"));
    }

    @Test public void copyingStudentsSkipsDisabledProfiles() {
        assertEquals(2, helper.countActiveEnrollments("CNTT-101"));
        helper.openNewTerm("CNTT-101", "K2", "04/01/2027", "30/04/2027", true);
        assertEquals(2, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='K2'"));
        assertEquals(0, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='K2' AND student_id='GONE'"));
    }

    @Test public void copyAndPreviewExcludeStudentsWhoLeft() {
        db.execSQL("UPDATE enrollments SET enrollment_status='Not Enrolled' WHERE student_id='B'");
        assertEquals(1, helper.countActiveEnrollments("CNTT-101"));
        helper.openNewTerm("CNTT-101", "K2", "04/01/2027", "30/04/2027", true);
        assertEquals(1, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='K2'"));
        assertEquals(1, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='K2' AND student_id='A'"));
    }

    @Test public void badInputNeverLeavesAPartialClass() {
        assertEquals("IllegalArgumentException", refused("cntt-101", "04/01/2027", "30/04/2027", false));
        assertEquals("IllegalArgumentException", refused("có dấu", "04/01/2027", "30/04/2027", false));
        assertEquals("IllegalArgumentException", refused("K2", "", "30/04/2027", false));
        assertEquals("IllegalArgumentException", refused("K2", "31/12/2026", "30/04/2027", false));
        db.execSQL("UPDATE subjects SET semester_end_date=NULL");
        assertEquals("IllegalArgumentException", refused("K2", "04/01/2027", "30/04/2027", false));
    }

    @Test public void studentClashRollsEverythingBack() {
        AccessPolicy.signIn(SUPER);
        String other = helper.getAdminIdByEmail(OTHER);
        assertTrue(helper.createSubject("CLASH", "Khác", SLOT, other, other) != -1);
        db.execSQL("UPDATE subjects SET semester_start_date='04/01/2027',semester_end_date='30/04/2027' WHERE subject_id='CLASH'");
        db.execSQL("INSERT INTO enrollments(student_id,subject_id,enrollment_status) VALUES('A','CLASH','Enrolled')");
        AccessPolicy.signIn(OWNER);
        assertEquals("Conflict", refused("K2", "04/01/2027", "30/04/2027", true));
        assertEquals(0, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='K2'"));
        helper.openNewTerm("CNTT-101", "K2", "04/01/2027", "30/04/2027", false);
    }

    @Test public void anotherTeacherCannotOpenATermFromThisCourse() {
        AccessPolicy.signIn(OTHER);
        assertEquals("SecurityException", refused("K2", "04/01/2027", "30/04/2027", false));
        AccessPolicy.signOut();
        assertEquals("SecurityException", refused("K2", "04/01/2027", "30/04/2027", false));
    }

    @Test public void widgetShowsOwnNextClassAndForgetsItAfterLogout() {
        long monday = at(2026, Calendar.OCTOBER, 5, 6, 0);
        try { NextClassWidget.next(context, monday); fail("chưa ai đăng nhập"); }
        catch (SecurityException expected) { }
        NextClassWidget.signedIn(context, OWNER);
        SmartSchedulePlanner.Occurrence next = NextClassWidget.next(context, monday);
        assertEquals("CNTT-101", next.course.id);
        assertEquals("Hôm nay\n07:00 – 09:00", NextClassWidget.time(next, monday));
        assertFalse(NextClassWidget.time(next, monday - 24 * 3600_000L).startsWith("Hôm nay"));

        AccessPolicy.signOut(); // phiên hết hạn: lịch vẫn còn
        assertNotNull(NextClassWidget.next(context, monday));
        View shown = NextClassWidget.views(context, next, true, monday).apply(context, new FrameLayout(context));
        assertEquals("Nhập môn", ((TextView) shown.findViewById(R.id.widgetClass)).getText().toString());
        assertEquals(View.VISIBLE, shown.findViewById(R.id.widgetTime).getVisibility());

        NextClassWidget.signedIn(context, OTHER);
        assertNull(NextClassWidget.next(context, monday));
        ServerSessionCoordinator.logout(context);
        try { NextClassWidget.next(context, monday); fail("đã đăng xuất"); }
        catch (SecurityException expected) { }
    }

    @Test public void widgetIsRegisteredAndOnlyKnownActionsAreForwarded() {
        assertTrue(context.getPackageManager().queryBroadcastReceivers(
                new Intent(AppWidgetManager.ACTION_APPWIDGET_UPDATE).setPackage(context.getPackageName()), 0)
                .stream().anyMatch(info -> info.activityInfo.name.endsWith("NextClassWidget")));
        Intent to = new Intent();
        AppShortcuts.forward(new Intent("something.else"), to);
        assertNull(to.getStringExtra(AppShortcuts.EXTRA));
        AppShortcuts.forward(new Intent(AppShortcuts.NEXT_CLASS), to);
        assertEquals(AppShortcuts.NEXT_CLASS, to.getStringExtra(AppShortcuts.EXTRA));
    }

    @Test public void backupScreenHidesActionsThatHaveNothingToWorkOn() {
        AccessPolicy.signIn(SUPER);
        BackupRestoreActivity screen = Robolectric.buildActivity(BackupRestoreActivity.class,
                new Intent(context, BackupRestoreActivity.class).putExtra("USER_EMAIL", SUPER)).setup().get();
        assertEquals("Chưa có bản nào trên máy", ((TextView) screen.findViewById(R.id.textViewStatus)).getText().toString());
        assertEquals(View.GONE, screen.findViewById(R.id.btnViewBackups).getVisibility());
        assertEquals(View.GONE, screen.findViewById(R.id.btnDeleteBackups).getVisibility());
        assertTrue(screen.findViewById(R.id.btnRestore).isEnabled());
        long now = System.currentTimeMillis();
        assertEquals("Hôm nay", BackupRestoreActivity.age(now, now));
        assertEquals("Hôm qua", BackupRestoreActivity.age(now - 24 * 3600_000L, now));
        assertEquals("9 ngày trước", BackupRestoreActivity.age(now - 9 * 24 * 3600_000L, now));
    }

    private static long at(int year, int month, int day, int hour, int minute) {
        Calendar time = Calendar.getInstance(SmartSchedulePlanner.ZONE);
        time.clear();
        time.set(year, month, day, hour, minute);
        return time.getTimeInMillis();
    }
}
