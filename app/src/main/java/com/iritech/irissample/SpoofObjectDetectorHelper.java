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

    private static final float SCORE_THRESHOLD = 0.45f;
    private static final int MIN_ANCHOR_INDEX = 14400;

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

    // Tái sử dụng buffer để tránh OutOfMemoryError / giật lag trên máy ảo
    private int[] pixels;
    private ByteBuffer inputBuffer;
    private float[][][] rawScores;
    private float[][][] rawBoxes;
    private Map<Integer, Object> outputMap;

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
            if (StreamSecurityHelper.isEmulator()) {
                options.setNumThreads(1);
                options.setUseXNNPACK(false); // Tránh crash native XNNPACK trên máy ảo x86/x86_64
                Log.w(TAG, "Đang chạy trên máy ảo -> đã tắt XNNPACK và đặt 1 thread");
            } else {
                options.setNumThreads(2);
            }

            tflite = new Interpreter(modelBuffer, options);

            Tensor inTensor = tflite.getInputTensor(0);
            int[] inShape = inTensor.shape();
            if (inShape.length == 4) {
                inputHeight = inShape[1];
                inputWidth = inShape[2];
            }
            isQuantizedInput = (inTensor.dataType() == DataType.UINT8);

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

            if (scoresIdx != -1 && boxesIdx != -1) {
                DataType scoreType = tflite.getOutputTensor(scoresIdx).dataType();
                DataType boxType = tflite.getOutputTensor(boxesIdx).dataType();
                if (scoreType != DataType.FLOAT32 || boxType != DataType.FLOAT32) {
                    Log.e(TAG, "Output tensor không phải FLOAT32: scores=" + scoreType + ", boxes=" + boxType);
                    isModelLoaded = false;
                    return;
                }

                // Cấp phát buffer 1 lần duy nhất
                pixels = new int[inputWidth * inputHeight];
                int bytesPerChannel = isQuantizedInput ? 1 : 4;
                inputBuffer = ByteBuffer.allocateDirect(inputWidth * inputHeight * 3 * bytesPerChannel);
                inputBuffer.order(ByteOrder.nativeOrder());

                rawScores = new float[1][numAnchors][numClasses];
                rawBoxes = new float[1][numAnchors][4];
                outputMap = new HashMap<>();
                outputMap.put(scoresIdx, rawScores);
                outputMap.put(boxesIdx, rawBoxes);

                isModelLoaded = true;
            }

            Log.d(TAG, String.format(
                    "EfficientDet-Lite0 sẵn sàng=%b! Input=%dx%d, Quantized=%b, Anchors=%d, Classes=%d",
                    isModelLoaded, inputWidth, inputHeight, isQuantizedInput, numAnchors, numClasses));
        } catch (Throwable t) {
            Log.e(TAG, "Lỗi nạp model EfficientDet-Lite0: " + t.getMessage(), t);
            isModelLoaded = false;
        }
    }

    private ByteBuffer loadModelFile(Context context) {
        try (AssetFileDescriptor fileDescriptor = context.getAssets().openFd(MODEL_FILE);
             FileInputStream inputStream = new FileInputStream(fileDescriptor.getFileDescriptor());
             FileChannel fileChannel = inputStream.getChannel()) {
            long startOffset = fileDescriptor.getStartOffset();
            long declaredLength = fileDescriptor.getDeclaredLength();
            return fileChannel.map(FileChannel.MapMode.READ_ONLY, startOffset, declaredLength);
        } catch (IOException e) {
            Log.w(TAG, "File model " + MODEL_FILE + " chưa được copy vào assets/ hoặc bị nén");
            return null;
        }
    }

    private static float sigmoid(float x) {
        return (float) (1.0 / (1.0 + Math.exp(-x)));
    }

    public synchronized DetectionResult detectSpoofObject(Bitmap frameBitmap) {
        if (!isModelLoaded || tflite == null || frameBitmap == null || frameBitmap.isRecycled()) {
            return new DetectionResult(false, "", 0f, null);
        }

        long startMs = SystemClock.uptimeMillis();
        try {
            Bitmap scaled = (frameBitmap.getWidth() == inputWidth && frameBitmap.getHeight() == inputHeight)
                    ? frameBitmap
                    : Bitmap.createScaledBitmap(frameBitmap, inputWidth, inputHeight, true);

            scaled.getPixels(pixels, 0, inputWidth, 0, 0, inputWidth, inputHeight);
            if (scaled != frameBitmap) {
                scaled.recycle();
            }

            inputBuffer.clear();
            if (isQuantizedInput) {
                for (int val : pixels) {
                    inputBuffer.put((byte) ((val >> 16) & 0xFF));
                    inputBuffer.put((byte) ((val >> 8) & 0xFF));
                    inputBuffer.put((byte) (val & 0xFF));
                }
            } else {
                for (int val : pixels) {
                    inputBuffer.putFloat((((val >> 16) & 0xFF) - 127.5f) / 127.5f);
                    inputBuffer.putFloat((((val >> 8) & 0xFF) - 127.5f) / 127.5f);
                    inputBuffer.putFloat(((val & 0xFF) - 127.5f) / 127.5f);
                }
            }
            inputBuffer.rewind();

            tflite.runForMultipleInputsOutputs(new Object[]{inputBuffer}, outputMap);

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
        } catch (Throwable t) {
            Log.e(TAG, "Lỗi chạy detectSpoofObject: " + t.getMessage(), t);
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
        outputMap = null;
        rawScores = null;
        rawBoxes = null;
        inputBuffer = null;
        pixels = null;
        isModelLoaded = false;
    }
}