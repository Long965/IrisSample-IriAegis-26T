package com.iritech.irissample;

import android.os.Bundle;
import android.view.WindowManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Read-only, device-local evidence; deliberately separate from server audit. */
public class LocalAuditActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 50;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private ExistingStudentEnrollmentRepository identity;
    private Bundle captured;
    private ArrayAdapter<String> adapter;
    private TextView status, description;
    private Button previous, next;
    private int offset, serial;
    private boolean foreground;
    private boolean mutations;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        captured = saved == null ? ExistingStudentEnrollmentRepository.identity(this)
                : saved.getBundle("local_audit_identity");
        if (captured == null) { finish(); return; }
        identity = new ExistingStudentEnrollmentRepository(this, null, captured);
        if (!authorized()) { finish(); return; }
        offset = saved == null ? 0 : Math.max(0, saved.getInt("local_audit_offset"));
        mutations = saved != null && saved.getBoolean("local_audit_mutations");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        root.setPadding(padding, padding, padding, padding);
        description = new TextView(this);
        description.setText(mutations ? R.string.local_mutation_description : R.string.local_audit_description);
        root.addView(description);
        LinearLayout modes = new LinearLayout(this);
        Button transfers = new Button(this); transfers.setTag("transferAuditMode");
        transfers.setText(R.string.local_audit_transfers);
        Button changes = new Button(this); changes.setTag("mutationAuditMode");
        changes.setText(R.string.local_audit_mutations);
        modes.addView(transfers, new LinearLayout.LayoutParams(0, -2, 1));
        modes.addView(changes, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(modes);
        status = new TextView(this); status.setId(R.id.localAuditStatus); root.addView(status);
        ListView list = new ListView(this); list.setId(R.id.localAuditRows);
        adapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_1, new ArrayList<>());
        list.setAdapter(adapter);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout navigation = new LinearLayout(this);
        previous = new Button(this); previous.setId(R.id.localAuditPrevious);
        previous.setText(R.string.local_audit_previous);
        next = new Button(this); next.setId(R.id.localAuditNext);
        next.setText(R.string.local_audit_next);
        navigation.addView(previous); navigation.addView(next); root.addView(navigation);
        previous.setOnClickListener(v -> { offset = Math.max(0, offset - PAGE_SIZE); load(); });
        next.setOnClickListener(v -> {
            if (offset <= Integer.MAX_VALUE - PAGE_SIZE) { offset += PAGE_SIZE; load(); }
        });
        transfers.setOnClickListener(v -> selectMode(false));
        changes.setOnClickListener(v -> selectMode(true));
        setContentView(root);
        setTitle(R.string.local_audit_title);
    }

    private void selectMode(boolean value) {
        mutations = value; offset = 0;
        description.setText(value ? R.string.local_mutation_description : R.string.local_audit_description);
        load();
    }

    private boolean authorized() {
        return identity != null && identity.sameIdentity()
                && AccessPolicy.can(DatabaseHelper.getInstance(this), AccessPolicy.Action.BACKUP, null);
    }

    private void load() {
        final int request = ++serial, page = offset;
        final boolean mutationPage = mutations;
        adapter.clear(); previous.setEnabled(false); next.setEnabled(false);
        if (!authorized()) { finish(); return; }
        status.setText(R.string.local_audit_loading);
        worker.execute(() -> {
            List<String> rows = new ArrayList<>();
            SimpleDateFormat time = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss 'UTC'", Locale.US);
            time.setTimeZone(TimeZone.getTimeZone("UTC"));
            try {
                synchronized (DatabaseWriteLock.class) {
                    if (!authorized()) throw new SecurityException();
                    if (mutationPage) {
                        for (TransactionalOperationAudit.Row row : TransactionalOperationAudit.read(this, page, PAGE_SIZE + 1))
                            rows.add(getString(R.string.local_mutation_row, time.format(new Date(row.timestamp)),
                                    row.actorId, row.action, row.result, row.eventId, row.targetId,
                                    row.subjectId == null ? "—" : row.subjectId));
                    } else {
                        try (LocalOperationAudit audit = new LocalOperationAudit(this)) {
                            for (LocalOperationAudit.Row row : audit.read(page, PAGE_SIZE + 1))
                                rows.add(getString(R.string.local_audit_row, time.format(new Date(row.timestamp)),
                                        row.actorId, row.action, row.result, row.operationId, row.targetType, row.targetId));
                        }
                    }
                }
            } catch (RuntimeException unavailable) {
                runOnUiThread(() -> {
                    if (!foreground || request != serial || isFinishing() || isDestroyed()) return;
                    if (!authorized()) { adapter.clear(); finish(); return; }
                    status.setText(R.string.local_audit_unavailable);
                });
                return;
            }
            final List<String> result = rows;
            runOnUiThread(() -> {
                if (!foreground || request != serial || isFinishing() || isDestroyed()) return;
                if (!authorized()) { adapter.clear(); finish(); return; }
                for (int i = 0; i < Math.min(PAGE_SIZE, result.size()); i++) {
                    adapter.add(result.get(i));
                }
                status.setText(getString(R.string.local_audit_page, page / PAGE_SIZE + 1, adapter.getCount()));
                previous.setEnabled(page > 0);
                next.setEnabled(result.size() > PAGE_SIZE && page <= Integer.MAX_VALUE - PAGE_SIZE);
            });
        });
    }

    @Override protected void onResume() {
        super.onResume(); foreground = true;
        if (adapter != null) load();
    }
    @Override protected void onStop() {
        foreground = false; serial++;
        if (adapter != null) adapter.clear();
        if (status != null) status.setText("");
        super.onStop();
    }
    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBundle("local_audit_identity", captured);
        state.putInt("local_audit_offset", offset);
        state.putBoolean("local_audit_mutations", mutations);
        super.onSaveInstanceState(state);
    }
    @Override protected void onDestroy() { serial++; worker.shutdownNow(); super.onDestroy(); }
}
