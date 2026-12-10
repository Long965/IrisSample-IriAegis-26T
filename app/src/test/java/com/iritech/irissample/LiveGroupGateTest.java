package com.iritech.irissample;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class LiveGroupGateTest {
    LiveGroupGate.Observation face(int track,String id,boolean real,Float eye){return new LiveGroupGate.Observation(track,id,real,eye,eye,100,100,100);}
    void frame(LiveGroupGate g,long now,float eye){g.frame(Arrays.asList(face(1,"A",true,eye),face(2,"B",true,eye)),now);}
    void blink(LiveGroupGate g,long start){frame(g,start,.9f);frame(g,start+200,.9f);frame(g,start+400,.1f);frame(g,start+600,.9f);frame(g,start+800,.9f);}
    @Test public void allFacesNeedIndependentBlinkPassiveAndStableIdentity(){LiveGroupGate g=new LiveGroupGate();blink(g,10000);assertEquals(Arrays.asList("A","B"),g.ready(10800));}
    @Test public void threeStableFramesWithoutBlinkNeverPass(){LiveGroupGate g=new LiveGroupGate();for(int i=0;i<15;i++)frame(g,10000+i*200,.9f);assertTrue(g.ready(12800).isEmpty());}
    @Test public void passiveFailureMissingEyesAndUnknownFaceInvalidateGroup(){
        for(int mode=0;mode<3;mode++){LiveGroupGate g=new LiveGroupGate();blink(g,10000);
            g.frame(Arrays.asList(face(1,"A",true,.9f),face(2,mode==2?null:"B",mode!=0,mode==1?null:.9f)),11000);assertTrue(g.ready(11000).isEmpty());}
    }
    @Test public void duplicateIdentityAndReassignedTrackingResetEvidence(){
        LiveGroupGate g=new LiveGroupGate();blink(g,10000);g.frame(Arrays.asList(face(1,"A",true,.9f),face(2,"A",true,.9f)),11000);assertTrue(g.ready(11000).isEmpty());
        blink(g,12000);g.frame(Arrays.asList(face(1,"B",true,.9f),face(2,"A",true,.9f)),13000);assertTrue(g.ready(13000).isEmpty());
    }
    @Test public void staleMissingResetAndOversizedFramesNeverRemainGreen(){
        LiveGroupGate g=new LiveGroupGate();blink(g,10000);assertTrue(g.ready(12001).isEmpty());
        frame(g,14000,.9f);assertTrue(g.ready(14000).isEmpty());g.clear();assertTrue(g.ready(14000).isEmpty());
        List<LiveGroupGate.Observation> six=new ArrayList<>();for(int i=0;i<6;i++)six.add(face(i,"S"+i,true,.9f));g.frame(six,15000);assertTrue(g.ready(15000).isEmpty());
    }
    @Test public void closedEyesFromStartOrExcessiveMovementCannotBorrowBlink(){
        LiveGroupGate g=new LiveGroupGate();frame(g,10000,.1f);frame(g,10200,.1f);frame(g,10400,.9f);frame(g,10600,.9f);assertTrue(g.ready(10600).isEmpty());
        blink(g,12000);g.frame(Arrays.asList(new LiveGroupGate.Observation(1,"A",true,.9f,.9f,1000,1000,100),face(2,"B",true,.9f)),13000);assertTrue(g.ready(13000).isEmpty());
    }
    @Test public void experimentalEyesAreSeparateFromExistingIndividualConstants(){
        LiveGroupGate experimental=new LiveGroupGate(.65f,.35f),original=new LiveGroupGate();
        float[] eyes={.7f,.7f,.3f,.7f,.7f};
        for(int i=0;i<eyes.length;i++){frame(experimental,10000+i*200,eyes[i]);frame(original,10000+i*200,eyes[i]);}
        assertEquals(Arrays.asList("A","B"),experimental.ready(10800));assertTrue(original.ready(10800).isEmpty());
        assertEquals(.75f,LivenessLogic.EYE_OPEN_THRESHOLD,0);assertEquals(.15f,LivenessLogic.EYE_CLOSED_THRESHOLD,0);
    }
    @Test public void exactExperimentalThresholdIsNotOpenOrClosed(){
        LiveGroupGate g=new LiveGroupGate(.65f,.35f);
        for(int i=0;i<10;i++)frame(g,10000+i*200,i==4?.35f:.65f);
        assertTrue(g.ready(11800).isEmpty());
    }
}
