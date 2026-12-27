package com.iritech.irissample;

import android.Manifest;
import com.google.android.gms.tasks.Tasks;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.List;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.text.TextUtils;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
//import com.iritech.iris.CaptureActivity;
//import com.iritech.iris.Constants;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import com.iritech.irissample.database.face.DuplicateCheckResult;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.FaceModelConfig;
import com.iritech.irissample.face.Face512EmbeddingExtractor;
import android.graphics.PointF;

public class ProfileActivity extends AppCompatActivity {
    static final String IDENTITY = "profile_identity";
    private volatile Bundle screenIdentity;
    private final ExecutorService faceWorker = Executors.newSingleThreadExecutor();
    private volatile boolean faceDestroyed;
    private float[] pendingFaceEmbedding;
    private boolean faceBusy;


    private DatabaseHelper          dbHelper;
    private PasswordValidationHelper validationHelper;
    private FaceDetector            faceDetector;
    private FaceMatchHelper         faceMatchHelper;
    private Face512EmbeddingExtractor  mbfHelper;

    private volatile String currentUserEmail;
    private String  currentUserRole;
    private boolean isEditMode   = false;
    private boolean isFirstLogin = false;

    // ── Views ────────────────────────────────────────────────────────────────
    private ImageView    imageViewAvatar;
    private EditText     editTextEmail, editTextPassword, editTextConfirmPassword;
    private EditText     editTextFullName, editTextDob, editTextPhone, editTextDescription;
    private CheckBox     checkBoxShowPassword;
    private Spinner      spinnerGender;
    private TextView     textViewRole, textViewEmployeeCode, textViewError, textViewIrisStatus;
    private Button       buttonSave, buttonCancel, buttonEdit;
    private Button       buttonCamera, buttonGallery, buttonEnrollIris;
    private LinearLayout layoutPasswordSection, layoutActionButtons, layoutAvatarButtons;

    private String photoPath; // đường dẫn ảnh đang lưu trong DB / vừa chọn

    // ── Request codes ────────────────────────────────────────────────────────
    private static final int REQUEST_STORAGE_PERMISSION  = 101;
    private static final int REQUEST_GALLERY_PICK        = 103;
    private static final int REQUEST_CODE_ENROLL_IRIS    = 2002;
    private static final int REQUEST_IRIS_PERMISSIONS    = 104;
    private static final int REQUEST_IRIS_SDK_PERMISSION = 105;
    private static final int REQUEST_CODE_FACE_CAPTURE   = 200; // ★ camera qua FaceCaptureActivity

    private static final String IRIS_SDK_PERMISSION = "com.id2mp.permissions.IRIS";
    private Intent pendingIrisIntent;

    // ==================== LIFECYCLE ====================

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        dbHelper         = DatabaseHelper.getInstance(this);
        validationHelper = new PasswordValidationHelper(dbHelper);
        //CaptureActivity.setUSBActivity(this);

        screenIdentity = savedInstanceState == null ? getIntent().getBundleExtra(IDENTITY)
                : savedInstanceState.getBundle(IDENTITY);
        if (savedInstanceState == null && screenIdentity == null)
            screenIdentity = ExistingStudentEnrollmentRepository.identity(this);
        currentUserEmail = savedInstanceState == null ? getIntent().getStringExtra("USER_EMAIL")
                : savedInstanceState.getString("profile_email");
        isFirstLogin = savedInstanceState == null ? getIntent().getBooleanExtra("IS_FIRST_LOGIN", false)
                : savedInstanceState.getBoolean("profile_first_login", false);
        if (!requireScreenAccess()) return;
        setContentView(R.layout.activity_profile);
        FeatureUi.backArrowAbove(this);

        if (TextUtils.isEmpty(currentUserEmail)) {
            AppNotice.makeText(this, "Không tìm thấy thông tin người dùng", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        // MLKit face detector — chỉ dùng cho flow thư viện ảnh
        FaceDetectorOptions opts = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.15f)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .build();
        faceDetector    = FaceDetection.getClient(opts);
        faceWorker.execute(() -> faceMatchHelper = FaceMatchHelper.getInstance(getApplicationContext()));

        if (isFirstLogin) isEditMode = true;

        initializeViews();
        setupGenderSpinner();
        loadUserData();
        setViewMode();
        setupListeners();
        if (isFirstLogin) setEditMode();
        if (savedInstanceState != null && savedInstanceState.getFloatArray("pending_face_" + FaceModelConfig.getActiveModel(this)) != null) {
            photoPath = savedInstanceState.getString("pending_photo");
            pendingFaceEmbedding = savedInstanceState.getFloatArray("pending_face_" + FaceModelConfig.getActiveModel(this));
            if (photoPath != null) imageViewAvatar.setImageURI(Uri.fromFile(new File(photoPath)));
        }
    }

