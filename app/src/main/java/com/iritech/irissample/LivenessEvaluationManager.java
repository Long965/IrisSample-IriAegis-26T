package com.iritech.irissample;

import android.graphics.Bitmap;
import android.util.Log;

import androidx.annotation.NonNull;

import java.util.List;
import java.util.Locale;

/**
 * Quản lý kiểm thử thực tế và đo lường tỷ lệ TPR (True Positive Rate) và FAR (False Acceptance Rate)
 * cho hệ thống chống giả mạo khuôn mặt (Passive Liveness).
 */
public class LivenessEvaluationManager {

    private static final String TAG = "LivenessEvalManager";

    public static class EvaluationMetrics {
        private final int totalReal;
        private final int correctReal; // True Positive (TP)
        private final int totalSpoof;
        private final int falseAcceptance; // False Positive / FAR (Spoof bị nhận nhầm là Real)
        private final float tpr;
        private final float far;

        public EvaluationMetrics(int totalReal, int correctReal, int totalSpoof, int falseAcceptance) {
            this.totalReal = totalReal;
            this.correctReal = correctReal;
            this.totalSpoof = totalSpoof;
            this.falseAcceptance = falseAcceptance;
            this.tpr = totalReal > 0 ? ((float) correctReal / totalReal) * 100.0f : 0.0f;
            this.far = totalSpoof > 0 ? ((float) falseAcceptance / totalSpoof) * 100.0f : 0.0f;
        }

        public float getTpr() { return tpr; }
        public float getFar() { return far; }

        @NonNull
        @Override
        public String toString() {
            return String.format(Locale.US, "Evaluation Report -> Total Real: %d (Correct TP: %d), Total Spoof: %d (False Accept FAR: %d) | TPR: %.2f%%, FAR: %.2f%%",
                    totalReal, correctReal, totalSpoof, falseAcceptance, tpr, far);
        }
    }

    /**
     * Chạy kiểm thử hàng loạt trên tập test chuỗi frame cho từng kịch bản.
     * @param antiSpoofHelper Helper kiểm tra liveness
     * @param realSequences Danh sách các chuỗi frame người thật (mỗi phần tử là một danh sách 8-16 frame)
     * @param spoofSequences Danh sách các chuỗi frame giả mạo (quay màn hình, deepfake, flash giả)
     */
    public static EvaluationMetrics evaluateTestCases(AntiSpoofHelper antiSpoofHelper,
                                                      List<List<Bitmap>> realSequences,
                                                      List<List<Bitmap>> spoofSequences) {
        if (antiSpoofHelper == null || !antiSpoofHelper.isModelLoaded()) {
            Log.w(TAG, "AntiSpoofHelper chưa sẵn sàng hoặc chưa load model.");
            return new EvaluationMetrics(0, 0, 0, 0);
        }

        int countReal = 0;
        int correctReal = 0;
        int countSpoof = 0;
        int falseAcceptance = 0;

        Log.d(TAG, "==================================================");
        Log.d(TAG, "       BẮT ĐẦU CHẠY BỘ TEST THỰC TẾ LIVENESS       ");
        Log.d(TAG, "==================================================");

        // 1. Đánh giá tập Real (Người thật)
        if (realSequences != null) {
            for (List<Bitmap> sequence : realSequences) {
                countReal++;
                AntiSpoofHelper.AntiSpoofResult result = antiSpoofHelper.classifyFaceSequence(sequence);
                if (result.isReal()) {
                    correctReal++;
                }
            }
        }

        // 2. Đánh giá tập Spoof (Giả mạo: màn hình, deepfake, flash giả)
        if (spoofSequences != null) {
            for (List<Bitmap> sequence : spoofSequences) {
                countSpoof++;
                AntiSpoofHelper.AntiSpoofResult result = antiSpoofHelper.classifyFaceSequence(sequence);
                if (result.isReal()) {
                    falseAcceptance++; // Giả mạo bị nhận nhầm là người thật (FAR)
                }
            }
        }

        EvaluationMetrics metrics = new EvaluationMetrics(countReal, correctReal, countSpoof, falseAcceptance);
        Log.d(TAG, metrics.toString());
        Log.d(TAG, "==================================================");

        return metrics;
    }
}
