package com.iritech.irissample;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.Manifest;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Environment;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.content.Intent;
import android.widget.Toast;

import com.iritech.irissample.R;
import com.iritech.irissample.auth.AuthRepository;
import com.iritech.irissample.auth.LoginResponse;
import com.iritech.irissample.auth.MeResponse;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.manager.SyncManager;
//import com.iritech.iris.CaptureActivity;
//import com.iritech.iris.Constants;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class LoginActivity extends AppCompatActivity {

    private EditText  editTextEmail;
    private EditText  editTextPassword;
    private com.google.android.material.textfield.TextInputLayout tilEmail;
    private com.google.android.material.textfield.TextInputLayout tilPassword;
    private Button    buttonLogin;
    private Button    buttonServerSettings;
    private Button    buttonLoginWithIris;
    private Button    buttonRegister;
    private TextView  textViewError;
    private TextView  textViewForgotPassword;
    private View      loginSyncProgress;
    private TextView  textLoginSyncProgress;

    private DatabaseHelper dbHelper;
    private volatile int serverLoginAttempt;
    private AuthRepository pendingServerRepository;
    private static final int REQUEST_SERVER_FACE = 301;
    private interface ServerFaceResult { void accept(byte[] image, String capturedId); }
    private ServerFaceResult pendingServerFace;

    // ── Request codes ────────────────────────────────────────────────────────
    private static final int REQUEST_CODE_IDENTIFY_LOGIN   = 3001;
    private static final int REQUEST_CODE_STORAGE_PERMISSION = 100;
    private static final int REQUEST_IRIS_PERMISSIONS      = 102;
    private static final int REQUEST_IRIS_SDK_PERMISSION   = 103;
    private static final int REQUEST_ALL_PERMISSIONS       = 104;

    /**
     * Request code dùng khi mở FaceCaptureActivity để xác thực khuôn mặt
     * sau khi đăng nhập bằng email + password thành công.
     */
    private static final int REQUEST_CODE_FACE_VERIFY = 300;

    private static final String IRIS_SDK_PERMISSION = "com.id2mp.permissions.IRIS";

    private Intent pendingIrisIntent;

    /**
     * Lưu tạm thông tin admin đã xác thực email/password thành công.
     * Dùng để chuyển sang MainActivity sau khi xác thực khuôn mặt xong.
     */
    private String pendingEmail;
    private String pendingRole;
    private String pendingName;
    private String pendingAdminId;
    private String pendingPhoto;

    /** Số lần quét khuôn mặt thất bại liên tiếp cho phiên đăng nhập hiện tại. */
    private int faceFailCount = 0;
    /** Sau số lần thất bại này sẽ hiện tùy chọn đăng nhập dự phòng. */
    private static final int MAX_FACE_ATTEMPTS = 3;

    // ==================== LIFECYCLE ====================

    @Override
