package com.iritech.irissample;

/** Why a detected face is not good enough to compare; 0 means it is. */
final class FaceQualityHint {
    static final int MIN_FACE_PIXELS = 100;

    static int reason(int width, int height, float yaw, float roll, float maxYaw, float maxRoll) {
        if (width < MIN_FACE_PIXELS || height < MIN_FACE_PIXELS) return R.string.face_hint_closer;
        // Negated so that a NaN angle is rejected.
        if (!(Math.abs(yaw) < maxYaw)) return R.string.face_hint_look_straight;
        if (!(Math.abs(roll) < maxRoll)) return R.string.face_hint_head_level;
        return 0;
    }
}
