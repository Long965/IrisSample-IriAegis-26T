package com.iritech.irissample;

import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;

/**
 * Utility to validate face embeddings of either 192D (MobileFaceNet) or 512D (ArcFace MBF).
 */
public final class FaceEmbeddingValidator {
    private FaceEmbeddingValidator() {}

    public static boolean isValid(float[] embedding) {
        if (embedding == null) return false;
        if (embedding.length == 192) {
            return FaceSimilarityCalculator.isValidEmbedding(embedding);
        } else if (embedding.length == 512) {
            return Mbf512SimilarityCalculator.isValidEmbedding(embedding);
        }
        return false;
    }
}
