package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.List;

/** Khối "Cần chú ý" ở trang chủ: chỉ hiện khi thật sự có việc, mỗi dòng bấm vào là tới chỗ xử lý. */
final class HomeAttention {
    interface Navigator { void open(Intent intent); }
    private interface Target { Intent of(String subjectId); }

    private HomeAttention() { }

    static void show(Activity activity, View block, DashboardRepository.Snapshot data, Navigator navigator,
                     Runnable changed) {
        LinearLayout rows = block.findViewById(R.id.homeAttentionRows);
        rows.removeAllViews();
        if (data != null) {
            subjects(activity, rows, navigator, data.absent, -1, R.drawable.ic_warning_note,
                    " sinh viên vắng quá " + AttendanceSummary.DANGER_PERCENT + "%",
                    id -> new Intent(activity, AttendanceWarningActivity.class)
                            .putExtra("subject_id", id).putExtra("USER_EMAIL", AccessPolicy.email()));
            if (data.global) {
                if (data.missingCount > 0) row(activity, rows, R.drawable.ic_modern_people,
                        data.missingCount + " sinh viên thiếu mẫu khuôn mặt trên máy", "Toàn trường",
                        v -> navigator.open(new Intent(activity, StudentListActivity.class)
                                .putExtra("USER_EMAIL", AccessPolicy.email())
                                .putExtra(StudentListActivity.EXTRA_QUICK_FILTER, StudentListActivity.QUICK_NO_FACE)));
                if (data.unassignedCount > 0) row(activity, rows, R.drawable.ic_modern_people,
                        data.unassignedCount + " sinh viên chưa vào môn", "Xem danh sách",
                        v -> navigator.open(new Intent(activity, StudentListActivity.class)
                                .putExtra("USER_EMAIL", AccessPolicy.email())
                                .putExtra(StudentListActivity.EXTRA_QUICK_FILTER, StudentListActivity.QUICK_UNASSIGNED)));
            } else subjects(activity, rows, navigator, data.withoutFace, data.missingCount, R.drawable.ic_modern_people,
                    " sinh viên thiếu mẫu khuôn mặt trên máy",
                    id -> StudentListActivity.checkinIntent(activity, id)
                            .putExtra(StudentListActivity.EXTRA_QUICK_FILTER, StudentListActivity.QUICK_NO_FACE));
            undated(activity, rows, data.undated, changed);
            if (data.backupDays >= 0) row(activity, rows, R.drawable.ic_command_backup,
                    data.backupDays == 0 ? "Chưa sao lưu dữ liệu lần nào" : "Đã " + data.backupDays + " ngày chưa sao lưu",
                    "Dữ liệu chỉ nằm trên máy này", v -> navigator.open(new Intent(activity, BackupRestoreActivity.class)
                            .putExtra("USER_EMAIL", AccessPolicy.email())));
        }
        block.setVisibility(rows.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private static void subjects(Activity activity, LinearLayout rows, Navigator navigator,
                                 List<DashboardRepository.Attention> items, int uniqueCount, int icon, String label, Target target) {
        if (items.isEmpty()) return;
        int total = 0;
        for (DashboardRepository.Attention item : items) total += item.students;
        if (uniqueCount >= 0) total = uniqueCount;
        else if (items.size() > 1) label = label.replace(" sinh viên", " lượt sinh viên");
        String where = items.size() == 1 ? items.get(0).name : "Ở " + items.size() + " môn học";
        row(activity, rows, icon, total + label, where, v -> {
            if (items.size() == 1) {
                navigator.open(target.of(items.get(0).subjectId));
                return;
            }
            String[] names = new String[items.size()];
            for (int i = 0; i < names.length; i++) names[i] = items.get(i).name + " (" + items.get(i).students + ")";
            new AlertDialog.Builder(activity)
                    .setTitle("Chọn môn học")
                    .setItems(names, (dialog, which) -> navigator.open(target.of(items.get(which).subjectId)))
                    .setNegativeButton("Đóng", null)
                    .show();
        });
    }

    private static void undated(Activity activity, LinearLayout rows, java.util.Map<String, String> courses,
                                Runnable changed) {
        if (courses.isEmpty()) return;
        String[] ids = courses.keySet().toArray(new String[0]);
        String[] names = courses.values().toArray(new String[0]);
        row(activity, rows, R.drawable.ic_home_calendar, ids.length + " môn chưa nhập ngày kì",
                "Chưa được tính là đang diễn ra", v -> {
            if (ids.length == 1) {
                SemesterDialog.show(activity, ids[0], changed);
                return;
            }
            new AlertDialog.Builder(activity)
                    .setTitle("Chọn môn học")
                    .setItems(names, (dialog, which) -> SemesterDialog.show(activity, ids[which], changed))
                    .setNegativeButton("Đóng", null)
                    .show();
        });
    }

    private static void row(Activity activity, LinearLayout rows, int icon, String title, String hint,
                            View.OnClickListener onClick) {
        View view = LayoutInflater.from(activity).inflate(R.layout.item_home_attention, rows, false);
        ImageView image = view.findViewById(R.id.attentionIcon);
        image.setImageResource(icon);
        if (icon == R.drawable.ic_warning_note) CourseTone.PEACH.paintIcon(image);
        else if (icon == R.drawable.ic_modern_people) CourseTone.LAVENDER.paintIcon(image);
        view.<TextView>findViewById(R.id.attentionTitle).setText(title);
        view.<TextView>findViewById(R.id.attentionHint).setText(hint);
        view.setOnClickListener(onClick);
        rows.addView(view);
    }
}
