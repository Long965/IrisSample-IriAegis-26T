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

    public static final String EXTRA_FOLDER  = "folder";
    public static final String FOLDER_STUDENTS = "students";
    public static final String FOLDER_ADMINS   = "admins";

    public static final String MODE_REGISTER = "register";
    public static final String MODE_CHECKIN  = "checkin";

    // ── Extras trả về ──────────────────────────────────────────────────────────
    public static final String RESULT_PHOTO_PATH   = "photo_path";
    public static final String RESULT_FACE_MATCHED = "face_matched";

    // ── Views ──────────────────────────────────────────────────────────────────
    private SurfaceView     surfaceView;
    private TextView        tvStatus;
    private Button          btnCapture;
    private Button          btnCancel;
    private View            vFlashOverlay;
    private FaceOverlayView faceOverlayView; // Lớp phủ khung hình dáng khuôn mặt người

    // ── Camera & AI ───────────────────────────────────────────────────────────
    private Camera              camera;
    private FaceDetector        faceDetector;
    private FaceMatchHelper     faceMatchHelper;
    private ExecutorService     backgroundExecutor;
    private LivenessLogic       livenessLogic;
    private AntiSpoofHelper     antiSpoofHelper;
    private DeepfakeSpoofHelper deepfakeSpoofHelper;

    // Trạng thái chạy song song Deepfake 6 kênh (cập nhật callback trên main thread)
    private volatile DeepfakeSpoofHelper.Status latestDeepfakeStatus = DeepfakeSpoofHelper.Status.PENDING;
    private volatile float latestDeepfakeMeanProb = Float.NaN;
    private volatile boolean isDeepfakeRejected = false;

    // ── Trạng thái Red/Blue Flash Challenge Continuous ────────────────────────
    // colorFlashPhase: 0=Wait/Off, 1=RED (#FF0000), 2=BLUE (#0000FF), 3=BASELINE (Trước khi nháy)
    private volatile boolean isContinuousFlashing = false;
    private volatile int colorFlashPhase = 0;
    private float[] rgbBaseline  = new float[]{0f, 0f, 0f};
    private float[] rgbRedFlash  = new float[]{0f, 0f, 0f};
    private float[] rgbBlueFlash = new float[]{0f, 0f, 0f};
    private int baseSampleCount  = 0;
    private int redSampleCount   = 0;
    private int blueSampleCount  = 0;

    // Lưu vị trí khuôn mặt ngay trước và trong khi nháy Flash để đo đúng vùng da mặt
    private volatile Rect lastFaceBounds = null;
    private volatile float lastFaceEulerY = 0f;
    private volatile float lastFaceEulerX = 0f;

    private Handler flashHandler = new Handler(Looper.getMainLooper());
    private Runnable flashLoopRunnable;

    // ── Trạng thái ────────────────────────────────────────────────────────────
    private volatile boolean isSafeToCapture    = false;
    private volatile boolean isProcessingFrame  = false;
    private volatile boolean isFaceInsideCircle = false; // Cờ kiểm tra khuôn mặt nằm trong khung mặt

    private int verifyFailCount = 0;
    private static final int MAX_VERIFY_RETRIES_PER_LIVENESS = 3;

    // ── Dữ liệu từ Intent ─────────────────────────────────────────────────────
    private String  entityId;           // student_id hoặc admin_id
    private String  existingPhotoPath;
    private boolean isAutoCheckinMode = false;
    private String  targetFolder;       // "students" hoặc "admins"

    // ── Timeout (chỉ dùng ở chế độ checkin) ──────────────────────────────────
    private final Handler timeoutHandler = new Handler();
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

        /**
         * Tạo đường cong khép kín theo đúng hình dáng khuôn mặt người (Oval đứng tỉ lệ 1:1.32,
         * phần vòm trán/thái dương tròn đầy và thuôn nhẹ xuống vùng cằm).
         */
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

                // Hệ số (1 - 0.10 * sinT) giúp nửa trên (trán) rộng tự nhiên và nửa dưới (hàm/cằm) thuôn gọn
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

            // 1. Vẽ vùng nền xung quanh (Mặc định đen mờ, khi chớp Flash sẽ đổi sang Đỏ/Xanh)
            canvas.drawRect(0, 0, width, height, paintBackground);

            // 2. Đục lỗ trong suốt ở giữa theo đúng khung khuôn mặt (không bao giờ bị che bởi màu Flash)
            canvas.drawPath(faceContourPath, paintTransparent);

            // 3. Vẽ đường viền bao quanh khung khuôn mặt
            canvas.drawPath(faceContourPath, paintBorder);
        }

        public void setBorderColor(int color) {
            if (paintBorder.getColor() != color) {
                paintBorder.setColor(color);
                invalidate();
            }
        }

        /**
         * Đổi màu phần viền nền bên ngoài khung mặt (dùng khi nháy Flash Đỏ/Xanh mà không che mặt)
         */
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

        //đóng Activity trước khi app tăng độ sáng màn hình
        StreamSecurityHelper.SecurityCheckResult secResult = StreamSecurityHelper.checkEnvironment(this);
        if (!secResult.isSafe) {
            Toast.makeText(this, "❌ " + secResult.reason, Toast.LENGTH_LONG).show();
            Intent result = new Intent();
            result.putExtra(RESULT_FACE_MATCHED, false);
            setResult(RESULT_OK, result);
            finish();
            return;
        }

        // Đảm bảo độ sáng màn hình ở mức tối đa (100%) để Flash Challenge phát phản xạ ánh sáng chuẩn xác ngay cả khi độ sáng điện thoại < 30%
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

        // Luôn ẩn vFlashOverlay toàn màn hình để ánh sáng chớp chỉ xuất hiện ở viền ngoài của faceOverlayView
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

        faceMatchHelper     = new FaceMatchHelper(this);
        antiSpoofHelper     = new AntiSpoofHelper(this);
        deepfakeSpoofHelper = new DeepfakeSpoofHelper(this);
        backgroundExecutor  = Executors.newSingleThreadExecutor();

        FaceDetectorOptions options = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .setMinFaceSize(0.25f)
                .build();
        faceDetector = FaceDetection.getClient(options);

        livenessLogic = new LivenessLogic(new LivenessLogic.OnLivenessStateChangeListener() {
            @Override
            public void onStateChanged(LivenessLogic.State newState, String instructionMessage) {
                runOnUiThread(() -> tvStatus.setText(instructionMessage));
            }

            @Override
            public void onRequestFlashChallenge() {
                startSingleColorFlashChallenge();
            }

            @Override
            public void onLivenessCompleted() {
                verifyFailCount = 0;
                resetDeepfakeCycle();
                runOnUiThread(() -> tvStatus.setText("✅ Liveness hợp lệ! Đang kiểm tra chống giả mạo & so khớp khuôn mặt..."));
            }

            @Override
            public void onLivenessFailed(String reason) {
                stopTimeout();
                stopContinuousColorFlash();
                isSafeToCapture = false;
                runOnUiThread(() -> {
                    tvStatus.setText("❌ " + reason);
                    Toast.makeText(FaceCaptureActivity.this, reason, Toast.LENGTH_LONG).show();
                    if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.RED);
                });
                // Tự động trở về màn hình điểm danh sau 1.5 giây
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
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
            resetDeepfakeCycle();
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
            stopContinuousColorFlash();
            setResult(RESULT_CANCELED);
            finish();
        });

        checkCameraPermission();
    }

    private void resetDeepfakeCycle() {
        latestDeepfakeStatus = DeepfakeSpoofHelper.Status.PENDING;
        latestDeepfakeMeanProb = Float.NaN;
        isDeepfakeRejected = false;
        if (deepfakeSpoofHelper != null) {
            deepfakeSpoofHelper.reset();
        }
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

    private void setWindowBrightnessMax() {
        try {
            android.view.Window window = getWindow();
            if (window != null) {
                window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                WindowManager.LayoutParams layoutParams = window.getAttributes();
                layoutParams.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL; // 1.0f (100% độ sáng màn hình tối đa)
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
        stopContinuousColorFlash();
        releaseCamera();
        if (livenessLogic       != null) livenessLogic.reset();
        if (antiSpoofHelper     != null) antiSpoofHelper.close();
        if (deepfakeSpoofHelper != null) deepfakeSpoofHelper.close();
        if (faceDetector        != null) faceDetector.close();
        if (faceMatchHelper     != null) faceMatchHelper.close();
        if (backgroundExecutor  != null) backgroundExecutor.shutdown();
        super.onDestroy();
    }

    // ==================== TIMEOUT ====================

    private void startTimeoutCount() {
        if (isTimeoutStarted) return;
        isTimeoutStarted = true;

        timeoutRunnable = () -> {
            isSafeToCapture   = false;
            isProcessingFrame = true;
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
        if (timeoutHandler != null && timeoutRunnable != null) {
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

    // ==================== AE/AWB LOCK & RED/BLUE SPECTRUM FLASH (CHỈ NHÁY VIỀN NGOÀI) ====================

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

    private void startSingleColorFlashChallenge() {
        runOnUiThread(() -> {
            if (faceOverlayView == null) return;

            // Tự động đẩy độ sáng màn hình lên 100% để ánh sáng chớp phản chiếu đủ mạnh vào khuôn mặt người thật
            setWindowBrightnessMax();

            isContinuousFlashing = true;
            colorFlashPhase = 3; // Pha 3: Thu mẫu Baseline (Màu da gốc trước khi nháy)
            rgbBaseline  = new float[]{0f, 0f, 0f};
            rgbRedFlash  = new float[]{0f, 0f, 0f};
            rgbBlueFlash = new float[]{0f, 0f, 0f};
            baseSampleCount = 0;
            redSampleCount  = 0;
            blueSampleCount = 0;

            // Đảm bảo vFlashOverlay luôn ẩn để KHÔNG che vị trí khuôn mặt ở giữa
            if (vFlashOverlay != null) {
                vFlashOverlay.setVisibility(View.GONE);
            }

            // Khóa cứng Auto-Exposure (AE) và Auto-White-Balance (AWB) phần cứng camera
            lockCameraAutoExposureAndWhiteBalance(true);

            Handler mainHandler = new Handler(Looper.getMainLooper());

            // Sau 150ms thu mẫu Baseline -> Đổi vùng viền ngoài sang ĐỎ TƯƠI (#FF0000), giữa mặt vẫn trong suốt
            mainHandler.postDelayed(() -> {
                if (!isContinuousFlashing) return;
                colorFlashPhase = 0;
                if (faceOverlayView != null) {
                    faceOverlayView.setMaskColor(Color.parseColor("#FF0000"));
                }

                // Chờ 150ms cho viền Đỏ và camera đồng bộ rồi thu mẫu trong 350ms
                mainHandler.postDelayed(() -> {
                    if (isContinuousFlashing) colorFlashPhase = 1;
                }, 150);

                // Kết thúc pha Đỏ, chuyển vùng viền ngoài sang XANH DƯƠNG (#0000FF), giữa mặt vẫn trong suốt
                mainHandler.postDelayed(() -> {
                    if (!isContinuousFlashing) return;
                    colorFlashPhase = 0;
                    if (faceOverlayView != null) {
                        faceOverlayView.setMaskColor(Color.parseColor("#0000FF"));
                    }

                    // Chờ 150ms cho viền Xanh và camera đồng bộ rồi thu mẫu trong 350ms
                    mainHandler.postDelayed(() -> {
                        if (isContinuousFlashing) colorFlashPhase = 2;
                    }, 150);

                    mainHandler.postDelayed(() -> {
                        // Trả vùng viền ngoài về lại màu đen mờ mặc định
                        if (faceOverlayView != null) {
                            faceOverlayView.resetMaskColor();
                        }
                        colorFlashPhase = 0;
                        lockCameraAutoExposureAndWhiteBalance(false);

                        float shift = calculateRedBlueShiftValue();
                        boolean passed = evaluateRedBlueRatioCycle();

                        // Chờ 220ms sau khi tắt Flash để camera cân bằng sáng lại trước khi cắt ảnh MobileFaceNet
                        mainHandler.postDelayed(() -> {
                            isContinuousFlashing = false;
                            if (livenessLogic != null) {
                                livenessLogic.onFlashChallengeResult(passed, shift);
                            }
                        }, 220);
                    }, 500);
                }, 500);
            }, 150);
        });
    }

    private void stopContinuousColorFlash() {
        isContinuousFlashing = false;
        colorFlashPhase = 0;
        lockCameraAutoExposureAndWhiteBalance(false);

        if (flashHandler != null && flashLoopRunnable != null) {
            flashHandler.removeCallbacks(flashLoopRunnable);
        }
        runOnUiThread(() -> {
            if (vFlashOverlay != null) {
                vFlashOverlay.setVisibility(View.GONE);
            }
            if (faceOverlayView != null) {
                faceOverlayView.resetMaskColor();
            }
        });
    }

    private float calculateRedBlueShiftValue() {
        float ratioRedInRedFlash  = rgbRedFlash[0]  / (rgbRedFlash[2]  + 1.0f);
        float ratioRedInBlueFlash = rgbBlueFlash[0] / (rgbBlueFlash[2] + 1.0f);
        return ratioRedInRedFlash - ratioRedInBlueFlash;
    }

    private boolean evaluateRedBlueRatioCycle() {
        // 1. Tuyệt đối KHÔNG cho qua nếu không thu thập được mẫu hoặc mất khuôn mặt trong lúc nháy Flash
        if (redSampleCount == 0 || blueSampleCount == 0 || lastFaceBounds == null) {
            Log.w(TAG, "Flash thất bại: Không thu thập đủ mẫu hoặc mất dấu khuôn mặt");
            return false;
        }

        // 2. Nếu trong lúc nháy Flash mà khuôn mặt trong video vẫn quay nghiêng quá 15 độ -> Loại
        if (Math.abs(lastFaceEulerY) > 15.0f || Math.abs(lastFaceEulerX) > 15.0f) {
            Log.w(TAG, "Flash thất bại: Khuôn mặt không giữ thẳng trong lúc kiểm tra ánh sáng");
            return false;
        }

        float rRed  = rgbRedFlash[0],  gRed  = rgbRedFlash[1],  bRed  = rgbRedFlash[2];
        float rBlue = rgbBlueFlash[0], gBlue = rgbBlueFlash[1], bBlue = rgbBlueFlash[2];

        // 3. Chống màn hình điện thoại tự phát sáng quá gắt (Backlight/Specular Glare Saturation)
        float lumaRed  = 0.299f * rRed  + 0.587f * gRed  + 0.114f * bRed;
        float lumaBlue = 0.299f * rBlue + 0.587f * gBlue + 0.114f * bBlue;
        if (lumaRed > 240.0f && lumaBlue > 240.0f) {
            Log.w(TAG, "Flash thất bại: Phát hiện độ chói đèn nền màn hình quá cao (LumaRed=" + lumaRed + ", LumaBlue=" + lumaBlue + ")");
            return false;
        }

        float ratioRedInRedFlash  = rRed  / (bRed  + 1.0f);
        float ratioRedInBlueFlash = rBlue / (bBlue + 1.0f);
        float redBlueShift        = ratioRedInRedFlash - ratioRedInBlueFlash;

        // 4. Tính sắc độ chuẩn hóa (Chromaticity) để loại bỏ nhiễu do thay đổi độ sáng đơn thuần của video
        float sumRed  = rRed  + gRed  + bRed  + 1e-3f;
        float sumBlue = rBlue + gBlue + bBlue + 1e-3f;
        float normRedShift  = (rRed / sumRed)   - (rBlue / sumBlue); // Phải dương khi nháy Đỏ
        float normBlueShift = (bBlue / sumBlue) - (bRed / sumRed);   // Phải dương khi nháy Xanh

        // 5. So sánh sự thay đổi màu sắc thực tế so với màu da Baseline trước khi nháy Flash
        boolean baseCheckPassed = true;
        if (baseSampleCount > 0) {
            float rBase = rgbBaseline[0];
            float bBase = rgbBaseline[2];
            // Kênh Red phải tăng khi chớp Đỏ, kênh Blue phải tăng khi chớp Xanh so với Baseline da gốc
            float redGainFromBase  = rRed - rBase;
            float blueGainFromBase = bBlue - bBase;
            baseCheckPassed = (redGainFromBase >= -2.0f) && (blueGainFromBase >= -2.0f);
        }

        // 6. Ngưỡng an toàn thực tế khi nháy viền ngoài (redBlueShift >= 0.008f và normShift >= 0.0010f)
        boolean shiftPassed = (redBlueShift >= 0.008f)
                && (normRedShift >= 0.0010f)
                && (normBlueShift >= 0.0010f)
                && (ratioRedInRedFlash > ratioRedInBlueFlash)
                && baseCheckPassed;

        Log.d(TAG, String.format(
                "Flash Check -> R/B_Red: %.3f, R/B_Blue: %.3f, Shift: %.3f, normR: %.3f, normB: %.3f => PASS: %b",
                ratioRedInRedFlash, ratioRedInBlueFlash, redBlueShift, normRedShift, normBlueShift, shiftPassed));

        return shiftPassed;
    }

    /**
     * Chỉ lấy mẫu RGB vùng lõi da mặt (co vào 22% từ BoundingBox của ML Kit)
     * để loại bỏ hoàn toàn bức tường phía sau (khi đứng xa) và ngón tay/viền máy (khi dùng video).
     */
    private float[] calculateFaceCoreRGB(byte[] nv21Data, int width, int height, Rect faceBoundsRot270) {
        if (nv21Data == null || width <= 0 || height <= 0) return new float[]{0f, 0f, 0f};

        int startX = width * 3 / 8;
        int endX   = width * 5 / 8;
        int startY = height * 3 / 8;
        int endY   = height * 5 / 8;

        // Ánh xạ từ hệ tọa độ ảnh xoay 270 độ (rotW = height, rotH = width) về mảng NV21 gốc (width x height)
        if (faceBoundsRot270 != null && faceBoundsRot270.width() > 20 && faceBoundsRot270.height() > 20) {
            int padX = (int) (faceBoundsRot270.width()  * 0.22f);
            int padY = (int) (faceBoundsRot270.height() * 0.22f);

            int coreLeft   = faceBoundsRot270.left   + padX;
            int coreRight  = faceBoundsRot270.right  - padX;
            int coreTop    = faceBoundsRot270.top    + padY;
            int coreBottom = faceBoundsRot270.bottom - padY;

            int mappedStartY = Math.max(0, Math.min(height - 1, coreLeft));
            int mappedEndY   = Math.max(0, Math.min(height,     coreRight));
            int mappedStartX = Math.max(0, Math.min(width - 1,  width - coreBottom));
            int mappedEndX   = Math.max(0, Math.min(width,      width - coreTop));

            if (mappedEndX - mappedStartX >= 12 && mappedEndY - mappedStartY >= 12) {
                startX = mappedStartX;
                endX   = mappedEndX;
                startY = mappedStartY;
                endY   = mappedEndY;
            }
        }

        int frameSize = width * height;
        long sumR = 0, sumG = 0, sumB = 0;
        int count = 0;

        for (int y = startY; y < endY; y += 4) {
            for (int x = startX; x < endX; x += 4) {
                int yIndex  = y * width + x;
                int uvIndex = frameSize + (y >> 1) * width + (x & ~1);

                if (uvIndex + 1 < nv21Data.length) {
                    int yVal = nv21Data[yIndex] & 0xFF;
                    int vVal = (nv21Data[uvIndex] & 0xFF) - 128;
                    int uVal = (nv21Data[uvIndex + 1] & 0xFF) - 128;

                    int r = (int) (yVal + 1.402f * vVal);
                    int g = (int) (yVal - 0.34414f * uVal - 0.71414f * vVal);
                    int b = (int) (yVal + 1.772f * uVal);

                    sumR += Math.max(0, Math.min(255, r));
                    sumG += Math.max(0, Math.min(255, g));
                    sumB += Math.max(0, Math.min(255, b));
                    count++;
                }
            }
        }

        if (count == 0) return new float[]{0f, 0f, 0f};
        return new float[]{sumR / (float) count, sumG / (float) count, sumB / (float) count};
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

        boolean isPerformingChallenge = (livenessLogic != null
                && livenessLogic.getCurrentState() != LivenessLogic.State.IDLE
                && livenessLogic.getCurrentState() != LivenessLogic.State.WAITING_FOR_FACE);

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

    // ==================== LUỒNG PREVIEW (TỰ ĐỘNG CHECKIN) ====================

    @Override
    public void onPreviewFrame(byte[] data, Camera camera) {
        if (!isAutoCheckinMode || !isSafeToCapture) return;

        // Lấy mẫu RGB vùng lõi da mặt theo 3 pha: Baseline (3), ĐỎ (1), XANH DƯƠNG (2)
        if (isContinuousFlashing) {
            try {
                Camera.Size size = camera.getParameters().getPreviewSize();
                int phase = colorFlashPhase;
                if (phase == 1 || phase == 2 || phase == 3) {
                    float[] sample = calculateFaceCoreRGB(data, size.width, size.height, lastFaceBounds);
                    if (phase == 3) {
                        for (int i = 0; i < 3; i++) {
                            rgbBaseline[i] = (rgbBaseline[i] * baseSampleCount + sample[i]) / (baseSampleCount + 1);
                        }
                        baseSampleCount++;
                    } else if (phase == 1) {
                        for (int i = 0; i < 3; i++) {
                            rgbRedFlash[i] = (rgbRedFlash[i] * redSampleCount + sample[i]) / (redSampleCount + 1);
                        }
                        redSampleCount++;
                    } else if (phase == 2) {
                        for (int i = 0; i < 3; i++) {
                            rgbBlueFlash[i] = (rgbBlueFlash[i] * blueSampleCount + sample[i]) / (blueSampleCount + 1);
                        }
                        blueSampleCount++;
                    }
                }
            } catch (Exception e) {
                Log.e(TAG, "Flash sample error", e);
            }
            return;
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
                        if (faces == null || faces.isEmpty()) {
                            lastFaceBounds = null;
                            isFaceInsideCircle = false;
                            resetDeepfakeCycle();
                            runOnUiThread(() -> {
                                if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.WHITE);
                            });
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
                        lastFaceEulerY = detectedFace.getHeadEulerAngleY();
                        lastFaceEulerX = detectedFace.getHeadEulerAngleX();

                        // Kiểm tra khuôn mặt nằm trong khung hình dáng mặt người
                        isFaceInsideCircle = checkFaceInCircle(lastFaceBounds, size.width, size.height);
                        if (!isFaceInsideCircle) {
                            runOnUiThread(() -> {
                                if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.WHITE);
                                tvStatus.setText("Vui lòng đặt khuôn mặt vừa vặn vào trong khung");
                            });
                            isProcessingFrame = false;
                            return;
                        } else {
                            runOnUiThread(() -> {
                                if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.GREEN);
                            });
                        }

                        // Kiểm tra Liveness (chớp mắt + lắc đầu 3D + flash)
                        if (livenessLogic != null) {
                            livenessLogic.processFace(detectedFace);

                            if (!livenessLogic.isCompleted()) {
                                isProcessingFrame = false;
                                return;
                            }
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

                                // Đối xứng lại trục X vì rotatedBitmap đã postScale(-1, 1)
                                int mirroredLeft = rotatedBitmap.getWidth() - bounds.right;

                                // 1. Cắt sát mặt (Tight Crop) đúng tọa độ đã lật gương cho MobileFaceNet
                                int tx = Math.max(0, mirroredLeft);
                                int ty = Math.max(0, bounds.top);
                                int tw = Math.min(bounds.width(),  rotatedBitmap.getWidth()  - tx);
                                int th = Math.min(bounds.height(), rotatedBitmap.getHeight() - ty);

                                // 2. Cắt rộng (Expanded Crop 2.7x) đúng tâm đã lật gương cho MiniVision AI Anti-Spoofing
                                int centerX = rotatedBitmap.getWidth() - bounds.centerX();
                                int centerY = bounds.centerY();
                                int maxDim  = (int) (Math.max(bounds.width(), bounds.height()) * 2.7f / 2.0f);

                                int ex = Math.max(0, centerX - maxDim);
                                int ey = Math.max(0, centerY - maxDim);
                                int ew = Math.min(rotatedBitmap.getWidth()  - ex, maxDim * 2);
                                int eh = Math.min(rotatedBitmap.getHeight() - ey, maxDim * 2);

                                // 3. Gửi frame đã xoay/lật gương song song cho DeepfakeSpoofHelper (6 kênh)
                                if (deepfakeSpoofHelper != null && deepfakeSpoofHelper.isModelLoaded() && !isDeepfakeRejected) {
                                    Bitmap deepfakeFrameCopy = rotatedBitmap.copy(Bitmap.Config.ARGB_8888, false);
                                    if (deepfakeFrameCopy != null) {
                                        deepfakeSpoofHelper.processFrame(deepfakeFrameCopy, result -> {
                                            latestDeepfakeStatus = result.getStatus();
                                            latestDeepfakeMeanProb = result.getMeanFakeProb();
                                            Log.i(TAG, "Deepfake result: " + result);

                                            if (result.getStatus() == DeepfakeSpoofHelper.Status.FAKE
                                                    && !isDeepfakeRejected && isSafeToCapture) {
                                                isDeepfakeRejected = true;
                                                stopTimeout();
                                                stopContinuousColorFlash();
                                                isSafeToCapture = false;
                                                isProcessingFrame = false;
                                                if (livenessLogic != null) {
                                                    livenessLogic.fail(String.format(
                                                            "Phát hiện video/ảnh giả mạo! (Deepfake: %.2f)",
                                                            result.getMeanFakeProb()));
                                                }
                                            }
                                        });
                                        deepfakeFrameCopy.recycle();
                                    }
                                }

                                if (isDeepfakeRejected) {
                                    rotatedBitmap.recycle();
                                    isProcessingFrame = false;
                                    return;
                                }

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
        if (isDeepfakeRejected) {
            if (!expandedFaceCrop.isRecycled()) expandedFaceCrop.recycle();
            if (!tightFaceCrop.isRecycled()) tightFaceCrop.recycle();
            isProcessingFrame = false;
            return;
        }

        // ── Bước 1: Kiểm tra Passive Liveness AI (MiniVision Anti-Spoofing) trên ảnh cắt rộng ──
        if (antiSpoofHelper != null && antiSpoofHelper.isModelLoaded()) {
            AntiSpoofHelper.AntiSpoofResult spoofResult = antiSpoofHelper.classifyFace(expandedFaceCrop);
            expandedFaceCrop.recycle();

            if (!spoofResult.isReal()) {
                Log.w(TAG, "Phát hiện thiết bị giả mạo / quay lại màn hình! RealScore: " + spoofResult.getRealScore() + ", SpoofScore: " + spoofResult.getSpoofScore());
                tightFaceCrop.recycle();
                if (livenessLogic != null) {
                    livenessLogic.fail(String.format("Phát hiện video/ảnh giả mạo! RealScore: %.2f", spoofResult.getRealScore()));
                }
                isProcessingFrame = false;
                return;
            }
        } else {
            expandedFaceCrop.recycle();
        }

        // ── Bước 2: Chờ Deepfake 6 kênh chốt REAL (chạy song song với AntiSpoofHelper) ──
        if (deepfakeSpoofHelper != null && deepfakeSpoofHelper.isModelLoaded()) {
            if (latestDeepfakeStatus == DeepfakeSpoofHelper.Status.FAKE) {
                tightFaceCrop.recycle();
                if (!isDeepfakeRejected && livenessLogic != null) {
                    isDeepfakeRejected = true;
                    livenessLogic.fail(String.format(
                            "Phát hiện video/ảnh giả mạo! (Deepfake: %.2f)", latestDeepfakeMeanProb));
                }
                isProcessingFrame = false;
                return;
            }
            if (latestDeepfakeStatus != DeepfakeSpoofHelper.Status.REAL) {
                tightFaceCrop.recycle();
                runOnUiThread(() -> tvStatus.setText("Đang phân tích chống giả mạo bằng AI..."));
                isProcessingFrame = false;
                return;
            }
        }

        // ── Bước 3: So khớp khuôn mặt (MobileFaceNet) khi cả 2 model đã xác nhận REAL ──
        if (existingPhotoPath == null || !new File(existingPhotoPath).exists()) {
            tightFaceCrop.recycle();
            isProcessingFrame = false;
            return;
        }

        // Giải mã ảnh đại diện ở độ phân giải gốc (KHÔNG dùng inSampleSize = 2)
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
            stopTimeout();
            isSafeToCapture = false;
            runOnUiThread(() -> tvStatus.setText("✅ Xác thực thành công!"));

            Intent result = new Intent();
            result.putExtra(RESULT_FACE_MATCHED, true);
            setResult(RESULT_OK, result);
            finish();
        } else {
            verifyFailCount++;
            startTimeoutCount();

            if (verifyFailCount >= MAX_VERIFY_RETRIES_PER_LIVENESS) {
                verifyFailCount = 0;
                resetDeepfakeCycle();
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
            // ── Bước 1: Luôn kiểm tra trùng khuôn mặt với các sinh viên khác trước ──
            String duplicateId = checkDuplicateFace(croppedFace);
            if (duplicateId != null) {
                croppedFace.recycle();
                runOnUiThread(() -> {
                    tvStatus.setText("❌ Khuôn mặt đã tồn tại: " + duplicateId);
                    resetCaptureState();
                });
                return;
            }

            // ── Bước 2: Nếu đã có avatar cũ → kiểm tra khớp chủ ──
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

            // Hợp lệ hoàn toàn → lưu dạng ảnh tạm và trả về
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
