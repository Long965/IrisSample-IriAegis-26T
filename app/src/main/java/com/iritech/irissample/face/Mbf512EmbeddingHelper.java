
package com.iritech.irissample.face;

import android.content.Context;
import android.content.res.AssetManager;
import android.graphics.Bitmap;

import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtSession;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Array;
import java.nio.FloatBuffer;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.ArrayList;
import java.util.Set;

/**
 * Extract face embedding 512D using w600k_mbf.onnx.
 *
 * Input:
 * - Aligned face bitmap: 112x112.
 * - RGB, NCHW, float32.
 * - Normalization: (pixel - 127.5) / 127.5.
 *
 * Output:
 * - 512-dimensional L2-normalized embedding.
 *
 * This class is independent of MobileFaceNet 192D.
 */
public final class Mbf512EmbeddingHelper implements Face512EmbeddingExtractor {

    private static final String MODEL_NAME = "w600k_mbf.onnx";

    private static final int IMAGE_SIZE = 112;
    private static final int EMBEDDING_SIZE = 512;

    private static final int INPUT_SIZE =
            3 * IMAGE_SIZE * IMAGE_SIZE;

    private final OrtEnvironment environment;
    private final OrtSession session;

    private final String inputName;
    private final String outputName;

    private boolean closed = false;

    /**
     * Initialize ONNX Runtime and load model from assets.
     */
    public Mbf512EmbeddingHelper(Context context)
            throws IOException, ai.onnxruntime.OrtException {

        if (context == null) {
            throw new IllegalArgumentException(
                    "Context must not be null"
            );
        }

        Context appContext = context.getApplicationContext();

        byte[] modelBytes = loadModel(
                appContext.getAssets()
        );

        environment = OrtEnvironment.getEnvironment();

        OrtSession createdSession;

        try (OrtSession.SessionOptions options =
                     new OrtSession.SessionOptions()) {

            createdSession = environment.createSession(
                    modelBytes,
                    options
            );
        }

        session = createdSession;

        Set<String> inputNames = session.getInputNames();
        Set<String> outputNames = session.getOutputNames();

        if (inputNames.size() != 1 || outputNames.size() != 1) {
            session.close();

            throw new IllegalStateException(
                    "Unexpected ONNX model input/output count"
            );
        }

        Iterator<String> inputIterator = inputNames.iterator();
        Iterator<String> outputIterator = outputNames.iterator();

        inputName = inputIterator.next();
        outputName = outputIterator.next();
    }

    /**
     * Load ONNX model from app/src/main/assets.
     */
    private static byte[] loadModel(AssetManager assets)
            throws IOException {

        try (InputStream inputStream =
                     assets.open(MODEL_NAME);
             ByteArrayOutputStream outputStream =
                     new ByteArrayOutputStream()) {

            byte[] buffer = new byte[16 * 1024];
            int length;

            while ((length = inputStream.read(buffer)) != -1) {
                outputStream.write(buffer, 0, length);
            }

            byte[] modelBytes = outputStream.toByteArray();

            if (modelBytes.length == 0) {
                throw new IOException(
                        "ONNX model file is empty"
                );
            }

            return modelBytes;
        }
    }

    /**
     * Extract a 512D embedding from an aligned 112x112 face.
     *
     * @param alignedFace face bitmap aligned using 5 landmarks
     * @return L2-normalized embedding with 512 dimensions
     */
    public synchronized float[] getFaceEmbedding(
            Bitmap alignedFace
    ) throws ai.onnxruntime.OrtException {

        if (closed) {
            throw new IllegalStateException(
                    "Mbf512EmbeddingHelper is already closed"
            );
        }

        if (alignedFace == null) {
            throw new IllegalArgumentException(
                    "Face bitmap must not be null"
            );
        }

        if (alignedFace.getWidth() != IMAGE_SIZE
                || alignedFace.getHeight() != IMAGE_SIZE) {

            throw new IllegalArgumentException(
                    "Expected aligned face size 112x112, received "
                            + alignedFace.getWidth()
                            + "x"
                            + alignedFace.getHeight()
            );
        }

        float[] inputData = preprocessImage(alignedFace);

        try (OnnxTensor inputTensor = OnnxTensor.createTensor(
                environment,
                FloatBuffer.wrap(inputData),
                new long[]{1, 3, IMAGE_SIZE, IMAGE_SIZE}
        );
             OrtSession.Result result = session.run(
                     Collections.singletonMap(
                             inputName,
                             inputTensor
                     )
             )) {

            Object outputValue = result.get(0).getValue();

            float[] embedding = flattenOutput(outputValue);

            if (embedding.length != EMBEDDING_SIZE) {
                throw new IllegalStateException(
                        "Expected 512D embedding but received "
                                + embedding.length
                                + " dimensions"
                );
            }

            return l2Normalize(embedding);
        }
    }