    private boolean hasScreenAccess() {
        synchronized (DatabaseWriteLock.class) {
            return !faceDestroyed && screenIdentity != null
                    && java.util.Objects.equals(currentUserEmail, AccessPolicy.email())
                    && new ExistingStudentEnrollmentRepository(this, null, screenIdentity).sameIdentity()
                    && AccessPolicy.can(dbHelper, AccessPolicy.Action.PROFILE, null);
        }
    }

    private boolean requireScreenAccess() {
        if (hasScreenAccess()) return true;
        faceDestroyed = true;
        pendingFaceEmbedding = null;
        FacePhotoFiles.deleteTemp(photoPath);
        photoPath = null;
        for (EditText field : new EditText[]{editTextEmail, editTextPassword, editTextConfirmPassword,
                editTextFullName, editTextDob, editTextPhone, editTextDescription})
            if (field != null) field.setText("");
        for (TextView field : new TextView[]{textViewRole, textViewEmployeeCode, textViewIrisStatus})
            if (field != null) field.setText("");
        if (imageViewAvatar != null) imageViewAvatar.setImageDrawable(null);
        finish();
        return false;
    }

    @Override protected void onResume() {
        super.onResume();
        requireScreenAccess();
    }

    @Override
    protected void onDestroy() {
        faceDestroyed = true;
        boolean changing = isChangingConfigurations();
        faceWorker.execute(() -> {
            if (faceDetector != null) faceDetector.close();
            if (faceMatchHelper != null) faceMatchHelper.close();
            if (mbfHelper != null) { try { mbfHelper.close(); } catch (Exception ignored) { } }
            if (!changing) FacePhotoFiles.deleteTemp(photoPath);
        });
        faceWorker.shutdown();
        super.onDestroy();
    }

    // ==================== INIT ====================

    private void initializeViews() {
        imageViewAvatar         = findViewById(R.id.imageViewAvatar);
        editTextEmail           = findViewById(R.id.editTextEmail);
        editTextPassword        = findViewById(R.id.editTextPassword);
        editTextConfirmPassword = findViewById(R.id.editTextConfirmPassword);
        checkBoxShowPassword    = findViewById(R.id.checkBoxShowPassword);
        editTextFullName        = findViewById(R.id.editTextFullName);
        editTextDob             = findViewById(R.id.editTextDob);
        ProfileDatePicker.attach(this, editTextDob);
        editTextPhone           = findViewById(R.id.editTextPhone);
        spinnerGender           = findViewById(R.id.spinnerGender);
        editTextDescription     = findViewById(R.id.editTextDescription);
        textViewRole            = findViewById(R.id.textViewRole);
        textViewEmployeeCode    = findViewById(R.id.textViewEmployeeCode);
        textViewError           = findViewById(R.id.textViewError);
        textViewIrisStatus      = findViewById(R.id.textViewIrisStatus);
        buttonSave              = findViewById(R.id.buttonSave);
        buttonCancel            = findViewById(R.id.buttonCancel);
        buttonEdit              = findViewById(R.id.buttonEdit);
        buttonCamera            = findViewById(R.id.buttonCamera);
        buttonGallery           = findViewById(R.id.buttonGallery);
        buttonEnrollIris        = findViewById(R.id.buttonEnrollIris);
        layoutPasswordSection   = findViewById(R.id.layoutPasswordSection);
        layoutActionButtons     = findViewById(R.id.layoutActionButtons);
        layoutAvatarButtons     = findViewById(R.id.layoutAvatarButtons);
    }

    private void setupGenderSpinner() {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(this,
                R.array.gender_array, R.layout.item_instructor_selected);
        adapter.setDropDownViewResource(R.layout.item_instructor_dropdown);
        spinnerGender.setAdapter(adapter);
    }

    // ==================== LOAD DATA ====================

