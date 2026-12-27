package com.iritech.irissample.database.face;

/** Cosine matching for arcface_mbf_512 only; dimension alone does not identify a model. */
public final class Mbf512SimilarityCalculator {
    public static final int VECTOR_DIMENSION = 512;
    /** Experimental Local threshold, not a calibrated Server threshold. */
    public static final double SIMILARITY_THRESHOLD = 0.40;

    private Mbf512SimilarityCalculator() { }

    public static boolean isValidEmbedding(float[] embedding) {
        if (embedding == null || embedding.length != VECTOR_DIMENSION) return false;
        double normSquared = 0.0;
        for (float value : embedding) {
            if (Float.isNaN(value) || Float.isInfinite(value)) return false;
            normSquared += (double) value * value;
        }
        // Every finite non-zero float vector is representable safely in double arithmetic.
        return normSquared > 0.0 && !Double.isInfinite(normSquared);
    }

    public static double calculateCosineSimilarity(float[] a, float[] b) {
        if (!isValidEmbedding(a) || !isValidEmbedding(b)) return 0.0;
        double dot = 0.0, normA = 0.0, normB = 0.0;
        for (int i = 0; i < VECTOR_DIMENSION; i++) {
            dot += (double) a[i] * b[i];
            normA += (double) a[i] * a[i];
            normB += (double) b[i] * b[i];
        }
        double denominator = Math.sqrt(normA) * Math.sqrt(normB);
        if (denominator <= 0.0 || Double.isNaN(denominator)
                || Double.isInfinite(denominator)) return 0.0;
        double score = dot / denominator;
        if (Double.isNaN(score) || Double.isInfinite(score)) return 0.0;
        return Math.max(-1.0, Math.min(1.0, score));
    }

    public static boolean isMatch(float[] a, float[] b) {
        return isMatch(a, b, SIMILARITY_THRESHOLD);
    }

    public static boolean isMatch(float[] a, float[] b, double threshold) {
        return isValidEmbedding(a) && isValidEmbedding(b)
                && calculateCosineSimilarity(a, b) >= threshold;
    }
}
