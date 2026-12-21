package com.iritech.irissample;

import java.nio.ByteBuffer;

final class ObjectScores {
    static final int ANCHORS = 19206, CLASSES = 90;
    // Match Task 1.3. Skipping the smallest feature level is only a heuristic.
    private static final int FIRST = 14400;
    private static final int[] IDS = {71, 72, 76, 83};
    private static final String[] LABELS = {"TV", "laptop", "điện thoại", "sách"};

    // Output 0 of the supplied model already includes LOGISTIC and DEQUANTIZE.
    static String find(ByteBuffer scores) {
        float best = 0.45f;
        String label = null;
        for (int a = FIRST; a < ANCHORS; a++) {
            for (int k = 0; k < IDS.length; k++) {
                float value = scores.getFloat((a * CLASSES + IDS[k]) * 4);
                if (!(value >= 0 && value <= 1)) throw new IllegalStateException("Invalid score");
                if (value >= best) {
                    best = value;
                    label = LABELS[k];
                }
            }
        }
        return label;
    }
}
