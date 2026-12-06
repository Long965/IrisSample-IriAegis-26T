package com.iritech.irissample;

import android.app.Application;
import android.net.Uri;
import android.os.Bundle;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Retains write-free assignment choices and one confirmed commit across recreation. */
public final class SubjectCsvImportViewModel extends ViewModel {
    static final String ROLE = "subject_csv_role";
    static final class State {
        final SubjectCsvImport.Plan preview;
        final SubjectCsvImport.Result result;
        final String error;
        final int processed, total;
        State(SubjectCsvImport.Plan preview, SubjectCsvImport.Result result, String error, int processed, int total) {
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
    private SubjectCsvImport.Plan plan;

    void initialize(Application application, Bundle originalIdentity) {
        if (app != null) return;
        app = application;
        identity = originalIdentity == null ? null : new Bundle(originalIdentity);
    }
    boolean allowed() {
        try {
            DatabaseHelper db = app == null ? null : DatabaseHelper.getInstance(app);
            return !cancelled && identity != null && db != null
                    && new ExistingStudentEnrollmentRepository(app, null, identity).sameIdentity()
                    && AccessPolicy.can(db, AccessPolicy.Action.SUBJECT_CREATE, null)
                    && Objects.equals(identity.getString(ROLE), db.getAdminRole(AccessPolicy.email()));
        } catch (RuntimeException unavailable) { return false; }
    }
    LiveData<State> state() { return state; }

    void start(Uri uri) {
        if (started || cancelled) return;
        started = true;
        state.setValue(new State(null, null, null, 0, 0));
        worker.execute(() -> {
            try {
                if (!allowed()) throw new IllegalStateException(SubjectCsvImport.PERMISSION_CHANGED);
                SubjectCsvParser.Result parsed;
                try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                    if (in == null) throw new IllegalArgumentException();
                    try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                        parsed = SubjectCsvParser.parse(reader);
                    }
                }
                plan = SubjectCsvImport.prepare(parsed, DatabaseHelper.getInstance(app), this::allowed);
                if (!allowed()) throw new IllegalStateException(SubjectCsvImport.PERMISSION_CHANGED);
                state.postValue(new State(plan, null, null, 0, 0));
            } catch (Exception failure) {
                plan = null;
                String message = failure.getMessage();
                String safe = SubjectCsvParser.INVALID_HEADER.equals(message)
                        || SubjectCsvImport.PERMISSION_CHANGED.equals(message) ? message
                        : UserErrorMessages.from(failure, app.getString(R.string.subject_csv_failure));
                state.postValue(new State(null, null, safe, 0, 0));
            } finally {
                if (cancelled) { plan = null; state.postValue(null); }
            }
        });
    }

    void choose(SubjectCsvImport.Entry entry, boolean assignSelf) {
        if (cancelled || committing || plan == null) return;
        if (!allowed()) {
            state.setValue(new State(null, null, SubjectCsvImport.PERMISSION_CHANGED, 0, 0));
            return;
        }
        plan.choose(entry, assignSelf);
        state.setValue(new State(plan, null, null, 0, 0));
    }

    void confirm() {
        State current = state.getValue();
        if (cancelled || committing || current == null || current.preview == null || plan == null
                || plan.pendingChoice() != null || plan.ready() == 0) return;
        committing = true;
        state.setValue(new State(null, null, null, 0, plan.ready()));
        worker.execute(() -> {
            try {
                SubjectCsvImport.Result outcome = SubjectCsvImport.save(plan, DatabaseHelper.getInstance(app),
                        this::allowed, (done, total) -> state.postValue(new State(null, null, null, done, total)));
                if (outcome.added > 0 && allowed()) {
                    try { com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(app); }
                    catch (RuntimeException ignored) { }
                }
                state.postValue(new State(null, outcome, null, 0, 0));
            } catch (RuntimeException failure) {
                state.postValue(new State(null, null, app.getString(R.string.subject_csv_interrupted), 0, 0));
            } finally {
                plan = null;
                if (cancelled) state.postValue(null);
            }
        });
    }

    @Override protected void onCleared() {
        cancelled = true;
        worker.execute(() -> plan = null);
        worker.shutdown();
        state.setValue(null);
    }
}
