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
        AuthorizedTestSession.start(RuntimeEnvironment.getApplication());
    }

    @After public void tearDown() {
        AccessPolicy.signOut();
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

    @Test public void courseImportCountsOnlyNewMembershipsAndPreservesProfiles() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                FaceRepository repo = FaceRepository.getInstance(RuntimeEnvironment.getApplication());
                DatabaseHelper db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
                db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
                repo.insertStudentWithoutFace(new StudentEntity("QA_S1", "Original", "a@example.invalid", "0912345678", null, "", null));
                StudentCsvParser.Result parsed = StudentCsvParser.parse(new java.io.BufferedReader(new java.io.StringReader(
                        "student_id,full_name\nQA_S1,Changed\nQA_S2,New\n")));
                java.util.List<Integer> progress = new java.util.ArrayList<>();
                StudentImport.Result first = StudentImport.save(parsed, repo, "QA", () -> true,
                        (completed, total) -> { assertEquals(2, total); progress.add(completed); });
                assertEquals(1, first.added);
                assertEquals(1, first.existing);
                assertEquals(1, first.enrolled);
                assertEquals(0, first.failed);
                assertEquals(java.util.Arrays.asList(1, 2), progress);
                StudentImport.Result repeated = StudentImport.save(parsed, repo, "QA", () -> true);
                assertEquals(0, repeated.added);
                assertEquals(2, repeated.existing);
                assertEquals(0, repeated.enrolled);
                assertEquals("Original", repo.students().getById("QA_S1").fullName);
                try (android.database.Cursor rows = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM enrollments", null)) {
                    assertTrue(rows.moveToFirst()); assertEquals(2, rows.getInt(0));
                }
                return null;
            }).get();
        } finally { worker.shutdown(); }
    }

    @Test public void progressAccountsForRejectedAndFailedRowsWithoutClaimingWrites() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                StudentCsvParser.Result parsed = StudentCsvParser.parse(new java.io.BufferedReader(new java.io.StringReader(
                        "student_id,full_name\nQA_S1,One\nQA_S2,Two\nQA_S3,Three\n")));
                java.util.List<Integer> progress = new java.util.ArrayList<>();
                java.util.concurrent.atomic.AtomicInteger permissionCalls = new java.util.concurrent.atomic.AtomicInteger();
                StudentImport.Result result = StudentImport.save(parsed,
                        FaceRepository.getInstance(RuntimeEnvironment.getApplication()), "MISSING",
                        () -> permissionCalls.incrementAndGet() == 1,
                        (completed, total) -> { assertEquals(3, total); progress.add(completed); });
                assertEquals(java.util.Arrays.asList(1, 2, 3), progress);
                assertEquals(3, result.failed);
                assertEquals(0, result.added + result.existing + result.enrolled);
                assertNull(FaceRepository.getInstance(RuntimeEnvironment.getApplication()).students().getById("QA_S1"));
                return null;
            }).get();
        } finally { worker.shutdown(); }
    }
    @Test public void scheduleConflictReportsCsvLineWithoutOverwritingStudent() throws Exception {
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                android.content.Context context = RuntimeEnvironment.getApplication();
                android.database.sqlite.SQLiteDatabase sql = DatabaseHelper.getInstance(context).getWritableDatabase();
                sql.execSQL("INSERT INTO subjects(subject_id,subject_name,time_slot) VALUES('A','A','Thứ 2 - 7:00 đến 9:00'),('B','B','Thứ 2 - 8:00 đến 10:00')");
                FaceRepository repo = FaceRepository.getInstance(context);
                repo.insertStudentWithoutFace(new StudentEntity("SV1", "Tên cũ", "", "", null, "", null));
                repo.students().enrollExisting("SV1", "A");
                StudentCsvParser.Result parsed = StudentCsvEncodingTest.read(
                        "student_id,full_name\nSV1,Tên mới\nSV2,Hợp lệ\n".getBytes(java.nio.charset.StandardCharsets.UTF_8));
                StudentImport.Result result = StudentImport.save(parsed, repo, "B", () -> true);
                assertEquals(1, result.failed);
                assertEquals(1, result.added);
                assertTrue(result.errors.toString().contains("Dòng 2"));
                assertTrue(result.errors.toString().contains("trùng"));
                assertEquals("Tên cũ", repo.students().getById("SV1").fullName);
                try (android.database.Cursor rows = sql.rawQuery("SELECT student_id FROM enrollments WHERE subject_id='B'", null)) {
                    assertEquals(1, rows.getCount()); assertTrue(rows.moveToFirst()); assertEquals("SV2", rows.getString(0));
                }
                return null;
            }).get(30, java.util.concurrent.TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); }
    }}
