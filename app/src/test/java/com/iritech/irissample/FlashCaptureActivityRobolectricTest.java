package com.iritech.irissample;

import android.os.Looper;
import android.os.SystemClock;
import android.os.Bundle;
import android.view.WindowManager;
import androidx.appcompat.app.AppCompatActivity;
import com.iritech.irissample.flash.*;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.lang.reflect.*;
import java.time.Duration;
import java.util.Arrays;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.Implements;
import org.robolectric.annotation.Implementation;
import org.robolectric.annotation.RealObject;
import org.robolectric.android.controller.ActivityController;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import static org.junit.Assert.*;

/** Orchestration/lifecycle tests; does not claim sensor, AE/AWB hardware or physical reflection proof. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = FlashCaptureActivityRobolectricTest.ComponentCreation.class)
public class FlashCaptureActivityRobolectricTest {
    // Isolate Flash hooks from full model/auth/hardware startup. Real lifecycle methods remain in use.
    @Implements(FaceCaptureActivity.class)
    public static class ComponentCreation extends org.robolectric.shadows.ShadowActivity {
        @RealObject FaceCaptureActivity real;
        @Implementation protected void onCreate(Bundle state) {
            try {
                MethodHandles.privateLookupIn(FaceCaptureActivity.class,MethodHandles.lookup())
                        .findSpecial(AppCompatActivity.class,"onCreate",MethodType.methodType(void.class,Bundle.class),FaceCaptureActivity.class)
                        .bindTo(real).invokeWithArguments(state);
            } catch (Throwable e) { throw new AssertionError("Cannot initialize isolated AppCompat fixture",e); }
        }
    }
    private FaceCaptureActivity activity;
    private ActivityController<FaceCaptureActivity> controller;
    private boolean destroyed;
    private LivenessLogic logic;
    private FaceCaptureLivenessGate gate;
    private int completed, failed;

    @Before public void setup() throws Exception {
        controller = Robolectric.buildActivity(FaceCaptureActivity.class).create().start().resume();
        activity = controller.get();
        new AndroidSyncPrefs(activity).setServerMode(false);
        gate = (FaceCaptureLivenessGate) get("recognitionGate"); gate.resume();
        logic = new LivenessLogic(new LivenessLogic.OnLivenessStateChangeListener() {
            public void onStateChanged(LivenessLogic.State state,String message) { }
            public void onRequestFlashChallenge() { }
            public void onLivenessCompleted() { completed++; }
            public void onLivenessFailed(String reason) { failed++; }
        });
        set("livenessLogic",logic);
        set("livenessEnabled",true);
        set("faceOverlayView",new FaceCaptureActivity.FaceOverlayView(activity));
        WindowManager.LayoutParams attributes=activity.getWindow().getAttributes();
        attributes.screenBrightness=.42f; activity.getWindow().setAttributes(attributes);
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        logic.start();
        Method trigger=LivenessLogic.class.getDeclaredMethod("triggerFlashChallenge");
        trigger.setAccessible(true); trigger.invoke(logic);
    }
    @After public void cleanup() { if (!destroyed && controller != null) controller.close(); }
    private Object get(String name) throws Exception {
        Field f=FaceCaptureActivity.class.getDeclaredField(name); f.setAccessible(true); return f.get(activity);
    }
    private void set(String name,Object value) throws Exception {
        Field f=FaceCaptureActivity.class.getDeclaredField(name); f.setAccessible(true); f.set(activity,value);
    }
    private void invoke(String name) throws Exception {
        Method m=FaceCaptureActivity.class.getDeclaredMethod(name); m.setAccessible(true); m.invoke(activity);
    }
    private FlashSession start() throws Exception {
        invoke("startMultiColorFlashChallenge"); return (FlashSession)get("flashSession");
    }
    private void deliver(FlashSession session,long generation) throws Exception {
        Method m=FaceCaptureActivity.class.getDeclaredMethod("finishFlashSession",FlashSession.class,long.class);
        m.setAccessible(true); m.invoke(activity,session,generation);
    }
    private void idle(long ms) { Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms)); }
    private void assertRestored() {
        assertEquals(.42f,activity.getWindow().getAttributes().screenBrightness,0);
        assertEquals(0,activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }
    private FlashFrame frame(long seq,long time,FlashPalette.Color color) {
        int[] pixels=new int[64*64]; Arrays.fill(pixels,0x505050);
        int r=100+(color==null?0:color.red*30/255),g=100+(color==null?0:color.green*30/255),b=100+(color==null?0:color.blue*30/255);
        for(int y=16;y<48;y++) for(int x=16;x<48;x++) pixels[y*64+x]=r<<16|g<<8|b;
        return new FlashFrame(pixels,64,64,0,seq,time,new FlashFrame.Box(.25,.25,.5,.5),7,0,0);
    }
    private void complete(FlashSession session) {
        long time=SystemClock.elapsedRealtime();
        session.displayed(-1,time);
        assertEquals(FlashSession.Capture.ACCEPTED,session.capture(-1,frame(1,time+250,null),time+250));
        for(int i=0;i<session.colors().size();i++) {
            long at=time+300*(i+1); session.displayed(i,at);
            session.capture(i,frame(i+2,at+250,session.colors().get(i)),at+250);
        }
        assertEquals(FlashSession.State.COMPLETED,session.state());
    }
    private void legacySamples() throws Exception {
        System.arraycopy(new float[]{100,100,100},0,(float[])get("rgbBaseline"),0,3);
        System.arraycopy(new float[]{130,100,100},0,(float[])get("rgbRedFlash"),0,3);
        System.arraycopy(new float[]{100,100,130},0,(float[])get("rgbBlueFlash"),0,3);
        set("baseSampleCount",1); set("redSampleCount",1); set("blueSampleCount",1);
        set("lastFaceBounds",new android.graphics.Rect(10,10,40,40));
    }
    @Test public void localStartsRandomValidChallengeAndCancelRestoresWindow() throws Exception {
        FlashSession session=start(); assertNotNull(session); FlashPalette.validate(session.colors());
        assertEquals(1f,activity.getWindow().getAttributes().screenBrightness,0);
        invoke("stopContinuousColorFlash"); assertEquals(FlashSession.State.CANCELLED,session.state());
        assertRestored(); idle(30000); assertEquals(0,completed);
    }
    @Test public void serverStartsRandomValidFlash12ChallengeAndRestoresWindow() throws Exception {
        new AndroidSyncPrefs(activity).setServerMode(true);
        FlashSession session = start();
        assertNotNull(session);
        FlashPalette.validate(session.colors());
        assertFalse((Boolean) get("legacyServerFlashActive"));
        assertEquals(LivenessLogic.State.FLASH_CHALLENGE, logic.getCurrentState());
        assertEquals(1f, activity.getWindow().getAttributes().screenBrightness, 0);
        invoke("stopContinuousColorFlash");
        assertEquals(FlashSession.State.CANCELLED, session.state());
        assertRestored();
    }
    @Test public void serverFlash12OpticalPassCompletesOnce() throws Exception {
        new AndroidSyncPrefs(activity).setServerMode(true);
        FlashSession session = start();
        long generation = (Long) get("flashGeneration");
        complete(session);
        deliver(session, generation);
        idle(220);
        assertEquals(1, completed);
        assertEquals(0, failed);
        assertRestored();
        idle(30000);
        assertEquals(1, completed);
        assertEquals(0, failed);
    }
    @Test public void finishRequestRevokesQueuedServerFlash12SuccessBeforePause() throws Exception {
        new AndroidSyncPrefs(activity).setServerMode(true);
        FlashSession session = start();
        long generation = (Long) get("flashGeneration");
        complete(session);
        deliver(session, generation);
        activity.finish();
        idle(220);
        assertEquals(0, completed);
        assertEquals(0, failed);
        controller.pause().stop();
        assertRestored();
    }
    @Test public void supportedCameraLocksAndExistingWindowFlagAreRestored() throws Exception {
        android.hardware.Camera camera=android.hardware.Camera.open(0);
        set("camera",camera);
        android.hardware.Camera.Parameters p=camera.getParameters();
        p.set("auto-exposure-lock-supported","true"); p.set("auto-whitebalance-lock-supported","true");
        p.setAutoExposureLock(false); p.setAutoWhiteBalanceLock(true); camera.setParameters(p);
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        start(); assertTrue(camera.getParameters().getAutoExposureLock()); assertTrue(camera.getParameters().getAutoWhiteBalanceLock());
        invoke("stopContinuousColorFlash");
        assertFalse(camera.getParameters().getAutoExposureLock()); assertTrue(camera.getParameters().getAutoWhiteBalanceLock());
        assertEquals(.42f,activity.getWindow().getAttributes().screenBrightness,0);
        assertTrue((activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);
    }
    @Test public void successDeliveredOnceAfterCleanupAndNeverBeforeResettling() throws Exception {
        FlashSession session=start(); long generation=(Long)get("flashGeneration"); complete(session);
        deliver(session,generation); assertRestored(); assertEquals(0,completed);
        deliver(session,generation); idle(219); assertEquals(0,completed);
        idle(1); assertEquals(1,completed); assertEquals(0,failed);
        idle(30000); assertEquals(1,completed); assertEquals(0,failed);
    }
    @Test public void pauseRevokesAlreadyQueuedSuccess() throws Exception {
        FlashSession session=start(); long generation=(Long)get("flashGeneration"); complete(session);
        deliver(session,generation); controller.pause(); idle(1000);
        assertEquals(0,completed); assertRestored(); assertEquals(LivenessLogic.State.IDLE,logic.getCurrentState());
    }
    @Test public void stopCancelsAndRejectsOldDelivery() throws Exception {
        FlashSession first=start(); long generation=(Long)get("flashGeneration");
        controller.pause().stop(); assertEquals(FlashSession.State.CANCELLED,first.state()); assertRestored();
        deliver(first,generation); assertEquals(0,completed);
    }
    @Test public void surfaceLossCancelsCapture() throws Exception {
        FlashSession second=start(); activity.surfaceDestroyed(null);
        assertEquals(FlashSession.State.CANCELLED,second.state()); assertRestored();
    }
    @Test public void destroyRevokesQueuedSuccess() throws Exception {
        FlashSession session=start(); long generation=(Long)get("flashGeneration"); complete(session);
        deliver(session,generation); controller.pause().stop().destroy(); destroyed=true; idle(1000);
        assertEquals(0,completed); assertRestored(); assertNull(get("flashSession"));
    }
    @Test public void retryRejectsCallbacksFromPreviousGeneration() throws Exception {
        FlashSession first=start(); long generation=(Long)get("flashGeneration");
        FlashSession second=start(); assertNotSame(first,second);
        assertEquals(FlashSession.State.CANCELLED,first.state()); deliver(first,generation);
        assertSame(second,get("flashSession")); assertEquals(-1,second.index()); assertEquals(0,completed);
    }
    @Test public void missingFramesTimesOutAndRestoresWindow() throws Exception {
        start(); idle(8500); assertRestored();
        assertEquals(0,completed); assertEquals(1,failed); assertNull(get("flashSession"));
    }
}
