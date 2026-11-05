package com.iritech.irissample;

import com.iritech.irissample.database.face.DuplicateCheckResult;
import com.iritech.irissample.database.face.FaceEmbeddingConverter;
import com.iritech.irissample.database.face.FaceEmbeddingEntity;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.ReentrantLock;

import static org.junit.Assert.*;

/**
 * Unit Test mô phỏng kiểm thử toàn bộ luồng logic của checkDuplicateFace:
 * - Đăng ký khuôn mặt mới
 * - Phát hiện trùng khuôn mặt
 * - Hai tài khoản có khuôn mặt khác nhau
 * - Bỏ qua khi chỉnh sửa chính mình (excludeSelf)
 * - Embedding lỗi (null, NaN, sai chiều)
 * - Database rỗng
 * - Database quy mô lớn (nhiều bản ghi)
 * - Đồng thời (Concurrency thread-safe)
 * - Đo lường thời gian thực thi
 */
public class FaceDuplicateDetectionTest {

    private List<FaceEmbeddingEntity> mockDatabase;
    private ReentrantLock lock;

    @Before
    public void setUp() {
        mockDatabase = Collections.synchronizedList(new ArrayList<>());
        lock = new ReentrantLock();
    }

    private float[] generateVector(int seed) {
        java.util.Random rnd = new java.util.Random(seed);
        float[] v = new float[192];
        double sum = 0;
        for (int i = 0; i < 192; i++) {
            v[i] = (float) rnd.nextGaussian();
            sum += v[i] * v[i];
        }
        float norm = (float) Math.sqrt(sum);
        for (int i = 0; i < 192; i++) {
            v[i] /= norm;
        }
        return v;
    }

    private DuplicateCheckResult registerFaceIfNoDuplicate(String id, String userType, String name, float[] emb) {
        lock.lock();
        try {
            DuplicateCheckResult check = simulateCheckDuplicate(emb, userType, id);
            if (check.isDuplicate()) {
                return check;
            }
            saveToMockDb(id, userType, name, emb);
            return DuplicateCheckResult.noDuplicate();
        } finally {
            lock.unlock();
        }
    }

    private DuplicateCheckResult simulateCheckDuplicate(float[] newEmb, String userType, String excludeId) {
        if (!FaceSimilarityCalculator.isValidEmbedding(newEmb)) {
            return DuplicateCheckResult.noDuplicate();
        }

        lock.lock();
        try {
            for (FaceEmbeddingEntity entity : mockDatabase) {
                if (excludeId != null && excludeId.equals(entity.getEntityId())) {
                    continue;
                }
                if (userType != null && !userType.equals(entity.getUserType())) {
                    continue;
                }

                float[] candidateEmb = FaceEmbeddingConverter.toFloatArray(entity.getEmbeddingBlob());
                if (candidateEmb == null) continue;

                double similarity = FaceSimilarityCalculator.calculateCosineSimilarity(candidateEmb, newEmb);
                if (similarity >= FaceSimilarityCalculator.SIMILARITY_THRESHOLD) {
                    return DuplicateCheckResult.duplicate(entity.getEntityId(), entity.getFullName(), similarity);
                }
            }
            return DuplicateCheckResult.noDuplicate();
        } finally {
            lock.unlock();
        }
    }

    private void saveToMockDb(String id, String userType, String name, float[] emb) {
        lock.lock();
        try {
            byte[] blob = FaceEmbeddingConverter.fromFloatArray(emb);
            mockDatabase.add(new FaceEmbeddingEntity(id, userType, name, "path/" + id + ".jpg", blob, System.currentTimeMillis()));
        } finally {
            lock.unlock();
        }
    }

    @Test
    public void testDatabaseEmpty_ReturnsNoDuplicate() {
        float[] newEmb = generateVector(1);
        DuplicateCheckResult result = simulateCheckDuplicate(newEmb, "students", null);
        assertFalse(result.isDuplicate());
    }

    @Test
    public void testRegisterNewFace_Success() {
        float[] emb1 = generateVector(10);
        DuplicateCheckResult result1 = simulateCheckDuplicate(emb1, "students", null);
        assertFalse(result1.isDuplicate());

        saveToMockDb("SV001", "students", "Nguyen Van A", emb1);
        assertEquals(1, mockDatabase.size());
    }

