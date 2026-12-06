package com.iritech.irissample.database.face;

/**
 * Storage-independent student candidate. The caller must supply arcface_mbf_512 output,
 * never another model's 512D vector. TV3 owns the future database adapter.
 */
public final class Mbf512Candidate {
    public final String studentId;
    public final String fullName;
    private final float[] embeddingMbf512;

    public Mbf512Candidate(String studentId, String fullName, float[] embeddingMbf512) {
        this.studentId = studentId;
        this.fullName = fullName;
        this.embeddingMbf512 = embeddingMbf512 == null ? null : embeddingMbf512.clone();
    }

    public float[] getEmbeddingMbf512() {
        return embeddingMbf512 == null ? null : embeddingMbf512.clone();
    }
}
