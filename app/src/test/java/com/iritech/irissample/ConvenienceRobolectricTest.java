package com.iritech.irissample;

import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.sqlite.SQLiteDatabase;
import android.os.Looper;
import android.widget.EditText;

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

import static org.junit.Assert.*;

/** Môn đang giờ học lên đầu, tìm sinh viên, nhấn giữ sao chép, báo lưu khi mất mạng. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class ConvenienceRobolectricTest {
    private static final String TEACHER = "teacher.easy@example.test";
    private final Context context = RuntimeEnvironment.getApplication();
    private SQLiteDatabase db;

    @Before public void setUp() {
        reset();
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin("super.easy@example.test", "test-only-password",
                "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.easy@example.test");
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "Teacher", null, null, null,
                null, null, "GV-EASY"));
        String teacherId = helper.getAdminIdByEmail(TEACHER);
        assertTrue(helper.createSubject("OWN", "Owned", null, teacherId, teacherId) != -1);
        db = helper.getWritableDatabase();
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

    @Test public void classTimeStartsAQuarterHourEarlyAndEndsAfterTheLateLimit() {
        assertFalse(ClassTime.within("07:00:00", "09:15:00", "06:44:59"));
        assertTrue(ClassTime.within("07:00:00", "09:15:00", "06:45:00"));
        assertTrue(ClassTime.within("07:00:00", "09:15:00", "09:15:00"));
        assertFalse(ClassTime.within("07:00:00", "09:15:00", "09:15:01"));
    }

    @Test public void searchFindsByNameWithoutAccentsOrById() {
        student("SV01", "Trần Thị Bình", null);
        student("SV02", "Lê Chi", null);
        AttendanceWarningActivity activity = Robolectric.buildActivity(AttendanceWarningActivity.class,
                new Intent().putExtra("subject_id", "OWN")).setup().get();
        RecyclerView list = activity.findViewById(R.id.recyclerWarning);
        EditText search = activity.findViewById(R.id.editWarningSearch);

        search.setText("binh");
        assertEquals(1, list.getAdapter().getItemCount());
        search.setText("sv02");
        assertEquals(1, list.getAdapter().getItemCount());
        search.setText("");
        assertEquals(2, list.getAdapter().getItemCount());
    }

    @Test public void copyingPutsTheChosenValueOnTheClipboard() {
        student("SV01", "An", "an@example.test");
        android.app.Activity activity = Robolectric.buildActivity(AttendanceWarningActivity.class,
                new Intent().putExtra("subject_id", "OWN")).setup().get();

        CopyStudentInfo.show(activity, "SV01");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AlertDialog dialog = (AlertDialog) ShadowDialog.getLatestDialog();
        assertEquals(2, dialog.getListView().getAdapter().getCount());
        dialog.getListView().performItemClick(null, 1, 1);

        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        assertEquals("an@example.test", clipboard.getPrimaryClip().getItemAt(0).getText().toString());
    }

    @Test public void offlineNoteAppearsOnlyInServerModeWithoutNetwork() {
        assertEquals("", OfflineNote.text(false, false));
        assertEquals("", OfflineNote.text(true, true));
        assertTrue(OfflineNote.text(true, false).contains("sẽ đồng bộ"));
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
}