    private void loadUserData() {
        if (!requireScreenAccess()) return;
        FacePhotoFiles.deleteTemp(photoPath);
        pendingFaceEmbedding = null;
        Cursor cursor = dbHelper.getAdminByEmail(currentUserEmail);
        if (cursor != null && cursor.moveToFirst()) {
            editTextEmail.setText(cursor.getString(cursor.getColumnIndexOrThrow("email")));
            editTextFullName.setText(cursor.getString(cursor.getColumnIndexOrThrow("full_name")));
            editTextDob.setText(cursor.getString(cursor.getColumnIndexOrThrow("date_of_birth")));
            editTextPhone.setText(cursor.getString(cursor.getColumnIndexOrThrow("phone")));

            String gender = cursor.getString(cursor.getColumnIndexOrThrow("gender"));
            setSpinnerValue(spinnerGender, gender);

            editTextDescription.setText(cursor.getString(cursor.getColumnIndexOrThrow("description")));

            String role = cursor.getString(cursor.getColumnIndexOrThrow("role"));
            currentUserRole = role;
            textViewRole.setText("Vai trò: " + ("SUPER_ADMIN".equals(role) ? "Quản trị viên" : "Giảng viên"));

            if ("SUPER_ADMIN".equals(role)) {
                textViewEmployeeCode.setVisibility(View.GONE);
                ((TextView) findViewById(R.id.textViewEmailHint))
                        .setText("* Email quản trị viên không thể thay đổi");
            } else {
                int codeIdx = cursor.getColumnIndex(DatabaseHelper.COL_ADMIN_CODE);
                if (codeIdx != -1) {
                    String adminCode = cursor.getString(codeIdx);
                    if (!TextUtils.isEmpty(adminCode)) {
                        textViewEmployeeCode.setText("Mã số giảng viên: " + adminCode);
                        textViewEmployeeCode.setVisibility(View.VISIBLE);
                    } else {
                        textViewEmployeeCode.setVisibility(View.GONE);
                    }
                } else {
                    textViewEmployeeCode.setVisibility(View.GONE);
                }
            }

            photoPath = cursor.getString(cursor.getColumnIndexOrThrow("photo_path"));
            loadAvatarImage(cursor.getString(cursor.getColumnIndexOrThrow("full_name")));

            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }

        // Trạng thái mống mắt
        boolean hasIris = dbHelper.hasAdminEnrolledIris(currentUserEmail);
        if (hasIris) {
            textViewIrisStatus.setText("Đã ghi danh mống mắt");
            textViewIrisStatus.setTextColor(getColor(R.color.colorSuccess));
            buttonEnrollIris.setText("Ghi danh lại");
        } else {
            textViewIrisStatus.setText("Chưa ghi danh");
            textViewIrisStatus.setTextColor(getColor(R.color.colorTextSecondary));
            buttonEnrollIris.setText("Ghi danh mống mắt");
        }
    }

    private void loadAvatarImage(String fullName) {
        if (!TextUtils.isEmpty(photoPath) && new File(photoPath).exists()) {
            Bitmap bmp = ImageCache.loadBitmapSafe(photoPath, 192, 192);
            if (bmp != null) {
                imageViewAvatar.setImageBitmap(bmp);
                return;
            }
        }
        imageViewAvatar.setImageBitmap(InitialsAvatarHelper.generateAvatar(fullName, 192));
    }

    private void setSpinnerValue(Spinner spinner, String value) {
        ArrayAdapter adapter = (ArrayAdapter) spinner.getAdapter();
        for (int i = 0; i < adapter.getCount(); i++) {
            if (adapter.getItem(i).toString().equalsIgnoreCase(value)) {
                spinner.setSelection(i);
                return;
            }
        }
    }

    // ==================== LISTENERS ====================

    private void setupListeners() {

        buttonEdit.setOnClickListener(v -> setEditMode());

        buttonCancel.setOnClickListener(v -> {
            loadUserData();
            setViewMode();
        });

        checkBoxShowPassword.setOnCheckedChangeListener((btn, checked) -> {
            int type = checked
                    ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                    : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD;
            editTextPassword.setInputType(type);
            editTextConfirmPassword.setInputType(type);
            if (editTextPassword.getText() != null) {
                editTextPassword.setSelection(editTextPassword.getText().length());
            }
            if (editTextConfirmPassword.getText() != null) {
                editTextConfirmPassword.setSelection(editTextConfirmPassword.getText().length());
            }
        });

        // ── Nút Camera → FaceCaptureActivity (MODE_REGISTER, folder admins) ──
        buttonCamera.setOnClickListener(v -> openFaceCapture());

        // ── Nút Thư viện → chọn ảnh rồi detect + check trùng ──
        buttonGallery.setOnClickListener(v -> openGallery());

        buttonEnrollIris.setOnClickListener(v -> enrollIrisForCurrentUser());
        buttonEnrollIris.setOnLongClickListener(v -> {
            enrollIrisForCurrentUser();
            return true;
        });

        buttonSave.setOnClickListener(v -> {
            if (new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) attemptSave();
            else showBiometricAuthentication();
        });
    }

