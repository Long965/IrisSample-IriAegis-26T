package com.iritech.irissample;

import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceRepository;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class StudentImportRepositoryRobolectricTest {
    @Test public void existingStudentEnrollmentRespectsPermissionAndPreservesStoredData() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                android.content.Context context = RuntimeEnvironment.getApplication();
                android.database.sqlite.SQLiteDatabase db = DatabaseHelper.getInstance(context).getWritableDatabase();
                db.execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('M1','Math')");
                FaceRepository repo = FaceRepository.getInstance(context);
                repo.insertStudentWithoutFace(new StudentEntity("SV1", "Đỗ Thị Ánh", "a@example.invalid",
                        "0912345678", null, "123456", null));
                StudentEntity before = repo.students().getById("SV1");
                StudentCsvParser.Result parsed = StudentCsvEncodingTest.read(
                        "student_id,full_name,checkin_password\nSV1,Changed,changed\n"
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
                StudentImport.Result denied = StudentImport.save(parsed, repo, "M1", () -> false);
                assertEquals(1, denied.failed);
                try (android.database.Cursor rows = db.rawQuery("SELECT * FROM enrollments", null)) {
                    assertEquals(0, rows.getCount());
                }
                for (int i = 0; i < 2; i++) {
                    StudentImport.Result allowed = StudentImport.save(parsed, repo, "M1", () -> true);
                    assertEquals(1, allowed.existing);
                    assertEquals(0, allowed.added);
                }
                try (android.database.Cursor rows = db.rawQuery("SELECT * FROM enrollments", null)) {
                    assertEquals(1, rows.getCount());
                }
                StudentEntity after = repo.students().getById("SV1");
                assertEquals(before.fullName, after.fullName);
                assertEquals(before.checkinPassword, after.checkinPassword);
                assertEquals(before.uuid, after.uuid);
                assertEquals(before.email, after.email);
                return null;
            }).get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); }
    }

    @Before public void setUp() {
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @After public void tearDown() {
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void duplicateImportKeepsOriginalStudentAndPersistsValidRecord() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                FaceRepository repo = FaceRepository.getInstance(RuntimeEnvironment.getApplication());
                StudentEntity first = new StudentEntity("QA_S1", "Tên ban đầu", "a@example.invalid", "0912345678", null, "", null);
                StudentEntity duplicate = new StudentEntity("QA_S1", "Tên mới", "b@example.invalid", "0912345679", null, "", null);
                assertTrue(repo.insertStudentWithoutFace(first));
                assertFalse(repo.insertStudentWithoutFace(duplicate));
                repo.saveStudent(duplicate, null, false, false);
                StudentEntity stored = repo.students().getById("QA_S1");
                assertEquals("Tên ban đầu", stored.fullName);
                assertEquals("a@example.invalid", stored.email);
                return null;
            }).get();
        } finally { worker.shutdown(); }
    }
}
