package com.iritech.irissample.flash;

import java.util.ArrayList;
import java.util.List;

/** One-shot Flash capture state. The caller supplies monotonic time and owns display/camera cleanup. */
public final class FlashSession {
    public static final long MIN_DISPLAY_MS = 250;
    public static final long MAX_STEP_MS = 8000;
    public static final long MAX_SESSION_MS = 20000;
    public enum State { CAPTURING, COMPLETED, FAILED, CANCELLED }
    public enum Capture { IGNORED, ACCEPTED, FINISHED, FAILED }

    private final List<FlashPalette.Color> colors;
    private final long startedAtMs;
    private long displayedAtMs = -1;
    private long stepStartedAtMs;
    private int index = -1; // -1 = neutral baseline, then exact server/local color order
    private State state = State.CAPTURING;
    private FlashFrame baseline;
    private final List<FlashFrame> frames = new ArrayList<>();
    private FlashEvaluator.Result result;

    public FlashSession(List<FlashPalette.Color> colors, long nowMs) {
        if (nowMs < 0) throw new IllegalArgumentException("Invalid clock");
        this.colors = FlashPalette.validate(colors);
        startedAtMs = nowMs; stepStartedAtMs = nowMs;
    }

    public List<FlashPalette.Color> colors() { return colors; }
    public int index() { return index; }
    public State state() { return state; }

    /** Call after the overlay has had a render opportunity, once per step. */
    public void displayed(int expectedIndex, long nowMs) {
        if (state != State.CAPTURING || expectedIndex != index || displayedAtMs >= 0 || timeout(nowMs)) return;
        displayedAtMs = nowMs;
    }

    public boolean ready(long nowMs) {
        return !timeout(nowMs) && state == State.CAPTURING && displayedAtMs >= 0
                && nowMs >= displayedAtMs + MIN_DISPLAY_MS;
    }

    public boolean timeout(long nowMs) {
        if (state != State.CAPTURING) return false;
        if (nowMs < startedAtMs || nowMs - startedAtMs >= MAX_SESSION_MS
                || nowMs - stepStartedAtMs >= MAX_STEP_MS) {
            fail("Hết thời gian kiểm tra Flash");
            return true;
        }
        return false;
    }

    public Capture capture(int expectedIndex, FlashFrame frame, long nowMs) {
        if (timeout(nowMs)) return Capture.FAILED;
        if (state != State.CAPTURING || expectedIndex != index || !ready(nowMs)) return Capture.IGNORED;
        if (frame == null) { fail("Không tìm thấy một khuôn mặt hợp lệ"); return Capture.FAILED; }
        if (frame.capturedAtMs < displayedAtMs + MIN_DISPLAY_MS || frame.capturedAtMs > nowMs) {
            return Capture.IGNORED;
        }
        String invalid = baseline == null ? (FlashEvaluator.straight(frame) ? null : "Vui lòng giữ thẳng mặt")
                : FlashEvaluator.invalidFrame(baseline, frames.isEmpty() ? baseline : frames.get(frames.size() - 1), frame);
        if (invalid != null) { fail(invalid); return Capture.FAILED; }
        if (index == -1) baseline = frame;
        else frames.add(frame);
        index++;
        if (index == colors.size()) {
            result = FlashEvaluator.evaluate(colors, baseline, frames);
            state = State.COMPLETED;
            clearFrames();
            return Capture.FINISHED;
        }
        displayedAtMs = -1;
        stepStartedAtMs = nowMs;
        return Capture.ACCEPTED;
    }

    public void fail(String reason) {
        if (state != State.CAPTURING) return;
        result = FlashEvaluator.fail(reason);
        state = State.FAILED;
        clearFrames();
    }

    public void cancel() {
        state = State.CANCELLED;
        result = null;
        clearFrames();
    }

    /** Consumed exactly once, including after timeout. Cancellation revokes an undelivered result. */
    public FlashEvaluator.Result takeResult() {
        FlashEvaluator.Result value = result;
        result = null;
        return value;
    }

    private void clearFrames() { baseline = null; frames.clear(); }
}
