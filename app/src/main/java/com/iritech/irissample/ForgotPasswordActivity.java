package com.iritech.irissample;

import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.gson.JsonObject;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;



public class ForgotPasswordActivity extends AppCompatActivity {

    private EditText editTextEmail;
    private com.google.android.material.textfield.TextInputLayout tilEmail;
    private EditText editTextResetCode;
    private Button buttonSendResetLink;
    private Button buttonVerifyResetCode;
    private Button buttonResetWithIris; // THÊM MỚI: Button reset bằng mống mắt
    private TextView textViewError;
    private TextView textViewOrDivider; // THÊM MỚI: Divider "hoặc"
    private ProgressBar progressBar;
    private DatabaseHelper dbHelper;
    private PasswordResetHelper resetHelper;
    private static final String RECOVERY_CONTEXT = "password_recovery_context";
    private Bundle recoveryContext;
    private long requestVersion;
    private Call<JsonObject> pendingRequest;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        recoveryContext = savedInstanceState == null ? PasswordRecoveryContext.capture(this)
                : savedInstanceState.getBundle(RECOVERY_CONTEXT);
        if (!requireRecoveryContext()) return;
        setContentView(R.layout.activity_forgot_password);

        dbHelper = DatabaseHelper.getInstance(this);
        resetHelper = new PasswordResetHelper(dbHelper);

