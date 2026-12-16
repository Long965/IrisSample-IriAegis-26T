package com.iritech.irissample;

import android.Manifest;
import com.google.android.gms.tasks.Tasks;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.List;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Bundle;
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

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Locale;
import com.iritech.irissample.database.face.DuplicateCheckResult;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.Mbf512EmbeddingHelper;
import android.graphics.PointF;

public class AdminDetailActivity extends AppCompatActivity {
    static final String IDENTITY = "admin_detail_identity";
    private Bundle screenIdentity;
    private final ExecutorService faceWorker = Executors.newSingleThreadExecutor();
    private volatile boolean faceDestroyed;
    private float[] pendingFaceEmbedding;
    private boolean faceBusy;


    private DatabaseHelper  dbHelper;
    private FaceDetector    faceDetector;
    private FaceMatchHelper faceMatchHelper;
    private Mbf512EmbeddingHelper  mbfHelper;

    private String currentSuperAdminEmail;
    private String targetAdminEmail;
    private boolean isEditMode = false;

    private ImageView    imageViewAvatar;
    private EditText     editTextEmail, editTextPassword, editTextConfirmPassword;
    private EditText     editTextFullName, editTextDob, editTextPhone, editTextDescription;
    private CheckBox     checkBoxShowPassword;
    private Spinner      spinnerGender;
    private TextView     textViewRole, textViewEmployeeCode, textViewError;
    private Button       buttonSave, buttonCancel, buttonEdit, buttonDelete;
    private Button       buttonCamera, buttonGallery;
    private LinearLayout layoutPasswordSection, layoutActionButtons;
    private LinearLayout layoutViewButtons, layoutAvatarButtons;

    private String photoPath;

    private static final int REQUEST_STORAGE_PERMISSION = 101;
    private static final int REQUEST_GALLERY_PICK       = 103;
    private static final int REQUEST_CODE_FACE_CAPTURE  = 200;