    @Test
    public void testDetectDuplicateFace_ExactMatch() {
        float[] emb1 = generateVector(10);
        saveToMockDb("SV001", "students", "Nguyen Van A", emb1);

        float[] embDuplicate = emb1.clone();
        DuplicateCheckResult result = simulateCheckDuplicate(embDuplicate, "students", null);

        assertTrue("Phải phát hiện khuôn mặt trùng!", result.isDuplicate());
        assertEquals("SV001", result.getMatchedEntityId());
        assertEquals("Nguyen Van A", result.getMatchedName());
        assertTrue(result.getSimilarity() >= 0.9999);
    }

    @Test
    public void testDifferentFaces_NoDuplicate() {
        float[] emb1 = generateVector(10);
        float[] emb2 = generateVector(99);

        saveToMockDb("SV001", "students", "Nguyen Van A", emb1);

        DuplicateCheckResult result = simulateCheckDuplicate(emb2, "students", null);
        assertFalse("Hai khuôn mặt khác nhau không được báo trùng", result.isDuplicate());
    }

    @Test
    public void testEditAccount_ExcludeSelf_DoesNotReportDuplicate() {
        float[] myFace = generateVector(50);
        saveToMockDb("SV001", "students", "Nguyen Van A", myFace);

        // Sinh viên SV001 chụp lại ảnh (hoặc giữ nguyên khuôn mặt)
        DuplicateCheckResult result = simulateCheckDuplicate(myFace, "students", "SV001");
        assertFalse("Không được báo trùng với chính tài khoản đang sửa", result.isDuplicate());

        // Nhưng nếu người khác (SV002) dùng khuôn mặt này -> phải báo trùng với SV001!
        DuplicateCheckResult otherResult = simulateCheckDuplicate(myFace, "students", "SV002");
        assertTrue("Người khác dùng cùng khuôn mặt phải bị báo trùng", otherResult.isDuplicate());
        assertEquals("SV001", otherResult.getMatchedEntityId());
    }

    @Test
    public void testInvalidEmbedding_GracefulHandling() {
        saveToMockDb("SV001", "students", "Nguyen Van A", generateVector(10));

        // Vector null
        assertFalse(simulateCheckDuplicate(null, "students", null).isDuplicate());

        // Vector kích thước sai
        assertFalse(simulateCheckDuplicate(new float[50], "students", null).isDuplicate());

        // Vector chứa NaN
        float[] nanVec = generateVector(10);
        nanVec[5] = Float.NaN;
        assertFalse(simulateCheckDuplicate(nanVec, "students", null).isDuplicate());
    }

    @Test
    public void testLargeDatabase_FindsDuplicateQuickly() {
        // Tạo 500 bản ghi khuôn mặt khác nhau
        for (int i = 0; i < 500; i++) {
            saveToMockDb("SV" + i, "students", "Student " + i, generateVector(i * 10 + 1));
        }

        float[] targetFace = generateVector(250 * 10 + 1); // Trùng với SV250

        long startTime = System.nanoTime();
        DuplicateCheckResult result = simulateCheckDuplicate(targetFace, "students", null);
        long elapsedMs = (System.nanoTime() - startTime) / 1_000_000;

        assertTrue(result.isDuplicate());
        assertEquals("SV250", result.getMatchedEntityId());
        assertTrue("Quét 500 vector trong RAM phải dưới 50ms", elapsedMs < 50);
        System.out.println("Thời gian quét 500 vector trong RAM: " + elapsedMs + " ms");
    }

    @Test
    public void testConcurrentRegistration_ThreadSafe() throws InterruptedException {
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);
        AtomicInteger duplicateCount = new AtomicInteger(0);

        float[] sharedFace = generateVector(888);

        for (int i = 0; i < threadCount; i++) {
            final String studentId = "STUDENT_" + i;
            executor.execute(() -> {
                try {
                    DuplicateCheckResult check = registerFaceIfNoDuplicate(studentId, "students", "Student " + studentId, sharedFace);
                    if (check.isDuplicate()) {
                        duplicateCount.incrementAndGet();
                    }
                } finally {
                    latch.countDown();
                }
            });
        }

        latch.await();
        executor.shutdown();

        // Chỉ có đúng 1 thread được đăng ký thành công bản ghi đầu tiên, 9 thread còn lại phải phát hiện trùng!
        assertEquals("Chỉ đúng 1 bản ghi được lưu", 1, mockDatabase.size());
        assertEquals("9 thread còn lại phải báo trùng", 9, duplicateCount.get());
    }
}
