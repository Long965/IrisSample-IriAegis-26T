package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Debug;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import com.iritech.irissample.database.face.FaceSimilarityCalculator;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.Arrays;
import java.util.Locale;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public class FaceBenchmarkTest {
    private static final String TAG = "AI_BENCHMARK";
    private static final int WARMUP_ITERATIONS = 10;
    private static final int MEASURED_ITERATIONS = 100;
    private static final int SESSIONS = 3;
    private static final int MODEL_LIFECYCLE_CYCLES = 20;
    private static final double MS_PER_NANO = 1_000_000.0;
    private static final double BYTES_PER_MB = 1024.0 * 1024.0;
    private static final double KB_PER_MB = 1024.0;

    private Context context;

    @Before
    public void setUp() {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        Log.i(TAG, String.format(Locale.US,
                "AI_BENCHMARK,device,model=%s,android=%s,sdk=%d,abis=%s,cores=%d,max_heap_mb=%.1f",
                Build.MODEL.replace(',', ' '),
                Build.VERSION.RELEASE,
                Build.VERSION.SDK_INT,
                Arrays.toString(Build.SUPPORTED_ABIS).replace(" ", "").replace("[", "").replace("]", ""),
                Runtime.getRuntime().availableProcessors(),
                Runtime.getRuntime().maxMemory() / BYTES_PER_MB));
    }

    @Test
    public void benchmark112x112() {
        runSpeedScenario("112x112", 112, 112);
    }

    @Test
    public void benchmark640x480() {
        runSpeedScenario("640x480", 640, 480);
    }

    @Test
    public void verifyVectorContract() {
        FaceMatchHelper model = new FaceMatchHelper(context);
        Bitmap input = createInput(112, 112);
        try {
            float[] vector = model.getFaceEmbedding(input);
            assertNotNull(vector);
            assertEquals(FaceSimilarityCalculator.VECTOR_DIMENSION, vector.length);
            assertTrue(FaceSimilarityCalculator.isValidEmbedding(vector));
            Log.i(TAG, String.format(Locale.US,
                    "AI_BENCHMARK,contract,vector_length=%d,valid=true", vector.length));
        } finally {
            input.recycle();
            model.close();
        }
    }

    @Test
    public void benchmarkMemory() {
        Bitmap input = createInput(112, 112);
        FaceMatchHelper model = null;
        try {
            forceGc();
            logMemory("before_load");
            model = new FaceMatchHelper(context);
            for (int i = 0; i < WARMUP_ITERATIONS; i++) {
                assertNotNull(model.getFaceEmbedding(input));
            }
            forceGc();
            logMemory("after_warmup");
            for (int i = 0; i < MEASURED_ITERATIONS; i++) {
                assertNotNull(model.getFaceEmbedding(input));
            }
            forceGc();
            logMemory("after_100");
        } finally {
            if (model != null) {
                model.close();
            }
            input.recycle();
            forceGc();
            logMemory("after_close");
        }
    }

    @Test
    public void benchmarkModelLifecycle() {
        Bitmap input = createInput(112, 112);
        try {
            forceGc();
            logMemory("model_cycle_0");
            for (int cycle = 1; cycle <= MODEL_LIFECYCLE_CYCLES; cycle++) {
                FaceMatchHelper model = new FaceMatchHelper(context);
                try {
                    for (int i = 0; i < WARMUP_ITERATIONS; i++) {
                        assertNotNull(model.getFaceEmbedding(input));
                    }
                } finally {
                    model.close();
                }
                if (cycle % 5 == 0) {
                    forceGc();
                    logMemory("model_cycle_" + cycle);
                }
            }
        } finally {
            input.recycle();
        }
    }

    private void runSpeedScenario(String scenario, int width, int height) {
        FaceMatchHelper model = new FaceMatchHelper(context);
        Bitmap input = createInput(width, height);
        double[] sessionMeans = new double[SESSIONS];
        double[] sessionP50s = new double[SESSIONS];
        double[] sessionP95s = new double[SESSIONS];
        double[] sessionNativeMeans = new double[SESSIONS];
        try {
            for (int session = 0; session < SESSIONS; session++) {
                for (int i = 0; i < WARMUP_ITERATIONS; i++) {
                    assertNotNull(model.getFaceEmbedding(input));
                }

                long[] elapsedNs = new long[MEASURED_ITERATIONS];
                long[] nativeNs = new long[MEASURED_ITERATIONS];
                for (int i = 0; i < MEASURED_ITERATIONS; i++) {
                    long startNs = System.nanoTime();
                    float[] vector = model.getFaceEmbedding(input);
                    elapsedNs[i] = System.nanoTime() - startNs;
                    nativeNs[i] = model.getLastInferenceNanos();
                    assertNotNull(vector);
                    assertEquals(FaceSimilarityCalculator.VECTOR_DIMENSION, vector.length);
                    assertTrue(FaceSimilarityCalculator.isValidEmbedding(vector));
                }

                long[] sortedElapsed = elapsedNs.clone();
                long[] sortedNative = nativeNs.clone();
                Arrays.sort(sortedElapsed);
                Arrays.sort(sortedNative);

                sessionMeans[session] = meanMs(elapsedNs);
                sessionP50s[session] = percentileMs(sortedElapsed, 0.50);
                sessionP95s[session] = percentileMs(sortedElapsed, 0.95);
                sessionNativeMeans[session] = meanMs(nativeNs);

                Log.i(TAG, String.format(Locale.US,
                        "AI_BENCHMARK,speed,scenario=%s,session=%d,iterations=%d,mean_ms=%.3f,p50_ms=%.3f,p95_ms=%.3f,min_ms=%.3f,max_ms=%.3f,stddev_ms=%.3f,native_mean_ms=%.3f,native_p50_ms=%.3f,native_p95_ms=%.3f",
                        scenario,
                        session + 1,
                        MEASURED_ITERATIONS,
                        sessionMeans[session],
                        sessionP50s[session],
                        sessionP95s[session],
                        sortedElapsed[0] / MS_PER_NANO,
                        sortedElapsed[sortedElapsed.length - 1] / MS_PER_NANO,
                        stddevMs(elapsedNs, sessionMeans[session]),
                        sessionNativeMeans[session],
                        percentileMs(sortedNative, 0.50),
                        percentileMs(sortedNative, 0.95)));
            }

            Log.i(TAG, String.format(Locale.US,
                    "AI_BENCHMARK,speed_summary,scenario=%s,sessions=%d,mean_ms=%.3f,p50_ms=%.3f,p95_ms=%.3f,native_mean_ms=%.3f",
                    scenario,
                    SESSIONS,
                    median(sessionMeans),
                    median(sessionP50s),
                    median(sessionP95s),
                    median(sessionNativeMeans)));
        } finally {
            input.recycle();
            model.close();
        }
    }

    private Bitmap createInput(int width, int height) {
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.eraseColor(Color.rgb(96, 128, 160));
        return bitmap;
    }

    private void logMemory(String phase) {
        Debug.MemoryInfo info = new Debug.MemoryInfo();
        Debug.getMemoryInfo(info);
        Runtime runtime = Runtime.getRuntime();
        double usedMb = (runtime.totalMemory() - runtime.freeMemory()) / BYTES_PER_MB;
        double totalMb = runtime.totalMemory() / BYTES_PER_MB;
        double maxMb = runtime.maxMemory() / BYTES_PER_MB;
        Log.i(TAG, String.format(Locale.US,
                "AI_BENCHMARK,memory,phase=%s,heap_used_mb=%.2f,heap_total_mb=%.2f,heap_max_mb=%.2f,pss_mb=%.2f,java_pss_mb=%.2f,native_pss_mb=%.2f",
                phase,
                usedMb,
                totalMb,
                maxMb,
                info.getTotalPss() / KB_PER_MB,
                info.dalvikPss / KB_PER_MB,
                info.nativePss / KB_PER_MB));
    }

    private static void forceGc() {
        for (int i = 0; i < 2; i++) {
            Runtime.getRuntime().gc();
            System.runFinalization();
            try {
                Thread.sleep(250);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static double meanMs(long[] values) {
        double total = 0.0;
        for (long value : values) {
            total += value;
        }
        return total / values.length / MS_PER_NANO;
    }

    private static double stddevMs(long[] values, double meanMs) {
        double total = 0.0;
        for (long value : values) {
            double diffMs = value / MS_PER_NANO - meanMs;
            total += diffMs * diffMs;
        }
        return Math.sqrt(total / values.length);
    }

    private static double percentileMs(long[] sortedValues, double percentile) {
        int index = (int) Math.ceil(percentile * sortedValues.length) - 1;
        if (index < 0) {
            index = 0;
        }
        if (index >= sortedValues.length) {
            index = sortedValues.length - 1;
        }
        return sortedValues[index] / MS_PER_NANO;
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length % 2 == 0
                ? (sorted[middle - 1] + sorted[middle]) / 2.0
                : sorted[middle];
    }
}
