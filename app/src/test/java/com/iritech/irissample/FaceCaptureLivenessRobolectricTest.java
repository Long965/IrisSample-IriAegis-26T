package com.iritech.irissample;

import android.graphics.Bitmap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FaceCaptureLivenessRobolectricTest {
    @Test public void matchingCannotStartBeforeLivenessCompletes() throws Exception {
        FaceCaptureActivity activity = Robolectric.buildActivity(FaceCaptureActivity.class).get();
        FaceCaptureLivenessGate gate = gate(activity);
        gate.resume();
        assertRejected(activity, gate.session());
    }

    @Test public void completedFrameCannotMatchAfterPauseAndResume() throws Exception {
        FaceCaptureActivity activity = Robolectric.buildActivity(FaceCaptureActivity.class).get();
        FaceCaptureLivenessGate gate = gate(activity);
        gate.resume();
        gate.complete();
        long oldSession = gate.session();
        gate.pause();
        gate.resume();
        gate.complete();
        assertRejected(activity, oldSession);
    }

    private static FaceCaptureLivenessGate gate(FaceCaptureActivity activity) throws Exception {
        Field field = FaceCaptureActivity.class.getDeclaredField("recognitionGate");
        field.setAccessible(true);
        return (FaceCaptureLivenessGate) field.get(activity);
    }

    private static void assertRejected(FaceCaptureActivity activity, long session) throws Exception {
        Bitmap face = Bitmap.createBitmap(4, 4, Bitmap.Config.ARGB_8888);
        Bitmap expanded = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888);
        Method method = FaceCaptureActivity.class.getDeclaredMethod("verifyFaceAuto",
                Bitmap.class, Bitmap.class, long.class);
        method.setAccessible(true);
        // Helpers are intentionally uninitialized: reaching extraction/matching would fail.
        method.invoke(activity, face, expanded, session);
        assertTrue(face.isRecycled());
        assertTrue(expanded.isRecycled());
        assertFalse(activity.isFinishing());
    }
}
