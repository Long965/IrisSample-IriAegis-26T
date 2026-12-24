package com.iritech.irissample;

import android.app.Activity;
import android.app.DatePickerDialog;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.iritech.irissample.sync.worker.SyncWorkScheduler;

import java.util.Calendar;
import java.util.Locale;

/** Nhập ngày bắt đầu và kết thúc kì của một môn học. */
final class SemesterDialog {
    private SemesterDialog() { }

    static void show(Activity activity, String subjectId, Runnable saved) {
        DatabaseHelper helper = DatabaseHelper.getInstance(activity);
        String[] stored = helper.getSubjectSemesterRange(subjectId);
        if (stored == null) return;
        String[] range = {stored[0] == null ? "" : stored[0].trim(), stored[1] == null ? "" : stored[1].trim()};
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = FeatureUi.dp(activity, 20);
        box.setPadding(side, FeatureUi.dp(activity, 12), side, 0);
        dateButtons(activity, box, range);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Ngày học kì\n" + AttendanceSummary.subjectName(helper, subjectId))
                .setView(box)
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Hủy", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            try {
                if (!helper.updateSubjectSemester(subjectId, range[0], range[1]))
                    throw new IllegalStateException("Chưa lưu được ngày học kì");
            } catch (RuntimeException failure) {
                AppNotice.makeText(activity, reason(activity, failure), Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            AppNotice.makeText(activity, "Đã lưu ngày học kì", Toast.LENGTH_SHORT).show();
            SyncWorkScheduler.triggerSyncIfServerMode(activity);
            saved.run();
        });
    }

    /** Hai nút chọn ngày bắt đầu và kết thúc; kết quả ghi thẳng vào {@code range}. */
    static void dateButtons(Activity activity, LinearLayout box, String[] range) {
        String[] names = {"Bắt đầu", "Kết thúc"};
        for (int i = 0; i < names.length; i++) {
            int index = i;
            Button button = FeatureUi.button(box, label(names[i], range[i]));
            button.setId(i == 0 ? R.id.btnSemesterStart : R.id.btnSemesterEnd);
            button.setOnClickListener(v -> pick(activity, range[index], day -> {
                range[index] = day;
                button.setText(label(names[index], day));
            }));
        }
    }

    static String reason(Activity activity, RuntimeException failure) {
        return failure instanceof ScheduleConflictGuard.Conflict
                ? ((ScheduleConflictGuard.Conflict) failure).message(activity)
                : failure instanceof IllegalArgumentException || failure instanceof SecurityException
                || failure instanceof IllegalStateException ? failure.getMessage()
                : "Chưa lưu được. Vui lòng thử lại.";
    }

    private interface Picked { void on(String day); }

    private static String label(String name, String day) {
        return name + ": " + (day.isEmpty() ? "chọn ngày" : day);
    }

    private static void pick(Activity activity, String current, Picked picked) {
        Calendar day = Calendar.getInstance();
        String key = DatabaseHelper.dateKey(current);
        if (key != null && key.matches("\\d{8}")) day.set(Integer.parseInt(key.substring(0, 4)),
                Integer.parseInt(key.substring(4, 6)) - 1, Integer.parseInt(key.substring(6)));
        new DatePickerDialog(activity, (view, year, month, date) ->
                picked.on(String.format(Locale.ROOT, "%02d/%02d/%04d", date, month + 1, year)),
                day.get(Calendar.YEAR), day.get(Calendar.MONTH), day.get(Calendar.DAY_OF_MONTH)).show();
    }
}
