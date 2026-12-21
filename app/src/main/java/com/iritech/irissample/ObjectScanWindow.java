package com.iritech.irissample;

/** One outstanding preview per camera. Ignore late results after a restart. */
final class ObjectScanWindow {
    static final long OBJECT_DETECT_INTERVAL_MS = 400L;
    private long generation, nextStart, validUntil;
    private boolean busy, blocked;

    synchronized long begin(long now) {
        if (busy || blocked || now < nextStart) return -1;
        nextStart = now + OBJECT_DETECT_INTERVAL_MS;
        busy = true;
        return generation;
    }

    synchronized boolean finish(long ticket, boolean clear, long now) {
        if (!busy) return false;
        busy = false;
        if (ticket != generation) return false;
        blocked = !clear;
        validUntil = now + OBJECT_DETECT_INTERVAL_MS;
        return true;
    }

    synchronized boolean canMatch(long now) {
        return !busy && !blocked && now < validUntil;
    }

    synchronized void reset() {
        generation++;
        validUntil = 0;
        blocked = false;
        // A running task still owns the worker until its completion arrives.
    }
}
