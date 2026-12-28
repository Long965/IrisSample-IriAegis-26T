package com.iritech.irissample;

import android.app.Application;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.util.ArrayList;
import android.net.Uri;
import android.os.Bundle;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** One in-memory preview and commit, retained across Activity recreation. */
public final class TeacherCsvImportViewModel extends ViewModel {
    static final class State {
        final TeacherCsvParser.Result preview;
        final TeacherCsvImport.Result result;
        final String error;
        final int processed, total;
        State(TeacherCsvParser.Result preview, TeacherCsvImport.Result result, String error,
              int processed, int total) {
            this.preview = preview; this.result = result; this.error = error;
            this.processed = processed; this.total = total;
        }
    }
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private Application app;
    private Bundle identity;
    private volatile boolean cancelled;
    boolean started;
    private boolean committing;
    private TeacherCsvParser.Result parsed;

    void initialize(Application application, Bundle originalIdentity) {
        if (app != null) return;
        app = application;
        identity = originalIdentity == null ? null : new Bundle(originalIdentity);
    }
    boolean allowed() {
        try { return !cancelled && app != null && identity != null
                && new ExistingStudentEnrollmentRepository(app, null, identity).sameIdentity()
                && AccessPolicy.can(DatabaseHelper.getInstance(app), AccessPolicy.Action.ADMIN_MANAGE, null);
        } catch (RuntimeException unavailable) { return false; }
    }
    LiveData<State> state() { return state; }

    void start(Uri uri) {
        if (started || cancelled) return;
        started = true;
        state.setValue(new State(null, null, null, 0, 0));
        worker.execute(() -> {
            try {
                if (!allowed()) throw new IllegalStateException(TeacherCsvImport.PERMISSION_CHANGED);
                try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalArgumentException();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        parsed = TeacherCsvParser.parse(reader);
                    }
                }
                TeacherCsvImport.validateExisting(parsed, DatabaseHelper.getInstance(app), this::allowed);
                if (!allowed()) throw new IllegalStateException(TeacherCsvImport.PERMISSION_CHANGED);
                state.postValue(new State(parsed, null, null, 0, 0));
            } catch (Exception failure) {
                parsed = null;
                String message = failure.getMessage();
                String safe = TeacherCsvParser.INVALID_HEADER.equals(message)
                        || TeacherCsvImport.PERMISSION_CHANGED.equals(message) ? message
                        : UserErrorMessages.from(failure, app.getString(R.string.teacher_csv_failure));
                state.postValue(new State(null, null, safe, 0, 0));
            } finally {
                if (cancelled) { parsed = null; state.postValue(null); }
            }
        });
    }

    void confirm() {
        State current = state.getValue();
        if (cancelled || committing || current == null || current.preview == null
                || parsed == null || parsed.rows.isEmpty()) return;
        committing = true;
        state.setValue(new State(null, null, null, 0, parsed.rows.size()));
        worker.execute(() -> {
            try {
                ArrayList<TeacherCsvParser.Row> inserted = new ArrayList<>();
                DatabaseHelper db = DatabaseHelper.getInstance(app);
                TeacherCsvImport.Result outcome = TeacherCsvImport.save(parsed, db,
                        this::allowed, (done, total) -> state.postValue(new State(null, null, null, done, total)),
                        inserted::add);
                // One sync for the batch. Never announce local-only, rejected or unsent rows.
                if (outcome.added > 0 && allowed() && new AndroidSyncPrefs(app).isServerMode()) {
                    try {
                        boolean synced = SyncWorkScheduler.syncNow(app).isSuccess();
                        int notified = TeacherCsvImport.notifySynced(inserted, db, synced, this::allowed,
                                row -> EmailService.sendAccountNotification(app, "account_created", row.email,
                                        row.name, row.code.isEmpty() ? "" : "Mã giảng viên: " + row.code));
                        if (notified < outcome.added) {
                            outcome.errors.add("Chưa gửi thông báo cho " + (outcome.added - notified)
                                    + " tài khoản chưa xác nhận đồng bộ.");
                            if (allowed()) SyncWorkScheduler.triggerSyncIfServerMode(app);
                        }
                    } catch (RuntimeException error) {
                        outcome.errors.add("Chưa xác nhận đồng bộ. Hãy kiểm tra lại trước khi thông báo tài khoản.");
                        try { if (allowed()) SyncWorkScheduler.triggerSyncIfServerMode(app); }
                        catch (RuntimeException ignored) { }
                    }
                }
                state.postValue(new State(null, outcome, null, 0, 0));
            } catch (RuntimeException failure) {
                state.postValue(new State(null, null, app.getString(R.string.teacher_csv_interrupted), 0, 0));
            } finally {
                parsed = null;
                if (cancelled) state.postValue(null);
            }
        });
    }

    @Override protected void onCleared() {
        cancelled = true;
        // Queue cleanup behind any row currently being committed; never mutate its input concurrently.
        worker.execute(() -> parsed = null);
        worker.shutdown();
        state.setValue(null);
    }
}
