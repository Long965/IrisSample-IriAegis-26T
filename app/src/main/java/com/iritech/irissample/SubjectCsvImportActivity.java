package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

public class SubjectCsvImportActivity extends AppCompatActivity {
    static final String IDENTITY = "subject_csv_identity";
    private SubjectCsvImportViewModel model;
    private Bundle identity;
    private AlertDialog dialog;
    private ProgressDialog progress;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        identity = saved == null ? getIntent().getBundleExtra(IDENTITY) : saved.getBundle(IDENTITY);
        if (saved == null && identity == null)
            identity = ExistingStudentEnrollmentRepository.identity(this);
        if (saved == null && identity != null && !identity.containsKey(SubjectCsvImportViewModel.ROLE))
            identity.putString(SubjectCsvImportViewModel.ROLE, DatabaseHelper.getInstance(this).getAdminRole(AccessPolicy.email()));
        model = new ViewModelProvider(this).get(SubjectCsvImportViewModel.class);
        model.initialize(getApplication(), identity);
        if (!hasAccess()) { deny(); return; }
        if (saved != null && saved.getBoolean("import_started") && !model.started) {
            AppNotice.makeText(this, R.string.subject_csv_interrupted, Toast.LENGTH_LONG).show();
            finish(); return;
        }
        model.state().observe(this, this::render);
        if (saved == null && !model.started) {
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(picker, 1);
        }
    }

    private boolean hasAccess() {
        return AccessPolicy.matchesIntentEmail(getIntent()) && model != null && model.allowed();
    }
    private void deny() {
        AppNotice.makeText(this, R.string.csv_import_permission_changed, Toast.LENGTH_LONG).show();
        finish();
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != 1 || isFinishing()) return;
        if (!hasAccess()) { deny(); return; }
        if (result != Activity.RESULT_OK || data == null || data.getData() == null) { finish(); return; }
        model.start(data.getData());
    }

    private void render(SubjectCsvImportViewModel.State state) {
        if (isFinishing() || isDestroyed() || state == null) return;
        if (state.preview == null && state.result == null && state.error == null) {
            if (progress == null) {
                progress = new ProgressDialog(this);
                progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
                progress.setCancelable(false);
                progress.show();
            }
            progress.setMessage(getString(R.string.csv_import_processing));
            progress.setIndeterminate(state.total == 0);
            if (state.total > 0) { progress.setMax(state.total); progress.setProgress(state.processed); }
            return;
        }
        dismissProgress();
        if (state.error != null) {
            AppNotice.makeText(this, state.error, Toast.LENGTH_LONG).show(); finish(); return;
        }
        if (dialog != null && dialog.isShowing()) return;
        if (state.result != null) {
            dialog = new AlertDialog.Builder(this).setTitle(R.string.subject_csv_result)
                    .setMessage(state.result.summary()).setPositiveButton(android.R.string.ok, (d, w) -> finish())
                    .setOnCancelListener(d -> finish()).show();
            return;
        }
        if (!hasAccess()) { deny(); return; }
        SubjectCsvImport.Plan preview = state.preview;
        SubjectCsvImport.Entry pending = preview.pendingChoice();
        if (pending != null) {
            dialog = new AlertDialog.Builder(this).setTitle(R.string.subject_csv_assignment_title)
                    .setMessage(getString(R.string.subject_csv_assignment_choice, pending.row.line))
                    .setPositiveButton(R.string.subject_csv_assign_self, (d, w) -> choose(pending, true))
                    .setNegativeButton(R.string.subject_csv_skip, (d, w) -> choose(pending, false))
                    .setOnCancelListener(d -> finish()).show();
            return;
        }
        StringBuilder text = new StringBuilder(getString(R.string.csv_preview_counts, preview.ready(), preview.invalid))
                .append('\n').append(getString(R.string.subject_csv_skipped_counts, preview.existing, preview.skipped()))
                .append("\n\n").append(getString(R.string.subject_csv_policy));
        int shown = 0;
        for (SubjectCsvImport.Entry entry : preview.entries) {
            if (!entry.skipped() && shown++ < 20)
                text.append('\n').append(getString(R.string.csv_preview_valid_row, entry.row.line));
        }
        for (int i = 0; i < Math.min(20, preview.errors.size()); i++) text.append('\n').append(preview.errors.get(i));
        for (int i = 0; i < Math.min(20, preview.warnings.size()); i++) text.append('\n').append(preview.warnings.get(i));
        if (preview.ready() > 20 || preview.errors.size() > 20 || preview.warnings.size() > 20)
            text.append('\n').append(getString(R.string.csv_preview_truncated));
        AlertDialog.Builder builder = new AlertDialog.Builder(this).setTitle(R.string.csv_preview_title)
                .setMessage(text).setOnCancelListener(d -> finish());
        if (preview.ready() == 0) builder.setPositiveButton(R.string.csv_preview_close, (d, w) -> finish());
        else builder.setNegativeButton(R.string.csv_preview_cancel, (d, w) -> finish())
                .setPositiveButton(R.string.csv_preview_confirm, (d, w) -> {
                    dialog = null;
                    if (!hasAccess()) { deny(); return; }
                    model.confirm();
                });
        dialog = builder.show();
    }

    private void choose(SubjectCsvImport.Entry entry, boolean assignSelf) {
        // Dismiss before notifying observers: the next choice/preview may render synchronously.
        if (dialog != null) { dialog.dismiss(); dialog = null; }
        if (!hasAccess()) { deny(); return; }
        model.choose(entry, assignSelf);
    }
    @Override protected void onSaveInstanceState(Bundle saved) {
        saved.putBundle(IDENTITY, identity);
        saved.putBoolean("import_started", model != null && model.started);
        super.onSaveInstanceState(saved);
    }
    private void dismissProgress() {
        if (progress != null) { progress.dismiss(); progress = null; }
    }
    @Override protected void onDestroy() {
        dismissProgress();
        if (dialog != null) dialog.dismiss();
        super.onDestroy();
    }
}