    /**
     * Convert ARGB bitmap to RGB NCHW float32.
     *
     * Normalization:
     * (pixel - 127.5) / 127.5
     *
     * Layout:
     * [1, 3, 112, 112]
     */
    private static float[] preprocessImage(Bitmap bitmap) {

        int[] pixels = new int[IMAGE_SIZE * IMAGE_SIZE];

        bitmap.getPixels(
                pixels,
                0,
                IMAGE_SIZE,
                0,
                0,
                IMAGE_SIZE,
                IMAGE_SIZE
        );

        float[] input = new float[INPUT_SIZE];

        int channelSize = IMAGE_SIZE * IMAGE_SIZE;

        for (int i = 0; i < pixels.length; i++) {

            int pixel = pixels[i];

            int red = (pixel >> 16) & 0xFF;
            int green = (pixel >> 8) & 0xFF;
            int blue = pixel & 0xFF;

            input[i] =
                    (red - 127.5f) / 127.5f;

            input[channelSize + i] =
                    (green - 127.5f) / 127.5f;

            input[2 * channelSize + i] =
                    (blue - 127.5f) / 127.5f;
        }

        return input;
    }

    /**
     * Flatten ONNX output such as float[][] or float[].
     */
    private static float[] flattenOutput(Object output) {

        List<Float> values = new ArrayList<>();

        collectFloatValues(output, values);

        float[] result = new float[values.size()];

        for (int i = 0; i < values.size(); i++) {
            result[i] = values.get(i);
        }

        return result;
    }

    private static void collectFloatValues(
            Object value,
            List<Float> output
    ) {

        if (value == null) {
            throw new IllegalStateException(
                    "ONNX model returned null output"
            );
        }

        if (value instanceof Number) {

            output.add(((Number) value).floatValue());
            return;
        }

        Class<?> valueClass = value.getClass();

        if (valueClass.isArray()) {

            int length = Array.getLength(value);

            for (int i = 0; i < length; i++) {
                collectFloatValues(
                        Array.get(value, i),
                        output
                );
            }

            return;
        }

        throw new IllegalStateException(
                "Unsupported ONNX output type: "
                        + valueClass.getName()
        );
    }

    /**
     * L2 normalization.
     */
    private static float[] l2Normalize(float[] embedding) {

        double sumSquares = 0.0;

        for (float value : embedding) {

            if (Float.isNaN(value)
                    || Float.isInfinite(value)) {

                throw new IllegalStateException(
                        "Embedding contains invalid values"
                );
            }

            sumSquares += (double) value * value;
        }

        double norm = Math.sqrt(sumSquares);

        if (norm < 1e-12 || Double.isNaN(norm)
                || Double.isInfinite(norm)) {

            throw new IllegalStateException(
                    "Invalid embedding norm"
            );
        }

        float[] normalized = new float[embedding.length];

        for (int i = 0; i < embedding.length; i++) {
            normalized[i] = (float) (embedding[i] / norm);
        }

        return normalized;
    }

    /**
     * Returns the output embedding dimension.
     */
    public int getEmbeddingDimension() {
        return EMBEDDING_SIZE;
    }

    @Override
    public String getModelKey() {
        return FaceModelConfig.MODEL_MBF;
    }

    /**
     * Release ONNX session resources.
     *
     * Do not close the shared OrtEnvironment here.
     */
    @Override
    public synchronized void close() throws Exception {

        if (!closed) {
            session.close();
            closed = true;
        }
    }
}
