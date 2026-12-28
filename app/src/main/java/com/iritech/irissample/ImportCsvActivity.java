package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.widget.ProgressBar;
import android.widget.Toast;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import java.util.concurrent.ExecutorService;

public class ImportCsvActivity extends AppCompatActivity {
    private static final int REQUEST_CODE_PICK_CSV = 1;
    private ExecutorService worker;
    private CsvImportViewModel model;
    private android.app.AlertDialog resultDialog;
    private String subjectId;
    private String currentUserEmail;
    private androidx.appcompat.app.AlertDialog progressDialog;
    private ProgressBar progress;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        subjectId = getIntent().getStringExtra("subject_id");
        currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        if (!canImportStudents()) {
            AppNotice.makeText(this, "Bạn không có quyền nhập sinh viên", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        model = new androidx.lifecycle.ViewModelProvider(this).get(CsvImportViewModel.class);
        worker = model.worker;
        if (state != null && state.getBoolean("import_started") && !model.started) {
            // Process death interrupts the worker. Never silently replay a partial import.
            AppNotice.makeText(this, "Nhập CSV bị gián đoạn. Hãy kiểm tra danh sách trước khi nhập lại.", Toast.LENGTH_LONG).show();
            setResult(RESULT_OK);
            finish();
            return;
        }
        model.state().observe(this, this::showResult);
        if (model.started && model.state().getValue() == null) showProgress();
        if (state == null && !model.started) {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*");
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(intent, REQUEST_CODE_PICK_CSV);
        }
    }

    @Override protected void onActivityResult(int request, int result, @Nullable Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_CODE_PICK_CSV) return;
        if (result != Activity.RESULT_OK || data == null || data.getData() == null
                || !canImportStudents()) {
            finish();
            return;
        }
        Uri uri = data.getData();
        showProgress();
        model.start(this, uri, subjectId, currentUserEmail);
    }

    private void showProgress() {
        if (progress != null || isFinishing()) return;
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setIndeterminate(true);
        int gutter = getResources().getDimensionPixelSize(R.dimen.ui_gutter);
        progress.setPadding(gutter, 0, gutter, gutter);
        progressDialog = new androidx.appcompat.app.AlertDialog.Builder(this)
                .setMessage(R.string.csv_import_processing)
                .setView(progress)
                .setCancelable(false)
                .show();
    }

    private void showResult(CsvImportViewModel.State state) {
        if (isDestroyed() || isFinishing()) return;
        if (state == null) { showProgress(); return; }
        if (state.total > 0) {
            showProgress();
            progress.setIndeterminate(false);
            progress.setMax(state.total);
            progress.setProgress(state.completed);
            progressDialog.setMessage(getString(R.string.csv_import_processing)
                    + " " + state.completed + "/" + state.total);
            return;
        }
        dismissProgress();
        if (state.error != null) {
            AppNotice.makeText(this, state.error, Toast.LENGTH_LONG).show();
            setResult(RESULT_OK); // Refresh any rows committed before an interruption.
            finish();
            return;
        }
        if (resultDialog != null && resultDialog.isShowing()) return;
        if (state.preview != null) {
            showPreview(state.preview);
            return;
        }
        resultDialog = new android.app.AlertDialog.Builder(this).setTitle("Kết quả nhập CSV")
                .setMessage(state.result.summary()).setPositiveButton("OK", (dialog, which) -> finishImport(state.result))
                .setOnCancelListener(dialog -> finishImport(state.result)).show();
    }

    private void showPreview(StudentCsvParser.Result preview) {
        StringBuilder message = new StringBuilder(getString(R.string.csv_preview_counts,
                preview.students.size(), preview.skipped));
        message.append("\n\n").append(getString(subjectId == null || subjectId.isEmpty()
                ? R.string.csv_preview_global_policy : R.string.csv_preview_course_policy));
        int shown = 0;
        for (int line : preview.lineNumbers) {
            if (shown++ >= 20) break;
            message.append('\n').append(getString(R.string.csv_preview_valid_row, line));
        }
        shown = 0;
        for (String error : preview.errors) {
            if (shown++ >= 20) break;
            message.append('\n').append(error);
        }
        if (preview.lineNumbers.size() > 20 || preview.errors.size() > 20)
            message.append('\n').append(getString(R.string.csv_preview_truncated));
        android.app.AlertDialog.Builder builder = new android.app.AlertDialog.Builder(this)
                .setTitle(R.string.csv_preview_title).setMessage(message)
                .setOnCancelListener(dialog -> finish());
        if (preview.students.isEmpty()) {
            builder.setPositiveButton(R.string.csv_preview_close, (dialog, which) -> finish());
        } else {
            builder.setNegativeButton(R.string.csv_preview_cancel, (dialog, which) -> finish())
                    .setPositiveButton(R.string.csv_preview_confirm, (dialog, which) -> {
                        // AlertDialog dismisses after this callback; release it before LiveData updates.
                        resultDialog = null;
                        model.confirm(this);
                    });
        }
        resultDialog = builder.show();
    }

    private void finishImport(StudentImport.Result result) {
        if (result.added + result.existing > 0) setResult(RESULT_OK);
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBoolean("import_started", model != null && model.started);
        super.onSaveInstanceState(state);
    }

    private boolean canImportStudents() {
        return AccessPolicy.matchesIntentEmail(getIntent())
                && AccessPolicy.can(DatabaseHelper.getInstance(this), AccessPolicy.Action.STUDENT_IMPORT, subjectId);
    }

    private void dismissProgress() {
        if (progressDialog != null) {
            progressDialog.dismiss();
            progressDialog = null;
            progress = null;
        }
    }

    @Override protected void onDestroy() {
        dismissProgress();
        if (resultDialog != null) resultDialog.dismiss();
        super.onDestroy();
    }
}
