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
import com.iritech.irissample.database.face.Mbf512Candidate;
import com.iritech.irissample.database.face.Mbf512FaceMatcher;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.R50EmbeddingHelper;

import org.junit.Assume;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Benchmark cho R50 512D (w600k_r50.onnx):
 * 1. Trích xuất vector 512D cho toàn bộ 2.000 ảnh CASIA-FaceV5 -> embeddings_r50_512d.csv.
 * 2. Đo tốc độ suy luận 3 phiên x 200 ảnh đầu, tốc độ so khớp 1:1 & 1:N (400 người), và RAM.
 */
@RunWith(AndroidJUnit4.class)
public class GroupR50BenchmarkTest {
    private static final String TAG = "R50_BENCH";
    private static final String DATASET_DIR = "dataset_2000";
    private static final String OUTPUT_DIR = "comparison_results";
    private static final int LATENCY_SAMPLE_LIMIT = 200;
    private static final int LATENCY_SESSIONS = 3;
    private static final int GALLERY_SIZE_1N = 400;
    private static final int SCAN_ITERATIONS = 500;
    private static final double NS_PER_MS = 1_000_000.0;

    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Log.i(TAG, String.format(Locale.US,
                "R50_BENCH,device,model=%s,android=%s,sdk=%d,abis=%s",
                Build.MODEL.replace(',', ' '),
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Arrays.toString(Build.SUPPORTED_ABIS).replace(" ", "")));
    }

    @Test
    public void extractAllDatasetEmbeddingsR50() throws Exception {
        File[] files = loadDatasetFiles();
        File outDir = new File(context.getFilesDir(), OUTPUT_DIR);
        if (!outDir.exists() && !outDir.mkdirs()) {
            throw new IllegalStateException("Không tạo được thư mục kết quả: " + outDir);
        }

        File csvR50 = new File(outDir, "embeddings_r50_512d.csv");
        FaceDetector detector = createLandmarkDetector();
        R50EmbeddingHelper modelR50 = new R50EmbeddingHelper(context);

        int okR50 = 0;
        int detectFail = 0;
        int landmarkFail = 0;

        try (BufferedWriter wR50 = new BufferedWriter(new FileWriter(csvR50, false))) {
            writeHeader(wR50, 512);

            for (int i = 0; i < files.length; i++) {
                File file = files[i];
                String name = file.getName();
                Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
                if (bitmap == null) {
                    wR50.write(name + ",DECODE_ERROR\n");
                    detectFail++;
                    continue;
                }

                try {
                    List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0)));
                    if (faces == null || faces.isEmpty()) {
                        wR50.write(name + ",NO_FACE\n");
                        detectFail++;
                        continue;
                    }

                    Face primaryFace = selectLargestFace(faces);
                    List<PointF> landmarks = FaceAlignmentHelper.extractLandmarks(primaryFace);
                    if (landmarks == null) {
                        wR50.write(name + ",NO_LANDMARKS\n");
                        landmarkFail++;
                    } else {
                        Bitmap aligned = FaceAlignmentHelper.align(bitmap, landmarks);
                        try {
                            float[] v512 = modelR50.getFaceEmbedding(aligned);
                            if (v512 != null && Mbf512SimilarityCalculator.isValidEmbedding(v512)) {
                                writeVectorRow(wR50, name, "OK", v512);
                                okR50++;
                            } else {
                                wR50.write(name + ",INVALID_EMBEDDING\n");
                            }
                        } finally {
                            aligned.recycle();
                        }
                    }
                } finally {
                    bitmap.recycle();
                }

                if ((i + 1) % 100 == 0 || i + 1 == files.length) {
                    Log.i(TAG, String.format(Locale.US,
                            "R50_BENCH,progress,done=%d,total=%d,okR50=%d,detectFail=%d,landmarkFail=%d",
                            i + 1, files.length, okR50, detectFail, landmarkFail));
                }
            }
        } finally {
            detector.close();
            modelR50.close();
        }

        Log.i(TAG, String.format(Locale.US,
                "R50_BENCH,done,total=%d,okR50=%d,detectFail=%d,landmarkFail=%d,outDir=%s",
                files.length, okR50, detectFail, landmarkFail, outDir.getAbsolutePath()));
    }

    @Test
    public void benchmarkLatencyR50() throws Exception {
        File[] allFiles = loadDatasetFiles();
        int sampleCount = Math.min(LATENCY_SAMPLE_LIMIT, allFiles.length);
        File[] files = Arrays.copyOf(allFiles, sampleCount);

        FaceDetector detector = createLandmarkDetector();
        long initStart = System.nanoTime();
        R50EmbeddingHelper modelR50 = new R50EmbeddingHelper(context);
        double initMs = (System.nanoTime() - initStart) / NS_PER_MS;

        try {
            // Warm-up 1 ảnh trước khi đo
            warmUpR50(detector, modelR50, files[0]);

            float[] lastVec = null;
            for (int session = 0; session < LATENCY_SESSIONS; session++) {
                List<Long> detectList = new ArrayList<>(sampleCount);
                List<Long> alignList = new ArrayList<>(sampleCount);
                List<Long> extractList = new ArrayList<>(sampleCount);

                for (File file : files) {
                    Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
                    if (bitmap == null) continue;
                    try {
                        long t0 = System.nanoTime();
                        List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0)));
                        long t1 = System.nanoTime();
                        if (faces == null || faces.isEmpty()) continue;

                        Face face = selectLargestFace(faces);
                        List<PointF> landmarks = FaceAlignmentHelper.extractLandmarks(face);
                        if (landmarks == null) continue;
                        detectList.add(t1 - t0);

                        long a0 = System.nanoTime();
                        Bitmap aligned = FaceAlignmentHelper.align(bitmap, landmarks);
                        long a1 = System.nanoTime();
                        try {
                            long e0 = System.nanoTime();
                            lastVec = modelR50.getFaceEmbedding(aligned);
                            long e1 = System.nanoTime();
                            alignList.add(a1 - a0);
                            extractList.add(e1 - e0);
                        } finally {
                            aligned.recycle();
                        }
                    } finally {
                        bitmap.recycle();
                    }
                }

                Log.i(TAG, String.format(Locale.US,
                        "R50_BENCH,latency_session,session=%d,validSamples=%d,detect_ms=%.3f,align_r50_ms=%.3f,extract_r50_ms=%.3f,extract_r50_p95_ms=%.3f",
                        session + 1,
                        extractList.size(),
                        meanMs(detectList),
                        meanMs(alignList),
                        meanMs(extractList),
                        percentileMs(extractList, 95)));
            }

            if (lastVec != null) {
                List<Mbf512Candidate> gallery = new ArrayList<>(GALLERY_SIZE_1N);
                for (int i = 0; i < GALLERY_SIZE_1N; i++) {
                    String sid = String.format(Locale.US, "SV%03d", i);
                    gallery.add(new Mbf512Candidate(sid, "Sinh vien " + i, lastVec.clone()));
                }

                long s0 = System.nanoTime();
                for (int i = 0; i < SCAN_ITERATIONS; i++) {
                    Mbf512SimilarityCalculator.calculateCosineSimilarity(lastVec, lastVec);
                }
                double cmp1v1Ms = (System.nanoTime() - s0) / (double) SCAN_ITERATIONS / NS_PER_MS;

                long n0 = System.nanoTime();
                for (int i = 0; i < SCAN_ITERATIONS; i++) {
                    Mbf512FaceMatcher.findBestMatch(lastVec, gallery, null);
                }
                double scan1NMs = (System.nanoTime() - n0) / (double) SCAN_ITERATIONS / NS_PER_MS;

                Runtime rt = Runtime.getRuntime();
                double javaMb = (rt.totalMemory() - rt.freeMemory()) / (1024.0 * 1024.0);
                double nativeMb = Debug.getNativeHeapAllocatedSize() / (1024.0 * 1024.0);
                double pssMb = Debug.getPss() / 1024.0;

                Log.i(TAG, String.format(Locale.US,
                        "R50_BENCH,match_and_mem,init_ms=%.2f,gallery=%d,cmp1v1_r50_ms=%.5f,scan1N_r50_ms=%.4f,javaHeap_mb=%.2f,nativeHeap_mb=%.2f,pss_mb=%.2f",
                        initMs, GALLERY_SIZE_1N, cmp1v1Ms, scan1NMs, javaMb, nativeMb, pssMb));
            }
        } finally {
            detector.close();
            modelR50.close();
        }
    }

    private static void warmUpR50(FaceDetector detector, R50EmbeddingHelper r50, File file) throws Exception {
        Bitmap bitmap = BitmapFactory.decodeFile(file.getAbsolutePath());
        if (bitmap == null) return;
        try {
            List<Face> faces = Tasks.await(detector.process(InputImage.fromBitmap(bitmap, 0)));
            if (faces != null && !faces.isEmpty()) {
                List<PointF> lm = FaceAlignmentHelper.extractLandmarks(selectLargestFace(faces));
                if (lm != null) {
                    Bitmap aligned = FaceAlignmentHelper.align(bitmap, lm);
                    try {
                        r50.getFaceEmbedding(aligned);
                    } finally {
                        aligned.recycle();
                    }
                }
            }
        } finally {
            bitmap.recycle();
        }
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

    private static void writeHeader(BufferedWriter w, int dim) throws Exception {
        StringBuilder sb = new StringBuilder("image_name,status");
        for (int i = 0; i < dim; i++) {
            sb.append(",v").append(i);
        }
        sb.append('\n');
        w.write(sb.toString());
    }

    private static void writeVectorRow(BufferedWriter w, String name, String status, float[] vec) throws Exception {
        StringBuilder sb = new StringBuilder(name.length() + 16 + vec.length * 11);
        sb.append(name).append(',').append(status);
        for (float v : vec) {
            sb.append(',').append(String.format(Locale.US, "%.6f", v));
        }
        sb.append('\n');
        w.write(sb.toString());
    }
}
