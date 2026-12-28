package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.widget.TextViewCompat;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import okhttp3.Call;

/** Credentials live in the current screen's memory only, including across rotation. */
public class ClassAccountsActivity extends AppCompatActivity {
    static final String TITLE = "Tạo tài khoản cho lớp";
    private static final String WARNING = "Mật khẩu tạm thời chỉ hiển thị lần này. "
            + "Hãy lưu danh sách ở nơi an toàn trước khi rời màn hình.";
    private static final int EXPORT = 401;
    private Flow flow;
    private LinearLayout body;
    private AlertDialog confirm;

    public static final class Flow extends ViewModel {
        final MutableLiveData<Boolean> changed = new MutableLiveData<>();
        ExistingStudentEnrollmentRepository actor;
        String subject, message;
        JSONObject data;
        boolean result, busy, picking;
        volatile boolean closed;
        Call call;

        boolean current(Context context) {
            return !closed && actor.sameIdentity() && TermApi.allowed(context, subject, true);
        }

        void request(Context app, JSONObject payload) {
            if (busy || result || !current(app)) return;
            busy = true;
            message = null;
            changed.setValue(true);
            call = TermApi.request(app, subject, "student-accounts", payload, (response, error) -> {
                if (closed) return;
                call = null;
                busy = false;
                data = null;
                if (current(app)) {
                    boolean create = payload != null;
                    if (error == null && valid(response, create)) {
                        data = response;
                        result = create;
                    } else {
                        message = TermApi.message(error == null ? "INVALID_RESPONSE" : error);
                        if (create) message += " Hãy tải lại danh sách để kiểm tra tài khoản đã tạo.";
                    }
                }
                changed.setValue(true);
            });
        }

        void export(Context app, Uri uri) {
            JSONArray rows = data == null ? null : data.optJSONArray("created");
            if (!result || busy || rows == null || !current(app)) return;
            busy = true;
            message = null;
            changed.setValue(true);
            new Thread(() -> {
                boolean saved = false;
                if (current(app)) {
                    try (OutputStream stream = app.getContentResolver().openOutputStream(uri, "wt")) {
                        if (stream == null || !current(app)) throw new IOException();
                        writeCsv(stream, rows);
                        saved = true;
                    } catch (IOException | RuntimeException failure) {
                        saved = false;
                    }
                }
                boolean success = saved;
                new android.os.Handler(app.getMainLooper()).post(() -> {
                    if (closed) return;
                    message = success ? "Đã lưu danh sách. Chỉ gửi mật khẩu cho đúng sinh viên."
                            : "Không lưu được danh sách. Hãy chọn nơi lưu khác và thử lại.";
                    busy = false;
                    changed.setValue(true);
                });
            }, "class-account-export").start();
        }

        @Override protected void onCleared() {
            closed = true;
            if (call != null) call.cancel();
            data = null;
        }
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (!TermApi.current(this, true)) { finish(); return; }
        flow = new ViewModelProvider(this).get(Flow.class);
        String subject = getIntent().getStringExtra("subject_id");
        boolean first = flow.subject == null;
        if (first) {
            flow.subject = subject;
            flow.actor = new ExistingStudentEnrollmentRepository(this, subject, getIntent().getBundleExtra("identity"));
        }
        if (!Objects.equals(subject, flow.subject) || !allowed()) { finish(); return; }
        body = FeatureUi.screen(this, TITLE);
        body.setSaveFromParentEnabled(false);
        if (Build.VERSION.SDK_INT >= 26)
            body.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        if (Build.VERSION.SDK_INT >= 30)
            body.setImportantForContentCapture(View.IMPORTANT_FOR_CONTENT_CAPTURE_NO_EXCLUDE_DESCENDANTS);
        flow.changed.observe(this, ignored -> redraw());
        if (first) load();
        else redraw();
    }

    void load() {
        flow.request(getApplicationContext(), null);
    }

    private boolean allowed() {
        if (flow != null && !isFinishing() && !isDestroyed() && flow.current(this)) return true;
        if (confirm != null) confirm.dismiss();
        if (body != null) body.removeAllViews();
        finish();
        return false;
    }

    @Override protected void onResume() {
        super.onResume();
        allowed();
    }

    @Override protected void onDestroy() {
        if (confirm != null) confirm.dismiss();
        if (body != null) body.removeAllViews();
        super.onDestroy();
    }

