package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.app.AlertDialog;
import android.view.WindowManager;
import android.text.InputFilter;
import android.widget.*;
import java.util.HashSet;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/** Server-authoritative account lifecycle management for Super Admin. */
public class AdminStatusActivity extends AppCompatActivity {
    private Bundle identity;
    private AdminStatusRepository repository;
    private EditText search;
    private LinearLayout rows;
    private TextView message;
    private Button reload, previous, next;
    private boolean busy, destroyed, known;
    private int offset, total, count, serial;
    private String query = "";
    private Call<?> pending;
    private AlertDialog dialog;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        identity = saved == null ? getIntent().getBundleExtra("identity") : saved.getBundle("identity");
        if (identity == null) { finish(); return; }
        try { repository = createRepository(identity); }
        catch (RuntimeException invalid) { finish(); return; }
        if (!allowed()) return;
        LinearLayout content = FeatureUi.screen(this, getString(R.string.admin_status_title));
        FeatureUi.text(content, getString(R.string.feature_admin_help));
        search = new EditText(this); search.setId(R.id.adminStatusSearch); search.setSingleLine(true);
        search.setHint(R.string.admin_status_search); search.setFilters(new InputFilter[]{new InputFilter.LengthFilter(255)});
        search.setSaveEnabled(false); FeatureUi.input(search); content.addView(search);
        reload = button(content, R.string.admin_status_reload); reload.setId(R.id.adminStatusReload);
        FeatureUi.primary(reload);
        message = FeatureUi.text(content, ""); message.setId(R.id.adminStatusMessage); FeatureUi.status(message);
        message.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
        previous = button(content, R.string.admin_status_previous);
        next = button(content, R.string.admin_status_next);
        FeatureUi.pair(content, previous, next);
        rows = new LinearLayout(this); rows.setOrientation(LinearLayout.VERTICAL); rows.setId(R.id.adminStatusRows); content.addView(rows);

