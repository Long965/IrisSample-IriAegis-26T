package com.iritech.irissample.face;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Extract face embedding 512D using w600k_r50.onnx.
 *
 * Input:
 * - Aligned face bitmap: 112x112.
 * - RGB, NCHW, float32.
 * - Normalization: (pixel - 127.5) / 127.5.
 *
 * Output:
 * - 512-dimensional L2-normalized embedding.
 *
 * Model is streamed once from assets to context.getFilesDir() and loaded by file path
 * to avoid allocating ~166 MB on Java heap (preventing OutOfMemoryError).
 */
public final class R50EmbeddingHelper implements Face512EmbeddingExtractor {

    public static final String MODEL_NAME = "w600k_r50.onnx";
    public static final float DEFAULT_MATCH_THRESHOLD = 0.40f;

    private static final int IMAGE_SIZE = 112;
    private static final int EMBEDDING_SIZE = 512;
    private static final int INPUT_SIZE = 3 * IMAGE_SIZE * IMAGE_SIZE;
    private static final int COPY_BUFFER_BYTES = 64 * 1024;

    private final OrtEnvironment environment;
    private final OrtSession session;

    private final String inputName;
    private final String outputName;

    private boolean closed = false;

    /**
     * Initialize ONNX Runtime and load w600k_r50.onnx from internal filesDir.
     */
    public R50EmbeddingHelper(Context context) throws IOException, OrtException {
        if (context == null) {
            throw new IllegalArgumentException("Context must not be null");
        }

        Context appContext = context.getApplicationContext();
        File modelFile = ensureModelFile(appContext);

        environment = OrtEnvironment.getEnvironment();

        OrtSession createdSession;
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            createdSession = environment.createSession(modelFile.getAbsolutePath(), options);
        }

        session = createdSession;

        Set<String> inputNames = session.getInputNames();
        Set<String> outputNames = session.getOutputNames();

        if (inputNames.size() != 1 || outputNames.size() != 1) {
            session.close();
            throw new IllegalStateException("Unexpected ONNX model input/output count");
        }

        Iterator<String> inputIterator = inputNames.iterator();
        Iterator<String> outputIterator = outputNames.iterator();

