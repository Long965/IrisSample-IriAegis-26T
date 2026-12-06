package com.iritech.irissample;

/** Invalidates asynchronous recognition work whenever its liveness session ends. */
final class FaceCaptureLivenessGate {
    private long session;
    private boolean active;
    private boolean completed;

    synchronized void resume() {
        active = true;
        invalidate();
    }

    synchronized void pause() {
        active = false;
        invalidate();
    }

    synchronized void invalidate() {
        session++;
        completed = false;
    }

    synchronized void complete() {
        if (active) completed = true;
    }

    synchronized long session() { return session; }

    synchronized boolean isCurrent(long expected) {
        return active && session == expected;
    }

    synchronized boolean allows(long expected) {
        return isCurrent(expected) && completed;
    }
}
