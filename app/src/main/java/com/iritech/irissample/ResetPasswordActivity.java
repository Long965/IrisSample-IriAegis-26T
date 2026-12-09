package com.iritech.irissample;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import com.google.gson.JsonObject;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ResetPasswordActivity extends AppCompatActivity {

    private TextView textViewEmail;
    private com.google.android.material.textfield.TextInputLayout tilNewPassword;
    private com.google.android.material.textfield.TextInputLayout tilConfirmPassword;
    private EditText editTextNewPassword;
    private EditText editTextConfirmPassword;
    private Button buttonResetPassword;
    private TextView textViewError;
    private DatabaseHelper dbHelper;
    private PasswordResetHelper resetHelper;
    private PasswordValidationHelper validationHelper;

    private String email;
    private String token;
    private static final String RECOVERY_CONTEXT = "password_recovery_context";
    private Bundle recoveryContext;
    private long requestVersion;
    private Call<JsonObject> pendingReset;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        recoveryContext = savedInstanceState == null ? getIntent().getBundleExtra(RECOVERY_CONTEXT)
                : savedInstanceState.getBundle(RECOVERY_CONTEXT);
        if (savedInstanceState == null && recoveryContext == null) {
            recoveryContext = PasswordRecoveryContext.capture(this);
        }
        if (!requireRecoveryContext()) return;
        setContentView(R.layout.activity_reset_password);

        dbHelper = DatabaseHelper.getInstance(this);
        resetHelper = new PasswordResetHelper(dbHelper);
        validationHelper = new PasswordValidationHelper(dbHelper);

        initializeViews();
        handleDeepLink(getIntent());
        setupListeners();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (!requireRecoveryContext()) return;
        cancelPendingReset();
        editTextNewPassword.setText("");
        editTextConfirmPassword.setText("");
        buttonResetPassword.setEnabled(true);
        setIntent(intent);
        handleDeepLink(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        requireRecoveryContext();
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBundle(RECOVERY_CONTEXT, recoveryContext == null ? null : new Bundle(recoveryContext));
        super.onSaveInstanceState(outState);
    }

    @Override protected void onDestroy() {
        cancelPendingReset();
        super.onDestroy();
    }

    private void cancelPendingReset() {
        requestVersion++;
        if (pendingReset != null) pendingReset.cancel();
        pendingReset = null;
    }

    private boolean requireRecoveryContext() {
        if (isFinishing() || isDestroyed()) return false;
        if (PasswordRecoveryContext.matches(this, recoveryContext)) return true;
        cancelPendingReset();
        if (editTextNewPassword != null) editTextNewPassword.setText("");
        if (editTextConfirmPassword != null) editTextConfirmPassword.setText("");
        email = null;
        token = null;
        finish();
        return false;
    }

    private void initializeViews() {
        textViewEmail = findViewById(R.id.textViewEmail);
        tilNewPassword = findViewById(R.id.tilNewPassword);
        tilConfirmPassword = findViewById(R.id.tilConfirmPassword);
        editTextNewPassword = findViewById(R.id.editTextNewPassword);
        editTextConfirmPassword = findViewById(R.id.editTextConfirmPassword);
        FormValidator.setupTil(tilNewPassword, editTextNewPassword);
        FormValidator.setupTil(tilConfirmPassword, editTextConfirmPassword);
        buttonResetPassword = findViewById(R.id.buttonResetPassword);
        textViewError = findViewById(R.id.textViewError);
    }

    private void handleDeepLink(Intent intent) {
        if (new AndroidSyncPrefs(this).isServerMode()) {
            if (!intent.getBooleanExtra("server_reset", false)
                    || TextUtils.isEmpty(intent.getStringExtra("email"))
                    || TextUtils.isEmpty(intent.getStringExtra("token"))) {
                navigateToLogin();
                return;
            }
            email = intent.getStringExtra("email");
            token = intent.getStringExtra("token");
            textViewEmail.setText("Đặt lại mật khẩu cho: " + email);
            return;
        }
        if (intent.getComponent() != null && intent.getData() == null
                && intent.hasExtra("email") && intent.hasExtra("token")) {
            email = intent.getStringExtra("email");
            token = intent.getStringExtra("token");
            if (TextUtils.isEmpty(email) || TextUtils.isEmpty(token)
                    || !resetHelper.isResetTokenValid(email, token)) {
                navigateToLogin();
                return;
            }
            textViewEmail.setText("Đặt lại mật khẩu cho: " + email);
            return;
        }
        // THÊM MỚI: Kiểm tra xem có phải từ Iris verification không
        boolean verifiedByIris = intent.getBooleanExtra("verified_by_iris", false);
        
        if (verifiedByIris) {
            // Đến từ iris verification - lấy email và token trực tiếp từ intent
            email = intent.getStringExtra("email");
            token = intent.getStringExtra("token");
            
            if (TextUtils.isEmpty(email) || TextUtils.isEmpty(token)
                    || !resetHelper.isResetTokenValid(email, token)) {
                Toast.makeText(this, "Dữ liệu không hợp lệ", Toast.LENGTH_SHORT).show();
                navigateToLogin();
                return;
            }
            
            // Hiển thị thông báo đã verify bằng mống mắt
            textViewEmail.setText("Đã xác thực bằng mống mắt\nĐặt lại mật khẩu cho: " + email);
            textViewEmail.setTextColor(getColor(R.color.colorSuccess)); // Green color
            return;
        }
        
        // Flow cũ: Deep link từ email
        Uri data = intent.getData();

        if (data != null && "irissample".equals(data.getScheme()) && "reset-password".equals(data.getHost())) {
            email = data.getQueryParameter("email");
            token = data.getQueryParameter("token");

            if (TextUtils.isEmpty(email) || TextUtils.isEmpty(token)) {
                // Deep link không hợp lệ
                Toast.makeText(this, "Link không hợp lệ", Toast.LENGTH_SHORT).show();
                navigateToLogin();
                return;
            }

            // Kiểm tra token có hợp lệ và chưa hết hạn không
            if (!resetHelper.isResetTokenValid(email, token)) {
                // Token hết hạn hoặc không hợp lệ
                Toast.makeText(this, "Link đã hết hạn hoặc không hợp lệ.\nVui lòng yêu cầu link mới.", Toast.LENGTH_LONG).show();
                
                navigateToLogin();
                return;
            }

            // Token hợp lệ → Hiển thị email
            textViewEmail.setText("Đặt lại mật khẩu cho: " + email);

        } else {
            // Không có deep link và không phải từ iris → quay về login
            Toast.makeText(this, "Truy cập không hợp lệ", Toast.LENGTH_SHORT).show();
            navigateToLogin();
        }
    }

    private void setupListeners() {
        buttonResetPassword.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                resetPassword();
            }
        });
    }

    private void resetPassword() {
        synchronized (DatabaseWriteLock.class) {
            if (!requireRecoveryContext() || pendingReset != null) return;
            resetPasswordInContext();
        }
    }

    private void resetPasswordInContext() {
        String newPassword = editTextNewPassword.getText().toString().trim();
        String confirmPassword = editTextConfirmPassword.getText().toString().trim();

        // Validate (kiem tra tat ca o cung luc)
        boolean vPass = FormValidator.required(tilNewPassword, editTextNewPassword, "Vui lòng nhập mật khẩu mới");
        boolean vConfirm = FormValidator.required(tilConfirmPassword, editTextConfirmPassword, "Vui lòng xác nhận mật khẩu");
        if (!vPass || !vConfirm) {
            if (!vPass) {
                editTextNewPassword.requestFocus();
            } else {
                editTextConfirmPassword.requestFocus();
            }
            return;
        }

        if (newPassword.length() < 6) {
            tilNewPassword.setError("Mật khẩu phải có ít nhất 6 ký tự");
            editTextNewPassword.requestFocus();
            return;
        }

        if (!newPassword.equals(confirmPassword)) {
            tilConfirmPassword.setError("Mật khẩu xác nhận không khớp");
            editTextConfirmPassword.requestFocus();
            return;
        }

        // Kiểm tra password mới không được trùng với password cũ
        if (!new AndroidSyncPrefs(this).isServerMode()
                && validationHelper.isSameAsOldPassword(email, newPassword)) {
            tilNewPassword.setError("Mật khẩu mới không được giống với mật khẩu cũ");
            editTextNewPassword.requestFocus();
            return;
        }

        if (new AndroidSyncPrefs(this).isServerMode()) {
            final String resetEmail = email;
            final long version = ++requestVersion;
            JsonObject body = new JsonObject();
            body.addProperty("email", email);
            body.addProperty("code", token);
            body.addProperty("password", newPassword);
            buttonResetPassword.setEnabled(false);
            SyncApiFactory.initialize(this);
            pendingReset = SyncApiFactory.createService(new AndroidSyncPrefs(this)).confirmPasswordReset(body);
            pendingReset.enqueue(new Callback<JsonObject>() {
                        @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                            synchronized (DatabaseWriteLock.class) {
                            if (version != requestVersion || !requireRecoveryContext()) return;
                            pendingReset = null;
                            buttonResetPassword.setEnabled(true);
                            if (!response.isSuccessful()) {
                                showError("Mã không hợp lệ, đã hết hạn hoặc máy chủ không thể đặt lại mật khẩu.");
                                return;
                            }
                            boolean cacheUpdated = true;
                            try {
                                android.content.ContentValues localPassword = new android.content.ContentValues();
                                localPassword.put(DatabaseHelper.COL_ADMIN_PASSWORD, PasswordHash.create(newPassword));
                                dbHelper.applyRemote(() -> dbHelper.getWritableDatabase().update(
                                        DatabaseHelper.TABLE_ADMIN, localPassword,
                                        DatabaseHelper.COL_ADMIN_EMAIL + "=?", new String[]{resetEmail}));
                            } catch (RuntimeException cacheFailure) {
                                cacheUpdated = false;
                                android.util.Log.w("ResetPassword", "Remote reset completed; local cache update failed");
                            }
                            Toast.makeText(ResetPasswordActivity.this,
                                    cacheUpdated ? "Đặt lại mật khẩu thành công. Vui lòng đăng nhập lại."
                                            : "Mật khẩu đã đổi trên máy chủ nhưng chưa cập nhật được trên máy này. Vui lòng đăng nhập trực tuyến.",
                                    Toast.LENGTH_LONG).show();
                            navigateToLogin();
                            }
                        }
                        @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                            synchronized (DatabaseWriteLock.class) {
                            if (version != requestVersion || !requireRecoveryContext()) return;
                            pendingReset = null;
                            buttonResetPassword.setEnabled(true);
                            showError("Không kết nối được máy chủ. Vui lòng thử lại.");
                            }
                        }
                    });
            return;
        }

        // Reset password trong database
        boolean success = resetHelper.resetPassword(email, newPassword, token);

        if (success) {
            Toast.makeText(this, "Đặt lại mật khẩu thành công!\nVui lòng đăng nhập bằng mật khẩu mới.", Toast.LENGTH_LONG).show();
            navigateToLogin();
        } else {
            showError("Không thể đặt lại mật khẩu. Link có thể đã hết hạn.\nVui lòng yêu cầu link mới.");
        }
    }

    private void showError(String message) {
        textViewError.setText(message);
        textViewError.setVisibility(View.VISIBLE);
    }

    private void navigateToLogin() {
        if (!requireRecoveryContext()) return;
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }
}
