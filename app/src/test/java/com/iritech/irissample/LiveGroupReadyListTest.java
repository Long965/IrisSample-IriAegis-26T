package com.iritech.irissample;

import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class LiveGroupReadyListTest {
    @Test public void passedStudentSurvivesMissingTrackingButExpires(){
        LiveGroupReadyList r=new LiveGroupReadyList();r.observe("A","Synthetic",true,10000);
        assertTrue(r.snapshot(11000).get(0).visible(11000));
        assertFalse(r.snapshot(12000).get(0).visible(12000));
        assertEquals(Collections.singletonList("A"),r.ids(25000));assertTrue(r.ids(25001).isEmpty());
    }
    @Test public void observingWithoutAnotherPassDoesNotExtendProof(){
        LiveGroupReadyList r=new LiveGroupReadyList();r.observe("A","Synthetic",true,10000);
        r.observe("A","Synthetic",false,24000);assertTrue(r.snapshot(24000).get(0).visible(24000));assertTrue(r.ids(25001).isEmpty());
    }
    @Test public void removalPreventsImmediateReadditionUntilExplicitReset(){
        LiveGroupReadyList r=new LiveGroupReadyList();r.observe("A","Synthetic",true,10000);r.remove("A");
        r.observe("A","Synthetic",true,11000);assertTrue(r.ids(11000).isEmpty());
        r.clear();r.observe("A","Synthetic",true,12000);assertEquals(1,r.ids(12000).size());
    }
    @Test public void listDeduplicatesCapsAtFiveAndRejectsSpoofEvidence(){
        LiveGroupReadyList r=new LiveGroupReadyList();for(int i=0;i<7;i++)r.observe("S"+i,"Synthetic",true,10000);
        assertEquals(5,r.ids(10000).size());r.observe("S0","Synthetic",true,11000);assertEquals(5,r.ids(11000).size());
        r.reject("S0");assertEquals(4,r.ids(11000).size());r.clear();assertTrue(r.ids(11000).isEmpty());
    }
    @Test public void cacheLosesTrackingWithoutDeletingReadyButPassiveFailureRevokesIt()throws Exception{
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();
        for(int i=0;i<3;i++){long now=10000+i*200;t.begin(Collections.singletonList(1),now);
            t.identify(1,100,100,100,true,now,()->new GroupFaceMatcher.Match("A","Synthetic",false));}
        t.ready.observe("A","Synthetic",true,10400);t.begin(Collections.emptyList(),10600);
        assertFalse(t.locked(1));assertEquals(Collections.singletonList("A"),t.ready.ids(10600));
        t.begin(Collections.singletonList(2),10800);t.identify(2,100,100,100,true,10800,()->new GroupFaceMatcher.Match("A","Synthetic",false));
        t.begin(Collections.singletonList(2),11000);t.identify(2,100,100,100,false,11000,()->{fail("spoof inference");return null;});
        assertTrue(t.ready.ids(11000).isEmpty());
    }
    @Test public void duplicateIdentityClearsRetainedApprovalsAndTimeCannotGoBackwards(){
        LiveGroupFaceTracker t=new LiveGroupFaceTracker();t.ready.observe("A","Synthetic",true,10000);
        assertFalse(t.unique(Arrays.asList(new GroupFaceMatcher.Match("A","A",false),new GroupFaceMatcher.Match("A","A",false))));
        assertTrue(t.ready.ids(10000).isEmpty());t.ready.observe("A","Synthetic",true,10000);assertTrue(t.ready.ids(9999).isEmpty());
    }
}
