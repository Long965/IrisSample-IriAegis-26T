package com.iritech.irissample;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.Log;

import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.Tensor;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;


public class SpoofObjectDetectorHelper {

    private static final String TAG = "SpoofObjectDetector";
    public static final String MODEL_FILE = "efficientdet_lite0.tflite";

    // Ngưỡng xác suất sau Sigmoid tối thiểu để báo động
    private static final float SCORE_THRESHOLD = 0.45f;

    // Bỏ qua 14.400 anchor stride-8 đầu tiên (vật thể quá nhỏ ở xa hậu cảnh) để tránh báo nhầm
    private static final int MIN_ANCHOR_INDEX = 14400;

    // 4 Class ID chuẩn COCO 90-class (0-indexed) của MediaPipe EfficientDet-Lite0
    private static final int[] FORBIDDEN_IDS = {71, 72, 76, 83};
    private static final String[] FORBIDDEN_NAMES = {"tv", "laptop", "cell phone", "book"};

    private Interpreter tflite;
    private boolean isModelLoaded = false;
    private int inputWidth = 320;
    private int inputHeight = 320;
    private boolean isQuantizedInput = true;

    private int scoresIdx = -1;
    private int boxesIdx = -1;
    private int numAnchors = 19206;
    private int numClasses = 90;

    public static class DetectionResult {
        public final boolean detected;
        public final String label;
        public final float score;
        public final RectF boundingBox;

        public DetectionResult(boolean detected, String label, float score, RectF boundingBox) {
            this.detected = detected;
            this.label = label;
            this.score = score;
            this.boundingBox = boundingBox;
        }
    }

    public SpoofObjectDetectorHelper(Context context) {
        try {
            ByteBuffer modelBuffer = loadModelFile(context);
            if (modelBuffer == null) {
                Log.w(TAG, "Chưa tìm thấy file " + MODEL_FILE + " trong assets/");
                return;
            }

            Interpreter.Options options = new Interpreter.Options();
            options.setNumThreads(2);
            tflite = new Interpreter(modelBuffer, options);

            // 1. Đọc Input Tensor
            Tensor inTensor = tflite.getInputTensor(0);
            int[] inShape = inTensor.shape(); // [1, 320, 320, 3]
            if (inShape.length == 4) {
                inputHeight = inShape[1];
                inputWidth = inShape[2];
            }
            isQuantizedInput = (inTensor.dataType() == DataType.UINT8);

            // 2. Tự động nhận diện 2 Output Tensors: [1, 19206, 90] và [1, 19206, 4]
            int outCount = tflite.getOutputTensorCount();
            for (int i = 0; i < outCount; i++) {
                Tensor t = tflite.getOutputTensor(i);
                int[] shape = t.shape();
                Log.d(TAG, String.format("Output[%d]: name=%s, shape=%s, type=%s",
                        i, t.name(), Arrays.toString(shape), t.dataType()));

                if (shape.length == 3) {
                    if (shape[2] == 4) {
                        boxesIdx = i;
                        numAnchors = shape[1];
                    } else if (shape[2] >= 80) {
                        scoresIdx = i;
                        numAnchors = shape[1];
                        numClasses = shape[2];
                    }
                }
            }

            isModelLoaded = (scoresIdx != -1 && boxesIdx != -1);
            Log.d(TAG, String.format(
                    "EfficientDet-Lite0 sẵn sàng=%b! Input=%dx%d, Quantized=%b, Anchors=%d, Classes=%d",
                    isModelLoaded, inputWidth, inputHeight, isQuantizedInput, numAnchors, numClasses));
        } catch (Exception e) {
            Log.e(TAG, "Lỗi nạp model EfficientDet-Lite0: " + e.getMessage(), e);
            isModelLoaded = false;
        }
    }

    private ByteBuffer loadModelFile(Context context) {
        try (AssetFileDescriptor fd = context.getAssets().openFd(MODEL_FILE);
             FileInputStream fis = new FileInputStream(fd.getFileDescriptor())) {
            FileChannel fc = fis.getChannel();
            return fc.map(FileChannel.MapMode.READ_ONLY, fd.getStartOffset(), fd.getDeclaredLength());
        } catch (IOException e) {
            return null;
        }
    }

    private static float sigmoid(float x) {
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }

