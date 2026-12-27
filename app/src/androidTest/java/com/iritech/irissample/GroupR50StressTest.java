package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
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
import com.iritech.irissample.database.face.Mbf512Candidate;
import com.iritech.irissample.database.face.Mbf512FaceMatcher;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.R50EmbeddingHelper;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Stress Test & Kiểm tra độ ổn định cho R50 512D (w600k_r50.onnx):
 * 1. Chạy bền 500 lượt liên tục (5 chặng x 100 lượt), theo dõi FPS, Mean/P95/P99 và Memory Leak (PSS sau GC).
 * 2. Mở rộng quy mô 1:N (400 -> 1.000 -> 2.000 -> 5.000 người).
 * 3. Kiểm thử 13 ca đầu vào lỗi (ảnh đen, 10x10, nhiều mặt, 10 ảnh NO_FACE).
 */
@RunWith(AndroidJUnit4.class)
public class GroupR50StressTest {
    private static final String TAG = "R50_STRESS";
    private static final String DATASET_DIR = "dataset_2000";

    private static final int STRESS_TOTAL_RUNS = 500;
    private static final int STRESS_CHUNK_SIZE = 100;
    private static final int POOL_IMAGE_LIMIT = 150;

    private static final int[] SCALE_GALLERY_SIZES = new int[]{400, 1000, 2000, 5000};
    private static final int SCALE_ITERATIONS = 200;

