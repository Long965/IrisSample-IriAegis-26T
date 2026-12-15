package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * ScoreLogger: Ghi log điểm real_score, độ trễ latency_ms, MediaStore Downloads (API 29+),
 * Toast thông báo và cập nhật UI tvRealScore dành riêng cho chế độ Debuggable khi chạy camera thực tế.
 */
public class ScoreLogger {

    private static final String TAG = "ScoreLogger";
    private static final String CSV_HEADER = "timestamp_ms,session_id,attempt_no,real_score,predicted_label,threshold,latency_ms,device_model,android_sdk,crop_width,crop_height\n";

    private final String sessionId;
    private final AtomicInteger attemptNo = new AtomicInteger(0);
    private final ExecutorService logExecutor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Toast lastToast = null;
    private Uri mediaStoreUri = null;

    public ScoreLogger() {
        this.sessionId = UUID.randomUUID().toString().substring(0, 8);
    }

    public String getSessionId() {
        return sessionId;
    }

    public void record(Context context, float realScore, boolean isReal, long latencyMs, int cropW, int cropH, TextView tvRealScore) {
        if (context == null) return;

        try {
            int attempt = attemptNo.incrementAndGet();
            String predictedLabel = isReal ? "live" : "spoof";
            String predictedLabelUpper = isReal ? "LIVE" : "SPOOF";

            // (c) Toast thông báo qua Handler(Looper.getMainLooper()) dùng Application Context
            mainHandler.post(() -> {
                try {
                    if (lastToast != null) {
                        lastToast.cancel();
                    }
                    String toastMsg = String.format(Locale.US, "Score %.3f | %s | #%d", realScore, predictedLabelUpper, attempt);
                    lastToast = Toast.makeText(context.getApplicationContext(), toastMsg, Toast.LENGTH_LONG);
                    lastToast.show();
                } catch (Exception e) {
                    Log.e(TAG, "Lỗi hiển thị Toast ScoreLogger", e);
                }
            });

            // (d) Cập nhật tvRealScore trên UI Thread
            if (tvRealScore != null) {
                mainHandler.post(() -> {
                    try {
                        String uiMsg = String.format(Locale.US, "Score: %.3f | %s | #%d", realScore, predictedLabel, attempt);
                        tvRealScore.setText(uiMsg);
                    } catch (Exception e) {
                        Log.e(TAG, "Lỗi cập nhật tvRealScore UI", e);
                    }
                });
            }

            // Ghi CSV chạy ngoài luồng chính
            logExecutor.execute(() -> {
                try {
                    long now = System.currentTimeMillis();
                    String row = String.format(Locale.US, "%d,%s,%d,%.4f,%s,0.69,%d,%s,%d,%d,%d\n",
                            now,
                            sessionId,
                            attempt,
                            realScore,
                            predictedLabel,
                            latencyMs,
                            Build.MODEL,
                            Build.VERSION.SDK_INT,
                            cropW,
                            cropH);

                    // 1. Append vào getExternalFilesDir(null)/live_camera_inference.csv
                    writeToAppStorage(context, row);

                    // 2. TỪ API 29+ trở lên: Ghi thêm vào MediaStore.Downloads (live_camera_<sessionId>.csv)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        writeToMediaStoreDownloads(context, row);
                    }

                } catch (Exception e) {
                    Log.e(TAG, "Lỗi ghi CSV ScoreLogger record", e);
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "Lỗi thực thi record ScoreLogger", e);
        }
    }

    public void recordNoScore(Context context, String reason, TextView tvRealScore) {
        if (context == null) return;

        try {
            int attempt = attemptNo.incrementAndGet();
            String reasonText = (reason != null && !reason.isEmpty()) ? reason : "no_frame";

            // Toast thông báo phiên không có điểm
            mainHandler.post(() -> {
                try {
                    if (lastToast != null) {
                        lastToast.cancel();
                    }
                    String toastMsg = "Phiên này không có điểm: " + reasonText;
                    lastToast = Toast.makeText(context.getApplicationContext(), toastMsg, Toast.LENGTH_LONG);
                    lastToast.show();
                } catch (Exception e) {
                    Log.e(TAG, "Lỗi hiển thị Toast recordNoScore", e);
                }
            });

            // Cập nhật tvRealScore trên UI
            if (tvRealScore != null) {
                mainHandler.post(() -> {
                    try {
                        tvRealScore.setText("Không có điểm: " + reasonText);
                    } catch (Exception e) {
                        Log.e(TAG, "Lỗi cập nhật tvRealScore recordNoScore", e);
                    }
                });
            }

            // Ghi CSV ngoài luồng chính
            logExecutor.execute(() -> {
                try {
                    long now = System.currentTimeMillis();
                    String row = String.format(Locale.US, "%d,%s,%d,-1.0000,none,0.69,-1,%s,%d,-1,-1\n",
                            now,
                            sessionId,
                            attempt,
                            Build.MODEL,
                            Build.VERSION.SDK_INT);

                    writeToAppStorage(context, row);

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        writeToMediaStoreDownloads(context, row);
                    }

                } catch (Exception e) {
                    Log.e(TAG, "Lỗi ghi CSV recordNoScore", e);
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "Lỗi thực thi recordNoScore ScoreLogger", e);
        }
    }

    private void writeToAppStorage(Context context, String row) {
        try {
            File extDir = context.getExternalFilesDir(null);
            File csvFile = (extDir != null) ? new File(extDir, "live_camera_inference.csv")
                    : new File(context.getFilesDir(), "live_camera_inference.csv");

            boolean isNewFile = !csvFile.exists();

            try (BufferedWriter writer = new BufferedWriter(new FileWriter(csvFile, true))) {
                if (isNewFile) {
                    writer.write(CSV_HEADER);
                }
                writer.write(row);
                writer.flush();
            }
        } catch (Exception e) {
            Log.e(TAG, "Lỗi writeToAppStorage", e);
        }
    }

    private void writeToMediaStoreDownloads(Context context, String row) {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return;

            if (mediaStoreUri == null) {
                ContentValues values = new ContentValues();
                String fileName = "live_camera_" + sessionId + ".csv";
                values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
                values.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv");
                values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS);

                mediaStoreUri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);

                if (mediaStoreUri != null) {
                    try (OutputStream os = context.getContentResolver().openOutputStream(mediaStoreUri, "wa");
                         BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(os))) {
                        writer.write(CSV_HEADER);
                        writer.flush();
                    }
                }
            }

            if (mediaStoreUri != null) {
                try (OutputStream os = context.getContentResolver().openOutputStream(mediaStoreUri, "wa");
                     BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(os))) {
                    writer.write(row);
                    writer.flush();
                }
            }
        } catch (Exception e) {
            Log.e(TAG, "Lỗi writeToMediaStoreDownloads", e);
        }
    }
}