    private void redraw() {
        if (!allowed()) return;
        body.removeAllViews();
        if (flow.busy) {
            FeatureUi.text(body, flow.result ? "Đang lưu danh sách…" :
                    flow.data == null ? "Đang tải danh sách…" : "Đang tạo tài khoản…");
        } else if (flow.data != null) {
            render(flow.data, flow.result);
        } else {
            if (flow.message != null) FeatureUi.text(body, flow.message);
            action("Tải lại danh sách", this::load);
        }
    }

    static boolean valid(JSONObject data, boolean result) {
        if (data == null) return false;
        if (result) return data.optJSONArray("created") != null && data.optJSONArray("skipped") != null;
        int total = data.optInt("total", -1), existing = data.optInt("with_account", -1);
        JSONArray rows = data.optJSONArray("missing");
        return existing >= 0 && rows != null && total - existing == rows.length();
    }

    private static String text(JSONObject item, String key) {
        return item == null || item.isNull(key) ? "" : item.optString(key, "");
    }

    static JSONArray eligible(JSONArray missing) {
        JSONArray ids = new JSONArray();
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < missing.length() && ids.length() < 200; i++) {
            JSONObject row = missing.optJSONObject(i);
            String id = text(row, "student_id");
            if (row != null && row.has("problem") && row.isNull("problem")
                    && !id.trim().isEmpty() && seen.add(id)) ids.put(id);
        }
        return ids;
    }

    private static boolean hasMoreEligible(JSONArray missing) {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < missing.length(); i++) {
            JSONObject row = missing.optJSONObject(i);
            String id = text(row, "student_id");
            if (row != null && row.has("problem") && row.isNull("problem")
                    && !id.trim().isEmpty() && seen.add(id) && seen.size() > 200) return true;
        }
        return false;
    }

    void render(JSONObject data, boolean result) {
        body.removeAllViews();
        flow.data = data;
        flow.result = result;
        if (result) {
            JSONArray created = data.optJSONArray("created"), skipped = data.optJSONArray("skipped");
            status("Đã tạo " + created.length() + " tài khoản · Bỏ qua " + skipped.length());
            if (created.length() > 0) {
                FeatureUi.text(body, WARNING).setTextIsSelectable(false);
                if (flow.message != null) status(flow.message);
                action("Lưu danh sách", this::pick).setEnabled(!flow.picking);
            }
            rows(created, true);
            rows(skipped, false);
        } else {
            JSONArray missing = data.optJSONArray("missing");
            JSONArray ids = eligible(missing);
            status("Có tài khoản  " + data.optInt("with_account") + "\nChưa có tài khoản  " + missing.length());
            if (missing.length() == 0) {
                FeatureUi.text(body, getString(data.optInt("total") == 0
                        ? R.string.student_class_no_missing : R.string.student_class_complete));
                return;
            }
            FeatureUi.text(body, getString(R.string.student_class_account_scope));
            if (ids.length() > 0) {
                FeatureUi.text(body, getString(R.string.student_class_account_email) + " " + WARNING);
            } else {
                FeatureUi.text(body, getString(R.string.student_class_fix_missing));
            }
            if (hasMoreEligible(missing))
                FeatureUi.text(body, "Mỗi lần tạo tối đa 200 tài khoản. Hãy mở lại màn hình để tạo tiếp.");
            if (ids.length() > 0) action("Tạo " + ids.length() + " tài khoản", () -> ask(ids));
            rows(missing, false);
        }
    }

    private void status(String text) {
        TextView view = FeatureUi.text(body, text);
        view.setTextIsSelectable(false);
        FeatureUi.status(view);
    }

    private Button action(String title, Runnable task) {
        Button button = FeatureUi.button(body, title);
        FeatureUi.primary(button);
        button.setMaxLines(1);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(button, 12, 16, 1,
                android.util.TypedValue.COMPLEX_UNIT_DIP);
        button.setOnClickListener(v -> { if (allowed() && !flow.busy) task.run(); });
        return button;
    }

    private void rows(JSONArray items, boolean credentials) {
        boolean heading = false;
        for (int i = 0; i < items.length(); i++) {
            JSONObject item = items.optJSONObject(i);
            if (item == null || !flow.result && item.has("problem") && item.isNull("problem")) continue;
            if (!credentials && !heading) {
                FeatureUi.heading(FeatureUi.text(body, flow.result ? "Đã bỏ qua" : "Chưa thể tạo tài khoản"));
                heading = true;
            }
            View row = getLayoutInflater().inflate(R.layout.item_student_row, body, false);
            row.setSaveFromParentEnabled(false);
            row.setClickable(false);
            row.setFocusable(false);
            row.findViewById(R.id.studentRowChevron).setVisibility(View.GONE);
            ImageView icon = row.findViewById(R.id.studentRowIcon);
            icon.setImageResource(R.drawable.ic_command_account);
            TextView title = row.findViewById(R.id.studentRowTitle), hint = row.findViewById(R.id.studentRowHint);
            String name = text(item, "full_name");
            title.setSaveEnabled(false);
            title.setText((name.isEmpty() ? "" : name + " · ") + text(item, "student_id"));
            hint.setSaveEnabled(false);
            hint.setText(credentials ? text(item, "email") + "\nMật khẩu tạm thời: " + text(item, "temporary_password")
                    : reason(text(item, flow.result ? "reason" : "problem")));
            body.addView(row);
        }
    }

    static String reason(String code) {
        switch (code == null ? "" : code) {
            case "NO_EMAIL": return "Hồ sơ chưa có email. Hãy bổ sung email liên hệ rồi tải lại danh sách.";
            case "EMAIL_TAKEN": return "Email trùng với tài khoản khác. Hãy kiểm tra email trong hồ sơ.";
            case "ACCOUNT_EXISTS":
            case "ALREADY_EXISTS":
            case "ALREADY_HAS_ACCOUNT": return "Sinh viên đã có tài khoản. Nếu bị khóa, hãy mở khóa trong hồ sơ sinh viên.";
            case "NOT_ENROLLED": return "Sinh viên không còn trong lớp.";
            case "STUDENT_NOT_FOUND": return "Không tìm thấy hồ sơ sinh viên.";
            case "INVALID_EMAIL": return "Email trong hồ sơ không hợp lệ.";
            case "FORBIDDEN": return "Bạn không có quyền tạo tài khoản cho sinh viên này.";
            case "PROVISION_FAILED": return "Máy chủ chưa tạo được tài khoản. Hãy tải lại danh sách để kiểm tra.";
            default: return "Chưa thể tạo tài khoản. Hãy kiểm tra lại hồ sơ sinh viên.";
        }
    }

    private void ask(JSONArray ids) {
        if (flow.result || ids.length() == 0 || confirm != null && confirm.isShowing()) return;
        confirm = new AlertDialog.Builder(this)
                .setTitle("Tạo " + ids.length() + " tài khoản?")
                .setMessage("Môn " + flow.subject + "\n" + WARNING)
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Tạo", (dialog, which) -> {
                    if (!allowed()) return;
                    try {
                        flow.request(getApplicationContext(), new JSONObject().put("student_ids", ids));
                    } catch (JSONException impossible) {
                        throw new IllegalStateException(impossible);
                    }
                }).show();
    }

    private void pick() {
        if (flow.picking || !flow.result) return;
        flow.picking = true;
        flow.message = null;
        try {
            startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                    .addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                    .putExtra(Intent.EXTRA_TITLE, "tai-khoan-lop.csv"), EXPORT);
        } catch (RuntimeException failure) {
            flow.picking = false;
            flow.message = "Không mở được trình chọn tệp. Hãy kiểm tra ứng dụng quản lý tệp.";
            redraw();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != EXPORT || !flow.picking || !allowed()) return;
        flow.picking = false;
        Uri uri = data == null ? null : data.getData();
        if (result == RESULT_OK && uri != null && "content".equals(uri.getScheme())) {
            flow.export(getApplicationContext(), uri);
        } else {
            if (result == RESULT_OK)
                flow.message = "Không lưu được danh sách. Hãy chọn nơi lưu khác và thử lại.";
            redraw();
        }
    }

    static void writeCsv(OutputStream stream, JSONArray rows) throws IOException {
        Writer writer = new OutputStreamWriter(stream, StandardCharsets.UTF_8);
        writer.write("\uFEFFstudent_id,full_name,email,temporary_password\r\n");
        for (int i = 0; i < rows.length(); i++) {
            JSONObject item = rows.optJSONObject(i);
            if (item == null) continue;
            writer.write(CsvReportCells.join(",", text(item, "student_id"), text(item, "full_name"),
                    text(item, "email"), text(item, "temporary_password")));
            writer.write("\r\n");
        }
        writer.flush();
    }
}
