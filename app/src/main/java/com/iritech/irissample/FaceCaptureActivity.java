package com.iritech.irissample;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.Camera;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class FaceCaptureActivity extends AppCompatActivity
        implements SurfaceHolder.Callback, Camera.PreviewCallback {

    private static final String TAG = "FaceCaptureActivity";
    private static final int REQUEST_CAMERA_PERMISSION = 100;

    // ── Extras truyền vào ──────────────────────────────────────────────────────
    public static final String EXTRA_STUDENT_ID     = "student_id";
    public static final String EXTRA_EXISTING_PHOTO = "existing_photo";
    public static final String EXTRA_MODE           = "mode";

    public static final String EXTRA_FOLDER    = "folder";
    public static final String FOLDER_STUDENTS = "students";
    public static final String FOLDER_ADMINS   = "admins";

    public static final String MODE_REGISTER = "register";
    public static final String MODE_CHECKIN  = "checkin";

    // ── Extras trả về ──────────────────────────────────────────────────────────
    public static final String RESULT_PHOTO_PATH   = "photo_path";
    public static final String RESULT_FACE_MATCHED = "face_matched";

    // ── Cấu hình nhịp Flash từ Challenge ───────────────────────────────────────
    private static final long MIN_FLASH_DISPLAY_MS = 250L;
    private static final long MAX_FLASH_STEP_MS    = 8000L;

    // ── Views ──────────────────────────────────────────────────────────────────
    private SurfaceView     surfaceView;
    private TextView        tvStatus;
    private Button          btnCapture;
    private Button          btnCancel;
    private View            vFlashOverlay;
    private FaceOverlayView faceOverlayView; // Lớp phủ khung hình dáng khuôn mặt người

    // ── Camera & AI ───────────────────────────────────────────────────────────
    private Camera                    camera;
    private FaceDetector              faceDetector;
    private FaceMatchHelper           faceMatchHelper;
    private ExecutorService           backgroundExecutor;
    private LivenessLogic             livenessLogic;
    private AntiSpoofHelper           antiSpoofHelper;
    private SpoofObjectDetectorHelper spoofObjectDetector;
    private ExecutorService           objectDetectorExecutor;
    private LivenessChallengeManager challengeManager;


    // ── Trạng thái nhận diện vật thể gian lận (Screen & Bezel Detection ~2.5 FPS) ──
    private volatile boolean isDetectingObject = false;
    private long lastObjectDetectTimeMs = 0L;
    private static final long OBJECT_DETECT_INTERVAL_MS = 400L;

    // ── Trạng thái điều phối Flash động qua LivenessChallengeManager ─────────
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private Runnable pendingColorCaptureRunnable;

    private volatile boolean isFetchingChallenge   = false;
    private volatile boolean isCapturingBaseline   = false;
    private volatile boolean isReadyToCaptureColor = false;
    private volatile boolean isVerifyingSession    = false;
    private volatile boolean isActivityStopped = false;


    // Lưu vị trí khuôn mặt ngay trước và trong khi nháy Flash để đo đúng vùng da mặt
    private volatile Rect lastFaceBounds = null;
    private volatile int   lastPreviewWidth = 0;
    private volatile int   lastPreviewHeight = 0;
    private volatile float lastFaceEulerY = 0f;
    private volatile float lastFaceEulerX = 0f;

    // ── Trạng thái ────────────────────────────────────────────────────────────
    private volatile boolean isSafeToCapture    = false;
    private volatile boolean isProcessingFrame  = false;
    private volatile boolean isFaceInsideCircle = false;

    private int verifyFailCount = 0;
    private static final int MAX_VERIFY_RETRIES_PER_LIVENESS = 3;

    // ── Dữ liệu từ Intent ─────────────────────────────────────────────────────
    private String  entityId;           // student_id hoặc admin_id
    private String  existingPhotoPath;
    private boolean isAutoCheckinMode = false;
    private String  targetFolder;       // "students" hoặc "admins"

    // ── Timeout (chỉ dùng ở chế độ checkin) ──────────────────────────────────
    private final Handler timeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable timeoutRunnable;
    private boolean  isTimeoutStarted = false;

    // ==================== LỚP PHỦ HÌNH DÁNG KHUÔN MẶT NGƯỜI (FACE CONTOUR MASK) ====================

    public static class FaceOverlayView extends View {
        private static final int DEFAULT_MASK_COLOR = Color.parseColor("#B3000000"); // Nền đen mờ 70%

        private Paint paintBackground;
        private Paint paintTransparent;
        private Paint paintBorder;
        private Path  faceContourPath;

        public FaceOverlayView(android.content.Context context) {
            super(context);
            init();
        }

        private void init() {
            paintBackground = new Paint();
            paintBackground.setColor(DEFAULT_MASK_COLOR);
            paintBackground.setStyle(Paint.Style.FILL);

            paintTransparent = new Paint();
            paintTransparent.setColor(Color.TRANSPARENT);
            paintTransparent.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.CLEAR));
            paintTransparent.setAntiAlias(true);

            paintBorder = new Paint();
            paintBorder.setColor(Color.WHITE);
            paintBorder.setStyle(Paint.Style.STROKE);
            paintBorder.setStrokeWidth(8f);
            paintBorder.setAntiAlias(true);

            faceContourPath = new Path();
        }

        private void buildFaceContourPath(int width, int height) {
            faceContourPath.reset();
            float cx = width / 2f;
            float cy = height * 0.42f;
            float rx = width * 0.34f;
            float ry = Math.min(rx * 1.32f, height * 0.28f);

            int steps = 120;
            for (int i = 0; i <= steps; i++) {
                double theta = (2.0 * Math.PI * i) / steps;
                float cosT = (float) Math.cos(theta);
                float sinT = (float) Math.sin(theta);

                float taper = 1.0f - 0.10f * sinT;
                float x = cx + rx * cosT * taper;
                float y = cy + ry * sinT;

                if (i == 0) {
                    faceContourPath.moveTo(x, y);
                } else {
                    faceContourPath.lineTo(x, y);
                }
            }
            faceContourPath.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int width  = getWidth();
            int height = getHeight();
            if (width <= 0 || height <= 0) return;

            buildFaceContourPath(width, height);
            canvas.drawRect(0, 0, width, height, paintBackground);
            canvas.drawPath(faceContourPath, paintTransparent);
            canvas.drawPath(faceContourPath, paintBorder);
        }

        public void setBorderColor(int color) {
            if (paintBorder.getColor() != color) {
                paintBorder.setColor(color);
                invalidate();
            }
        }

        public void setMaskColor(int color) {
            if (paintBackground.getColor() != color) {
                paintBackground.setColor(color);
                invalidate();
            }
        }

        public void resetMaskColor() {
            setMaskColor(DEFAULT_MASK_COLOR);
        }

        public Rect getValidArea() {
            int width  = getWidth();
            int height = getHeight();
            float cx   = width / 2f;
            float cy   = height * 0.42f;
            float rx   = width * 0.34f;
            float ry   = Math.min(rx * 1.32f, height * 0.28f);
            return new Rect(
                    (int) (cx - rx),
                    (int) (cy - ry),
                    (int) (cx + rx),
                    (int) (cy + ry)
            );
        }
    }

    // ==================== LIFECYCLE ====================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_face_capture);

        // Kiểm tra bảo mật môi trường (Emulator, Root, Hook/VCAM, Phần cứng Camera) trước khi mở Camera
        StreamSecurityHelper.SecurityCheckResult secResult = StreamSecurityHelper.checkEnvironment(this);
        if (!secResult.isSafe) {
            Toast.makeText(this, "❌ " + secResult.reason, Toast.LENGTH_LONG).show();
            Intent result = new Intent();
            result.putExtra(RESULT_FACE_MATCHED, false);
            setResult(RESULT_OK, result);
            finish();
            return;
        }

        setWindowBrightnessMax();

        entityId          = getIntent().getStringExtra(EXTRA_STUDENT_ID);
        existingPhotoPath = getIntent().getStringExtra(EXTRA_EXISTING_PHOTO);
        String mode       = getIntent().getStringExtra(EXTRA_MODE);
        targetFolder      = getIntent().getStringExtra(EXTRA_FOLDER);

        if (targetFolder == null || targetFolder.isEmpty()) {
            targetFolder = FOLDER_STUDENTS;
        }

        surfaceView   = findViewById(R.id.surfaceView);
        tvStatus      = findViewById(R.id.tvStatus);
        btnCapture    = findViewById(R.id.btnCapture);
        btnCancel     = findViewById(R.id.btnCancel);
        vFlashOverlay = findViewById(R.id.vFlashOverlay);

        if (vFlashOverlay != null) {
            vFlashOverlay.setVisibility(View.GONE);
        }

        // Khởi tạo và gắn lớp phủ khung mặt người ngay trên SurfaceView
        faceOverlayView = new FaceOverlayView(this);
        faceOverlayView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        if (surfaceView != null && surfaceView.getParent() instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) surfaceView.getParent();
            int index = parent.indexOfChild(surfaceView);
            parent.addView(faceOverlayView, index + 1, new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT));
        }

        faceMatchHelper        = new FaceMatchHelper(this);
        antiSpoofHelper        = new AntiSpoofHelper(this);
        spoofObjectDetector    = new SpoofObjectDetectorHelper(this);
        backgroundExecutor     = Executors.newSingleThreadExecutor();
        objectDetectorExecutor = Executors.newSingleThreadExecutor();

        FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setMinFaceSize(0.25f)
                .build();
        faceDetector = FaceDetection.getClient(options);

        challengeManager = new LivenessChallengeManager(
                MIN_FLASH_DISPLAY_MS,
                MAX_FLASH_STEP_MS,
                new LivenessChallengeManager.SessionListener() {
                    @Override
                    public void onStateChanged(LivenessChallengeManager.State newState, String detail) {
                        if (newState == LivenessChallengeManager.State.EXPIRED
                                || newState == LivenessChallengeManager.State.ERROR) {
                            handleChallengeFailure(detail);
                        }
                    }

                    @Override
                    public void onDisplayFlashColor(int colorIndex, LivenessChallengeManager.FlashColor color) {
                        isReadyToCaptureColor = false;
                        cancelPendingColorCapture();

                        runOnUiThread(() -> {
                            if (faceOverlayView != null && color != null) {
                                faceOverlayView.setMaskColor(color.androidColor);
                            }
                            if (tvStatus != null && color != null) {
                                tvStatus.setText("Màu " + (colorIndex + 1) + "/"
                                        + challengeManager.getColors().size() + ": " + color.name);
                            }
                        });

                        pendingColorCaptureRunnable = () -> {
                            if (challengeManager != null
                                    && challengeManager.getState() == LivenessChallengeManager.State.FLASHING) {
                                challengeManager.openCaptureWindowForCurrentColor();
                                isReadyToCaptureColor = true;
                            }
                        };
                        mainHandler.postDelayed(pendingColorCaptureRunnable, MIN_FLASH_DISPLAY_MS);
                    }

                    @Override
                    public void onChallengeCompleted(File baselineFile, List<File> flashFiles) {
                        isReadyToCaptureColor = false;
                        isCapturingBaseline   = false;
                        cancelPendingColorCapture();
                        lockCameraAutoExposureAndWhiteBalance(false);
                        runOnUiThread(() -> {
                            if (faceOverlayView != null) {
                                faceOverlayView.resetMaskColor();
                            }
                            if (tvStatus != null) {
                                tvStatus.setText("Đang gửi dữ liệu Flash lên Server xác thực...");
                            }
                        });
                        verifyChallengeWithServer();
                    }

                    @Override
                    public void onChallengeReset(String reason, boolean deleteTempFiles) {
                        isReadyToCaptureColor = false;
                        isCapturingBaseline   = false;
                        cancelPendingColorCapture();
                        lockCameraAutoExposureAndWhiteBalance(false);
                        runOnUiThread(() -> {
                            if (faceOverlayView != null) {
                                faceOverlayView.resetMaskColor();
                            }
                        });
                    }
                }
        );

        livenessLogic = new LivenessLogic(new LivenessLogic.OnLivenessStateChangeListener() {
            @Override
            public void onStateChanged(LivenessLogic.State newState, String instructionMessage) {
                runOnUiThread(() -> tvStatus.setText(instructionMessage));
            }

            @Override
            public void onRequestFlashChallenge() {
                if (livenessLogic != null && livenessLogic.isCompleted()) {
                    requestChallengeForSession();
                }
            }

            @Override
            public void onLivenessCompleted() {
                verifyFailCount = 0;
                runOnUiThread(() -> tvStatus.setText("Đã hoàn tất chớp mắt & quay đầu! Chuẩn bị kiểm tra ánh sáng..."));
                requestChallengeForSession();
            }

            @Override
            public void onLivenessFailed(String reason) {
                stopTimeout();
                resetChallengeSession("Liveness failed: " + reason, true);
                isSafeToCapture = false;
                runOnUiThread(() -> {
                    tvStatus.setText("❌ " + reason);
                    Toast.makeText(FaceCaptureActivity.this, reason, Toast.LENGTH_LONG).show();
                    if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.RED);
                });

                mainHandler.postDelayed(() -> {
                    if (!isFinishing()) {
                        Intent result = new Intent();
                        result.putExtra(RESULT_FACE_MATCHED, false);
                        setResult(RESULT_OK, result);
                        finish();
                    }
                }, 1500);
            }
        });

        surfaceView.getHolder().addCallback(this);

        if (MODE_CHECKIN.equals(mode)) {
            isAutoCheckinMode = true;
        } else if (MODE_REGISTER.equals(mode)) {
            isAutoCheckinMode = false;
        } else {
            isAutoCheckinMode = (existingPhotoPath != null
                    && !existingPhotoPath.isEmpty()
                    && new File(existingPhotoPath).exists());
        }

        if (isAutoCheckinMode) {
            btnCapture.setVisibility(View.GONE);
            btnCancel.setVisibility(View.GONE);
            resetChallengeSession("Start checkin", true);
            livenessLogic.start();
        } else {
            btnCapture.setVisibility(View.VISIBLE);
            btnCancel.setVisibility(View.VISIBLE);
            btnCapture.setEnabled(true);
            tvStatus.setText("Nhìn thẳng camera và bấm nút để chụp ảnh đại diện");
        }

        btnCapture.setOnClickListener(v -> {
            if (isSafeToCapture) capturePhotoManual();
        });

        btnCancel.setOnClickListener(v -> {
            stopTimeout();
            resetChallengeSession("User cancelled", true);
            setResult(RESULT_CANCELED);
            finish();
        });

        checkCameraPermission();
    }

    @Override
    protected void onResume() {
        super.onResume();
        setWindowBrightnessMax();
    }

    @Override
    protected void onPause() {
        super.onPause();
        restoreWindowBrightness();
    }

    @Override
    protected void onStop() {
        isActivityStopped = true;

        stopTimeout();

        resetChallengeSession("Activity stopped", true);

        isFetchingChallenge = false;
        isVerifyingSession = false;

        isProcessingFrame = false;
        isSafeToCapture = false;
        isFaceInsideCircle = false;
        lastFaceBounds = null;
        isReadyToCaptureColor = false;
        isCapturingBaseline = false;

        if (livenessLogic != null) {
            livenessLogic.reset();
        }

        super.onStop();
    }

    @Override
    protected void onRestart() {
        super.onRestart();

        isActivityStopped = false;
        isFetchingChallenge = false;
        isVerifyingSession = false;
        isProcessingFrame = false;
        isReadyToCaptureColor = false;
        isCapturingBaseline = false;
        verifyFailCount = 0;

        resetChallengeSession("Restart checkin", true);
        if (livenessLogic != null) {
            livenessLogic.reset();
            if (isAutoCheckinMode) {
                livenessLogic.start();
            }
        }
    }

    private void setWindowBrightnessMax() {
        try {
            android.view.Window window = getWindow();
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                WindowManager.LayoutParams layoutParams = window.getAttributes();
                layoutParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
                window.setAttributes(layoutParams);
            }
        } catch (Exception e) {
            Log.e(TAG, "Lỗi nâng độ sáng màn hình: " + e.getMessage());
        }
    }

    private void restoreWindowBrightness() {
        try {
            android.view.Window window = getWindow();
            if (window != null) {
                WindowManager.LayoutParams layoutParams = window.getAttributes();
                layoutParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
                window.setAttributes(layoutParams);
            }
        } catch (Exception e) {
            Log.e(TAG, "Lỗi khôi phục độ sáng màn hình: " + e.getMessage());
        }
    }

    @Override
    protected void onDestroy() {
        stopTimeout();
        resetChallengeSession("Activity destroyed", true);
        releaseCamera();
        if (livenessLogic          != null) livenessLogic.reset();
        if (antiSpoofHelper        != null) antiSpoofHelper.close();
        if (spoofObjectDetector    != null) spoofObjectDetector.close();
        if (faceDetector           != null) faceDetector.close();
        if (faceMatchHelper        != null) faceMatchHelper.close();
        if (backgroundExecutor     != null) backgroundExecutor.shutdown();
        if (objectDetectorExecutor != null) objectDetectorExecutor.shutdown();
        super.onDestroy();
    }

    // ==================== KẾT NỐI LIVENESS CHALLENGE MANAGER ====================

    private void requestChallengeForSession() {
        if (isActivityStopped
                || isFinishing()
                || isDestroyed()
                || !isAutoCheckinMode
                || challengeManager == null
                || isFetchingChallenge
                || isVerifyingSession) {
            return;
        }
        isFetchingChallenge = true;
        challengeManager.requestFlashChallenge(entityId,
                new LivenessChallengeManager.ApiCallback<LivenessChallengeManager.FlashChallenge>() {
                    @Override
                    public void onSuccess(LivenessChallengeManager.FlashChallenge challenge) {
                        isFetchingChallenge = false;
                        if (isActivityStopped || isFinishing() || isDestroyed()) return;
                        challengeManager.startChallenge(challenge);
                    }

                    @Override
                    public void onError(String message, int httpCode) {
                        isFetchingChallenge = false;
                        if (isActivityStopped || isFinishing() || isDestroyed()) return;
                        handleChallengeFailure("Lỗi lấy Challenge: " + message);
                    }
                });
    }

    private void verifyChallengeWithServer() {
        if (challengeManager == null || isVerifyingSession) return;
        isVerifyingSession = true;

        float[] normBbox = getNormalizedFaceBbox();
        challengeManager.verifyCurrentSession(
                entityId,
                targetFolder,
                null,
                normBbox[0],
                normBbox[1],
                normBbox[2],
                normBbox[3],
                new LivenessChallengeManager.ApiCallback<LivenessChallengeManager.VerifyResponse>() {
                    @Override
                    public void onSuccess(LivenessChallengeManager.VerifyResponse res) {
                        isVerifyingSession = false;
                        if (isFinishing() || isDestroyed()) return;

                        boolean passed = (res != null && res.success && res.isMatched);

                        if (passed) {
                            stopTimeout();
                            isSafeToCapture = false;
                            challengeManager.reset("Verify success", true);
                            runOnUiThread(() -> tvStatus.setText("✅ " + res.message));
                            Intent result = new Intent();
                            result.putExtra(RESULT_FACE_MATCHED, true);
                            setResult(RESULT_OK, result);
                            finish();
                        } else {
                            String msg = (res != null && res.message != null && !res.message.isEmpty())
                                    ? res.message : "Xác thực không khớp";
                            verifyFailCount++;
                            startTimeoutCount();
                            challengeManager.reset("Verify failed", true);

                            if (verifyFailCount >= MAX_VERIFY_RETRIES_PER_LIVENESS) {
                                verifyFailCount = 0;
                                handleChallengeFailure(msg);
                            } else {
                                runOnUiThread(() -> tvStatus.setText("⚠️ " + msg + " - Đang lấy phiên mới..."));
                                isProcessingFrame = false;
                                requestChallengeForSession();
                            }
                        }
                    }

                    @Override
                    public void onError(String message, int httpCode) {
                        isVerifyingSession = false;
                        if (isFinishing() || isDestroyed()) return;

                        verifyFailCount++;
                        startTimeoutCount();
                        challengeManager.reset("Verify error", true);

                        if (verifyFailCount >= MAX_VERIFY_RETRIES_PER_LIVENESS) {
                            verifyFailCount = 0;
                            handleChallengeFailure(message);
                        } else {
                            runOnUiThread(() -> tvStatus.setText("⚠️ " + message + " - Đang thử lại..."));
                            isProcessingFrame = false;
                            requestChallengeForSession();
                        }
                    }
                }
        );
    }

    private void resetChallengeSession(String reason, boolean deleteTempFiles) {
        isReadyToCaptureColor = false;
        isCapturingBaseline   = false;
        cancelPendingColorCapture();
        if (challengeManager != null) {
            challengeManager.reset(reason, deleteTempFiles);
        }
    }

    private void cancelPendingColorCapture() {
        if (pendingColorCaptureRunnable != null) {
            mainHandler.removeCallbacks(pendingColorCaptureRunnable);
            pendingColorCaptureRunnable = null;
        }
    }

    private void handleChallengeFailure(String reason) {
        stopTimeout();
        resetChallengeSession(reason, true);
        isSafeToCapture = false;
        runOnUiThread(() -> {
            tvStatus.setText("❌ " + reason);
            Toast.makeText(FaceCaptureActivity.this, reason, Toast.LENGTH_LONG).show();
            if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.RED);
        });
        mainHandler.postDelayed(() -> {
            if (!isFinishing()) {
                Intent result = new Intent();
                result.putExtra(RESULT_FACE_MATCHED, false);
                setResult(RESULT_OK, result);
                finish();
            }
        }, 1500);
    }

    private float[] getNormalizedFaceBbox() {
        Rect r = lastFaceBounds;
        int w = lastPreviewWidth;
        int h = lastPreviewHeight;
        if (r == null || w <= 0 || h <= 0) {
            return new float[]{0.25f, 0.20f, 0.50f, 0.60f};
        }
        float x = clamp01(r.left / (float) w);
        float y = clamp01(r.top / (float) h);
        float bw = clamp01(r.width() / (float) w);
        float bh = clamp01(r.height() / (float) h);
        if (x + bw > 1f) bw = Math.max(0.01f, 1f - x);
        if (y + bh > 1f) bh = Math.max(0.01f, 1f - y);
        return new float[]{x, y, bw, bh};
    }

    private static float clamp01(float v) {
        if (Float.isNaN(v) || v < 0f) return 0f;
        if (v > 1f) return 1f;
        return v;
    }

    private File saveNv21FrameToTempFile(byte[] nv21Data, int width, int height, String prefix) {
        try {
            YuvImage yuvImage = new YuvImage(nv21Data, ImageFormat.NV21, width, height, null);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            yuvImage.compressToJpeg(new Rect(0, 0, width, height), 85, os);
            byte[] jpegBytes = os.toByteArray();

            Bitmap srcBitmap = BitmapFactory.decodeByteArray(jpegBytes, 0, jpegBytes.length);
            if (srcBitmap == null) return null;

            Matrix matrix = new Matrix();
            matrix.postRotate(270);
            matrix.postScale(-1, 1);
            Bitmap rotated = Bitmap.createBitmap(
                    srcBitmap, 0, 0, srcBitmap.getWidth(), srcBitmap.getHeight(), matrix, true);
            srcBitmap.recycle();

            File outFile = File.createTempFile(prefix + "_", ".jpg", getCacheDir());
            try (FileOutputStream fos = new FileOutputStream(outFile)) {
                rotated.compress(Bitmap.CompressFormat.JPEG, 88, fos);
            } finally {
                rotated.recycle();
            }
            return outFile;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi lưu ảnh tạm " + prefix, e);
            return null;
        }
    }

    // ==================== TIMEOUT ====================

    private void startTimeoutCount() {
        if (isTimeoutStarted) return;
        isTimeoutStarted = true;

        timeoutRunnable = () -> {
            isSafeToCapture   = false;
            isProcessingFrame = true;
            resetChallengeSession("Timeout", true);
            runOnUiThread(() -> {
                tvStatus.setText("❌ Hết thời gian! Xác thực không thành công.");
                Toast.makeText(FaceCaptureActivity.this,
                        "Quá thời gian quét! Tự động thoát...", Toast.LENGTH_LONG).show();

                Intent result = new Intent();
                result.putExtra(RESULT_FACE_MATCHED, false);
                setResult(RESULT_OK, result);
                finish();
            });
        };
        timeoutHandler.postDelayed(timeoutRunnable, 10000);
    }

    private void stopTimeout() {
        if (timeoutRunnable != null) {
            timeoutHandler.removeCallbacks(timeoutRunnable);
        }
        isTimeoutStarted = false;
    }

    // ==================== QUYỀN CAMERA ====================

    private void checkCameraPermission() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{android.Manifest.permission.CAMERA},
                    REQUEST_CAMERA_PERMISSION);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                           @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CAMERA_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startCamera();
            } else {
                Toast.makeText(this, "Ứng dụng cần quyền truy cập Camera", Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    // ==================== CAMERA ====================

    private void startCamera() {
        try {
            int cameraCount   = Camera.getNumberOfCameras();
            int frontCameraId = -1;

            for (int i = 0; i < cameraCount; i++) {
                Camera.CameraInfo info = new Camera.CameraInfo();
                Camera.getCameraInfo(i, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                    frontCameraId = i;
                }
            }

            if (frontCameraId == -1) {
                Log.w(TAG, "Không tìm thấy camera trước, fallback ID=0");
                frontCameraId = 0;
            }

            camera = Camera.open(frontCameraId);
            camera.setPreviewDisplay(surfaceView.getHolder());
            setCameraDisplayOrientation();

            Camera.Parameters parameters = camera.getParameters();
            List<Camera.Size> supported  = parameters.getSupportedPreviewSizes();
            Camera.Size optimalSize      = null;
            for (Camera.Size size : supported) {
                if (size.width <= 1024 && size.height <= 768) {
                    if (optimalSize == null || size.width > optimalSize.width) {
                        optimalSize = size;
                    }
                }
            }
            if (optimalSize != null) {
                parameters.setPreviewSize(optimalSize.width, optimalSize.height);
                camera.setParameters(parameters);
            }

            camera.setPreviewCallback(this);
            camera.startPreview();
            isSafeToCapture = true;

        } catch (Exception e) {
            Log.e(TAG, "Camera error", e);
            Toast.makeText(this, "Không thể mở camera trước", Toast.LENGTH_SHORT).show();
            finish();
        }
    }

    private void setCameraDisplayOrientation() {
        Camera.CameraInfo info = new Camera.CameraInfo();
        int cameraId = 0;
        for (int i = 0; i < Camera.getNumberOfCameras(); i++) {
            Camera.getCameraInfo(i, info);
            if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
                cameraId = i;
                break;
            }
        }
        Camera.getCameraInfo(cameraId, info);
        int rotation = getWindowManager().getDefaultDisplay().getRotation();
        int degrees = 0;
        switch (rotation) {
            case Surface.ROTATION_0:   degrees = 0;   break;
            case Surface.ROTATION_90:  degrees = 90;  break;
            case Surface.ROTATION_180: degrees = 180; break;
            case Surface.ROTATION_270: degrees = 270; break;
        }
        int result;
        if (info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT) {
            result = (info.orientation + degrees) % 360;
            result = (360 - result) % 360;
        } else {
            result = (info.orientation - degrees + 360) % 360;
        }
        camera.setDisplayOrientation(result);
    }

    // ==================== AE/AWB LOCK & RED/BLUE SPECTRUM FLASH ====================

    private void lockCameraAutoExposureAndWhiteBalance(boolean lock) {
        if (camera == null) return;
        try {
            Camera.Parameters parameters = camera.getParameters();
            if (parameters.isAutoExposureLockSupported()) {
                parameters.setAutoExposureLock(lock);
            }
            if (parameters.isAutoWhiteBalanceLockSupported()) {
                parameters.setAutoWhiteBalanceLock(lock);
            }
            camera.setParameters(parameters);
            Log.d(TAG, "Camera hardware AE/AWB Lock state set to: " + lock);
        } catch (Exception e) {
            Log.e(TAG, "Lỗi thiết lập AE/AWB Lock: " + e.getMessage());
        }
    }

    // ==================== KIỂM TRA KHUÔN MẶT TRONG KHUNG MẶT NGƯỜI ====================

    private boolean checkFaceInCircle(Rect faceBoundsRot270, int imageWidth, int imageHeight) {
        if (faceOverlayView == null || faceBoundsRot270 == null || surfaceView == null) return false;

        Rect validAreaOnView = faceOverlayView.getValidArea();
        int viewWidth  = surfaceView.getWidth();
        int viewHeight = surfaceView.getHeight();

        int mlkitWidth  = imageHeight;
        int mlkitHeight = imageWidth;

        if (viewWidth == 0 || viewHeight == 0 || mlkitWidth == 0 || mlkitHeight == 0) return false;

        int mirroredLeft  = mlkitWidth - faceBoundsRot270.right;
        int mirroredRight = mlkitWidth - faceBoundsRot270.left;

        float scaleX = (float) viewWidth / mlkitWidth;
        float scaleY = (float) viewHeight / mlkitHeight;

        float mappedLeft   = mirroredLeft * scaleX;
        float mappedRight  = mirroredRight * scaleX;
        float mappedTop    = faceBoundsRot270.top * scaleY;
        float mappedBottom = faceBoundsRot270.bottom * scaleY;

        float faceCenterX = (mappedLeft + mappedRight) / 2.0f;
        float faceCenterY = (mappedTop + mappedBottom) / 2.0f;

        boolean isPerformingChallenge = (challengeManager != null
                && (challengeManager.getState() == LivenessChallengeManager.State.FLASHING
                || challengeManager.getState() == LivenessChallengeManager.State.CAPTURING_COLOR));

        int tolerance = isPerformingChallenge ? 110 : 65;

        boolean isCenterInside = (faceCenterX >= validAreaOnView.left)
                && (faceCenterX <= validAreaOnView.right)
                && (faceCenterY >= validAreaOnView.top)
                && (faceCenterY <= validAreaOnView.bottom);

        boolean isInsideX = (mappedLeft >= validAreaOnView.left - tolerance)
                && (mappedRight <= validAreaOnView.right + tolerance);
        boolean isInsideY = (mappedTop >= validAreaOnView.top - tolerance)
                && (mappedBottom <= validAreaOnView.bottom + tolerance);

        float faceWidth  = mappedRight - mappedLeft;
        float validWidth = validAreaOnView.width();
        boolean isProperSize = (faceWidth / validWidth) >= 0.35f;

        return isCenterInside && isInsideX && isInsideY && isProperSize;
    }

    // ==================== PHÁT HIỆN VẬT THỂ GIAN LẬN (SCREEN & BEZEL DETECTION) ====================

    private void scheduleSpoofObjectDetection(byte[] nv21Data, Camera cam) {
        if (spoofObjectDetector == null || !spoofObjectDetector.isModelLoaded()) return;
        if (isDetectingObject || !isSafeToCapture) return;

        long now = System.currentTimeMillis();
        if (now - lastObjectDetectTimeMs < OBJECT_DETECT_INTERVAL_MS) return;

        lastObjectDetectTimeMs = now;
        isDetectingObject = true;

        try {
            Camera.Size size = cam.getParameters().getPreviewSize();
            final byte[] frameCopy = nv21Data.clone();
            final int w = size.width;
            final int h = size.height;

            objectDetectorExecutor.execute(() -> {
                try {
                    YuvImage yuvImage = new YuvImage(frameCopy, ImageFormat.NV21, w, h, null);
                    ByteArrayOutputStream os = new ByteArrayOutputStream();
                    yuvImage.compressToJpeg(new Rect(0, 0, w, h), 75, os);
                    byte[] jpeg = os.toByteArray();

                    Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                    if (src == null) return;

                    Matrix matrix = new Matrix();
                    matrix.postRotate(270);
                    Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
                    src.recycle();

                    SpoofObjectDetectorHelper.DetectionResult res = spoofObjectDetector.detectSpoofObject(rotated);
                    rotated.recycle();

                    if (res.detected && isSafeToCapture) {
                        String warningMsg = "Phát hiện thiết bị điện tử / vật thể lạ trước Camera! (" + res.label + ")";
                        Log.w(TAG, warningMsg);

                        if (livenessLogic != null && isAutoCheckinMode) {
                            livenessLogic.fail(warningMsg);
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Lỗi luồng phát hiện vật thể: " + e.getMessage());
                } finally {
                    isDetectingObject = false;
                }
            });
        } catch (Exception e) {
            isDetectingObject = false;
        }
    }

    // ==================== LUỒNG PREVIEW (TỰ ĐỘNG CHECKIN) ====================

    @Override
    public void onPreviewFrame(byte[] data, Camera camera) {
        if (isActivityStopped
                || !isAutoCheckinMode
                || !isSafeToCapture
                || isVerifyingSession) {
            return;
        }
        if (challengeManager != null) {
            challengeManager.tickTimeouts();
            LivenessChallengeManager.State cState = challengeManager.getState();
            if (cState == LivenessChallengeManager.State.CAPTURING_COLOR && isReadyToCaptureColor) {
                isReadyToCaptureColor = false;
                Camera.Size size = camera.getParameters().getPreviewSize();
                final byte[] frameCopy = data.clone();
                final int w = size.width;
                final int h = size.height;
                final boolean faceOk = isFaceInsideCircle;

        // Chạy song song bộ phát hiện thiết bị điện tử ở tần suất thấp (~2.5 FPS)
      //  scheduleSpoofObjectDetection(data, camera);

                backgroundExecutor.execute(() -> {
                    File flashFile = saveNv21FrameToTempFile(frameCopy, w, h, "flash_color");
                    mainHandler.post(() -> {
                        if (challengeManager != null) {
                            challengeManager.submitFlashFrame(faceOk, flashFile);
                        }
                    });
                });
                return;
            }
        }
        if (isProcessingFrame) return;
        isProcessingFrame = true;

        try {
            Camera.Parameters parameters = camera.getParameters();
            Camera.Size size = parameters.getPreviewSize();

            InputImage image = InputImage.fromByteArray(
                    data, size.width, size.height, 270, InputImage.IMAGE_FORMAT_NV21);

            faceDetector.process(image)
                    .addOnSuccessListener(faces -> {
                        if (isActivityStopped || isFinishing() || isDestroyed()) {
                            isProcessingFrame = false;
                            return;
                        }
                        if (faces == null || faces.isEmpty()) {
                            lastFaceBounds = null;
                            isFaceInsideCircle = false;
                            runOnUiThread(() -> {
                                if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.WHITE);
                            });
                            if (challengeManager != null) {
                                challengeManager.onFaceLost();
                            }
                            if (livenessLogic != null) {
                                if (livenessLogic.isCompleted()) {
                                    verifyFailCount = 0;
                                    livenessLogic.start();
                                } else {
                                    livenessLogic.processFace(null);
                                }
                            }
                            isProcessingFrame = false;
                            return;
                        }

                        Face detectedFace = faces.get(0);
                        lastFaceBounds = detectedFace.getBoundingBox();
                        lastPreviewWidth = size.height;
                        lastPreviewHeight = size.width;
                        lastFaceEulerY = detectedFace.getHeadEulerAngleY();
                        lastFaceEulerX = detectedFace.getHeadEulerAngleX();

                        isFaceInsideCircle = checkFaceInCircle(lastFaceBounds, size.width, size.height);
                        if (!isFaceInsideCircle) {
                            runOnUiThread(() -> {
                                if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.WHITE);
                                tvStatus.setText("Vui lòng đặt khuôn mặt vừa vặn vào trong khung");
                            });
                            if (challengeManager != null) {
                                challengeManager.onFaceLost();
                            }
                            isProcessingFrame = false;
                            return;
                        } else {
                            runOnUiThread(() -> {
                                if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.GREEN);
                            });
                        }


                        // Khi challenge sẵn sàng ở trạng thái READY -> lưu baseline và bắt đầu nhịp màu
                        if (challengeManager != null
                                && livenessLogic != null
                                && livenessLogic.isCompleted()
                                && challengeManager.getState() == LivenessChallengeManager.State.READY
                                && !isCapturingBaseline
                                && Math.abs(lastFaceEulerY) <= 12.0f
                                && Math.abs(lastFaceEulerX) <= 12.0f) {
                            isCapturingBaseline = true;
                            lockCameraAutoExposureAndWhiteBalance(true);
                            final byte[] baseCopy = data.clone();
                            final int w = size.width;
                            final int h = size.height;

                            backgroundExecutor.execute(() -> {
                                File baseFile = saveNv21FrameToTempFile(baseCopy, w, h, "baseline");
                                mainHandler.post(() -> {
                                    isCapturingBaseline = false;
                                    isProcessingFrame = false;
                                    if (challengeManager != null && baseFile != null) {
                                        challengeManager.setBaselineAndBeginFlash(baseFile);
                                    } else {
                                        lockCameraAutoExposureAndWhiteBalance(false);
                                    }
                                });
                            });
                            return;
                        }

                        // Kiểm tra Liveness (chớp mắt + lắc đầu 3D)
                        if (livenessLogic != null) {
                            livenessLogic.processFace(detectedFace);
                            if (!livenessLogic.isCompleted()) {
                                isProcessingFrame = false;
                                return;
                            }
                        }

                        if (challengeManager != null) {
                            isProcessingFrame = false;
                            return;
                        }

                        // Đảm bảo khuôn mặt đang nhìn thẳng trước khi cắt ảnh đưa vào MobileFaceNet
                        if (Math.abs(detectedFace.getHeadEulerAngleY()) > 12.0f
                                || Math.abs(detectedFace.getHeadEulerAngleX()) > 12.0f) {
                            runOnUiThread(() -> tvStatus.setText("Vui lòng giữ thẳng mặt nhìn vào camera..."));
                            isProcessingFrame = false;
                            return;
                        }

                        backgroundExecutor.execute(() -> {
                            try {
                                YuvImage yuvImage = new YuvImage(
                                        data, ImageFormat.NV21, size.width, size.height, null);
                                ByteArrayOutputStream os = new ByteArrayOutputStream();
                                yuvImage.compressToJpeg(
                                        new Rect(0, 0, size.width, size.height), 85, os);
                                byte[] jpegBytes = os.toByteArray();

                                Bitmap srcBitmap = BitmapFactory.decodeByteArray(
                                        jpegBytes, 0, jpegBytes.length);
                                if (srcBitmap == null) {
                                    isProcessingFrame = false;
                                    return;
                                }

                                Matrix matrix = new Matrix();
                                matrix.postRotate(270);
                                matrix.postScale(-1, 1);
                                Bitmap rotatedBitmap = Bitmap.createBitmap(
                                        srcBitmap, 0, 0,
                                        srcBitmap.getWidth(), srcBitmap.getHeight(),
                                        matrix, true);
                                srcBitmap.recycle();

                                Rect bounds = detectedFace.getBoundingBox();
                                int mirroredLeft = rotatedBitmap.getWidth() - bounds.right;

                                // 1. Tight Crop (1.0x) cho MobileFaceNet
                                int tx = Math.max(0, mirroredLeft);
                                int ty = Math.max(0, bounds.top);
                                int tw = Math.min(bounds.width(),  rotatedBitmap.getWidth()  - tx);
                                int th = Math.min(bounds.height(), rotatedBitmap.getHeight() - ty);

                                // 2. Expanded Crop (2.7x) cho MiniVision AI Anti-Spoofing
                                int centerX = rotatedBitmap.getWidth() - bounds.centerX();
                                int centerY = bounds.centerY();
                                int maxDim  = (int) (Math.max(bounds.width(), bounds.height()) * 2.7f / 2.0f);

                                int ex = Math.max(0, centerX - maxDim);
                                int ey = Math.max(0, centerY - maxDim);
                                int ew = Math.min(rotatedBitmap.getWidth()  - ex, maxDim * 2);
                                int eh = Math.min(rotatedBitmap.getHeight() - ey, maxDim * 2);

                                if (tw > 0 && th > 0 && ew > 0 && eh > 0) {
                                    Bitmap tightFaceCrop    = Bitmap.createBitmap(rotatedBitmap, tx, ty, tw, th);
                                    Bitmap expandedFaceCrop = Bitmap.createBitmap(rotatedBitmap, ex, ey, ew, eh);
                                    rotatedBitmap.recycle();
                                    verifyFaceAuto(tightFaceCrop, expandedFaceCrop);
                                } else {
                                    rotatedBitmap.recycle();
                                    isProcessingFrame = false;
                                }
                            } catch (Exception e) {
                                Log.e(TAG, "Auto checkin background error", e);
                                isProcessingFrame = false;
                            }
                        });
                    })
                    .addOnFailureListener(e -> {
                        Log.e(TAG, "Auto checkin MLKit error", e);
                        isProcessingFrame = false;
                    });

        } catch (Exception e) {
            Log.e(TAG, "onPreviewFrame error", e);
            isProcessingFrame = false;
        }
    }

    private void verifyFaceAuto(Bitmap tightFaceCrop, Bitmap expandedFaceCrop) {
        // Bước 1: Passive Liveness AI (MiniVision Anti-Spoofing)
        if (antiSpoofHelper != null && antiSpoofHelper.isModelLoaded()) {
            AntiSpoofHelper.AntiSpoofResult spoofResult = antiSpoofHelper.classifyFace(expandedFaceCrop);
            expandedFaceCrop.recycle();

            if (!spoofResult.isReal()) {
                Log.w(TAG, "Phát hiện thiết bị giả mạo! RealScore: " + spoofResult.getRealScore()
                        + ", SpoofScore: " + spoofResult.getSpoofScore());
                tightFaceCrop.recycle();
                if (livenessLogic != null) {
                    livenessLogic.fail(String.format("Phát hiện video/ảnh giả mạo! (Realscore: %.2f)", spoofResult.getRealScore()));
                }
                isProcessingFrame = false;
                return;
            }
        } else {
            expandedFaceCrop.recycle();
        }

        // Bước 2: So khớp khuôn mặt (MobileFaceNet)
        if (existingPhotoPath == null || !new File(existingPhotoPath).exists()) {
            tightFaceCrop.recycle();
            isProcessingFrame = false;
            return;
        }

        Bitmap existingBitmap = BitmapFactory.decodeFile(existingPhotoPath);
        if (existingBitmap == null) {
            tightFaceCrop.recycle();
            isProcessingFrame = false;
            return;
        }

        float[] existingEmbedding = faceMatchHelper.getFaceEmbedding(existingBitmap);
        float[] currentEmbedding  = faceMatchHelper.getFaceEmbedding(tightFaceCrop);

        existingBitmap.recycle();
        tightFaceCrop.recycle();

        if (existingEmbedding == null || currentEmbedding == null) {
            isProcessingFrame = false;
            return;
        }

        boolean matched = faceMatchHelper.compareFaces(existingEmbedding, currentEmbedding);

        if (matched) {
            if (challengeManager == null) {
                stopTimeout();
                isSafeToCapture = false;
                runOnUiThread(() -> tvStatus.setText("✅ Xác thực thành công!"));

                Intent result = new Intent();
                result.putExtra(RESULT_FACE_MATCHED, true);
                setResult(RESULT_OK, result);
                finish();
            } else {
                isProcessingFrame = false;
            }
        } else {
            verifyFailCount++;
            startTimeoutCount();

            if (verifyFailCount >= MAX_VERIFY_RETRIES_PER_LIVENESS) {
                verifyFailCount = 0;
                runOnUiThread(() -> tvStatus.setText("❌ Khuôn mặt không khớp! Vui lòng xác thực lại từ Bước 1/3..."));
                surfaceView.postDelayed(() -> {
                    if (livenessLogic != null && isSafeToCapture) {
                        livenessLogic.start();
                    }
                    isProcessingFrame = false;
                }, 1000);
            } else {
                runOnUiThread(() -> tvStatus.setText("Đang lấy nét lại khuôn mặt chính diện..."));
                surfaceView.postDelayed(() -> isProcessingFrame = false, 300);
            }
        }
    }

    // ==================== LUỒNG CHỤP THỦ CÔNG (REGISTER) ====================

    private void capturePhotoManual() {
        isSafeToCapture = false;
        btnCapture.setEnabled(false);
        tvStatus.setText("Đang phân tích ảnh...");

        if (camera == null) {
            Log.e(TAG, "camera NULL khi capturePhotoManual");
            resetCaptureState();
            return;
        }

        camera.setPreviewCallback(null);

        new Handler(getMainLooper()).postDelayed(() -> {
            if (camera == null) {
                resetCaptureState();
                return;
            }
            try {
                camera.takePicture(
                        null,
                        null,
                        (data, cam) -> {
                            if (data == null || data.length == 0) {
                                runOnUiThread(() -> {
                                    tvStatus.setText("Lỗi lấy dữ liệu ảnh! Hãy thử lại.");
                                    resetCaptureState();
                                });
                                return;
                            }
                            new Thread(() -> decodeAndRotateBitmap(data)).start();
                        }
                );
            } catch (Exception e) {
                Log.e(TAG, "Lỗi camera.takePicture", e);
                runOnUiThread(() -> {
                    tvStatus.setText("Không thể kết nối phần cứng camera!");
                    resetCaptureState();
                });
            }
        }, 300);
    }

    private void decodeAndRotateBitmap(byte[] data) {
        try {
            Bitmap srcBitmap = BitmapFactory.decodeByteArray(data, 0, data.length);
            if (srcBitmap == null) {
                runOnUiThread(() -> {
                    tvStatus.setText("Lỗi giải mã hình ảnh!");
                    resetCaptureState();
                });
                return;
            }

            Matrix matrix = new Matrix();
            matrix.postRotate(270);
            matrix.postScale(-1, 1);
            Bitmap rotatedBitmap = Bitmap.createBitmap(
                    srcBitmap, 0, 0,
                    srcBitmap.getWidth(), srcBitmap.getHeight(),
                    matrix, true);
            srcBitmap.recycle();

            runOnUiThread(() -> detectFaceOnMainThread(rotatedBitmap));

        } catch (Exception e) {
            Log.e(TAG, "Lỗi decodeAndRotateBitmap", e);
            runOnUiThread(() -> {
                tvStatus.setText("Lỗi xử lý ảnh.");
                resetCaptureState();
            });
        }
    }

    private void detectFaceOnMainThread(Bitmap rotatedBitmap) {
        InputImage image = InputImage.fromBitmap(rotatedBitmap, 0);

        faceDetector.process(image)
                .addOnSuccessListener(faces -> {
                    if (faces == null || faces.isEmpty()) {
                        rotatedBitmap.recycle();
                        tvStatus.setText("❌ Không tìm thấy khuôn mặt! Hãy thử lại.");
                        resetCaptureState();
                        return;
                    }

                    Face detectedFace = faces.get(0);
                    Rect bounds = detectedFace.getBoundingBox();
                    int x = Math.max(0, bounds.left);
                    int y = Math.max(0, bounds.top);
                    int w = Math.min(bounds.width(),  rotatedBitmap.getWidth()  - x);
                    int h = Math.min(bounds.height(), rotatedBitmap.getHeight() - y);

                    if (w <= 0 || h <= 0) {
                        rotatedBitmap.recycle();
                        tvStatus.setText("❌ Vùng khuôn mặt lỗi! Hãy thử lại.");
                        resetCaptureState();
                        return;
                    }

                    Bitmap croppedFace = Bitmap.createBitmap(rotatedBitmap, x, y, w, h);
                    rotatedBitmap.recycle();

                    backgroundExecutor.execute(() -> processEmbeddingAndSave(croppedFace));
                })
                .addOnFailureListener(e -> {
                    rotatedBitmap.recycle();
                    Log.e(TAG, "MLKit faceDetector thất bại", e);
                    tvStatus.setText("Lỗi phân tích: " + e.getMessage());
                    resetCaptureState();
                });
    }

    private void processEmbeddingAndSave(Bitmap croppedFace) {
        try {
            String duplicateId = checkDuplicateFace(croppedFace);
            if (duplicateId != null) {
                croppedFace.recycle();
                runOnUiThread(() -> {
                    tvStatus.setText("❌ Khuôn mặt đã tồn tại: " + duplicateId);
                    resetCaptureState();
                });
                return;
            }

            if (entityId != null && !entityId.isEmpty() && !entityId.equals("temp_capture")) {
                File existingFile = getAvatarFile(entityId);
                if (existingFile != null && existingFile.exists()) {
                    Bitmap oldBitmap = BitmapFactory.decodeFile(existingFile.getAbsolutePath());

                    if (oldBitmap != null) {
                        float[] oldEmbedding     = faceMatchHelper.getFaceEmbedding(oldBitmap);
                        float[] currentEmbedding = faceMatchHelper.getFaceEmbedding(croppedFace);
                        oldBitmap.recycle();

                        if (oldEmbedding == null || currentEmbedding == null) {
                            croppedFace.recycle();
                            runOnUiThread(() -> {
                                tvStatus.setText("❌ Không trích xuất được đặc trưng khuôn mặt! Hãy thử lại.");
                                resetCaptureState();
                            });
                            return;
                        }

                        boolean isOwner = faceMatchHelper.compareFaces(oldEmbedding, currentEmbedding);
                        if (!isOwner) {
                            croppedFace.recycle();
                            runOnUiThread(() -> {
                                tvStatus.setText("❌ Khuôn mặt không khớp với ảnh hiện tại!");
                                resetCaptureState();
                            });
                            return;
                        }
                    }
                }
            }

            runOnUiThread(() -> tvStatus.setText("✅ Xác thực thành công!"));
            savePhotoAndReturn(croppedFace);

        } catch (Exception e) {
            Log.e(TAG, "Lỗi processEmbeddingAndSave", e);
            croppedFace.recycle();
            runOnUiThread(() -> {
                tvStatus.setText("Lỗi xử lý embedding.");
                resetCaptureState();
            });
        }
    }

    // ==================== CÁC HÀM BỔ TRỢ ====================

    private File getTargetDir() {
        File dir = new File(getExternalFilesDir(null), targetFolder);
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private File getAvatarFile(String id) {
        File dir = getTargetDir();
        File avatar = new File(dir, "avatar_" + id + ".jpg");
        if (avatar.exists()) return avatar;
        File oldFace = new File(dir, "face_" + id + ".jpg");
        if (oldFace.exists()) return oldFace;
        return null;
    }

    private String checkDuplicateFace(Bitmap newFaceCrop) {
        File dir = getTargetDir();
        File[] files = dir.listFiles();
        if (files == null) return null;

        float[] newEmbedding = faceMatchHelper.getFaceEmbedding(newFaceCrop);
        if (newEmbedding == null) return null;

        for (File file : files) {
            String name = file.getName();

            if (name.startsWith("temp_")) continue;

            if (entityId != null && !entityId.isEmpty()) {
                if (name.equals("avatar_" + entityId + ".jpg") || name.equals("face_" + entityId + ".jpg")) {
                    continue;
                }
            }

            if (file.isFile() && name.endsWith(".jpg")) {
                try {
                    Bitmap existing = BitmapFactory.decodeFile(file.getAbsolutePath());
                    if (existing != null) {
                        float[] existingEmbedding = faceMatchHelper.getFaceEmbedding(existing);
                        existing.recycle();
                        if (existingEmbedding != null
                                && faceMatchHelper.compareFaces(existingEmbedding, newEmbedding)) {
                            return name.replace("avatar_", "")
                                    .replace("face_", "")
                                    .replace(".jpg", "");
                        }
                    }
                } catch (Exception e) {
                    Log.e(TAG, "Lỗi quét file: " + name, e);
                }
            }
        }
        return null;
    }

    private void resetCaptureState() {
        runOnUiThread(() -> {
            try {
                if (camera != null) {
                    camera.startPreview();
                    camera.setPreviewCallback(this);
                }
            } catch (Exception e) {
                Log.e(TAG, "Lỗi restart preview", e);
            }
            isSafeToCapture   = true;
            isProcessingFrame = false;
            btnCapture.setEnabled(true);
        });
    }

    private void savePhotoAndReturn(Bitmap bitmap) {
        File dir = getTargetDir();

        String tempFileName = "temp_avatar_" + (entityId != null ? entityId : "new") + "_" + System.currentTimeMillis() + ".jpg";
        File tempPhotoFile = new File(dir, tempFileName);

        try (FileOutputStream fos = new FileOutputStream(tempPhotoFile)) {
            bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos);
        } catch (IOException e) {
            Log.e(TAG, "Lỗi ghi file ảnh tạm", e);
            runOnUiThread(() -> {
                tvStatus.setText("Lỗi lưu ảnh. Hãy thử lại.");
                resetCaptureState();
            });
            return;
        } finally {
            bitmap.recycle();
        }

        Intent result = new Intent();
        result.putExtra(RESULT_PHOTO_PATH,   tempPhotoFile.getAbsolutePath());
        result.putExtra(RESULT_FACE_MATCHED, true);
        setResult(RESULT_OK, result);
        finish();
    }

    // ==================== SURFACE CALLBACKS ====================

    @Override
    public void surfaceCreated(@NonNull SurfaceHolder holder) {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) {
            startCamera();
        }
    }

    @Override
    public void surfaceChanged(@NonNull SurfaceHolder holder, int format, int width, int height) {
        if (camera != null) {
            try {
                camera.stopPreview();
                camera.setPreviewDisplay(holder);
                camera.setPreviewCallback(this);
                camera.startPreview();
                isSafeToCapture = true;
            } catch (Exception e) {
                Log.e(TAG, "surfaceChanged error", e);
            }
        }
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        releaseCamera();
    }

    private void releaseCamera() {
        if (camera != null) {
            isSafeToCapture = false;
            camera.setPreviewCallback(null);
            camera.stopPreview();
            camera.release();
            camera = null;
        }
    }
}