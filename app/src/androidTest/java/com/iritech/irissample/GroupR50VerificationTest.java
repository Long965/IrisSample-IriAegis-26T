package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.PointF;
import android.os.Build;
import android.os.Debug;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.R50EmbeddingHelper;

import org.junit.Assert;
import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Kiểm thử tích hợp model R50 (w600k_r50.onnx) trên Android:
 * 1. Kiểm tra load model qua filesDir không gây OutOfMemoryError.
 * 2. Đo thời gian trích xuất (ms) và mức RAM (Java Heap, Native Heap, PSS).
 */
@RunWith(AndroidJUnit4.class)
public class GroupR50VerificationTest {
    private static final String TAG = "R50_TEST";
    private static final String DATASET_DIR = "dataset_2000";

    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Log.i(TAG, String.format(Locale.US,
                "R50,device,model=%s,android=%s,sdk=%d",
                Build.MODEL.replace(',', ' '),
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT));
    }

    @Test
    public void verifyR50LoadAndLatency() throws Exception {
        File dir = new File(context.getFilesDir(), DATASET_DIR);
        if (!dir.isDirectory()) {
            dir = context.getExternalFilesDir(DATASET_DIR);
        }
        Assume.assumeTrue("Chưa đẩy dataset_2000 vào thiết bị", dir != null && dir.isDirectory());

        File[] files = dir.listFiles((d, name) -> name.toLowerCase(Locale.US).endsWith(".jpg"));
        Assume.assumeTrue("Không tìm thấy ảnh test trong dataset_2000", files != null && files.length >= 2);
        Arrays.sort(files);
        File imgA = files[0];
        File imgB = files[1];

        FaceDetector detector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setMinFaceSize(0.15f)
                .build());

        long initStart = System.nanoTime();
        R50EmbeddingHelper r50 = new R50EmbeddingHelper(context);
        double initMs = (System.nanoTime() - initStart) / 1_000_000.0;

        try {
            float[] v1 = extractAligned(detector, r50, imgA, "warmup_and_a");
            long t0 = System.nanoTime();
            float[] v1Timed = extractAligned(detector, r50, imgA, imgA.getName());
            double extract1Ms = (System.nanoTime() - t0) / 1_000_000.0;

            long t1 = System.nanoTime();
            float[] v2Timed = extractAligned(detector, r50, imgB, imgB.getName());
            double extract2Ms = (System.nanoTime() - t1) / 1_000_000.0;

            Assert.assertTrue("Vector R50 #1 không hợp lệ", Mbf512SimilarityCalculator.isValidEmbedding(v1Timed));
            Assert.assertTrue("Vector R50 #2 không hợp lệ", Mbf512SimilarityCalculator.isValidEmbedding(v2Timed));
            Assert.assertEquals(512, v1Timed.length);

            double sim = Mbf512SimilarityCalculator.calculateCosineSimilarity(v1Timed, v2Timed);
            double selfSim = Mbf512SimilarityCalculator.calculateCosineSimilarity(v1, v1Timed);
            Assert.assertTrue("Self-similarity phải >= 0.999", selfSim >= 0.999);

            Runtime rt = Runtime.getRuntime();
            double javaMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0);
            double nativeMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0);
            double pssMb = Debug.getPss() / 1024.0;

            Log.i(TAG, String.format(Locale.US,
                    "R50,result,init_ms=%.2f,extract1_ms=%.2f,extract2_ms=%.2f,pair=%s_vs_%s,cosine=%.5f,javaHeap_mb=%.2f,nativeHeap_mb=%.2f,pss_mb=%.2f",
                    initMs, extract1Ms, extract2Ms, imgA.getName(), imgB.getName(), sim, javaMb, nativeMb, pssMb));
        } finally {
            detector.close();
            r50.close();
        }
    }

    private static float[] extractAligned(FaceDetector detector, R50EmbeddingHelper r50, File file, String label)
            throws Exception {
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
        Assert.assertNotNull("Không đọc được ảnh: " + label, bmp);
        try {
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)));
            Assert.assertTrue("Không thấy mặt trong ảnh: " + label, faces != null && !faces.isEmpty());
            List<PointF> lm = FaceAlignmentHelper.extractLandmarks(faces.get(0));
            Assert.assertNotNull("Thiếu 5 landmark: " + label, lm);
            Bitmap aligned = FaceAlignmentHelper.align(bmp, lm);
            try {
                return r50.getFaceEmbedding(aligned);
            } finally {
                aligned.recycle();
            }
        } finally {
            bmp.recycle();
        }
    }
}
