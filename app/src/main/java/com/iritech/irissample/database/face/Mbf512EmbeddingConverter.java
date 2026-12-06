package com.iritech.irissample.database.face;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Explicit MBF serialization; deliberately not registered as a global Room converter. */
public final class Mbf512EmbeddingConverter {
    public static final int EXPECTED_BYTE_SIZE = 512 * 4;

    private Mbf512EmbeddingConverter() { }

    public static byte[] fromMbf512(float[] embedding) {
        if (!Mbf512SimilarityCalculator.isValidEmbedding(embedding)) return null;
        ByteBuffer buffer = ByteBuffer.allocate(EXPECTED_BYTE_SIZE).order(ByteOrder.LITTLE_ENDIAN);
        for (float value : embedding) buffer.putFloat(value);
        return buffer.array();
    }

    public static float[] toMbf512(byte[] bytes) {
        if (bytes == null || bytes.length != EXPECTED_BYTE_SIZE) return null;
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] embedding = new float[Mbf512SimilarityCalculator.VECTOR_DIMENSION];
        for (int i = 0; i < embedding.length; i++) embedding[i] = buffer.getFloat();
        return Mbf512SimilarityCalculator.isValidEmbedding(embedding) ? embedding : null;
    }
}
