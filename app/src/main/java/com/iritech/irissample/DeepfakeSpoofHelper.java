package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import ai.onnxruntime.OnnxValue;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.FloatBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Deepfake ONNX 6-channel helper.
 * Pass a Bitmap that has already been rotated and mirrored into upright/mirror orientation.
 */
public final class DeepfakeSpoofHelper implements AutoCloseable {
    private static final String TAG = "DeepfakeSpoofHelper";
    public static final String MODEL_FILE = "deepfake_6ch.onnx";
    public static final String INPUT_NAME = "input_6ch";
    public static final String OUTPUT_NAME = "fake_prob";
    public static final int INPUT_SIZE = 224;
    public static final int FRAME_GAP = 4;
    public static final int REQUIRED_SAMPLES = 6;
    public static final float FAKE_THRESHOLD = 0.6479f;
    private static final float MARGIN = 0.25f;

    private static final float[] MEAN = {
            0.48500001430511475f, 0.4560000002384186f, 0.4059999883174896f, 0f, 0f, 0f
    };
    private static final float[] STD = {
            0.2290000021457672f, 0.2240000069141388f, 0.22499999403953552f, 0.25f, 0.25f, 0.25f
    };

    public enum Status { PENDING, REAL, FAKE, ERROR }

    public static final class DeepfakeResult {
        private final Status status;
        private final float meanFakeProb;
        private final int sampleCount;
        private final String message;

        private DeepfakeResult(Status status, float meanFakeProb, int sampleCount, String message) {
            this.status = status;
            this.meanFakeProb = meanFakeProb;
            this.sampleCount = sampleCount;
            this.message = message;
        }

        public Status getStatus() { return status; }
        public float getMeanFakeProb() { return meanFakeProb; }
        public int getSampleCount() { return sampleCount; }
        public String getMessage() { return message; }
        public boolean isPending() { return status == Status.PENDING; }
        public boolean isReal() { return status == Status.REAL; }
        public boolean isFake() { return status == Status.FAKE; }

        @Override
        public String toString() {
            return "DeepfakeResult{status=" + status + ", meanFakeProb=" + meanFakeProb
                    + ", sampleCount=" + sampleCount + ", message=" + message + "}";
        }
    }

    public interface ResultCallback {
        /** Invoked on the main thread. */
        void onResult(DeepfakeResult result);
    }

    private final OrtEnvironment env;
    private final OrtSession.SessionOptions sessionOptions;
    private final FaceDetector faceDetector;
    private final ExecutorService executor;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Deque<Frame> frames = new ArrayDeque<>();
    private final List<Float> scores = new ArrayList<>(REQUIRED_SAMPLES);

    private OrtSession session;
    private volatile boolean closed;
    private volatile boolean modelLoaded;
    private long frameIndex;
    // Chỉ truy cập trên luồng executor: giữ kết quả cuối sau khi đủ mẫu tới khi reset()
    private DeepfakeResult finalResult;

