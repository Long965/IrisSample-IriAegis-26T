package com.iritech.irissample.sync.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.sync.model.SyncChange;
import com.google.gson.JsonObject;
import java.util.Collections;
import java.util.Arrays;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/**
 * Unit test chạy trên Robolectric kiểm thử Outbox, Trigger, và cờ chặn (Trigger Suppression).
 * Đáp ứng Task 9 và Task 11 trong Kế hoạch tích hợp.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class DatabaseOutboxTriggerRobolectricTest {

    private Context context;
    private DatabaseHelper dbHelper;
    private SQLiteDatabase db;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        dbHelper = DatabaseHelper.getInstance(context);
        db = dbHelper.getWritableDatabase();
    }

    @After
    public void tearDown() {
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    private long count(String sql) {
        try (Cursor c = db.rawQuery(sql, null)) {
            assertTrue(c.moveToFirst());
            return c.getLong(0);
        }
    }

    @Test
    public void adminPasswordIsSentOnlyWhenCreatedOrChanged() {
        db.execSQL("INSERT INTO admin(admin_id,email,password,full_name,role,uuid) "
                + "VALUES('ADM_TEST','admin@example.com','initial-secret','Admin','ADMIN','admin-uuid')");
        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            SyncChange created = repo.getPendingChanges(10).get(0);
            assertTrue(created.getPayload().get("password").getAsString().startsWith("pbkdf2_sha256$"));
            repo.markSynced(Collections.singletonList(created.getChangeId()));
            db.execSQL("UPDATE admin SET full_name='New name' WHERE admin_id='ADM_TEST'");
            SyncChange profile = repo.getPendingChanges(10).get(0);
            assertFalse(profile.getPayload().has("password"));
            repo.markSynced(Collections.singletonList(profile.getChangeId()));
            db.execSQL("UPDATE admin SET password='new-secret' WHERE admin_id='ADM_TEST'");
            SyncChange changed = repo.getPendingChanges(10).get(0);
            assertTrue(changed.getPayload().get("password").getAsString().startsWith("pbkdf2_sha256$"));
        }
    }

    @Test
    public void legacySha256AdminHashIsNotHashedAgainDuringSync() {
        String legacy = "a".repeat(64);
        db.execSQL("INSERT INTO admin(admin_id,email,password,full_name,role,uuid) "
                + "VALUES('ADM_LEGACY','legacy@example.com',?,'Legacy','ADMIN','legacy-uuid')",
                new Object[]{legacy});
        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            assertEquals(legacy, repo.getPendingChanges(10).get(0).getPayload()
                    .get("password").getAsString());
        }
    }

    @Test
    public void checkinPasswordSyncTransfersOnlyHashAndCanVerifyOnAnotherDevice() throws Exception {
        db.execSQL("INSERT INTO students(student_id, full_name, checkin_password, uuid) "
                + "VALUES('SYNC_STUDENT', 'Student', 'secret123', 'sync-student-uuid')");
        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            SyncChange outgoing = repo.getPendingChanges(10).get(0);
            String hash = outgoing.getPayload().get("checkin_password").getAsString();
            assertTrue(hash.startsWith("pbkdf2_sha256$"));
            assertNotEquals("secret123", hash);

            db.execSQL("DELETE FROM students WHERE student_id='SYNC_STUDENT'");
            db.execSQL("DELETE FROM sync_outbox");
            SyncChange incoming = new SyncChange(
                    "server-change", "sync-student-uuid", "students", "INSERT",
                    outgoing.getPayload(), 1L);
            incoming.setSeq(1L);
            repo.applyPulledChanges(Collections.singletonList(incoming), 1L);
            java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                assertEquals("Student", worker.submit(() ->
                        dbHelper.verifyCheckinPassword("SYNC_STUDENT", "secret123"))
                        .get(60, java.util.concurrent.TimeUnit.SECONDS));
            } finally {
                worker.shutdownNow();
            }
        }
    }

    @Test
    public void checkinCredentialHashSurvivesSyncWithoutBeingHashedAgain() throws Exception {
        String hash = com.iritech.irissample.CheckinCredential.hash("secret123");
        db.execSQL("INSERT INTO students(student_id, full_name, checkin_password, uuid) "
                + "VALUES('SYNC_STUDENT', 'Student', ?, 'sync-student-uuid')", new Object[]{hash});
        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            SyncChange outgoing = repo.getPendingChanges(10).get(0);
            assertEquals(hash, outgoing.getPayload().get("checkin_password").getAsString());
            db.execSQL("DELETE FROM students WHERE student_id='SYNC_STUDENT'");
            db.execSQL("DELETE FROM sync_outbox");
            SyncChange incoming = new SyncChange("server-change", "sync-student-uuid", "students",
                    "INSERT", outgoing.getPayload(), 1L);
            incoming.setSeq(1L);
            repo.applyPulledChanges(Collections.singletonList(incoming), 1L);
            java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
            try {
                assertEquals("Student", worker.submit(() ->
                        dbHelper.verifyCheckinPassword("SYNC_STUDENT", "secret123"))
                        .get(60, java.util.concurrent.TimeUnit.SECONDS));
            } finally {
                worker.shutdownNow();
            }
        }
    }

    @Test
    public void malformedCheckinHashIsOmittedFromPushAndIgnoredOnPull() {
        db.execSQL("INSERT INTO students(student_id, full_name, checkin_password, uuid) "
                + "VALUES('SYNC_STUDENT', 'Student', '$checkin$broken', 'sync-student-uuid')");
        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            JsonObject payload = repo.getPendingChanges(10).get(0).getPayload();
            assertFalse(payload.has("checkin_password"));

            db.execSQL("DELETE FROM students WHERE student_id='SYNC_STUDENT'");
            db.execSQL("DELETE FROM sync_outbox");
            payload.addProperty("checkin_password", "pbkdf2_sha256$broken");
            SyncChange incoming = new SyncChange("server-change", "sync-student-uuid", "students",
                    "INSERT", payload, 1L);
            incoming.setSeq(1L);
            repo.applyPulledChanges(Collections.singletonList(incoming), 1L);
            try (Cursor row = db.rawQuery(
                    "SELECT checkin_password FROM students WHERE student_id='SYNC_STUDENT'", null)) {
                assertTrue(row.moveToFirst());
                assertNull(row.getString(0));
            }
        }
    }

    @Test
    public void failedOutboxRowRetriesAfterBackoffAndPullSkipsOnlyConflictingRow() {
        db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('LOCAL', 'Local', 'local-uuid')");
        String changeId;
        try (Cursor c = db.rawQuery("SELECT change_id FROM sync_outbox WHERE uuid='local-uuid' LIMIT 1", null)) {
            assertTrue(c.moveToFirst());
            changeId = c.getString(0);
        }
        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            repo.markFailed(Collections.singletonList(changeId), "Server rejected");
            assertEquals(1, repo.getFailedCount());
            assertEquals(0, repo.getPendingChanges(10).size());
            db.execSQL("UPDATE sync_outbox SET next_retry_at=0 WHERE change_id=?", new Object[]{changeId});
            assertEquals(1, repo.getPendingChanges(10).size());
            repo.markFailed(Collections.singletonList(changeId), "Server rejected again");

            JsonObject conflict = new JsonObject();
            conflict.addProperty("student_id", "LOCAL");
            conflict.addProperty("full_name", "Server value");
            SyncChange first = new SyncChange("remote-1", "local-uuid", "students", "UPDATE", conflict, 1L);
            first.setSeq(1L);
            JsonObject safe = new JsonObject();
            safe.addProperty("student_id", "OTHER");
            safe.addProperty("full_name", "Other student");
            SyncChange second = new SyncChange("remote-2", "other-uuid", "students", "INSERT", safe, 2L);
            second.setSeq(2L);
            repo.applyPulledChanges(Arrays.asList(first, second), 2L);
            assertEquals(2L, repo.getLastSeq());
            assertEquals(1, count("SELECT COUNT(*) FROM sync_deferred WHERE seq=1"));
            repo.retryFailedChanges();
            repo.markSynced(Collections.singletonList(changeId));
            repo.applyPulledChanges(Collections.emptyList(), 2L);
            assertEquals(0, count("SELECT COUNT(*) FROM sync_deferred"));
        }
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='LOCAL' AND full_name='Server value'"));
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='OTHER'"));
    }

    @Test
    public void dateKeysSortAcrossMonthBoundary() {
        assertTrue(DatabaseHelper.dateKey("15/01/2026").compareTo(DatabaseHelper.dateKey("01/02/2026")) < 0);
        try (Cursor c = db.rawQuery("SELECT " + DatabaseHelper.sqlDateKey("d")
                + " FROM (SELECT '15/01/2026' d UNION ALL SELECT '01/02/2026') ORDER BY 1", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("20260115", c.getString(0));
            assertTrue(c.moveToNext());
            assertEquals("20260201", c.getString(0));
        }
    }

    @Test
    public void enrollmentPullCreatesMissingStudentBeforeEnrollment() {
        db.execSQL("INSERT INTO subjects(subject_id, subject_name) VALUES('LATE', 'Late course')");
        db.execSQL("DELETE FROM sync_outbox");

        JsonObject student = new JsonObject();
        student.addProperty("student_id", "OLD_STUDENT");
        student.addProperty("full_name", "Existing on server");
        student.addProperty("uuid", "student-uuid");
        JsonObject enrollment = new JsonObject();
        enrollment.addProperty("student_id", "OLD_STUDENT");
        enrollment.addProperty("subject_id", "LATE");
        enrollment.add("student", student);
        SyncChange change = new SyncChange("enrollment-uuid", "enrollment-uuid",
                "enrollments", "INSERT", enrollment, 1000L);
        change.setSeq(10L);

        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            repo.applyPulledChanges(Collections.singletonList(change), 10L);
            assertEquals(10L, repo.getLastSeq());
        }
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='OLD_STUDENT'"));
        assertEquals(1, count("SELECT COUNT(*) FROM enrollments WHERE student_id='OLD_STUDENT' AND subject_id='LATE'"));
        assertEquals(0, count("SELECT COUNT(*) FROM sync_outbox"));
    }

    @Test
    public void teacherPullAcceptsSubjectCreatedByAdminOutsideServerScope() {
        db.execSQL("INSERT INTO admin(admin_id,email,full_name,role) "
                + "VALUES('ADM_001','teacher@example.invalid','Teacher','ADMIN')");
        db.execSQL("DELETE FROM sync_outbox");

        JsonObject subject = new JsonObject();
        subject.addProperty("subject_id", "SCOPED_SUBJECT");
        subject.addProperty("subject_name", "Scoped subject");
        subject.addProperty("created_by", "SADM_001");
        subject.addProperty("instructor_id", "ADM_001");
        SyncChange change = new SyncChange("subject-uuid", "subject-uuid",
                "subjects", "INSERT", subject, 1000L);
        change.setSeq(1L);

        try (SQLiteSyncRepository repo = new SQLiteSyncRepository(context)) {
            repo.applyPulledChanges(Collections.singletonList(change), 1L);
            assertEquals(1L, repo.getLastSeq());
        }
        assertEquals(1, count("SELECT COUNT(*) FROM subjects WHERE subject_id='SCOPED_SUBJECT' "
                + "AND instructor_id='ADM_001' AND created_by IS NULL"));
        assertEquals(0, count("SELECT COUNT(*) FROM sync_outbox"));
    }

    @Test
    public void testStudentInsert_createsOutboxPending() {
        db.execSQL("INSERT INTO students(student_id, full_name, email) VALUES('SV01', 'Nguyen Van A', 'a@test.com')");

        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='students' AND operation='INSERT' AND status='PENDING'"));
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='SV01' AND uuid IS NOT NULL"));
    }

    @Test
    public void testStudentUpdate_createsOutboxUpdate() {
        db.execSQL("INSERT INTO students(student_id, full_name, email) VALUES('SV02', 'Nguyen Van B', 'b@test.com')");
        db.execSQL("DELETE FROM sync_outbox"); // Xóa outbox của insert

        db.execSQL("UPDATE students SET full_name='Nguyen Van B Updated' WHERE student_id='SV02'");

        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='students' AND operation='UPDATE' AND status='PENDING'"));
    }

    @Test
    public void testStudentDelete_createsOutboxDelete() {
        db.execSQL("INSERT INTO students(student_id, full_name) VALUES('SV03', 'Nguyen Van C')");
        db.execSQL("DELETE FROM sync_outbox");

        db.execSQL("DELETE FROM students WHERE student_id='SV03'");

        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='students' AND operation='DELETE' AND status='PENDING'"));
    }

    @Test
    public void testSubjectInsertAndUpdate_createsOutboxEntries() {
        db.execSQL("INSERT INTO subjects(subject_id, subject_name, time_slot) VALUES('SUB01', 'Lap trinh Java', 'Thu 2')");
        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='subjects' AND operation='INSERT'"));

        db.execSQL("UPDATE subjects SET subject_name='Lap trinh Java Nang cao' WHERE subject_id='SUB01'");
        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='subjects' AND operation='UPDATE'"));
    }

    @Test
    public void testApplyRemote_suppressesTriggers_noOutboxGenerated() {
        db.execSQL("DELETE FROM sync_outbox");

        // Mô phỏng quá trình Pull từ server về qua applyRemote
        dbHelper.applyRemote(() -> {
            db.execSQL("INSERT INTO students(student_id, full_name, uuid, updated_at) VALUES('REMOTE01', 'Sinh vien Remote', 'uuid-remote-01', 1000)");
            db.execSQL("UPDATE students SET full_name='Sinh vien Remote Edit' WHERE student_id='REMOTE01'");
        });

        // Xác nhận dữ liệu kéo về không được sinh outbox (ngăn ngừa vòng lặp)
        assertEquals("Không được tạo outbox khi đang applyRemote", 0, count("SELECT COUNT(*) FROM sync_outbox"));
        assertEquals("Cờ chặn phải được trả về 0 sau khi hoàn thành", 0, count("SELECT is_suppressed FROM sync_state WHERE id=1"));
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='REMOTE01' AND uuid='uuid-remote-01'"));
    }

    @Test
    public void testApplyRemote_withException_resetsSuppressionFlag() {
        try {
            dbHelper.applyRemote(() -> {
                throw new RuntimeException("Giả lập lỗi trong luồng pull");
            });
            fail("Phải ném ngoại lệ");
        } catch (RuntimeException expected) {
            // Mong đợi ngoại lệ
        }

        assertEquals("Cờ chặn phải luôn được reset về 0 dù có lỗi xảy ra", 0, count("SELECT is_suppressed FROM sync_state WHERE id=1"));

        // Xác nhận sau lỗi, các thao tác cục bộ vẫn ghi outbox bình thường
        db.execSQL("INSERT INTO students(student_id, full_name) VALUES('LOCAL01', 'Sinh vien Local')");
        assertEquals(1, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='students'"));
    }

    @Test
    public void testEnqueueAllForSync_isIdempotent() {
        dbHelper.applyRemote(() -> {
            db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('E1', 'A', 'u1')");
            db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('E2', 'B', 'u2')");
        });
        assertEquals(0, count("SELECT COUNT(*) FROM sync_outbox"));

        dbHelper.enqueueAllForSync();
        assertEquals(2, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='students' AND status='PENDING'"));

        // Gọi lần 2 không được tạo duplicate outbox
        dbHelper.enqueueAllForSync();
        assertEquals(2, count("SELECT COUNT(*) FROM sync_outbox WHERE table_name='students' AND status='PENDING'"));
    }
}
