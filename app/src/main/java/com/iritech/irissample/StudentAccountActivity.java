package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Patterns;
import android.util.TypedValue;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatCheckBox;
import androidx.core.content.ContextCompat;
import com.iritech.irissample.auth.AuthTokenStore;
import com.iritech.irissample.auth.TokenAuthenticator;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Online, explicit Super Admin lifecycle operations; never stores a Student password. */
public class StudentAccountActivity extends AppCompatActivity {
    private enum Op { LOAD, CREDENTIALS, SET_STATUS }

    private AndroidSyncPrefs prefs;
    private String studentId, email, server, accountId, scope, accountStatus;
    private long generation;
    private StudentAccountApi api;
    private Call<StudentAccountApi.Result> pending;
    private boolean busy, destroyed;
    /** Lệnh ghi đã gửi nhưng màn hình bị tạo lại trước khi có kết quả; chỉ lưu cờ này, không lưu mật khẩu. */
    private boolean unconfirmedWrite;
    private int requestGeneration;
    private LinearLayout credentialsForm;
    private TextView message;
    private EditText loginEmail, password, confirmation;
    private CheckBox showPassword;
    private Button save, toggle, retry;
    private AlertDialog confirmDialog;

    static Intent intent(Context context, String id) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        return new Intent(context, StudentAccountActivity.class).putExtra("student_id", id)
                .putExtra("USER_EMAIL", AccessPolicy.email()).putExtra("server", prefs.getServerUrl())
                .putExtra("account", prefs.getServerAccountId()).putExtra("scope", prefs.getScopeSignature())
                .putExtra("generation", prefs.getSessionGeneration());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        prefs = new AndroidSyncPrefs(this);
        Intent intent = getIntent();
        studentId = intent.getStringExtra("student_id"); email = intent.getStringExtra("USER_EMAIL");
        server = intent.getStringExtra("server"); accountId = intent.getStringExtra("account");
        scope = intent.getStringExtra("scope"); generation = intent.getLongExtra("generation", -1);
        if (studentId == null || studentId.trim().isEmpty() || !sameIdentity() || !superAdmin()) {
            finish(); return;
        }
        unconfirmedWrite = state != null && state.getBoolean("unconfirmed_write");
        LinearLayout content = FeatureUi.screen(this, getString(R.string.student_account_title));
        TextView title = new TextView(this);
        title.setText(getString(R.string.student_account_student_code, studentId));
        FeatureUi.heading(title);
        content.addView(title);
        ((LinearLayout.LayoutParams) title.getLayoutParams()).topMargin = 0;

        TextView statusHeading = new TextView(this);
        statusHeading.setText(R.string.student_account_status_heading);
        FeatureUi.label(statusHeading);
        content.addView(statusHeading);
        message = new TextView(this);
        message.setId(R.id.studentAccountMessage);
        message.setTextIsSelectable(true);
        FeatureUi.status(message);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.bottomMargin = getResources().getDimensionPixelSize(R.dimen.ui_spacing_md);
        content.addView(message, statusParams);

