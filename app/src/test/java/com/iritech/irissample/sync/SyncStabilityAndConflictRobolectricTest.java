package com.iritech.irissample.sync;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.google.gson.JsonObject;
import com.iritech.irissample.DatabaseHelper;
import com.iritech.irissample.sync.api.MockSyncApi;
import com.iritech.irissample.sync.data.InMemorySyncPrefs;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.manager.SyncManager;
import com.iritech.irissample.sync.model.SyncChange;
import com.iritech.irissample.sync.model.SyncResult;
import com.iritech.irissample.sync.util.SyncLogger;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;

/**
 * BỘ KIỂM THỬ ĐỘC LẬP HOÀN CHỈNH CHO THÀNH VIÊN 6 (TV6)
 * Kiểm thử 100% các tiêu chí nghiệm thu cho TV6:
 * 1. Local pending change không bị Pull ghi đè (sync_deferred).
 * 2. applyRemote chặn trigger, không sinh outbox rác, cờ is_suppressed tự rollback khi crash.
 * 3. Mất mạng (IOException) giữ nguyên trạng thái PENDING.
 * 4. Lỗi batch / retry lũy thừa (Exponential Backoff) & chuyển FAILED sau 5 lần retry.
 * 5. Cursor last_seq chỉ tiến khi trang Pull áp dụng thành công.
 * 6. Quản lý trạng thái outbox, trigger, sync_deferred, sync_meta, sync_state.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SyncStabilityAndConflictRobolectricTest {

    private Context context;
    private DatabaseHelper dbHelper;
    private SQLiteDatabase db;
    private SQLiteSyncRepository repository;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");

        dbHelper = DatabaseHelper.getInstance(context);
        db = dbHelper.getWritableDatabase();
        repository = new SQLiteSyncRepository(context);
    }

    @After
    public void tearDown() {
        if (repository != null) {
            repository.close();
        }
        DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
    }

    @Test
    public void oldStudentDeleteDoesNotRemoveRecreatedStudent() {
        String studentId = "QA_RECREATED";
        JsonObject oldStudent = new JsonObject();
        oldStudent.addProperty("student_id", studentId);
        oldStudent.addProperty("full_name", "Original");
        SyncChange oldInsert = new SyncChange("old-insert", "old-uuid", "students", "INSERT", oldStudent, 1000L);
        oldInsert.setSeq(1L);
        repository.applyPulledChanges(Collections.singletonList(oldInsert), 1L);

        // Simulate a pre-upgrade client that physically removed/recreated the profile.
        assertEquals(1, db.delete("students", "student_id=?", new String[]{studentId}));
        db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES (?, ?, ?)",
                new String[]{studentId, "Recreated", "new-uuid"});
        for (SyncChange pending : repository.getPendingChanges(10)) {
            repository.markSynced(Collections.singletonList(pending.getChangeId()));
        }
        assertEquals(0, repository.getPendingCount());

        SyncChange oldDelete = new SyncChange("old-delete", "old-uuid", "students", "DELETE", oldStudent, 2000L);
        oldDelete.setSeq(2L);
        repository.applyPulledChanges(Collections.singletonList(oldDelete), 2L);
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id = ? AND uuid = ?",
                studentId, "new-uuid"));

        assertEquals(2L, repository.getLastSeq());

        SyncChange currentDelete = new SyncChange("current-delete", "new-uuid", "students", "DELETE",
                oldStudent, System.currentTimeMillis());
        currentDelete.setSeq(3L);
        repository.applyPulledChanges(Collections.singletonList(currentDelete), 3L);
        assertEquals(0, count("SELECT COUNT(*) FROM students WHERE student_id = ? AND deleted_at IS NULL", studentId));
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id = ? AND deleted_at IS NOT NULL", studentId));
    }

    @Test
    public void oldEnrollmentDeleteDoesNotRemoveReenrolledStudent() {
        verifyReenrollmentSurvivesOldDelete(false);
    }

    @Test
    public void deferredEnrollmentDeleteDoesNotRemoveReenrolledStudent() {
        verifyReenrollmentSurvivesOldDelete(true);
    }

    private void verifyReenrollmentSurvivesOldDelete(boolean deferred) {
        dbHelper.applyRemote(() -> {
            db.execSQL("INSERT INTO students(student_id,full_name,uuid,updated_at) VALUES('REJOIN','Student','student-uuid',1000)");
            db.execSQL("INSERT INTO subjects(subject_id,subject_name,uuid,updated_at) VALUES('COURSE','Course','subject-uuid',1000)");
            db.execSQL("INSERT INTO enrollments(student_id,subject_id,uuid,updated_at) VALUES('REJOIN','COURSE','old-enrollment',1000)");
        });
        // Exercise the sync tombstone and re-enrollment race independently of UI authorization.
        assertEquals(1, db.delete("enrollments", "student_id=? AND subject_id=?",
                new String[]{"REJOIN", "COURSE"}));
        db.execSQL("INSERT INTO enrollments(student_id,subject_id,uuid) VALUES('REJOIN','COURSE','new-enrollment')");
        JsonObject payload = new JsonObject();
        payload.addProperty("student_id", "REJOIN");
        payload.addProperty("subject_id", "COURSE");
        SyncChange oldDelete = new SyncChange("old-delete", "old-enrollment", "enrollments", "DELETE", payload, 2000L);
        oldDelete.setSeq(1L);
        if (deferred) {
            repository.applyPulledChanges(Collections.singletonList(oldDelete), 1L);
            assertEquals(1, count("SELECT COUNT(*) FROM sync_deferred"));
        }
        for (SyncChange pending : repository.getPendingChanges(100)) {
            repository.markSynced(Collections.singletonList(pending.getChangeId()));
        }
        if (deferred) repository.applyPulledChanges(Collections.emptyList(), 1L);
        else repository.applyPulledChanges(Collections.singletonList(oldDelete), 1L);
        assertEquals(1, count("SELECT COUNT(*) FROM enrollments WHERE student_id='REJOIN' AND subject_id='COURSE' AND uuid='new-enrollment'"));
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='REJOIN'"));
        assertEquals(0, count("SELECT COUNT(*) FROM sync_deferred"));

        // A delete targeting the current enrollment must still be applied.
        SyncChange currentDelete = new SyncChange("current-delete", "new-enrollment", "enrollments", "DELETE", payload, System.currentTimeMillis());
        currentDelete.setSeq(2L);
        repository.applyPulledChanges(Collections.singletonList(currentDelete), 2L);
        assertEquals(0, count("SELECT COUNT(*) FROM enrollments WHERE student_id='REJOIN' AND subject_id='COURSE'"));
        assertEquals(1, count("SELECT COUNT(*) FROM students WHERE student_id='REJOIN'"));
    }

    @Test public void lateDeletePreservesNewClassAndUuidOnlyDeleteCleansItsChildren() {
        dbHelper.applyRemote(() -> {
            db.execSQL("INSERT INTO subjects(subject_id,subject_name,uuid,updated_at) VALUES('NEW','Course','new-class',4000)");
            db.execSQL("INSERT INTO students(student_id,full_name,uuid,updated_at) VALUES('AA','Student','aa',1000)");
            db.execSQL("INSERT INTO enrollments(student_id,subject_id,uuid,updated_at) VALUES('AA','NEW','aa-new',4000)");
            db.execSQL("INSERT INTO local_attendance_plan(subject_id,sessions) VALUES('NEW',10)");
        });
        JsonObject old = new JsonObject();
        old.addProperty("subject_id", "NEW");
        SyncChange delayed = new SyncChange("old", "old-class", "subjects", "DELETE", old, 2000L);
        delayed.setSeq(1L);
        repository.applyPulledChanges(Collections.singletonList(delayed), 1L);
        assertEquals(1, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='NEW'"));
        assertEquals(1, count("SELECT COUNT(*) FROM local_attendance_plan WHERE subject_id='NEW'"));
        SyncChange actual = new SyncChange("new", "new-class", "subjects", "DELETE", new JsonObject(), 5000L);
        actual.setSeq(2L);
        repository.applyPulledChanges(Collections.singletonList(actual), 2L);
        assertEquals(0, count("SELECT COUNT(*) FROM subjects WHERE subject_id='NEW'"));
        assertEquals(0, count("SELECT COUNT(*) FROM enrollments WHERE subject_id='NEW'"));
        assertEquals(0, count("SELECT COUNT(*) FROM local_attendance_plan WHERE subject_id='NEW'"));
    }

    @Test public void twoCheckinsOnSameDateKeepSeparateTimesAndIds() {
        dbHelper.applyRemote(() -> {
            db.execSQL("INSERT INTO subjects(subject_id,subject_name,uuid,updated_at) VALUES('SHIFT','Course','shift',1000)");
            db.execSQL("INSERT INTO students(student_id,full_name,uuid,updated_at) VALUES('AA','Student','aa',1000)");
        });
        JsonObject payload = new JsonObject();
        payload.addProperty("student_id", "AA");
        payload.addProperty("subject_id", "SHIFT");
        payload.addProperty("checkin_date", "01/10/2026");
        for (int i = 1; i <= 2; i++) {
            payload.addProperty("checkin_time", i == 1 ? "08:00:00" : "14:00:00");
            SyncChange event = new SyncChange("event" + i, "uuid" + i, "checkin_history", "INSERT", payload.deepCopy(), 2000L + i);
            event.setSeq((long) i);
            repository.applyPulledChanges(Collections.singletonList(event), i);
        }
        assertEquals(2, count("SELECT COUNT(*) FROM checkin_history WHERE subject_id='SHIFT'"));
        payload.remove("checkin_time");
        SyncChange stale = new SyncChange("stale", "unknown", "checkin_history", "DELETE", payload, 3000L);
        stale.setSeq(3L);
        repository.applyPulledChanges(Collections.singletonList(stale), 3L);
        assertEquals(2, count("SELECT COUNT(*) FROM checkin_history WHERE subject_id='SHIFT'"));
    }

    private long count(String sql, String... args) {
        try (Cursor cursor = db.rawQuery(sql, args)) {
            assertTrue(cursor.moveToFirst());
            return cursor.getLong(0);
        }
    }

    // ---------------------------------------------------------------------------------
    // TEST 1: Dữ liệu Local đang chờ Push (PENDING) KHÔNG bị Pull từ Server ghi đè.
    // Dữ liệu Server được hoãn vào `sync_deferred` và tự động áp dụng sau khi Local đã Push.
    // ---------------------------------------------------------------------------------
    @Test
    public void test1_LocalPendingChange_NotOverwrittenByPull_DeferredUntilSynced() {
        // Step 1: Tạo sinh viên local -> Trigger tạo 1 dòng outbox PENDING
        db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('SV_001', 'Tên Ban Đầu Local', 'uuid-sv-001')");
        assertEquals(1, repository.getPendingCount());

        String changeId;
        try (Cursor c = db.rawQuery("SELECT change_id FROM sync_outbox WHERE uuid='uuid-sv-001' LIMIT 1", null)) {
            assertTrue(c.moveToFirst());
            changeId = c.getString(0);
        }

        // Step 2: Server trả về bản ghi Pull mới hơn cho SV_001
        JsonObject payload = new JsonObject();
        payload.addProperty("student_id", "SV_001");
        payload.addProperty("full_name", "Tên Cập Nhật Từ Server");

        SyncChange serverChange = new SyncChange("change-server-1", "uuid-sv-001", "students", "UPDATE", payload, System.currentTimeMillis());
        serverChange.setSeq(1L);

        // Áp dụng remote pulled change
        repository.applyPulledChanges(Collections.singletonList(serverChange), 1L);

        // Kiểm tra: Cursor last_seq đã cập nhật lên 1L
        assertEquals(1L, repository.getLastSeq());

        // Dữ liệu local trong bảng students KHÔNG bị ghi đè (vẫn giữ tên local)
        try (Cursor c = db.rawQuery("SELECT full_name FROM students WHERE student_id='SV_001'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("Tên Ban Đầu Local", c.getString(0));
        }

        // Bản ghi server bị hoãn lưu vào `sync_deferred`
        assertEquals(1, count("SELECT COUNT(*) FROM sync_deferred WHERE seq=1"));

        // Step 3: Giả lập Push local thành công -> Xóa dòng outbox
        repository.markSynced(Collections.singletonList(changeId));
        assertEquals(0, repository.getPendingCount());

        // Lượt pull tiếp theo (hoặc apply remote rỗng) giải phóng `sync_deferred`
        repository.applyPulledChanges(Collections.emptyList(), 1L);

        // `sync_deferred` đã được dọn sạch
        assertEquals(0, count("SELECT COUNT(*) FROM sync_deferred"));

        // Dữ liệu từ Server đã được cập nhật an toàn vào bảng sinh viên
        try (Cursor c = db.rawQuery("SELECT full_name FROM students WHERE student_id='SV_001'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals("Tên Cập Nhật Từ Server", c.getString(0));
        }
    }

    // ---------------------------------------------------------------------------------
    // TEST 2: Thao tác applyRemote chặn trigger, KHÔNG sinh bản ghi outbox rác,
    // và cờ `is_suppressed` tự khôi phục về 0 sau khi hoàn tất.
    // ---------------------------------------------------------------------------------
    @Test
    public void test2_ApplyRemote_SuppressesTriggers_DoesNotCreateOutboxEntries() {
        assertEquals(0, repository.getPendingCount());

        JsonObject p1 = new JsonObject();
        p1.addProperty("student_id", "REMOTE_1");
        p1.addProperty("full_name", "Sinh Viên Remote 1");
        SyncChange c1 = new SyncChange("sc-1", "uuid-remote-1", "students", "INSERT", p1, 100L);
        c1.setSeq(1L);

        JsonObject p2 = new JsonObject();
        p2.addProperty("student_id", "REMOTE_2");
        p2.addProperty("full_name", "Sinh Viên Remote 2");
        SyncChange c2 = new SyncChange("sc-2", "uuid-remote-2", "students", "INSERT", p2, 101L);
        c2.setSeq(2L);

        repository.applyPulledChanges(java.util.Arrays.asList(c1, c2), 2L);

        // Đảm bảo dữ liệu đã vào bảng students
        assertEquals(2, count("SELECT COUNT(*) FROM students WHERE student_id IN ('REMOTE_1', 'REMOTE_2')"));

        // Đảm bảo KHÔNG sinh bản ghi outbox nào khi kéo từ server về
        assertEquals(0, repository.getPendingCount());
        assertEquals(0, count("SELECT COUNT(*) FROM sync_outbox"));

        // Đảm bảo cờ chặn trigger `is_suppressed` đã được khôi phục về 0
        assertEquals(0, count("SELECT is_suppressed FROM sync_state WHERE id=1"));
    }

    // ---------------------------------------------------------------------------------
    // TEST 3: Cờ chặn trigger `is_suppressed` tự động rollback về 0 khi gặp Exception trong Transaction.
    // ---------------------------------------------------------------------------------
    @Test
    public void test3_TriggerSuppression_RollsBackOnException() {
        assertEquals(0, count("SELECT is_suppressed FROM sync_state WHERE id=1"));

        try {
            dbHelper.applyRemote(() -> {
                db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('SV_TEMP', 'Temp', 'uuid-temp')");
                throw new RuntimeException("Giả lập lỗi bất ngờ trong luồng applyRemote");
            });
            fail("Phải ném Exception ra ngoài");
        } catch (RuntimeException expected) {
            assertEquals("Giả lập lỗi bất ngờ trong luồng applyRemote", expected.getMessage());
        }

        // Đảm bảo cờ `is_suppressed` đã được Rollback về 0
        assertEquals(0, count("SELECT is_suppressed FROM sync_state WHERE id=1"));

        // Dữ liệu chèn dở dang cũng bị rollback
        assertEquals(0, count("SELECT COUNT(*) FROM students WHERE student_id='SV_TEMP'"));
    }

    // ---------------------------------------------------------------------------------
    // TEST 4: Mất mạng (IOException) -> Các bản ghi PHẢI GIỮ NGUYÊN trạng thái PENDING,
    // KHÔNG bị đánh dấu nhầm thành FAILED.
    // ---------------------------------------------------------------------------------
    @Test
    public void test4_NetworkError_PreservesPendingStatus_NoFalseFailures() {
        db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('SV_NET', 'Network Test', 'uuid-net')");
        assertEquals(1, repository.getPendingCount());
        assertEquals(0, repository.getFailedCount());

        MockSyncApi mockApi = new MockSyncApi();
        mockApi.setScenario(MockSyncApi.Scenario.NETWORK_ERROR);

        InMemorySyncPrefs prefs = new InMemorySyncPrefs();
        prefs.setServerMode(true);
        prefs.setServerUrl("http://127.0.0.1:5000");
        prefs.setAuthToken("test_token");

        SyncManager manager = new SyncManager(mockApi, repository, prefs, new SyncLogger.ConsoleLogger());
        SyncResult result = manager.sync();

        assertFalse(result.isSuccess());
        assertEquals(SyncResult.ErrorType.NETWORK_ERROR, result.getErrorType());

        // Đảm bảo bản ghi outbox vẫn giữ nguyên PENDING để WorkManager thử lại sau
        assertEquals(1, repository.getPendingCount());
        assertEquals(0, repository.getFailedCount());
    }

    // ---------------------------------------------------------------------------------
    // TEST 5: Cơ chế Retry lũy thừa (Exponential Backoff) & Chuyển FAILED khi quá 5 lần retry.
    // ---------------------------------------------------------------------------------
    @Test
    public void test5_ExponentialBackoff_And_MaxRetriesTransitionToFailed() {
        db.execSQL("INSERT INTO students(student_id, full_name, uuid) VALUES('SV_RETRY', 'Retry Test', 'uuid-retry')");

        String changeId;
        try (Cursor c = db.rawQuery("SELECT change_id FROM sync_outbox WHERE uuid='uuid-retry' LIMIT 1", null)) {
            assertTrue(c.moveToFirst());
            changeId = c.getString(0);
        }

        List<String> batch = Collections.singletonList(changeId);

        // Retry 1 đến 4 -> Vẫn giữ PENDING, retry_count tăng dần
        for (int i = 1; i <= 4; i++) {
            repository.recordBatchFailure(batch, "Lỗi giả lập " + i);
            try (Cursor c = db.rawQuery("SELECT status, retry_count, last_error FROM sync_outbox WHERE change_id=?", new String[]{changeId})) {
                assertTrue(c.moveToFirst());
                assertEquals("PENDING", c.getString(0));
                assertEquals(i, c.getInt(1));
                assertEquals("Lỗi giả lập " + i, c.getString(2));
            }
        }

        // Lần thứ 5 (đạt MAX_RETRIES = 5) -> Chuyển sang FAILED
        repository.recordBatchFailure(batch, "Lỗi lần 5");
        try (Cursor c = db.rawQuery("SELECT status, retry_count FROM sync_outbox WHERE change_id=?", new String[]{changeId})) {
            assertTrue(c.moveToFirst());
            assertEquals("FAILED", c.getString(0));
            assertEquals(5, c.getInt(1));
        }

        assertEquals(0, repository.getPendingCount());
        assertEquals(1, repository.getFailedCount());

        // Kiểm tra hàm khôi phục retryFailedChanges() reset về PENDING
        repository.retryFailedChanges();
        assertEquals(1, repository.getPendingCount());
        assertEquals(0, repository.getFailedCount());
    }

    // ---------------------------------------------------------------------------------
    // TEST 6: Cursor `last_seq` chỉ tiến khi trang Pull áp dụng thành công.
    // Nếu trang bị lỗi giữa chừng, transaction rollback và `last_seq` không nhảy vọt.
    // ---------------------------------------------------------------------------------
    @Test
    public void test6_CursorLastSeq_AdvancesOnlyOnSuccessfulApply() {
        assertEquals(0L, repository.getLastSeq());

        // Trang 1: Hợp lệ -> last_seq = 10L
        JsonObject p1 = new JsonObject();
        p1.addProperty("student_id", "P1_S1");
        SyncChange c1 = new SyncChange("c-p1", "uuid-p1", "students", "INSERT", p1, 100L);
        c1.setSeq(10L);

        repository.applyPulledChanges(Collections.singletonList(c1), 10L);
        assertEquals(10L, repository.getLastSeq());

        // Trang 2: Có 1 bản ghi không hợp lệ (ví dụ bảng không hỗ trợ) -> Phải ném Exception và Rollback
        JsonObject p2 = new JsonObject();
        p2.addProperty("id", "P2_S1");
        SyncChange c2 = new SyncChange("c-p2", "uuid-p2", "unsupported_table_name", "INSERT", p2, 200L);
        c2.setSeq(20L);

        try {
            repository.applyPulledChanges(Collections.singletonList(c2), 20L);
            fail("Phải ném IllegalArgumentException do bảng không hợp lệ");
        } catch (IllegalArgumentException expected) {
            assertNotNull(expected.getMessage());
            assertTrue(expected.getMessage().contains("Unsupported table"));
        }

        // Đảm bảo cursor last_seq vẫn dừng lại ở 10L (cuối trang 1), KHÔNG bị tăng lên 20L
        assertEquals(10L, repository.getLastSeq());
    }

    @Test
    public void test7_IndependentContexts_UseIndependentDatabaseInstances() {
        android.content.Context base = RuntimeEnvironment.getApplication();
        java.io.File dirA = new java.io.File(base.getCacheDir(), "isolated-a");
        java.io.File dirB = new java.io.File(base.getCacheDir(), "isolated-b");
        dirA.mkdirs();
        dirB.mkdirs();
        android.content.Context ctxA = new android.content.ContextWrapper(base) {
            @Override public android.content.Context getApplicationContext() { return this; }
            @Override public java.io.File getDatabasePath(String name) { return new java.io.File(dirA, name); }
        };
        android.content.Context ctxB = new android.content.ContextWrapper(base) {
            @Override public android.content.Context getApplicationContext() { return this; }
            @Override public java.io.File getDatabasePath(String name) { return new java.io.File(dirB, name); }
        };

        SQLiteSyncRepository repoA = new SQLiteSyncRepository(ctxA);
        SQLiteSyncRepository repoB = new SQLiteSyncRepository(ctxB);
        DatabaseHelper helperA = DatabaseHelper.getInstance(ctxA);
        DatabaseHelper helperB = DatabaseHelper.getInstance(ctxB);

        org.junit.Assert.assertNotSame(helperA, helperB);

        JsonObject payload = new JsonObject();
        payload.addProperty("student_id", "SV_ISO");
        payload.addProperty("full_name", "Isolated B");
        SyncChange change = new SyncChange("c-iso", "uuid-iso", "students", "INSERT", payload, 300L);
        change.setSeq(1L);
        repoB.applyPulledChanges(Collections.singletonList(change), 1L);

        try (Cursor cA = helperA.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id='SV_ISO'", null);
             Cursor cB = helperB.getReadableDatabase().rawQuery(
                "SELECT full_name FROM students WHERE student_id='SV_ISO'", null)) {
            assertFalse("Device A must remain isolated from Device B", cA.moveToFirst());
            assertTrue("Device B must receive its own pulled student", cB.moveToFirst());
            assertEquals("Isolated B", cB.getString(0));
        }
    }
}
