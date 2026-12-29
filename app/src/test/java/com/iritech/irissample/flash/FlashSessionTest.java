package com.iritech.irissample.flash;

import org.junit.Test;
import static org.junit.Assert.*;

public class FlashSessionTest {
    private static FlashSession baseline() {
        FlashSession session=new FlashSession(FlashFixtures.THREE,0);
        session.displayed(-1,0);
        assertEquals(FlashSession.Capture.ACCEPTED,session.capture(-1,FlashFixtures.frame(1,250,null),250));
        return session;
    }
    @Test public void fullChallengeCompletesExactlyOnce() {
        FlashSession session=baseline();
        for(int i=0;i<3;i++) {
            long display=300+i*300;
            session.displayed(i,display);
            assertEquals(i==2?FlashSession.Capture.FINISHED:FlashSession.Capture.ACCEPTED,
                    session.capture(i,FlashFixtures.frame(i+2,display+250,FlashFixtures.THREE.get(i)),display+250));
        }
        assertEquals(FlashSession.State.COMPLETED,session.state());
        assertTrue(session.takeResult().passed); assertNull(session.takeResult());
        assertEquals(FlashSession.Capture.IGNORED,session.capture(2,FlashFixtures.frame(9,1900,FlashFixtures.THREE.get(2)),1900));
    }
    @Test public void baselineAndEveryColorNeedDisplaySettlingAndFreshFrame() {
        FlashSession s=new FlashSession(FlashFixtures.THREE,0);
        assertFalse(s.ready(300)); s.displayed(-1,300);
        assertFalse(s.ready(549)); assertTrue(s.ready(550));
        assertEquals(FlashSession.Capture.IGNORED,s.capture(-1,FlashFixtures.frame(1,200,null),600));
        assertEquals(FlashSession.Capture.IGNORED,s.capture(0,FlashFixtures.frame(1,600,null),600));
        assertEquals(FlashSession.Capture.ACCEPTED,s.capture(-1,FlashFixtures.frame(1,600,null),600));
        assertFalse(s.ready(900)); s.displayed(0,900);
        assertFalse(s.ready(1149)); assertTrue(s.ready(1150));
    }
    @Test public void timeoutReleasesResultOnceAndRejectsLateCallback() {
        FlashSession s=baseline(); assertTrue(s.timeout(8250));
        assertEquals(FlashSession.State.FAILED,s.state()); assertFalse(s.takeResult().passed);
        assertNull(s.takeResult());
        assertEquals(FlashSession.Capture.IGNORED,s.capture(0,FlashFixtures.frame(2,9000,FlashFixtures.THREE.get(0)),9000));
    }
    @Test public void totalTimeoutCannotBeExtendedBySteps() {
        FlashSession s=new FlashSession(FlashFixtures.THREE,0); s.displayed(-1,0);
        s.capture(-1,FlashFixtures.frame(1,7000,null),7000); s.displayed(0,7000);
        s.capture(0,FlashFixtures.frame(2,14000,FlashFixtures.THREE.get(0)),14000); s.displayed(1,14000);
        assertTrue(s.timeout(20000)); assertFalse(s.takeResult().passed);
    }
    @Test public void cancelAndRetryCannotShareFramesOrResult() {
        FlashSession old=baseline(); old.cancel();
        assertNull(old.takeResult()); assertFalse(old.ready(1000));
        assertEquals(FlashSession.Capture.IGNORED,old.capture(0,FlashFixtures.frame(2,1000,FlashFixtures.THREE.get(0)),1000));
        FlashSession retry=new FlashSession(FlashFixtures.THREE,1000);
        assertEquals(-1,retry.index()); assertFalse(retry.ready(2000));
    }
    @Test public void faceLossFailureCannotBeTurnedIntoSuccess() {
        FlashSession s=baseline(); s.displayed(0,300);
        assertEquals(FlashSession.Capture.FAILED,s.capture(0,null,550));
        assertFalse(s.takeResult().passed);
        assertEquals(FlashSession.Capture.IGNORED,s.capture(0,FlashFixtures.frame(2,600,FlashFixtures.THREE.get(0)),600));
        s.cancel(); assertNull(s.takeResult());
    }
    @Test public void outOfOrderOrLatePreviousStepIgnored() {
        FlashSession s=baseline(); s.displayed(0,300);
        assertEquals(FlashSession.Capture.IGNORED,s.capture(-1,FlashFixtures.frame(2,550,null),550));
        assertEquals(0,s.index());
        assertEquals(FlashSession.Capture.ACCEPTED,s.capture(0,FlashFixtures.frame(2,550,FlashFixtures.THREE.get(0)),550));
        assertEquals(FlashSession.Capture.IGNORED,s.capture(0,FlashFixtures.frame(3,900,FlashFixtures.THREE.get(1)),900));
    }
}
