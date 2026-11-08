package com.iritech.irissample;

import android.content.Context;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.util.Log;

import org.tensorflow.lite.Interpreter;
import org.tensorflow.lite.DataType;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import java.util.Arrays;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.channels.FileChannel;

public class FaceMatchHelper {
    private static final String TAG = "FaceMatchHelper";

    // ĐÃ SỬA: Đổi tên file trùng khớp 100% với file tải từ GitHub về
    private static final String MODEL_FILE = "mobile_face_net.tflite";

    // Model MobileFaceNet yêu cầu ảnh đầu vào kích thước 112x112 pixel
    private static final int INPUT_IMAGE_SIZE = 112;

    private volatile Interpreter tflite;
    private final ByteBuffer imgData = ByteBuffer.allocateDirect(INPUT_IMAGE_SIZE * INPUT_IMAGE_SIZE * 3 * 4)
            .order(ByteOrder.nativeOrder());
    private final int[] intValues = new int[INPUT_IMAGE_SIZE * INPUT_IMAGE_SIZE];
    private final float[][] outputResult = new float[1][192];
    private long lastInferenceNanos;

    private final boolean shared;
    private static volatile FaceMatchHelper sharedInstance;

    public static FaceMatchHelper getInstance(Context context) {
        FaceMatchHelper h = sharedInstance;
        if (h == null || !h.isReady()) {
            synchronized (FaceMatchHelper.class) {
                h = sharedInstance;
                if (h == null || !h.isReady()) {
                    h = new FaceMatchHelper(context.getApplicationContext(), true);
                    sharedInstance = h;
                }
            }
        }
        return h;
    }

    public static synchronized void releaseShared() {
        FaceMatchHelper h = sharedInstance;
        sharedInstance = null;
        if (h != null) {
            h.closeInternal();
        }
    }

    public FaceMatchHelper(Context context) {
        this(context.getApplicationContext(), false);
    }

    private FaceMatchHelper(Context context, boolean shared) {
        this.shared = shared;
        try {
            tflite = new Interpreter(loadModelFile(context), new Interpreter.Options().setNumThreads(2));
            if (!Arrays.equals(tflite.getInputTensor(0).shape(), new int[]{1,112,112,3})
                    || !Arrays.equals(tflite.getOutputTensor(0).shape(), new int[]{1,192})
                    || tflite.getInputTensor(0).dataType() != DataType.FLOAT32
                    || tflite.getOutputTensor(0).dataType() != DataType.FLOAT32) {
                throw new IllegalStateException("MobileFaceNet tensor contract must be float32 [1,112,112,3] -> [1,192]");
            }
            Log.d(TAG, "TFLite Model loaded successfully.");
        } catch (Exception e) {
            closeInternal();
            Log.e(TAG, "Error loading TFLite model: " + e.getLocalizedMessage());
        }
    }

    // Đọc file model từ thư mục assets
    private ByteBuffer loadModelFile(Context context) throws IOException {
        try (AssetFileDescriptor descriptor = context.getAssets().openFd(MODEL_FILE);
             FileInputStream stream = new FileInputStream(descriptor.getFileDescriptor());
             FileChannel channel = stream.getChannel()) {
            return channel.map(FileChannel.MapMode.READ_ONLY, descriptor.getStartOffset(), descriptor.getDeclaredLength());
        }
    }

    public boolean isReady() {
        return tflite != null;
    }

    /**
     * Trích xuất khuôn mặt thành mảng Vector 192 số đặc trưng (Embedding)
     */
    public synchronized float[] getFaceEmbedding(Bitmap bitmap) {
        if (tflite == null || bitmap == null || bitmap.isRecycled()) {
            Log.e(TAG, "TFLite Interpreter is null. Cannot extract embedding.");
            return null;
        }

        // 1. Resize ảnh khuôn mặt về chuẩn 112x112 của bộ model AI
        Bitmap scaledBitmap = Bitmap.createScaledBitmap(bitmap, INPUT_IMAGE_SIZE, INPUT_IMAGE_SIZE, true);

        // 2. Chuyển đổi Bitmap thành ByteBuffer (Định dạng Float 32bit, gồm 3 kênh màu R, G, B)
        // 1 ảnh * 112 rộng * 112 cao * 3 kênh màu * 4 bytes (độ rộng kiểu float)
        try {
            scaledBitmap.getPixels(intValues, 0, scaledBitmap.getWidth(), 0, 0, scaledBitmap.getWidth(), scaledBitmap.getHeight());

            // ĐÃ SỬA: Viết lại đoạn bóc tách và chuẩn hóa màu sắc rõ ràng để tránh lỗi cú pháp toán học
            imgData.rewind();
            for (int i = 0; i < INPUT_IMAGE_SIZE * INPUT_IMAGE_SIZE; ++i) {
                final int val = intValues[i];

                // Tách các kênh màu Red, Green, Blue và đưa về khoảng [-1.0, 1.0]
                float r = (((val >> 16) & 0xFF) - 127.5f) / 128.0f;
                float g = (((val >> 8) & 0xFF) - 127.5f) / 128.0f;
                float b = ((val & 0xFF) - 127.5f) / 128.0f;

                // Nạp tuần tự vào ByteBuffer đầu vào của AI
                imgData.putFloat(r);
                imgData.putFloat(g);
                imgData.putFloat(b);
            }

            // 3. Khai báo mảng chứa kết quả đầu ra (MobileFaceNet trả về mảng dạng 1 dòng x 192 cột số đặc trưng)

            // 4. Chạy AI để tiến hành trích xuất đặc trưng khuôn mặt
            imgData.rewind();
            tflite.run(imgData, outputResult);
            Long nativeTime = tflite.getLastNativeInferenceDurationNanoseconds();
            lastInferenceNanos = nativeTime == null ? 0L : nativeTime;
            return FaceSimilarityCalculator.isValidEmbedding(outputResult[0]) ? outputResult[0].clone() : null;
        } finally {
            if (scaledBitmap != bitmap) scaledBitmap.recycle();
        }
    }

    /**
     * So sánh khoảng cách hình học (Cosine Similarity) giữa 2 mảng vector khuôn mặt
     * Trả về true nếu độ tương đồng cao hơn ngưỡng (Thường là 0.75 - 0.80 cho MobileFaceNet)
     */
    public boolean compareFaces(float[] embedding1, float[] embedding2) {
        return FaceSimilarityCalculator.isMatch(embedding1, embedding2);
    }

    public synchronized long getLastInferenceNanos() { return lastInferenceNanos; }

    public void close() {
        if (shared) {
            return; // Instance dùng chung, không đóng từ từng Activity.
        }
        closeInternal();
    }

    private synchronized void closeInternal() {
        if (tflite != null) {
            tflite.close();
            tflite = null;
        }
    }
}
