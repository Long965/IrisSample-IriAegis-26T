package com.iritech.irissample;

import android.content.Context;
import android.app.Application;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Retains only the selected IDs across rotation; never stores roster data in an Intent/Bundle. */
public final class StudentRosterExportModel extends ViewModel {
    final MutableLiveData<Boolean> result = new MutableLiveData<>();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private StudentListRepository repository;
    private Application app;
    private String subject;
    private List<String> pending;
    private boolean running;
    private volatile boolean closed;

    void initialize(Context context, String subject) {
        if (repository != null) return;
        app = (Application) context.getApplicationContext();
        this.subject = subject;
        repository = new StudentListRepository(app, subject,
                ExistingStudentEnrollmentRepository.identity(app));
    }

    boolean authorized() { return repository != null && repository.authorized(); }
    boolean busy() { return pending != null || running; }
    boolean prepare(List<String> ids) {
        if (closed || busy() || ids.isEmpty() || !authorized()
                || new HashSet<>(ids).size() != ids.size()) return false;
        pending = new ArrayList<>(ids);
        return true;
    }
    void cancelPicker() { pending = null; }
    void consumeResult() { result.setValue(null); }

    void export(Uri destination) {
        if (closed || pending == null || running) return;
        List<String> selected = pending;
        pending = null;
        running = true;
        worker.execute(() -> {
            boolean success = false;
            try {
                // Reload under the repository's identity/scope guard. Removed memberships or
                // students fail the entire selection before opening/truncating the destination.
                StudentListRepository.Snapshot snapshot = repository.load();
                Map<String, String> names = new HashMap<>();
                for (int i = 0; i < snapshot.ids.size(); i++) {
                    names.put(snapshot.ids.get(i), snapshot.names.get(i));
                }
                if (closed || !names.keySet().containsAll(selected) || !authorized()) return;
                CsvDocumentTransfer.write(app,
                        () -> app.getContentResolver().openOutputStream(destination, "wt"),
                        () -> !closed && authorized(), audit -> audit.beginRosterExport(repository), out -> {
                    out.write("\uFEFFstudent_id,full_name,subject_id\r\n".getBytes(StandardCharsets.UTF_8));
                    for (String id : selected) {
                        String row = CsvReportCells.join(",", id, names.get(id), subject);
                        out.write((row + "\r\n").getBytes(StandardCharsets.UTF_8));
                    }
                });
                success = true;
            } catch (Exception ignored) {
                // Provider failures may contain private paths or data. Use a fixed UI message.
            } finally {
                boolean completed = success;
                main.post(() -> {
                    running = false;
                    if (!closed) result.setValue(completed);
                });
            }
        });
    }

    @Override protected void onCleared() {
        closed = true;
        pending = null;
        worker.shutdown();
        main.removeCallbacksAndMessages(null);
    }
}
