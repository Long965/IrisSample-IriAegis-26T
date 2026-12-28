package com.iritech.irissample;

import android.content.ContentValues;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceRepository;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.*;

/**
 * Server chỉ nhận điểm danh của lượt ghi danh có trạng thái "Enrolled". App từng ghi
 * "Not Enrolled" cho mọi lượt ghi danh nên điểm danh bị từ chối khi đồng bộ.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class EnrollmentStatusRobolectricTest {
    /** Room refuses database access on the main thread. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private DatabaseHelper helper;
    private SQLiteDatabase db;

    @Before public void setUp() {
        reset();
        helper = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(helper.insertSuperAdmin("super.enroll@example.test", "test-only-password",
                "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.enroll@example.test");
        String adminId = helper.getAdminIdByEmail("super.enroll@example.test");
        assertTrue(helper.createSubject("OWN", "Owned", null, adminId, adminId) != -1);
        db = helper.getWritableDatabase();
    }

    @After public void tearDown() {
        worker.shutdownNow();
        reset();
    }

    private void reset() {
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void enrollingAnExistingStudentWritesEnrolled() throws Exception {
        student("A");

        worker.submit(() -> FaceRepository.getInstance(RuntimeEnvironment.getApplication())
                .students().enrollExisting("A", "OWN")).get();

        assertEquals("Enrolled", status("A"));
    }

    @Test public void oldRowsAreRepairedAndQueuedForSync() {
        student("A");
        enrollment("A", "Not Enrolled");
        student("B");
        enrollment("B", "Dropped");
        db.delete("sync_outbox", null, null);

        assertEquals(1, helper.repairEnrollmentStatus());

        assertEquals("Enrolled", status("A"));
        assertEquals("Dropped", status("B"));
        try (Cursor queued = db.rawQuery(
                "SELECT COUNT(*) FROM sync_outbox WHERE table_name='enrollments' AND operation='UPDATE'", null)) {
            assertTrue(queued.moveToFirst());
            assertEquals(1, queued.getInt(0));
        }
    }

    private void student(String id) {
        ContentValues values = new ContentValues();
        values.put("student_id", id);
        values.put("full_name", "Student " + id);
        db.insertOrThrow("students", null, values);
    }

    private void enrollment(String id, String status) {
        ContentValues values = new ContentValues();
        values.put("student_id", id);
        values.put("subject_id", "OWN");
        values.put("enrollment_status", status);
        db.insertOrThrow("enrollments", null, values);
    }

    private String status(String id) {
        try (Cursor cursor = db.rawQuery(
                "SELECT enrollment_status FROM enrollments WHERE student_id=?", new String[]{id})) {
            return cursor.moveToFirst() ? cursor.getString(0) : null;
        }
    }

    @Test public void onlyExplicitlySelectedInactiveStudentIsReactivated() throws Exception {
        student("A"); enrollment("A", "Dropped");
        student("B"); enrollment("B", "Not Enrolled");
        db.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES('A','OWN','01/01/2024','07:05:00')");
        assertFalse(AttendanceRoster.hasStudents(RuntimeEnvironment.getApplication(), "OWN"));
        assertTrue(worker.submit(() -> FaceRepository.getInstance(RuntimeEnvironment.getApplication())
                .students().enrollExisting("A", "OWN")).get());
        assertEquals("Enrolled", status("A"));
        assertEquals("Not Enrolled", status("B"));
        assertEquals(1L, android.database.DatabaseUtils.longForQuery(db,
                "SELECT COUNT(*) FROM checkin_history WHERE student_id='A'", null));
        assertEquals(1L, android.database.DatabaseUtils.longForQuery(db,
                "SELECT COUNT(*) FROM local_join_dates WHERE student_id='A'", null));
        assertFalse(worker.submit(() -> FaceRepository.getInstance(RuntimeEnvironment.getApplication())
                .students().enrollExisting("A", "OWN")).get());
    }
}