    // ==================== MỞ FACE CAPTURE (CAMERA) ====================

    /**
     * Mở FaceCaptureActivity ở chế độ đăng ký (chụp thủ công).
     * Folder = admins → file lưu vào admins/face_<adminId>.jpg
     */
    private void openFaceCapture() {
        if (!requireScreenAccess()) return;
        String adminId = dbHelper.getAdminIdByEmail(currentUserEmail);
        Intent intent  = new Intent(this, FaceCaptureActivity.class);
        intent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,     adminId);
        intent.putExtra(FaceCaptureActivity.EXTRA_EXISTING_PHOTO, photoPath);
        intent.putExtra(FaceCaptureActivity.EXTRA_MODE,   FaceCaptureActivity.MODE_REGISTER);
        intent.putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_ADMINS);
        startActivityForResult(intent, REQUEST_CODE_FACE_CAPTURE);
    }

    // ==================== MỞ THƯ VIỆN ẢNH ====================

    private boolean checkStoragePermission() { return true; }


    private void openGallery() {
        if (!requireScreenAccess()) return;
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(pick, REQUEST_GALLERY_PICK);
    }

    // ==================== XỬ LÝ KẾT QUẢ ====================

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (!requireScreenAccess()) {
            if (requestCode == REQUEST_CODE_FACE_CAPTURE && data != null)
                FacePhotoFiles.deleteTemp(data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH));
            return;
        }

        // ── Kết quả từ FaceCaptureActivity (camera) ──────────────────────────
        if (requestCode == REQUEST_CODE_FACE_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                String capturedPath = data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
                float[] capturedMbf = FaceModelConfig.getActiveModel(this).equals(data.getStringExtra("face_model_512"))
                    ? data.getFloatArrayExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING) : null;
                if (capturedPath != null && Mbf512SimilarityCalculator.isValidEmbedding(capturedMbf)) {
                    FacePhotoFiles.deleteTemp(photoPath);
                    photoPath = capturedPath;
                    pendingFaceEmbedding = capturedMbf; // Admin luu MBF/R50 512D
                    imageViewAvatar.setImageURI(Uri.fromFile(new File(photoPath)));
                } else {
                    AppNotice.makeText(this, "Không nhận được ảnh hợp lệ.", Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }

        // ── Kết quả từ thư viện ảnh ──────────────────────────────────────────
        if (requestCode == REQUEST_GALLERY_PICK && resultCode == RESULT_OK && data != null) {
            if (data.getData() != null && !faceBusy) readGalleryFace(data.getData());
        }

        // ── Kết quả ghi danh mống mắt ────────────────────────────────────────
        /*if (requestCode == REQUEST_CODE_ENROLL_IRIS && resultCode == RESULT_OK && data != null) {
            int code = data.getIntExtra(Constants.EXTRA_RESULT_CODE, -1);
            if (code == 0) {
                if (dbHelper.updateAdminIrisEnrollment(currentUserEmail)) {
                    textViewIrisStatus.setText("Đã ghi danh mống mắt");
                    textViewIrisStatus.setTextColor(getColor(R.color.colorSuccess));
                    buttonEnrollIris.setText("Ghi danh lại");
                    AppNotice.makeText(this, "Ghi danh mống mắt thành công!", Toast.LENGTH_SHORT).show();
                } else {
                    AppNotice.makeText(this, "Lỗi cập nhật database", Toast.LENGTH_SHORT).show();
                }
            } else {
                String msg = data.getStringExtra(Constants.EXTRA_RESULT_MSG);
                new AlertDialog.Builder(this)
                        .setTitle("Lỗi ghi danh mống mắt")
                        .setMessage("Mã lỗi: " + code + "\n\n" + (msg != null ? msg : "Không rõ"))
                        .setPositiveButton("OK", null)
                        .show();
            }
        }*/
    }

    // ==================== XỬ LÝ ẢNH TỪ THƯ VIỆN ====================

    /**
     * Kiểm tra khớp chủ (nếu đã có avatar) hoặc check trùng (nếu chưa có).
     * Chạy trên background thread.
     */
    private void readGalleryFace(Uri uri) {
        if (!requireScreenAccess()) return;
        String adminId = dbHelper.getAdminIdByEmail(currentUserEmail);
        setFaceBusy(true);
        faceWorker.execute(() -> {
            Bitmap raw = null, crop = null;
            try {
                if (!hasScreenAccess()) { postFaceUi(() -> {}); return; }
                raw = FacePhotoFiles.decode(this, uri);
                List<Face> faces = Tasks.await(faceDetector.process(InputImage.fromBitmap(raw, 0)));
                if (!hasScreenAccess()) { postFaceUi(() -> {}); return; }
                if (faces.size() != 1) throw new IllegalArgumentException("Hãy chọn ảnh chỉ có một khuôn mặt");
                Rect bounds = new Rect(faces.get(0).getBoundingBox());
                if (!bounds.intersect(0, 0, raw.getWidth(), raw.getHeight())) throw new IllegalArgumentException("Vùng mặt không hợp lệ");
                crop = Bitmap.createBitmap(raw, bounds.left, bounds.top, bounds.width(), bounds.height());
                FaceRepository repo = FaceRepository.getInstance(this);
                synchronized (DatabaseWriteLock.class) {
                    if (!hasScreenAccess()) throw new SecurityException();
                    repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                }
                // MBF/R50 512D: can 5 landmark -> align 112x112 -> embedding
                List<PointF> points = FaceAlignmentHelper.extractLandmarks(faces.get(0));
                if (points == null) throw new IllegalArgumentException("Không phát hiện đủ 5 điểm đặc trưng trên khuôn mặt");
                if (mbfHelper == null) mbfHelper = FaceModelConfig.createActiveExtractor(getApplicationContext());
                Bitmap aligned = FaceAlignmentHelper.align(raw, points);
                float[] vector;
                try { vector = mbfHelper.getFaceEmbedding(aligned); }
                finally { aligned.recycle(); }
                if (!Mbf512SimilarityCalculator.isValidEmbedding(vector)) throw new IllegalStateException("Embedding MBF/R50 không hợp lệ");
                repo.prepareActiveGallery(mbfHelper);
                float[] previous = repo.getActive512Embedding(adminId, "admins");
                if (Mbf512SimilarityCalculator.isValidEmbedding(previous)) {
                    if (!Mbf512SimilarityCalculator.isMatch(previous, vector, FaceModelConfig.getMatchThreshold(this)))
                        throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                } else if (FaceSimilarityCalculator.isValidEmbedding(previous)) {
                    // Admin cu (192D) nang cap len 512D: xac minh cung model 192D truoc.
                    float[] legacy = faceMatchHelper.getFaceEmbedding(crop);
                    if (!FaceSimilarityCalculator.isMatch(previous, legacy))
                        throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                }
                DuplicateCheckResult duplicate = repo.checkDuplicateActive512(vector, "admins", adminId);
                if (duplicate.isDuplicate()) throw new IllegalArgumentException(duplicate.getMessage());
                String staged = FacePhotoFiles.stage(this, "admins", crop);
                if (!hasScreenAccess()) { FacePhotoFiles.deleteTemp(staged); postFaceUi(() -> {}); }
                else runOnUiThread(() -> {
                    if (!requireScreenAccess() || isFinishing()) { FacePhotoFiles.deleteTemp(staged); return; }
                    FacePhotoFiles.deleteTemp(photoPath);
                    photoPath = staged;
                    pendingFaceEmbedding = vector;
                    imageViewAvatar.setImageURI(Uri.fromFile(new File(staged)));
                    setFaceBusy(false);
                });
            } catch (Exception e) { postFaceUi(() -> { setFaceBusy(false); showError(UserErrorMessages.from(e, "Không thể xử lý hoặc lưu thông tin tài khoản. Vui lòng thử lại.")); }); }
            finally {
                if (crop != null && crop != raw) crop.recycle();
                if (raw != null) raw.recycle();
            }
        });
    }

    private void postFaceUi(Runnable action) {
        runOnUiThread(() -> { if (requireScreenAccess() && !isFinishing()) action.run(); });
    }
    private void setFaceBusy(boolean busy) {
        faceBusy = busy;
        buttonSave.setEnabled(!busy);
        buttonCamera.setEnabled(!busy);
        buttonGallery.setEnabled(!busy);
        buttonCancel.setEnabled(!busy);
    }

    private void setViewMode() {
        isEditMode = false;
        buttonEdit.setVisibility(View.VISIBLE);
        layoutActionButtons.setVisibility(View.GONE);
        layoutPasswordSection.setVisibility(View.GONE);
        layoutAvatarButtons.setVisibility(View.GONE);
        editTextEmail.setEnabled(false);
        editTextEmail.setFocusable(false);
        editTextEmail.setClickable(false);
        editTextEmail.setInputType(InputType.TYPE_NULL);
        editTextEmail.setTextColor(getColor(R.color.colorTextSecondary));
        editTextFullName.setEnabled(false);
        editTextDob.setEnabled(false);
        editTextPhone.setEnabled(false);
        spinnerGender.setEnabled(false);
        editTextDescription.setEnabled(false);
        textViewError.setVisibility(View.GONE);
        editTextPassword.setText("");
        editTextConfirmPassword.setText("");
    }

    private void setEditMode() {
        if (!requireScreenAccess()) return;
        isEditMode = true;
        buttonEdit.setVisibility(View.GONE);
        layoutActionButtons.setVisibility(View.VISIBLE);
        layoutPasswordSection.setVisibility(new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()
                ? View.GONE : View.VISIBLE);
        layoutAvatarButtons.setVisibility(View.VISIBLE);
        if ("ADMIN".equals(currentUserRole)) {
            editTextEmail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
            editTextEmail.setEnabled(true);
            editTextEmail.setFocusableInTouchMode(true);
            editTextEmail.setClickable(true);
            editTextEmail.setTextColor(getColor(R.color.colorTextPrimary));
        }
        editTextFullName.setEnabled(true);
        editTextDob.setEnabled(true);
        editTextPhone.setEnabled(true);
        spinnerGender.setEnabled(true);
        editTextDescription.setEnabled(true);
        textViewError.setVisibility(View.GONE);
    }

    // ==================== LƯU THÔNG TIN ====================

    private void showBiometricAuthentication() {
        if (!requireScreenAccess()) return;
        BiometricAuthHelper.showBiometricPrompt(
                this,
                "Xác thực để lưu",
                "Sử dụng vân tay, khuôn mặt hoặc Device PIN",
                currentUserEmail,
                dbHelper,
                new BiometricAuthHelper.AuthCallback() {
                    @Override public void onAuthSuccess()               { attemptSave(); }
                    @Override public void onAuthFailed()                { AppNotice.makeText(ProfileActivity.this, "Đã hủy xác thực", Toast.LENGTH_SHORT).show(); }
                    @Override public void onAuthError(String errorMsg)  { AppNotice.makeText(ProfileActivity.this, errorMsg, Toast.LENGTH_LONG).show(); }
                }
        );
    }

    private void attemptSave() {
        if (!requireScreenAccess()) return;
        textViewError.setVisibility(View.GONE);

        String password        = editTextPassword.getText().toString().trim();
        String confirmPassword = editTextConfirmPassword.getText().toString().trim();
        String fullName        = editTextFullName.getText().toString().trim();
        String newEmail        = editTextEmail.getText().toString().trim();
        String dob             = editTextDob.getText().toString().trim();
        String phone           = editTextPhone.getText().toString().trim();
        String gender          = spinnerGender.getSelectedItem().toString();
        String description     = editTextDescription.getText().toString().trim();

        boolean vName = FormValidator.required(editTextFullName, "Vui lòng nhập họ và tên");
        if (!vName) {
            editTextFullName.requestFocus();
            return;
        }
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(newEmail).matches()) {
            editTextEmail.setError("Email không hợp lệ");
            editTextEmail.requestFocus();
            return;
        }
        if (!"ADMIN".equals(currentUserRole) && !newEmail.equals(currentUserEmail)) return;

        if (isFirstLogin && "ADMIN".equals(currentUserRole) && password.isEmpty()
                && !new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) {
            editTextPassword.setBackgroundResource(R.drawable.edit_text_error);
            editTextPassword.setError("Vui lòng đổi mật khẩu trong lần đăng nhập đầu tiên");
            editTextPassword.requestFocus();
            return;
        }

        if (!phone.isEmpty() && !phone.matches("^0\\d{9}$")) {
            editTextPhone.setBackgroundResource(R.drawable.edit_text_error);
            editTextPhone.setError("Số điện thoại phải gồm 10 chữ số và bắt đầu bằng 0");
            editTextPhone.requestFocus();
            return;
        }

        if (!TextUtils.isEmpty(password) || !TextUtils.isEmpty(confirmPassword)) {
            boolean vPass = FormValidator.required(editTextPassword, "Vui lòng nhập mật khẩu");
            boolean vConfirm = FormValidator.required(editTextConfirmPassword, "Vui lòng xác nhận mật khẩu");
            if (!vPass || !vConfirm) {
                if (!vPass) editTextPassword.requestFocus();
                else editTextConfirmPassword.requestFocus();
                return;
            }
            if (password.length() < 6) {
                editTextPassword.setBackgroundResource(R.drawable.edit_text_error);
                editTextPassword.setError("Mật khẩu phải có ít nhất 6 ký tự");
                editTextPassword.requestFocus();
                return;
            }
            if (!password.equals(confirmPassword)) {
                editTextConfirmPassword.setBackgroundResource(R.drawable.edit_text_error);
                editTextConfirmPassword.setError("Mật khẩu xác nhận không khớp");
                editTextConfirmPassword.requestFocus();
                return;
            }
            if (validationHelper.isSameAsOldPassword(currentUserEmail, password)) {
                editTextPassword.setBackgroundResource(R.drawable.edit_text_error);
                editTextPassword.setError("Mật khẩu mới không được giống với mật khẩu cũ");
                editTextPassword.requestFocus();
                return;
            }
        }

        if (faceBusy) return;
        final String stagedPhoto = photoPath;
        final String oldEmail = currentUserEmail;
        final boolean completingSetup = isFirstLogin;
        final float[] vector = pendingFaceEmbedding == null ? null : pendingFaceEmbedding.clone();
        setFaceBusy(true);
        faceWorker.execute(() -> {
            String preparedPhoto = null;
            boolean setupCompleted = false;
            final String finalPhoto;
            try {
                synchronized (DatabaseWriteLock.class) {
                if (!hasScreenAccess() || !java.util.Objects.equals(oldEmail, currentUserEmail))
                    throw new SecurityException("Không có quyền sửa hồ sơ");
                FaceRepository repo = FaceRepository.getInstance(this);
                repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                if (vector != null) preparedPhoto = FacePhotoFiles.prepareCommit(this, "admins", stagedPhoto);
                finalPhoto = preparedPhoto == null ? stagedPhoto : preparedPhoto;
                DuplicateCheckResult duplicate = repo.updateAdminActive(oldEmail, newEmail,
                        TextUtils.isEmpty(password) ? null : password,
                        fullName, dob, phone, gender, finalPhoto, description, vector);
                if (duplicate.isDuplicate()) throw new IllegalArgumentException(duplicate.getMessage());
                // Advance this screen and its session together, before releasing the write lock.
                // A later UI callback must never sign in over another principal.
                if (!newEmail.equals(oldEmail)) {
                    Bundle renamedIdentity = new Bundle(screenIdentity);
                    renamedIdentity.putString("email", newEmail);
                    AccessPolicy.signIn(newEmail);
                    renamedIdentity.putLong("localSessionRevision", AccessPolicy.sessionRevision());
                    currentUserEmail = newEmail;
                    screenIdentity = renamedIdentity;
                    try { AccessPolicy.saveSession(this); }
                    catch (RuntimeException e) {
                        android.util.Log.w("ProfileActivity", "Unable to persist renamed session");
                    }
                }
                if (completingSetup) {
                    try { setupCompleted = dbHelper.markFirstLoginComplete(newEmail); }
                    catch (RuntimeException e) {
                        android.util.Log.w("ProfileActivity", "Unable to complete first-login marker after profile save");
                    }
                }
                }
            } catch (Exception e) {
                if (preparedPhoto != null) new File(preparedPhoto).delete();
                postFaceUi(() -> { setFaceBusy(false); showError(UserErrorMessages.from(e, "Không thể xử lý hoặc lưu thông tin tài khoản. Vui lòng thử lại.")); });
                return;
            }
            // The committed photo belongs to the database now; ancillary failures must not delete it.
            final boolean completed = setupCompleted;
            try {
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
            } catch (RuntimeException e) {
                android.util.Log.w("ProfileActivity", "Unable to schedule sync after committed profile update");
            }
                FacePhotoFiles.deleteTemp(stagedPhoto);
                postFaceUi(() -> {
                    photoPath = finalPhoto;
                    pendingFaceEmbedding = null;
                    setFaceBusy(false);

            if (completingSetup && completed) {
                AppNotice.makeText(this, "Đã hoàn thành thiết lập tài khoản!", Toast.LENGTH_LONG).show();
                isFirstLogin = false;
            } else if (!completingSetup) {
                AppNotice.makeText(this, "Cập nhật thành công", Toast.LENGTH_SHORT).show();
            }
            loadUserData();
            setViewMode();
            if (completingSetup && !completed)
                showError("Hồ sơ đã được lưu nhưng chưa hoàn tất thiết lập tài khoản. Vui lòng mở lại Hồ sơ và thử lại.");

                });
        });
    }

    private void showError(String message) {
        textViewError.setText(message);
        textViewError.setVisibility(View.VISIBLE);
    }

    // ==================== QUYỀN / IRIS ====================

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (!requireScreenAccess()) return;
        if (requestCode == REQUEST_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openGallery();
            } else {
                AppNotice.makeText(this, "Cần quyền truy cập bộ nhớ", Toast.LENGTH_SHORT).show();
            }
        } else if (requestCode == REQUEST_IRIS_SDK_PERMISSION) {
            // fire-and-forget
        } else if (requestCode == REQUEST_IRIS_PERMISSIONS) {
            boolean allGranted = grantResults.length > 0;
            for (int r : grantResults) if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            if (allGranted && pendingIrisIntent != null) {
                //LicenseCheckHelper.checkLicenseAndStartCapture(this, pendingIrisIntent, REQUEST_CODE_ENROLL_IRIS);
                pendingIrisIntent = null;
            } else {
                AppNotice.makeText(this, "Cần cấp quyền Camera và bộ nhớ để ghi danh mống mắt.", Toast.LENGTH_LONG).show();
            }
        }
    }

    private boolean isIrisHardwareSupported() {
        boolean isEmulator = android.os.Build.FINGERPRINT.startsWith("generic")
                || android.os.Build.MODEL.contains("google_sdk")
                || android.os.Build.MODEL.contains("Emulator")
                || android.os.Build.HARDWARE.contains("goldfish")
                || android.os.Build.HARDWARE.contains("ranchu");
        return !isEmulator;
    }

    private void enrollIrisForCurrentUser() {
        if (!requireScreenAccess()) return;
        new AlertDialog.Builder(this)
                .setTitle("Chưa kết nối SDK mống mắt")
                .setMessage("Chức năng ghi danh mống mắt cần SDK và thiết bị Iris đã được kiểm chứng. Trạng thái ghi danh chỉ được cập nhật sau khi SDK xác nhận thành công.")
                .setPositiveButton("Đã hiểu", null).show();
    }

    private void startIrisEnroll(String safeUserId) {
        /*Intent intent = new Intent(getApplicationContext(), CaptureActivity.class);
        intent.setAction(Constants.ACTION_ENROLL);
        intent.putExtra(Constants.EXTRA_USER_ID, safeUserId);
        checkIrisPermissionsAndStart(intent);*/
    }

    private void checkIrisPermissionsAndStart(Intent intent) {
        boolean hasWrite  = ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean hasCamera = ContextCompat.checkSelfPermission(this,
                Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;

        if (hasWrite && hasCamera) {
            //LicenseCheckHelper.checkLicenseAndStartCapture(this, intent, REQUEST_CODE_ENROLL_IRIS);
            return;
        }
        pendingIrisIntent = intent;
        ActivityCompat.requestPermissions(this,
                new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE, Manifest.permission.CAMERA},
                REQUEST_IRIS_PERMISSIONS);
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        synchronized (DatabaseWriteLock.class) {
            state.putBundle(IDENTITY, screenIdentity == null ? null : new Bundle(screenIdentity));
            state.putString("profile_email", currentUserEmail);
            state.putBoolean("profile_first_login", isFirstLogin);
        }
        state.putString("pending_photo", photoPath);
        state.putFloatArray("pending_face_" + FaceModelConfig.getActiveModel(this), pendingFaceEmbedding);
        super.onSaveInstanceState(state);
    }

}
