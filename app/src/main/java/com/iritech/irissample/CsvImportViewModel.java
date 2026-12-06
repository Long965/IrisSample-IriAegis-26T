package com.iritech.irissample;

import android.content.Context;
import android.net.Uri;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.iritech.irissample.database.face.FaceRepository;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Owns one import across configuration changes without retaining an Activity. */
public final class CsvImportViewModel extends ViewModel {
    static final class State {
        final StudentImport.Result result;
        final StudentCsvParser.Result preview;
        final String error;
        final int completed, total;
        State(StudentImport.Result result, StudentCsvParser.Result preview, String error) {
            this.result = result; this.preview = preview; this.error = error;
            this.completed = 0; this.total = 0;
        }
        State(int completed, int total) {
            this.result = null; this.preview = null; this.error = null;
            this.completed = completed; this.total = total;
        }
    }
    final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private volatile boolean cancelled;
    boolean started;
    private boolean committing;
    private StudentCsvParser.Result parsed;
    private StudentImport.Permission permission;
    private String targetSubject;
    LiveData<State> state() { return state; }

    void start(Context context, Uri uri, String subject, String email) {
        if (started) return;
        started = true;
        targetSubject = subject;
        Context app = context.getApplicationContext();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(app);
        String server = prefs.getServerUrl();
        String account = prefs.getServerAccountId();
        String scope = prefs.getScopeSignature();
        boolean serverMode = prefs.isServerMode();
        long generation = prefs.getSessionGeneration();
        permission = () -> !cancelled && Objects.equals(email, AccessPolicy.email())
                && generation == prefs.getSessionGeneration()
                && serverMode == prefs.isServerMode() && Objects.equals(server, prefs.getServerUrl())
                && Objects.equals(account, prefs.getServerAccountId()) && Objects.equals(scope, prefs.getScopeSignature())
                && !prefs.isScopeInvalid() && !prefs.isAccountTransitionPending()
                && AccessPolicy.can(DatabaseHelper.getInstance(app), AccessPolicy.Action.STUDENT_IMPORT, subject);
        worker.execute(() -> {
            try (InputStream in = app.getContentResolver().openInputStream(uri)) {
                if (in == null) throw new IllegalArgumentException("Không thể mở file CSV");
                if (!permission.allowed()) throw new IllegalStateException("Quyền nhập CSV đã thay đổi. Vui lòng mở lại màn hình.");
                try (BufferedReader reader = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
                    parsed = StudentCsvParser.parse(reader);
                    if (!permission.allowed()) throw new IllegalStateException();
                    state.postValue(new State(null, parsed, null));
                }
            } catch (Exception error) {
                state.postValue(new State(null, null, UserErrorMessages.from(error,
                        "Không thể nhập dữ liệu CSV. Vui lòng kiểm tra file và thử lại.")));
            }
        });
    }

    /** Consumes exactly the in-memory preview; never rereads a mutable document on confirmation. */
    void confirm(Context context) {
        State current = state.getValue();
        if (cancelled || committing || current == null || current.preview == null
                || parsed == null || parsed.students.isEmpty()) return;
        committing = true;
        state.setValue(new State(0, parsed.students.size()));
        Context app = context.getApplicationContext();
        worker.execute(() -> {
            try {
                if (!permission.allowed()) throw new IllegalStateException();
                StudentImport.Result outcome = StudentImport.save(parsed,
                        FaceRepository.getInstance(app), targetSubject, permission,
                        (completed, total) -> state.postValue(new State(completed, total)));
                if (outcome.added + outcome.existing > 0 && permission.allowed())
                    com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(app);
                state.postValue(new State(outcome, null, null));
            } catch (Exception error) {
                state.postValue(new State(null, null,
                        app.getString(R.string.csv_import_permission_changed)));
            } finally {
                parsed = null;
            }
        });
    }

    @Override protected void onCleared() { cancelled = true; worker.shutdown(); }
}
