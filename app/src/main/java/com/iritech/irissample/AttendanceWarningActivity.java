package com.iritech.irissample;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.Spinner;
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
    /** Cùng thứ tự với các nhãn lọc; null là xem tất cả. */
    private static final AttendanceSummary.Level[] LEVELS =
            {null, AttendanceSummary.Level.DANGER, AttendanceSummary.Level.WARNING};
    private static final String[] SORTS = {"Vắng nhiều nhất trước", "Theo tên", "Theo mã sinh viên"};
    private AttendanceSummary.Level filter;
    private int sort;
    private int plannedSessions;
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
        setUpSort(savedInstanceState);
        PullRefresh.attach(findViewById(R.id.refreshWarning), list, this::load);
        this.<EditText>findViewById(R.id.editWarningSearch).addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) {
                if (summary != null) showRows();
            }
        });
        load();
        FirstTimeHint.show(this, "warning",
                "Bấm vào sinh viên để xem ngày vắng và đánh dấu có phép. Nhấn giữ để sao chép mã hoặc email.");
    }

    private void setUpSort(Bundle state) {
        if (state != null) {
            sort = Math.max(0, Math.min(SORTS.length - 1, state.getInt("warning_sort")));
            filter = LEVELS[Math.max(0, Math.min(LEVELS.length - 1, state.getInt("warning_filter")))];
        }
        Spinner choices = findViewById(R.id.spinnerWarningSort);
        ArrayAdapter<String> labels = new ArrayAdapter<>(this, R.layout.item_instructor_selected, SORTS);
        labels.setDropDownViewResource(R.layout.item_instructor_dropdown);
        choices.setAdapter(labels);
        choices.setSelection(sort);
        choices.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (sort == position) return;
                sort = position;
                showRows();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
        View panel = findViewById(R.id.layoutWarningFilters);
        findViewById(R.id.btnWarningFilters).setOnClickListener(v ->
                FilterSheet.open(this, this, panel, () -> choices.setSelection(0)));
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle state) {
        super.onSaveInstanceState(state);
        state.putInt("warning_sort", sort);
        state.putInt("warning_filter", java.util.Arrays.asList(LEVELS).indexOf(filter));
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_attendance_warning, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_warning_remind) remind();
        else if (id == R.id.action_warning_export) pickFile();
        else if (id == R.id.action_sessions) AbsenceDialogs.sessions(this, subjectId, this::load);
        else if (id == R.id.action_planned_sessions) AbsenceDialogs.plannedSessions(this, subjectId, this::load);
        else return super.onOptionsItemSelected(item);
        return true;
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        load();
        if (new AndroidSyncPrefs(this).isServerMode()) {
            AttendanceCalendarSync.publish(this, subjectId, false);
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

    void load() {
        subjectName = AttendanceSummary.subjectName(dbHelper, subjectId);
        summary = AttendanceSummary.of(dbHelper, subjectId);
        plannedSessions = AttendanceAdjustments.plannedSessions(dbHelper.getReadableDatabase(), subjectId);

        setText(R.id.textWarningSubject, "Môn học: " + subjectName);
        setText(R.id.textWarningSummary, summary.totalSessions == 0 ? "Chưa có buổi điểm danh nào"
                : "Đã điểm danh " + summary.totalSessions
                + (plannedSessions > 0 ? "/" + plannedSessions : "") + " buổi"
                + (summary.ignoredDays.isEmpty() ? "" : " • Đã loại " + summary.ignoredDays.size() + " buổi"));
        showRows();
    }

    /** Bộ lọc chỉ đổi danh sách đang xem; file xuất luôn đủ cả lớp. */
    private void showRows() {
        this.<FilterChips>findViewById(R.id.warningChips).show(new String[]{
                "Tất cả (" + summary.rows.size() + ")",
                "Quá " + AttendanceSummary.DANGER_PERCENT + "% (" + summary.count(AttendanceSummary.Level.DANGER) + ")",
                "Sắp quá (" + summary.count(AttendanceSummary.Level.WARNING) + ")"
        }, java.util.Arrays.asList(LEVELS).indexOf(filter), index -> {
            filter = LEVELS[index];
            showRows();
        });
        findViewById(R.id.btnWarningFilters).setSelected(sort != 0);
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
        // Thứ tự mặc định của summary đã là vắng nhiều nhất trước.
        if (sort == 1) java.util.Collections.sort(shown, (a, b) -> a.fullName.compareToIgnoreCase(b.fullName));
        if (sort == 2) java.util.Collections.sort(shown, (a, b) -> a.studentId.compareToIgnoreCase(b.studentId));
        setText(R.id.textWarningEmpty, summary.rows.isEmpty()
                ? "Môn học chưa có sinh viên"
                : query.isEmpty() ? "Không có sinh viên nào ở mức này" : "Không tìm thấy sinh viên");
        findViewById(R.id.textWarningEmpty).setVisibility(shown.isEmpty() ? View.VISIBLE : View.GONE);
        adapter.notifyDataSetChanged();
    }

    private void setText(int id, String value) {
        this.<TextView>findViewById(id).setText(value);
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
        AttendanceReminderMail.group(this, subjectName, subjectId, emails);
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
        try (OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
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
                    : warning ? R.color.colorWarningLight : R.color.colorCard);

            ((androidx.cardview.widget.CardView) holder.itemView).setCardBackgroundColor(background);
            holder.itemView.setOnClickListener(v -> AbsenceDialogs.absences(
                    AttendanceWarningActivity.this, subjectId, row, AttendanceWarningActivity.this::load));
            holder.itemView.setOnLongClickListener(v -> {
                CopyStudentInfo.show(AttendanceWarningActivity.this, row.studentId);
                return true;
            });
            holder.name.setText(row.fullName);
            int left = row.absencesLeft(plannedSessions);
            boolean counted = row.total > 0;
            holder.detail.setText(row.studentId + (counted ? " • Có mặt " + row.attended + "/" + row.total + " buổi" : "")
                    + (row.excused() == 0 ? "" : " • " + row.excused() + " có phép")
                    + (plannedSessions == 0 ? "" : left >= 0 ? "\nCòn được vắng " + left + " buổi"
                    : "\nĐã vượt số buổi được vắng"));
            holder.rate.setText(counted ? "Vắng " + row.absentPercent() + "%" : "");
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
