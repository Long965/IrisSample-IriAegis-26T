package com.iritech.irissample;

import android.content.Context;

import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.DuplicateCheckResult;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceEmbeddingConverter;
import com.iritech.irissample.database.face.FaceEmbeddingEntity;
import com.iritech.irissample.database.face.FaceRepository;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import static org.junit.Assert.*;

/** MOD05-FUNCT-NEW-001. Synthetic vectors exercise the rule, not biometric accuracy. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LecturerFaceDuplicateRobolectricTest {
    private Context context;
    private FaceRepository repo;
    /** Room refuses database access on the main thread. */
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    @Before public void setUp() throws Exception {
        context = RuntimeEnvironment.getApplication();
        reset();
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("super.face@example.test",
                "test-only-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super.face@example.test");
        repo = FaceRepository.getInstance(context);
        onWorker(() -> {
            FaceDatabase.getInstance(context).faceEmbeddingDao().insertOrUpdate(new FaceEmbeddingEntity(
                    "GV001", "admins", "Giang Vien A", null,
                    FaceEmbeddingConverter.fromFloatArray(vector(0)), 1L));
            return null;
        });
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

    @Test public void studentFaceMatchingALecturerIsReported() throws Exception {
        DuplicateCheckResult result = check(vector(0), "SV001");

        assertTrue(result.isDuplicate());
        assertEquals("GV001", result.getMatchedEntityId());
    }

    @Test public void lecturerWithSameIdAsStudentIsNotExcluded() throws Exception {
        assertTrue(check(vector(0), "GV001").isDuplicate());
    }

    @Test public void differentFaceIsAccepted() throws Exception {
        assertFalse(check(vector(1), "SV001").isDuplicate());
    }

    @Test public void savingStudentWithLecturerFaceIsRefused() throws Exception {
        StudentEntity student = new StudentEntity("SV001", "Sinh Vien A", "", "", null, "1234",
                null, vector(0));

        DuplicateCheckResult result = onWorker(() -> repo.saveStudent(student, null, false, false));

        assertTrue(result.isDuplicate());
        assertNull(onWorker(() -> repo.students().getById("SV001")));
    }

    @Test public void lecturerWarningReachesTheUser() throws Exception {
        String warning = check(vector(0), "SV001").getMessage();

        assertEquals("Khuôn mặt trùng với giảng viên Giang Vien A. Không thể đăng ký cho sinh viên.",
                UserErrorMessages.fromValidation(warning, "fallback"));
    }

    @Test public void lecturerFaceMatchingAStudentIsRefused() throws Exception {
        StudentEntity student = new StudentEntity("SV001", "Sinh Vien A", "", "", null, "1234",
                null, vector(2));
        student.embedding512 = vector(2);
        onWorker(() -> repo.saveStudent(student, null, false, false));

        DuplicateCheckResult result = onWorker(() -> repo.checkDuplicateFace(vector(2), "admins", "GV001"));

        assertTrue(result.isDuplicate());
        assertEquals("Khuôn mặt trùng với sinh viên Sinh Vien A. Không thể đăng ký cho giảng viên.",
                UserErrorMessages.fromValidation(result.getMessage(), "fallback"));
    }

    @Test public void lecturerFaceUnlikeAnyStudentIsAccepted() throws Exception {
        assertFalse(onWorker(() -> repo.checkDuplicateFace(vector(3), "admins", "GV001")).isDuplicate());
    }

    private DuplicateCheckResult check(float[] embedding, String excludeId) throws Exception {
        return onWorker(() -> repo.checkDuplicateFaceMbf512(embedding, excludeId));
    }

    private <T> T onWorker(Callable<T> task) throws Exception {
        return worker.submit(task).get();
    }

    private static float[] vector(int axis) {
        float[] values = new float[512];
        values[axis] = 1f;
        return values;
    }
}