    public DeepfakeSpoofHelper(Context context) {
        if (context == null) throw new IllegalArgumentException("context == null");
        Context appContext = context.getApplicationContext();
        env = OrtEnvironment.getEnvironment();
        sessionOptions = new OrtSession.SessionOptions();
        executor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "DeepfakeSpoofWorker");
            t.setDaemon(true);
            return t;
        });

        FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                .setMinFaceSize(0.10f)
                .build();
        faceDetector = FaceDetection.getClient(options);

        loadModel(appContext);
    }

    private File copyAssetToInternalFiles(Context context, String assetName) throws IOException {
        File destination = new File(context.getFilesDir(), assetName);
        try (InputStream input = context.getAssets().open(assetName);
             OutputStream output = new FileOutputStream(destination)) {
            byte[] buffer = new byte[16 * 1024];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
            }
            output.flush();
        }
        return destination;
    }

    private void loadModel(Context context) {
        try {
            File modelFile = copyAssetToInternalFiles(context, MODEL_FILE);
            session = env.createSession(modelFile.getAbsolutePath(), sessionOptions);

            if (!session.getInputNames().contains(INPUT_NAME)) {
                throw new IllegalStateException("Missing input " + INPUT_NAME + ": " + session.getInputNames());
            }
            if (!session.getOutputNames().contains(OUTPUT_NAME)) {
                throw new IllegalStateException("Missing output " + OUTPUT_NAME + ": " + session.getOutputNames());
            }

            TensorInfo info = (TensorInfo) session.getInputInfo().get(INPUT_NAME).getInfo();
            long[] shape = info.getShape();
            if (shape.length != 4 || (shape[1] != 6 && shape[1] != -1)
                    || (shape[2] != 224 && shape[2] != -1)
                    || (shape[3] != 224 && shape[3] != -1)) {
                Log.w(TAG, "Input shape differs from [1,6,224,224]: " + Arrays.toString(shape));
            }

            modelLoaded = true;
            Log.i(TAG, "Loaded model from " + modelFile.getAbsolutePath()
                    + "; inputs=" + session.getInputNames()
                    + "; outputs=" + session.getOutputNames());
        } catch (Exception e) {
            modelLoaded = false;
            Log.e(TAG, "Could not load ONNX model from assets/" + MODEL_FILE, e);
            if (session != null) {
                try { session.close(); } catch (Exception ignored) {}
                session = null;
            }
        }
    }

    public boolean isModelLoaded() {
        return modelLoaded && session != null && !closed;
    }

    public void processFrame(Bitmap orientedFrame, ResultCallback callback) {
        if (callback == null) throw new IllegalArgumentException("callback == null");
        if (closed) {
            deliver(callback, new DeepfakeResult(Status.ERROR, Float.NaN, 0, "Helper closed"));
            return;
        }
        if (orientedFrame == null || orientedFrame.isRecycled()) {
            reset();
            deliver(callback, pending("Invalid frame"));
            return;
        }
        if (!isModelLoaded()) {
            deliver(callback, new DeepfakeResult(Status.ERROR, Float.NaN, 0, "ONNX model not loaded"));
            return;
        }

        final Bitmap copy;
        try {
            copy = orientedFrame.copy(Bitmap.Config.ARGB_8888, false);
        } catch (Exception e) {
            deliver(callback, new DeepfakeResult(Status.ERROR, Float.NaN, 0, "Cannot copy frame"));
            return;
        }
        if (copy == null) {
            deliver(callback, new DeepfakeResult(Status.ERROR, Float.NaN, 0, "Cannot copy frame"));
            return;
        }

        try {
            executor.execute(() -> {
                try {
                    if (!closed) {
                        processFrameInternal(copy, callback);
                    }
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    int collectedSamples = scores.size();
                    Log.w(TAG, "Frame processing interrupted after " + collectedSamples + " samples", ie);
                    if (!closed) {
                        clearInternal();
                        deliver(callback, new DeepfakeResult(
                                Status.ERROR, Float.NaN, collectedSamples, "Frame processing interrupted"));
                    }
                } catch (Exception e) {
                    int collectedSamples = scores.size();
                    Log.e(TAG, "Frame processing failed after " + collectedSamples + " samples", e);
                    if (!closed) {
                        clearInternal();
                        deliver(callback, new DeepfakeResult(
                                Status.ERROR, Float.NaN, collectedSamples,
                                e.getMessage() == null ? "Frame processing failed" : e.getMessage()));
                    }
                } finally {
                    if (!copy.isRecycled()) copy.recycle();
                }
            });
        } catch (Exception e) {
            if (!copy.isRecycled()) copy.recycle();
            deliver(callback, new DeepfakeResult(Status.ERROR, Float.NaN, 0, "Worker stopped"));
        }
    }

    private void processFrameInternal(Bitmap curr, ResultCallback callback) throws Exception {
        if (closed) return;

        if (finalResult != null) {
            deliver(callback, finalResult);
            return;
        }

        List<Face> found = Tasks.await(
                faceDetector.process(InputImage.fromBitmap(curr, 0)),
                5, TimeUnit.SECONDS
        );
        if (closed) return;

        Rect face = largestFace(found);
        if (face == null) {
            clearInternal();
            deliver(callback, pending("No face detected; waiting for face"));
            return;
        }

        frameIndex++;
        frames.addLast(new Frame(frameIndex, curr));
        while (frames.size() > FRAME_GAP + 1) {
            frames.removeFirst().recycle();
        }

        Frame previous = null;
        Frame current = null;
        for (Frame f : frames) {
            if (f.index == frameIndex - FRAME_GAP) previous = f;
            if (f.index == frameIndex) current = f;
        }
        if (previous == null || current == null) {
            deliver(callback, pending("Collecting frame pair"));
            return;
        }

        Rect crop = expandedSquare(face, curr.getWidth(), curr.getHeight());
        Bitmap prevCrop = null;
        Bitmap currCrop = null;
        try {
            prevCrop = Bitmap.createBitmap(previous.bitmap, crop.left, crop.top, crop.width(), crop.height());
            currCrop = Bitmap.createBitmap(curr, crop.left, crop.top, crop.width(), crop.height());

            float[] input = preprocess(prevCrop, currCrop);
            float probability = infer(input);

            if (scores.size() < REQUIRED_SAMPLES) {
                scores.add(probability);
            }
            float mean = meanScore();

            DeepfakeResult out;
            if (scores.size() < REQUIRED_SAMPLES) {
                out = new DeepfakeResult(Status.PENDING, mean, scores.size(), "Collecting fake_prob samples");
            } else {
                Status status = mean < FAKE_THRESHOLD ? Status.REAL : Status.FAKE;
                out = new DeepfakeResult(status, mean, scores.size(),
                        status == Status.REAL ? "REAL" : "FAKE");
                finalResult = out;
            }

            Log.i(TAG, "fake_prob=" + probability + ", mean=" + mean + ", samples="
                    + scores.size() + "/" + REQUIRED_SAMPLES + ", status=" + out.status);
            deliver(callback, out);
        } finally {
            if (prevCrop != null && !prevCrop.isRecycled()) prevCrop.recycle();
            if (currCrop != null && !currCrop.isRecycled()) currCrop.recycle();
        }
    }

    private float infer(float[] values) throws Exception {
        OnnxTensor input = null;
        OrtSession.Result output = null;
        try {
            input = OnnxTensor.createTensor(
                    env,
                    FloatBuffer.wrap(values),
                    new long[]{1, 6, INPUT_SIZE, INPUT_SIZE}
            );
            Map<String, OnnxTensor> inputs = new HashMap<>();
            inputs.put(INPUT_NAME, input);
            output = session.run(inputs);

            OnnxValue value = null;
            for (Map.Entry<String, OnnxValue> entry : output) {
                if (OUTPUT_NAME.equals(entry.getKey())) {
                    value = entry.getValue();
                    break;
                }
            }
            if (value == null) {
                throw new IllegalStateException("Empty output " + OUTPUT_NAME);
            }
            if (!(value instanceof OnnxTensor)) {
                throw new IllegalStateException("Output is not a tensor");
            }
            FloatBuffer fb = ((OnnxTensor) value).getFloatBuffer();
            if (fb == null || fb.remaining() < 1) {
                throw new IllegalStateException("Empty fake_prob tensor");
            }
            float p = fb.get();
            if (Float.isNaN(p) || Float.isInfinite(p) || p < 0f || p > 1f) {
                throw new IllegalStateException("fake_prob outside [0,1]: " + p);
            }
            return p;
        } finally {
            if (output != null) {
                try { output.close(); } catch (Exception e) { Log.w(TAG, "close result", e); }
            }
            if (input != null) {
                try { input.close(); } catch (Exception e) { Log.w(TAG, "close tensor", e); }
            }
        }
    }

    private static float[] preprocess(Bitmap prev, Bitmap curr) {
        Bitmap ps = Bitmap.createScaledBitmap(prev, INPUT_SIZE, INPUT_SIZE, true);
        Bitmap cs = Bitmap.createScaledBitmap(curr, INPUT_SIZE, INPUT_SIZE, true);
        try {
            int count = INPUT_SIZE * INPUT_SIZE;
            int[] pp = new int[count];
            int[] cp = new int[count];
            ps.getPixels(pp, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE);
            cs.getPixels(cp, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE);

            float[] out = new float[6 * count];
            for (int i = 0; i < count; i++) {
                int p = pp[i];
                int c = cp[i];
                float pr = ((p >> 16) & 255) / 255f;
                float pg = ((p >> 8) & 255) / 255f;
                float pb = (p & 255) / 255f;
                float cr = ((c >> 16) & 255) / 255f;
                float cg = ((c >> 8) & 255) / 255f;
                float cb = (c & 255) / 255f;

                out[i] = (cr - MEAN[0]) / STD[0];
                out[count + i] = (cg - MEAN[1]) / STD[1];
                out[2 * count + i] = (cb - MEAN[2]) / STD[2];
                out[3 * count + i] = (Math.abs(cr - pr) - MEAN[3]) / STD[3];
                out[4 * count + i] = (Math.abs(cg - pg) - MEAN[4]) / STD[4];
                out[5 * count + i] = (Math.abs(cb - pb) - MEAN[5]) / STD[5];
            }
            return out;
        } finally {
            if (ps != prev && !ps.isRecycled()) ps.recycle();
            if (cs != curr && !cs.isRecycled()) cs.recycle();
        }
    }

    private static Rect largestFace(List<Face> faces) {
        if (faces == null || faces.isEmpty()) return null;
        Rect best = null;
        long bestArea = 0;
        for (Face f : faces) {
            Rect r = f.getBoundingBox();
            long area = (long) Math.max(0, r.width()) * Math.max(0, r.height());
            if (area > bestArea) {
                bestArea = area;
                best = new Rect(r);
            }
        }
        return best;
    }

    private static Rect expandedSquare(Rect face, int width, int height) {
        float cx = (face.left + face.right) / 2f;
        float cy = (face.top + face.bottom) / 2f;
        float side = Math.max(face.width(), face.height()) * (1f + 2f * MARGIN);
        int left = clamp(Math.round(cx - side / 2f), 0, width - 1);
        int top = clamp(Math.round(cy - side / 2f), 0, height - 1);
        int right = clamp(Math.round(cx + side / 2f), left + 1, width);
        int bottom = clamp(Math.round(cy + side / 2f), top + 1, height);
        return new Rect(left, top, right, bottom);
    }

    private static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }

    public void reset() {
        if (closed) return;
        try {
            executor.execute(this::clearInternal);
        } catch (Exception e) {
            Log.w(TAG, "Could not queue reset", e);
        }
    }

    private void clearInternal() {
        while (!frames.isEmpty()) frames.removeFirst().recycle();
        scores.clear();
        frameIndex = 0;
        finalResult = null;
        Log.d(TAG, "Frame queue and score accumulator reset");
    }

    private float meanScore() {
        if (scores.isEmpty()) return Float.NaN;
        float sum = 0f;
        for (Float score : scores) sum += score;
        return sum / scores.size();
    }

    private static DeepfakeResult pending(String message) {
        return new DeepfakeResult(Status.PENDING, Float.NaN, 0, message);
    }

    private void deliver(ResultCallback callback, DeepfakeResult result) {
        mainHandler.post(() -> {
            if (!closed) callback.onResult(result);
        });
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        try {
            executor.execute(() -> {
                while (!frames.isEmpty()) frames.removeFirst().recycle();
                scores.clear();
                finalResult = null;
                try { faceDetector.close(); } catch (Exception e) { Log.w(TAG, "close face detector", e); }
                if (session != null) {
                    try { session.close(); } catch (Exception e) { Log.w(TAG, "close session", e); }
                    session = null;
                }
                try { sessionOptions.close(); } catch (Exception e) { Log.w(TAG, "close session options", e); }
                modelLoaded = false;
            });
            executor.shutdown();
        } catch (Exception e) {
            Log.e(TAG, "Could not schedule worker cleanup", e);
        }
    }

    private static final class Frame {
        final long index;
        final Bitmap bitmap;

        Frame(long index, Bitmap source) {
            this.index = index;
            this.bitmap = source.copy(Bitmap.Config.ARGB_8888, false);
        }

        void recycle() {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
    }
}