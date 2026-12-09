package com.iritech.irissample;

import android.content.Intent;
import android.net.Uri;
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
import androidx.annotation.Nullable;

import com.google.gson.JsonObject;
import com.iritech.irissample.network.ApiClient;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;


import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;

public class ForgotPasswordActivity extends AppCompatActivity {

    private static final String REQUESTED_EMAIL = "requested_reset_email";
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
    private AndroidSyncPrefs syncPrefs;
    private boolean serverMode;
    private String requestedEmail;
    private Call<JsonObject> serverRequest;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        recoveryContext = savedInstanceState == null ? PasswordRecoveryContext.capture(this)
                : savedInstanceState.getBundle(RECOVERY_CONTEXT);
        if (!requireRecoveryContext()) return;
        setContentView(R.layout.activity_forgot_password);

        syncPrefs = new AndroidSyncPrefs(this);
        serverMode = syncPrefs.isServerMode();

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
        if (serverMode) {
            buttonResetWithIris.setVisibility(View.GONE);
            textViewOrDivider.setVisibility(View.GONE);
            setupServerInputs();
        } else {
            dbHelper = DatabaseHelper.getInstance(this);
            resetHelper = new PasswordResetHelper(dbHelper);


        }
    }

    @Override protected void onResume() {
        super.onResume();
        if (requireRecoveryContext()) {
            if (serverMode) setServerRequestLoading(serverRequest != null);
            else setBusy(pendingRequest != null);
        }
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBundle(RECOVERY_CONTEXT, recoveryContext == null ? null : new Bundle(recoveryContext));
        if (requestedEmail != null) outState.putString(REQUESTED_EMAIL, requestedEmail);
        super.onSaveInstanceState(outState);
    }

    @Override protected void onRestoreInstanceState(Bundle state) {
        super.onRestoreInstanceState(state);
        String savedEmail = state.getString(REQUESTED_EMAIL);
        if (serverMode && savedEmail != null && savedEmail.equals(editTextEmail.getText().toString().trim())) {
            showServerTokenEntry(savedEmail);
        }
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
        if (serverRequest != null) serverRequest.cancel();
        serverRequest = null;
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
                if (!requireRecoveryContext() || pendingRequest != null || serverRequest != null) return;
                verifyResetCode();
            }
        });
        buttonSendResetLink.setOnClickListener(v -> sendResetLink());
        buttonResetWithIris.setOnClickListener(v -> resetPasswordWithIris());
    }

    private void verifyResetCode() {
            if (serverMode) { continueServerReset(); return; }
            String email = editTextEmail.getText().toString().trim();
            String code = editTextResetCode.getText().toString().trim();
            boolean vEmail = FormValidator.required(tilEmail, editTextEmail, "Vui lòng nhập email");
            boolean vCode = FormValidator.required(editTextResetCode, "Vui lòng nhập mã xác nhận");
            if (!vEmail || !vCode) {
                if (!vEmail) editTextEmail.requestFocus();
                else editTextResetCode.requestFocus();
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

    private void setupServerInputs() {
        TextView instructions = findViewById(R.id.textViewResetInstructions);
        instructions.setText("Nhập email để yêu cầu đặt lại mật khẩu.\nMã trong email có hiệu lực 2 phút.");
        editTextResetCode.setHint("Dán mã hoặc liên kết trong email");
        editTextResetCode.setSaveEnabled(false);
        buttonVerifyResetCode.setText("Tiếp tục");
        editTextEmail.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence text, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence text, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable text) {
                if (requestedEmail != null && !requestedEmail.equals(text.toString().trim())) {
                    showServerTokenEntry(null);
                }
            }
        });
    }

    private void continueServerReset() {
        if (serverRequest != null || requestedEmail == null || !buttonVerifyResetCode.isEnabled()) return;
        textViewError.setVisibility(View.GONE);
        if (!FormValidator.required(editTextResetCode, "Vui lòng dán mã hoặc liên kết đặt lại mật khẩu")) {
            editTextResetCode.requestFocus();
            return;
        }
        String token = serverToken(editTextResetCode.getText().toString().trim(), requestedEmail);
        if (token == null) {
            editTextResetCode.setError("Liên kết không hợp lệ cho email này. Hãy kiểm tra hoặc dán mã trong email.");
            editTextResetCode.requestFocus();
            return;
        }
        buttonVerifyResetCode.setEnabled(false);
        Intent intent = new Intent(this, ResetPasswordActivity.class);
        intent.putExtra("email", requestedEmail);
        intent.putExtra("token", token);
        intent.putExtra("server_reset", true);
        intent.putExtra(RECOVERY_CONTEXT, new Bundle(recoveryContext));
        startActivity(intent);
    }

    @Nullable
    private static String serverToken(String input, String email) {
        Uri uri = Uri.parse(input);
        String scheme = uri.getScheme();
        boolean web = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        boolean app = "irissample".equalsIgnoreCase(scheme);
        if (!web && !app && !input.contains("://")) return input;
        try {
            URI link = new URI(input);
            if (link.getHost() == null || (!web && !(app && "reset-password".equals(link.getHost())))) {
                return null;
            }
        } catch (URISyntaxException invalidLink) {
            return null;
        }
        List<String> tokens = uri.getQueryParameters("token");
        List<String> emails = uri.getQueryParameters("email");
        if (tokens.size() != 1 || tokens.get(0).trim().isEmpty() || emails.size() > 1
                || (emails.size() == 1 && !email.equalsIgnoreCase(emails.get(0)))) {
            return null;
        }
        return tokens.get(0);
    }

    private void showServerTokenEntry(@Nullable String email) {
        requestedEmail = email;
        editTextResetCode.setText("");
        editTextResetCode.setError(null);
        editTextResetCode.setVisibility(email == null ? View.GONE : View.VISIBLE);
        buttonVerifyResetCode.setVisibility(email == null ? View.GONE : View.VISIBLE);
        buttonSendResetLink.setText(email == null ? "Gửi mã đặt lại mật khẩu" : "Gửi lại yêu cầu");
    }

    private void sendResetLink() {
        synchronized (DatabaseWriteLock.class) {
            if (!requireRecoveryContext() || pendingRequest != null || serverRequest != null) return;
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

        textViewError.setVisibility(View.GONE);
        if (serverMode) {
            sendServerResetRequest(email);
            return;
        }

        // Show loading
        progressBar.setVisibility(View.VISIBLE);
        buttonSendResetLink.setEnabled(false);
        textViewError.setVisibility(View.GONE);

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

    private void sendServerResetRequest(String email) {
        JsonObject body = new JsonObject();
        body.addProperty("email", email);
        try {
            serverRequest = ApiClient.createPasswordReset(syncPrefs.getServerUrl()).requestPasswordReset(body);
        } catch (IllegalArgumentException invalidUrl) {
            showError(UserErrorMessages.PASSWORD_RESET_SERVER_URL);
            return;
        }
        setServerRequestLoading(true);
        serverRequest.enqueue(new Callback<JsonObject>() {
            @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                if (call != serverRequest || !requireRecoveryContext()) return;
                serverRequest = null;
                setServerRequestLoading(false);
                String error = UserErrorMessages.passwordResetError(response, true);
                if (error != null) {
                    showError(error);
                    return;
                }
                Toast.makeText(ForgotPasswordActivity.this,
                        "Nếu email tồn tại trong hệ thống, hướng dẫn đặt lại mật khẩu sẽ được gửi.",
                        Toast.LENGTH_LONG).show();
                showServerTokenEntry(email);
            }

            @Override public void onFailure(Call<JsonObject> call, Throwable error) {
                if (call != serverRequest || !requireRecoveryContext()) return;
                serverRequest = null;
                setServerRequestLoading(false);
                showError(UserErrorMessages.passwordResetFailure(error));
            }
        });
    }

    private void setServerRequestLoading(boolean loading) {
        progressBar.setVisibility(loading ? View.VISIBLE : View.GONE);
        editTextEmail.setEnabled(!loading);
        editTextResetCode.setEnabled(!loading);
        buttonSendResetLink.setEnabled(!loading);
        buttonVerifyResetCode.setEnabled(!loading);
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
