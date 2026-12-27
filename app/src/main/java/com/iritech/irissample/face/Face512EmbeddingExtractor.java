package com.iritech.irissample.face;

import android.graphics.Bitmap;

import ai.onnxruntime.OrtException;

/**
 * Common contract for 512D ONNX face embedding extractors (MBF 512D and R50 512D).
 */
public interface Face512EmbeddingExtractor extends AutoCloseable {
    float[] getFaceEmbedding(Bitmap alignedFace) throws OrtException;

    int getEmbeddingDimension();

    String getModelKey();
}
