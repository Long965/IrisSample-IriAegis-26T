package com.iritech.irissample.face;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.IOException;

import ai.onnxruntime.OrtException;

/**
 * Active 512D model selector ("mbf" vs "r50").
 * Ensures only one ONNX OrtSession is active at a time and keeps thresholds isolated.
 */
public final class FaceModelConfig {
    public static final String MODEL_MBF = "mbf";
    public static final String MODEL_R50 = "r50";

    private static final String PREFS_NAME = "face_model_config";
    private static final String KEY_ACTIVE_512_MODEL = "active_512_model";

    private FaceModelConfig() {}

    public static String getActiveModel(Context context) {
        // offline ưu tiên mặc định model r50
        // if (context == null) return MODEL_MBF;
        if (context == null) return MODEL_R50;
        SharedPreferences prefs = context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        // String value = prefs.getString(KEY_ACTIVE_512_MODEL, MODEL_MBF);
        String value = prefs.getString(KEY_ACTIVE_512_MODEL, MODEL_R50);
        return MODEL_R50.equals(value) ? MODEL_R50 : MODEL_MBF;
    }

    public static boolean isR50Active(Context context) {
        return MODEL_R50.equals(getActiveModel(context));
    }

    public static void setActiveModel(Context context, String modelKey) {
        if (context == null) return;
        String normalized = MODEL_R50.equals(modelKey) ? MODEL_R50 : MODEL_MBF;
        context.getApplicationContext()
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_ACTIVE_512_MODEL, normalized)
                .apply();
    }

    public static double getMatchThreshold(Context context) {
        return isR50Active(context)
                ? R50EmbeddingHelper.DEFAULT_MATCH_THRESHOLD
                : 0.40;
    }

    public static Face512EmbeddingExtractor createActiveExtractor(Context context)
            throws IOException, OrtException {
        if (isR50Active(context)) {
            return new R50EmbeddingHelper(context.getApplicationContext());
        }
        return new Mbf512EmbeddingHelper(context.getApplicationContext());
    }
}
