package com.iritech.irissample;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Serial background snapshots; retains no Activity and drops revoked results. */
public final class DashboardViewModel extends ViewModel {
    private final MutableLiveData<DashboardRepository.Snapshot> state = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private DashboardRepository repository;
    private boolean running, pending;
    private volatile boolean closed;

    LiveData<DashboardRepository.Snapshot> state() { return state; }

    void initialize(Context context) {
        if (repository == null) repository = new DashboardRepository(context,
                ExistingStudentEnrollmentRepository.identity(context));
    }

    void refresh() {
        if (closed || repository == null) return;
        state.setValue(null);
        if (running) { pending = true; return; }
        running = true;
        worker.execute(() -> {
            DashboardRepository.Snapshot snapshot;
            try { snapshot = repository.load(); }
            catch (Exception error) { snapshot = null; }
            DashboardRepository.Snapshot result = snapshot;
            main.post(() -> {
                if (closed) return;
                running = false;
                state.setValue(repository.canPublish(result) ? result : null);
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