        credentialsForm = new LinearLayout(this);
        credentialsForm.setOrientation(LinearLayout.VERTICAL);
        FeatureUi.card(credentialsForm);
        loginEmail = field(credentialsForm, R.id.studentAccountEmail, R.string.student_account_email,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        loginEmail.setFilters(new InputFilter[]{new InputFilter.LengthFilter(255)});
        password = field(credentialsForm, R.id.studentAccountPassword, R.string.student_account_password,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        confirmation = field(credentialsForm, R.id.studentAccountConfirmation, R.string.student_account_confirmation,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        showPassword = new AppCompatCheckBox(this);
        showPassword.setId(R.id.studentAccountShowPassword);
        showPassword.setText(R.string.student_account_show_password);
        showPassword.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        showPassword.setTextColor(ContextCompat.getColor(this, R.color.colorTextSecondary));
        int touchTarget = getResources().getDimensionPixelSize(R.dimen.ui_touch_target);
        showPassword.setMinHeight(touchTarget);
        showPassword.setMinimumHeight(touchTarget);
        showPassword.setSaveEnabled(false);
        LinearLayout.LayoutParams checkParams = new LinearLayout.LayoutParams(-1, -2);
        checkParams.bottomMargin = getResources().getDimensionPixelSize(R.dimen.ui_spacing_md);
        credentialsForm.addView(showPassword, checkParams);
        showPassword.setOnCheckedChangeListener((buttonView, checked) -> {
            applyPasswordVisibility(password, checked);
            applyPasswordVisibility(confirmation, checked);
        });
        save = FeatureUi.button(credentialsForm, "");
        ((LinearLayout.LayoutParams) save.getLayoutParams()).bottomMargin = 0;
        save.setId(R.id.studentAccountSave);
        FeatureUi.primary(save);
        content.addView(credentialsForm);

        toggle = FeatureUi.button(content, "");
        toggle.setId(R.id.studentAccountToggle);
        toggle.setVisibility(View.GONE);
        retry = FeatureUi.button(content, getString(R.string.student_account_reload));
        retry.setId(R.id.studentAccountRetry);
        toggle.setOnClickListener(view -> toggleAccount());
        retry.setOnClickListener(view -> load());
        save.setOnClickListener(view -> submit());
        try { api = createApi(); load(); }
        catch (IllegalArgumentException invalidServer) { message.setText(R.string.student_account_invalid_server); controls(); }
    }

    private EditText field(LinearLayout form, int id, int hint, int type) {
        TextView label = new TextView(this); label.setText(hint);
        label.setLabelFor(id); FeatureUi.label(label); form.addView(label);
        EditText field = new EditText(this); field.setId(id);
        FeatureUi.input(field);
        // Không để trình quản lý mật khẩu trên máy Super Admin lưu mật khẩu của sinh viên.
        if (Build.VERSION.SDK_INT >= 26) field.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        // Đặt một dòng trước: gọi sau thì Android bỏ mất phần che mật khẩu.
        field.setSingleLine(true); field.setInputType(type); field.setTypeface(Typeface.SANS_SERIF); field.setSaveEnabled(false); form.addView(field); return field;
    }

    private void applyPasswordVisibility(EditText field, boolean visible) {
        int start = field.getSelectionStart();
        int end = field.getSelectionEnd();
        field.setInputType(visible
                ? InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                : InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setTypeface(Typeface.SANS_SERIF);
        int length = field.getText() == null ? 0 : field.getText().length();
        if (start >= 0 && end >= 0 && start <= length && end <= length) {
            field.setSelection(start, end);
        } else {
            field.setSelection(length);
        }
    }

    private boolean sameIdentity() {
        return prefs != null && email != null && email.equals(AccessPolicy.email())
                && generation == prefs.getSessionGeneration() && prefs.isServerMode()
                && Objects.equals(server, prefs.getServerUrl())
                && Objects.equals(accountId, prefs.getServerAccountId())
                && Objects.equals(scope, prefs.getScopeSignature())
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && prefs.getAuthToken() != null && !prefs.getAuthToken().isEmpty();
    }

    private boolean superAdmin() {
        return "SUPER_ADMIN".equals(DatabaseHelper.getInstance(this).getAdminRole(email));
    }

    protected StudentAccountApi createApi() {
        AuthTokenStore tokens = AuthTokenStore.persisted(this);
        String baseUrl = SyncApiFactory.normalizeAndValidateBaseUrl(server);
        // Each transmission is tied to the captured session; no cached global token client.
        OkHttpClient client = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                // Máy chủ từ chối 401 trước khi thay đổi gì, nên làm mới token rồi gửi lại là an toàn.
                .authenticator(new TokenAuthenticator(this, baseUrl))
                .addInterceptor(chain -> {
                    if (!sameIdentity()) throw new IOException("Session changed");
                    String token = tokens.getAuthToken();
                    if (token == null || token.isEmpty()) throw new IOException("Session changed");
                    return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer " + token).build());
                }).build();
        return new Retrofit.Builder().baseUrl(baseUrl)
                .client(client).addConverterFactory(GsonConverterFactory.create()).build().create(StudentAccountApi.class);
    }

    private boolean allowed() {
        if (destroyed) return false;
        if (sameIdentity() && superAdmin()) return true;
        if (!isFinishing()) AppNotice.makeText(this, R.string.student_account_denied, Toast.LENGTH_LONG).show();
        closeConfirmDialog(); clearSecrets(); finish(); return false;
    }

    private boolean canEditCredentials() {
        return "NONE".equals(accountStatus) || "ACTIVE".equals(accountStatus);
    }

    private void controls() {
        boolean active = "ACTIVE".equals(accountStatus);
        boolean disabled = "DISABLED".equals(accountStatus);
        boolean editable = canEditCredentials();
        credentialsForm.setVisibility(disabled ? View.GONE : View.VISIBLE);
        save.setText(active ? R.string.student_account_reset : R.string.student_account_create);
        save.setEnabled(editable && !busy);
        retry.setEnabled(api != null && !busy);
        loginEmail.setEnabled(editable && !active && !busy);
        password.setEnabled(editable && !busy);
        confirmation.setEnabled(editable && !busy);
        showPassword.setEnabled(editable && !busy);
        if (active || disabled) {
            toggle.setText(active ? R.string.student_account_lock : R.string.student_account_unlock);
            toggle.setVisibility(View.VISIBLE);
            toggle.setEnabled(!busy);
        } else {
            toggle.setVisibility(View.GONE);
            toggle.setEnabled(false);
        }
    }

    private void load() {
        if (busy || api == null || !allowed()) return;
        closeConfirmDialog(); accountStatus = null; clearSecrets();
        execute(api.status(studentId), Op.LOAD, null);
    }

    private void submit() {
        if (busy || !canEditCredentials() || !allowed()) return;
        boolean active = "ACTIVE".equals(accountStatus);
        String identifier = loginEmail.getText().toString().trim();
        String secret = password.getText().toString();
        if (!active && (!Patterns.EMAIL_ADDRESS.matcher(identifier).matches() || identifier.length() > 255)) {
            loginEmail.setError(getString(R.string.student_account_invalid_email)); return;
        }
        if (secret.length() < 6) { password.setError(getString(R.string.student_account_short_password)); return; }
        if (secret.length() > 128) { password.setError(getString(R.string.student_account_long_password)); return; }
        // Màn đăng nhập bỏ dấu cách hai đầu, nên mật khẩu như vậy sẽ không bao giờ đăng nhập được.
        if (!secret.equals(secret.trim())) { password.setError(getString(R.string.student_account_password_spaces)); return; }
        if (!secret.equals(confirmation.getText().toString())) {
            confirmation.setError(getString(R.string.student_account_password_mismatch)); return;
        }
        loginEmail.setError(null); password.setError(null); confirmation.setError(null);
        StudentAccountApi.Credentials body = new StudentAccountApi.Credentials(active ? null : identifier, secret);
        clearSecrets(); // Password is never kept for retry, saved state, database or logs.
        execute(active ? api.reset(studentId, body) : api.provision(studentId, body), Op.CREDENTIALS, "ACTIVE");
    }

    private void toggleAccount() {
        if (busy || !allowed()) return;
        if ("ACTIVE".equals(accountStatus)) {
            closeConfirmDialog();
            confirmDialog = new AlertDialog.Builder(this)
                    .setTitle(R.string.student_account_lock_confirm_title)
                    .setMessage(R.string.student_account_lock_confirm_message)
                    .setNegativeButton(android.R.string.cancel, null)
                    .setPositiveButton(R.string.student_account_lock_confirm_action, (dialog, which) -> changeStatus("DISABLED"))
                    .create();
            confirmDialog.setOnDismissListener(dialog -> {
                if (confirmDialog == dialog) confirmDialog = null;
            });
            confirmDialog.show();
        } else if ("DISABLED".equals(accountStatus)) {
            changeStatus("ACTIVE");
        }
    }

    private void changeStatus(String targetStatus) {
        if (busy || api == null || !allowed()) return;
        if ("DISABLED".equals(targetStatus) && !"ACTIVE".equals(accountStatus)) return;
        if ("ACTIVE".equals(targetStatus) && !"DISABLED".equals(accountStatus)) return;
        clearSecrets();
        execute(api.setStatus(studentId, new StudentAccountApi.Status(targetStatus)), Op.SET_STATUS, targetStatus);
    }

    private boolean validAccount(StudentAccountApi.Account value, Op op, String expectedStatus) {
        if (value == null || !studentId.equals(value.student_id)) return false;
        if (!"NONE".equals(value.status) && !"ACTIVE".equals(value.status) && !"DISABLED".equals(value.status)) {
            return false;
        }
        if (op == Op.CREDENTIALS && !"ACTIVE".equals(value.status)) return false;
        if (op == Op.SET_STATUS && !Objects.equals(expectedStatus, value.status)) return false;
        return !"ACTIVE".equals(value.status)
                || (value.email != null && value.email.length() <= 255
                && Patterns.EMAIL_ADDRESS.matcher(value.email).matches());
    }

    private void execute(Call<StudentAccountApi.Result> call, Op op, String expectedStatus) {
        if (op != Op.LOAD) unconfirmedWrite = true;
        busy = true; controls(); message.setText(R.string.student_account_working);
        int request = ++requestGeneration; pending = call;
        call.enqueue(new Callback<StudentAccountApi.Result>() {
            @Override public void onResponse(Call<StudentAccountApi.Result> call, Response<StudentAccountApi.Result> response) {
                if (request != requestGeneration || !allowed()) return;
                busy = false; pending = null;
                if (op != Op.LOAD) unconfirmedWrite = false;
                if (response.code() == 401 || response.code() == 403) {
                    clearSecrets(); accountStatus = null; controls();
                    message.setText(R.string.student_account_denied); return;
                }
                if (op == Op.SET_STATUS && response.code() == 405) {
                    clearSecrets(); controls();
                    message.setText(R.string.student_account_lock_unsupported); return;
                }
                if (response.code() == 404) {
                    accountStatus = null; controls();
                    message.setText(R.string.student_account_missing); return;
                }
                if (op == Op.CREDENTIALS && response.code() == 422) {
                    controls(); // Máy chủ chưa lưu gì: giữ email đã nhập để sửa rồi gửi lại.
                    message.setText(R.string.student_account_rejected); return;
                }
                StudentAccountApi.Account value = response.body() == null ? null : response.body().account;
                if (response.isSuccessful() && validAccount(value, op, expectedStatus)) {
                    accountStatus = value.status;
                    loginEmail.setText(value.email == null ? "" : value.email);
                    if (op == Op.CREDENTIALS) {
                        message.setText(R.string.student_account_saved);
                    } else if (op == Op.SET_STATUS) {
                        message.setText("DISABLED".equals(value.status)
                                ? R.string.student_account_locked : R.string.student_account_unlocked);
                    } else if (unconfirmedWrite) {
                        unconfirmedWrite = false;
                        message.setText(R.string.student_account_unknown);
                    } else {
                        message.setText("ACTIVE".equals(value.status) ? R.string.student_account_active
                                : "NONE".equals(value.status) ? R.string.student_account_none
                                : R.string.student_account_disabled);
                    }
                } else {
                    accountStatus = null;
                    message.setText(response.code() == 409 ? R.string.student_account_conflict
                            : op == Op.LOAD && !response.isSuccessful() ? R.string.student_account_load_failed
                            : R.string.student_account_unknown);
                }
                controls();
            }
            @Override public void onFailure(Call<StudentAccountApi.Result> call, Throwable error) {
                if (request != requestGeneration || !allowed()) return;
                busy = false; pending = null; accountStatus = null; controls();
                if (op != Op.LOAD) unconfirmedWrite = false;
                message.setText(op == Op.LOAD ? R.string.student_account_load_failed : R.string.student_account_unknown);
            }
        });
    }

    private void closeConfirmDialog() {
        if (confirmDialog != null) {
            confirmDialog.dismiss();
            confirmDialog = null;
        }
    }

    private void clearSecrets() {
        if (password != null) password.setText("");
        if (confirmation != null) confirmation.setText("");
        if (showPassword != null && showPassword.isChecked()) showPassword.setChecked(false);
    }

    @Override protected void onResume() { super.onResume(); if (prefs != null) allowed(); }
    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBoolean("unconfirmed_write", unconfirmedWrite);
    }
    @Override protected void onDestroy() {
        destroyed = true; requestGeneration++; closeConfirmDialog(); clearSecrets();
        if (pending != null) pending.cancel();
        super.onDestroy();
    }
}
