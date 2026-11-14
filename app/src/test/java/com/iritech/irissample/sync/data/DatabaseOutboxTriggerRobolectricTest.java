package com.iritech.irissample.sync.data;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;

import com.iritech.irissample.DatabaseHelper;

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
        context.deleteDatabase("attendance.db");
        dbHelper = new DatabaseHelper(context);
        db = dbHelper.getWritableDatabase();
    }

    @After
    public void tearDown() {
        if (dbHelper != null) dbHelper.close();
        context.deleteDatabase("attendance.db");
    }

    private long count(String sql) {
        try (Cursor c = db.rawQuery(sql, null)) {
            assertTrue(c.moveToFirst());
            return c.getLong(0);
        }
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
