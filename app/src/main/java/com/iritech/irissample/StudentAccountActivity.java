package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import com.iritech.irissample.auth.AuthTokenStore;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.IOException;
import java.util.concurrent.TimeUnit;
import okhttp3.OkHttpClient;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Online, explicit Super Admin lifecycle operations; never stores a Student password. */
public class StudentAccountActivity extends AppCompatActivity {
    private AndroidSyncPrefs prefs;
    private String studentId, email, server, accountId, scope;
    private long generation;
    private StudentAccountApi api;
    private Call<StudentAccountApi.Result> pending;
    private boolean busy, active, available, destroyed;
    private int requestGeneration;
    private TextView message;
    private EditText loginEmail, password, confirmation;
    private Button save, retry;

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
        LinearLayout form = new LinearLayout(this); form.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (20 * getResources().getDisplayMetrics().density);
        form.setPadding(padding, padding, padding, padding);
        ScrollView scroll = new ScrollView(this); scroll.addView(form); setContentView(scroll);
        TextView title = new TextView(this); title.setText(getString(R.string.student_account_title) + " · " + studentId);
        title.setTextSize(22); form.addView(title);
        message = new TextView(this); message.setId(R.id.studentAccountMessage); form.addView(message);
        loginEmail = field(form, R.id.studentAccountEmail, R.string.student_account_email,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS);
        loginEmail.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(255)});
        password = field(form, R.id.studentAccountPassword, R.string.student_account_password,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        confirmation = field(form, R.id.studentAccountConfirmation, R.string.student_account_confirmation,
                InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        save = new Button(this); save.setId(R.id.studentAccountSave); form.addView(save);
        retry = new Button(this); retry.setId(R.id.studentAccountRetry); retry.setText(R.string.student_account_reload);
        form.addView(retry); retry.setOnClickListener(view -> load());
        save.setOnClickListener(view -> submit());
        try { api = createApi(); load(); }
        catch (IllegalArgumentException invalidServer) { message.setText(R.string.student_account_invalid_server); controls(); }
    }

    private EditText field(LinearLayout form, int id, int hint, int type) {
        EditText field = new EditText(this); field.setId(id); field.setHint(hint); field.setInputType(type);
        field.setSingleLine(true); field.setSaveEnabled(false); form.addView(field); return field;
    }

    private boolean sameIdentity() {
        return prefs != null && email != null && email.equals(AccessPolicy.email())
                && generation == prefs.getSessionGeneration() && prefs.isServerMode()
                && java.util.Objects.equals(server, prefs.getServerUrl())
                && java.util.Objects.equals(accountId, prefs.getServerAccountId())
                && java.util.Objects.equals(scope, prefs.getScopeSignature())
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && prefs.getAuthToken() != null && !prefs.getAuthToken().isEmpty();
    }

    private boolean superAdmin() {
        return "SUPER_ADMIN".equals(DatabaseHelper.getInstance(this).getAdminRole(email));
    }

    protected StudentAccountApi createApi() {
        AuthTokenStore tokens = AuthTokenStore.persisted(this);
        // Each transmission is tied to the captured session; no cached global token client.
        OkHttpClient client = new OkHttpClient.Builder().connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS).writeTimeout(30, TimeUnit.SECONDS)
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                .addInterceptor(chain -> {
                    if (!sameIdentity()) throw new IOException("Session changed");
                    String token = tokens.getAuthToken();
                    if (token == null || token.isEmpty()) throw new IOException("Session changed");
                    return chain.proceed(chain.request().newBuilder().header("Authorization", "Bearer " + token).build());
                }).build();
        return new Retrofit.Builder().baseUrl(SyncApiFactory.normalizeAndValidateBaseUrl(server))
                .client(client).addConverterFactory(GsonConverterFactory.create()).build().create(StudentAccountApi.class);
    }

    private boolean allowed() {
        if (destroyed) return false;
        if (sameIdentity() && superAdmin()) return true;
        clearSecrets(); finish(); return false;
    }

    private void controls() {
        save.setText(active ? R.string.student_account_reset : R.string.student_account_create);
        save.setEnabled(available && !busy); retry.setEnabled(api != null && !busy);
        loginEmail.setEnabled(available && !active && !busy);
        password.setEnabled(available && !busy); confirmation.setEnabled(available && !busy);
    }

    private void load() {
        if (busy || api == null || !allowed()) return;
        available = false; clearSecrets(); execute(api.status(studentId), false);
    }

    private void submit() {
        if (busy || !available || !allowed()) return;
        String identifier = loginEmail.getText().toString().trim();
        String secret = password.getText().toString();
        if (!active && (!android.util.Patterns.EMAIL_ADDRESS.matcher(identifier).matches() || identifier.length() > 255)) {
            loginEmail.setError(getString(R.string.student_account_invalid_email)); return;
        }
        if (secret.length() < 6) { password.setError(getString(R.string.student_account_short_password)); return; }
        if (!secret.equals(confirmation.getText().toString())) {
            confirmation.setError(getString(R.string.student_account_password_mismatch)); return;
        }
        StudentAccountApi.Credentials body = new StudentAccountApi.Credentials(active ? null : identifier, secret);
        clearSecrets(); // Password is never kept for retry, saved state, database or logs.
        execute(active ? api.reset(studentId, body) : api.provision(studentId, body), true);
    }

    private void execute(Call<StudentAccountApi.Result> call, boolean write) {
        busy = true; controls(); message.setText(R.string.student_account_working);
        int request = ++requestGeneration; pending = call;
        call.enqueue(new Callback<StudentAccountApi.Result>() {
            @Override public void onResponse(Call<StudentAccountApi.Result> call, Response<StudentAccountApi.Result> response) {
                if (request != requestGeneration || !allowed()) return;
                busy = false; pending = null;
                if (response.code() == 401 || response.code() == 403) {
                    clearSecrets(); available = false; controls();
                    message.setText(R.string.student_account_denied); return;
                }
                StudentAccountApi.Account value = response.body() == null ? null : response.body().account;
                if (response.isSuccessful() && value != null && studentId.equals(value.student_id)
                        && ("NONE".equals(value.status) || "ACTIVE".equals(value.status) || "DISABLED".equals(value.status))
                        && (!write || "ACTIVE".equals(value.status))
                        && (!"ACTIVE".equals(value.status) || (value.email != null
                            && value.email.length() <= 255
                            && android.util.Patterns.EMAIL_ADDRESS.matcher(value.email).matches()))) {
                    active = "ACTIVE".equals(value.status); available = !"DISABLED".equals(value.status);
                    loginEmail.setText(value.email == null ? "" : value.email);
                    message.setText(write ? R.string.student_account_saved : active ? R.string.student_account_active
                            : available ? R.string.student_account_none : R.string.student_account_disabled);
                } else {
                    available = false;
                    message.setText(response.code() == 409 ? R.string.student_account_conflict : R.string.student_account_unknown);
                }
                controls();
            }
            @Override public void onFailure(Call<StudentAccountApi.Result> call, Throwable error) {
                if (request != requestGeneration || !allowed()) return;
                busy = false; pending = null; available = false; controls();
                message.setText(write ? R.string.student_account_unknown : R.string.student_account_load_failed);
            }
        });
    }

    private void clearSecrets() {
        if (password != null) password.setText("");
        if (confirmation != null) confirmation.setText("");
    }
    @Override protected void onResume() { super.onResume(); if (prefs != null) allowed(); }
    @Override protected void onDestroy() {
        destroyed = true; requestGeneration++; clearSecrets();
        if (pending != null) pending.cancel();
        super.onDestroy();
    }
}
