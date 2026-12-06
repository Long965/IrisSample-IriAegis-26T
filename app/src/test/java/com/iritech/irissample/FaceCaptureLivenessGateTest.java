package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class FaceCaptureLivenessGateTest {
    @Test public void recognitionRequiresCompletedLiveness() {
        FaceCaptureLivenessGate gate = new FaceCaptureLivenessGate();
        gate.resume();
        long session = gate.session();
        assertFalse(gate.allows(session));
        gate.complete();
        assertTrue(gate.allows(session));
    }

    @Test public void backgroundInvalidatesEvenACompletedMatch() {
        FaceCaptureLivenessGate gate = new FaceCaptureLivenessGate();
        gate.resume();
        gate.complete();
        long old = gate.session();
        gate.pause();
        gate.complete(); // A delayed callback cannot reopen a paused session.
        assertFalse(gate.allows(old));
        gate.resume();
        assertFalse(gate.allows(gate.session()));
        gate.complete();
        assertFalse(gate.allows(old));
        assertTrue(gate.allows(gate.session()));
    }

    @Test public void lostFaceOrFailedChallengeRevokesPreviousSession() {
        FaceCaptureLivenessGate gate = new FaceCaptureLivenessGate();
        gate.resume();
        gate.complete();
        long old = gate.session();
        gate.invalidate();
        assertFalse(gate.allows(old));
        assertFalse(gate.allows(gate.session()));
        gate.complete();
        assertFalse(gate.allows(old));
        assertTrue(gate.allows(gate.session()));
    }
}
