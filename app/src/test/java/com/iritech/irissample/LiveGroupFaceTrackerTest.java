package com.iritech.irissample;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiveGroupFaceTrackerTest {
    private GroupFaceMatcher.Match match(String id){return new GroupFaceMatcher.Match(id,id,false);}
    private GroupFaceMatcher.Match step(LiveGroupFaceTracker t,int track,long now,boolean usable,LiveGroupFaceTracker.Recognizer r)throws Exception{
        t.begin(Collections.singletonList(track),now);return t.identify(track,100,100,100,usable,now,r);
    }
    @Test public void realInferenceCallbackStopsAfterThreeConsecutiveMatches()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();int[] calls={0};
        for(int i=0;i<12;i++)assertEquals("A",step(t,1,100+i*200,true,()->{calls[0]++;return match("A");}).studentId);
        assertTrue(t.locked(1));assertEquals(3,calls[0]);
    }
    @Test public void changedOrAmbiguousIdentityMustBuildThreeNewMatches()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();step(t,1,100,true,()->match("A"));step(t,1,300,true,()->match("B"));
        assertFalse(t.locked(1));step(t,1,500,true,()->new GroupFaceMatcher.Match(null,null,true));
        step(t,1,700,true,()->match("B"));step(t,1,900,true,()->match("B"));assertFalse(t.locked(1));
        step(t,1,1100,true,()->match("B"));assertTrue(t.locked(1));
    }
    @Test public void missingTrackPassiveFailureAndGapInvalidateLock()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();for(int i=0;i<3;i++)step(t,1,100+i*200,true,()->match("A"));
        step(t,1,700,false,()->{fail("must not infer on failed passive");return null;});assertFalse(t.locked(1));
        for(int i=0;i<3;i++)step(t,1,900+i*200,true,()->match("A"));
        t.begin(Collections.singletonList(2),1500);assertFalse(t.locked(1));
        for(int i=0;i<3;i++)step(t,1,1700+i*200,true,()->match("A"));
        int[] calls={0};step(t,1,4000,true,()->{calls[0]++;return match("B");});assertEquals(1,calls[0]);assertFalse(t.locked(1));
    }
    @Test public void geometryJumpAndEightSecondWindowForceFreshInference()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();for(int i=0;i<3;i++)step(t,1,100+i*200,true,()->match("A"));
        t.begin(Collections.singletonList(1),700);t.identify(1,600,100,100,true,700,()->match("B"));assertFalse(t.locked(1));
        t.clear();for(int i=0;i<43;i++)step(t,1,100+i*200,true,()->match("A"));assertFalse(t.locked(1));
    }
    @Test public void cachedAndNewDuplicateIdentityInvalidateBoth()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();for(int i=0;i<3;i++)step(t,1,100+i*200,true,()->match("A"));
        t.begin(Arrays.asList(1,2),700);
        var locked=t.identify(1,100,100,100,true,700,()->{fail("cached inference called");return null;});
        var other=t.identify(2,400,100,100,true,700,()->match("A"));
        assertFalse(t.unique(Arrays.asList(locked,other)));assertFalse(t.locked(1));assertFalse(t.locked(2));
    }
    @Test public void duplicateTrackingAndOutOfOrderFrameCannotReuseCache()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();for(int i=0;i<3;i++)step(t,1,100+i*200,true,()->match("A"));
        t.begin(Arrays.asList(1,1),700);assertFalse(t.locked(1));
        assertNull(t.identify(1,100,100,100,true,700,()->{fail("invalid frame inferred");return null;}).studentId);
        for(int i=0;i<3;i++)step(t,1,900+i*200,true,()->match("A"));
        t.begin(Collections.singletonList(1),1000);assertFalse(t.locked(1));
    }
    @Test public void stateRequiresLockPassiveAndIndependentBlink()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();LiveGroupGate g=new LiveGroupGate(.65f,.35f);
        float[] eyes={.8f,.8f,.2f,.8f,.8f};int[] calls={0};
        for(int i=0;i<eyes.length;i++){
            long now=10000+i*200;t.begin(Collections.singletonList(1),now);
            var m=t.identify(1,100,100,100,true,now,()->{calls[0]++;return match("A");});
            g.frame(Collections.singletonList(new LiveGroupGate.Observation(1,m.studentId,true,eyes[i],eyes[i],100,100,100)),now);
            assertEquals(i<2?LiveGroupFaceTracker.State.IDENTIFYING:i<4?LiveGroupFaceTracker.State.BLINK:LiveGroupFaceTracker.State.READY,
                    t.state(1,true,true,g,now));
        }
        assertEquals(3,calls[0]);assertEquals(LiveGroupFaceTracker.State.SPOOF,t.state(1,true,false,g,10800));
        assertEquals(LiveGroupFaceTracker.State.IDENTIFYING,t.state(1,false,true,g,10800));
        assertEquals(LiveGroupFaceTracker.State.BLINK,t.state(1,true,true,g,13000));
    }
}
