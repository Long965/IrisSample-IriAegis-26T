package com.iritech.irissample;

import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

@RunWith(AndroidJUnit4.class)
public class Cv1ModelContractTest {
    @Test public void bundledModelReturnsIndependentFinite192VectorsAndReleasesResources() {
        FaceMatchHelper model = new FaceMatchHelper(InstrumentationRegistry.getInstrumentation().getTargetContext());
        Bitmap input = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888);
        try {
            input.eraseColor(Color.RED);
            float[] first = model.getFaceEmbedding(input);
            assertTrue(FaceSimilarityCalculator.isValidEmbedding(first));
            float[] snapshot = first.clone();
            input.eraseColor(Color.GREEN);
            float[] second = model.getFaceEmbedding(input);
            assertTrue(FaceSimilarityCalculator.isValidEmbedding(second));
            assertNotSame(first, second);
            assertArrayEquals(snapshot, first, 0);
            assertFalse(input.isRecycled());
            assertTrue(model.getLastInferenceNanos() > 0);
            model.close();
            assertNull(model.getFaceEmbedding(input));
        } finally { model.close(); input.recycle(); }
    }
}
