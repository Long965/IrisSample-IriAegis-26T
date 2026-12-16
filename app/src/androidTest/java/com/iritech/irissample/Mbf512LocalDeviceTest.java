package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.*;
import com.iritech.irissample.face.Mbf512EmbeddingHelper;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.*;
import org.junit.runner.RunWith;
import static org.junit.Assert.*;

/** Native model/database contracts only; these tests do not bypass or certify Liveness. */
@RunWith(AndroidJUnit4.class)
public class Mbf512LocalDeviceTest {
    private Context context;
    @Before public void setup() {
        context = new Cv1TestContext(InstrumentationRegistry.getInstrumentation().getTargetContext());
        FaceDatabase.closeInstance(); context.deleteDatabase("attendance.db");
        context.deleteDatabase("face_biometrics.db");
    }
    @After public void cleanup() {
        FaceDatabase.closeInstance(); context.deleteDatabase("attendance.db");
    }
    @Test public void nativeModelReturnsFiniteIndependent512VectorsAndCloses() throws Exception {
        Bitmap image = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888);
        try (Mbf512EmbeddingHelper model = new Mbf512EmbeddingHelper(context)) {
            image.eraseColor(Color.RED);
            float[] first = model.getFaceEmbedding(image), snapshot = first.clone();
            image.eraseColor(Color.GREEN);
            float[] second = model.getFaceEmbedding(image);
            assertTrue(Mbf512SimilarityCalculator.isValidEmbedding(first));
            assertTrue(Mbf512SimilarityCalculator.isValidEmbedding(second));
            assertNotSame(first, second); assertArrayEquals(snapshot, first, 0);
            FaceRepository repo = FaceRepository.getInstance(context);
            StudentEntity student = new StudentEntity("MBF_QA", "QA Student", "", "", null, "", null, first);
            assertFalse(repo.saveStudent(student, null, false, true).isDuplicate());
            assertArrayEquals(first, repo.getEmbedding512("MBF_QA"), 0);
            model.close();
            assertThrows(IllegalStateException.class, () -> model.getFaceEmbedding(image));
        } finally { image.recycle(); }
    }
    @Test public void upgradesRealLegacyPhotoWithoutChangingLegacyVector() throws Exception {
        String path = InstrumentationRegistry.getArguments().getString("local_face_image");
        Assume.assumeTrue("Provide -e local_face_image with a readable, single-face photo", path != null);
        File input = new File(path);
        assertTrue("The fixture photo must exist on the device", input.isFile());
        FaceRepository repo = FaceRepository.getInstance(context);
        float[] legacy = new float[192]; legacy[0] = 1;
        repo.saveStudent(new StudentEntity("OLD", "Old Student", "", "", path, "", legacy), null, false, true);
        try (Mbf512EmbeddingHelper model = new Mbf512EmbeddingHelper(context)) {
            repo.syncMbf512LegacyDataIfRequired(model);
            float[] first = repo.getEmbedding512("OLD");
            assertTrue(Mbf512SimilarityCalculator.isValidEmbedding(first));
            repo.syncMbf512LegacyDataIfRequired(model);
            assertArrayEquals(first, repo.getEmbedding512("OLD"), 0);
        }
        assertArrayEquals(legacy, repo.getEmbedding("OLD", "students"), 0);
    }
}
