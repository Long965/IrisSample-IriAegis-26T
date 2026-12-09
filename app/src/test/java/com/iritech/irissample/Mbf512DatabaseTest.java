package com.iritech.irissample;

import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.Mbf512Candidate;
import com.iritech.irissample.database.face.Mbf512EmbeddingConverter;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import org.junit.Test;

import static org.junit.Assert.*;

public class Mbf512DatabaseTest {

    private float[] createValid512Vector(float value) {
        float[] vector = new float[512];
        for (int i = 0; i < 512; i++) {
            vector[i] = value;
        }
        return vector;
    }

    @Test
    public void testMbf512EmbeddingConverterRoundTrip() {
        float[] original = createValid512Vector(0.5f);
        byte[] bytes = Mbf512EmbeddingConverter.fromMbf512(original);
        assertNotNull(bytes);
        assertEquals(2048, bytes.length);

        float[] restored = Mbf512EmbeddingConverter.toMbf512(bytes);
        assertNotNull(restored);
        assertEquals(512, restored.length);
        assertArrayEquals(original, restored, 0.0001f);
    }

    @Test
    public void testStudentEntityWith512Embedding() {
        float[] v192 = new float[192];
        for (int i = 0; i < 192; i++) v192[i] = 0.1f;

        float[] v512 = createValid512Vector(0.2f);

        StudentEntity student = new StudentEntity(
                "SV001", "Nguyen Van A", "a@test.com", "0123456789",
                "/photo/sv001.jpg", "pass123", v192, v512
        );

        assertEquals("SV001", student.studentId);
        assertNotNull(student.embedding);
        assertEquals(192, student.embedding.length);
        assertNotNull(student.embedding512);
        assertEquals(512, student.embedding512.length);
    }

    @Test
    public void testMbf512CandidateDefensiveCopy() {
        float[] v512 = createValid512Vector(0.3f);
        Mbf512Candidate candidate = new Mbf512Candidate("SV002", "Tran Van B", v512);

        assertEquals("SV002", candidate.studentId);
        assertEquals("Tran Van B", candidate.fullName);
        assertNotNull(candidate.getEmbeddingMbf512());
        assertEquals(512, candidate.getEmbeddingMbf512().length);
        assertTrue(Mbf512SimilarityCalculator.isValidEmbedding(candidate.getEmbeddingMbf512()));
    }
}
