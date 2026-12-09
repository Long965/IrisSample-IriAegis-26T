package com.iritech.irissample;

/** Explicit ABSENT count only; missing/unrecorded outcomes are never inferred as absence. */
final class AttendanceWarning {
    static boolean flagged(int absent, int eligible, double threshold) {
        if (eligible < 1 || absent < 0 || absent > eligible || Double.isNaN(threshold)
                || threshold < 1 || threshold > 100) return false;
        return 100d * absent / eligible >= threshold;
    }
}
