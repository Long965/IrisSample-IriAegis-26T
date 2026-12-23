package com.iritech.irissample;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Cảnh báo chuyên cần của một môn: tỉ lệ vắng từng sinh viên và xuất danh sách ra file. */
public class AttendanceWarningActivity extends AppCompatActivity {
    private static final int REQUEST_EXPORT = 41;

    private DatabaseHelper dbHelper;
    private String subjectId;
    private String subjectName = "";
    private AttendanceSummary summary;
    private boolean observingSync;
    /** null là xem tất cả. */
    private AttendanceSummary.Level filter;
    private final Adapter adapter = new Adapter();
    private final List<AttendanceSummary.Row> shown = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_attendance_warning);
        dbHelper = DatabaseHelper.getInstance(this);
        subjectId = getIntent().getStringExtra("subject_id");
        if (!AccessPolicy.require(this, dbHelper, AccessPolicy.Action.ATTENDANCE, subjectId)) return;

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        toolbar.setNavigationOnClickListener(v -> finish());

        RecyclerView list = findViewById(R.id.recyclerWarning);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setAdapter(adapter);
        findViewById(R.id.btnExportWarning).setOnClickListener(v -> pickFile());
        findViewById(R.id.btnRemindWarning).setOnClickListener(v -> remind());
        this.<EditText>findViewById(R.id.editWarningSearch).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (summary != null) showRows();
            }
        });
        findViewById(R.id.btnFilterAll).setOnClickListener(v -> show(null));
        findViewById(R.id.btnFilterDanger).setOnClickListener(v -> show(AttendanceSummary.Level.DANGER));
        findViewById(R.id.btnFilterWarning).setOnClickListener(v -> show(AttendanceSummary.Level.WARNING));
        load();
        FirstTimeHint.show(this, "warning",
                "Bấm vào sinh viên để xem ngày vắng. Nhấn giữ để sao chép mã hoặc email.");
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        load();
        if (new AndroidSyncPrefs(this).isServerMode()) {
            SyncWorkScheduler.startForegroundAutoSync(this, this::load);
            observingSync = true;
        }
    }

    @Override
    protected void onPause() {
        if (observingSync) {
            SyncWorkScheduler.stopForegroundAutoSync();
            observingSync = false;
        }
        super.onPause();
    }

    private void load() {
        try (Cursor cursor = dbHelper.getReadableDatabase().rawQuery(
                "SELECT subject_name FROM subjects WHERE subject_id=?", new String[]{subjectId})) {
            if (cursor.moveToFirst() && cursor.getString(0) != null) subjectName = cursor.getString(0);
        }
        summary = AttendanceSummary.of(dbHelper, subjectId);

        setText(R.id.textWarningSubject, "Môn học: " + subjectName);
        setText(R.id.textWarningSummary, "Đã điểm danh " + summary.totalSessions + " buổi");
        setText(R.id.btnFilterAll, "Tất cả (" + summary.rows.size() + ")");
        setText(R.id.btnFilterDanger, "Quá " + AttendanceSummary.DANGER_PERCENT + "% ("
                + summary.count(AttendanceSummary.Level.DANGER) + ")");
        setText(R.id.btnFilterWarning, "Sắp quá (" + summary.count(AttendanceSummary.Level.WARNING) + ")");
        showRows();
    }

    private void show(AttendanceSummary.Level level) {
        filter = level;
        showRows();
    }

    /** Bộ lọc chỉ đổi danh sách đang xem; file xuất luôn đủ cả lớp. */
    private void showRows() {
        highlight(R.id.btnFilterAll, filter == null);
        highlight(R.id.btnFilterDanger, filter == AttendanceSummary.Level.DANGER);
        highlight(R.id.btnFilterWarning, filter == AttendanceSummary.Level.WARNING);
        String query = this.<EditText>findViewById(R.id.editWarningSearch).getText().toString().trim();
        shown.clear();
        for (AttendanceSummary.Row row : summary.rows) {
            if ((filter == null || row.level() == filter)
                    && (query.isEmpty()
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(row.fullName, query)
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(row.studentId, query))) {
                shown.add(row);
            }
        }
        setText(R.id.textWarningEmpty, summary.rows.isEmpty()
                ? "Môn học chưa có sinh viên"
                : query.isEmpty() ? "Không có sinh viên nào ở mức này" : "Không tìm thấy sinh viên");
        findViewById(R.id.textWarningEmpty).setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void highlight(int id, boolean selected) {
        TextView tab = findViewById(id);
        tab.setSelected(selected);
        tab.setTextColor(color(selected ? R.color.colorPrimaryDark : R.color.colorTextSecondary));
    }

    private void setText(int id, String value) {
        this.<TextView>findViewById(id).setText(value);
    }

    private void showAbsentDays(AttendanceSummary.Row row) {
        StringBuilder message = new StringBuilder();
        for (String day : row.absentDays) message.append("• ").append(day).append('\n');
        new AlertDialog.Builder(this)
                .setTitle(row.fullName + " (" + row.studentId + ")")
                .setMessage(row.absentDays.isEmpty() ? "Chưa vắng buổi nào"
                        : "Vắng " + row.absentDays.size() + "/" + row.total + " buổi:\n" + message.toString().trim())
                .setPositiveButton("Đóng", null)
                .show();
    }

    /** Soạn sẵn email cho các bạn đỏ và vàng; giảng viên tự đọc lại và bấm gửi. */
    private void remind() {
        List<String> emails = new ArrayList<>();
        StringBuilder missing = new StringBuilder();
        for (AttendanceSummary.Row row : summary.rows) {
            if (row.level() == AttendanceSummary.Level.OK) continue;
            String email = row.email.trim();
            if (email.isEmpty()) missing.append("\n• ").append(row.fullName);
            else emails.add(email);
        }
        if (emails.isEmpty() && missing.length() == 0) {
            AppNotice.makeText(this, "Không có sinh viên nào cần nhắc", Toast.LENGTH_SHORT).show();
            return;
        }
        if (missing.length() == 0) {
            compose(emails);
            return;
        }
        AlertDialog.Builder dialog = new AlertDialog.Builder(this)
                .setTitle("Sinh viên chưa có email")
                .setMessage("Cần bổ sung email cho:" + missing)
                .setNegativeButton("Đóng", null);
        if (!emails.isEmpty()) dialog.setPositiveButton("Vẫn soạn", (d, w) -> compose(emails));
        dialog.show();
    }

    private void compose(List<String> emails) {
        String title = "Nhắc chuyên cần môn " + subjectName + " (" + subjectId + ")";
        // Nội dung chung cho cả nhóm, không nêu tỉ lệ vắng của riêng ai.
        String body = "Chào bạn,\n\nBạn đang vắng gần hoặc quá " + AttendanceSummary.DANGER_PERCENT
                + "% số buổi của môn " + subjectName + ". Bạn chú ý đi học đầy đủ, "
                + "nếu có nhầm lẫn hãy phản hồi sớm cho giảng viên.\n\nTrân trọng.";
        String[] to = emails.toArray(new String[0]);
        // Sinh viên ở BCC để không thấy địa chỉ của nhau; lặp trong URI vì có app mail bỏ qua extra.
        Intent mail = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?bcc="
                + Uri.encode(android.text.TextUtils.join(",", to), "@,")
                + "&subject=" + Uri.encode(title) + "&body=" + Uri.encode(body)));
        mail.putExtra(Intent.EXTRA_BCC, to);
        mail.putExtra(Intent.EXTRA_SUBJECT, title);
        mail.putExtra(Intent.EXTRA_TEXT, body);
        try {
            startActivity(mail);
        } catch (ActivityNotFoundException noMailApp) {
            AppNotice.makeText(this, "Máy chưa cài ứng dụng email", Toast.LENGTH_LONG).show();
        }
    }

    private void pickFile() {
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");
        intent.putExtra(Intent.EXTRA_TITLE, "ChuyenCan_" + subjectId + "_"
                + new SimpleDateFormat("dd-MM-yyyy", Locale.ROOT).format(new Date()) + ".csv");
        startActivityForResult(intent, REQUEST_EXPORT);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_EXPORT && resultCode == RESULT_OK && data != null && data.getData() != null) {
            write(data.getData());
        }
    }

    private void write(Uri uri) {
        // Quyền có thể đã đổi trong lúc đang chọn nơi lưu.
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, subjectId)) return;
        try (OutputStream out = getContentResolver().openOutputStream(uri)) {
            if (out == null) throw new IOException("Không thể mở tệp để ghi");
            out.write(summary.toCsv(subjectId, subjectName).getBytes(StandardCharsets.UTF_8));
        } catch (IOException | SecurityException e) {
            AppNotice.makeText(this, "Lỗi khi ghi tệp CSV!", Toast.LENGTH_SHORT).show();
            return;
        }
        AppNotice.makeText(this, "Đã xuất danh sách chuyên cần", Toast.LENGTH_LONG).show();
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @NonNull
        @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            return new Holder(LayoutInflater.from(parent.getContext())
                    .inflate(R.layout.item_attendance_warning, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Holder holder, int position) {
            AttendanceSummary.Row row = shown.get(position);
            AttendanceSummary.Level level = row.level();
            boolean danger = level == AttendanceSummary.Level.DANGER;
            boolean warning = level == AttendanceSummary.Level.WARNING;
            int background = color(danger ? R.color.colorErrorLight
                    : warning ? R.color.colorWarningLight : R.color.colorSurface);

            holder.itemView.setBackgroundColor(background);
            holder.itemView.setOnClickListener(v -> showAbsentDays(row));
            holder.itemView.setOnLongClickListener(v -> {
                CopyStudentInfo.show(AttendanceWarningActivity.this, row.studentId);
                return true;
            });
            holder.name.setText(row.fullName);
            holder.detail.setText(row.studentId + " • Có mặt " + row.attended + "/" + row.total + " buổi");
            holder.rate.setText("Vắng " + row.absentPercent() + "%");
            holder.rate.setTextColor(color(danger ? R.color.colorDangerText
                    : warning ? R.color.colorWarningText : R.color.colorTextPrimary));
        }

        @Override
        public int getItemCount() {
            return shown.size();
        }
    }

    private int color(int id) {
        return ContextCompat.getColor(this, id);
    }

    private static final class Holder extends RecyclerView.ViewHolder {
        final TextView name;
        final TextView detail;
        final TextView rate;

        Holder(View view) {
            super(view);
            name = view.findViewById(R.id.textWarningName);
            detail = view.findViewById(R.id.textWarningDetail);
            rate = view.findViewById(R.id.textWarningRate);
        }
    }
}
