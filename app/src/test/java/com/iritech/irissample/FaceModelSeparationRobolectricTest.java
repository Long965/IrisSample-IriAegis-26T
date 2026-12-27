package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;

import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.Mbf512EmbeddingConverter;
import com.iritech.irissample.face.FaceModelConfig;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

/** Storage and model selection only. No camera or native inference. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FaceModelSeparationRobolectricTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @After public void resetStorage() {
        FaceDatabase.closeInstance();
        DatabaseHelper.resetInstance();
        context.deleteDatabase(FaceDatabase.DATABASE_NAME);
        context.getSharedPreferences("face_model_config", Context.MODE_PRIVATE).edit().clear().commit();
    }

    @Test public void defaultR50DoesNotReadOrOverwriteMbfForSameStudent() throws Exception {
        resetStorage();
        assertEquals(FaceModelConfig.MODEL_R50, FaceModelConfig.getActiveModel(context));
        String id = "TEST-SEPARATION";
        float[] mbf = new float[512], r50 = new float[512];
        mbf[1] = 1f;
        r50[2] = 1f;
        ContentValues row = new ContentValues();
        row.put(DatabaseHelper.COL_STUDENT_ID, id);
        row.put(DatabaseHelper.COL_FULL_NAME, "Synthetic");
        row.put(DatabaseHelper.COL_CHECKIN_PASSWORD, "test-only");
        row.put(DatabaseHelper.COL_FACE_EMBEDDING_512, Mbf512EmbeddingConverter.fromMbf512(mbf));
        DatabaseHelper.getInstance(context).getWritableDatabase()
                .insertOrThrow(DatabaseHelper.TABLE_STUDENTS, null, row);

        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                FaceRepository repo = FaceRepository.getInstance(context);
                assertNull(repo.getActive512Embedding(id, "students"));
                assertTrue(repo.saveActive512Embedding(id, "students", "Synthetic", r50));
                assertArrayEquals(r50, repo.getActive512Embedding(id, "students"), 0f);
                FaceModelConfig.setActiveModel(context, FaceModelConfig.MODEL_MBF);
                assertArrayEquals(mbf, repo.getActive512Embedding(id, "students"), 0f);
                FaceModelConfig.setActiveModel(context, FaceModelConfig.MODEL_R50);
                assertArrayEquals(r50, repo.getActive512Embedding(id, "students"), 0f);
            }).get(20, TimeUnit.SECONDS);
        } finally {
            worker.shutdownNow();
            assertTrue(worker.awaitTermination(20, TimeUnit.SECONDS));
        }
    }
}
