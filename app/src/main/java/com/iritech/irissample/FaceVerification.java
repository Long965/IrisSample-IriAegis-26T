package com.iritech.irissample;

import android.graphics.Bitmap;

import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.Face512EmbeddingExtractor;

/** Face matching helpers. 192D remains available only for legacy/admin flows. */
final class FaceVerification {
    private FaceVerification() {}

    static boolean matches(FaceMatchHelper model, float[] reference, Bitmap croppedFace) {
        return FaceSimilarityCalculator.isMatch(reference, model.getFaceEmbedding(croppedFace));
    }

    /** Student Local Mode attendance: 512D (MBF or R50 depending on active config). */
    static boolean matchesMbf512(Face512EmbeddingExtractor model, float[] reference,
                                 Bitmap alignedFace) throws ai.onnxruntime.OrtException {
        return Mbf512SimilarityCalculator.isMatch(
                reference, model.getFaceEmbedding(alignedFace));
    }

    static boolean matches512(Face512EmbeddingExtractor model, float[] reference,
                              Bitmap alignedFace, double threshold) throws ai.onnxruntime.OrtException {
        return Mbf512SimilarityCalculator.isMatch(
                reference, model.getFaceEmbedding(alignedFace), threshold);
    }
}