protected void onCreate(Bundle savedInstanceState) {
    super.onCreate(savedInstanceState);

    if (Intent.ACTION_VIEW.equals(getIntent().getAction())) AccessPolicy.signOut();

    android.util.Log.d("LoginActivity", "=== onCreate() started ===");

        dbHelper = DatabaseHelper.getInstance(this);

        //CaptureActivity.setUSBActivity(this);
        initIrisFolders();
        // Sinh viên không cần quyền camera hay bộ nhớ, nên vào thẳng trước khi hỏi quyền.
        if (continueStudentSession()) return;
        // true = đang chờ người dùng cấp quyền (kết quả xử lý ở onRequestPermissionsResult)
        boolean permissionRequestPending = requestCriticalPermissions();

        boolean superAdminExists = dbHelper.isSuperAdminExists();
        android.util.Log.d("LoginActivity", "Super Admin exists: " + superAdminExists);

        if (!superAdminExists && !new AndroidSyncPrefs(this).isServerMode()) {
            // Chưa có Super Admin → KHÔNG BAO GIỜ hiển thị màn hình đăng nhập.
            if (permissionRequestPending) {
                android.util.Log.d("LoginActivity", "Waiting for permission result...");
                return; // onRequestPermissionsResult sẽ chuyển sang đăng ký/khôi phục
            }
            if (checkStoragePermission() && checkForBackupOnStartup()) return;

            android.util.Log.d("LoginActivity", "No Super Admin → RegisterAdminActivity");
            startActivity(new Intent(this, RegisterAdminActivity.class));
            finish();
            return;
        }

        if (!permissionRequestPending && continueSavedSession()) return;

        if (ContextCompat.checkSelfPermission(this, IRIS_SDK_PERMISSION)
                != PackageManager.PERMISSION_GRANTED) {
            ActivityCompat.requestPermissions(this,
                    new String[]{IRIS_SDK_PERMISSION}, REQUEST_IRIS_SDK_PERMISSION);
        }

        // Đã có Super Admin → hiển thị màn hình đăng nhập
        setContentView(R.layout.activity_login);

        // ── Ánh xạ view ──────────────────────────────────────────────────────
        editTextEmail        = findViewById(R.id.editTextEmail);
        editTextPassword     = findViewById(R.id.editTextPassword);
        tilEmail             = findViewById(R.id.tilEmail);
        tilPassword          = findViewById(R.id.tilPassword);
        FormValidator.setupTil(tilEmail, editTextEmail);
        FormValidator.setupTil(tilPassword, editTextPassword);
        buttonLogin          = findViewById(R.id.buttonLogin);
        buttonServerSettings = findViewById(R.id.buttonServerSettings);
        buttonLoginWithIris  = findViewById(R.id.buttonLoginWithIris);
        buttonRegister       = findViewById(R.id.buttonRegister);
        textViewError        = findViewById(R.id.textViewError);
        textViewForgotPassword = findViewById(R.id.textViewForgotPassword);
        loginSyncProgress    = findViewById(R.id.loginSyncProgress);
        textLoginSyncProgress = findViewById(R.id.textLoginSyncProgress);

        showDataSource();
        handleDeepLink(getIntent());

        buttonRegister.setVisibility(View.GONE);

        buttonLogin.setOnClickListener(v -> attemptLogin());
        buttonServerSettings.setOnClickListener(v ->
                startActivity(new Intent(this, ServerSettingsActivity.class)));

        buttonLoginWithIris.setOnClickListener(v -> loginWithIris());

        textViewForgotPassword.setOnClickListener(v ->
                startActivity(new Intent(this, ForgotPasswordActivity.class)));
        View loginGuide = findViewById(R.id.buttonLoginGuide);
        if (loginGuide != null) {
            loginGuide.setOnClickListener(v -> RoleGuide.showOverview(this));
        }
    }

    // ==================== ĐĂNG NHẬP BẰNG EMAIL + PASSWORD ====================

    private void attemptLogin() {
        // Xóa thông báo lỗi cũ để không bị hiển thị chồng với lỗi của lần thử này
        hideError();
        faceFailCount = 0;

        boolean vEmail = FormValidator.required(tilEmail, editTextEmail, "Vui lòng nhập email");
        boolean vPass = FormValidator.required(tilPassword, editTextPassword, "Vui lòng nhập mật khẩu");
        if (!vEmail || !vPass) {
            if (!vEmail) {
                editTextEmail.requestFocus();
            } else {
                editTextPassword.requestFocus();
            }
            return;
        }

        String email    = editTextEmail.getText().toString().trim();
        String password = editTextPassword.getText().toString().trim();

        if (new AndroidSyncPrefs(this).isServerMode()) {
            attemptServerLogin(email, password);
            return;
        }

        email = dbHelper.storedAdminEmail(email);
        Cursor cursor = dbHelper.authenticateUser(email, password);

        if (cursor != null && cursor.moveToFirst()) {
            String role     = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ROLE));
            String fullName = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
            String photo    = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_PHOTO));
            cursor.close();

            // Lưu tạm — sẽ dùng sau khi xác thực khuôn mặt (nếu có)
            pendingEmail = email;
            pendingRole  = role;
            pendingName  = fullName;

            String adminId = dbHelper.getAdminIdByEmail(email);
            pendingAdminId = adminId;
            // A saved vector remains usable even when the display photo was removed.
            boolean hasValidPhoto = !android.text.TextUtils.isEmpty(photo)
                    && new File(photo).exists();
            hasValidPhoto = hasValidPhoto || dbHelper.hasFaceEmbedding(adminId, "admins");

            if (hasValidPhoto) {
                // ── Có avatar → bắt buộc xác thực khuôn mặt ─────────────────
                pendingAdminId = adminId;
                pendingPhoto   = photo;
                startFaceVerify();
            } else {
                // ── Chưa có avatar → vào thẳng MainActivity ──────────────────
                goToMain();
            }

        } else {
            if (cursor != null) cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
            // Đăng nhập thất bại
            if (textViewError != null) {
                textViewError.setText("Tên đăng nhập hoặc mật khẩu không đúng.");
                textViewError.setVisibility(View.VISIBLE);
            } else {
                AppNotice.makeText(this, "Tên đăng nhập hoặc mật khẩu không đúng.", Toast.LENGTH_SHORT).show();
            }
            editTextPassword.setText("");
        }
    }

    @Override protected void onResume() {
        super.onResume();
        showDataSource(); // vừa quay lại từ Cấu hình máy chủ
    }

    /** Cho biết đang đăng nhập vào đâu, tránh gõ tài khoản máy chủ khi app đang ở chế độ trên máy. */
    private void showDataSource() {
        TextView source = findViewById(R.id.textDataSource);
        if (source == null) return;
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(this);
        String host = android.net.Uri.parse(prefs.getServerUrl()).getAuthority();
        source.setText(!prefs.isServerMode() ? "Đang dùng: dữ liệu trên máy này"
                : host == null ? "Chưa nhập địa chỉ máy chủ" : "Đang dùng máy chủ " + host);
    }

    private void hideError() {
        if (textViewError != null) {
            textViewError.setText("");
            textViewError.setVisibility(View.GONE);
        }
    }

    /** Mở màn hình quét khuôn mặt cho admin đã qua bước email/mật khẩu. */
    private void startFaceVerify() {
        Intent intent = new Intent(LoginActivity.this, FaceCaptureActivity.class);
        intent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,     pendingAdminId);
        intent.putExtra(FaceCaptureActivity.EXTRA_EXISTING_PHOTO, pendingPhoto);
        intent.putExtra(FaceCaptureActivity.EXTRA_MODE,   FaceCaptureActivity.MODE_CHECKIN);
        intent.putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_ADMINS);
        startActivityForResult(intent, REQUEST_CODE_FACE_VERIFY);
    }

    /**
     * Xử lý khi quét khuôn mặt thất bại / bị hủy / hết thời gian.
     * Chỉ hiện thông báo của luồng khuôn mặt (không dùng khung lỗi mật khẩu) và
     * từ lần thất bại thứ MAX_FACE_ATTEMPTS thì mở tùy chọn dự phòng.
     */
    private void onFaceVerifyFailed(String message) {
        faceFailCount++;
        hideError();
        AppNotice.makeText(this, message, Toast.LENGTH_LONG).show();
        editTextPassword.setText("");
        if (faceFailCount >= MAX_FACE_ATTEMPTS) {
            showFaceFallbackDialog();
        } else {
            showFaceRetryDialog(message);
        }
    }

    private void showFaceRetryDialog(String message) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Xác thực khuôn mặt")
                .setMessage(message + "\nLần thử " + faceFailCount + "/" + MAX_FACE_ATTEMPTS + ".")
                .setCancelable(false)
                .setPositiveButton("Thử lại", (d, w) -> startFaceVerify())
                .setNegativeButton("Dùng phương thức khác", (d, w) -> showFaceFallbackDialog())
                .show();
    }

    /**
     * Luồng dự phòng khi không quét được khuôn mặt (camera lỗi, nhận diện thất bại):
     * xác thực bằng PIN/mẫu hình/vân tay của thiết bị (nếu thiết bị chưa đặt khóa thì
     * BiometricAuthHelper tự yêu cầu nhập lại mật khẩu tài khoản), hoặc quay lại đăng nhập.
     */
    private void showFaceFallbackDialog() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Không thể xác thực khuôn mặt")
                .setMessage("Bạn có thể xác thực bằng mã PIN/khóa thiết bị, thử quét lại, "
                        + "hoặc liên hệ quản trị viên để được hỗ trợ.")
                .setCancelable(false)
                .setPositiveButton("Dùng PIN / khóa thiết bị", (d, w) -> startFallbackAuth())
                .setNeutralButton("Thử quét lại", (d, w) -> {
                    faceFailCount = 0;
                    startFaceVerify();
                })
                .setNegativeButton("Đăng nhập lại", (d, w) -> {
                    faceFailCount = 0;
                    pendingEmail   = null;
                    pendingRole    = null;
                    pendingName    = null;
                    pendingAdminId = null;
                    pendingPhoto   = null;
                    editTextPassword.setText("");
                    hideError();
                })
                .show();
    }

    private void startFallbackAuth() {
        BiometricAuthHelper.showBiometricPrompt(
                this,
                "Xác thực dự phòng",
                "Nhập mã PIN / mật khẩu thiết bị để hoàn tất đăng nhập",
                pendingEmail,
                dbHelper,
                new BiometricAuthHelper.AuthCallback() {
                    @Override public void onAuthSuccess() {
                        goToMain();
                    }
                    @Override public void onAuthFailed() {
                        AppNotice.makeText(LoginActivity.this,
                                "Xác thực dự phòng bị hủy.", Toast.LENGTH_SHORT).show();
                        showFaceFallbackDialog();
                    }
                    @Override public void onAuthError(String errorMessage) {
                        AppNotice.makeText(LoginActivity.this,
                                errorMessage, Toast.LENGTH_SHORT).show();
                        showFaceFallbackDialog();
                    }
                });
    }

    /**
     * Chuyển sang MainActivity với thông tin đã xác thực.
     */
    private void goToMain() {
        goToMain(true);
    }

    private void goToMain(boolean showWelcome) {
        StudentSession.signOut(); // giảng viên vào thì phiên sinh viên còn lại phải đóng
        AccessPolicy.signIn(pendingEmail, pendingRole, pendingAdminId);
        AccessPolicy.saveSession(this);
        if (showWelcome) {
            AppNotice.makeText(this, "Đăng nhập thành công! Xin chào " + pendingName, Toast.LENGTH_SHORT).show();
        }
        Intent intent = new Intent(LoginActivity.this, MainActivity.class);
        intent.putExtra("USER_EMAIL", pendingEmail);
        intent.putExtra("USER_ROLE",  pendingRole);
        intent.putExtra("USER_NAME",  pendingName);
        AppShortcuts.forward(getIntent(), intent);
        startActivity(intent);
        finish();
    }

    /** Không lặp vòng: màn sinh viên chỉ quay về đây khi current() đã là null. */
    private boolean continueStudentSession() {
        if (Intent.ACTION_VIEW.equals(getIntent().getAction()) || StudentSession.current(this) == null) return false;
        // Bấm biểu tượng app khi màn sinh viên còn mở bên dưới: chỉ quay lại, không mở lại từ đầu.
        if (!isTaskRoot()) { finish(); return true; }
        openStudentSelf();
        return true;
    }

    /** Dọn các màn cũ trong app để bấm Quay lại không thấy dữ liệu của giảng viên. */
    private void openStudentSelf() {
        startActivity(new Intent(this, StudentSelfActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK));
        finish();
    }

    private boolean continueSavedSession() {
        if (Intent.ACTION_VIEW.equals(getIntent().getAction())) return false;
        String email = AccessPolicy.email();
        if (email == null) return false;
        try (Cursor cursor = dbHelper.getAdminByEmail(email)) {
            if (!cursor.moveToFirst()) {
                AccessPolicy.clearSession(this);
                return false;
            }
            pendingEmail = email;
            pendingRole = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ROLE));
            pendingName = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
        }
        pendingAdminId = dbHelper.getAdminIdByEmail(email);
        if (pendingAdminId == null || !("ADMIN".equals(pendingRole) || "SUPER_ADMIN".equals(pendingRole))) {
            AccessPolicy.clearSession(this);
            return false;
        }
        goToMain(false);
        return true;
    }

    // ==================== ACTIVITY RESULT ====================

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_SERVER_FACE) {
            ServerFaceResult result = pendingServerFace;
            pendingServerFace = null;
            byte[] jpeg = data == null ? null : data.getByteArrayExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
            try {
                if (result != null) {
                    boolean live = resultCode == RESULT_OK && data != null
                            && !data.getBooleanExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, true);
                    result.accept(live ? jpeg : null, live ? data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID) : null);
                } else if (pendingServerRepository == null) {
                    serverLoginError(serverLoginAttempt, "Phiên xác thực bị gián đoạn. Hãy đăng nhập lại.");
                }
            } finally {
                if (jpeg != null) java.util.Arrays.fill(jpeg, (byte) 0);
                if (data != null) data.removeExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
            }
            return;
        }

        // ── Xác thực khuôn mặt sau đăng nhập email/password ─────────────────
        if (requestCode == REQUEST_CODE_FACE_VERIFY) {
            if (pendingEmail == null) {
                // Hệ thống đã tạo lại màn hình trong lúc quét nên không còn biết tài khoản nào.
                AppNotice.makeText(this, "Phiên đăng nhập bị gián đoạn. Vui lòng đăng nhập lại.",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (resultCode == RESULT_OK && data != null) {
                boolean matched = data.getBooleanExtra(
                        FaceCaptureActivity.RESULT_FACE_MATCHED, false);
                if (matched) {
                    hideError();
                    faceFailCount = 0;
                    goToMain();
                } else {
                    // Không khớp / hết thời gian quét
                    onFaceVerifyFailed("Xác thực khuôn mặt thất bại. Vui lòng thử lại.");
                }
            } else {
                // Người dùng bấm hủy hoặc camera không khởi tạo được
                onFaceVerifyFailed("Đã hủy xác thực khuôn mặt.");
            }
            return; // Đã xử lý xong, không rơi xuống các case khác
        }

        // ── Kết quả đăng nhập bằng mống mắt ─────────────────────────────────
        // ── Kết quả đăng nhập bằng mống mắt ─────────────────────────────────
        if (requestCode == REQUEST_CODE_IDENTIFY_LOGIN && resultCode == RESULT_OK) {
            /*if (data != null) {
                int resultCodeExt = data.getIntExtra(Constants.EXTRA_RESULT_CODE, -1);
                String resultMsg = data.getStringExtra(Constants.EXTRA_RESULT_MSG);

                android.util.Log.d("LoginActivity", "Iris identify: code=" + resultCodeExt + ", msg=" + resultMsg);

                if (resultCodeExt == 0) {
                    int resultCount = data.getIntExtra(Constants.EXTRA_MATCHING_COUNT, 0);
                    String resultItems = data.getStringExtra(Constants.EXTRA_MATCHING_ITEMS);

                    if (resultCount > 0 && resultItems != null) {
                        String email = extractEmailFromResult(resultItems);
                        if (email != null && !email.isEmpty()) {
                            Cursor cursor = dbHelper.getAdminByEmail(email);
                            if (cursor != null && cursor.moveToFirst()) {

                                // 1. Lưu tạm thông tin Admin nhận diện từ mống mắt
                                pendingEmail = email;
                                pendingRole  = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ROLE));
                                pendingName  = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
                                String photo = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_PHOTO));
                                cursor.close();

                                // 2. Kiểm tra dữ liệu khuôn mặt của Admin này trên thiết bị
                                boolean hasValidPhoto = !android.text.TextUtils.isEmpty(photo) && new java.io.File(photo).exists();

                                if (hasValidPhoto) {
                                    // CÓ dữ liệu khuôn mặt -> Mở FaceCaptureActivity để quét xác thực khuôn mặt
                                    String adminId = dbHelper.getAdminIdByEmail(email);
                                    pendingAdminId = adminId;
                                    Intent faceIntent = new Intent(LoginActivity.this, FaceCaptureActivity.class);
                                    faceIntent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,     adminId);
                                    faceIntent.putExtra(FaceCaptureActivity.EXTRA_EXISTING_PHOTO, photo);
                                    faceIntent.putExtra(FaceCaptureActivity.EXTRA_MODE,           FaceCaptureActivity.MODE_CHECKIN);
                                    faceIntent.putExtra(FaceCaptureActivity.EXTRA_FOLDER,         FaceCaptureActivity.FOLDER_ADMINS);

                                    // Sử dụng lại REQUEST_CODE_FACE_VERIFY để hứng kết quả trùng với luồng mật khẩu
                                    startActivityForResult(faceIntent, REQUEST_CODE_FACE_VERIFY);
                                } else {
                                    // KHÔNG có dữ liệu khuôn mặt -> Báo lỗi theo yêu cầu của bạn
                                    AppNotice.makeText(this, "Tài khoản chưa đăng kí mống mắt", Toast.LENGTH_LONG).show();
                                }
                            } else {
                                if (cursor != null) cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
                                AppNotice.makeText(this, "Không tìm thấy thông tin tài khoản", Toast.LENGTH_SHORT).show();
                            }
                        } else {
                            AppNotice.makeText(this, "Không thể xác định email từ kết quả", Toast.LENGTH_SHORT).show();
                        }
                    } else {
                        AppNotice.makeText(this, "Không tìm thấy mống mắt khớp. Vui lòng thử lại hoặc đăng nhập bằng mật khẩu.", Toast.LENGTH_SHORT).show();
                    }
                } else {
                    AppNotice.makeText(this, "Lỗi nhận diện: " + resultMsg, Toast.LENGTH_SHORT).show();
                }
            }*/
        }
    }

    // ==================== ĐĂNG NHẬP BẰNG MỐNG MẮT ====================

    private void loginWithIris() {
        if (!dbHelper.hasAnyAdminWithIris()) {
            AppNotice.makeText(this,
                    "Chưa có tài khoản nào đăng ký mống mắt.\nVui lòng đăng nhập bằng email và mật khẩu.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        //Intent intent = new Intent(getApplicationContext(), CaptureActivity.class);
        //intent.setAction(Constants.ACTION_IDENTIFY);
        //intent.putExtra(Constants.EXTRA_USER_ID, "");
        //checkIrisPermissionsAndStart(intent);
    }

    private void checkIrisPermissionsAndStart(Intent intent) {
        boolean hasWrite  = ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean hasCamera = ContextCompat.checkSelfPermission(this,
                Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;

        if (hasWrite && hasCamera) {
//            LicenseCheckHelper.checkLicenseAndStartCapture(this, intent, REQUEST_CODE_IDENTIFY_LOGIN);
            return;
        }

        pendingIrisIntent = intent;
        ActivityCompat.requestPermissions(this,
                new String[]{
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.CAMERA
                },
                REQUEST_IRIS_PERMISSIONS);
    }

    // ==================== DEEP LINK ====================

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        // A new login destination supersedes any in-flight identity verification.
        serverLoginAttempt++;
        pendingServerFace = null;
        if (pendingServerRepository != null) pendingServerRepository.discard();
        pendingServerRepository = null;
        if (buttonLogin != null) {
            buttonLogin.setEnabled(true);
            buttonLogin.setText("Đăng nhập");
        }
        if (editTextPassword != null) editTextPassword.setText("");
        setIntent(intent);
        handleDeepLink(intent);
    }

    private void handleDeepLink(Intent intent) {
        if (Intent.ACTION_VIEW.equals(intent.getAction())) {
            android.net.Uri uri = intent.getData();
            if (uri != null && "irissample".equals(uri.getScheme())
                    && "login".equals(uri.getHost())) {
                AppNotice.makeText(this,
                        "Chào mừng bạn quay lại! Vui lòng đăng nhập để tiếp tục",
                        Toast.LENGTH_LONG).show();
                String emailParam = uri.getQueryParameter("email");
                if (emailParam != null && editTextEmail != null) {
                    editTextEmail.setText(emailParam);
                    editTextPassword.requestFocus();
                }
            }
        }
    }

    // ==================== QUYỀN ====================

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == REQUEST_IRIS_SDK_PERMISSION) return; // fire-and-forget

        if (requestCode == REQUEST_ALL_PERMISSIONS) {
            int granted = 0;
            for (int r : grantResults) if (r == PackageManager.PERMISSION_GRANTED) granted++;
            android.util.Log.d("LoginActivity",
                    "Critical permissions: " + granted + "/" + grantResults.length + " granted");

            if (!dbHelper.isSuperAdminExists() && !new AndroidSyncPrefs(this).isServerMode()) {
                if (checkStoragePermission()) {
                    if (checkForBackupOnStartup()) return;
                    startActivity(new Intent(this, RegisterAdminActivity.class));
                    finish();
                } else {
                    AppNotice.makeText(this,
                            "Không có quyền truy cập storage.", Toast.LENGTH_LONG).show();
                    startActivity(new Intent(this, RegisterAdminActivity.class));
                    finish();
                }
            } else if (!isFinishing() && !isDestroyed() && serverLoginAttempt == 0
                    && pendingEmail == null && pendingServerRepository == null) {
                continueSavedSession();
            }
            return;
        }

        if (requestCode == REQUEST_IRIS_PERMISSIONS) {
            boolean allGranted = grantResults.length > 0;
            for (int r : grantResults)
                if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            if (allGranted && pendingIrisIntent != null) {
                // LicenseCheckHelper.checkLicenseAndStartCapture(
                //         this, pendingIrisIntent, REQUEST_CODE_IDENTIFY_LOGIN);
                pendingIrisIntent = null;
            } else {
                AppNotice.makeText(this,
                        "Cần cấp quyền Camera và bộ nhớ để sử dụng đăng nhập bằng mống mắt.",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }

        if (requestCode == REQUEST_CODE_STORAGE_PERMISSION) {
            if (grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                if (!dbHelper.isSuperAdminExists() && !new AndroidSyncPrefs(this).isServerMode()) {
                    if (checkForBackupOnStartup()) return;
                    startActivity(new Intent(this, RegisterAdminActivity.class));
                    finish();
                }
            } else {
                AppNotice.makeText(this,
                        "Không có quyền truy cập storage.", Toast.LENGTH_LONG).show();
                startActivity(new Intent(this, RegisterAdminActivity.class));
                finish();
            }
        }
    }

    // ==================== BACKUP / RESTORE ====================

    private boolean checkStoragePermission() {
        // Từ Android 10 (API 29) thư mục backup nằm trong bộ nhớ riêng của app,
        // không cần READ_EXTERNAL_STORAGE (quyền này không còn được cấp ở API 33+).
        if (Build.VERSION.SDK_INT >= 29) return true;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            return ContextCompat.checkSelfPermission(this, Manifest.permission.READ_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private boolean checkForBackupOnStartup() {
        android.util.Log.d("LoginActivity", "checkForBackupOnStartup()");
        BackupRestoreHelper backupHelper = new BackupRestoreHelper(this);
        if (!dbHelper.isSuperAdminExists()) {
            java.io.File latestBackup = backupHelper.findLatestBackup();
            if (latestBackup != null) {
                android.util.Log.d("LoginActivity", "Found backup: " + latestBackup.getAbsolutePath());
                showRestoreBackupDialog(latestBackup, backupHelper);
                return true;
            }
        }
        return false;
    }

    private void showRestoreBackupDialog(final java.io.File backupFile,
                                         final BackupRestoreHelper backupHelper) {
        BackupRestoreHelper.BackupInfo info = backupHelper.getBackupInfo(backupFile);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Phát hiện dữ liệu cũ")
                .setMessage("Tìm thấy tệp sao lưu:\n\n"
                        + "Tên: " + info.fileName + "\n"
                        + "Kích thước: " + info.getFormattedSize() + "\n"
                        + "Thời gian: " + info.getFormattedDate() + "\n\n"
                        + "Bạn có muốn khôi phục dữ liệu này không?")
                .setCancelable(false)
                .setPositiveButton("Khôi phục",
                        (d, w) -> showRestorePasswordDialog(backupFile, backupHelper))
                .setNegativeButton("Bỏ qua", (d, w) -> {
                    d.dismiss();
                    startActivity(new Intent(this, RegisterAdminActivity.class));
                    finish();
                })
                .show();
    }

    private void showRestorePasswordDialog(final java.io.File backupFile,
                                           final BackupRestoreHelper backupHelper) {
        final android.widget.EditText input = new android.widget.EditText(this);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Mật khẩu");
        input.setBackgroundResource(R.drawable.edit_text_background);

        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Nhập mật khẩu")
                .setMessage("Nhập mật khẩu quản trị viên đã dùng để mã hóa tệp sao lưu:")
                .setView(PasswordUi.withShowToggle(this, input))
                .setPositiveButton("OK", (d, w) -> {
                    String pwd = input.getText().toString().trim();
                    if (pwd.isEmpty()) {
                        AppNotice.makeText(this, "Vui lòng nhập mật khẩu", Toast.LENGTH_SHORT).show();
                        showRestorePasswordDialog(backupFile, backupHelper);
                        return;
                    }
                    performRestoreOnStartup(backupFile, pwd, backupHelper);
                })
                // Phía sau hộp thoại chưa có màn hình nào, đóng hẳn là kẹt ở trang trắng.
                .setCancelable(false)
                .setNegativeButton("Hủy", (d, w) -> showRestoreBackupDialog(backupFile, backupHelper))
                .show();
    }

    private void performRestoreOnStartup(final java.io.File backupFile,
                                         final String password,
                                         final BackupRestoreHelper backupHelper) {
        final android.app.ProgressDialog progressDialog = new android.app.ProgressDialog(this);
        restoreProgressDialog = progressDialog;
        progressDialog.setMessage("Đang khôi phục dữ liệu...");
        progressDialog.setCancelable(false);
        progressDialog.show();

        new Thread(() -> {
            boolean success = backupHelper.restoreDatabase(backupFile, password);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                progressDialog.dismiss();
                if (success) {
                    new androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle("Khôi phục thành công!")
                            .setMessage("App sẽ khởi động lại để áp dụng thay đổi.")
                            .setCancelable(false)
                            .setPositiveButton("Khởi động lại", (d, w) -> restartApp())
                            .show();
                } else {
                    new androidx.appcompat.app.AlertDialog.Builder(this)
                            .setTitle("Khôi phục thất bại")
                            .setMessage("Sai mật khẩu hoặc tệp sao lưu bị hỏng.")
                            .setPositiveButton("Thử lại",
                                    (d, w) -> showRestorePasswordDialog(backupFile, backupHelper))
                            .setCancelable(false)
                            .setNegativeButton("Bỏ qua", (d, w) -> showRestoreBackupDialog(backupFile, backupHelper))
                            .show();
                }
            });
        }).start();
    }

    private android.app.ProgressDialog restoreProgressDialog;

    @Override
    protected void onDestroy() {
        serverLoginAttempt++;
        pendingServerFace = null;
        if (pendingServerRepository != null) pendingServerRepository.discard();
        if (restoreProgressDialog != null && restoreProgressDialog.isShowing()) {
            try { restoreProgressDialog.dismiss(); } catch (IllegalArgumentException ignored) { }
        }
        restoreProgressDialog = null;
        super.onDestroy();
    }

    private void restartApp() {
        Intent intent = getPackageManager().getLaunchIntentForPackage(getPackageName());
        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
        System.exit(0);
    }

    // ==================== HELPERS ====================

    /**
     * Parse email từ result string của mống mắt SDK.
     * Format: "ID: admin_at_example_com, distance: 0.123; ..."
     */
    private String extractEmailFromResult(String resultItems) {
        try {
            if (resultItems.contains("ID: ")) {
                int start = resultItems.indexOf("ID: ") + 4;
                int end   = resultItems.indexOf(", distance:", start);
                if (end > start) {
                    String safeId = resultItems.substring(start, end).trim();
                    String email  = safeId.replace("_at_", "@");
                    int atIndex   = email.indexOf("@");
                    if (atIndex != -1) {
                        String domain = email.substring(atIndex + 1).replace("_", ".");
                        email = email.substring(0, atIndex + 1) + domain;
                    }
                    return email;
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
        }
        return null;
    }

    private void initIrisFolders() {
        String base = Environment.getExternalStorageDirectory()
                + File.separator + "iritech";
        new File(base + File.separator + "enroll").mkdirs();
        new File(base + File.separator + "verify").mkdirs();
    }

    /** @return true nếu đã mở hộp thoại xin quyền (cần chờ kết quả). */
    private boolean requestCriticalPermissions() {
        List<String> needed = new ArrayList<>();
        String[] required = {
                Manifest.permission.CAMERA,
                Manifest.permission.WRITE_EXTERNAL_STORAGE,
                Manifest.permission.READ_EXTERNAL_STORAGE,
                Manifest.permission.READ_PHONE_STATE,
                Manifest.permission.ACCESS_NETWORK_STATE
        };
        for (String p : required) {
            if ((Manifest.permission.WRITE_EXTERNAL_STORAGE.equals(p) && android.os.Build.VERSION.SDK_INT >= 29)
                    || (Manifest.permission.READ_EXTERNAL_STORAGE.equals(p) && android.os.Build.VERSION.SDK_INT >= 33)) continue;
            if (ContextCompat.checkSelfPermission(this, p) != PackageManager.PERMISSION_GRANTED)
                needed.add(p);
        }
        if (!needed.isEmpty()) {
            android.util.Log.d("LoginActivity", "Requesting " + needed.size() + " permissions");
            ActivityCompat.requestPermissions(this,
                    needed.toArray(new String[0]), REQUEST_ALL_PERMISSIONS);
            return true;
        }
        return false;
    }

    protected void scheduleServerSync() {
        com.iritech.irissample.sync.worker.SyncWorkScheduler.schedulePeriodicSync(this);
        com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
    }

    protected AuthRepository createAuthRepository() { return new AuthRepository(this); }

    private void attemptServerLogin(String email, String password) {
        final int attempt = ++serverLoginAttempt;
        pendingServerFace = null;
        if (pendingServerRepository != null) pendingServerRepository.discard();
        textViewError.setVisibility(View.GONE);
        buttonLogin.setEnabled(false);
        buttonLogin.setText("Đang đăng nhập...");
        final String serverUrl = new AndroidSyncPrefs(this).getServerUrl();
        final AuthRepository repository;
        try {
            repository = createAuthRepository();
            pendingServerRepository = repository;
        } catch (RuntimeException invalidConfiguration) {
            serverLoginError(attempt, "Cấu hình máy chủ không hợp lệ.");
            return;
        }
        repository.login(email, password, new AuthRepository.LoginCallback() {
            @Override public void onFaceRequired(String adminId) {
                if (!isCurrentServerAttempt(attempt)) { repository.discard(); return; }
                AndroidSyncPrefs prefs = new AndroidSyncPrefs(LoginActivity.this);
                if (!prefs.isServerMode() || !serverUrl.equals(prefs.getServerUrl())) {
                    serverLoginError(attempt, "Cấu hình máy chủ vừa thay đổi. Vui lòng đăng nhập lại.");
                    return;
                }
                pendingServerFace = (image, capturedId) -> {
                    if (!isCurrentServerAttempt(attempt)) { repository.discard(); return; }
                    if (!adminId.equals(capturedId) || image == null || !prefs.isServerMode() || !serverUrl.equals(prefs.getServerUrl())) {
                        serverLoginError(attempt, "Chưa xác thực khuôn mặt. Vui lòng đăng nhập lại.");
                        return;
                    }
                    buttonLogin.setText("Đang xác thực khuôn mặt…");
                    repository.verifyFace(image, this);
                };
                startActivityForResult(new Intent(LoginActivity.this, FaceCaptureActivity.class)
                        .putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_CHECKIN)
                        .putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_ADMINS)
                        .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, adminId)
                        .putExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY, true)
                        .putExtra(FaceCaptureActivity.EXTRA_REQUIRE_LIVENESS, true), REQUEST_SERVER_FACE);
            }

            @Override public void onSuccess(LoginResponse response) {
                if (!isCurrentServerAttempt(attempt)) { repository.discard(); return; }
                if (response != null && response.student != null && response.admin == null
                        && response.student.isValid()) {
                    completeStudentLogin(attempt, serverUrl, repository, response.student);
                    return;
                }
                if (response == null || response.admin == null
                        || response.student != null
                        || !validAccount(response.admin.adminId, response.admin.email,
                                response.admin.fullName, response.admin.role)) {
                    serverLoginError(attempt, "Phản hồi tài khoản không hợp lệ.");
                    return;
                }
                repository.getCurrentUser(new AuthRepository.MeCallback() {
                    @Override public void onSuccess(MeResponse me) {
                        if (!isCurrentServerAttempt(attempt)) { repository.discard(); return; }
                        if (me == null || me.admin == null || me.student != null
                                || !validAccount(me.admin.adminId, me.admin.email, me.admin.fullName, me.admin.role)
                                || !response.admin.adminId.equals(me.admin.adminId)) {
                            serverLoginError(attempt, "Phản hồi tài khoản không hợp lệ.");
                            return;
                        }
                        publishServerSession(attempt, serverUrl, repository, me, password, false);
                    }
                    @Override public void onError(String ignored) {
                        serverLoginError(attempt, "Không thể xác thực phiên với máy chủ. Vui lòng thử lại.");
                    }
                });
            }
            @Override public void onError(String message) {
                serverLoginError(attempt, message);
            }
        });
    }

    /** Tối đa chờ tải dữ liệu lần đầu; quá hạn vẫn vào trang chủ, việc đồng bộ tiếp tục ở nền. */
    private static final long SERVER_PRELOAD_TIMEOUT_MS = 20_000L;

    /**
     * Sau khi đăng nhập máy chủ thành công: kéo môn học và sinh viên về trước khi vào trang chủ
     * để số liệu thống kê hiện đúng ngay. Lỗi mạng hoặc quá hạn không làm mất phiên đăng nhập.
     */
    private void preloadServerDataThenOpenMain(int attempt) {
        final android.content.Context appContext = getApplicationContext();
        new Thread(() -> {
            Thread sync = new Thread(() -> {
                try { com.iritech.irissample.sync.worker.SyncWorkScheduler.syncNow(appContext); }
                catch (RuntimeException failure) {
                    android.util.Log.w("LoginActivity", "Cannot preload server data: " + failure.getMessage());
                }
            }, "server-login-preload");
            sync.setDaemon(true);
            sync.start();
            try { sync.join(SERVER_PRELOAD_TIMEOUT_MS); }
            catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); }
            runOnUiThread(() -> {
                if (!isCurrentServerAttempt(attempt)) return;
                setLoginSyncProgress(false, null);
                buttonLogin.setEnabled(true);
                buttonLogin.setText("Đăng nhập");
                // Scheduling is best effort after authentication, never a reason to lose a valid login.
                try { scheduleServerSync(); }
                catch (RuntimeException schedulingUnavailable) {
                    android.util.Log.w("LoginActivity", "Cannot schedule authenticated sync");
                }
                goToMain();
            });
        }, "server-login-preload-wait").start();
    }

    private void publishServerSession(int attempt, String serverUrl, AuthRepository repository, MeResponse me,
                                      String password, boolean discardUnverifiedMedia) {
        new Thread(() -> {
            try {
                if (!ServerSessionCoordinator.login(getApplicationContext(), me.admin, password,
                        repository.getAccessToken(), repository.getRefreshToken(),
                        () -> isCurrentServerAttempt(attempt)
                                && serverUrl.equals(new AndroidSyncPrefs(getApplicationContext()).getServerUrl()),
                        discardUnverifiedMedia)) {
                    runOnUiThread(() -> serverLoginError(attempt, "Cấu hình máy chủ vừa thay đổi. Vui lòng đăng nhập lại."));
                    return;
                }
            } catch (ServerSessionCoordinator.UnverifiedMedia unverified) {
                runOnUiThread(() -> confirmMediaRemoval(attempt, serverUrl, repository, me, password));
                return;
            } catch (ServerSessionCoordinator.SwitchBlocked blocked) {
                runOnUiThread(() -> serverLoginError(attempt, blocked.getMessage()));
                return;
            } catch (RuntimeException cacheFailure) {
                android.util.Log.w("LoginActivity", "Cannot publish server session: "
                        + cacheFailure.getClass().getSimpleName());
                runOnUiThread(() -> serverLoginError(attempt,
                        "Chưa thể mở phiên vì dữ liệu trên máy này chưa khớp với tài khoản. Dữ liệu được giữ nguyên."));
                return;
            }
            runOnUiThread(() -> {
                if (!isCurrentServerAttempt(attempt)) return;
                pendingEmail = me.admin.email;
                pendingRole = me.admin.role;
                pendingName = me.admin.fullName;
                pendingAdminId = me.admin.adminId;
                repository.discard();
                pendingServerRepository = null;
                editTextPassword.setText("");
                setLoginSyncProgress(true, "Đang đồng bộ dữ liệu…");
                preloadServerDataThenOpenMain(attempt);
            });
        }, "server-session-login").start();
    }

    /** Hàng đợi đã gửi hết; chỉ còn ảnh/khuôn mặt máy chủ chưa xác nhận, nên hỏi trước khi xóa bản trên máy. */
    private void confirmMediaRemoval(int attempt, String serverUrl, AuthRepository repository, MeResponse me, String password) {
        if (!isCurrentServerAttempt(attempt)) return;
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("Chuyển sang " + me.admin.email + "?")
                .setMessage("Mọi thay đổi đã được gửi. Tuy nhiên, máy chủ chưa xác nhận đã có ảnh và khuôn mặt "
                        + "sinh viên lưu trên máy này. Nếu tiếp tục, bản trên máy sẽ bị xóa và có thể phải "
                        + "đăng ký lại khuôn mặt.")
                .setCancelable(false)
                .setPositiveButton("Vẫn chuyển", (d, w) ->
                        publishServerSession(attempt, serverUrl, repository, me, password, true))
                .setNegativeButton("Hủy", (d, w) -> serverLoginError(attempt,
                        "Chưa chuyển tài khoản. Dữ liệu trên máy được giữ nguyên."))
                .show();
    }

    private boolean isCurrentServerAttempt(int attempt) {
        return attempt == serverLoginAttempt && !isFinishing() && !isDestroyed();
    }

    private void completeStudentLogin(int attempt, String serverUrl, AuthRepository repository,
                                      com.iritech.irissample.auth.StudentIdentity identity) {
        repository.getCurrentUser(new AuthRepository.MeCallback() {
            @Override public void onSuccess(MeResponse me) {
                if (!isCurrentServerAttempt(attempt)) { repository.discard(); return; }
                if (me == null || me.admin != null || !identity.matches(me.student)) {
                    serverLoginError(attempt, "Phản hồi tài khoản không hợp lệ.");
                    return;
                }
                final android.content.Context appContext = getApplicationContext();
                new Thread(() -> {
                    try {
                        // Token của máy chủ cũ không được gửi sang địa chỉ vừa đổi trong lúc chờ.
                        StudentSession.login(appContext, me.student,
                                repository.getAccessToken(), repository.getRefreshToken(),
                                () -> isCurrentServerAttempt(attempt)
                                        && serverUrl.equals(new AndroidSyncPrefs(appContext).getServerUrl()));
                    } catch (ServerSessionCoordinator.UnsentChanges unsent) {
                        runOnUiThread(() -> serverLoginError(attempt, "Máy này còn " + unsent.count
                                + " thay đổi của giảng viên chưa gửi lên máy chủ nên sinh viên chưa đăng nhập được."
                                + " Giảng viên cần đăng nhập lại và đồng bộ trước; dữ liệu vẫn được giữ nguyên."));
                        return;
                    } catch (RuntimeException failure) {
                        runOnUiThread(() -> serverLoginError(attempt,
                                "Chưa thể mở phiên sinh viên. Vui lòng thử lại."));
                        return;
                    }
                    runOnUiThread(() -> {
                        if (!isCurrentServerAttempt(attempt)) return;
                        if (StudentSession.current(LoginActivity.this) == null) {
                            serverLoginError(attempt, "Cấu hình máy chủ vừa thay đổi. Vui lòng đăng nhập lại.");
                            return;
                        }
                        repository.discard();
                        pendingServerRepository = null;
                        editTextPassword.setText("");
                        AppNotice.makeText(LoginActivity.this, "Đăng nhập thành công! Xin chào " + me.student.fullName,
                                Toast.LENGTH_SHORT).show();
                        openStudentSelf();
                    });
                }, "student-session-login").start();
            }
            @Override public void onError(String ignored) {
                serverLoginError(attempt, "Không thể xác thực phiên với máy chủ. Vui lòng thử lại.");
            }
        });
    }

    private void setLoginSyncProgress(boolean visible, String message) {
        if (loginSyncProgress != null) {
            loginSyncProgress.setVisibility(visible ? View.VISIBLE : View.GONE);
        }
        if (textLoginSyncProgress != null && message != null) {
            textLoginSyncProgress.setText(message);
        }
        if (buttonLogin != null) {
            buttonLogin.setVisibility(visible ? View.GONE : View.VISIBLE);
        }
        if (buttonServerSettings != null) {
            buttonServerSettings.setEnabled(!visible);
            buttonServerSettings.setAlpha(visible ? 0.55f : 1f);
        }
    }

    private void serverLoginError(int attempt, String message) {
        if (!isCurrentServerAttempt(attempt)) return;
        pendingServerFace = null;
        if (pendingServerRepository != null) pendingServerRepository.discard();
        pendingServerRepository = null;
        setLoginSyncProgress(false, null);
        buttonLogin.setEnabled(true);
        buttonLogin.setText("Đăng nhập");
        editTextPassword.setText("");
        textViewError.setText(message);
        textViewError.setVisibility(View.VISIBLE);
    }

    private static boolean validAccount(String id, String email, String name, String role) {
        return id != null && !id.trim().isEmpty() && email != null && !email.trim().isEmpty()
                && name != null && !name.trim().isEmpty()
                && ("ADMIN".equals(role) || "SUPER_ADMIN".equals(role));
    }
}
