package com.iritech.irissample;

import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.FaceModelConfig;
import com.iritech.irissample.face.Face512EmbeddingExtractor;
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
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.google.mlkit.vision.face.FaceLandmark;
import android.graphics.PointF;
import com.iritech.irissample.database.face.DuplicateCheckResult;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.flash.FlashPalette;
import com.iritech.irissample.flash.FlashFrame;
import com.iritech.irissample.flash.FlashEvaluator;
import com.iritech.irissample.flash.FlashSession;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;

public class FaceCaptureActivity extends AppCompatActivity
        implements SurfaceHolder.Callback, Camera.PreviewCallback {

    private static final String TAG = "FaceCaptureActivity";
    private static final int REQUEST_CAMERA_PERMISSION = 100;

    // ── Extras truyền vào ──────────────────────────────────────────────────────
    public static final String EXTRA_STUDENT_ID     = "student_id";
    public static final String EXTRA_ENTITY_ID      = "entity_id";
    public static final String EXTRA_EXISTING_PHOTO = "existing_photo";
    public static final String EXTRA_MODE           = "mode";
    public static final String EXTRA_PHOTO_ONLY     = "photo_only";

    public static final String EXTRA_FOLDER  = "folder";
    public static final String FOLDER_STUDENTS = "students";
    public static final String FOLDER_ADMINS   = "admins";

    public static final String MODE_REGISTER = "register";
    public static final String MODE_CHECKIN  = "checkin";
    static final String MODE_QR_CHECKIN = "qr_checkin";
    static final String EXTRA_QR_IDENTITY = "qr_identity";
    static final String MODE_FACE_REQUEST = "student_face_request";
    static final String RESULT_FACE_JPEG = "student_face_jpeg";
    private boolean studentRegistration;
    private boolean qrCheckin;

    private boolean currentQrStudent() {
        StudentSession student = StudentSession.current(this);
        return student != null && student.qrIdentity.equals(getIntent().getStringExtra(EXTRA_QR_IDENTITY));
    }

    // ── Extras trả về ──────────────────────────────────────────────────────────
    public static final String RESULT_PHOTO_PATH     = "photo_path";
    public static final String RESULT_FACE_MATCHED   = "face_matched";
    public static final String RESULT_FACE_EMBEDDING = "face_embedding";
    // MBF/R50 512D - chỉ sử dụng khi bật tích hợp MBF/R50
    public static final String EXTRA_ENABLE_MBF =
            "enable_mbf";

    public static final String RESULT_MBF_EMBEDDING =
            "mbf_embedding";

    // ── Liveness (Nhóm 4) ─────────────────────────────────────────────────────
    /** Legacy extra retained for callers; check-in always requires Liveness. */
    public static final String EXTRA_REQUIRE_LIVENESS = "require_liveness";
    /** Extra trả về: true nếu thất bại do Liveness/chống giả mạo (kèm RESULT_FACE_MATCHED=false). */
    public static final String RESULT_LIVENESS_FAILED = "liveness_failed";
    private static final int  MAX_VERIFY_RETRIES_PER_LIVENESS = 3;
    private static final long LIVENESS_FAIL_EXIT_DELAY_MS     = 1500L;

    // ── Views ──────────────────────────────────────────────────────────────────
    private SurfaceView surfaceView;
    private TextView    tvStatus;
    private Button      btnCapture;
    private Button      btnCancel;

    // ── Camera & AI ───────────────────────────────────────────────────────────
    private Camera          camera;
    private FaceDetector    faceDetector;
    private FaceMatchHelper faceMatchHelper;
    private Face512EmbeddingExtractor mbf512Helper;
    private ExecutorService backgroundExecutor;
    private volatile boolean stopped;
    private volatile boolean ready;
    private float[] referenceEmbedding;
    private float[] referenceMbf512Embedding;
    private int imageRotation = 270;

    // ── Trạng thái ────────────────────────────────────────────────────────────
    private volatile boolean isSafeToCapture   = false;
    private volatile boolean isProcessingFrame = false;

    // ── Dữ liệu từ Intent ─────────────────────────────────────────────────────
    private String  entityId;           // student_id hoặc admin_id
    private String  existingPhotoPath;
    private boolean isAutoCheckinMode = false;
    private boolean photoOnly;
    private boolean serverLogin;
    private String  targetFolder;       // "students" hoặc "admins"
    private boolean mbfEnabled = false;
    // ── Timeout (chỉ dùng ở chế độ checkin) ──────────────────────────────────
    private final Handler timeoutHandler = new Handler(Looper.getMainLooper());
    private Runnable timeoutRunnable;
    private boolean  isTimeoutStarted = false;

    // Liveness is mandatory for every check-in, including photo-only verification.
    private boolean         livenessEnabled = false;
    private final FaceCaptureLivenessGate recognitionGate = new FaceCaptureLivenessGate();
    private FaceOverlayView faceOverlayView;
    private LivenessLogic   livenessLogic;
    private LivenessLogic.State lastLivenessState;
    private volatile AntiSpoofHelper antiSpoofHelper;
    private final ExecutorService objectDetectorExecutor = Executors.newSingleThreadExecutor();
    private final ObjectScanWindow objectScans = new ObjectScanWindow();
    // Only the detector worker accesses this interpreter.
    private SpoofObjectDetectorHelper objectDetector;
    private final Handler   livenessHandler = new Handler(Looper.getMainLooper());
    private volatile int    verifyFailCount = 0;

    // Flash state is confined to the main thread; each async detector callback carries its session/step.
    private volatile boolean isContinuousFlashing = false;
    // Explicit user-approved compatibility: Server retains official baseline red/blue Flash.
    private boolean legacyServerFlashActive;
    private volatile int colorFlashPhase;
    private final float[] rgbBaseline = new float[3], rgbRedFlash = new float[3], rgbBlueFlash = new float[3];
    private int baseSampleCount, redSampleCount, blueSampleCount;
    private volatile float lastFaceEulerY, lastFaceEulerX;
    private FlashSession flashSession;
    private long flashGeneration, flashRecognitionSession, flashFrameSequence;
    private boolean flashFramePending;
    private Runnable pendingFlashDisplay;
    private Camera flashLockedCamera;
    private Boolean previousFlashAeLock, previousFlashAwbLock;
    private boolean flashWindowSaved, previousFlashKeepScreenOn;
    private float previousFlashBrightness;
    private volatile Rect  lastFaceBounds;

    // ==================== LỚP PHỦ KHUNG KHUÔN MẶT (LIVENESS) ====================

    /** Lớp phủ vẽ khung oval khuôn mặt, đổi màu viền ngoài khi Flash. */
    public static class FaceOverlayView extends View {
        private static final int DEFAULT_MASK_COLOR = Color.parseColor("#B3000000");
        private Paint paintBackground, paintTransparent, paintBorder;
        private final Path faceContourPath = new Path();

        public FaceOverlayView(android.content.Context context) {
            super(context);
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
                if (i == 0) faceContourPath.moveTo(x, y); else faceContourPath.lineTo(x, y);
            }
            faceContourPath.close();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int width = getWidth(), height = getHeight();
            if (width <= 0 || height <= 0) return;
            buildFaceContourPath(width, height);
            canvas.drawRect(0, 0, width, height, paintBackground);
            canvas.drawPath(faceContourPath, paintTransparent);
            canvas.drawPath(faceContourPath, paintBorder);
        }

        public void setBorderColor(int color) {
            if (paintBorder.getColor() != color) { paintBorder.setColor(color); invalidate(); }
        }

        public void setMaskColor(int color) {
            if (paintBackground.getColor() != color) { paintBackground.setColor(color); invalidate(); }
        }

        public void resetMaskColor() { setMaskColor(DEFAULT_MASK_COLOR); }

        public Rect getValidArea() {
            int width = getWidth(), height = getHeight();
            float cx = width / 2f, cy = height * 0.42f;
            float rx = width * 0.34f;
            float ry = Math.min(rx * 1.32f, height * 0.28f);
            return new Rect((int) (cx - rx), (int) (cy - ry), (int) (cx + rx), (int) (cy + ry));
        }
    }

    // ==================== LIFECYCLE ====================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_face_capture);

        // Chống giả lập luồng camera: chặn emulator, root, hook và camera ảo
        // trước khi Activity tăng độ sáng màn hình hay mở camera.
        StreamSecurityHelper.SecurityCheckResult secResult = StreamSecurityHelper.checkEnvironment(this);
        if (!secResult.isSafe) {
            AppNotice.makeText(this, "❌ " + secResult.reason, Toast.LENGTH_LONG).show();
            Intent result = new Intent();
            result.putExtra(RESULT_FACE_MATCHED, false);
            result.putExtra(RESULT_LIVENESS_FAILED, true);
            setResult(RESULT_OK, result);
            finish();
            return;
        }

        entityId          = getIntent().getStringExtra(EXTRA_STUDENT_ID);
        existingPhotoPath = getIntent().getStringExtra(EXTRA_EXISTING_PHOTO);
        String mode       = getIntent().getStringExtra(EXTRA_MODE);
        targetFolder      = getIntent().getStringExtra(EXTRA_FOLDER);

        if (targetFolder == null || targetFolder.isEmpty()) {
            targetFolder = FOLDER_STUDENTS;
        }
        android.content.ComponentName callingActivity = getCallingActivity();
        String caller = callingActivity == null ? null : callingActivity.getClassName();
        photoOnly = getIntent().getBooleanExtra(EXTRA_PHOTO_ONLY, false);
        DatabaseHelper accessDb = DatabaseHelper.getInstance(this);
        // Student Local Mode check-in bắt buộc dùng MBF/R50 512D.
        // Các luồng PhotoOnly/Server Mode không chạy inference cục bộ.
        mbfEnabled = !photoOnly && (
                getIntent().getBooleanExtra(EXTRA_ENABLE_MBF, false)
                || (MODE_CHECKIN.equals(mode) && FOLDER_STUDENTS.equals(targetFolder))
                || FOLDER_ADMINS.equals(targetFolder)   // Admin cung dung MBF/R50 512D
        );
        boolean allowed = false;
        studentRegistration = MODE_FACE_REQUEST.equals(mode);
        qrCheckin = studentRegistration || MODE_QR_CHECKIN.equals(mode);
        if (qrCheckin) {
            getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
            Class<?> source = studentRegistration ? StudentSelfActivity.class : QrScanActivity.class;
            allowed = new android.content.ComponentName(this, source).equals(callingActivity)
                    && FOLDER_STUDENTS.equals(targetFolder) && !photoOnly
                    && getIntent().getBooleanExtra(EXTRA_REQUIRE_LIVENESS, false)
                    && currentQrStudent();
        } else if (FOLDER_ADMINS.equals(targetFolder)) {
            if (LoginActivity.class.getName().equals(caller) && AccessPolicy.email() == null
                    && MODE_CHECKIN.equals(mode)) {
                allowed = true;
            } else if (ProfileActivity.class.getName().equals(caller)) {
                allowed = AccessPolicy.can(accessDb, AccessPolicy.Action.PROFILE, null)
                        && java.util.Objects.equals(entityId,
                        accessDb.getAdminIdByEmail(AccessPolicy.email()));
            } else if (AdminDetailActivity.class.getName().equals(caller)) {
                allowed = AccessPolicy.can(accessDb, AccessPolicy.Action.ADMIN_MANAGE, null)
                        && "ADMIN".equals(accessDb.getRoleByAdminId(entityId));
            }
        } else if (FOLDER_STUDENTS.equals(targetFolder)) {
            String subjectId = getIntent().getStringExtra("subject_id");
            if (AddStudentActivity.class.getName().equals(caller)) {
                allowed = AccessPolicy.can(accessDb, subjectId == null
                        ? AccessPolicy.Action.STUDENT_GLOBAL_VIEW : AccessPolicy.Action.STUDENT_EDIT, subjectId)
                        && AccessPolicy.canEditStudent(accessDb, subjectId, entityId);
            } else if (StudentListActivity.class.getName().equals(caller)
                    || SpotCheckActivity.class.getName().equals(caller)) {
                allowed = MODE_CHECKIN.equals(mode)
                        && AccessPolicy.can(accessDb, AccessPolicy.Action.ATTENDANCE, subjectId)
                        && (entityId == null
                            ? photoOnly && new android.content.ComponentName(this, StudentListActivity.class).equals(callingActivity)
                                && getIntent().getBooleanExtra(EXTRA_REQUIRE_LIVENESS, false)
                            : AccessPolicy.canEditStudent(accessDb, subjectId, entityId));
            }
        }
        serverLogin = photoOnly && FOLDER_ADMINS.equals(targetFolder) && MODE_CHECKIN.equals(mode)
                && new android.content.ComponentName(this, LoginActivity.class).equals(callingActivity)
                && getIntent().getBooleanExtra(EXTRA_REQUIRE_LIVENESS, false)
                && new AndroidSyncPrefs(this).isServerMode();
        if (serverLogin) getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        boolean supportsPhotoOnly = serverLogin || photoOnly && FOLDER_STUDENTS.equals(targetFolder)
                && ((StudentListActivity.class.getName().equals(caller) && MODE_CHECKIN.equals(mode))
                || (AddStudentActivity.class.getName().equals(caller) && MODE_REGISTER.equals(mode))
                )
                && new AndroidSyncPrefs(this).isServerMode();
        if (!allowed || (photoOnly && !supportsPhotoOnly)) {
            finish();
            return;
        }

        surfaceView = findViewById(R.id.surfaceView);
        tvStatus    = findViewById(R.id.tvStatus);
        btnCapture  = findViewById(R.id.btnCapture);
        btnCancel   = findViewById(R.id.btnCancel);

        if (MODE_REGISTER.equals(mode)) {
            isAutoCheckinMode = false;
        } else if (qrCheckin || MODE_CHECKIN.equals(mode)) {
            isAutoCheckinMode = true;
        } else {
            isAutoCheckinMode = (existingPhotoPath != null
                    && !existingPhotoPath.isEmpty()
                    && new File(existingPhotoPath).exists());
        }

        livenessEnabled = isAutoCheckinMode;
        if (livenessEnabled) setupLiveness();

        backgroundExecutor = Executors.newSingleThreadExecutor();
        if (photoOnly || qrCheckin) {
            ready = photoOnly;
            if (livenessEnabled) {
                backgroundExecutor.execute(() -> {
                    try {
                        antiSpoofHelper = new AntiSpoofHelper(getApplicationContext());
                        if (qrCheckin) {
                            ready = true;
                        }
                        runOnUiThread(() -> {
                            if (stopped || !recognitionGate.isCurrent(recognitionGate.session())) return;
                            if (isAutoCheckinMode && livenessLogic != null) {
                                livenessLogic.start();
                            }
                        });
                    } catch (Exception | LinkageError e) {
                        if (qrCheckin) {
                            runOnUiThread(() -> {
                                if (stopped) return;
                                setResult(RESULT_OK, new Intent().putExtra(RESULT_LIVENESS_FAILED, true));
                                finish();
                            });
                            return;
                        }
                        Log.e(TAG, "AntiSpoof initialization failed", e);
                        failLivenessOnUi("Không thể khởi tạo chống giả mạo. Vui lòng thử lại.");
                    }
                });
            }
        } else {
            initializeLocalRecognition(mode);
        }

        FaceDetectorOptions.Builder optionsBuilder = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                .setMinFaceSize(0.25f);
        if (livenessEnabled || mode == null) {
            // Liveness cần xác suất mắt mở + landmark mũi.
            optionsBuilder.setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL);
            if (livenessEnabled) optionsBuilder.enableTracking();
        }
        if (mbfEnabled) {
            // MBF/R50 cần 5 landmark để căn chỉnh khuôn mặt 112x112.
            optionsBuilder.setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL);
        }
        faceDetector = FaceDetection.getClient(optionsBuilder.build());

        surfaceView.getHolder().addCallback(this);

        if (isAutoCheckinMode) {
            btnCapture.setVisibility(View.GONE);
            btnCancel.setVisibility(View.GONE);
            tvStatus.setText("Đang tự động quét khuôn mặt...");
        } else {
            btnCapture.setVisibility(View.VISIBLE);
            btnCancel.setVisibility(View.VISIBLE);
            btnCapture.setEnabled(true);
            tvStatus.setText(photoOnly ? "Nhìn thẳng camera và bấm nút để chụp ảnh khuôn mặt"
                    : "Nhìn thẳng camera và bấm nút để chụp ảnh đại diện");
        }

        btnCapture.setOnClickListener(v -> {
            if (!qrCheckin && isSafeToCapture && ready) capturePhotoManual();
        });

        btnCancel.setOnClickListener(v -> {
            stopTimeout();
            stopContinuousColorFlash();
            setResult(RESULT_CANCELED);
            finish();
        });

        checkCameraPermission();
    }

    private void initializeLocalRecognition(String mode) {
        // Đồng bộ dữ liệu khuôn mặt cũ (nếu có trong SQLite mà chưa có trong Room) trên background thread
        backgroundExecutor.execute(() -> {
            try {
                faceMatchHelper = FaceMatchHelper.getInstance(getApplicationContext());
                if (livenessEnabled) antiSpoofHelper = new AntiSpoofHelper(getApplicationContext());
                if (mbfEnabled) mbf512Helper = FaceModelConfig.createActiveExtractor(getApplicationContext());
                FaceRepository repo = FaceRepository.getInstance(this);
                repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                if (MODE_REGISTER.equals(mode)) repo.prepareActiveGallery(mbf512Helper);
                else repo.prepareActiveReference(entityId, targetFolder, mbf512Helper);
                boolean r50Active = FaceModelConfig.isR50Active(this);
                referenceEmbedding = repo.getEmbedding(entityId, targetFolder);
                if (FOLDER_ADMINS.equals(targetFolder)) {
                    if (r50Active) {
                        float[] adminR50 = repo.getEmbeddingR50(entityId, targetFolder);
                        if (Mbf512SimilarityCalculator.isValidEmbedding(adminR50)) {
                            referenceMbf512Embedding = adminR50;
                            referenceEmbedding = null;
                        }
                    } else if (referenceEmbedding != null && Mbf512SimilarityCalculator.isValidEmbedding(referenceEmbedding)) {
                        // Admin da ghi danh 512D -> doi chieu bang MBF/R50.
                        referenceMbf512Embedding = referenceEmbedding;
                        referenceEmbedding = null;
                    } // else: admin cu chi co 192D -> van dang nhap bang 192D cho den khi ghi danh lai
                }
                if (mbfEnabled && MODE_CHECKIN.equals(mode) && FOLDER_STUDENTS.equals(targetFolder)) {
                    referenceMbf512Embedding = repo.getActive512Embedding(entityId, targetFolder);
                    if (!Mbf512SimilarityCalculator.isValidEmbedding(referenceMbf512Embedding)) {
                        throw new IllegalStateException(
                                "Sinh viên chưa có embedding 512D phù hợp. Cần cập nhật/ghi danh lại khuôn mặt trước khi điểm danh.");
                    }
                }
                if (mode == null && FaceSimilarityCalculator.isValidEmbedding(referenceEmbedding)
                        && antiSpoofHelper == null) {
                    antiSpoofHelper = new AntiSpoofHelper(getApplicationContext());
                }
                boolean mbfCheckin = mbfEnabled && MODE_CHECKIN.equals(mode)
                        && Mbf512SimilarityCalculator.isValidEmbedding(referenceMbf512Embedding);
                if (MODE_CHECKIN.equals(mode) && !mbfCheckin
                        && !FaceSimilarityCalculator.isValidEmbedding(referenceEmbedding)) {
                    throw new IllegalStateException("Tài khoản chưa có vector hợp lệ. Vui lòng đăng ký lại khuôn mặt.");
                }
                ready = true;
                runOnUiThread(() -> {
                    if (stopped) return;
                    if (mode == null && FaceSimilarityCalculator.isValidEmbedding(referenceEmbedding)) {
                        isAutoCheckinMode = true;
                        if (!livenessEnabled) {
                            livenessEnabled = true;
                            setupLiveness();
                        }
                        btnCapture.setVisibility(View.GONE);
                        btnCancel.setVisibility(View.GONE);
                    }
                    if (isAutoCheckinMode && recognitionGate.isCurrent(recognitionGate.session())) {
                        // Liveness: timeout 10s chỉ bắt đầu sau khi qua Liveness (xem onLivenessCompleted).
                        if (livenessEnabled) livenessLogic.start(); else startTimeoutCount();
                    }
                });
            } catch (Exception | LinkageError e) {
                Log.e(TAG, "Face initialization failed", e);
                String missingMbf = "Sinh viên chưa có embedding MBF/R50 512D. Cần cập nhật/ghi danh lại khuôn mặt trước khi điểm danh.";
                String message = missingMbf.equals(e.getMessage()) ? missingMbf
                        : "Không thể xử lý khuôn mặt. Vui lòng thử lại.";
                runOnUiThread(() -> {
                    if (stopped) return;
                    tvStatus.setText(message);
                    if (MODE_CHECKIN.equals(mode)) {
                        AppNotice.makeText(FaceCaptureActivity.this,
                                message, Toast.LENGTH_LONG).show();
                        setResult(RESULT_CANCELED);
                        finish();
                    }
                });
            }
        });
    }

    @Override
    protected void onDestroy() {
        recognitionGate.pause();
        stopped = true;
        stopTimeout();
        timeoutHandler.removeCallbacksAndMessages(null);
        releaseLivenessResources();
        releaseCamera();
        if (backgroundExecutor != null) {
            backgroundExecutor.execute(() -> {
                AntiSpoofHelper spoof = antiSpoofHelper;
                if (spoof != null) { spoof.close(); antiSpoofHelper = null; }
                if (faceMatchHelper != null) faceMatchHelper.close();
                if (mbf512Helper != null) {
                    try {
                        mbf512Helper.close();
                    } catch (Exception e) {
                        Log.e(TAG, "MBF/R50 helper close failed", e);
                    } finally {
                        mbf512Helper = null;
                    }
                }
                if (faceDetector != null) faceDetector.close();
            });
            backgroundExecutor.shutdown();
        }
        objectScans.reset();
        objectDetectorExecutor.execute(() -> {
            if (objectDetector != null) objectDetector.close();
            objectDetector = null;
        });
        objectDetectorExecutor.shutdown();
        super.onDestroy();
    }

    // ==================== TIMEOUT ====================

    @Override protected void onPause() {
        isSafeToCapture = false;
        timeoutHandler.removeCallbacksAndMessages(null);
        objectScans.reset();
        recognitionGate.pause();
        stopTimeout();
        if (livenessLogic != null) livenessLogic.reset();
        if (livenessEnabled) {
            stopContinuousColorFlash();   // trước releaseCamera() để còn mở khóa AE/AWB
            restoreWindowBrightness();
        }
        releaseCamera();
        super.onPause();
    }

    @Override protected void onStop() {
        stopContinuousColorFlash();
        super.onStop();
    }

    @Override protected void onResume() {
        super.onResume();
        if (qrCheckin && !currentQrStudent()) {
            finish();
            return;
        }
        recognitionGate.resume();
        isProcessingFrame = false;
        if (!isAutoCheckinMode && btnCapture != null) btnCapture.setEnabled(true);
        if (livenessEnabled) {
            if (ready && isAutoCheckinMode && livenessLogic != null) {
                stopTimeout();
                verifyFailCount = 0;
                livenessLogic.start();     // quay lại từ nền: làm lại Liveness từ đầu
            }
        }
        if (surfaceView != null && ContextCompat.checkSelfPermission(this, android.Manifest.permission.CAMERA)
                == PackageManager.PERMISSION_GRANTED) startCamera();
    }

    /** Submit an toàn: không ném RejectedExecutionException khi Activity đã destroy/shutdown executor. */
    private boolean submitBackground(Runnable task) {
        ExecutorService ex = backgroundExecutor;
        if (stopped || ex == null || ex.isShutdown()) return false;
        try {
            ex.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    private void startTimeoutCount() {
        if (isTimeoutStarted) return;
        isTimeoutStarted = true;

        timeoutRunnable = () -> {
            isSafeToCapture   = false;
            isProcessingFrame = true;
            runOnUiThread(() -> {
                tvStatus.setText("Hết thời gian! Xác thực không thành công.");
                AppNotice.makeText(FaceCaptureActivity.this,
                        "Quá thời gian quét! Tự động thoát...", Toast.LENGTH_LONG).show();

                Intent result = new Intent();
                result.putExtra(EXTRA_ENTITY_ID, entityId);
                result.putExtra(EXTRA_STUDENT_ID, entityId);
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
                AppNotice.makeText(this, "Ứng dụng cần quyền truy cập Camera", Toast.LENGTH_SHORT).show();
                finish();
            }
        }
    }

    // ==================== CAMERA ====================

    private void startCamera() {
        if (camera != null || stopped || !recognitionGate.isCurrent(recognitionGate.session()) || !surfaceView.getHolder().getSurface().isValid()) return;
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
            AppNotice.makeText(this, "Không thể mở camera trước", Toast.LENGTH_SHORT).show();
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
            imageRotation = (info.orientation + degrees) % 360;
            result = (360 - imageRotation) % 360;
        } else {
            imageRotation = (info.orientation - degrees + 360) % 360;
            result = imageRotation;
        }
        camera.setDisplayOrientation(result);
    }

    // ==================== LUỒNG PREVIEW (TỰ ĐỘNG CHECKIN) ====================

    @Override
    public void onPreviewFrame(byte[] data, Camera camera) {
        if (camera != this.camera || stopped || !ready || !isAutoCheckinMode || !isSafeToCapture) return;
        if (livenessEnabled && isContinuousFlashing) {
            if (legacyServerFlashActive) sampleLegacyServerFlashFrame(data, camera);
            else sampleFlashFrame(data, camera);
            return;
        }
        // Continue scanning during ML Kit processing, except during a committed match.
        if (livenessEnabled && livenessLogic != null && (!isProcessingFrame || !livenessLogic.isCompleted())) {
            scheduleSpoofObjectDetection(data, camera);
        }
        if (isProcessingFrame) return;
        isProcessingFrame = true;
        final long session = recognitionGate.session();
        byte[] frame = data.clone(); // Camera may reuse its callback buffer before ML Kit completes.

        try {
            Camera.Parameters parameters = camera.getParameters();
            Camera.Size size = parameters.getPreviewSize();

            InputImage image = InputImage.fromByteArray(
                    frame, size.width, size.height, imageRotation, InputImage.IMAGE_FORMAT_NV21);

            faceDetector.process(image)
                    .addOnSuccessListener(faces -> {
                        if (stopped || !recognitionGate.isCurrent(session)) {
                            isProcessingFrame = false;
                            return;
                        }
                        if (faces == null || faces.size() != 1) {
                            if (livenessEnabled) onLivenessFaceLost();
                            isProcessingFrame = false;
                            return;
                        }

                        Face detectedFace = faces.get(0);
                        if (livenessEnabled && !runLivenessChecks(detectedFace, size.width, size.height)) {
                            isProcessingFrame = false;   // chưa qua Liveness / mặt chưa đúng vị trí
                            return;
                        }
                        // Wait for the current scan. Never race an outstanding warning.
                        if (!objectScans.canMatch(android.os.SystemClock.elapsedRealtime())) {
                            isProcessingFrame = false;
                            return;
                        }
                        submitBackground(() -> {
                            try {
                                YuvImage yuvImage = new YuvImage(
                                        frame, ImageFormat.NV21, size.width, size.height, null);
                                ByteArrayOutputStream os = new ByteArrayOutputStream();
                                yuvImage.compressToJpeg(
                                        new Rect(0, 0, size.width, size.height), 75, os);
                                byte[] jpegBytes = os.toByteArray();

                                Bitmap srcBitmap = BitmapFactory.decodeByteArray(
                                        jpegBytes, 0, jpegBytes.length);
                                if (srcBitmap == null) {
                                    isProcessingFrame = false;
                                    return;
                                }

                                // srcBitmap luôn được recycle bên trong helper (kể cả khi createBitmap ném lỗi).
                                Bitmap rotatedBitmap = rotateAndRecycleSource(srcBitmap, imageRotation);

                                Rect bounds = detectedFace.getBoundingBox();
                                int x = Math.max(0, bounds.left);
                                int y = Math.max(0, bounds.top);
                                int w = Math.min(bounds.width(),  rotatedBitmap.getWidth()  - x);
                                int h = Math.min(bounds.height(), rotatedBitmap.getHeight() - y);

                                if (w > 0 && h > 0) {
                                    // Ảnh cắt rộng cho MiniVision (chỉ khi bật Liveness); phải cắt TRƯỚC
                                    // cropAndRecycleSource vì hàm đó recycle rotatedBitmap.
                                    Bitmap expandedFace = null;
                                    if (livenessEnabled) {
                                        try { expandedFace = cropExpandedFace(rotatedBitmap, bounds); }
                                        catch (RuntimeException | OutOfMemoryError e) {
                                            Log.w(TAG, "Expanded crop failed", e);
                                        }
                                    }
                                    Bitmap croppedFace;
                                    try {
                                        boolean serverCheckin = photoOnly && isAutoCheckinMode
                                                && MODE_CHECKIN.equals(getIntent().getStringExtra(EXTRA_MODE));
                                        if (serverCheckin) {
                                            int frameW = rotatedBitmap.getWidth();
                                            int frameH = rotatedBitmap.getHeight();
                                            w = Math.min(frameW, Math.round(bounds.width() * 1.8f));
                                            h = Math.min(frameH, Math.round(bounds.height() * 1.8f));
                                            x = Math.max(0, Math.min(bounds.centerX() - w / 2, frameW - w));
                                            y = Math.max(0, Math.min(bounds.centerY() - h / 2, frameH - h));
                                            Log.d("FACE_CROP_DEBUG", "face=" + bounds.width() + "x" + bounds.height()
                                                    + " crop=" + w + "x" + h + " frame=" + frameW + "x" + frameH);
                                        }
                                        if (qrCheckin) {
                                            // Use the five landmarks of the exact frame that passed the challenge.
                                            try {
                                                croppedFace = FaceAlignmentHelper.align(rotatedBitmap,
                                                        extractMbfLandmarks(detectedFace));
                                            } finally {
                                                rotatedBitmap.recycle();
                                            }
                                        } else {
                                            croppedFace = cropAndRecycleSource(rotatedBitmap, x, y, w, h);
                                        }
                                    } catch (RuntimeException e) {
                                        if (expandedFace != null) expandedFace.recycle();
                                        throw e;
                                    }
                                    verifyFaceAuto(croppedFace, expandedFace, session);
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

    /**
     * Xoay bitmap và đảm bảo {@code src} được recycle trong mọi trường hợp:
     * thành công (nếu bitmap mới là đối tượng khác) hoặc createBitmap ném lỗi.
     * OutOfMemoryError được bọc thành RuntimeException để các khối catch(Exception)
     * ở nơi gọi vẫn chạy và reset trạng thái (isProcessingFrame / resetCaptureState).
     */
    private static Bitmap rotateAndRecycleSource(Bitmap src, int rotationDegrees) {
        Matrix matrix = new Matrix();
        matrix.postRotate(rotationDegrees);
        Bitmap rotated;
        try {
            rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
        } catch (OutOfMemoryError oom) {
            src.recycle();
            throw new RuntimeException("Hết bộ nhớ khi xoay bitmap", oom);
        } catch (RuntimeException e) {
            src.recycle();
            throw e;
        }
        if (rotated != src) src.recycle();
        return rotated;
    }

    /**
     * Cắt vùng mặt và đảm bảo {@code src} được recycle trong mọi trường hợp
     * (thành công hoặc createBitmap ném lỗi). OutOfMemoryError được bọc thành
     * RuntimeException để các khối catch(Exception) ở nơi gọi vẫn chạy.
     */
    private static Bitmap cropAndRecycleSource(Bitmap src, int x, int y, int w, int h) {
        Bitmap cropped;
        try {
            cropped = Bitmap.createBitmap(src, x, y, w, h);
        } catch (OutOfMemoryError oom) {
            src.recycle();
            throw new RuntimeException("Hết bộ nhớ khi cắt khuôn mặt", oom);
        } catch (RuntimeException e) {
            src.recycle();
            throw e;
        }
        if (cropped != src) src.recycle();
        return cropped;
    }

    /** expandedFaceCrop: chỉ khác null khi bật Liveness; luôn được recycle tại đây. */
    private void verifyFaceAuto(Bitmap currentFaceCrop, Bitmap expandedFaceCrop, long session) {
        if (stopped || !recognitionGate.allows(session)) {
            currentFaceCrop.recycle();
            if (expandedFaceCrop != null) expandedFaceCrop.recycle();
            isProcessingFrame = false;
            return;
        }
        java.io.ByteArrayOutputStream photo = qrCheckin || serverLogin ? new java.io.ByteArrayOutputStream() : null;
        if (livenessEnabled && !passesPassiveAntiSpoof(expandedFaceCrop, photo)) {
            currentFaceCrop.recycle();
            return;
        }
        if (!recognitionGate.allows(session)) {
            currentFaceCrop.recycle();
            isProcessingFrame = false;
            return;
        }
        if (serverLogin) {
            currentFaceCrop.recycle();
            runOnUiThread(() -> {
                if (stopped || isFinishing() || !isSafeToCapture || !recognitionGate.allows(session)
                        || !livenessLogic.isCompleted()) return;
                stopTimeout();
                isSafeToCapture = false;
                setResult(RESULT_OK, new Intent().putExtra(RESULT_FACE_JPEG, photo.toByteArray())
                        .putExtra(RESULT_LIVENESS_FAILED, false).putExtra(EXTRA_STUDENT_ID, entityId));
                finish();
            });
            return;
        }
        if (photoOnly) {
            try {
                savePhotoAndReturn(currentFaceCrop, null, session);
            } catch (IOException e) {
                Log.e(TAG, "Lỗi lưu ảnh trong photoOnly liveness mode", e);
                runOnUiThread(() -> {
                    tvStatus.setText("Lỗi lưu ảnh!");
                    isProcessingFrame = false;
                });
            } finally {
                currentFaceCrop.recycle();
            }
            return;
        }
        boolean matched = false;
        Bitmap alignedForMatch = null;
        try {
            if (qrCheckin) {
                runOnUiThread(() -> returnQrCapture(session, photo));
                return;
            }
            if (mbfEnabled && Mbf512SimilarityCalculator.isValidEmbedding(referenceMbf512Embedding)) {
                // Crop hiện tại đã chứa riêng khuôn mặt; phát hiện lại 5 landmark
                // trên crop để căn chỉnh đúng hệ tọa độ trước khi chạy MBF/R50.
                List<Face> matchFaces = Tasks.await(
                        faceDetector.process(InputImage.fromBitmap(currentFaceCrop, 0)));
                if (matchFaces == null || matchFaces.size() != 1) {
                    throw new IllegalArgumentException("Không xác định được khuôn mặt để đối chiếu MBF/R50");
                }
                List<PointF> points = extractMbfLandmarks(matchFaces.get(0));
                if (points == null) {
                    throw new IllegalArgumentException("Không đủ 5 landmark để đối chiếu MBF/R50");
                }
                alignedForMatch = FaceAlignmentHelper.align(currentFaceCrop, points);
                matched = FaceVerification.matches512(
                        mbf512Helper, referenceMbf512Embedding, alignedForMatch, FaceModelConfig.getMatchThreshold(this));
            } else {
                matched = FaceVerification.matches(faceMatchHelper, referenceEmbedding, currentFaceCrop);
            }
        } catch (Exception e) {
            if (!qrCheckin) Log.e(TAG, "Face matching failed", e);
            matched = false;
        } finally {
            if (alignedForMatch != null && !alignedForMatch.isRecycled()) alignedForMatch.recycle();
            if (!currentFaceCrop.isRecycled()) currentFaceCrop.recycle();
        }

        if (matched) {
            runOnUiThread(() -> {
                if (stopped || !recognitionGate.allows(session)) {
                    isProcessingFrame = false;
                    return;
                }
                stopTimeout();
                isSafeToCapture = false;
                tvStatus.setText("Xác thực thành công!");
                Intent result = new Intent();
                result.putExtra(EXTRA_ENTITY_ID, entityId);
                result.putExtra(EXTRA_STUDENT_ID, entityId);
                result.putExtra(RESULT_FACE_MATCHED, true);
                setResult(RESULT_OK, result);
                finish();
            });
        } else if (!recognitionGate.allows(session)) {
            isProcessingFrame = false;
        } else if (livenessEnabled && ++verifyFailCount >= MAX_VERIFY_RETRIES_PER_LIVENESS) {
            // Sai nhiều lần sau khi đã qua Liveness: bắt làm lại Liveness, tránh dò khớp liên tục.
            verifyFailCount = 0;
            runOnUiThread(() -> {
                if (stopped || !recognitionGate.allows(session)) {
                    isProcessingFrame = false;
                    return;
                }
                tvStatus.setText(qrCheckin ? "Chưa đọc được khuôn mặt. Hãy làm lại theo hướng dẫn."
                        : "Khuôn mặt không khớp. Vui lòng xác thực lại từ đầu...");
                stopTimeout();
                objectScans.reset();
                livenessLogic.start();
            });
            timeoutHandler.postDelayed(() -> isProcessingFrame = false, 1000);
        } else {
            runOnUiThread(() -> {
                if (!stopped && recognitionGate.allows(session))
                    tvStatus.setText(qrCheckin ? "Hãy nhìn thẳng để quét lại khuôn mặt."
                            : "Khuôn mặt không khớp. Đang quét lại...");
            });
            timeoutHandler.postDelayed(() -> isProcessingFrame = false, 500);
        }
    }

    // ==================== LIVENESS (Nhóm 4) ====================

    // Only the server compares the QR capture. No local lookup or photo file.
    private void returnQrCapture(long session, java.io.ByteArrayOutputStream photo) {
        if (!currentQrStudent()) {
            finish();
            return;
        }
        if (stopped || isFinishing() || !isSafeToCapture || !recognitionGate.allows(session)
                || !livenessLogic.isCompleted()) {
            isProcessingFrame = false;
            return;
        }
        stopTimeout();
        isSafeToCapture = false;
        Intent result = new Intent().putExtra(RESULT_FACE_MATCHED, true)
                .putExtra(RESULT_LIVENESS_FAILED, false);
        result.putExtra(RESULT_FACE_JPEG, photo.toByteArray());
        setResult(RESULT_OK, result);
        finish();
    }

    private void setupLiveness() {
        faceOverlayView = new FaceOverlayView(this);
        faceOverlayView.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        View parentView = (View) surfaceView.getParent();
        if (parentView instanceof ConstraintLayout) {
            // Khớp đúng vùng SurfaceView để toạ độ khung oval trùng với toạ độ preview.
            ConstraintLayout parent = (ConstraintLayout) parentView;
            ConstraintLayout.LayoutParams lp = new ConstraintLayout.LayoutParams(0, 0);
            lp.topToTop       = surfaceView.getId();
            lp.bottomToBottom = surfaceView.getId();
            lp.startToStart   = ConstraintLayout.LayoutParams.PARENT_ID;
            lp.endToEnd       = ConstraintLayout.LayoutParams.PARENT_ID;
            parent.addView(faceOverlayView, parent.indexOfChild(surfaceView) + 1, lp);
        } else if (parentView instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) parentView;
            parent.addView(faceOverlayView, parent.indexOfChild(surfaceView) + 1,
                    new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT));
        }

        livenessLogic = new LivenessLogic(new LivenessLogic.OnLivenessStateChangeListener() {
            @Override public void onStateChanged(LivenessLogic.State newState, String message) {
                if (newState == LivenessLogic.State.COMPLETED) recognitionGate.complete();
                else if (newState != lastLivenessState) recognitionGate.invalidate(); // chi huy phien khi doi trang thai that su
                lastLivenessState = newState;
                runOnUiThread(() -> { if (!stopped) tvStatus.setText(message); });
            }

            @Override public void onRequestFlashChallenge() {
                startMultiColorFlashChallenge();
            }

            @Override public void onLivenessCompleted() {
                final long completedSession = recognitionGate.session();
                verifyFailCount = 0;
                runOnUiThread(() -> {
                    if (stopped || !recognitionGate.allows(completedSession)) return;
                    tvStatus.setText(qrCheckin ? "Đang đọc khuôn mặt…" : "Đang so khớp khuôn mặt…");
                    stopTimeout();
                    startTimeoutCount();   // 10s cho bước so khớp
                });
            }

            @Override public void onLivenessFailed(String reason) {
                final long failedSession = recognitionGate.session();
                stopTimeout();
                stopContinuousColorFlash();
                isSafeToCapture = false;
                runOnUiThread(() -> {
                    if (stopped || !recognitionGate.isCurrent(failedSession)) return;
                    tvStatus.setText(reason);
                    AppNotice.makeText(FaceCaptureActivity.this, reason, Toast.LENGTH_LONG).show();
                    if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.RED);
                });
                // Trả về như "không khớp" để các màn hình gọi xử lý giống thất bại cũ.
                timeoutHandler.postDelayed(() -> {
                    if (stopped || isFinishing() || !recognitionGate.isCurrent(failedSession)) return;
                    Intent result = new Intent();
                    result.putExtra(EXTRA_ENTITY_ID, entityId);
                    result.putExtra(EXTRA_STUDENT_ID, entityId);
                    result.putExtra(RESULT_FACE_MATCHED, false);
                    result.putExtra(RESULT_LIVENESS_FAILED, true);
                    setResult(RESULT_OK, result);
                    finish();
                }, LIVENESS_FAIL_EXIT_DELAY_MS);
            }
        });
    }

    private void releaseLivenessResources() {
        stopContinuousColorFlash();
        if (livenessLogic != null) {
            livenessLogic.reset();        // gỡ timer nội bộ của LivenessLogic
            livenessLogic.setListener(null);
        }
    }

    private void scheduleSpoofObjectDetection(byte[] data, Camera camera) {
        long ticket = objectScans.begin(android.os.SystemClock.elapsedRealtime());
        if (ticket < 0) return;
        try {
            Camera.Size size = camera.getParameters().getPreviewSize();
            int width = size.width, height = size.height, rotation = imageRotation;
            byte[] copy = data.clone();
            objectDetectorExecutor.execute(() -> {
                String warning = null;
                try {
                    if (objectDetector == null) {
                        objectDetector = new SpoofObjectDetectorHelper(getApplicationContext());
                    }
                    YuvImage image = new YuvImage(copy, ImageFormat.NV21, width, height, null);
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    if (!image.compressToJpeg(new Rect(0, 0, width, height), 75, bytes)) {
                        throw new IllegalStateException("Invalid preview");
                    }
                    byte[] jpeg = bytes.toByteArray();
                    Bitmap src = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
                    if (src == null) throw new IllegalStateException("Cannot decode preview");
                    Bitmap frame = rotateAndRecycleSource(src, rotation);
                    try {
                        String label = objectDetector.detectSpoofObject(frame);
                        if (label != null) warning = "Phát hiện " + label + " trong khung hình.";
                    } finally {
                        frame.recycle();
                    }
                } catch (RuntimeException | LinkageError | OutOfMemoryError e) {
                    Log.e(TAG, "Object detection failed", e);
                    warning = "Không thể kiểm tra vật thể. Vui lòng thử lại.";
                }
                finishObjectScan(ticket, warning);
            });
        } catch (RuntimeException | OutOfMemoryError e) {
            Log.e(TAG, "Cannot schedule object scan", e);
            finishObjectScan(ticket, "Không thể kiểm tra khung hình.");
        }
    }

    private void finishObjectScan(long ticket, String warning) {
        runOnUiThread(() -> {
            if (!objectScans.finish(ticket, warning == null, android.os.SystemClock.elapsedRealtime())) return;
            if (stopped || !isSafeToCapture || livenessLogic == null) return;
            Log.d("Team2Object", warning == null ? "clear" : warning);
            if (warning != null) livenessLogic.fail(warning);
        });
    }

    private void failLivenessOnUi(String reason) {
        runOnUiThread(() -> {
            if (!stopped && livenessLogic != null) livenessLogic.fail(reason);
        });
    }

    /** Losing a single face revokes the challenge, without extending its waiting timeout. */
    private void onLivenessFaceLost() {
        recognitionGate.invalidate();
        lastFaceBounds = null;
        if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.WHITE);
        if (livenessLogic != null) {
            LivenessLogic.State state = livenessLogic.getCurrentState();
            if (state != LivenessLogic.State.IDLE && state != LivenessLogic.State.FAILED
                    && state != LivenessLogic.State.WAITING_FOR_FACE) {
                verifyFailCount = 0;
                stopContinuousColorFlash();
                stopTimeout();
                objectScans.reset();
                livenessLogic.start();
            }
            livenessLogic.processFace(null);
        }
    }

    /**
     * Chạy ở main thread. Trả true khi đã qua toàn bộ Liveness chủ động và mặt đang nhìn thẳng,
     * tức là có thể cắt ảnh để chạy chống giả mạo + so khớp.
     */
    private boolean runLivenessChecks(Face face, int imageWidth, int imageHeight) {
        lastFaceBounds = face.getBoundingBox();
        lastFaceEulerY = face.getHeadEulerAngleY();
        lastFaceEulerX = face.getHeadEulerAngleX();

        if (!checkFaceInCircle(lastFaceBounds, imageWidth, imageHeight)) {
            if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.WHITE);
            tvStatus.setText("Vui lòng đặt khuôn mặt vừa vặn vào trong khung");
            return false;
        }
        if (faceOverlayView != null) faceOverlayView.setBorderColor(Color.GREEN);

        livenessLogic.processFace(face);
        if (!livenessLogic.isCompleted()) return false;

        if (Math.abs(face.getHeadEulerAngleY()) > 12.0f || Math.abs(face.getHeadEulerAngleX()) > 12.0f) {
            tvStatus.setText("Vui lòng giữ thẳng mặt nhìn vào camera...");
            return false;
        }
        return true;
    }

    /** Lớp 2: MiniVision. Luôn recycle expanded. Model lỗi/thiếu -> từ chối (an toàn). */
    private boolean passesPassiveAntiSpoof(Bitmap expanded, java.io.ByteArrayOutputStream photo) {
        try {
            if (expanded == null) {          // cắt rộng thất bại: thử lại ở khung sau
                isProcessingFrame = false;
                return false;
            }
            AntiSpoofHelper helper = antiSpoofHelper;
            if (helper == null || !helper.isModelLoaded()) {
                Log.e(TAG, "Anti-spoof model chưa sẵn sàng -> từ chối");
                failLivenessOnUi("Không thể kiểm tra chống giả mạo. Vui lòng thử lại.");
                return false;
            }
            AntiSpoofHelper.AntiSpoofResult r = helper.classifyFace(expanded);
            if (r.isReal()) {
                // Keep only this live frame in memory. No file, gallery or local profile.
                if (photo == null || (expanded.compress(Bitmap.CompressFormat.JPEG, 90, photo)
                        && photo.size() > 0 && photo.size() <= 400 * 1024)) return true;
                failLivenessOnUi("Không lưu được ảnh khuôn mặt. Hãy chụp lại.");
                return false;
            }
            if (!qrCheckin) Log.w(TAG, "Spoof detected: " + r);
            failLivenessOnUi("Phát hiện video/ảnh giả mạo!");
            return false;
        } finally {
            if (expanded != null) expanded.recycle();
        }
    }

    /**
     * Cắt vùng rộng (tối đa 2.7x) quanh mặt theo đúng tiền xử lý của MiniVision: khung hình không
     * đủ chỗ thì giảm tỉ lệ, chạm mép thì dời vùng cắt vào trong, không cắt cụt (cắt cụt làm ảnh
     * bị bóp méo khi thu về 80x80). KHÔNG recycle src. Trả bản copy nếu trùng src.
     */
    private static Bitmap cropExpandedFace(Bitmap src, Rect bounds) {
        if (bounds.width() <= 0 || bounds.height() <= 0) return null;
        float scale = Math.min(2.7f, Math.min(
                (src.getWidth() - 1f) / bounds.width(),
                (src.getHeight() - 1f) / bounds.height()));
        int ew = (int) (bounds.width() * scale);
        int eh = (int) (bounds.height() * scale);
        if (ew <= 0 || eh <= 0) return null;
        int ex = Math.max(0, Math.min(bounds.centerX() - ew / 2, src.getWidth() - ew));
        int ey = Math.max(0, Math.min(bounds.centerY() - eh / 2, src.getHeight() - eh));
        Bitmap out = Bitmap.createBitmap(src, ex, ey, ew, eh);
        if (out == src) out = src.copy(Bitmap.Config.ARGB_8888, false);
        return out;
    }

    // ── Độ sáng màn hình ──────────────────────────────────────────────────────

    private void setWindowBrightnessMax() {
        try {
            android.view.Window window = getWindow();
            if (window == null) return;
            if (!flashWindowSaved) {
                previousFlashBrightness = window.getAttributes().screenBrightness;
                previousFlashKeepScreenOn = (window.getAttributes().flags
                        & WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) != 0;
                flashWindowSaved = true;
            }
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_FULL;
            window.setAttributes(lp);
        } catch (Exception e) {
            Log.e(TAG, "Lỗi nâng độ sáng màn hình", e);
        }
    }

    private void restoreWindowBrightness() {
        try {
            android.view.Window window = getWindow();
            if (window == null || !flashWindowSaved) return;
            WindowManager.LayoutParams lp = window.getAttributes();
            lp.screenBrightness = previousFlashBrightness;
            window.setAttributes(lp);
            if (!previousFlashKeepScreenOn) window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            flashWindowSaved = false;
        } catch (Exception e) {
            Log.e(TAG, "Lỗi khôi phục độ sáng màn hình", e);
        }
    }

    // ── Flash 12 colors: Local only until the official Server Flash contract is confirmed. ──

    private void lockCameraAutoExposureAndWhiteBalance(boolean lock) {
        Camera cam = lock ? camera : flashLockedCamera;
        if (cam == null) return;
        try {
            Camera.Parameters parameters = cam.getParameters();
            if (lock) {
                flashLockedCamera = cam;
                previousFlashAeLock = parameters.isAutoExposureLockSupported() ? parameters.getAutoExposureLock() : null;
                previousFlashAwbLock = parameters.isAutoWhiteBalanceLockSupported() ? parameters.getAutoWhiteBalanceLock() : null;
            }
            if (previousFlashAeLock != null) parameters.setAutoExposureLock(lock || previousFlashAeLock);
            if (previousFlashAwbLock != null) parameters.setAutoWhiteBalanceLock(lock || previousFlashAwbLock);
            cam.setParameters(parameters);
        } catch (RuntimeException e) {
            Log.w(TAG, "Không thể cập nhật camera cho Flash", e);
        } finally {
            if (!lock) {
                flashLockedCamera = null;
                previousFlashAeLock = previousFlashAwbLock = null;
            }
        }
    }

    private void startMultiColorFlashChallenge() {
        runOnUiThread(() -> {
            if (stopped || isFinishing() || faceOverlayView == null || livenessLogic == null
                    || livenessLogic.getCurrentState() != LivenessLogic.State.FLASH_CHALLENGE) return;
            stopContinuousColorFlash();
            flashRecognitionSession = recognitionGate.session();
            // Run 12-color Flash on Android for both Local Mode and Server Mode until a dedicated Server Flash API is deployed.
            flashSession = new FlashSession(FlashPalette.generate(), android.os.SystemClock.elapsedRealtime());
            isContinuousFlashing = true;
            setWindowBrightnessMax();
            lockCameraAutoExposureAndWhiteBalance(true);
            FlashSession session = flashSession;
            long generation = flashGeneration;
            displayFlashStep(session, generation);
            pollFlashTimeout(session, generation);
        });
    }

    private boolean isCurrentFlash(FlashSession session, long generation) {
        return session != null && flashSession == session && generation == flashGeneration
                && isContinuousFlashing && !stopped && !isFinishing()
                && recognitionGate.isCurrent(flashRecognitionSession) && livenessLogic != null
                && livenessLogic.getCurrentState() == LivenessLogic.State.FLASH_CHALLENGE;
    }

    private void displayFlashStep(FlashSession session, long generation) {
        if (!isCurrentFlash(session, generation)) return;
        final int index = session.index();
        if (index < 0) faceOverlayView.resetMaskColor();
        else faceOverlayView.setMaskColor(session.colors().get(index).argb());
        if (tvStatus != null) tvStatus.setText(index < 0 ? "Giữ thẳng mặt để kiểm tra ánh sáng..."
                : "Giữ thẳng mặt (" + (index + 1) + "/" + session.colors().size() + ")...");
        // Give the updated mask a render opportunity before starting the 250ms settling interval.
        Runnable markDisplayed = () -> {
            if (isCurrentFlash(session, generation) && session.index() == index) {
                pendingFlashDisplay = null;
                session.displayed(index, android.os.SystemClock.elapsedRealtime());
            }
        };
        pendingFlashDisplay = () -> {
            if (!isCurrentFlash(session, generation)) return;
            pendingFlashDisplay = markDisplayed;
            faceOverlayView.postOnAnimation(markDisplayed);
        };
        faceOverlayView.postOnAnimation(pendingFlashDisplay);
    }

    private void pollFlashTimeout(FlashSession session, long generation) {
        livenessHandler.postDelayed(() -> {
            if (!isCurrentFlash(session, generation)) return;
            if (session.timeout(android.os.SystemClock.elapsedRealtime())) finishFlashSession(session, generation);
            else pollFlashTimeout(session, generation);
        }, 100);
    }

    private void stopContinuousColorFlash() {
        flashGeneration++;
        isContinuousFlashing = false;
        legacyServerFlashActive = false;
        colorFlashPhase = 0;
        flashFramePending = false;
        if (flashSession != null) flashSession.cancel();
        flashSession = null;
        livenessHandler.removeCallbacksAndMessages(null);
        if (faceOverlayView != null && pendingFlashDisplay != null) faceOverlayView.removeCallbacks(pendingFlashDisplay);
        pendingFlashDisplay = null;
        lockCameraAutoExposureAndWhiteBalance(false);
        restoreWindowBrightness();
        runOnUiThread(() -> { if (faceOverlayView != null) faceOverlayView.resetMaskColor(); });
    }

    private void finishFlashSession(FlashSession session, long generation) {
        if (!isCurrentFlash(session, generation)) return;
        FlashEvaluator.Result result = session.takeResult();
        if (result == null) return;
        // Preserve the recognition token through cleanup and camera resettling.
        long recognitionSession = flashRecognitionSession;
        stopContinuousColorFlash();
        long deliveryGeneration = flashGeneration;
        livenessHandler.postDelayed(() -> {
            if (stopped || isFinishing() || deliveryGeneration != flashGeneration
                    || !recognitionGate.isCurrent(recognitionSession) || livenessLogic == null
                    || livenessLogic.getCurrentState() != LivenessLogic.State.FLASH_CHALLENGE) return;
            livenessLogic.onFlashChallengeResult(result.passed, (float) result.shift);
        }, 220);
    }

    private void sampleFlashFrame(byte[] data, Camera cam) {
        FlashSession session = flashSession;
        long generation = flashGeneration;
        long capturedAt = android.os.SystemClock.elapsedRealtime();
        if (!isCurrentFlash(session, generation) || flashFramePending) return;
        if (!session.ready(capturedAt)) {
            if (session.state() == FlashSession.State.FAILED) finishFlashSession(session, generation);
            return;
        }
        try {
            Camera.Parameters parameters = cam.getParameters();
            if (parameters.getPreviewFormat() != ImageFormat.NV21) throw new IllegalArgumentException("Flash requires NV21");
            Camera.Size size = parameters.getPreviewSize();
            final int width = size.width, height = size.height, rotation = imageRotation, index = session.index();
            final long sequence = ++flashFrameSequence;
            byte[] frame = data.clone();
            flashFramePending = true;
            InputImage image = InputImage.fromByteArray(frame, width, height, rotation, InputImage.IMAGE_FORMAT_NV21);
            faceDetector.process(image).addOnSuccessListener(faces -> {
                if (!isCurrentFlash(session, generation)) return;
                flashFramePending = false;
                try {
                    if (faces == null || faces.size() != 1) {
                        session.fail("Không tìm thấy một khuôn mặt hợp lệ");
                        finishFlashSession(session, generation);
                        return;
                    }
                    Face face = faces.get(0);
                    Rect bounds = face.getBoundingBox();
                    if (!checkFaceInCircle(bounds, width, height)) {
                        session.fail("Khuôn mặt đã di chuyển khỏi khung");
                        finishFlashSession(session, generation);
                        return;
                    }
                    FlashFrame.Box box = FlashFrame.rawBox(bounds.left, bounds.top, bounds.right, bounds.bottom,
                            width, height, rotation);
                    FlashFrame sample = new FlashFrame(FlashFrame.decodeNv21(frame, width, height), width, height,
                            rotation, sequence, capturedAt, box, face.getTrackingId(),
                            face.getHeadEulerAngleY(), face.getHeadEulerAngleX());
                    acceptFlashFrame(session, generation, index, sample, android.os.SystemClock.elapsedRealtime());
                } catch (RuntimeException e) {
                    session.fail("Không thể đọc khung hình Flash");
                    finishFlashSession(session, generation);
                }
            }).addOnFailureListener(e -> {
                if (!isCurrentFlash(session, generation)) return;
                flashFramePending = false;
                session.fail("Không thể kiểm tra khuôn mặt trong phiên Flash");
                finishFlashSession(session, generation);
            });
        } catch (RuntimeException e) {
            flashFramePending = false;
            session.fail("Không thể lấy khung hình Flash");
            finishFlashSession(session, generation);
        }
    }

    private void acceptFlashFrame(FlashSession session, long generation, int index, FlashFrame frame, long now) {
        if (!isCurrentFlash(session, generation)) return;
        FlashSession.Capture capture = session.capture(index, frame, now);
        if (capture == FlashSession.Capture.ACCEPTED) displayFlashStep(session, generation);
        else if (capture == FlashSession.Capture.FINISHED || capture == FlashSession.Capture.FAILED) {
            finishFlashSession(session, generation);
        }
    }

    // Official f594961 legacy Server compatibility. Optical math and 150/300/650/800/1150ms timings retained.
    private void postLegacyServerFlashStep(long delayMs, Runnable step) {
        final long generation = flashGeneration;
        livenessHandler.postDelayed(() -> {
            if (stopped || isFinishing() || !isContinuousFlashing || !legacyServerFlashActive || generation != flashGeneration || !recognitionGate.isCurrent(flashRecognitionSession)) return;
            step.run();
        }, delayMs);
    }

    private void startLegacyServerFlashChallenge() {
        runOnUiThread(() -> {
            if (stopped || !recognitionGate.isCurrent(flashRecognitionSession) || faceOverlayView == null) return;
            legacyServerFlashActive = true;
            final long generation = flashGeneration;
            setWindowBrightnessMax();

            Arrays.fill(rgbBaseline, 0f);
            Arrays.fill(rgbRedFlash, 0f);
            Arrays.fill(rgbBlueFlash, 0f);
            baseSampleCount = redSampleCount = blueSampleCount = 0;
            colorFlashPhase = 3;                 // thu baseline
            isContinuousFlashing = true;
            lockCameraAutoExposureAndWhiteBalance(true);

            postLegacyServerFlashStep(150, () -> { colorFlashPhase = 0; faceOverlayView.setMaskColor(Color.parseColor("#FF0000")); });
            postLegacyServerFlashStep(300, () -> colorFlashPhase = 1);
            postLegacyServerFlashStep(650, () -> { colorFlashPhase = 0; faceOverlayView.setMaskColor(Color.parseColor("#0000FF")); });
            postLegacyServerFlashStep(800, () -> colorFlashPhase = 2);
            postLegacyServerFlashStep(1150, () -> {
                faceOverlayView.resetMaskColor();
                colorFlashPhase = 0;
                lockCameraAutoExposureAndWhiteBalance(false);
                final float shift = calculateLegacyRedBlueShiftValue();
                final boolean passed = evaluateLegacyRedBlueRatioCycle();
                // Chờ camera cân sáng lại trước khi cắt ảnh so khớp.
                livenessHandler.postDelayed(() -> {
                    if (stopped || isFinishing() || !legacyServerFlashActive || generation != flashGeneration || !recognitionGate.isCurrent(flashRecognitionSession)) return;
                    stopContinuousColorFlash();
                    if (livenessLogic != null) livenessLogic.onFlashChallengeResult(passed, shift);
                }, 220);
            });
        });
    }

    private void sampleLegacyServerFlashFrame(byte[] data, Camera cam) {
        int phase = colorFlashPhase;
        if (phase < 1 || phase > 3) return;
        try {
            Camera.Size size = cam.getParameters().getPreviewSize();
            Rect faceBounds = (imageRotation == 270) ? lastFaceBounds : null;
            float[] sample = calculateLegacyFaceCoreRGB(data, size.width, size.height, faceBounds);
            float[] target = phase == 1 ? rgbRedFlash : (phase == 2 ? rgbBlueFlash : rgbBaseline);
            int n = phase == 1 ? redSampleCount : (phase == 2 ? blueSampleCount : baseSampleCount);
            for (int i = 0; i < 3; i++) target[i] = (target[i] * n + sample[i]) / (n + 1);
            if (phase == 1) redSampleCount++; else if (phase == 2) blueSampleCount++; else baseSampleCount++;
        } catch (Exception e) {
            Log.e(TAG, "Flash sample error", e);
        }
    }

    private float calculateLegacyRedBlueShiftValue() {
        float ratioRedInRedFlash  = rgbRedFlash[0]  / (rgbRedFlash[2]  + 1.0f);
        float ratioRedInBlueFlash = rgbBlueFlash[0] / (rgbBlueFlash[2] + 1.0f);
        return ratioRedInRedFlash - ratioRedInBlueFlash;
    }

    private boolean evaluateLegacyRedBlueRatioCycle() {
        if (redSampleCount == 0 || blueSampleCount == 0 || lastFaceBounds == null) {
            Log.w(TAG, "Flash thất bại: thiếu mẫu hoặc mất khuôn mặt");
            return false;
        }
        if (Math.abs(lastFaceEulerY) > 15.0f || Math.abs(lastFaceEulerX) > 15.0f) {
            Log.w(TAG, "Flash thất bại: mặt không giữ thẳng khi kiểm tra ánh sáng");
            return false;
        }
        float rRed = rgbRedFlash[0], gRed = rgbRedFlash[1], bRed = rgbRedFlash[2];
        float rBlue = rgbBlueFlash[0], gBlue = rgbBlueFlash[1], bBlue = rgbBlueFlash[2];

        float lumaRed  = 0.299f * rRed  + 0.587f * gRed  + 0.114f * bRed;
        float lumaBlue = 0.299f * rBlue + 0.587f * gBlue + 0.114f * bBlue;
        if (lumaRed > 240.0f && lumaBlue > 240.0f) {
            Log.w(TAG, "Flash thất bại: chói quá cao");
            return false;
        }
        float ratioRedInRedFlash  = rRed  / (bRed  + 1.0f);
        float ratioRedInBlueFlash = rBlue / (bBlue + 1.0f);
        float redBlueShift = ratioRedInRedFlash - ratioRedInBlueFlash;

        float sumRed  = rRed  + gRed  + bRed  + 1e-3f;
        float sumBlue = rBlue + gBlue + bBlue + 1e-3f;
        float normRedShift  = (rRed / sumRed)   - (rBlue / sumBlue);
        float normBlueShift = (bBlue / sumBlue) - (bRed / sumRed);

        boolean baseCheckPassed = true;
        if (baseSampleCount > 0) {
            baseCheckPassed = (rRed - rgbBaseline[0] >= -2.0f) && (bBlue - rgbBaseline[2] >= -2.0f);
        }
        boolean passed = (redBlueShift >= 0.008f)
                && (normRedShift >= 0.0010f)
                && (normBlueShift >= 0.0010f)
                && (ratioRedInRedFlash > ratioRedInBlueFlash)
                && baseCheckPassed;
        if (!qrCheckin) Log.d(TAG, String.format("Flash Check -> shift: %.3f, normR: %.3f, normB: %.3f => PASS: %b",
                redBlueShift, normRedShift, normBlueShift, passed));
        return passed;
    }

    /** Lấy mẫu RGB vùng lõi da mặt (co vào 22%). faceBoundsRot270 = null -> dùng vùng giữa khung. */
    private float[] calculateLegacyFaceCoreRGB(byte[] nv21Data, int width, int height, Rect faceBoundsRot270) {
        if (nv21Data == null || width <= 0 || height <= 0) return new float[]{0f, 0f, 0f};

        int startX = width * 3 / 8, endX = width * 5 / 8;
        int startY = height * 3 / 8, endY = height * 5 / 8;

        if (faceBoundsRot270 != null && faceBoundsRot270.width() > 20 && faceBoundsRot270.height() > 20) {
            int padX = (int) (faceBoundsRot270.width()  * 0.22f);
            int padY = (int) (faceBoundsRot270.height() * 0.22f);
            int coreLeft = faceBoundsRot270.left + padX, coreRight = faceBoundsRot270.right - padX;
            int coreTop  = faceBoundsRot270.top  + padY, coreBottom = faceBoundsRot270.bottom - padY;

            int mappedStartY = Math.max(0, Math.min(height - 1, coreLeft));
            int mappedEndY   = Math.max(0, Math.min(height,     coreRight));
            int mappedStartX = Math.max(0, Math.min(width - 1,  width - coreBottom));
            int mappedEndX   = Math.max(0, Math.min(width,      width - coreTop));
            if (mappedEndX - mappedStartX >= 12 && mappedEndY - mappedStartY >= 12) {
                startX = mappedStartX; endX = mappedEndX;
                startY = mappedStartY; endY = mappedEndY;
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

    /** Khuôn mặt có nằm trong khung oval không (toạ độ ML Kit xoay 270, preview lật gương). */
    private boolean checkFaceInCircle(Rect faceBoundsRot270, int imageWidth, int imageHeight) {
        if (faceOverlayView == null || faceBoundsRot270 == null || surfaceView == null) return false;
        if (imageRotation != 270) return true;   // công thức ánh xạ chỉ đúng với xoay 270
        Rect valid = faceOverlayView.getValidArea();
        int viewWidth = surfaceView.getWidth(), viewHeight = surfaceView.getHeight();
        int mlkitWidth = imageHeight, mlkitHeight = imageWidth;
        if (viewWidth == 0 || viewHeight == 0 || mlkitWidth == 0 || mlkitHeight == 0) return false;

        int mirroredLeft  = mlkitWidth - faceBoundsRot270.right;
        int mirroredRight = mlkitWidth - faceBoundsRot270.left;
        float scaleX = (float) viewWidth / mlkitWidth;
        float scaleY = (float) viewHeight / mlkitHeight;
        float mappedLeft = mirroredLeft * scaleX, mappedRight = mirroredRight * scaleX;
        float mappedTop = faceBoundsRot270.top * scaleY, mappedBottom = faceBoundsRot270.bottom * scaleY;
        float cx = (mappedLeft + mappedRight) / 2.0f, cy = (mappedTop + mappedBottom) / 2.0f;

        boolean performingChallenge = livenessLogic != null
                && livenessLogic.getCurrentState() != LivenessLogic.State.IDLE
                && livenessLogic.getCurrentState() != LivenessLogic.State.WAITING_FOR_FACE;
        int tolerance = performingChallenge ? 110 : 65;

        boolean centerInside = cx >= valid.left && cx <= valid.right && cy >= valid.top && cy <= valid.bottom;
        boolean insideX = mappedLeft >= valid.left - tolerance && mappedRight <= valid.right + tolerance;
        boolean insideY = mappedTop >= valid.top - tolerance && mappedBottom <= valid.bottom + tolerance;
        boolean properSize = ((mappedRight - mappedLeft) / valid.width()) >= 0.35f;
        return centerInside && insideX && insideY && properSize;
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

        final long captureSession = recognitionGate.session();
        final Camera source = camera;
        camera.setPreviewCallback(null);

        timeoutHandler.postDelayed(() -> {
            if (!recognitionGate.isCurrent(captureSession) || camera != source) return;
            try {
                camera.takePicture(
                        null,
                        null,
                        (data, cam) -> {
                            if (!recognitionGate.isCurrent(captureSession) || cam != source) return;
                            if (data == null || data.length == 0) {
                                runOnUiThread(() -> {
                                    tvStatus.setText("Lỗi lấy dữ liệu ảnh! Hãy thử lại.");
                                    resetCaptureState();
                                });
                                return;
                            }
                            submitBackground(() -> decodeAndRotateBitmap(data, captureSession));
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

    private void decodeAndRotateBitmap(byte[] data, long captureSession) {
        try {
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, options);
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (Math.max(options.outWidth, options.outHeight) / options.inSampleSize > 1600) options.inSampleSize *= 2;
            Bitmap srcBitmap = BitmapFactory.decodeByteArray(data, 0, data.length, options);
            if (srcBitmap == null) {
                runOnUiThread(() -> {
                    if (!recognitionGate.isCurrent(captureSession)) return;
                    tvStatus.setText("Lỗi giải mã hình ảnh!");
                    resetCaptureState();
                });
                return;
            }

            // srcBitmap luôn được recycle bên trong helper (kể cả khi createBitmap ném lỗi).
            Bitmap rotatedBitmap = rotateAndRecycleSource(srcBitmap, imageRotation);

            if (photoOnly) {
                try {
                    if (!stopped) savePhotoAndReturn(rotatedBitmap, null, captureSession);
                } finally {
                    rotatedBitmap.recycle();
                }
                return;
            }

            runOnUiThread(() -> {
                if (stopped || !recognitionGate.isCurrent(captureSession)) rotatedBitmap.recycle();
                else detectFaceOnMainThread(rotatedBitmap, captureSession);
            });

        } catch (Exception e) {
            Log.e(TAG, "Lỗi decodeAndRotateBitmap", e);
            runOnUiThread(() -> {
                if (!recognitionGate.isCurrent(captureSession)) return;
                tvStatus.setText("Lỗi xử lý ảnh.");
                resetCaptureState();
            });
        }
    }

//    private void detectFaceOnMainThread(Bitmap rotatedBitmap) {
//        InputImage image = InputImage.fromBitmap(rotatedBitmap, 0);
//
//        faceDetector.process(image)
//                .addOnSuccessListener(faces -> {
//                    if (stopped) { rotatedBitmap.recycle(); return; }
//                    if (faces == null || faces.size() != 1) {
//                        rotatedBitmap.recycle();
//                        tvStatus.setText("Hãy chụp ảnh chỉ có một khuôn mặt.");
//                        resetCaptureState();
//                        return;
//                    }
//
//                    Face detectedFace = faces.get(0);
//                    Rect bounds = detectedFace.getBoundingBox();
//                    int x = Math.max(0, bounds.left);
//                    int y = Math.max(0, bounds.top);
//                    int w = Math.min(bounds.width(),  rotatedBitmap.getWidth()  - x);
//                    int h = Math.min(bounds.height(), rotatedBitmap.getHeight() - y);
//
//                    if (w <= 0 || h <= 0) {
//                        rotatedBitmap.recycle();
//                        tvStatus.setText("Vùng khuôn mặt không hợp lệ! Hãy thử lại.");
//                        resetCaptureState();
//                        return;
//                    }
//
//                    Bitmap croppedFace;
//                    try {
//                        // rotatedBitmap luôn được recycle trong helper (kể cả khi lỗi/OOM).
//                        croppedFace = cropAndRecycleSource(rotatedBitmap, x, y, w, h);
//                    } catch (RuntimeException cropError) {
//                        tvStatus.setText("Vùng khuôn mặt không hợp lệ! Hãy thử lại.");
//                        resetCaptureState();
//                        return;
//                    }
//
//                    if (!submitBackground(() -> processEmbeddingAndSave(croppedFace))) {
//                        croppedFace.recycle();
//                        isProcessingFrame = false;
//                    }
//                })
//                .addOnFailureListener(e -> {
//                    rotatedBitmap.recycle();
//                    if (stopped) return;
//                    Log.e(TAG, "MLKit faceDetector thất bại", e);
//                    tvStatus.setText("Không thể phân tích khuôn mặt. Vui lòng thử lại.");
//                    resetCaptureState();
//                });
//    }

    private void detectFaceOnMainThread(Bitmap rotatedBitmap, long captureSession) {
        InputImage image = InputImage.fromBitmap(rotatedBitmap, 0);

        faceDetector.process(image)
                .addOnSuccessListener(faces -> {
                    if (stopped || !recognitionGate.isCurrent(captureSession)) {
                        rotatedBitmap.recycle();
                        return;
                    }

                    if (faces == null || faces.size() != 1) {
                        rotatedBitmap.recycle();
                        tvStatus.setText("Hãy chụp ảnh chỉ có một khuôn mặt.");
                        resetCaptureState();
                        return;
                    }

                    Face detectedFace = faces.get(0);
                    Bitmap alignedFace = null;

                    try {
                        // MBF/R50 cần ảnh đã căn chỉnh theo 5 landmarks.
                        if (mbfEnabled) {
                            List<PointF> landmarks =
                                    extractMbfLandmarks(detectedFace);

                            if (landmarks == null) {
                                throw new IllegalArgumentException(
                                        "Không phát hiện đủ 5 landmarks"
                                );
                            }

                            // Phải align trước khi cropAndRecycleSource.
                            alignedFace = FaceAlignmentHelper.align(
                                    rotatedBitmap,
                                    landmarks
                            );
                        }

                        Rect bounds = detectedFace.getBoundingBox();

                        int x = Math.max(0, bounds.left);
                        int y = Math.max(0, bounds.top);

                        int w = Math.min(
                                bounds.width(),
                                rotatedBitmap.getWidth() - x
                        );

                        int h = Math.min(
                                bounds.height(),
                                rotatedBitmap.getHeight() - y
                        );

                        if (w <= 0 || h <= 0) {
                            throw new IllegalArgumentException(
                                    "Vùng khuôn mặt không hợp lệ"
                            );
                        }

                        // Ảnh crop dành cho MobileFaceNet 192D.
                        // Keep the source alive until the worker saves the student avatar.
                        boolean fullFrame = isStudentRegistration();
                        Bitmap croppedFace = fullFrame
                                ? Bitmap.createBitmap(rotatedBitmap, x, y, w, h)
                                : cropAndRecycleSource(rotatedBitmap, x, y, w, h);

                        Bitmap finalAlignedFace = alignedFace;

                        if (!submitBackground(() ->
                                processEmbeddingAndSave(
                                        croppedFace,
                                        finalAlignedFace,
                                        fullFrame ? rotatedBitmap : null, captureSession
                                ))) {

                            croppedFace.recycle();
                            if (fullFrame && !rotatedBitmap.isRecycled()) rotatedBitmap.recycle();

                            if (finalAlignedFace != null) {
                                finalAlignedFace.recycle();
                            }

                            isProcessingFrame = false;
                        }

                    } catch (Exception e) {
                        if (!rotatedBitmap.isRecycled()) {
                            rotatedBitmap.recycle();
                        }

                        if (alignedFace != null
                                && !alignedFace.isRecycled()) {
                            alignedFace.recycle();
                        }

                        Log.e(TAG, "Face alignment failed", e);

                        tvStatus.setText(
                                "Không thể căn chỉnh khuôn mặt. Vui lòng thử lại."
                        );

                        resetCaptureState();
                    }
                })
                .addOnFailureListener(e -> {
                    if (!rotatedBitmap.isRecycled()) {
                        rotatedBitmap.recycle();
                    }

                    if (stopped || !recognitionGate.isCurrent(captureSession)) return;

                    Log.e(TAG, "MLKit faceDetector thất bại", e);

                    tvStatus.setText(
                            "Không thể phân tích khuôn mặt. Vui lòng thử lại."
                    );

                    resetCaptureState();
                });
    }

    /**
     * Lấy 5 điểm landmarks theo thứ tự ArcFace:
     * 1. Mắt trái
     * 2. Mắt phải
     * 3. Chóp mũi
     * 4. Khóe miệng trái
     * 5. Khóe miệng phải
     */
    private List<PointF> extractMbfLandmarks(Face face) {
        if (face == null) {
            return null;
        }

        FaceLandmark leftEye =
                face.getLandmark(FaceLandmark.LEFT_EYE);

        FaceLandmark rightEye =
                face.getLandmark(FaceLandmark.RIGHT_EYE);

        FaceLandmark nose =
                face.getLandmark(FaceLandmark.NOSE_BASE);

        FaceLandmark leftMouth =
                face.getLandmark(FaceLandmark.MOUTH_LEFT);

        FaceLandmark rightMouth =
                face.getLandmark(FaceLandmark.MOUTH_RIGHT);

        if (leftEye == null || rightEye == null ||
                nose == null || leftMouth == null ||
                rightMouth == null) {

            Log.w(TAG, "ML Kit không phát hiện đủ 5 landmarks");
            return null;
        }

        PointF p1 = leftEye.getPosition();
        PointF p2 = rightEye.getPosition();
        PointF p3 = nose.getPosition();
        PointF p4 = leftMouth.getPosition();
        PointF p5 = rightMouth.getPosition();

        if (p1 == null || p2 == null || p3 == null ||
                p4 == null || p5 == null) {
            return null;
        }

        return Arrays.asList(
                new PointF(p1.x, p1.y),
                new PointF(p2.x, p2.y),
                new PointF(p3.x, p3.y),
                new PointF(p4.x, p4.y),
                new PointF(p5.x, p5.y)
        );
    }

//    private void processEmbeddingAndSave(Bitmap croppedFace) {
//        try {
//            if (stopped) return;
//            float[] currentEmbedding = faceMatchHelper.getFaceEmbedding(croppedFace);
//            if (!FaceSimilarityCalculator.isValidEmbedding(currentEmbedding)) {
//                throw new IllegalStateException("Không thể trích xuất vector khuôn mặt");
//            }
//            FaceRepository repo = FaceRepository.getInstance(this);
//            float[] previous = repo.getEmbedding(entityId, targetFolder);
//            if (previous != null && !FaceSimilarityCalculator.isMatch(previous, currentEmbedding)) {
//                throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
//            }
//            DuplicateCheckResult duplicate = checkDuplicateFace(currentEmbedding, entityId);
//            if (duplicate.isDuplicate()) {
//                throw new IllegalArgumentException("Khuôn mặt đã tồn tại: " + duplicate.getMatchedEntityId());
//            }
//            savePhotoAndReturn(croppedFace, currentEmbedding);
//        } catch (Exception e) {
//            Log.e(TAG, "Face capture failed", e);
//            runOnUiThread(() -> {
//                if (!stopped) {
//                    tvStatus.setText("Không thể xử lý khuôn mặt. Vui lòng thử lại.");
//                    resetCaptureState();
//                }
//            });
//        } finally {
//            if (!croppedFace.isRecycled()) croppedFace.recycle();
//        }
//    }

    private boolean isStudentRegistration() {
        return !photoOnly && !isAutoCheckinMode && FOLDER_STUDENTS.equals(targetFolder)
                && MODE_REGISTER.equals(getIntent().getStringExtra(EXTRA_MODE));
    }

    private void processEmbeddingAndSave(
            Bitmap croppedFace,
            Bitmap alignedFace,
            Bitmap avatarFrame, long captureSession
    ) {
        try {
            if (stopped || !recognitionGate.isCurrent(captureSession)) return;

            // Model cũ: MobileFaceNet 192D.
            float[] currentEmbedding =
                    faceMatchHelper.getFaceEmbedding(croppedFace);

            if (!FaceSimilarityCalculator.isValidEmbedding(
                    currentEmbedding
            )) {
                throw new IllegalStateException(
                        "Không thể trích xuất vector 192D"
                );
            }

            // Model mới: MBF/R50 512D.
            float[] mbfEmbedding = null;

            if (mbfEnabled) {
                if (mbf512Helper == null || alignedFace == null) {
                    throw new IllegalStateException(
                            "MBF/R50 chưa được khởi tạo hoặc ảnh căn chỉnh bị thiếu"
                    );
                }

                mbfEmbedding =
                        mbf512Helper.getFaceEmbedding(alignedFace);

                if (mbfEmbedding == null
                        || mbfEmbedding.length != 512) {
                    throw new IllegalStateException(
                            "Embedding MBF/R50 không hợp lệ"
                    );
                }
            }

            FaceRepository repo = FaceRepository.getInstance(this);
            if (mbfEnabled && FOLDER_STUDENTS.equals(targetFolder)) {
                if (!Mbf512SimilarityCalculator.isValidEmbedding(mbfEmbedding)) {
                    throw new IllegalArgumentException("Embedding MBF/R50 512D không hợp lệ");
                }

                float[] previousMbf = repo.getActive512Embedding(entityId,targetFolder);
                if (Mbf512SimilarityCalculator.isValidEmbedding(previousMbf)) {
                    if (!Mbf512SimilarityCalculator.isMatch(previousMbf, mbfEmbedding, FaceModelConfig.getMatchThreshold(this))) {
                        throw new IllegalArgumentException("Khuôn mặt MBF/R50 không khớp với sinh viên hiện tại");
                    }
                } else {
                    // Tương thích hồ sơ legacy chưa có MBF/R50: chỉ xác minh 192D
                    // với 192D cũ, không bao giờ so sánh chéo hai model.
                    float[] previousLegacy = repo.getEmbedding(entityId, targetFolder);
                    if (FaceSimilarityCalculator.isValidEmbedding(previousLegacy)
                            && !FaceSimilarityCalculator.isMatch(previousLegacy, currentEmbedding)) {
                        throw new IllegalArgumentException(
                                "Hồ sơ cũ chưa có MBF/R50 và khuôn mặt mới không khớp dữ liệu cũ");
                    }
                }

                DuplicateCheckResult duplicateMbf =
                        repo.checkDuplicateActive512(mbfEmbedding,"students",entityId);
                if (duplicateMbf.isDuplicate()) {
                    showDuplicateFace(duplicateMbf, captureSession);
                    return;
                }
            } else if (mbfEnabled && FOLDER_ADMINS.equals(targetFolder)) {
                // Admin: luu 512D MBF/R50. Khong bao gio so sanh cheo 192D voi 512D.
                if (!Mbf512SimilarityCalculator.isValidEmbedding(mbfEmbedding)) {
                    throw new IllegalArgumentException("Embedding MBF/R50 512D không hợp lệ");
                }
                float[] previousAdmin = repo.getActive512Embedding(entityId, targetFolder);
                if (Mbf512SimilarityCalculator.isValidEmbedding(previousAdmin)) {
                    if (!Mbf512SimilarityCalculator.isMatch(previousAdmin, mbfEmbedding, FaceModelConfig.getMatchThreshold(this))) {
                        throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                    }
                } else if (FaceSimilarityCalculator.isValidEmbedding(previousAdmin)
                        && !FaceSimilarityCalculator.isMatch(previousAdmin, currentEmbedding)) {
                    // Admin cu (192D) nang cap len 512D: xac minh cung model 192D truoc.
                    throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                }
                DuplicateCheckResult duplicateAdmin = repo.checkDuplicateActive512(mbfEmbedding, "admins", entityId);
                if (duplicateAdmin.isDuplicate()) {
                    showDuplicateFace(duplicateAdmin, captureSession);
                    return;
                }
            } else {
                // Luồng legacy vẫn giữ embedding 192D riêng.
                float[] previous = repo.getEmbedding(entityId, targetFolder);
                if (previous != null && !FaceSimilarityCalculator.isMatch(previous, currentEmbedding)) {
                    throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                }
                DuplicateCheckResult duplicate = checkDuplicateFace(currentEmbedding, entityId);
                if (duplicate.isDuplicate()) {
                    throw new IllegalArgumentException("Khuôn mặt đã tồn tại: "
                            + duplicate.getMatchedEntityId());
                }
            }

            savePhotoAndReturn(
                    avatarFrame != null ? avatarFrame : croppedFace,
                    currentEmbedding,
                    mbfEmbedding, captureSession
            );

        } catch (Exception e) {
            Log.e(TAG, "Face capture failed", e);

            runOnUiThread(() -> {
                if (!stopped && recognitionGate.isCurrent(captureSession)) {
                    tvStatus.setText(
                            "Không thể xử lý khuôn mặt. Vui lòng thử lại."
                    );

                    resetCaptureState();
                }
            });

        } finally {
            if (avatarFrame != null && !avatarFrame.isRecycled()) avatarFrame.recycle();
            if (!croppedFace.isRecycled()) {
                croppedFace.recycle();
            }

            if (alignedFace != null && !alignedFace.isRecycled()) {
                alignedFace.recycle();
            }
        }
    }


    // ==================== CÁC HÀM BỔ TRỢ ====================

    /** A duplicate is a real answer, so it must not be hidden behind the generic capture error. */
    private void showDuplicateFace(DuplicateCheckResult duplicate, long captureSession) {
        String message = UserErrorMessages.fromValidation(duplicate.getMessage(),
                "Khuôn mặt đã được đăng ký cho tài khoản khác.");
        runOnUiThread(() -> {
            if (stopped || !recognitionGate.isCurrent(captureSession)) return;
            resetCaptureState();
            tvStatus.setText(message);
            AppNotice.makeText(this, message, Toast.LENGTH_LONG).show();
        });
    }

    /** Match stored vectors; display photos are not part of the matching decision. */
    private DuplicateCheckResult checkDuplicateFace(float[] newEmbedding, String currentEntityId) {
        return FaceRepository.getInstance(this).checkDuplicateFace(newEmbedding, targetFolder, currentEntityId);
    }

    /**
     * Quá tải tương thích ngược (nhận Bitmap) nếu có nơi gọi cũ
     */
    private String checkDuplicateFace(Bitmap newFaceCrop) {
        if (newFaceCrop == null) return null;
        float[] newEmbedding = faceMatchHelper.getFaceEmbedding(newFaceCrop);
        if (!FaceSimilarityCalculator.isValidEmbedding(newEmbedding)) return null;
        DuplicateCheckResult result = checkDuplicateFace(newEmbedding, entityId);
        return result.isDuplicate() ? result.getMatchedEntityId() : null;
    }

    private void resetCaptureState() {
        runOnUiThread(() -> {
            if (stopped || isFinishing()) return;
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

    /**
     * Lưu ảnh vào file TẠM THỜI (không xóa file avatar chính thức cũ).
     * Chỉ thực hiện đổi tên và xóa file cũ bên màn hình AddStudentActivity khi nhấn Lưu.
     */
    private void savePhotoAndReturn(Bitmap bitmap, float[] embedding) throws IOException {
        savePhotoAndReturn(bitmap, embedding, recognitionGate.session());
    }

    private void savePhotoAndReturn(Bitmap bitmap, float[] embedding, long session) throws IOException {
        savePhotoAndReturn(bitmap, embedding, null, session);
    }

    // Luồng đăng ký trả về cả vector 192D và MBF/R50 512D.
    private void savePhotoAndReturn(Bitmap bitmap, float[] embedding, float[] mbfEmbedding)
            throws IOException {
        savePhotoAndReturn(bitmap, embedding, mbfEmbedding, recognitionGate.session());
    }

    private void savePhotoAndReturn(Bitmap bitmap, float[] embedding, float[] mbfEmbedding,
                                    long session) throws IOException {
        if (!recognitionGate.isCurrent(session) || (isAutoCheckinMode && !recognitionGate.allows(session))) return;
        String capturedModel = mbf512Helper == null ? null : mbf512Helper.getModelKey();
        String path = isStudentRegistration() && mbfEmbedding != null
                ? FacePhotoFiles.stageStudentAvatar(this, bitmap)
                : FacePhotoFiles.stage(this, targetFolder, bitmap);
        runOnUiThread(() -> {
            if (stopped || isFinishing() || !recognitionGate.isCurrent(session)
                    || (isAutoCheckinMode && !recognitionGate.allows(session))) {
                FacePhotoFiles.deleteTemp(path);
                return;
            }
            Intent result = new Intent();
            result.putExtra(EXTRA_ENTITY_ID, entityId);
            result.putExtra(EXTRA_STUDENT_ID, entityId);
            result.putExtra(RESULT_PHOTO_PATH, path);
            if (photoOnly && isAutoCheckinMode) result.putExtra(RESULT_LIVENESS_FAILED, false);
            if (!photoOnly) {
                result.putExtra(RESULT_FACE_MATCHED, true);
                result.putExtra(RESULT_FACE_EMBEDDING, embedding);
                if (mbfEmbedding != null) {
                    result.putExtra(RESULT_MBF_EMBEDDING, mbfEmbedding);
                    result.putExtra("face_model_512", capturedModel);
                }
            }
            setResult(RESULT_OK, result);
            finish();
        });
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
                if (livenessEnabled && isAutoCheckinMode && ready && livenessLogic != null
                        && livenessLogic.getCurrentState() == LivenessLogic.State.IDLE) {
                    livenessLogic.start();   // surface duoc tao lai: bat buoc lam lai Liveness
                }
            } catch (Exception e) {
                Log.e(TAG, "surfaceChanged error", e);
            }
        }
    }

    @Override
    public void surfaceDestroyed(@NonNull SurfaceHolder holder) {
        objectScans.reset();
        recognitionGate.invalidate();
        if (livenessEnabled && livenessLogic != null) {
            // Khong start() lai khi surface dang bi huy; surfaceChanged/onResume se khoi dong lai khi camera san sang.
            stopTimeout();
            stopContinuousColorFlash();
            livenessLogic.reset();
            lastLivenessState = null;
            verifyFailCount = 0;
        }
        releaseCamera();
    }

    private void releaseCamera() {
        if (camera != null) {
            isSafeToCapture = false;
            try {
                camera.setPreviewCallback(null);
                camera.stopPreview();
            } catch (RuntimeException e) { Log.w(TAG, "Camera already stopped", e); }
            finally { camera.release(); camera = null; }
        }
    }
}