    private String oldFullName, oldDob, oldPhone, oldGender, oldDescription;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_admin_detail);
        FeatureUi.backArrowAbove(this);

        dbHelper = DatabaseHelper.getInstance(this);

        currentSuperAdminEmail = getIntent().getStringExtra("SUPER_ADMIN_EMAIL");
        targetAdminEmail = savedInstanceState == null
                ? getIntent().getStringExtra("TARGET_ADMIN_EMAIL")
                : savedInstanceState.getString("admin_detail_target");
        screenIdentity = savedInstanceState != null ? savedInstanceState.getBundle(IDENTITY)
                : getIntent().getBundleExtra(IDENTITY);
        if (screenIdentity == null && savedInstanceState == null) {
            screenIdentity = ExistingStudentEnrollmentRepository.identity(this);
        }
        if (!hasScreenAccess()) {
            finish();
            return;
        }

        if (TextUtils.isEmpty(currentSuperAdminEmail) || TextUtils.isEmpty(targetAdminEmail)) {
            Toast.makeText(this, "Lỗi: Không tìm thấy thông tin", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        if (!"ADMIN".equals(dbHelper.getAdminRole(targetAdminEmail))) {
            finish();
            return;
        }

        FaceDetectorOptions opts = new FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.15f)
                .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                .build();
        faceDetector    = FaceDetection.getClient(opts);
        faceWorker.execute(() -> faceMatchHelper = FaceMatchHelper.getInstance(getApplicationContext()));

        initializeViews();
        setupGenderSpinner();
        setupDatePicker();
        loadAdminData();
        setViewMode();
        setupListeners();
        if (getResources().getBoolean(R.bool.show_session_tools)) {
            if (new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) {
                android.widget.Button report = FeatureUi.button(layoutViewButtons,
                        getString(R.string.teacher_report_title));
                LinearLayout.LayoutParams reportParams = (LinearLayout.LayoutParams) report.getLayoutParams();
                reportParams.topMargin = Math.round(12 * getResources().getDisplayMetrics().density);
                reportParams.bottomMargin = 0;
                report.setLayoutParams(reportParams);
                report.setOnClickListener(view -> {
                    if (!requireScreenAccess()) return;
                    String teacher = dbHelper.getAdminIdByEmail(targetAdminEmail);
                    if (teacher != null) startActivity(AttendanceSessionActivity.teacherReportIntent(this, teacher));
                });
            }
        }
        if (savedInstanceState != null && savedInstanceState.getFloatArray("pending_face") != null) {
            photoPath = savedInstanceState.getString("pending_photo");
            pendingFaceEmbedding = savedInstanceState.getFloatArray("pending_face");
            if (photoPath != null) imageViewAvatar.setImageURI(Uri.fromFile(new File(photoPath)));
        }
    }

    private boolean hasScreenAccess() {
        return !faceDestroyed && screenIdentity != null
                && java.util.Objects.equals(AccessPolicy.email(), currentSuperAdminEmail)
                && new ExistingStudentEnrollmentRepository(this, null, screenIdentity).sameIdentity()
                && AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null);
    }

    private boolean requireScreenAccess() {
        if (hasScreenAccess()) return true;
        denyScreen();
        return false;
    }

    private void denyScreen() {
        faceDestroyed = true;
        pendingFaceEmbedding = null;
        FacePhotoFiles.deleteTemp(photoPath);
        for (EditText field : new EditText[]{editTextEmail, editTextFullName, editTextDob,
                editTextPhone, editTextDescription, editTextPassword, editTextConfirmPassword}) {
            if (field != null) field.setText("");
        }
        if (imageViewAvatar != null) imageViewAvatar.setImageDrawable(null);
        finish();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!isFinishing() && (!requireScreenAccess()
                || !"ADMIN".equals(dbHelper.getAdminRole(targetAdminEmail)))) {
            denyScreen();
        }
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
        buttonSave              = findViewById(R.id.buttonSave);
        buttonCancel            = findViewById(R.id.buttonCancel);
        buttonEdit              = findViewById(R.id.buttonEdit);
        buttonDelete            = findViewById(R.id.buttonDelete);
        layoutPasswordSection   = findViewById(R.id.layoutPasswordSection);
        layoutActionButtons     = findViewById(R.id.layoutActionButtons);
        layoutViewButtons       = findViewById(R.id.layoutViewButtons);
        layoutAvatarButtons     = findViewById(R.id.layoutAvatarButtons);
        buttonCamera            = findViewById(R.id.buttonCamera);
        buttonGallery           = findViewById(R.id.buttonGallery);
    }

    private void setupGenderSpinner() {
        ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(this,
                R.array.gender_array, R.layout.item_instructor_selected);
        adapter.setDropDownViewResource(R.layout.item_instructor_dropdown);
        spinnerGender.setAdapter(adapter);
    }

    private void setupDatePicker() {
        final Calendar calendar = Calendar.getInstance();
        final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());

        editTextDob.setFocusable(false);
        editTextDob.setClickable(true);

        editTextDob.setOnClickListener(v -> {
            if (!isEditMode) return;
            int defaultYear = 1995;
            int defaultMonth = 0;
            int defaultDay = 1;

            String currentDob = editTextDob.getText().toString();
            if (!currentDob.isEmpty()) {
                try {
                    calendar.setTime(dateFormat.parse(currentDob));
                    defaultYear = calendar.get(Calendar.YEAR);
                    defaultMonth = calendar.get(Calendar.MONTH);
                    defaultDay = calendar.get(Calendar.DAY_OF_MONTH);
                } catch (Exception e) {
                    // Keep default
                }
            }

            DatePickerDialog datePickerDialog = new DatePickerDialog(
                    AdminDetailActivity.this,
                    android.R.style.Theme_Holo_Light_Dialog_NoActionBar,
                    (view, selectedYear, selectedMonth, selectedDay) -> {
                        calendar.set(selectedYear, selectedMonth, selectedDay);
                        editTextDob.setText(dateFormat.format(calendar.getTime()));
                    },
                    defaultYear, defaultMonth, defaultDay
            );

            datePickerDialog.getDatePicker().setCalendarViewShown(false);
            datePickerDialog.getDatePicker().setSpinnersShown(true);

            Calendar minDate = Calendar.getInstance();
            minDate.set(1980, 0, 1);
            datePickerDialog.getDatePicker().setMinDate(minDate.getTimeInMillis());

            Calendar maxDate = Calendar.getInstance();
            datePickerDialog.getDatePicker().setMaxDate(maxDate.getTimeInMillis());

            datePickerDialog.show();
        });
    }

    private void loadAdminData() {
        if (!requireScreenAccess()) return;
        FacePhotoFiles.deleteTemp(photoPath);
        pendingFaceEmbedding = null;
        Cursor cursor = dbHelper.getAdminByEmail(targetAdminEmail);
        if (cursor != null && cursor.moveToFirst()) {
            editTextEmail.setText(cursor.getString(cursor.getColumnIndexOrThrow("email")));
            editTextFullName.setText(cursor.getString(cursor.getColumnIndexOrThrow("full_name")));
            editTextDob.setText(cursor.getString(cursor.getColumnIndexOrThrow("date_of_birth")));
            editTextPhone.setText(cursor.getString(cursor.getColumnIndexOrThrow("phone")));

            String gender = cursor.getString(cursor.getColumnIndexOrThrow("gender"));
            setSpinnerValue(spinnerGender, gender);

            editTextDescription.setText(cursor.getString(cursor.getColumnIndexOrThrow("description")));

            oldFullName    = cursor.getString(cursor.getColumnIndexOrThrow("full_name"));
            oldDob         = cursor.getString(cursor.getColumnIndexOrThrow("date_of_birth"));
            oldPhone       = cursor.getString(cursor.getColumnIndexOrThrow("phone"));
            oldGender      = gender;
            oldDescription = cursor.getString(cursor.getColumnIndexOrThrow("description"));

            String role = cursor.getString(cursor.getColumnIndexOrThrow("role"));
            textViewRole.setText("Vai trò: " + ("SUPER_ADMIN".equals(role) ? "Super Admin" : "Giảng viên"));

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

            photoPath = cursor.getString(cursor.getColumnIndexOrThrow("photo_path"));
            loadAvatarImage(oldFullName);

            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
    }

    private void loadAvatarImage(String fullName) {
        if (!TextUtils.isEmpty(photoPath) && new File(photoPath).exists()) {
            Bitmap bmp = ImageCache.loadBitmapSafe(photoPath, 176, 176);
            if (bmp != null) { imageViewAvatar.setImageBitmap(bmp); return; }
        }
        imageViewAvatar.setImageBitmap(InitialsAvatarHelper.generateAvatar(fullName, 176));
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

    private void setupListeners() {
        buttonEdit.setOnClickListener(v -> setEditMode());

        buttonCancel.setOnClickListener(v -> {
            loadAdminData();
            setViewMode();
        });

        buttonDelete.setOnClickListener(v -> showBiometricAuthForDelete());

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

        buttonSave.setOnClickListener(v -> showBiometricAuthentication());
        buttonCamera.setOnClickListener(v -> openFaceCapture());
        buttonGallery.setOnClickListener(v -> openGallery());
    }

    private void openFaceCapture() {
        if (!requireScreenAccess()) return;
        String adminId = dbHelper.getAdminIdByEmail(targetAdminEmail);
        Intent intent  = new Intent(this, FaceCaptureActivity.class);
        intent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,     adminId);
        intent.putExtra(FaceCaptureActivity.EXTRA_EXISTING_PHOTO, photoPath);
        intent.putExtra(FaceCaptureActivity.EXTRA_MODE,   FaceCaptureActivity.MODE_REGISTER);
        intent.putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_ADMINS);
        startActivityForResult(intent, REQUEST_CODE_FACE_CAPTURE);
    }

    private boolean checkStoragePermission() { return true; }


    private void openGallery() {
        if (!requireScreenAccess()) return;
        Intent pick = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        startActivityForResult(pick, REQUEST_GALLERY_PICK);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (!requireScreenAccess()) return;

        if (requestCode == REQUEST_CODE_FACE_CAPTURE) {
            if (resultCode == RESULT_OK && data != null) {
                String capturedPath = data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
                float[] capturedMbf = data.getFloatArrayExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING);
                if (capturedPath != null && Mbf512SimilarityCalculator.isValidEmbedding(capturedMbf)) {
                    FacePhotoFiles.deleteTemp(photoPath);
                    photoPath = capturedPath;
                    pendingFaceEmbedding = capturedMbf; // Admin luu MBF 512D
                    imageViewAvatar.setImageURI(Uri.fromFile(new File(photoPath)));
                } else {
                    Toast.makeText(this, "Không nhận được ảnh hợp lệ.", Toast.LENGTH_SHORT).show();
                }
            }
            return;
        }

        if (requestCode == REQUEST_GALLERY_PICK && resultCode == RESULT_OK && data != null) {
            if (data.getData() != null && !faceBusy) readGalleryFace(data.getData());
        }
    }

    private void readGalleryFace(Uri uri) {
        if (!requireScreenAccess()) return;
        String adminId = dbHelper.getAdminIdByEmail(targetAdminEmail);
        setFaceBusy(true);
        faceWorker.execute(() -> {
            Bitmap raw = null, crop = null;
            try {
                if (!hasScreenAccess()) throw new SecurityException();
                raw = FacePhotoFiles.decode(this, uri);
                List<Face> faces = Tasks.await(faceDetector.process(InputImage.fromBitmap(raw, 0)));
                if (!hasScreenAccess()) { postFaceUi(() -> {}); return; }
                if (faces.size() != 1) throw new IllegalArgumentException("Hãy chọn ảnh chỉ có một khuôn mặt");
                Rect bounds = new Rect(faces.get(0).getBoundingBox());
                if (!bounds.intersect(0, 0, raw.getWidth(), raw.getHeight())) throw new IllegalArgumentException("Vùng mặt không hợp lệ");
                crop = Bitmap.createBitmap(raw, bounds.left, bounds.top, bounds.width(), bounds.height());
                float[] vector;
                String staged;
                synchronized (DatabaseWriteLock.class) {
                    if (!hasScreenAccess()) throw new SecurityException();
                    FaceRepository repo = FaceRepository.getInstance(this);
                    repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                    // MBF 512D: can 5 landmark -> align 112x112 -> embedding
                    List<PointF> points = FaceAlignmentHelper.extractLandmarks(faces.get(0));
                    if (points == null) throw new IllegalArgumentException("Không phát hiện đủ 5 điểm đặc trưng trên khuôn mặt");
                    if (mbfHelper == null) mbfHelper = new Mbf512EmbeddingHelper(getApplicationContext());
                    Bitmap aligned = FaceAlignmentHelper.align(raw, points);
                    try { vector = mbfHelper.getFaceEmbedding(aligned); }
                    finally { aligned.recycle(); }
                    if (!Mbf512SimilarityCalculator.isValidEmbedding(vector)) throw new IllegalStateException("Embedding MBF không hợp lệ");
                    float[] previous = repo.getEmbedding(adminId, "admins");
                    if (previous != null && !(Mbf512SimilarityCalculator.isValidEmbedding(previous)
                            ? Mbf512SimilarityCalculator.isMatch(previous, vector)
                            : FaceSimilarityCalculator.isMatch(previous, faceMatchHelper.getFaceEmbedding(crop)))) {
                        throw new IllegalArgumentException("Khuôn mặt không khớp với tài khoản hiện tại");
                    }
                    DuplicateCheckResult duplicate = repo.checkDuplicateFace(vector, "admins", adminId);
                    if (duplicate.isDuplicate()) throw new IllegalArgumentException("Khuôn mặt đã tồn tại: " + duplicate.getMatchedEntityId());
                    if (!hasScreenAccess()) throw new SecurityException();
                    staged = FacePhotoFiles.stage(this, "admins", crop);
                }
                if (faceDestroyed) FacePhotoFiles.deleteTemp(staged);
                else runOnUiThread(() -> {
                    if (faceDestroyed || isFinishing() || !requireScreenAccess()) {
                        FacePhotoFiles.deleteTemp(staged); return;
                    }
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
        runOnUiThread(() -> {
            if (!faceDestroyed && !isFinishing() && requireScreenAccess()) action.run();
        });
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
        layoutViewButtons.setVisibility(View.VISIBLE);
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
        layoutViewButtons.setVisibility(View.GONE);
        layoutActionButtons.setVisibility(View.VISIBLE);
        layoutPasswordSection.setVisibility(View.VISIBLE);
        layoutAvatarButtons.setVisibility(View.VISIBLE);
        editTextEmail.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        editTextEmail.setEnabled(true);
        editTextEmail.setFocusableInTouchMode(true);
        editTextEmail.setClickable(true);
        editTextEmail.setTextColor(getColor(R.color.colorTextPrimary));
        editTextFullName.setEnabled(true);
        editTextDob.setEnabled(true);
        editTextPhone.setEnabled(true);
        spinnerGender.setEnabled(true);
        editTextDescription.setEnabled(true);
        textViewError.setVisibility(View.GONE);
    }

    private void showBiometricAuthForDelete() {
        if (!requireScreenAccess()) return;
        BiometricAuthHelper.showBiometricPrompt(
                this, "Xác thực Super Admin", "Xác thực để xóa Admin này",
                currentSuperAdminEmail, dbHelper,
                new BiometricAuthHelper.AuthCallback() {
                    @Override public void onAuthSuccess()              { performDelete(); }
                    @Override public void onAuthFailed()               { Toast.makeText(AdminDetailActivity.this, "Đã hủy xóa", Toast.LENGTH_SHORT).show(); }
                    @Override public void onAuthError(String errorMsg) { Toast.makeText(AdminDetailActivity.this, errorMsg, Toast.LENGTH_LONG).show(); }
                }
        );
    }

    private void performDelete() {
        if (!requireScreenAccess()) return;
        synchronized (DatabaseWriteLock.class) {
        if (!requireScreenAccess()) return;
        if (!"ADMIN".equals(dbHelper.getAdminRole(targetAdminEmail))) return;
        String adminFullName = editTextFullName.getText().toString().trim();
        Cursor cursor = dbHelper.getAdminByEmail(targetAdminEmail);
        if (cursor != null && cursor.moveToFirst()) {
            String adminId = cursor.getString(cursor.getColumnIndexOrThrow("admin_id"));
            cursor.close();
            boolean success = dbHelper.deleteAdmin(adminId);
            if (success) {
                deleteAdminPhotoFiles(adminId);
                try {
                    com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                } catch (RuntimeException schedulingFailure) {
                    android.util.Log.w("AdminDetailActivity", "Account deleted; sync scheduling unavailable");
                }
                Toast.makeText(this, "Đã xóa Admin", Toast.LENGTH_SHORT).show();
                try {
                    EmailService.sendAccountNotification(this, "account_deleted",
                            targetAdminEmail, adminFullName, "");
                } catch (RuntimeException notificationFailure) {
                    android.util.Log.w("AdminDetailActivity", "Account deleted; notification unavailable");
                }
                finish();
            } else {
                Toast.makeText(this, "Lỗi khi xóa Admin", Toast.LENGTH_SHORT).show();
            }
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
        }
    }

    private void deleteAdminPhotoFiles(String adminId) {
        File dir = new File(getExternalFilesDir(null), FaceCaptureActivity.FOLDER_ADMINS);
        if (!dir.exists()) return;
        for (String prefix : new String[]{"face_", "avatar_"}) {
            File f = new File(dir, prefix + adminId + ".jpg");
            if (f.exists()) f.delete();
        }
    }

    private void showBiometricAuthentication() {
        if (!requireScreenAccess()) return;
        BiometricAuthHelper.showBiometricPrompt(
                this, "Xác thực Super Admin", "Xác thực để lưu thay đổi",
                currentSuperAdminEmail, dbHelper,
                new BiometricAuthHelper.AuthCallback() {
                    @Override public void onAuthSuccess()              { attemptSave(); }
                    @Override public void onAuthFailed()               { Toast.makeText(AdminDetailActivity.this, "Đã hủy xác thực", Toast.LENGTH_SHORT).show(); }
                    @Override public void onAuthError(String errorMsg) { Toast.makeText(AdminDetailActivity.this, errorMsg, Toast.LENGTH_LONG).show(); }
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

        if (!phone.isEmpty() && !phone.matches("^0\\d{9}$")) {
            editTextPhone.setBackgroundResource(R.drawable.edit_text_error);
            editTextPhone.setError("Số điện thoại phải có 10 chữ số và bắt đầu bằng 0");
            editTextPhone.requestFocus();
            return;
        }
        String gender          = spinnerGender.getSelectedItem().toString();
        String description     = editTextDescription.getText().toString().trim();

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
        }

        if (faceBusy) return;
        final String stagedPhoto = photoPath;
        final float[] vector = pendingFaceEmbedding == null ? null : pendingFaceEmbedding.clone();

        setFaceBusy(true);
        faceWorker.execute(() -> {
            String preparedPhoto = null;
            final String finalPhoto;
            try {
                synchronized (DatabaseWriteLock.class) {
                if (!hasScreenAccess()
                        || !"ADMIN".equals(dbHelper.getAdminRole(targetAdminEmail)))
                    throw new SecurityException("Không có quyền sửa giáo viên");
                FaceRepository repo = FaceRepository.getInstance(this);
                repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                if (vector != null) preparedPhoto = FacePhotoFiles.prepareCommit(this, "admins", stagedPhoto);
                finalPhoto = preparedPhoto == null ? stagedPhoto : preparedPhoto;
                if (!hasScreenAccess()) throw new SecurityException();
                DuplicateCheckResult duplicate = repo.updateAdmin(targetAdminEmail, newEmail,
                        TextUtils.isEmpty(password) ? null : password,
                        fullName, dob, phone, gender, finalPhoto, description, vector);
                if (duplicate.isDuplicate()) throw new IllegalArgumentException("Khuôn mặt đã tồn tại: " + duplicate.getMatchedEntityId());
                }
            } catch (Exception e) {
                if (preparedPhoto != null) new File(preparedPhoto).delete();
                postFaceUi(() -> { setFaceBusy(false); showError(UserErrorMessages.from(e, "Không thể xử lý hoặc lưu thông tin tài khoản. Vui lòng thử lại.")); });
                return;
            }
            // The committed photo belongs to the database now; ancillary failures must not delete it.
            try {
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
            } catch (RuntimeException e) {
                android.util.Log.w("AdminDetailActivity", "Unable to schedule sync after committed admin update");
            }
                FacePhotoFiles.deleteTemp(stagedPhoto);
                postFaceUi(() -> {
                    photoPath = finalPhoto;
                    pendingFaceEmbedding = null;
                    setFaceBusy(false);

            Toast.makeText(this, "Cập nhật thành công", Toast.LENGTH_SHORT).show();

            StringBuilder changes = new StringBuilder();
            if (!TextUtils.isEmpty(password))          changes.append("- Mật khẩu đã được thay đổi\n");
            if (!fullName.equals(oldFullName))         changes.append("- Họ tên: ").append(oldFullName).append(" → ").append(fullName).append("\n");
            if (!TextUtils.isEmpty(dob) && !dob.equals(oldDob))         changes.append("- Ngày sinh đã cập nhật\n");
            if (!TextUtils.isEmpty(phone) && !phone.equals(oldPhone))   changes.append("- SĐT: ").append(oldPhone).append(" → ").append(phone).append("\n");
            if (!gender.equals(oldGender))             changes.append("- Giới tính đã cập nhật\n");
            if (!description.equals(oldDescription))   changes.append("- Mô tả đã cập nhật\n");

            if (!newEmail.equals(targetAdminEmail)) changes.append("- Email: ").append(targetAdminEmail).append(" → ").append(newEmail).append("\n");
            if (changes.length() > 0) {
                try {
                    EmailService.sendAccountNotification(this, "account_updated",
                            newEmail, fullName, changes.toString());
                } catch (RuntimeException e) {
                    android.util.Log.w("AdminDetailActivity", "Unable to start notification after committed admin update");
                }
            }

            targetAdminEmail = newEmail;
            loadAdminData();
            setViewMode();

                });
        });
    }

    private void showError(String message) {
        textViewError.setText(message);
        textViewError.setVisibility(View.VISIBLE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openGallery();
            } else {
                Toast.makeText(this, "Cần quyền truy cập bộ nhớ", Toast.LENGTH_SHORT).show();
            }
        }
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBundle(IDENTITY, screenIdentity);
        state.putString("admin_detail_target", targetAdminEmail);
        state.putString("pending_photo", photoPath);
        state.putFloatArray("pending_face", pendingFaceEmbedding);
        super.onSaveInstanceState(state);
    }

}
