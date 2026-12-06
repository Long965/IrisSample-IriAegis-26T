package com.iritech.irissample.database.face;

import java.util.List;

/** Pure MBF matching; performs no database access or fallback to the legacy model. */
public final class Mbf512FaceMatcher {
    private Mbf512FaceMatcher() { }

    /** Below-threshold results may contain a best candidate; check isDuplicate() for success. */
    public static DuplicateCheckResult findBestMatch(float[] query,
            List<Mbf512Candidate> candidates, String excludeId) {
        if (!Mbf512SimilarityCalculator.isValidEmbedding(query))
            throw new IllegalArgumentException("Expected a finite, non-zero float[512]");
        if (candidates == null)
            throw new IllegalArgumentException("Student candidates must not be null");
        Mbf512Candidate best = null;
        double bestScore = -Double.MAX_VALUE;
        for (Mbf512Candidate candidate : candidates) {
            if (candidate == null) continue;
            if (excludeId != null && excludeId.equals(candidate.studentId)) continue;
            float[] stored = candidate.getEmbeddingMbf512();
            if (!Mbf512SimilarityCalculator.isValidEmbedding(stored)) continue;
            double score = Mbf512SimilarityCalculator.calculateCosineSimilarity(query, stored);
            if (score > bestScore) { best = candidate; bestScore = score; }
        }
        if (best == null) return DuplicateCheckResult.noDuplicate();
        return new DuplicateCheckResult(bestScore >= Mbf512SimilarityCalculator.SIMILARITY_THRESHOLD,
                best.studentId, best.fullName, bestScore);
    }
}
