package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.text.InputFilter;
import android.view.WindowManager;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Read-only online audit directory, bound to the opening Super Admin session. */
public class AuditLogActivity extends AppCompatActivity {
    private static final String[] KEYS = {"actor_type", "actor_id", "action", "target_type", "target_id", "result", "request_id", "date_from", "date_to"};
    private static final int[] LABELS = {R.string.audit_actor_type, R.string.audit_actor_id, R.string.audit_action,
            R.string.audit_target_type, R.string.audit_target_id, R.string.audit_result, R.string.audit_request,
            R.string.audit_from, R.string.audit_to};
    private Bundle identity;
    private AdminStatusRepository repository;
    private final Map<String, EditText> inputs = new LinkedHashMap<>();
    private final Map<String, String> filters = new LinkedHashMap<>();
    private LinearLayout rows;
    private TextView message;
    private Button reload, previous, next, filterToggle;
    private LinearLayout filterFields;
    private int offset, total, count, serial;
    private boolean busy, known, destroyed;
    private Call<?> pending;
    private AlertDialog detailDialog;
    private Call<AdminStatusRepository.AuditDetail> detailCall;
    private int detailSerial;

    private void clearDetail() {
        detailSerial++;
        if (detailCall != null) detailCall.cancel();
        detailCall = null;
        AlertDialog previousDialog = detailDialog;
        detailDialog = null;
        if (previousDialog != null) previousDialog.dismiss();
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        identity = saved == null ? getIntent().getBundleExtra("identity") : saved.getBundle("identity");
        if (identity == null) { finish(); return; }
        try { repository = createRepository(identity); }
        catch (RuntimeException invalid) { finish(); return; }
        if (!allowed()) return;
        LinearLayout content = FeatureUi.screen(this, getString(R.string.audit_title));
        FeatureUi.text(content, getString(R.string.audit_help));
        filterToggle = FeatureUi.button(content, getString(R.string.feature_audit_filters));
        filterToggle.setTag("audit-filter-toggle");
        filterFields = new LinearLayout(this);
        filterFields.setTag("audit-filter-fields");
        filterFields.setOrientation(LinearLayout.VERTICAL);
        content.addView(filterFields);
        filterFields.setVisibility(saved != null && saved.getBoolean("filters_expanded")
                ? android.view.View.VISIBLE : android.view.View.GONE);
        filterToggle.setOnClickListener(v -> {
            filterFields.setVisibility(filterFields.getVisibility() == android.view.View.VISIBLE
                    ? android.view.View.GONE : android.view.View.VISIBLE);
            updateFilterToggle();
        });
        Bundle applied = saved == null ? null : saved.getBundle("filters");
        Bundle drafts = saved == null ? null : saved.getBundle("drafts");
        for (int i = 0; i < KEYS.length; i++) {
            String key = KEYS[i];
            TextView label = new TextView(this); label.setText(LABELS[i]); FeatureUi.label(label); filterFields.addView(label);
            EditText input = new EditText(this); input.setSingleLine(true); input.setSaveEnabled(false);
            input.setId(android.view.View.generateViewId()); label.setLabelFor(input.getId());
            input.setTag(key); input.setHint(LABELS[i]);
            input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(255)});
            FeatureUi.input(input); filterFields.addView(input); inputs.put(key, input);
            if (applied != null && applied.containsKey(key)) filters.put(key, applied.getString(key));
            if (drafts != null) input.setText(drafts.getString(key, ""));
        }
        updateFilterToggle();
        reload = button(content, R.string.admin_status_reload, R.id.auditReload);
        FeatureUi.primary(reload);
        message = FeatureUi.text(content, ""); message.setId(R.id.auditMessage); FeatureUi.status(message);
        message.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        previous = button(content, R.string.admin_status_previous, R.id.auditPrevious);
        next = button(content, R.string.admin_status_next, R.id.auditNext);
        FeatureUi.pair(content, previous, next);
        rows = new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL); rows.setId(R.id.auditRows);
        rows.setSaveEnabled(false); content.addView(rows);
        offset = saved == null ? 0 : Math.max(0, saved.getInt("offset"));
        reload.setOnClickListener(v -> {
            filters.clear();
            for (Map.Entry<String, EditText> input : inputs.entrySet()) {
                String value = input.getValue().getText().toString();
                if (!value.isEmpty()) filters.put(input.getKey(), value);
            }
            updateFilterToggle();
            offset = 0; load();
        });
        previous.setOnClickListener(v -> { if (!busy && known && offset > 0) { offset = Math.max(0, offset - 100); load(); } });
        next.setOnClickListener(v -> { if (!busy && known && count > 0 && (long)offset + count < total) { offset += count; load(); } });
        load();
    }
    private void updateFilterToggle() {
        filterToggle.setText(getString(filterFields.getVisibility() == android.view.View.VISIBLE
                ? R.string.feature_audit_filters_hide_count : R.string.feature_audit_filters_count, filters.size()));
    }

    private Button button(LinearLayout parent, int label, int id) {
        Button button = FeatureUi.button(parent, getString(label)); button.setId(id); return button;
    }
    private boolean allowed() {
        if (destroyed || isFinishing()) return false;
        if (repository != null && repository.authorized()) return true;
        if (pending != null) pending.cancel();
        clearDetail();
        if (rows != null) rows.removeAllViews();
        finish(); return false;
    }
    private void controls() {
        reload.setEnabled(!busy); filterToggle.setEnabled(!busy);
        for (EditText input : inputs.values()) input.setEnabled(!busy);
        previous.setEnabled(!busy && known && offset > 0);
        next.setEnabled(!busy && known && count > 0 && (long)offset + count < total);
    }
    private void unknown() {
        busy = false; known = false; pending = null; rows.removeAllViews();
        message.setText(R.string.audit_unknown); controls();
    }
    private void load() {
        if (busy || !allowed()) return;
        clearDetail();
        Call<AdminStatusRepository.AuditDirectory> call;
        try { call = repository.audit(filters, offset); }
        catch (IllegalArgumentException invalid) { unknown(); return; }
        busy = true; known = false; rows.removeAllViews(); controls(); message.setText(R.string.audit_loading);
        int request = ++serial; pending = call;
        call.enqueue(new Callback<AdminStatusRepository.AuditDirectory>() {
            @Override public void onResponse(Call<AdminStatusRepository.AuditDirectory> call, Response<AdminStatusRepository.AuditDirectory> response) {
                if (request != serial || !allowed()) return;
                if (response.code() == 401 || response.code() == 403) { rows.removeAllViews(); finish(); return; }
                AdminStatusRepository.AuditDirectory value = response.body();
                if (!response.isSuccessful() || !valid(value)) { unknown(); return; }
                busy = false; known = true; pending = null; total = value.total; count = value.count;
                if (value.items.isEmpty()) FeatureUi.text(rows, getString(R.string.feature_empty_audit));
                for (AdminStatusRepository.AuditEvent event : value.items) {
                    TextView row = new TextView(AuditLogActivity.this); row.setSaveEnabled(false);
                    row.setText(getString(R.string.audit_row, event.occurred_at, event.actor_type, event.actor_id,
                            event.action, event.target_type, event.target_id, event.result, event.request_id));
                    row.setTextSize(15); row.setLineSpacing(FeatureUi.dp(AuditLogActivity.this, 4), 1);
                    FeatureUi.card(row); rows.addView(row);
                    row.setOnClickListener(v -> showDetail(event));
                }
                message.setText(getString(R.string.audit_count, count == 0 ? 0 : offset + 1, offset + count, total)); controls();
            }
            @Override public void onFailure(Call<AdminStatusRepository.AuditDirectory> call, Throwable error) {
                if (request == serial && allowed()) unknown();
            }
        });
    }
    private void showDetail(AdminStatusRepository.AuditEvent event) {
        if (!allowed()) return;
        clearDetail();
        final int request = detailSerial;
        detailDialog = new AlertDialog.Builder(this).setTitle(R.string.audit_detail_title)
                .setMessage(R.string.audit_loading).setPositiveButton(android.R.string.ok, null).create();
        detailDialog.setOnDismissListener(dialog -> {
            // Android may deliver dismissal after a replacement dialog has opened.
            if (detailDialog != dialog) return;
            detailSerial++;
            if (detailCall != null) detailCall.cancel();
            detailCall = null;
            detailDialog = null;
        });
        detailDialog.show();
        if (detailDialog.getWindow() != null)
            detailDialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        detailCall = repository.auditDetail(event.event_id);
        detailCall.enqueue(new Callback<AdminStatusRepository.AuditDetail>() {
            @Override public void onResponse(Call<AdminStatusRepository.AuditDetail> call,
                    Response<AdminStatusRepository.AuditDetail> response) {
                if (request != detailSerial || !allowed()) return;
                detailCall = null;
                if (response.code() == 401 || response.code() == 403) {
                    clearDetail(); rows.removeAllViews(); finish(); return;
                }
                AdminStatusRepository.AuditDetail value = response.body();
                String display = response.isSuccessful() ? detailText(event, value) : null;
                detailDialog.setMessage(display == null ? getString(R.string.audit_detail_unknown) : display);
            }
            @Override public void onFailure(Call<AdminStatusRepository.AuditDetail> call, Throwable error) {
                if (request == detailSerial && allowed()) {
                    detailCall = null; detailDialog.setMessage(getString(R.string.audit_detail_unknown));
                }
            }
        });
    }
    private String detailText(AdminStatusRepository.AuditEvent expected, AdminStatusRepository.AuditDetail value) {
        if (value == null || value.event == null) return null;
        AdminStatusRepository.AuditEvent event = value.event;
        if (!java.util.Objects.equals(expected.event_id, event.event_id)
                || !java.util.Objects.equals(expected.actor_type, event.actor_type)
                || !java.util.Objects.equals(expected.actor_id, event.actor_id)
                || !java.util.Objects.equals(expected.action, event.action)
                || !java.util.Objects.equals(expected.target_type, event.target_type)
                || !java.util.Objects.equals(expected.target_id, event.target_id)
                || !java.util.Objects.equals(expected.request_id, event.request_id)
                || !java.util.Objects.equals(expected.result, event.result)
                || !java.util.Objects.equals(expected.occurred_at, event.occurred_at)) return null;
        AdminStatusRepository.History h = value.detail;
        if (h == null) return getString(R.string.audit_detail_none);
        switch (event.target_type) {
            case "ADMIN_LIFECYCLE_EVENT":
                if (!text(h.admin_id, 255) || h.is_active == null || !text(h.reason, 500)) return null;
                return getString(R.string.audit_detail_admin, h.admin_id,
                        h.is_active ? getString(R.string.audit_enabled) : getString(R.string.audit_disabled), h.reason);
            case "SESSION_STATE_EVENT":
                if (!text(h.session_id, 36) || !text(h.from_state, 10) || !text(h.to_state, 10)
                        || h.version == null || h.version < 1) return null;
                return getString(R.string.audit_detail_state, h.session_id, h.from_state, h.to_state, h.version);
            case "SESSION_RESULT_EVENT":
                if (!text(h.session_id, 36) || !text(h.student_id, 255) || !text(h.reason, 1000)
                        || !text(h.after_status, 10) || !text(h.after_method, 10)
                        || h.version == null || h.version < 1
                        || (h.before_status != null && !text(h.before_status, 10))
                        || (h.before_method != null && !text(h.before_method, 10))) return null;
                return getString(R.string.audit_detail_result, h.session_id, h.student_id,
                        h.before_status == null ? "—" : h.before_status, h.before_method == null ? "—" : h.before_method,
                        h.after_status, h.after_method, h.version, h.reason);
            default: return null;
        }
    }
    private boolean valid(AdminStatusRepository.AuditDirectory value) {
        if (value == null || value.items == null || value.total == null || value.limit == null || value.offset == null
                || value.count == null || value.has_more == null || value.limit != 100 || value.offset != offset
                || value.count < 0 || value.count > 100 || value.count != value.items.size()
                || value.total < (long)offset + value.count || value.has_more != ((long)offset + value.count < value.total)
                || (value.has_more && value.count != 100)) return false;
        HashSet<String> ids = new HashSet<>();
        for (AdminStatusRepository.AuditEvent event : value.items) {
            if (event == null || !text(event.event_id, 36) || !ids.add(event.event_id)
                    || !text(event.request_id, 36) || !text(event.actor_type, 16) || !text(event.actor_id, 255)
                    || !text(event.action, 64) || !text(event.target_type, 32) || !text(event.target_id, 255)
                    || !text(event.result, 16) || !text(event.occurred_at, 40)) return false;
        }
        return true;
    }
    private static boolean text(String value, int max) {
        if (value == null || value.trim().isEmpty() || value.length() > max) return false;
        for (int i = 0; i < value.length(); i++) if (value.charAt(i) < 32 || value.charAt(i) == 127) return false;
        return true;
    }
    @Override protected void onResume() { super.onResume(); if (repository != null) allowed(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBundle("identity", identity); out.putInt("offset", offset);
        out.putBoolean("filters_expanded", filterFields != null
                && filterFields.getVisibility() == android.view.View.VISIBLE);
        Bundle applied = new Bundle(), drafts = new Bundle();
        for (Map.Entry<String, String> filter : filters.entrySet()) applied.putString(filter.getKey(), filter.getValue());
        for (Map.Entry<String, EditText> input : inputs.entrySet()) drafts.putString(input.getKey(), input.getValue().getText().toString());
        out.putBundle("filters", applied); out.putBundle("drafts", drafts); super.onSaveInstanceState(out);
    }
    @Override protected void onStop() { clearDetail(); super.onStop(); }
    @Override protected void onDestroy() { destroyed = true; serial++; clearDetail(); if (pending != null) pending.cancel(); super.onDestroy(); }
    protected AdminStatusRepository createRepository(Bundle identity) { return new AdminStatusRepository(this, identity); }
    static Intent intent(Context context) {
        return new Intent(context, AuditLogActivity.class).putExtra("identity", AttendanceSessionRepository.identity(context));
    }
}
