package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Exports only a static empty template, never student records or credentials. */
public final class CsvTemplateActivity extends AppCompatActivity {
    static final int SAVE_TEMPLATE = 1;
    static final String TEMPLATE = "\uFEFFstudent_id,full_name,phone,email,photo_path\r\n";
    private ExportModel model;
    private android.app.AlertDialog dialog;
    private boolean pickerOpen;

    static boolean allowed(Context context, Intent intent) {
        return AccessPolicy.matchesIntentEmail(intent) && AccessPolicy.can(
                DatabaseHelper.getInstance(context), AccessPolicy.Action.STUDENT_IMPORT,
                intent.getStringExtra("subject_id"));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        if (!allowed(this, getIntent())) { finish(); return; }
        model = new ViewModelProvider(this).get(ExportModel.class);
        if (saved != null && saved.getBoolean("export_started") && !model.started) {
            AppNotice.makeText(this, R.string.csv_template_interrupted, Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        pickerOpen = saved != null && saved.getBoolean("picker_open");
        model.result.observe(this, success -> {
            AppNotice.makeText(this, success ? R.string.csv_template_saved : R.string.csv_template_failed,
                    Toast.LENGTH_LONG).show();
            finish();
        });
        if (!pickerOpen && !model.started) {
            dialog = new android.app.AlertDialog.Builder(this)
                    .setTitle(R.string.csv_template_title).setMessage(R.string.csv_template_help)
                    .setNegativeButton(R.string.csv_preview_cancel, (d, w) -> finish())
                    .setOnCancelListener(d -> finish())
                    .setPositiveButton(R.string.csv_template_save, (d, w) -> {
                        if (!allowed(this, getIntent())) { finish(); return; }
                        pickerOpen = true;
                        startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                                .addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                                .putExtra(Intent.EXTRA_TITLE, "students_template.csv"), SAVE_TEMPLATE);
                    }).show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != SAVE_TEMPLATE) return;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null
                || !allowed(this, getIntent())) { finish(); return; }
        model.export(this, getIntent(), data.getData());
    }

    @Override protected void onSaveInstanceState(Bundle saved) {
        saved.putBoolean("picker_open", pickerOpen);
        saved.putBoolean("export_started", model != null && model.started);
        super.onSaveInstanceState(saved);
    }

    @Override protected void onDestroy() {
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }

    public static final class ExportModel extends ViewModel {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final MutableLiveData<Boolean> result = new MutableLiveData<>();
        boolean started;
        private volatile boolean cancelled;

        void export(Context context, Intent source, Uri destination) {
            if (started) return;
            started = true;
            Context app = context.getApplicationContext();
            Intent identity = new Intent(source);
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(app);
            String server = prefs.getServerUrl(), account = prefs.getServerAccountId(), scope = prefs.getScopeSignature();
            boolean serverMode = prefs.isServerMode();
            ExistingStudentEnrollmentRepository captured = new ExistingStudentEnrollmentRepository(app,
                    identity.getStringExtra("subject_id"), ExistingStudentEnrollmentRepository.identity(app));
            worker.execute(() -> {
                boolean success = false;
                try {
                    if (cancelled || !allowed(app, identity) || serverMode != prefs.isServerMode()
                            || !Objects.equals(server, prefs.getServerUrl())
                            || !Objects.equals(account, prefs.getServerAccountId())
                            || !Objects.equals(scope, prefs.getScopeSignature())
                            || prefs.isScopeInvalid() || prefs.isAccountTransitionPending()) return;
                    CsvDocumentTransfer.write(app,
                            () -> app.getContentResolver().openOutputStream(destination, "wt"),
                            () -> !cancelled && captured.sameIdentity() && allowed(app, identity),
                            audit -> audit.beginTemplateExport(identity, captured),
                            out -> out.write(TEMPLATE.getBytes(StandardCharsets.UTF_8)));
                    success = true;
                } catch (Exception ignored) {
                    // Provider errors can include private paths; show only a fixed user message.
                } finally {
                    result.postValue(success);
                }
            });
        }

        @Override protected void onCleared() { cancelled = true; worker.shutdown(); }
    }
}
