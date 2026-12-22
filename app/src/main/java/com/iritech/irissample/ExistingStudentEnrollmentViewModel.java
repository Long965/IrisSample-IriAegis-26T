package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Keeps one load/save through recreation without retaining a dialog or its Activity. */
public final class ExistingStudentEnrollmentViewModel extends ViewModel {
    static final class State {
        final List<ExistingStudentEnrollmentRepository.Row> rows;
        final boolean loading, saving, saved, failed;
        final int added;
        State(List<ExistingStudentEnrollmentRepository.Row> rows, boolean loading,
              boolean saving, boolean saved, boolean failed, int added) {
            this.rows = rows; this.loading = loading; this.saving = saving;
            this.saved = saved; this.failed = failed; this.added = added;
        }
    }

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private ExistingStudentEnrollmentRepository repository;
    private volatile boolean closed;
    ScheduleConflictGuard.Conflict businessError;
    LiveData<State> state() { return state; }

    void initialize(Context context, String subjectId, Bundle identity) {
        if (repository != null) return;
        repository = new ExistingStudentEnrollmentRepository(context, subjectId, identity);
        state.setValue(new State(Collections.emptyList(), true, false, false, false, 0));
        worker.execute(() -> {
            State next;
            try { next = new State(repository.load(), false, false, false, false, 0); }
            catch (Exception error) {
                next = new State(Collections.emptyList(), false, false, false, true, 0);
            }
            publish(next);
        });
    }

    boolean authorized() { return repository != null && repository.authorized(); }

    void save(List<String> selected) {
        State current = state.getValue();
        if (closed || current == null || current.loading || current.saving
                || current.saved || current.failed || selected.isEmpty()) return;
        businessError = null;
        List<String> ids = new java.util.ArrayList<>(selected);
        state.setValue(new State(current.rows, false, true, false, false, 0));
        worker.execute(() -> {
            State next;
            try {
                repository.save(ids);
                next = new State(Collections.emptyList(), false, false, true, false, ids.size());
            } catch (ScheduleConflictGuard.Conflict conflict) {
                businessError = conflict;
                next = new State(current.rows, false, false, false, false, 0);
            } catch (Exception error) {
                next = new State(Collections.emptyList(), false, false, false, true, 0);
            }
            publish(next);
        });
    }

    private void publish(State next) {
        main.post(() -> {
            if (!closed) state.setValue(authorized() ? next
                    : new State(Collections.emptyList(), false, false, false, true, 0));
        });
    }

    @Override protected void onCleared() {
        closed = true;
        worker.shutdown();
        main.removeCallbacksAndMessages(null);
    }
}
