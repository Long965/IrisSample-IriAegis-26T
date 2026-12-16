package com.iritech.irissample;

import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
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
        findViewById(R.id.btnFilterAll).setOnClickListener(v -> show(null));
        findViewById(R.id.btnFilterDanger).setOnClickListener(v -> show(AttendanceSummary.Level.DANGER));
        findViewById(R.id.btnFilterWarning).setOnClickListener(v -> show(AttendanceSummary.Level.WARNING));
        load();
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
        String[] range = dbHelper.getSubjectSemesterRange(subjectId);
        summary = AttendanceSummary.load(dbHelper.getReadableDatabase(), subjectId,
                range == null ? null : range[0], range == null ? null : range[1]);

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
        shown.clear();
        for (AttendanceSummary.Row row : summary.rows) {
            if (filter == null || row.level() == filter) shown.add(row);
        }
        setText(R.id.textWarningEmpty, summary.rows.isEmpty()
                ? "Môn học chưa có sinh viên" : "Không có sinh viên nào ở mức này");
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
            Toast.makeText(this, "Lỗi khi ghi tệp CSV!", Toast.LENGTH_SHORT).show();
            return;
        }
        Toast.makeText(this, "Đã xuất danh sách chuyên cần", Toast.LENGTH_LONG).show();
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
