package com.iritech.irissample;

import com.iritech.irissample.database.face.*;
import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.Collections;
import static org.junit.Assert.*;

/** Synthetic vectors exercise math and contracts, not biometric accuracy. */
public class Mbf512RecognitionTest {
    private static float[] vector(float x, float y) {
        float[] result = new float[512];
        result[0] = x; result[1] = y;
        return result;
    }

    private static Mbf512Candidate candidate(String id, float[] embedding) {
        return new Mbf512Candidate(id, "Student " + id, embedding);
    }

    private static byte[] rawBytes(float[] embedding) {
        ByteBuffer buffer = ByteBuffer.allocate(embedding.length * 4).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : embedding) buffer.putFloat(value);
        return buffer.array();
    }

    @Test public void converterPreservesEveryFloatBit() {
        float[] values = vector(1.0f, -2.5f);
        values[2] = -0.0f;
        values[3] = Float.MAX_VALUE;
        values[4] = Float.MIN_VALUE;
        byte[] bytes = Mbf512EmbeddingConverter.fromMbf512(values);
        assertEquals(2048, bytes.length);
        float[] decoded = Mbf512EmbeddingConverter.toMbf512(bytes);
        for (int i = 0; i < values.length; i++)
            assertEquals(Float.floatToRawIntBits(values[i]), Float.floatToRawIntBits(decoded[i]));
    }

    @Test public void littleEndianHasIndependentExpectedBytes() {
        byte[] expected = new byte[2048];
        expected[2] = (byte) 0x80; expected[3] = 0x3f; // 1.0f
        expected[6] = 0x20; expected[7] = (byte) 0xc0; // -2.5f
        assertArrayEquals(expected, Mbf512EmbeddingConverter.fromMbf512(vector(1, -2.5f)));
        assertArrayEquals(vector(1, -2.5f), Mbf512EmbeddingConverter.toMbf512(expected), 0.0f);
    }

    @Test public void invalidVectorsAreRejectedConsistently() {
        float[][] invalid = {null, new float[192], new float[511], new float[513],
                new float[512], vector(Float.NaN, 1), vector(Float.POSITIVE_INFINITY, 1),
                vector(Float.NEGATIVE_INFINITY, 1)};
        for (float[] value : invalid) {
            assertFalse(Mbf512SimilarityCalculator.isValidEmbedding(value));
            assertNull(Mbf512EmbeddingConverter.fromMbf512(value));
            if (value != null) assertNull(Mbf512EmbeddingConverter.toMbf512(rawBytes(value)));
            assertEquals(0.0, Mbf512SimilarityCalculator.calculateCosineSimilarity(value, vector(1, 0)), 0);
            assertFalse(Mbf512SimilarityCalculator.isMatch(value, vector(1, 0)));
        }
    }

    @Test public void malformedBytesAreRejected() {
        assertNull(Mbf512EmbeddingConverter.toMbf512(null));
        for (int length : new int[]{0, 768, 2047, 2049})
            assertNull(Mbf512EmbeddingConverter.toMbf512(new byte[length]));
    }

    @Test public void smallNormBoundaryAndExtremesRemainValid() {
        for (float x : new float[]{Float.MIN_VALUE, 1e-20f, Math.nextDown(1e-6f),
                1e-6f, Math.nextUp(1e-6f), Float.MAX_VALUE}) {
            float[] value = vector(x, 0);
            assertTrue(Mbf512SimilarityCalculator.isValidEmbedding(value));
            assertArrayEquals(value, Mbf512EmbeddingConverter.toMbf512(
                    Mbf512EmbeddingConverter.fromMbf512(value)), 0.0f);
            assertEquals(1.0, Mbf512SimilarityCalculator.calculateCosineSimilarity(value, value), 1e-12);
        }
        // Exact squared norm 1e-12 is not generally representable by float inputs;
        // adjacent float values bracket it. All are valid under the non-zero rule.
        assertTrue((double) Math.nextDown(1e-6f) * Math.nextDown(1e-6f) < 1e-12);
        assertTrue((double) Math.nextUp(1e-6f) * Math.nextUp(1e-6f) > 1e-12);
    }

    @Test public void cosineDirectionsAndScales() {
        float[] a = vector(1, 0);
        assertEquals(1, Mbf512SimilarityCalculator.calculateCosineSimilarity(a, vector(4, 0)), 1e-12);
        assertEquals(0, Mbf512SimilarityCalculator.calculateCosineSimilarity(a, vector(0, 1)), 1e-12);
        assertEquals(-1, Mbf512SimilarityCalculator.calculateCosineSimilarity(a, vector(-1, 0)), 1e-12);
        assertEquals(1, Mbf512SimilarityCalculator.calculateCosineSimilarity(
                vector(Float.MIN_VALUE, 0), vector(Float.MAX_VALUE, 0)), 1e-12);
    }

    @Test public void cosineStaysFiniteAndBounded() {
        float[] large = new float[512], small = new float[512];
        Arrays.fill(large, Float.MAX_VALUE); Arrays.fill(small, Float.MIN_VALUE);
        for (float[] a : new float[][]{large, small, vector(-1, 2)}) {
            for (float[] b : new float[][]{large, small, vector(1, -2)}) {
                double score = Mbf512SimilarityCalculator.calculateCosineSimilarity(a, b);
                assertFalse(Double.isNaN(score)); assertFalse(Double.isInfinite(score));
                assertTrue(score >= -1 && score <= 1);
            }
        }
    }

    @Test public void thresholdUsesActualScoreWithoutToleranceForDecision() {
        assertEquals(0.40, Mbf512SimilarityCalculator.SIMILARITY_THRESHOLD, 0);
        float[] query = vector(1, 0);
        for (double target : new double[]{0.399, 0.4, 0.401}) {
            float[] reference = vector((float) target, (float) Math.sqrt(1 - target * target));
            double score = Mbf512SimilarityCalculator.calculateCosineSimilarity(query, reference);
            assertEquals(target, score, 1e-7);
            assertEquals(score >= 0.40, Mbf512SimilarityCalculator.isMatch(query, reference));
            DuplicateCheckResult result = Mbf512FaceMatcher.findBestMatch(query,
                    Collections.singletonList(candidate("a", reference)), null);
            assertEquals(score >= 0.40, result.isDuplicate());
        }
    }

    @Test public void matcherSelectsHighestAndPreservesMetadata() {
        DuplicateCheckResult result = Mbf512FaceMatcher.findBestMatch(vector(1, 0), Arrays.asList(
                candidate("low", vector(1, 1)), candidate("best", vector(2, 0))), null);
        assertTrue(result.isDuplicate()); assertEquals("best", result.getMatchedEntityId());
        assertEquals("Student best", result.getMatchedName());
        assertEquals(1, result.getSimilarity(), 1e-12);
    }

    @Test public void matcherRetainsBelowThresholdBestWithoutSuccess() {
        DuplicateCheckResult result = Mbf512FaceMatcher.findBestMatch(vector(1, 0), Arrays.asList(
                candidate("negative", vector(-1, 0)), candidate("orthogonal", vector(0, 1))), null);
        assertFalse(result.isDuplicate()); assertEquals("orthogonal", result.getMatchedEntityId());
        assertEquals(0, result.getSimilarity(), 0);
    }

    @Test public void matcherSkipsInvalidCandidatesAndLegacyVectors() {
        float[] legacy = new float[192]; legacy[0] = 1;
        DuplicateCheckResult result = Mbf512FaceMatcher.findBestMatch(vector(1, 0), Arrays.asList(
                null, candidate("missing", null), candidate("legacy", legacy),
                candidate("wrong", new float[511]), candidate("zero", new float[512]),
                candidate("nan", vector(Float.NaN, 0)),
                candidate("infinity", vector(Float.POSITIVE_INFINITY, 0)),
                candidate("valid", vector(1, 0))), null);
        assertEquals("valid", result.getMatchedEntityId()); assertTrue(result.isDuplicate());
    }

    @Test public void matcherEmptyOrAllInvalidHasNoIdentity() {
        for (java.util.List<Mbf512Candidate> list : Arrays.asList(
                Collections.<Mbf512Candidate>emptyList(), Arrays.asList(null, candidate("a", null)))) {
            DuplicateCheckResult result = Mbf512FaceMatcher.findBestMatch(vector(1, 0), list, null);
            assertFalse(result.isDuplicate()); assertNull(result.getMatchedEntityId());
            assertNull(result.getMatchedName()); assertEquals(0, result.getSimilarity(), 0);
        }
    }

    @Test public void matcherExclusionAndTieAreDeterministic() {
        java.util.List<Mbf512Candidate> list = Arrays.asList(candidate("a", vector(1, 0)),
                candidate("b", vector(1, 0)));
        assertEquals("a", Mbf512FaceMatcher.findBestMatch(vector(1, 0), list, null).getMatchedEntityId());
        assertEquals("b", Mbf512FaceMatcher.findBestMatch(vector(1, 0), list, "a").getMatchedEntityId());
        assertFalse(Mbf512FaceMatcher.findBestMatch(vector(1, 0),
                Collections.singletonList(list.get(0)), "a").isDuplicate());
    }

    @Test public void matcherRejectsInvalidQueryAndNullList() {
        for (float[] query : new float[][]{null, new float[192], new float[512],
                vector(Float.NaN, 0), vector(Float.NEGATIVE_INFINITY, 0)}) {
            assertThrows(IllegalArgumentException.class, () -> Mbf512FaceMatcher.findBestMatch(
                    query, Collections.emptyList(), null));
        }
        assertThrows(IllegalArgumentException.class, () -> Mbf512FaceMatcher.findBestMatch(
                vector(1, 0), null, null));
    }

    @Test public void candidateDefensivelyCopiesEmbedding() {
        float[] input = vector(1, 0);
        Mbf512Candidate value = candidate("a", input);
        input[0] = 0;
        float[] copy = value.getEmbeddingMbf512(); copy[0] = 0;
        assertTrue(Mbf512FaceMatcher.findBestMatch(vector(1, 0),
                Collections.singletonList(value), null).isDuplicate());
    }

    @Test public void legacy192ContractRemainsIndependent() {
        float[] legacy = new float[192]; legacy[0] = 1;
        assertEquals(0.75, FaceSimilarityCalculator.SIMILARITY_THRESHOLD, 0);
        byte[] bytes = FaceEmbeddingConverter.fromFloatArray(legacy);
        assertEquals(768, bytes.length);
        assertArrayEquals(legacy, FaceEmbeddingConverter.toFloatArray(bytes), 0.0f);
        assertTrue(FaceSimilarityCalculator.isMatch(legacy, legacy));
        assertFalse(FaceSimilarityCalculator.isValidEmbedding(vector(1, 0)));
        assertFalse(Mbf512SimilarityCalculator.isValidEmbedding(legacy));
        FaceEmbeddingEntity entity = new FaceEmbeddingEntity("old", "students", "Old student", null, bytes, 0);
        assertTrue(FaceMatcher.findBestMatch(legacy, Collections.singletonList(entity), "students", null).isDuplicate());
    }
}
