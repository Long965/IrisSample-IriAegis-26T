package com.iritech.irissample;

import com.iritech.irissample.database.face.FaceSimilarityCalculator;

import org.junit.Test;

import static org.junit.Assert.*;

public class FaceSimilarityCalculatorTest {

    private float[] createSampleVector(float fillValue) {
        float[] v = new float[FaceSimilarityCalculator.VECTOR_DIMENSION];
        for (int i = 0; i < v.length; i++) {
            v[i] = fillValue;
        }
        return v;
    }

    private float[] createNormalizedRandomVector(int seed) {
        float[] v = new float[FaceSimilarityCalculator.VECTOR_DIMENSION];
        double sumSq = 0.0;
        for (int i = 0; i < v.length; i++) {
            v[i] = (float) Math.sin(seed + i);
            sumSq += v[i] * v[i];
        }
        float norm = (float) Math.sqrt(sumSq);
        for (int i = 0; i < v.length; i++) {
            v[i] /= norm;
        }
        return v;
    }

    @Test
    public void testValidEmbeddingValidation() {
        float[] valid = createSampleVector(0.5f);
        assertTrue(FaceSimilarityCalculator.isValidEmbedding(valid));
    }

    @Test
    public void testInvalidEmbedding_Null() {
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(null));
        assertEquals(0.0, FaceSimilarityCalculator.calculateCosineSimilarity(null, createSampleVector(1.0f)), 0.0001);
    }

    @Test
    public void testInvalidEmbedding_WrongDimension() {
        float[] shortVec = new float[100];
        float[] longVec = new float[256];
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(shortVec));
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(longVec));
    }

    @Test
    public void testInvalidEmbedding_AllZeros() {
        float[] zeros = new float[FaceSimilarityCalculator.VECTOR_DIMENSION];
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(zeros));
        assertEquals(0.0, FaceSimilarityCalculator.calculateCosineSimilarity(zeros, createSampleVector(1.0f)), 0.0001);
    }

    @Test
    public void testInvalidEmbedding_NaN() {
        float[] nanVec = createSampleVector(1.0f);
        nanVec[10] = Float.NaN;
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(nanVec));
        assertEquals(0.0, FaceSimilarityCalculator.calculateCosineSimilarity(nanVec, createSampleVector(1.0f)), 0.0001);
    }

    @Test
    public void testInvalidEmbedding_Infinity() {
        float[] infVec = createSampleVector(1.0f);
        infVec[20] = Float.POSITIVE_INFINITY;
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(infVec));

        infVec[20] = Float.NEGATIVE_INFINITY;
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(infVec));
    }

    @Test
    public void testSimilarity_IdenticalVectors_ReturnsOne() {
        float[] v1 = createNormalizedRandomVector(42);
        float[] v2 = v1.clone();

        double similarity = FaceSimilarityCalculator.calculateCosineSimilarity(v1, v2);
        assertEquals(1.0, similarity, 0.0001);
        assertTrue(FaceSimilarityCalculator.isMatch(v1, v2));
    }

    @Test
    public void testSimilarity_OppositeVectors_ReturnsMinusOne() {
        float[] v1 = createNormalizedRandomVector(10);
        float[] v2 = new float[FaceSimilarityCalculator.VECTOR_DIMENSION];
        for (int i = 0; i < v1.length; i++) {
            v2[i] = -v1[i];
        }

        double similarity = FaceSimilarityCalculator.calculateCosineSimilarity(v1, v2);
        assertEquals(-1.0, similarity, 0.0001);
        assertFalse(FaceSimilarityCalculator.isMatch(v1, v2));
    }

    @Test
    public void testSimilarity_ThresholdBoundary() {
        float[] base = createNormalizedRandomVector(100);
        float[] target = base.clone();

        // Ngưỡng là 0.75
        assertTrue(FaceSimilarityCalculator.isMatch(base, target));

        // Tạo vector hơi lệch
        for (int i = 0; i < 50; i++) {
            target[i] = -target[i];
        }
        // Tính toán lại
        double sim = FaceSimilarityCalculator.calculateCosineSimilarity(base, target);
        if (sim >= 0.75) {
            assertTrue(FaceSimilarityCalculator.isMatch(base, target));
        } else {
            assertFalse(FaceSimilarityCalculator.isMatch(base, target));
        }
    }
}
