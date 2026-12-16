package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.*;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(org.robolectric.RobolectricTestRunner.class)
@Config(sdk = 34)
public class Mbf512LocalPersistenceRobolectricTest {
    private Context context;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication(); FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("super.mbf@example.test",
                "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.mbf@example.test");
    }
    @After public void cleanup() {
        worker.shutdownNow(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private void background(Runnable action) throws Exception { worker.submit(action).get(30, TimeUnit.SECONDS); }
    private float[] vector(int length, int axis) { float[] v = new float[length]; v[axis] = 1; return v; }
    private StudentEntity student(String id, int legacyAxis, int mbfAxis) {
        return new StudentEntity(id, "Student " + id, "", "", null, "",
                vector(192, legacyAxis), vector(512, mbfAxis));
    }
    @Test public void roomStores2048BytesAndPreservesBothModels() throws Exception {
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(context);
            assertFalse(repo.saveStudent(student("S", 0, 1), null, false, true).isDuplicate());
            assertArrayEquals(vector(512, 1), repo.getEmbedding512("S"), 0);
            assertArrayEquals(vector(192, 0), repo.getEmbedding("S", "students"), 0);
            try (Cursor c = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT length(embedding),length(embedding_512) FROM students WHERE student_id='S'", null)) {
                assertTrue(c.moveToFirst()); assertEquals(768, c.getInt(0)); assertEquals(2048, c.getInt(1));
            }
        });
    }
    @Test public void legacyIdentityStillProtectsFirstMbfEnrollment() throws Exception {
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(context);
            StudentEntity old = student("S", 0, 0); old.embedding512 = null;
            repo.saveStudent(old, null, false, true);
            assertThrows(IllegalArgumentException.class, () -> repo.saveStudent(student("S", 1, 0), null, true, true));
            assertNull(repo.getEmbedding512("S"));
            assertFalse(repo.saveStudent(student("S", 0, 0), null, true, true).isDuplicate());
        });
    }
    @Test public void invalidMbfAndFailedEnrollmentNeverCommitPartialStudent() throws Exception {
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(context);
            StudentEntity invalid = student("S", 0, 0); invalid.embedding512[0] = Float.NaN;
            assertThrows(IllegalArgumentException.class, () -> repo.saveStudent(invalid, null, false, true));
            assertNull(repo.students().getById("S"));
            assertThrows(RuntimeException.class, () -> repo.saveStudent(student("S", 0, 0), "missing", false, true));
            assertNull(repo.students().getById("S"));
        });
    }
    @Test public void legacyOwnerWithoutPhotoStillRejectsDuplicateAndUnverifiedUpgrade() throws Exception {
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(context);
            StudentEntity old = student("S", 0, 0); old.embedding512 = null;
            repo.saveStudent(old, null, false, true);
            assertTrue(repo.saveStudent(student("T", 0, 1), null, false, true).isDuplicate());
            assertNull(repo.students().getById("T"));
            StudentEntity unverified = student("S", 0, 0); unverified.embedding = null;
            assertThrows(IllegalArgumentException.class, () -> repo.saveStudent(unverified, null, true, true));
            assertNull(repo.getEmbedding512("S"));
        });
    }
    @Test public void concurrentSameFaceRegistrationsCommitOnlyOneStudent() throws Exception {
        FaceRepository repo = FaceRepository.getInstance(context);
        ExecutorService parallel = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2), start = new CountDownLatch(1);
        try {
            Callable<Boolean> first = () -> {
                ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS));
                return repo.saveStudent(student("S", 0, 0), null, false, true).isDuplicate();
            };
            Callable<Boolean> second = () -> {
                ready.countDown(); assertTrue(start.await(10, TimeUnit.SECONDS));
                return repo.saveStudent(student("T", 1, 0), null, false, true).isDuplicate();
            };
            Future<Boolean> a = parallel.submit(first), b = parallel.submit(second);
            assertTrue(ready.await(10, TimeUnit.SECONDS)); start.countDown();
            assertEquals(1, (a.get(20, TimeUnit.SECONDS) ? 1 : 0) + (b.get(20, TimeUnit.SECONDS) ? 1 : 0));
            background(() -> {
                java.util.List<StudentEntity> rows = FaceDatabase.getInstance(context).studentDao().getAll();
                assertEquals(1, rows.size()); assertArrayEquals(vector(512, 0), rows.get(0).embedding512, 0);
            });
        } finally { parallel.shutdownNow(); assertTrue(parallel.awaitTermination(10, TimeUnit.SECONDS)); }
    }
    @Test public void upgrade24To25PreservesLegacyBusinessData() throws Exception {
        background(() -> {
            DatabaseHelper db = DatabaseHelper.getInstance(context);
            SQLiteDatabase sql = db.getWritableDatabase();
            // Reconstruct the actual v24 student table, without embedding_512.
            sql.execSQL("DROP TABLE students");
            sql.execSQL(com.iritech.irissample.database.StudentSchema.CREATE_STUDENTS.replace("embedding_512 BLOB, ", ""));
            sql.execSQL("CREATE UNIQUE INDEX idx_students_uuid ON students(uuid)");
            sql.execSQL("INSERT INTO students(student_id,full_name,checkin_password,embedding) VALUES('S','Legacy','old-password',?)",
                    new Object[]{FaceEmbeddingConverter.fromFloatArray(vector(192, 0))});
            sql.execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('M','Math')");
            sql.execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S','M')");
            sql.execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date) VALUES('S','M','01/12/2026')");
            sql.execSQL("DROP TABLE IF EXISTS room_master_table"); sql.setVersion(24);
            DatabaseHelper.resetInstance();
            FaceRepository repo = FaceRepository.getInstance(context);
            StudentEntity restored = repo.students().getById("S");
            assertEquals("old-password", restored.checkinPassword);
            assertArrayEquals(vector(192, 0), restored.embedding, 0); assertNull(restored.embedding512);
            try (Cursor c = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery(
                    "SELECT (SELECT COUNT(*) FROM enrollments),(SELECT COUNT(*) FROM checkin_history)", null)) {
                assertTrue(c.moveToFirst()); assertEquals(1, c.getInt(0)); assertEquals(1, c.getInt(1));
            }
        });
    }
}
