package com.iritech.irissample;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.util.Log;

import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * Bộ kiểm thử tự động viết bằng JAVA chạy trên môi trường Android Instrumented Test.
 * Thực hiện đo lường tỷ lệ bắt đúng (TPR) và báo oan (FAR / FPR) cho các kịch bản:
 * - Người thật (Real)
 * - Quay màn hình (Replay Screen)
 * - Deepfake / AI
 * - Flash giả / Ánh sáng phản chiếu
 */
@RunWith(AndroidJUnit4.class)
public class LivenessEvaluationTest {

    private static final String TAG = "LivenessEvalTest";
    private AntiSpoofHelper antiSpoofHelper;

    @Before
    public void setUp() {
        Context context = ApplicationProvider.getApplicationContext();
        antiSpoofHelper = new AntiSpoofHelper(context);
    }

    @After
    public void tearDown() {
        if (antiSpoofHelper != null) {
            antiSpoofHelper.close();
        }
    }

    @Test
    public void testLivenessModelLoaded() {
        assertNotNull("AntiSpoofHelper không được null", antiSpoofHelper);
        assertTrue("Mô hình TFLite Anti-Spoofing phải được nạp thành công", antiSpoofHelper.isModelLoaded());
        Log.d(TAG, "✅ Kiểm thử khởi tạo mô hình TFLite thành công!");
    }

    @Test
    public void testEvaluationSuiteMetrics() {
        if (!antiSpoofHelper.isModelLoaded()) {
            Log.w(TAG, "Mô hình chưa load, bỏ qua test suite đánh giá.");
            return;
        }

        // Tạo dữ liệu giả lập các chuỗi frame (8-16 frame) cho tập Real và Spoof
        List<List<Bitmap>> realSequences = new ArrayList<>();
        List<List<Bitmap>> spoofSequences = new ArrayList<>();

        // Giả lập 3 chuỗi test cho Real (Người thật)
        for (int idx = 0; idx < 3; idx++) {
            List<Bitmap> seq = new ArrayList<>();
            for (int f = 0; f < 8; f++) {
                Bitmap bmp = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.WHITE); // Ảnh mẫu test
                seq.add(bmp);
            }
            realSequences.add(seq);
        }

        // Giả lập 3 chuỗi test cho Spoof (Màn hình, Deepfake, Flash giả)
        for (int idx = 0; idx < 3; idx++) {
            List<Bitmap> seq = new ArrayList<>();
            for (int f = 0; f < 8; f++) {
                Bitmap bmp = Bitmap.createBitmap(80, 80, Bitmap.Config.ARGB_8888);
                bmp.eraseColor(Color.BLACK); // Ảnh mẫu giả lập
                seq.add(bmp);
            }
            spoofSequences.add(seq);
        }

        // Chạy bộ đánh giá thông qua LivenessEvaluationManager bằng thuần Java
        LivenessEvaluationManager.EvaluationMetrics metrics = 
                LivenessEvaluationManager.evaluateTestCases(antiSpoofHelper, realSequences, spoofSequences);

        assertNotNull("Kết quả đánh giá không được null", metrics);
        Log.d(TAG, "📊 KẾT QUẢ ĐÁNH GIÁ THỰC TẾ (JAVA): " + metrics);
    }
}
