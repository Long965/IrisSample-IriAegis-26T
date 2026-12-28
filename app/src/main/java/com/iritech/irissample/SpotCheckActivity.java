package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Màn kiểm tra đột xuất của một môn trong ngày hôm nay. */
public final class SpotCheckActivity extends AppCompatActivity {
    private static final int REQUEST_FACE = 41;
    private static final int[] SIZES = {3, 5, 10};
    private String subjectId;
    private String scanning, scanningSlot;
    private LinearLayout content;

    static Intent intent(Context context, String subjectId) {
        return new Intent(context, SpotCheckActivity.class).putExtra("subject_id", subjectId)
                .putExtra("USER_EMAIL", AccessPolicy.email());
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        subjectId = getIntent().getStringExtra("subject_id");
        if (!AccessPolicy.matchesIntentEmail(getIntent()) || !AccessPolicy.require(this,
                DatabaseHelper.getInstance(this), AccessPolicy.Action.ATTENDANCE, subjectId)) return;
        if (!AttendanceRoster.requireStudents(this, subjectId)) { finish(); return; }
        if (state != null) {
            scanning = state.getString("scanning");
            scanningSlot = state.getString("scanning_slot");
        }
        content = FeatureUi.screen(this, "Kiểm tra đột xuất");
        show();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("scanning", scanning);
        state.putString("scanning_slot", scanningSlot);
        super.onSaveInstanceState(state);
    }

    private void show() {
        content.removeAllViews();
        List<SpotCheckStore.Item> items = SpotCheckStore.items(
                DatabaseHelper.getInstance(this).getReadableDatabase(), subjectId);
        int done = 0, missing = 0;
        for (SpotCheckStore.Item item : items) {
            if (!SpotCheckStore.PENDING.equals(item.result)) done++;
            if (SpotCheckStore.MISSING.equals(item.result)) missing++;
        }
        FeatureUi.text(content, items.isEmpty()
                ? "Rút thăm vài sinh viên đã điểm danh trong ca này để gọi lại.\nKết quả lưu riêng, không sửa điểm danh."
                : "Đã kiểm tra " + done + "/" + items.size() + " • Không có mặt: " + missing);
        for (SpotCheckStore.Item item : items) row(item);
        Button draw = FeatureUi.button(content, items.isEmpty() ? "Chọn ngẫu nhiên" : "Chọn thêm ngẫu nhiên");
        draw.setId(R.id.btnSpotDraw);
        FeatureUi.primary(draw);
        draw.setOnClickListener(v -> askSize());
    }

    private void row(SpotCheckStore.Item item) {
        boolean present = SpotCheckStore.PRESENT.equals(item.result);
        boolean missing = SpotCheckStore.MISSING.equals(item.result);
        String status = present ? "Có mặt" + (SpotCheckStore.BY_FACE.equals(item.method) ? " (quét khuôn mặt)" : "")
                : missing ? "Không có mặt" : "Chưa kiểm tra";
        android.text.SpannableStringBuilder text = new android.text.SpannableStringBuilder(item.name);
        text.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, text.length(), 0);
        text.append("\n").append(item.studentId).append(" • ");
        int from = text.length();
        text.append(status);
        text.setSpan(new android.text.style.ForegroundColorSpan(ContextCompat.getColor(this, present
                ? R.color.colorSuccess : missing ? R.color.colorDangerText : R.color.colorTextSecondary)),
                from, text.length(), 0);
        TextView view = new TextView(this);
        view.setText(text);
        FeatureUi.body(view);
        FeatureUi.card(view);
        view.setOnClickListener(v -> choose(item));
        content.addView(view);
    }

    private void askSize() {
        String[] labels = new String[SIZES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = SIZES[i] + " sinh viên";
        new AlertDialog.Builder(this).setTitle("Chọn mấy sinh viên?")
                .setItems(labels, (dialog, which) -> {
                    if (!AccessPolicy.matchesIntentEmail(getIntent()) || !AccessPolicy.require(this,
                            DatabaseHelper.getInstance(this), AccessPolicy.Action.ATTENDANCE, subjectId)) return;
                    int picked = SpotCheckStore.draw(this, subjectId, SIZES[which], new Random());
                    if (picked == 0) AppNotice.makeText(this,
                            "Không còn sinh viên nào đã điểm danh trong ca này để chọn", Toast.LENGTH_LONG).show();
                    show();
                })
                .setNegativeButton("Hủy", null).show();
    }

    private void choose(SpotCheckStore.Item item) {
        List<String> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        // Máy chủ chưa có API đối chiếu mà không ghi điểm danh, nên chế độ đó chỉ đánh dấu bằng tay.
        if (!new AndroidSyncPrefs(this).isServerMode()) {
            labels.add("Quét lại khuôn mặt");
            actions.add(() -> scan(item.studentId, item.slot));
        }
        labels.add("Đánh dấu có mặt");
        actions.add(() -> mark(item.studentId, item.slot, SpotCheckStore.PRESENT, SpotCheckStore.BY_HAND));
        labels.add("Đánh dấu không có mặt");
        actions.add(() -> mark(item.studentId, item.slot, SpotCheckStore.MISSING, SpotCheckStore.BY_HAND));
        new AlertDialog.Builder(this).setTitle(item.name)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> actions.get(which).run())
                .setNegativeButton("Đóng", null).show();
    }

    private boolean mark(String studentId, String slot, String result, String method) {
        if (!AccessPolicy.matchesIntentEmail(getIntent()) || !AccessPolicy.require(this,
                DatabaseHelper.getInstance(this), AccessPolicy.Action.ATTENDANCE, subjectId)) return false;
        boolean saved = SpotCheckStore.mark(this, subjectId, studentId, result, method, slot);
        if (!saved) AppNotice.makeText(this, "Ca học hoặc danh sách đã thay đổi. Hãy chọn lại sinh viên.", Toast.LENGTH_LONG).show();
        show();
        return saved;
    }

    private void scan(String studentId, String slot) {
        if (!AttendanceRoster.requireStudents(this, subjectId)) return;
        if (!FaceReferenceGuard.hasMbf512ReferenceFace(this, DatabaseHelper.getInstance(this), studentId)) {
            FaceReferenceGuard.showMissingReferenceDialog(this);
            return;
        }
        scanning = studentId;
        scanningSlot = slot;
        startActivityForResult(new Intent(this, FaceCaptureActivity.class)
                .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, studentId)
                .putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_CHECKIN)
                .putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_STUDENTS)
                .putExtra("subject_id", subjectId), REQUEST_FACE);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_FACE) return;
        String expected = scanning;
        scanning = null;
        if (result != RESULT_OK || data == null || expected == null) return;
        // Quét không khớp chỉ báo lại; giảng viên quyết định, app không tự ghi "không có mặt".
        if (data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, false)
                && expected.equals(data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID))) {
            if (mark(expected, scanningSlot, SpotCheckStore.PRESENT, SpotCheckStore.BY_FACE))
                CheckinFeedback.success(this);
        } else {
            CheckinFeedback.failure(this);
            AppNotice.makeText(this, "Khuôn mặt không khớp. Hãy quét lại hoặc đánh dấu bằng tay.", Toast.LENGTH_LONG).show();
        }
    }
}