    private static final double NS_PER_MS = 1_000_000.0;
    private static final double BYTES_PER_MB = 1024.0 * 1024.0;

    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Log.i(TAG, String.format(Locale.US,
                "GROUP_C,device,model=%s,android=%s,sdk=%d,abis=%s",
                Build.MODEL.replace(',', ' '),
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Arrays.toString(Build.SUPPORTED_ABIS).replace(" ", "")));
    }

    @Test
    public void stressEnduranceAndMemoryR50() throws Exception {
        File[] allFiles = loadDatasetFiles();
        int poolLimit = Math.min(POOL_IMAGE_LIMIT, allFiles.length);

        FaceDetector detector = createLandmarkDetector();
        List<File> validPool = new ArrayList<>(poolLimit);
        try {
            for (int i = 0; i < poolLimit; i++) {
                Bitmap bmp = BitmapFactory.decodeFile(allFiles[i].getAbsolutePath());
                if (bmp == null) continue;
                try {
                    List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)));
                    if (faces != null && !faces.isEmpty()) {
                        Face f = selectLargestFace(faces);
                        if (FaceAlignmentHelper.extractLandmarks(f) != null) {
                            validPool.add(allFiles[i]);
                        }
                    }
                } finally {
                    bmp.recycle();
                }
            }
        } finally {
            detector.close();
        }
        Assume.assumeTrue("Không đủ ảnh hợp lệ để chạy Stress Test R50", !validPool.isEmpty());

        FaceDetector runDetector = createLandmarkDetector();
        R50EmbeddingHelper modelR50 = new R50EmbeddingHelper(context);
        try {
            // Warm-up 3 lượt trước khi đo
            for (int i = 0; i < 3; i++) {
                processR50Once(runDetector, modelR50, validPool.get(i % validPool.size()));
            }
            forceGcAndSleep(500);

            MemSnapshot baseline = captureMemory();
            Log.i(TAG, String.format(Locale.US,
                    "GROUP_C,endurance_baseline,model=r50,javaHeap_mb=%.2f,nativeHeap_mb=%.2f,pss_mb=%.2f",
                    baseline.javaMb, baseline.nativeMb, baseline.pssMb));

            List<Long> allLatencies = new ArrayList<>(STRESS_TOTAL_RUNS);
            List<Long> chunkLatencies = new ArrayList<>(STRESS_CHUNK_SIZE);
            int success = 0;
            int failed = 0;

            long chunkStartNs = System.nanoTime();
            for (int i = 0; i < STRESS_TOTAL_RUNS; i++) {
                File f = validPool.get(i % validPool.size());
                long t0 = System.nanoTime();
                boolean ok;
                try {
                    ok = processR50Once(runDetector, modelR50, f);
                } catch (Throwable t) {
                    ok = false;
                }
                long elapsed = System.nanoTime() - t0;
                if (ok) {
                    success++;
                    allLatencies.add(elapsed);
                    chunkLatencies.add(elapsed);
                } else {
                    failed++;
                }

                if ((i + 1) % STRESS_CHUNK_SIZE == 0) {
                    double chunkSec = (System.nanoTime() - chunkStartNs) / 1_000_000_000.0;
                    double fps = chunkLatencies.size() / Math.max(0.001, chunkSec);
                    MemSnapshot mem = captureMemory();
                    Log.i(TAG, String.format(Locale.US,
                            "GROUP_C,endurance_chunk,model=r50,upto=%d,success=%d,failed=%d,fps=%.2f,mean_ms=%.3f,p95_ms=%.3f,p99_ms=%.3f,javaHeap_mb=%.2f,nativeHeap_mb=%.2f,pss_mb=%.2f",
                            i + 1, success, failed, fps,
                            meanMs(chunkLatencies), percentileMs(chunkLatencies, 95), percentileMs(chunkLatencies, 99),
                            mem.javaMb, mem.nativeMb, mem.pssMb));
                    chunkLatencies.clear();
                    chunkStartNs = System.nanoTime();
                }
            }

            forceGcAndSleep(1000);
            MemSnapshot recovered = captureMemory();
            Log.i(TAG, String.format(Locale.US,
                    "GROUP_C,endurance_summary,model=r50,total=%d,success=%d,failed=%d,mean_ms=%.3f,p95_ms=%.3f,p99_ms=%.3f,pss_start_mb=%.2f,pss_after_gc_mb=%.2f,pss_delta_mb=%.2f",
                    STRESS_TOTAL_RUNS, success, failed,
                    meanMs(allLatencies), percentileMs(allLatencies, 95), percentileMs(allLatencies, 99),
                    baseline.pssMb, recovered.pssMb, recovered.pssMb - baseline.pssMb));
        } finally {
            runDetector.close();
            modelR50.close();
        }
    }

    @Test
    public void stressScale1NR50() throws Exception {
        R50EmbeddingHelper modelR50 = new R50EmbeddingHelper(context);
        FaceDetector detector = createLandmarkDetector();
        try {
            File[] files = loadDatasetFiles();
            float[] sampleR50 = null;

            for (File f : files) {
                Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bmp == null) continue;
                try {
                    List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)));
                    if (faces == null || faces.isEmpty()) continue;
                    List<PointF> lm = FaceAlignmentHelper.extractLandmarks(selectLargestFace(faces));
                    if (lm == null) continue;
                    Bitmap aligned = FaceAlignmentHelper.align(bmp, lm);
                    try {
                        sampleR50 = modelR50.getFaceEmbedding(aligned);
                    } finally {
                        aligned.recycle();
                    }
                    break;
                } catch (Exception ignored) {
                } finally {
                    bmp.recycle();
                }
            }

            Assume.assumeTrue("Không trích xuất được vector mẫu cho Scale 1:N R50", sampleR50 != null);

            for (int gallerySize : SCALE_GALLERY_SIZES) {
                List<Mbf512Candidate> gallery = new ArrayList<>(gallerySize);
                for (int i = 0; i < gallerySize; i++) {
                    String sid = String.format(Locale.US, "SV%04d", i);
                    gallery.add(new Mbf512Candidate(sid, "Sinh vien " + i, sampleR50.clone()));
                }

                for (int i = 0; i < 10; i++) {
                    Mbf512FaceMatcher.findBestMatch(sampleR50, gallery, null);
                }

                long t0 = System.nanoTime();
                for (int i = 0; i < SCALE_ITERATIONS; i++) {
                    Mbf512FaceMatcher.findBestMatch(sampleR50, gallery, null);
                }
                double msR50 = (System.nanoTime() - t0) / (double) SCALE_ITERATIONS / NS_PER_MS;

                Log.i(TAG, String.format(Locale.US,
                        "GROUP_C,scale_1N,gallery=%d,iterations=%d,scanR50_ms=%.4f",
                        gallerySize, SCALE_ITERATIONS, msR50));
            }
        } finally {
            detector.close();
            modelR50.close();
        }
    }

    @Test
    public void reliabilityInvalidInputsR50() throws Exception {
        FaceDetector detector = createLandmarkDetector();
        R50EmbeddingHelper modelR50 = new R50EmbeddingHelper(context);

        try {
            Bitmap blackBmp = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888);
            blackBmp.eraseColor(Color.BLACK);
            try {
                testEdgeCase("black_no_face", blackBmp, detector, modelR50);
            } finally {
                blackBmp.recycle();
            }

            Bitmap tinyBmp = Bitmap.createBitmap(10, 10, Bitmap.Config.ARGB_8888);
            tinyBmp.eraseColor(Color.GRAY);
            try {
                testEdgeCase("tiny_10x10", tinyBmp, detector, modelR50);
            } finally {
                tinyBmp.recycle();
            }

            File[] files = loadDatasetFiles();
            if (files.length >= 2) {
                Bitmap b1 = BitmapFactory.decodeFile(files[0].getAbsolutePath());
                Bitmap b2 = BitmapFactory.decodeFile(files[1].getAbsolutePath());
                if (b1 != null && b2 != null) {
                    Bitmap multi = Bitmap.createBitmap(
                            b1.getWidth() + b2.getWidth(),
                            Math.max(b1.getHeight(), b2.getHeight()),
                            Bitmap.Config.ARGB_8888);
                    Canvas canvas = new Canvas(multi);
                    canvas.drawBitmap(b1, 0, 0, null);
                    canvas.drawBitmap(b2, b1.getWidth(), 0, null);
                    b1.recycle();
                    b2.recycle();
                    try {
                        testEdgeCase("multi_face", multi, detector, modelR50);
                    } finally {
                        multi.recycle();
                    }
                }
            }

            int noFaceTested = 0;
            for (File f : files) {
                if (noFaceTested >= 10) break;
                Bitmap bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                if (bmp == null) continue;
                try {
                    List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)));
                    if (faces == null || faces.isEmpty()) {
                        noFaceTested++;
                        testEdgeCase("dataset_no_face_" + noFaceTested, bmp, detector, modelR50);
                    }
                } finally {
                    bmp.recycle();
                }
            }
        } finally {
            detector.close();
            modelR50.close();
        }
    }

    private static boolean processR50Once(FaceDetector detector, R50EmbeddingHelper r50, File file) throws Exception {
        Bitmap bmp = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bmp == null) return false;
        try {
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)));
            if (faces == null || faces.isEmpty()) return false;
            Face face = selectLargestFace(faces);
            List<PointF> lm = FaceAlignmentHelper.extractLandmarks(face);
            if (lm == null) return false;
            Bitmap aligned = FaceAlignmentHelper.align(bmp, lm);
            try {
                float[] emb = r50.getFaceEmbedding(aligned);
                return emb != null && emb.length == 512;
            } finally {
                aligned.recycle();
            }
        } finally {
            bmp.recycle();
        }
    }

    private static void testEdgeCase(String caseName, Bitmap bmp, FaceDetector detector, R50EmbeddingHelper r50) {
        String statusR50 = "NO_FACE_SAFE";
        int faceCount = 0;
        try {
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bmp, 0)));
            faceCount = (faces == null) ? 0 : faces.size();
            if (faceCount > 0) {
                List<PointF> lm = FaceAlignmentHelper.extractLandmarks(selectLargestFace(faces));
                if (lm != null) {
                    Bitmap aligned = FaceAlignmentHelper.align(bmp, lm);
                    try {
                        float[] v = r50.getFaceEmbedding(aligned);
                        statusR50 = (v != null && v.length == 512) ? "EXTRACTED_OK" : "NULL_SAFE";
                    } catch (Throwable t) {
                        statusR50 = "EXCEPTION:" + t.getClass().getSimpleName();
                    } finally {
                        aligned.recycle();
                    }
                } else {
                    statusR50 = "NO_LANDMARK_SAFE";
                }
            }
        } catch (Throwable t) {
            statusR50 = "DETECTOR_ERR:" + t.getClass().getSimpleName();
        }

        Log.i(TAG, String.format(Locale.US,
                "GROUP_C,invalid_input,case=%s,facesDetected=%d,statusR50=%s",
                caseName, faceCount, statusR50));
    }

    private File[] loadDatasetFiles() {
        File dir = new File(context.getFilesDir(), DATASET_DIR);
        if (!dir.isDirectory()) {
            dir = context.getExternalFilesDir(DATASET_DIR);
        }
        Assume.assumeTrue("Chưa đẩy thư mục ảnh vào thiết bị: " + DATASET_DIR,
                dir != null && dir.isDirectory());
        File[] files = dir.listFiles((d, name) -> {
            String lower = name.toLowerCase(Locale.US);
            return lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png");
        });
        Assume.assumeTrue("Không tìm thấy file ảnh nào trong " + DATASET_DIR,
                files != null && files.length > 0);
        Arrays.sort(files);
        return files;
    }

    private static FaceDetector createLandmarkDetector() {
        return FaceDetection.getClient(new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setMinFaceSize(0.15f)
                .build());
    }

    private static Face selectLargestFace(List<Face> faces) {
        Face best = faces.get(0);
        int bestArea = best.getBoundingBox().width() * best.getBoundingBox().height();
        for (int i = 1; i < faces.size(); i++) {
            Face f = faces.get(i);
            int area = f.getBoundingBox().width() * f.getBoundingBox().height();
            if (area > bestArea) {
                best = f;
                bestArea = area;
            }
        }
        return best;
    }

    private static MemSnapshot captureMemory() {
        Runtime rt = Runtime.getRuntime();
        double javaMb = (rt.totalMemory() - rt.freeMemory()) / BYTES_PER_MB;
        double nativeMb = Debug.getNativeHeapAllocatedSize() / BYTES_PER_MB;
        double pssMb = Debug.getPss() / 1024.0;
        return new MemSnapshot(javaMb, nativeMb, pssMb);
    }

    private static void forceGcAndSleep(long ms) {
        System.gc();
        System.runFinalization();
        try {
            Thread.sleep(ms);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }

    private static double meanMs(List<Long> values) {
        if (values.isEmpty()) return 0.0;
        double sum = 0.0;
        for (long v : values) sum += v;
        return (sum / values.size()) / NS_PER_MS;
    }

    private static double percentileMs(List<Long> values, double pct) {
        if (values.isEmpty()) return 0.0;
        long[] arr = new long[values.size()];
        for (int i = 0; i < values.size(); i++) arr[i] = values.get(i);
        Arrays.sort(arr);
        int idx = (int) Math.ceil((pct / 100.0) * arr.length) - 1;
        idx = Math.max(0, Math.min(idx, arr.length - 1));
        return arr[idx] / NS_PER_MS;
    }

    private static final class MemSnapshot {
        final double javaMb;
        final double nativeMb;
        final double pssMb;

        MemSnapshot(double javaMb, double nativeMb, double pssMb) {
            this.javaMb = javaMb;
            this.nativeMb = nativeMb;
            this.pssMb = pssMb;
        }
    }
}
