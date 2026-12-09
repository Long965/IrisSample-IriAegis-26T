package com.iritech.irissample.database.face;

import java.util.List;

/**
 * Pure production matching path. Supports 192D (MobileFaceNet) and 512D (ArcFace MBF).
 * Vectors of different dimensions are NEVER compared with each other.
 */
public final class FaceMatcher {
    private FaceMatcher() { }
    public static DuplicateCheckResult findBestMatch(float[] query, List<FaceEmbeddingEntity> candidates,
                                                      String userType, String excludeId) {
        final boolean is512 = query != null && query.length == Mbf512SimilarityCalculator.VECTOR_DIMENSION;
        if (is512 ? !Mbf512SimilarityCalculator.isValidEmbedding(query)
                  : !FaceSimilarityCalculator.isValidEmbedding(query)) {
            throw new IllegalArgumentException("Expected a finite, non-zero float[192] or float[512]");
        }
        FaceEmbeddingEntity best = null;
        double bestScore = -Double.MAX_VALUE;
        for (FaceEmbeddingEntity candidate : candidates) {
            if (userType != null && !userType.equals(candidate.getUserType())) continue;
            if (excludeId != null && excludeId.equals(candidate.getEntityId())
                    && userType != null && userType.equals(candidate.getUserType())) continue;
            float[] stored = FaceEmbeddingConverter.toFloatArray(candidate.getEmbeddingBlob());
            if (stored == null || stored.length != query.length) continue; // khac model -> bo qua
            double score = is512
                    ? Mbf512SimilarityCalculator.calculateCosineSimilarity(query, stored)
                    : FaceSimilarityCalculator.calculateCosineSimilarity(query, stored);
            if (score > bestScore) { best = candidate; bestScore = score; }
        }
        if (best == null) return DuplicateCheckResult.noDuplicate();
        double threshold = is512 ? Mbf512SimilarityCalculator.SIMILARITY_THRESHOLD
                                 : FaceSimilarityCalculator.SIMILARITY_THRESHOLD;
        return new DuplicateCheckResult(bestScore >= threshold,
                best.getEntityId(), best.getFullName(), bestScore);
    }
}
