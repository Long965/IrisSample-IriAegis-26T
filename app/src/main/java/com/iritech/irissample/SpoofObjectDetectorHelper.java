package com.iritech.irissample;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import org.tensorflow.lite.DataType;
import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.Tensor;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;
import java.util.Arrays;
import java.util.Collections;
import java.util.Map;

/** Adapted from Long965 task1.3 for the bundled EfficientDet model only.
 * Call on the single camera worker. No detector state is shared across activities. */
final class SpoofObjectDetectorHelper implements AutoCloseable {
    private static final int SIZE = 320;
    private final Interpreter interpreter;
    private final int[] pixels = new int[SIZE * SIZE];
    private final ByteBuffer input = direct(SIZE * SIZE * 3);
    private final ByteBuffer scores = direct(ObjectScores.ANCHORS * ObjectScores.CLASSES * 4);
    // TFLite permits requesting a subset of outputs. Boxes are unused.
    private final Map<Integer, Object> outputs = Collections.singletonMap(0, scores);
    private final Object[] inputs = {input};

    private static ByteBuffer direct(int size) {
        return ByteBuffer.allocateDirect(size).order(ByteOrder.nativeOrder());
    }

    SpoofObjectDetectorHelper(Context context) {
        ByteBuffer model;
        try (AssetFileDescriptor fd = context.getAssets().openFd("efficientdet_lite0.tflite");
             FileInputStream stream = fd.createInputStream()) {
            model = stream.getChannel().map(FileChannel.MapMode.READ_ONLY,
                    fd.getStartOffset(), fd.getDeclaredLength());
        } catch (IOException e) {
            throw new IllegalStateException("Cannot load EfficientDet", e);
        }
        interpreter = new Interpreter(model, new Interpreter.Options().setNumThreads(2));
        boolean valid = false;
        try {
            Tensor in = interpreter.getInputTensor(0);
            Tensor out = interpreter.getOutputTensor(0);
            valid = in.dataType() == DataType.UINT8 && out.dataType() == DataType.FLOAT32
                    && Arrays.equals(in.shape(), new int[]{1, SIZE, SIZE, 3})
                    && Arrays.equals(out.shape(), new int[]{1, ObjectScores.ANCHORS, ObjectScores.CLASSES});
            if (!valid) throw new IllegalStateException("Unexpected EfficientDet model");
        } finally {
            if (!valid) interpreter.close();
        }
    }

    /** Returns null only after a successful clear scan. Failures propagate to the activity. */
    String detectSpoofObject(Bitmap frame) {
        Bitmap scaled = Bitmap.createScaledBitmap(frame, SIZE, SIZE, true);
        try {
            scaled.getPixels(pixels, 0, SIZE, 0, 0, SIZE, SIZE);
        } finally {
            if (scaled != frame) scaled.recycle();
        }
        input.clear();
        for (int pixel : pixels) {
            input.put((byte)(pixel >> 16)).put((byte)(pixel >> 8)).put((byte)pixel);
        }
        input.rewind();
        scores.clear();
        interpreter.runForMultipleInputsOutputs(inputs, outputs);
        scores.rewind();
        return ObjectScores.find(scores);
    }

    @Override public void close() { interpreter.close(); }
}
