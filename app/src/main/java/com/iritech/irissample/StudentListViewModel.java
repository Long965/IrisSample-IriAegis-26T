package com.iritech.irissample;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serial, coalesced reloads survive rotation without retaining an Activity. */
public final class StudentListViewModel extends ViewModel {
    static final class State {
        final StudentListRepository.Snapshot data;
        final boolean failed;
        State(StudentListRepository.Snapshot data, boolean failed) { this.data = data; this.failed = failed; }
    }
    private final MutableLiveData<State> state = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private StudentListRepository repository;
    private boolean running, pending;
    private volatile boolean closed;
    LiveData<State> state() { return state; }

    void initialize(Context context, String subject) {
        if (repository != null) return;
        repository = new StudentListRepository(context, subject,
                ExistingStudentEnrollmentRepository.identity(context));
        refresh();
    }

    boolean loading() { return running; }
    boolean authorized() { return repository != null && repository.authorized(); }

    void refresh() {
        if (closed || repository == null) return;
        if (running) { pending = true; return; }
        running = true;
        worker.execute(() -> {
            State next;
            try { next = new State(repository.load(), false); }
            catch (Exception error) { next = new State(new StudentListRepository.Snapshot(), true); }
            State result = next;
            main.post(() -> {
                if (closed) return;
                running = false;
                state.setValue(authorized() ? result : new State(new StudentListRepository.Snapshot(), true));
                if (pending) { pending = false; refresh(); }
            });
        });
    }

    @Override protected void onCleared() {
        closed = true;
        worker.shutdown();
        main.removeCallbacksAndMessages(null);
    }
}