        if (saved != null) { query = saved.getString("query", ""); offset = Math.max(0, saved.getInt("offset")); }
        search.setText(query);
        reload.setOnClickListener(v -> { query = search.getText().toString().trim(); offset = 0; load(); });
        previous.setOnClickListener(v -> { if (!busy && known && offset > 0) { offset = Math.max(0, offset - 100); load(); } });
        next.setOnClickListener(v -> { if (!busy && known && (long)offset + count < total) { offset += count; load(); } });
        load();
    }

    private Button button(LinearLayout parent, int label) {
        return FeatureUi.button(parent, getString(label));
    }
    private boolean allowed() {
        if (destroyed || isFinishing()) return false;
        if (repository != null && repository.authorized()) return true;
        if (dialog != null) dialog.dismiss();
        finish(); return false;
    }
    private void controls() {
        reload.setEnabled(!busy); search.setEnabled(!busy);
        previous.setEnabled(!busy && known && offset > 0);
        next.setEnabled(!busy && known && count > 0 && (long)offset + count < total);
    }
    private void unknown(int text) {
        busy = false; known = false; pending = null; rows.removeAllViews();
        message.setText(text); controls();
    }
    private void load() {
        if (busy || !allowed()) return;
        Call<AdminStatusRepository.Directory> call;
        try { call = repository.search(query.isEmpty() ? null : query, offset); }
        catch (IllegalArgumentException invalid) { unknown(R.string.admin_status_unknown); return; }
        busy = true; known = false; rows.removeAllViews(); controls(); message.setText(R.string.admin_status_loading);
        int request = ++serial; pending = call;
        call.enqueue(new Callback<AdminStatusRepository.Directory>() {
            @Override public void onResponse(Call<AdminStatusRepository.Directory> call, Response<AdminStatusRepository.Directory> response) {
                if (request != serial || !allowed()) return;
                if (response.code() == 401 || response.code() == 403) { finish(); return; }
                AdminStatusRepository.Directory value = response.body();
                if (!response.isSuccessful() || !valid(value)) { unknown(R.string.admin_status_unknown); return; }
                busy = false; pending = null; known = true; total = value.total; count = value.count;
                if (value.items.isEmpty()) FeatureUi.text(rows, getString(R.string.feature_empty_accounts));
                for (AdminStatusRepository.Admin admin : value.items) {
                    Button row = button(rows, admin.is_active ? R.string.admin_status_active : R.string.admin_status_inactive);
                    row.setText(admin.admin_id + "\n" + (admin.email == null ? "" : admin.email) + "\n" + admin.role + " — "
                            + getString(admin.is_active ? R.string.admin_status_active : R.string.admin_status_inactive));
                    row.setGravity(android.view.Gravity.START | android.view.Gravity.CENTER_VERTICAL);
                    row.setOnClickListener(v -> confirm(admin));
                }
                message.setText(getString(R.string.admin_status_count, count == 0 ? 0 : offset + 1, offset + count, total)); controls();
            }
            @Override public void onFailure(Call<AdminStatusRepository.Directory> call, Throwable error) {
                if (request == serial && allowed()) unknown(R.string.admin_status_unknown);
            }
        });
    }
    private boolean valid(AdminStatusRepository.Directory value) {
        if (value == null || value.items == null || value.total == null || value.count == null || value.offset == null
                || value.limit == null || value.limit != 100 || value.offset != offset || value.count < 0
                || value.count != value.items.size() || value.count > 100 || value.total < (long)offset + value.count) return false;
        HashSet<String> ids = new HashSet<>();
        for (AdminStatusRepository.Admin admin : value.items)
            if (admin == null || admin.admin_id == null || admin.admin_id.trim().isEmpty() || admin.admin_id.length() > 255
                    || admin.is_active == null || !("ADMIN".equals(admin.role) || "SUPER_ADMIN".equals(admin.role)) || !ids.add(admin.admin_id)) return false;
        return true;
    }
    private void confirm(AdminStatusRepository.Admin admin) {
        if (busy || !known || !allowed() || (dialog != null && dialog.isShowing())) return;
        EditText reason = new EditText(this); reason.setId(android.R.id.edit); reason.setSingleLine(true);
        FeatureUi.input(reason);
        reason.setHint(R.string.admin_status_reason); reason.setSaveEnabled(false);
        reason.setFilters(new InputFilter[]{new InputFilter.LengthFilter(500)});
        dialog = new AlertDialog.Builder(this)
                .setTitle(getString(admin.is_active ? R.string.admin_status_disable : R.string.admin_status_enable) + ": " + admin.admin_id)
                .setView(reason).setNegativeButton(R.string.admin_status_cancel, null)
                .setPositiveButton(R.string.admin_status_confirm, null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (!allowed() || busy) return;
            Call<AdminStatusRepository.Reply> call;
            try { call = repository.change(admin.admin_id, !admin.is_active, reason.getText().toString()); }
            catch (IllegalArgumentException invalid) { reason.setError(getString(R.string.admin_status_invalid_reason)); reason.requestFocus(); return; }
            reason.setText(""); dialog.dismiss(); write(call, admin.admin_id, !admin.is_active);
        }));
        dialog.show();
    }
    private void write(Call<AdminStatusRepository.Reply> call, String id, boolean active) {
        busy = true; known = false; rows.removeAllViews(); controls(); message.setText(R.string.admin_status_loading);
        int request = ++serial; pending = call;
        call.enqueue(new Callback<AdminStatusRepository.Reply>() {
            @Override public void onResponse(Call<AdminStatusRepository.Reply> call, Response<AdminStatusRepository.Reply> response) {
                if (request != serial || !allowed()) return;
                if (response.code() == 401 || response.code() == 403) { finish(); return; }
                AdminStatusRepository.Reply reply = response.body();
                if (!response.isSuccessful() || reply == null || reply.changed == null || reply.admin == null
                        || !id.equals(reply.admin.admin_id) || reply.admin.is_active == null || reply.admin.is_active != active) {
                    unknown(response.code() == 409 ? R.string.admin_status_conflict : R.string.admin_status_unknown); return;
                }
                busy = false; pending = null;
                if (!active && id.equals(identity.getString("account"))) { AccessPolicy.signOut(); finish(); return; }
                load();
            }
            @Override public void onFailure(Call<AdminStatusRepository.Reply> call, Throwable error) {
                if (request == serial && allowed()) unknown(R.string.admin_status_unknown);
            }
        });
    }
    @Override protected void onResume() { super.onResume(); if (repository != null) allowed(); }
    @Override protected void onSaveInstanceState(Bundle out) {
        out.putBundle("identity", identity); out.putString("query", query); out.putInt("offset", offset);
        super.onSaveInstanceState(out);
    }
    @Override protected void onDestroy() {
        destroyed = true; serial++; if (pending != null) pending.cancel(); if (dialog != null) dialog.dismiss(); super.onDestroy();
    }
    static Intent intent(Context context) {
        return new Intent(context, AdminStatusActivity.class)
                .putExtra("identity", AttendanceSessionRepository.identity(context));
    }
    protected AdminStatusRepository createRepository(Bundle identity) {
        return new AdminStatusRepository(this, identity);
    }
}