        inputName = inputIterator.next();
        outputName = outputIterator.next();
    }

    /**
     * Copy w600k_r50.onnx from assets into app internal filesDir once, using a streaming
     * temp file so Java heap stays minimal and partial copies are never used.
     */
    private static synchronized File ensureModelFile(Context appContext) throws IOException {
        File targetFile = new File(appContext.getFilesDir(), MODEL_NAME);
        if (targetFile.isFile() && targetFile.length() > 0L) {
            return targetFile;
        }

        File tempFile = new File(appContext.getFilesDir(), MODEL_NAME + ".tmp");
        AssetManager assets = appContext.getAssets();
        try (InputStream inputStream = assets.open(MODEL_NAME);
             FileOutputStream outputStream = new FileOutputStream(tempFile)) {
            byte[] buffer = new byte[COPY_BUFFER_BYTES];
            int bytesRead;
            while ((bytesRead = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, bytesRead);
            }
            outputStream.getFD().sync();
        } catch (IOException e) {
            // Clean up incomplete temp file on failure
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
            throw e;
        }

        if (tempFile.length() == 0L) {
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
            throw new IOException("ONNX model file is empty: " + MODEL_NAME);
        }

        if (targetFile.exists() && !targetFile.delete()) {
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
            throw new IOException("Could not replace existing model file: " + targetFile);
        }

        if (!tempFile.renameTo(targetFile)) {
            //noinspection ResultOfMethodCallIgnored
            tempFile.delete();
            throw new IOException("Could not finalize model file: " + targetFile);
        }

        return targetFile;
    }

    /**
     * Extract a 512D embedding from an aligned 112x112 face.
     *
     * @param alignedFace face bitmap aligned using 5 landmarks
     * @return L2-normalized embedding with 512 dimensions
     */
    public synchronized float[] getFaceEmbedding(Bitmap alignedFace) throws OrtException {
        if (closed) {
            throw new IllegalStateException("R50EmbeddingHelper is already closed");
        }
        if (alignedFace == null) {
            throw new IllegalArgumentException("Face bitmap must not be null");
        }
        if (alignedFace.getWidth() != IMAGE_SIZE || alignedFace.getHeight() != IMAGE_SIZE) {
            throw new IllegalArgumentException(
                    "Expected aligned face size 112x112, received "
                            + alignedFace.getWidth() + "x" + alignedFace.getHeight());
        }

        float[] inputData = preprocessImage(alignedFace);

        try (OnnxTensor inputTensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(inputData),
                new long[]{1, 3, IMAGE_SIZE, IMAGE_SIZE}
        );
             OrtSession.Result result = session.run(Collections.singletonMap(inputName, inputTensor))) {

            Object outputValue = result.get(0).getValue();
            float[] embedding = flattenOutput(outputValue);

            if (embedding.length != EMBEDDING_SIZE) {
                throw new IllegalStateException(
                        "Expected 512D embedding but received " + embedding.length + " dimensions");
            }

            return l2Normalize(embedding);
        }
    }

    /**
     * Convert ARGB bitmap to RGB NCHW float32: (pixel - 127.5) / 127.5.
     */
    private static float[] preprocessImage(Bitmap bitmap) {
        int[] pixels = new int[IMAGE_SIZE * IMAGE_SIZE];
        bitmap.getPixels(pixels, 0, IMAGE_SIZE, 0, 0, IMAGE_SIZE, IMAGE_SIZE);

        float[] input = new float[INPUT_SIZE];
        int channelSize = IMAGE_SIZE * IMAGE_SIZE;

        for (int i = 0; i < pixels.length; i++) {
            int pixel = pixels[i];
            int red = (pixel >> 16) & 0xFF;
            int green = (pixel >> 8) & 0xFF;
            int blue = pixel & 0xFF;

            input[i] = (red - 127.5f) / 127.5f;
            input[channelSize + i] = (green - 127.5f) / 127.5f;
            input[2 * channelSize + i] = (blue - 127.5f) / 127.5f;
        }

        return input;
    }

    private static float[] flattenOutput(Object output) {
        List<Float> values = new ArrayList<>();
        collectFloatValues(output, values);
        float[] result = new float[values.size()];
        for (int i = 0; i < values.size(); i++) {
            result[i] = values.get(i);
        }
        return result;
    }

    private static void collectFloatValues(Object value, List<Float> output) {
        if (value == null) {
            throw new IllegalStateException("ONNX model returned null output");
        }
        if (value instanceof Number) {
            output.add(((Number) value).floatValue());
            return;
        }
        Class<?> valueClass = value.getClass();
        if (valueClass.isArray()) {
            int length = Array.getLength(value);
            for (int i = 0; i < length; i++) {
                collectFloatValues(Array.get(value, i), output);
            }
            return;
        }
        throw new IllegalStateException("Unsupported ONNX output type: " + valueClass.getName());
    }

    private static float[] l2Normalize(float[] embedding) {
        double sumSquares = 0.0;
        for (float value : embedding) {
            if (Float.isNaN(value) || Float.isInfinite(value)) {
                throw new IllegalStateException("Embedding contains invalid values");
            }
            sumSquares += (double) value * value;
        }
        double norm = Math.sqrt(sumSquares);
        if (norm < 1e-12 || Double.isNaN(norm) || Double.isInfinite(norm)) {
            throw new IllegalStateException("Invalid embedding norm");
        }
        float[] normalized = new float[embedding.length];
        for (int i = 0; i < embedding.length; i++) {
            normalized[i] = (float) (embedding[i] / norm);
        }
        return normalized;
    }

    @Override
    public int getEmbeddingDimension() {
        return EMBEDDING_SIZE;
    }

    @Override
    public String getModelKey() {
        return FaceModelConfig.MODEL_R50;
    }

    public String getModelName() {
        return MODEL_NAME;
    }

    @Override
    public synchronized void close() throws Exception {
        if (!closed) {
            session.close();
            closed = true;
        }
    }
}
