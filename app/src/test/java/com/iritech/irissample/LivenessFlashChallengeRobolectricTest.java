package com.iritech.irissample;

import android.os.Looper;
import java.lang.reflect.Method;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Isolates flash callback/state contracts; does not certify camera or physical Liveness. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LivenessFlashChallengeRobolectricTest {
    private LivenessLogic logic;
    private int completed, failed, requested;
    private String failure;
    @Before public void setup() {
        logic = new LivenessLogic(new LivenessLogic.OnLivenessStateChangeListener() {
            public void onStateChanged(LivenessLogic.State state, String message) { }
            public void onRequestFlashChallenge() { requested++; }
            public void onLivenessCompleted() { completed++; }
            public void onLivenessFailed(String reason) { failed++; failure = reason; }
        });
        logic.start();
    }
    @After public void cleanup() { logic.reset(); logic.setListener(null); }
    private void requestFlash() throws Exception {
        // Exercise the existing transition into this component in isolation. The
        // upstream blink/parallax checks and hardware flash remain device tests.
        Method method = LivenessLogic.class.getDeclaredMethod("triggerFlashChallenge");
        method.setAccessible(true); method.invoke(logic);
        assertEquals(LivenessLogic.State.FLASH_CHALLENGE, logic.getCurrentState());
        assertEquals(1, requested);
    }
    @Test public void resultBeforeFlashCannotCompleteLiveness() {
        logic.onFlashChallengeResult(true, 10);
        assertEquals(LivenessLogic.State.WAITING_FOR_FACE, logic.getCurrentState()); assertEquals(0, completed);
    }
    @Test public void flashPassCompletesOnceAndCancelsTimeout() throws Exception {
        requestFlash(); logic.onFlashChallengeResult(true, LivenessLogic.MIN_FLASH_LUMA_SHIFT + 1);
        assertTrue(logic.isCompleted()); assertEquals(1, completed); assertEquals(0, failed);
        logic.onFlashChallengeResult(true, 10);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(26));
        assertTrue(logic.isCompleted()); assertEquals(1, completed); assertEquals(0, failed);
    }
    @Test public void flashFailureNeverCompletesEvenWithLateSuccess() throws Exception {
        requestFlash(); logic.onFlashChallengeResult(false, 0);
        assertEquals(LivenessLogic.State.FAILED, logic.getCurrentState()); assertEquals(1, failed);
        logic.onFlashChallengeResult(true, 10); assertEquals(0, completed);
    }
    @Test public void flashTimeoutFailsAndRejectsLateResult() throws Exception {
        requestFlash(); Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofSeconds(26));
        assertEquals(LivenessLogic.State.FAILED, logic.getCurrentState());
        assertEquals("Hết thời gian xác thực", failure); assertEquals(1, failed);
        logic.onFlashChallengeResult(true, 10); assertEquals(0, completed);
    }
    @Test public void lostFaceAfterCompletionRequiresNewChallenge() throws Exception {
        requestFlash(); logic.onFlashChallengeResult(true, 10); logic.processFace(null);
        assertEquals(LivenessLogic.State.WAITING_FOR_FACE, logic.getCurrentState()); assertFalse(logic.isCompleted());
        logic.onFlashChallengeResult(true, 10); assertFalse(logic.isCompleted()); assertEquals(1, completed);
    }
    @Test public void resetRevokesPendingFlashCallback() throws Exception {
        requestFlash(); logic.reset(); logic.onFlashChallengeResult(true, 10);
        assertEquals(LivenessLogic.State.IDLE, logic.getCurrentState()); assertEquals(0, completed);
    }
}
