package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class FaceQualityHintTest {
    @Test public void sizeAndAngleLimitsMatchTheRecognitionGate() {
        assertEquals(0, FaceQualityHint.reason(100, 100, 17.9f, -17.9f, 18, 18));
        assertEquals(R.string.face_hint_closer, FaceQualityHint.reason(99, 100, 0, 0, 18, 18));
        assertEquals(R.string.face_hint_closer, FaceQualityHint.reason(100, 99, 40, 0, 18, 18));
        assertEquals(R.string.face_hint_look_straight, FaceQualityHint.reason(100, 100, -18, 0, 18, 18));
        assertEquals(R.string.face_hint_look_straight, FaceQualityHint.reason(100, 100, Float.NaN, 0, 18, 18));
        assertEquals(R.string.face_hint_head_level, FaceQualityHint.reason(100, 100, 0, 18, 18, 18));
    }
}
