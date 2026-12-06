package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class FaceEmbeddingValidatorTest {

    @Test
    public void testNullEmbedding() {
        assertFalse(FaceEmbeddingValidator.isValid(null));
    }

    @Test
    public void testInvalidLength() {
        assertFalse(FaceEmbeddingValidator.isValid(new float[100]));
    }

    @Test
    public void testValid192D() {
        float[] v192 = new float[192];
        v192[0] = 1.0f;
        assertTrue(FaceEmbeddingValidator.isValid(v192));
    }

    @Test
    public void testValid512D() {
        float[] v512 = new float[512];
        v512[0] = 1.0f;
        assertTrue(FaceEmbeddingValidator.isValid(v512));
    }
}
