package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.view.View;

import androidx.appcompat.app.AlertDialog;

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

import static org.junit.Assert.*;

/** Dữ liệu mẫu (tạo, xóa, không đồng bộ) và lời hướng dẫn chỉ hiện lần đầu. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DemoAndHintRobolectricTest {
    private static final String TEACHER = "teacher.demo@example.test";
    private final Context context = RuntimeEnvironment.getApplication();
    private DatabaseHelper helper;
    private SQLiteDatabase db;
    private String teacherId;

    @Before public void setUp() {
        reset();
        helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin("super.demo@example.test", "test-only-password",
                "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.demo@example.test");
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "Teacher", null, null, null,
                null, null, "GV-DEMO"));
        teacherId = helper.getAdminIdByEmail(TEACHER);
        db = helper.getWritableDatabase();
        db.execSQL("DELETE FROM sync_outbox");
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

    @Test public void createsAWarningListWithoutQueuingAnythingForSync() {
        assertTrue(DemoData.create(helper, teacherId));

        AttendanceSummary summary = AttendanceSummary.of(helper, DemoData.SUBJECT_ID);
        assertEquals(10, summary.totalSessions);
        assertEquals(6, summary.rows.size());
        assertEquals(2, summary.count(AttendanceSummary.Level.DANGER));
        assertEquals(2, summary.count(AttendanceSummary.Level.WARNING));
        assertEquals(0, count("sync_outbox"));
        assertTrue(DemoData.exists(helper));
        assertFalse("tạo lần hai không nhân đôi", DemoData.create(helper, teacherId));
    }

    @Test public void removingKeepsRealDataAndLeavesNothingToSync() {
        assertTrue(helper.createSubject("OWN", "Owned", null, teacherId, teacherId) != -1);
        db.execSQL("INSERT INTO students(student_id,full_name) VALUES('SV01','Real')");
        db.execSQL("DELETE FROM sync_outbox");
        assertTrue(DemoData.create(helper, teacherId));
        // Sửa dữ liệu mẫu bằng thao tác thường vẫn phải chạy được.
        db.execSQL("UPDATE students SET full_name='Đổi tên' WHERE student_id='DEMO-SV01'");
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_time,checkin_date) "
                + "VALUES('DEMO-SV01','DEMO01','07:00:00','01/01/2026')");

        DemoData.remove(helper);

        assertFalse(DemoData.exists(helper));
        assertEquals(1, count("subjects"));
        assertEquals(1, count("students"));
        assertEquals(0, count("enrollments"));
        assertEquals(0, count("checkin_history"));
        assertEquals(0, count("sync_outbox"));
    }

    @Test public void demoDataIsNeverPushedToTheServer() {
        assertTrue(DemoData.create(helper, teacherId));
        helper.enqueueAllForSync();
        assertFalse(DemoData.exists(helper));
        try (Cursor cursor = db.rawQuery(
                "SELECT COUNT(*) FROM sync_outbox WHERE uuid LIKE 'demo-%'", null)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(0, cursor.getInt(0));
        }
    }

    @Test public void aRealSubjectWithTheSameCodeIsLeftAlone() {
        assertTrue(helper.createSubject(DemoData.SUBJECT_ID, "Thật", null, teacherId, teacherId) != -1);
        assertFalse(DemoData.exists(helper));
        assertFalse(DemoData.create(helper, teacherId));
        DemoData.remove(helper);
        assertEquals(1, count("subjects"));
    }

    @Test public void demoDataIsReadyOnFirstOpenAndStaysDeletedOnceRemoved() {
        MainActivity activity = openMain();
        View button = activity.findViewById(R.id.btnDemoData);
        assertEquals(View.VISIBLE, button.getVisibility());
        assertTrue("mở app là có sẵn", DemoData.exists(helper));

        button.performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        android.app.AlertDialog confirm = (android.app.AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue("xóa phải hỏi trước", DemoData.exists(helper));
        confirm.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(DemoData.exists(helper));

        View reopened = openMain().findViewById(R.id.btnDemoData);
        assertFalse("đã xóa thì không tự tạo lại", DemoData.exists(helper));
        reopened.performClick();
        assertTrue(DemoData.exists(helper));
    }

    private MainActivity openMain() {
        return Robolectric.buildActivity(MainActivity.class,
                new Intent().putExtra("USER_EMAIL", TEACHER)).setup().get();
    }

    @Test public void eachHintShowsOnlyTheFirstTime() {
        assertTrue(DemoData.create(helper, teacherId));
        Intent intent = new Intent().putExtra("subject_id", DemoData.SUBJECT_ID)
                .putExtra("USER_EMAIL", TEACHER);

        ShadowDialog.reset();
        Robolectric.buildActivity(AttendanceWarningActivity.class, intent).setup();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog hint = (AlertDialog) ShadowDialog.getLatestDialog();
        assertNotNull(hint);
        hint.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();

        ShadowDialog.reset();
        Robolectric.buildActivity(AttendanceWarningActivity.class, intent).setup();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(ShadowDialog.getLatestDialog());
    }

    private int count(String table) {
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getInt(0);
        }
    }
}
