package com.iritech.irissample;

import android.os.Bundle;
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
    private Button previous, next, transfers, changes;
    private int offset, serial;
    private boolean foreground;
    private boolean mutations;
    private LinearLayout navigation;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        captured = saved == null ? ExistingStudentEnrollmentRepository.identity(this)
                : saved.getBundle("local_audit_identity");
        if (captured == null) { finish(); return; }
        identity = new ExistingStudentEnrollmentRepository(this, null, captured);
        if (!authorized()) { finish(); return; }
        offset = saved == null ? 0 : Math.max(0, saved.getInt("local_audit_offset"));
        mutations = saved != null && saved.getBoolean("local_audit_mutations");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        FeatureUi.toolbar(this, root, getString(R.string.local_audit_title));
        root.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, R.color.colorBackground));
        int gutter = getResources().getDimensionPixelSize(R.dimen.ui_gutter);
        description = FeatureUi.text(root, getString(mutations
                ? R.string.local_mutation_description : R.string.local_audit_description));
        ((LinearLayout.LayoutParams) description.getLayoutParams()).setMargins(
                gutter, gutter, gutter, FeatureUi.dp(this, 12));
        transfers = new Button(this); transfers.setTag("transferAuditMode");
        transfers.setText(R.string.local_audit_transfers);
        changes = new Button(this); changes.setTag("mutationAuditMode");
        changes.setText(R.string.local_audit_mutations);
        root.addView(transfers); root.addView(changes);
        LinearLayout modes = FeatureUi.pair(root, transfers, changes);
        modes.setPadding(gutter, 0, gutter, 0);
        updateModes();
        status = FeatureUi.text(root, ""); status.setId(R.id.localAuditStatus); FeatureUi.status(status);
        ((LinearLayout.LayoutParams) status.getLayoutParams()).setMargins(
                gutter, 0, gutter, FeatureUi.dp(this, 12));
        status.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        ListView list = new ListView(this); list.setId(R.id.localAuditRows);
        adapter = new ArrayAdapter<>(this, R.layout.item_audit_entry, new ArrayList<>());
        list.setAdapter(adapter);
        list.setDivider(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
        list.setDividerHeight(FeatureUi.dp(this, 8));
        list.setBackgroundColor(androidx.core.content.ContextCompat.getColor(this, R.color.colorBackground));
        list.setPadding(gutter, 0, gutter, 0);
        list.setClipToPadding(false);
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        previous = new Button(this); previous.setId(R.id.localAuditPrevious);
        previous.setText(R.string.local_audit_previous);
        next = new Button(this); next.setId(R.id.localAuditNext);
        next.setText(R.string.local_audit_next);
        FeatureUi.styleButton(previous, false); FeatureUi.styleButton(next, false);
        root.addView(previous); root.addView(next);
        navigation = FeatureUi.pair(root, previous, next);
        navigation.setPadding(gutter, FeatureUi.dp(this, 8),
                gutter, FeatureUi.dp(this, 8));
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
        updateModes();
        description.setText(value ? R.string.local_mutation_description : R.string.local_audit_description);
        load();
    }

    private void updateModes() {
        FeatureUi.styleButton(transfers, !mutations);
        FeatureUi.styleButton(changes, mutations);
        int padding = getResources().getDimensionPixelSize(R.dimen.ui_spacing_sm);
        transfers.setPaddingRelative(padding, transfers.getPaddingTop(), padding, transfers.getPaddingBottom());
        changes.setPaddingRelative(padding, changes.getPaddingTop(), padding, changes.getPaddingBottom());
        transfers.setSelected(!mutations); changes.setSelected(mutations);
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
            SimpleDateFormat time = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.ROOT);
            time.setTimeZone(SmartSchedulePlanner.ZONE);
            try {
                synchronized (DatabaseWriteLock.class) {
                    if (!authorized()) throw new SecurityException();
                    if (mutationPage) {
                        for (TransactionalOperationAudit.Row row : TransactionalOperationAudit.read(this, page, PAGE_SIZE + 1))
                            rows.add(getString(R.string.local_mutation_row, time.format(new Date(row.timestamp)),
                                    row.actorId, AuditLabels.of(row.action), AuditLabels.of(row.result), row.eventId, row.targetId,
                                    row.subjectId == null ? "—" : row.subjectId));
                    } else {
                        try (LocalOperationAudit audit = new LocalOperationAudit(this)) {
                            for (LocalOperationAudit.Row row : audit.read(page, PAGE_SIZE + 1))
                                rows.add(getString(R.string.local_audit_row, time.format(new Date(row.timestamp)),
                                        row.actorId, AuditLabels.of(row.action), AuditLabels.of(row.result), row.operationId,
                                        AuditLabels.of(row.targetType), AuditLabels.of(row.targetId)));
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
                status.setText(page == 0 && result.isEmpty() ? getString(R.string.local_audit_empty)
                        : getString(R.string.local_audit_page, page / PAGE_SIZE + 1, adapter.getCount()));
                previous.setEnabled(page > 0);
                next.setEnabled(result.size() > PAGE_SIZE && page <= Integer.MAX_VALUE - PAGE_SIZE);
                navigation.setVisibility(previous.isEnabled() || next.isEnabled()
                        ? android.view.View.VISIBLE : android.view.View.GONE);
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
