package com.iritech.irissample;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import android.graphics.PointF;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.cardview.widget.CardView;
import androidx.lifecycle.ViewModelProvider;
import com.google.mlkit.vision.common.InputImage;
import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceLandmark;
import com.google.android.gms.tasks.Tasks;
import com.google.mlkit.vision.face.FaceDetection;
import com.google.mlkit.vision.face.FaceDetector;
import com.google.mlkit.vision.face.FaceDetectorOptions;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.DuplicateCheckResult;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.database.face.Mbf512SimilarityCalculator;
import com.iritech.irissample.face.FaceAlignmentHelper;
import com.iritech.irissample.face.FaceModelConfig;
import com.iritech.irissample.face.Face512EmbeddingExtractor;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


public class AddStudentActivity extends AppCompatActivity {
    static final String EXTRA_ONLINE_REGISTRATION = "online_registration";
    private static final int REQUEST_IMAGE_PICK = 2001, REQUEST_CODE_FACE_CAPTURE = 2005;
    private static final int REQUEST_ONLINE_IMAGE_PICK = 2006, REQUEST_ONLINE_FACE_CAPTURE = 2007;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private EditText edtStudentId, edtStudentName, edtStudentEmail, edtStudentPhone, edtStudentDob, edtCheckinPassword;
    private String pendingProvisionId, pendingProvisionName, pendingProvisionEmail, pendingProvisionDob;
    private Button btnSaveStudent;
    private CharSequence saveLabel;
    private CardView cardAvatar;
    private ImageView imgAvatar;
    private Spinner spinnerSubject;
    /** Id môn theo vị trí trong spinner; vị trí 0 là dòng "Chọn môn học". */
    private final List<String> subjectChoices = new ArrayList<>();
    private FaceDetector faceDetector;
    private FaceMatchHelper faceMatchHelper;
    private Face512EmbeddingExtractor mbf512Helper;
    private AndroidSyncPrefs syncPrefs;
    private ServerFaceRequest onlineRequest;
    private String subjectId, editStudentId, selectedPhotoPath;
    private float[] pendingFaceEmbedding;
    private float[] pendingMbf512Embedding;
    private boolean isEditMode, newPhoto, busy;
    private volatile boolean destroyed, saved;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        setContentView(R.layout.activity_add_student);
        FeatureUi.backArrow(this);
        edtStudentId = findViewById(R.id.edtStudentId);
        edtStudentName = findViewById(R.id.edtStudentName);
        edtStudentEmail = findViewById(R.id.edtStudentEmail);
        edtStudentPhone = findViewById(R.id.edtStudentPhone);
        edtStudentDob = findViewById(R.id.edtStudentDob);
        edtCheckinPassword = findViewById(R.id.edtCheckinPassword);
        btnSaveStudent = findViewById(R.id.btnSaveStudent);
        cardAvatar = findViewById(R.id.cardAvatar);
        imgAvatar = findViewById(R.id.imgAvatar);
        subjectId = getIntent().getStringExtra("subject_id");
        editStudentId = getIntent().getStringExtra("student_id");
        if (!AccessPolicy.require(this, DatabaseHelper.getInstance(this),
                subjectId == null || subjectId.isEmpty()
                        ? AccessPolicy.Action.STUDENT_GLOBAL_VIEW : AccessPolicy.Action.STUDENT_EDIT,
                subjectId)) return;
        isEditMode = editStudentId != null && !editStudentId.isEmpty();
        if (isEditMode && !AccessPolicy.canEditStudent(DatabaseHelper.getInstance(this),
                subjectId, editStudentId)) {
            finish();
            return;
        }
        syncPrefs = new AndroidSyncPrefs(this);
        onlineRequest = new ViewModelProvider(this).get(ServerFaceRequest.class);
        if (!isOnlineRegistration()) worker.execute(() -> {
            try { initializeLocalPhotoTools(); }
            catch (Exception | LinkageError e) { fail(e); }
        });
        spinnerSubject = findViewById(R.id.spinnerStudentSubject);
        if (needsSubjectChoice()) showSubjectChoices();
        edtCheckinPassword.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) edtCheckinPassword.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        ((android.widget.TextView) findViewById(R.id.lblStudentId)).setText(StudentFormValidation.label(this, R.string.student_id_label, true));
        ((android.widget.TextView) findViewById(R.id.lblStudentName)).setText(StudentFormValidation.label(this, R.string.student_name_label, true));
        ((android.widget.TextView) findViewById(R.id.lblStudentPassword)).setText(StudentFormValidation.label(this, R.string.student_password_label, !isEditMode));
        if (isEditMode) {
            edtCheckinPassword.setHint(R.string.student_password_keep);
            edtStudentId.setEnabled(false);
            btnSaveStudent.setText("Cập nhật thông tin");
            if (state == null) loadStudent();
        }
        android.widget.TextView guide = findViewById(R.id.studentProfileGuide);
        if (isEditMode) {
            ((android.widget.TextView) findViewById(R.id.studentProfileTitle)).setText(R.string.student_profile_edit);
            guide.setText(R.string.student_profile_edit_guide);
        } else {
            guide.setText(getString(R.string.student_profile_guide, getString(R.string.student_choose_existing)));
            if (needsSubjectChoice() || !android.text.TextUtils.isEmpty(subjectId)) {
                btnSaveStudent.setText(R.string.student_save_and_enroll);
            }
            if (isOnlineRegistration()) {
                android.widget.TextView access = findViewById(R.id.studentAccessGuide);
                boolean canProvision = AccessPolicy.can(DatabaseHelper.getInstance(this),
                        AccessPolicy.Action.ADMIN_MANAGE, null);
                access.setText(canProvision ? getString(R.string.student_class_access_admin, ClassAccountsActivity.TITLE)
                        : getString(R.string.student_class_access_teacher));
                access.setVisibility(android.view.View.VISIBLE);
            }
        }
        saveLabel = btnSaveStudent.getText();
        if (state != null) {
            selectedPhotoPath = state.getString("selected_photo");
            pendingFaceEmbedding = state.getFloatArray("pending_embedding");
            pendingMbf512Embedding = state.getFloatArray("pending_512_" + FaceModelConfig.getActiveModel(this));
            newPhoto = state.getBoolean("new_photo");
            showPhoto();
        }
        cardAvatar.setOnClickListener(v -> {
            if (busy) return;
            new AlertDialog.Builder(this).setTitle("Ảnh đại diện")
                    .setItems(new String[]{"Chụp ảnh bằng Camera", "Chọn ảnh từ thiết bị"}, (dialog, which) -> {
                        boolean online = isOnlineRegistration();
                        if (which == 0) {
                            if (!FormValidator.required(edtStudentId, "Nhập mã sinh viên trước khi chụp ảnh")) {
                                edtStudentId.requestFocus();
                                return;
                            }
                            // Giảng viên chỉ được chụp ảnh khi đã biết môn của mình.
                            if (needsSubjectChoice() && !AccessPolicy.can(DatabaseHelper.getInstance(this),
                                    AccessPolicy.Action.STUDENT_EDIT, targetSubjectId())) {
                                requireSubjectChoice();
                                return;
                            }
                            if (!canUseStudentCode(targetSubjectId())) return;
                            Intent intent = new Intent(this, FaceCaptureActivity.class);
                            intent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, edtStudentId.getText().toString().trim());
                            intent.putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_REGISTER);
                            intent.putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_STUDENTS);
                            intent.putExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY, online);
                            intent.putExtra(FaceCaptureActivity.EXTRA_ENABLE_MBF, !online);
                            intent.putExtra("subject_id", targetSubjectId());
                            startActivityForResult(intent, online ? REQUEST_ONLINE_FACE_CAPTURE : REQUEST_CODE_FACE_CAPTURE);
                        } else {
                            Intent intent = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*");
                            intent.addCategory(Intent.CATEGORY_OPENABLE);
                            startActivityForResult(intent, online ? REQUEST_ONLINE_IMAGE_PICK : REQUEST_IMAGE_PICK);
                        }
                    }).show();
        });
        btnSaveStudent.setOnClickListener(v -> saveStudent());
        onlineRequest.state().observe(this, this::showOnlineState);
    }

    private boolean isOnlineRegistration() {
        return !isEditMode && onlineRequest != null && syncPrefs.isServerMode();
    }

    /** Server bắt buộc subject_id, nên đăng ký từ danh sách chung phải chọn môn. */
    private boolean needsSubjectChoice() {
        return isOnlineRegistration() && (subjectId == null || subjectId.isEmpty());
    }

    private String targetSubjectId() {
        if (!needsSubjectChoice()) return subjectId;
        int position = spinnerSubject.getSelectedItemPosition();
        return position > 0 && position < subjectChoices.size() ? subjectChoices.get(position) : null;
    }

    private void showSubjectChoices() {
        DatabaseHelper db = DatabaseHelper.getInstance(this);
        String email = AccessPolicy.email();
        boolean allSubjects = "SUPER_ADMIN".equals(db.getAdminRole(email));
        List<String> names = new ArrayList<>();
        subjectChoices.add(null);
        names.add(getString(R.string.student_subject_prompt));
        try (Cursor cursor = allSubjects ? db.getAllSubjectsWithInstructor()
                : db.getSubjectsByInstructor(db.getAdminIdByEmail(email))) {
            while (cursor.moveToNext()) {
                String id = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_ID));
                subjectChoices.add(id);
                names.add(cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_NAME))
                        + " (" + id + ")");
            }
        }
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this, android.R.layout.simple_spinner_item, names);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerSubject.setAdapter(adapter);
        ((android.widget.TextView) findViewById(R.id.lblStudentSubject))
                .setText(StudentFormValidation.label(this, R.string.student_subject_label, true));
        findViewById(R.id.groupStudentSubject).setVisibility(View.VISIBLE);
    }

    /** Mã đã có chủ thì nói rõ lý do; trước đây bấm Lưu hoặc Chụp ảnh không có phản hồi gì. */
    private boolean canUseStudentCode(String targetSubject) {
        DatabaseHelper db = DatabaseHelper.getInstance(this);
        String id = edtStudentId.getText().toString().trim();
        if (AccessPolicy.canEditStudent(db, targetSubject, id)) return true;
        String message = "Không có quyền sửa sinh viên này";
        try (Cursor student = db.getReadableDatabase().rawQuery(
                "SELECT deleted_at FROM students WHERE student_id=?", new String[]{id})) {
            if (student.moveToFirst()) message = student.isNull(0)
                    ? "Sinh viên đã có trong hệ thống. Hãy dùng \"" + getString(R.string.student_choose_existing) + "\""
                    : "Mã này thuộc hồ sơ đã bị vô hiệu hóa";
        }
        edtStudentId.setError(message);
        edtStudentId.requestFocus();
        return false;
    }

    private void requireSubjectChoice() {
        ServerFaceRequest.showFeedback(btnSaveStudent, getString(subjectChoices.size() > 1
                ? R.string.student_subject_required : R.string.student_subject_empty), false);
    }

    void initializeLocalPhotoTools() {
        if (faceDetector == null) {
            faceDetector = FaceDetection.getClient(new FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
                    .build());
        }
        if (faceMatchHelper == null) {
            faceMatchHelper = FaceMatchHelper.getInstance(getApplicationContext());
        }
        if (mbf512Helper == null) {
            try {
                mbf512Helper = FaceModelConfig.createActiveExtractor(getApplicationContext());
                if (mbf512Helper.getEmbeddingDimension() != 512) {
                    throw new IllegalStateException("Model MBF/R50 phải trả về embedding 512D");
                }
            } catch (Exception e) {
                throw new IllegalStateException("Không thể khởi tạo MBF/R50 512D", e);
            }
        }
    }

    /**
     * Lấy 5 landmark theo đúng thứ tự template ArcFace:
     * mắt trái, mắt phải, chóp mũi, khóe miệng trái, khóe miệng phải.
     */
    @Nullable
    private List<PointF> extractMbfLandmarks(Face face) {
        FaceLandmark leftEye = face.getLandmark(FaceLandmark.LEFT_EYE);
        FaceLandmark rightEye = face.getLandmark(FaceLandmark.RIGHT_EYE);
        FaceLandmark nose = face.getLandmark(FaceLandmark.NOSE_BASE);
        FaceLandmark leftMouth = face.getLandmark(FaceLandmark.MOUTH_LEFT);
        FaceLandmark rightMouth = face.getLandmark(FaceLandmark.MOUTH_RIGHT);
        if (leftEye == null || rightEye == null || nose == null
                || leftMouth == null || rightMouth == null) {
            return null;
        }
        return java.util.Arrays.asList(
                new PointF(leftEye.getPosition().x, leftEye.getPosition().y),
                new PointF(rightEye.getPosition().x, rightEye.getPosition().y),
                new PointF(nose.getPosition().x, nose.getPosition().y),
                new PointF(leftMouth.getPosition().x, leftMouth.getPosition().y),
                new PointF(rightMouth.getPosition().x, rightMouth.getPosition().y)
        );
    }

    private void showOnlineState(ServerFaceRequest.State state) {
        if (destroyed || isFinishing() || state.phase == ServerFaceRequest.Phase.IDLE) return;
        boolean uploading = state.phase == ServerFaceRequest.Phase.UPLOADING;
        setBusy(uploading);
        edtStudentId.setEnabled(!uploading);
        edtStudentName.setEnabled(!uploading);
        edtStudentEmail.setEnabled(!uploading);
        edtStudentPhone.setEnabled(!uploading);
        if (edtStudentDob != null) edtStudentDob.setEnabled(!uploading);
        edtCheckinPassword.setEnabled(!uploading);
        spinnerSubject.setEnabled(!uploading);
        btnSaveStudent.setText(uploading ? "Đang gửi ảnh..." : saveLabel);
        if (uploading) return;
        onlineRequest.clearFeedback();
        if (state.phase == ServerFaceRequest.Phase.SUCCESS) {
            if (pendingProvisionId != null) {
                StudentDobPassword.provisionAndEmail(this, pendingProvisionId, pendingProvisionName,
                        pendingProvisionEmail, pendingProvisionDob);
                pendingProvisionId = null;
                pendingProvisionName = null;
                pendingProvisionEmail = null;
                pendingProvisionDob = null;
            }
            saved = true;
            setResult(RESULT_OK, new Intent().putExtra(EXTRA_ONLINE_REGISTRATION, true));
            finish();
        } else {
            pendingProvisionId = null;
            ServerFaceRequest.showFeedback(btnSaveStudent, state.message, false);
        }
    }

    private void loadStudent() {
        setBusy(true);
        worker.execute(() -> {
            try {
                StudentEntity student = FaceRepository.getInstance(this).students().getById(editStudentId);
                if (student == null) throw new IllegalStateException("Không tìm thấy sinh viên");
                ui(() -> {
                    edtStudentId.setText(student.studentId);
                    edtStudentName.setText(student.fullName);
                    edtStudentEmail.setText(student.email);
                    edtStudentPhone.setText(student.phone);
                    edtCheckinPassword.setText("");
                    edtCheckinPassword.setHint("Để trống nếu giữ mật khẩu điểm danh cũ");
                    selectedPhotoPath = student.photoPath;
                    showPhoto();
                    setBusy(false);
                });
            } catch (Exception e) { fail(e); }
        });
    }

    @Override protected void onResume() {
        super.onResume();
        if (isEditMode) {
            com.iritech.irissample.sync.worker.SyncWorkScheduler.startForegroundAutoSync(this, this::refreshSyncedAvatar);
            refreshSyncedAvatar();
        }
    }

    private void refreshSyncedAvatar() {
        if (destroyed || busy || newPhoto || worker.isShutdown()) return;
        worker.execute(() -> {
            StudentEntity student = FaceRepository.getInstance(this).students().getById(editStudentId);
            if (student == null) return;
            ui(() -> {
                if (!busy && !newPhoto && !java.util.Objects.equals(selectedPhotoPath, student.photoPath)) {
                    selectedPhotoPath = student.photoPath;
                    showPhoto();
                }
            });
        });
    }

    @Override protected void onPause() {
        com.iritech.irissample.sync.worker.SyncWorkScheduler.stopForegroundAutoSync();
        super.onPause();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("selected_photo", selectedPhotoPath);
        state.putFloatArray("pending_embedding", pendingFaceEmbedding);
        state.putFloatArray("pending_512_" + FaceModelConfig.getActiveModel(this), pendingMbf512Embedding);
        state.putBoolean("new_photo", newPhoto);
        super.onSaveInstanceState(state);
    }

    @Override protected void onActivityResult(int request, int result, @Nullable Intent data) {
        super.onActivityResult(request, result, data);
        if (result != RESULT_OK || data == null) return;
        if (request == REQUEST_ONLINE_FACE_CAPTURE) {
            String path = data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
            if (!ServerFaceRequest.isValidPhoto(path == null ? null : new File(path))) {
                FacePhotoFiles.deleteTemp(path);
                ServerFaceRequest.showFeedback(btnSaveStudent, "Không nhận được ảnh hợp lệ. Hãy chụp lại.", false);
                return;
            }
            selectPhoto(path, null);
        } else if (request == REQUEST_CODE_FACE_CAPTURE) {
            String path = data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
            float[] vector = data.getFloatArrayExtra(FaceCaptureActivity.RESULT_FACE_EMBEDDING);
            float[] mbfVector = FaceModelConfig.getActiveModel(this).equals(data.getStringExtra("face_model_512"))
                    ? data.getFloatArrayExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING) : null;
            if (path == null || !new File(path).isFile() || !FaceEmbeddingValidator.isValid(vector)) {
                FacePhotoFiles.deleteTemp(path);
                toast("Không nhận được ảnh và vector hợp lệ. Hãy chụp lại.");
                return;
            }
            if (!Mbf512SimilarityCalculator.isValidEmbedding(mbfVector)) {
                FacePhotoFiles.deleteTemp(path);
                toast("Không nhận được vector MBF/R50 512D. Hãy chụp lại.");
                return;
            }
            selectPhoto(path, vector, mbfVector);
        } else if ((request == REQUEST_IMAGE_PICK || request == REQUEST_ONLINE_IMAGE_PICK) && data.getData() != null) {
            Uri uri = data.getData();
            String id = edtStudentId.getText().toString().trim();
            boolean online = request == REQUEST_ONLINE_IMAGE_PICK;
            setBusy(true);
            worker.execute(() -> {
                Bitmap raw = null, crop = null, aligned = null;
                try {
                    raw = FacePhotoFiles.decode(this, uri);
                    if (online) {
                        stageSelectedPhoto(raw, null);
                        return;
                    }
                    initializeLocalPhotoTools();
                    List<Face> faces = Tasks.await(faceDetector.process(InputImage.fromBitmap(raw, 0)));
                    if (destroyed) return;
                    if (faces.size() != 1) {
                        throw new IllegalArgumentException("Hãy chọn ảnh chỉ có một khuôn mặt");
                    }

                    Face detectedFace = faces.get(0);
                    Rect rect = new Rect(detectedFace.getBoundingBox());
                    if (!rect.intersect(0, 0, raw.getWidth(), raw.getHeight())) {
                        throw new IllegalArgumentException("Vùng khuôn mặt không hợp lệ");
                    }

                    // MobileFaceNet 192D giữ nguyên pipeline cũ.
                    crop = Bitmap.createBitmap(raw, rect.left, rect.top, rect.width(), rect.height());
                    FaceRepository repo = FaceRepository.getInstance(this);
                    repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                    float[] vector = faceMatchHelper.getFaceEmbedding(crop);
                    if (!FaceSimilarityCalculator.isValidEmbedding(vector)) {
                        throw new IllegalArgumentException("Không trích xuất được vector MobileFaceNet 192D");
                    }

                    // Keep extracting 192D only for backward-compatible storage.
                    // Student identity matching and duplicate detection below use MBF/R50 512D only.

                    // MBF/R50 512D phải căn chỉnh từ ảnh gốc theo 5 landmark, không dùng crop 192D.
                    List<PointF> landmarks = extractMbfLandmarks(detectedFace);
                    if (landmarks == null) {
                        throw new IllegalArgumentException(
                                "Không xác định đủ 5 điểm landmark. Hãy chọn ảnh rõ mặt, nhìn thẳng.");
                    }
                    aligned = FaceAlignmentHelper.align(raw, landmarks);
                    float[] mbfVector = mbf512Helper.getFaceEmbedding(aligned);
                    if (!Mbf512SimilarityCalculator.isValidEmbedding(mbfVector)) {
                        throw new IllegalArgumentException("Không trích xuất được vector MBF/R50 512D");
                    }

                    // Chỉ so sánh MBF/R50 với MBF/R50; không so sánh chéo 192D và 512D.
                    repo.prepareActiveGallery(mbf512Helper);
                    float[] previousMbf = repo.getActive512Embedding(id,"students");
                    if (Mbf512SimilarityCalculator.isValidEmbedding(previousMbf)
                            && !Mbf512SimilarityCalculator.isMatch(previousMbf, mbfVector, FaceModelConfig.getMatchThreshold(this))) {
                        throw new IllegalArgumentException("Khuôn mặt MBF/R50 không khớp với sinh viên hiện tại");
                    }
                    DuplicateCheckResult duplicateMbf = repo.checkDuplicateActive512(mbfVector,"students",id);
                    if (duplicateMbf.isDuplicate()) {
                        throw new IllegalArgumentException(duplicateMbf.getMessage());
                    }

                    stageSelectedPhoto(raw, vector, mbfVector);
                } catch (Exception | LinkageError e) {
                    fail(e);
                } finally {
                    if (aligned != null && !aligned.isRecycled()) aligned.recycle();
                    if (crop != null && crop != raw && !crop.isRecycled()) crop.recycle();
                    if (raw != null && !raw.isRecycled()) raw.recycle();
                }
            });
        }
    }

    private void stageSelectedPhoto(Bitmap bitmap, float[] vector) throws java.io.IOException {
        stageSelectedPhoto(bitmap, vector, null);
    }

    private void stageSelectedPhoto(Bitmap bitmap, float[] vector, float[] mbfVector)
            throws java.io.IOException {
        String path = mbfVector != null ? FacePhotoFiles.stageStudentAvatar(this, bitmap)
                : FacePhotoFiles.stage(this, "students", bitmap);
        runOnUiThread(() -> {
            if (destroyed || isFinishing()) {
                FacePhotoFiles.deleteTemp(path);
            } else {
                selectPhoto(path, vector, mbfVector);
            }
        });
    }

    private void selectPhoto(String path, float[] vector) {
        // Ảnh chọn từ thư viện hoặc luồng Server Mode không có MBF/R50 512D.
        // Gọi overload này để xóa MBF/R50 cũ, tránh ghép embedding của ảnh trước với ảnh mới.
        selectPhoto(path, vector, null);
    }

    private void selectPhoto(String path, float[] vector, float[] mbfVector) {
        FacePhotoFiles.deleteTemp(selectedPhotoPath);
        selectedPhotoPath = path;
        pendingFaceEmbedding = vector == null ? null : vector.clone();
        pendingMbf512Embedding = mbfVector == null ? null : mbfVector.clone();
        newPhoto = true;
        showPhoto();
        setBusy(false);
    }

    private void showPhoto() {
        Bitmap bitmap = ImageCache.loadBitmapSafe(selectedPhotoPath, 256, 256);
        if (bitmap != null) imgAvatar.setImageBitmap(bitmap);
        else imgAvatar.setImageResource(R.drawable.avatar_camera_prompt);
    }

    private void saveStudent() {
        if (!AccessPolicy.can(DatabaseHelper.getInstance(this),
                subjectId == null || subjectId.isEmpty()
                        ? AccessPolicy.Action.STUDENT_GLOBAL_VIEW : AccessPolicy.Action.STUDENT_EDIT,
                subjectId)) return;
        if (busy || isFinishing()) return;
        String id = edtStudentId.getText().toString().trim();
        String email = edtStudentEmail.getText().toString().trim(), phone = edtStudentPhone.getText().toString().trim();
        String password = edtCheckinPassword.getText().toString().trim();
        boolean vId = FormValidator.required(edtStudentId, "Vui lòng nhập mã sinh viên");
        boolean vName = FormValidator.required(edtStudentName, getString(R.string.student_name_letter_required));
        boolean vPass = isEditMode || FormValidator.required(edtCheckinPassword, "Vui lòng nhập mật khẩu điểm danh");

        if (!vId || !vName || !vPass) {
            if (!vId) {
                edtStudentId.requestFocus();
            } else if (!vName) {
                edtStudentName.requestFocus();
            } else {
                edtCheckinPassword.requestFocus();
            }
            return;
        }

        String targetSubject = targetSubjectId();
        if (needsSubjectChoice() && targetSubject == null) {
            requireSubjectChoice();
            return;
        }
        if (!canUseStudentCode(targetSubject)) return;
        if (!StudentFormValidation.check(edtStudentId, edtStudentName, edtStudentEmail,
                edtStudentPhone, edtCheckinPassword, isEditMode)) return;
        String name = edtStudentName.getText().toString();

        if (!email.isEmpty() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$")) {
            edtStudentEmail.setBackgroundResource(R.drawable.edit_text_error);
            edtStudentEmail.setError("Email không hợp lệ");
            edtStudentEmail.requestFocus();
            return;
        }
        if (!phone.isEmpty() && !phone.matches("^0\\d{9}$")) {
            edtStudentPhone.setBackgroundResource(R.drawable.edit_text_error);
            edtStudentPhone.setError("Số điện thoại không hợp lệ (phải gồm 10 chữ số và bắt đầu bằng 0)");
            edtStudentPhone.requestFocus();
            return;
        }
        String dob = edtStudentDob == null ? "" : edtStudentDob.getText().toString().trim();
        if (!dob.isEmpty() && !StudentDobPassword.isValidDob(dob)) {
            edtStudentDob.setBackgroundResource(R.drawable.edit_text_error);
            edtStudentDob.setError("Ngày sinh không hợp lệ (định dạng dd/MM/yyyy)");
            edtStudentDob.requestFocus();
            return;
        }
        String staged = selectedPhotoPath;
        if (isOnlineRegistration()) {
            if (!isEditMode && !email.isEmpty() && StudentDobPassword.isValidDob(dob)) {
                pendingProvisionId = id;
                pendingProvisionName = name;
                pendingProvisionEmail = email;
                pendingProvisionDob = dob;
            } else {
                pendingProvisionId = null;
            }
            onlineRequest.register(id, name, email, phone, targetSubject, password,
                    newPhoto && staged != null ? new File(staged) : null);
            return;
        }
        float[] vector = pendingFaceEmbedding == null ? null : pendingFaceEmbedding.clone();
        boolean photoChanged = newPhoto;
        setBusy(true);
        worker.execute(() -> {
            String committedPhoto = null;
            try {
                if (!AccessPolicy.canEditStudent(DatabaseHelper.getInstance(this), subjectId, id))
                    throw new SecurityException("Không có quyền sửa sinh viên");
                FaceRepository repo = FaceRepository.getInstance(this);
                boolean reenroll = !isEditMode && repo.students().getById(id) != null;
                if (reenroll) {
                    if (subjectId == null || subjectId.trim().isEmpty())
                        throw new IllegalArgumentException("Mã sinh viên đã tồn tại trong hệ thống");
                    // Removing from a subject keeps the profile. Reuse it without
                    // changing its credentials, avatar or other enrollments.
                    repo.students().enrollExisting(id, subjectId);
                } else {
                    if (onlineRequest != null && faceMatchHelper == null) initializeLocalPhotoTools();
                    repo.syncLegacyDataIfRequired(this, faceMatchHelper);
                    if (photoChanged) {
                        if (!FaceEmbeddingValidator.isValid(vector)) throw new IllegalArgumentException("Vector ảnh không hợp lệ");
                        if (!Mbf512SimilarityCalculator.isValidEmbedding(pendingMbf512Embedding)) {
                            throw new IllegalArgumentException("Vector MBF/R50 512D không hợp lệ. Hãy chụp hoặc chọn lại ảnh.");
                        }
                        committedPhoto = FacePhotoFiles.prepareCommit(this, "students", staged);
                    }
                    float[] mbfVector = pendingMbf512Embedding == null ? null : pendingMbf512Embedding.clone();
                    boolean useR50 = FaceModelConfig.isR50Active(this);
                    StudentEntity student = new StudentEntity(id, name, email, phone,
                            photoChanged ? committedPhoto : staged, password, vector, useR50 ? null : mbfVector);
                    DuplicateCheckResult duplicate = repo.saveStudentWithPassword(student, subjectId, isEditMode, photoChanged, useR50 ? mbfVector : null);
                    if (duplicate.isDuplicate()) throw new IllegalArgumentException(duplicate.getMessage());
                }
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                saved = true;
                FacePhotoFiles.deleteTemp(staged);
                ui(() -> {
                    toast(reenroll ? "Đã ghi danh sinh viên vào môn học; giữ nguyên hồ sơ cũ"
                            : isEditMode ? "Cập nhật thành công" : "Thêm sinh viên thành công");
                    setResult(RESULT_OK);
                    finish();
                });
            } catch (Exception | LinkageError e) {
                if (committedPhoto != null) new File(committedPhoto).delete();
                fail(e);
            }
        });
    }

    private void setBusy(boolean value) {
        busy = value;
        btnSaveStudent.setEnabled(!value);
        cardAvatar.setEnabled(!value);
    }
    private void toast(String message) { AppNotice.makeText(this, message, Toast.LENGTH_LONG).show(); }
    private void ui(Runnable action) { runOnUiThread(() -> { if (!destroyed && !isFinishing()) action.run(); }); }
    private void fail(Throwable e) {
        Log.e("AddStudentActivity", "Student operation failed", e);
        ui(() -> { setBusy(false); toast(UserErrorMessages.from(e, "Không thể lưu dữ liệu. Hãy thử lại.")); });
    }
    @Override protected void onDestroy() {
        destroyed = true;
        boolean changing = isChangingConfigurations();
        boolean uploadingPhoto = onlineRequest != null && onlineRequest.ownsPhoto(selectedPhotoPath);
        worker.execute(() -> {
            if (mbf512Helper != null) {
                try {
                    mbf512Helper.close();
                } catch (Exception e) {
                    Log.w("AddStudentActivity", "Không thể đóng MBF/R50 helper", e);
                }
            }
            if (faceMatchHelper != null) faceMatchHelper.close();
            if (faceDetector != null) faceDetector.close();
            if (!saved && !changing && !uploadingPhoto) FacePhotoFiles.deleteTemp(selectedPhotoPath);
        });
        // Cleanup runs after all in-flight image work; closing never races inference.
        worker.shutdown();
        super.onDestroy();
    }
}