        initializeViews();
        TextWatcher inputChanges = new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                cancelPendingRequest();
            }
            @Override public void afterTextChanged(Editable s) { }
        };
        editTextEmail.addTextChangedListener(inputChanges);
        editTextResetCode.addTextChangedListener(inputChanges);
        setupListeners();
        if (new AndroidSyncPrefs(this).isServerMode()) {
            buttonResetWithIris.setVisibility(View.GONE);
            textViewOrDivider.setVisibility(View.GONE);
        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (requireRecoveryContext()) setBusy(pendingRequest != null);
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBundle(RECOVERY_CONTEXT, recoveryContext == null ? null : new Bundle(recoveryContext));
        super.onSaveInstanceState(outState);
    }

    @Override protected void onDestroy() {
        cancelPendingRequest();
        super.onDestroy();
    }

    private void setBusy(boolean busy) {
        if (progressBar == null) return;
        progressBar.setVisibility(busy ? View.VISIBLE : View.GONE);
        buttonSendResetLink.setEnabled(!busy);
        buttonVerifyResetCode.setEnabled(!busy);
    }

    private void cancelPendingRequest() {
        requestVersion++;
        if (pendingRequest != null) pendingRequest.cancel();
        pendingRequest = null;
        setBusy(false);
    }

    private boolean requireRecoveryContext() {
        if (isFinishing() || isDestroyed()) return false;
        if (PasswordRecoveryContext.matches(this, recoveryContext)) return true;
        cancelPendingRequest();
        if (editTextEmail != null) editTextEmail.setText("");
        if (editTextResetCode != null) editTextResetCode.setText("");
        finish();
        return false;
    }

    private void completeRequest(long version, Runnable completion) {
        synchronized (DatabaseWriteLock.class) {
            if (version != requestVersion || !requireRecoveryContext()) return;
            requestVersion++;
            pendingRequest = null;
            setBusy(false);
            completion.run();
        }
    }

    private void initializeViews() {
        editTextEmail = findViewById(R.id.editTextEmail);
        tilEmail = findViewById(R.id.tilEmail);
        FormValidator.setupTil(tilEmail, editTextEmail);
        editTextResetCode = findViewById(R.id.editTextResetCode);
        buttonSendResetLink = findViewById(R.id.buttonSendResetLink);
        buttonVerifyResetCode = findViewById(R.id.buttonVerifyResetCode);
        buttonResetWithIris = findViewById(R.id.buttonResetWithIris); // THÊM MỚI
        textViewOrDivider = findViewById(R.id.textViewOrDivider); // THÊM MỚI
        textViewError = findViewById(R.id.textViewError);
        progressBar = findViewById(R.id.progressBar);
    }

    private void setupListeners() {
        buttonVerifyResetCode.setOnClickListener(v -> {
            synchronized (DatabaseWriteLock.class) {
                if (!requireRecoveryContext() || pendingRequest != null) return;
                verifyResetCode();
            }
        });
        buttonSendResetLink.setOnClickListener(v -> sendResetLink());
        buttonResetWithIris.setOnClickListener(v -> resetPasswordWithIris());
    }

    private void verifyResetCode() {
            String email = editTextEmail.getText().toString().trim();
            String code = editTextResetCode.getText().toString().trim();
            boolean vEmail = FormValidator.required(tilEmail, editTextEmail, "Vui lòng nhập email");
            boolean vCode = FormValidator.required(editTextResetCode, "Vui lòng nhập mã xác nhận");
            if (!vEmail || !vCode) {
                if (!vEmail) editTextEmail.requestFocus();
                else editTextResetCode.requestFocus();
                return;
            }
            if (new AndroidSyncPrefs(this).isServerMode()) {
                JsonObject body = new JsonObject();
                body.addProperty("email", email);
                body.addProperty("code", code);
                final long version = ++requestVersion;
                setBusy(true);
                SyncApiFactory.initialize(this);
                pendingRequest = SyncApiFactory.createService(new AndroidSyncPrefs(this)).verifyPasswordReset(body);
                pendingRequest.enqueue(new Callback<JsonObject>() {
                            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                                completeRequest(version, () -> {
                                if (!response.isSuccessful()) {
                                    showError("Mã không hợp lệ hoặc đã hết hạn");
                                    return;
                                }
                                Intent intent = new Intent(ForgotPasswordActivity.this, ResetPasswordActivity.class);
                                intent.putExtra("email", email);
                                intent.putExtra("token", code);
                                intent.putExtra("server_reset", true);
                                intent.putExtra(RECOVERY_CONTEXT, new Bundle(recoveryContext));
                                startActivity(intent);
                                });
                            }
                            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                                completeRequest(version, () ->
                                        showError("Không kết nối được máy chủ. Vui lòng thử lại."));
                            }
                        });
                return;
            }
            if (!resetHelper.isResetTokenValid(email, code)) {
                showError("Mã không hợp lệ hoặc đã hết hạn");
                return;
            }
            Intent intent = new Intent(this, ResetPasswordActivity.class);
            intent.putExtra("email", email);
            intent.putExtra("token", code);
            intent.putExtra(RECOVERY_CONTEXT, new Bundle(recoveryContext));
            startActivity(intent);
    }

    private void sendResetLink() {
        synchronized (DatabaseWriteLock.class) {
            if (!requireRecoveryContext() || pendingRequest != null) return;
            sendResetLinkInContext();
        }
    }

    private void sendResetLinkInContext() {
        String email = editTextEmail.getText().toString().trim();

        // Validate email
        if (!FormValidator.required(tilEmail, editTextEmail, "Vui lòng nhập email")) {
            editTextEmail.requestFocus();
            return;
        }

        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            tilEmail.setError("Email không hợp lệ");
            editTextEmail.requestFocus();
            return;
        }

        // Show loading
        progressBar.setVisibility(View.VISIBLE);
        buttonSendResetLink.setEnabled(false);
        textViewError.setVisibility(View.GONE);

        if (new AndroidSyncPrefs(this).isServerMode()) {
            final long version = ++requestVersion;
            setBusy(true);
            JsonObject body = new JsonObject();
            body.addProperty("email", email);
            SyncApiFactory.initialize(this);
            pendingRequest = SyncApiFactory.createService(new AndroidSyncPrefs(this)).requestPasswordReset(body);
            pendingRequest.enqueue(new Callback<JsonObject>() {
                        @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                            completeRequest(version, () -> {
                            if (!response.isSuccessful()) {
                                showError(response.code() == 503
                                        ? "Máy chủ chưa gửi được email đặt lại mật khẩu"
                                        : "Không thể yêu cầu mã. Vui lòng thử lại.");
                                return;
                            }
                            Toast.makeText(ForgotPasswordActivity.this,
                                    "Nếu email tồn tại, mã đặt lại mật khẩu đã được gửi. Mã có hiệu lực 2 phút.",
                                    Toast.LENGTH_LONG).show();
                            editTextResetCode.setVisibility(View.VISIBLE);
                            buttonVerifyResetCode.setVisibility(View.VISIBLE);
                            });
                        }
                        @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                            completeRequest(version, () ->
                                    showError("Không kết nối được máy chủ. Vui lòng thử lại."));
                        }
                    });
            return;
        }

        if (!EmailService.canSendLocalResetEmail()) {
            progressBar.setVisibility(View.GONE);
            buttonSendResetLink.setEnabled(true);
            showError("Gửi mã qua email cần chế độ Server. Đặt lại bằng mống mắt hiện chưa khả dụng trong phiên bản này.");
            return;
        }

        // Tạo reset token trong database
        String token = resetHelper.createPasswordResetToken(email);

        if (token == null) {
            progressBar.setVisibility(View.GONE);
            buttonSendResetLink.setEnabled(true);
            Toast.makeText(this,
                    "Nếu email tồn tại, mã đặt lại mật khẩu đã được gửi. Mã có hiệu lực 2 phút.",
                    Toast.LENGTH_LONG).show();
            editTextResetCode.setVisibility(View.VISIBLE);
            buttonVerifyResetCode.setVisibility(View.VISIBLE);
            return;
        }

        // Gửi email trong background thread
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    EmailService.sendPasswordResetEmail(email, token);

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            progressBar.setVisibility(View.GONE);
                            buttonSendResetLink.setEnabled(true);
                            Toast.makeText(ForgotPasswordActivity.this,
                                    "Mã đặt lại mật khẩu đã được gửi đến email của bạn.\nMã có hiệu lực trong 2 phút.",
                                    Toast.LENGTH_LONG).show();
                            editTextResetCode.setVisibility(View.VISIBLE);
                            buttonVerifyResetCode.setVisibility(View.VISIBLE);
                        }
                    });

                } catch (final Exception e) {
                    e.printStackTrace();
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing() || isDestroyed()) return;
                            progressBar.setVisibility(View.GONE);
                            buttonSendResetLink.setEnabled(true);
                            showError("Không thể gửi email. Vui lòng kiểm tra kết nối và thử lại sau.");
                        }
                    });
                }
            }
        }).start();
    }

    
    private void resetPasswordWithIris() {
        if (!requireRecoveryContext()) return;
        showError("Đặt lại mật khẩu bằng mống mắt hiện chưa khả dụng trong phiên bản này. Vui lòng dùng mã qua email ở chế độ Server.");
    }

    private void showError(String message) {
        textViewError.setText(message);
        textViewError.setVisibility(View.VISIBLE);
    }

    public void onBackToLoginClick(View view) {
        finish(); // Quay về màn hình login
    }

}
