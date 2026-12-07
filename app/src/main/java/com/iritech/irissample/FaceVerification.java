package com.iritech.irissample;

import android.graphics.Bitmap;

import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.Mbf512EmbeddingHelper;

/** Face matching helpers. 192D remains available only for legacy/admin flows. */
final class FaceVerification {
    private FaceVerification() {}

    static boolean matches(FaceMatchHelper model, float[] reference, Bitmap croppedFace) {
        return FaceSimilarityCalculator.isMatch(reference, model.getFaceEmbedding(croppedFace));
    }

    /** Student Local Mode attendance: MBF 512D only. */
    static boolean matchesMbf512(Mbf512EmbeddingHelper model, float[] reference,
                                 Bitmap alignedFace) throws ai.onnxruntime.OrtException {
        return Mbf512SimilarityCalculator.isMatch(
                reference, model.getFaceEmbedding(alignedFace));
    }
}