    /**
     * Quét khung hình tìm thiết bị điện tử / vật thể gian lận.
     */
    public synchronized DetectionResult detectSpoofObject(Bitmap frameBitmap) {
        if (!isModelLoaded || tflite == null || frameBitmap == null) {
            return new DetectionResult(false, "", 0f, null);
        }

        long startMs = SystemClock.uptimeMillis();
        try {
            Bitmap scaled = Bitmap.createScaledBitmap(frameBitmap, inputWidth, inputHeight, true);
            int[] pixels = new int[inputWidth * inputHeight];
            scaled.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight);
            if (scaled != frameBitmap) {
                scaled.recycle();
            }

            ByteBuffer inputBuffer;
            if (isQuantizedInput) {
                inputBuffer = ByteBuffer.allocateDirect(inputWidth * inputHeight * 3);
                inputBuffer.order(ByteOrder.nativeOrder());
                for (int val : pixels) {
                    inputBuffer.put((byte) ((val >> 16) & 0xFF)); // R
                    inputBuffer.put((byte) ((val >> 8) & 0xFF));  // G
                    inputBuffer.put((byte) (val & 0xFF));         // B
                }
            } else {
                inputBuffer = ByteBuffer.allocateDirect(inputWidth * inputHeight * 3 * 4);
                inputBuffer.order(ByteOrder.nativeOrder());
                for (int val : pixels) {
                    inputBuffer.putFloat((((val >> 16) & 0xFF) - 127.5f) / 127.5f);
                    inputBuffer.putFloat((((val >> 8) & 0xFF) - 127.5f) / 127.5f);
                    inputBuffer.putFloat(((val & 0xFF) - 127.5f) / 127.5f);
                }
            }
            inputBuffer.rewind();

            float[][][] rawScores = new float[1][numAnchors][numClasses];
            float[][][] rawBoxes  = new float[1][numAnchors][4];

            Map<Integer, Object> outputMap = new HashMap<>();
            outputMap.put(scoresIdx, rawScores);
            outputMap.put(boxesIdx, rawBoxes);

            tflite.runForMultipleInputsOutputs(new Object[]{inputBuffer}, outputMap);

            // Kiểm tra xem output là raw logits (có số âm) hay đã qua sigmoid ([0..1])
            boolean isLogit = false;
            for (int c = 0; c < Math.min(10, numClasses); c++) {
                float v = rawScores[0][0][c];
                if (v < 0f || v > 1f) {
                    isLogit = true;
                    break;
                }
            }

            int startAnchor = (numAnchors > MIN_ANCHOR_INDEX) ? MIN_ANCHOR_INDEX : 0;
            float bestScore = 0f;
            String bestLabel = "";

            for (int a = startAnchor; a < numAnchors; a++) {
                float[] anchorScores = rawScores[0][a];
                for (int k = 0; k < FORBIDDEN_IDS.length; k++) {
                    int cid = FORBIDDEN_IDS[k];
                    if (cid >= numClasses) continue;

                    float raw = anchorScores[cid];
                    // Tối ưu tốc độ: nếu là logit < -0.5 thì sigmoid chắc chắn < 0.37 -> bỏ qua nhanh
                    if (isLogit && raw < -0.5f) continue;

                    float prob = isLogit ? sigmoid(raw) : raw;
                    if (prob > bestScore) {
                        bestScore = prob;
                        bestLabel = FORBIDDEN_NAMES[k];
                    }
                }
            }

            long elapsedMs = SystemClock.uptimeMillis() - startMs;

            if (bestScore >= SCORE_THRESHOLD) {
                Log.d(TAG, String.format("Phát hiện [%s] score=%.2f (%dms)", bestLabel, bestScore, elapsedMs));
                return new DetectionResult(true, bestLabel, bestScore, null);
            }

            return new DetectionResult(false, "", bestScore, null);
        } catch (Exception e) {
            Log.e(TAG, "Lỗi chạy detectSpoofObject: " + e.getMessage());
            return new DetectionResult(false, "", 0f, null);
        }
    }

    public boolean isModelLoaded() {
        return isModelLoaded;
    }

    public synchronized void close() {
        if (tflite != null) {
            tflite.close();
            tflite = null;
        }
        isModelLoaded = false;
    }
}