package com.iritech.irissample;

import android.app.Activity;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.iritech.irissample.sync.worker.SyncWorkScheduler;

/** Mở lớp kì mới từ một môn đã có: giữ tên, lịch học và giảng viên; danh sách sinh viên là tùy chọn. */
final class NewTermDialog {
    private NewTermDialog() { }

    static void show(Activity activity, String subjectId, Runnable saved) {
        DatabaseHelper helper = DatabaseHelper.getInstance(activity);
        String[] range = {"", ""};
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        int side = FeatureUi.dp(activity, 20);
        box.setPadding(side, FeatureUi.dp(activity, 12), side, 0);

        TextView label = new TextView(activity);
        label.setText("Mã lớp mới");
        FeatureUi.label(label);
        box.addView(label);
        EditText code = new EditText(activity);
        code.setId(R.id.newTermCode);
        code.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        FeatureUi.input(code);
        code.setText(helper.suggestTermCode(subjectId));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.bottomMargin = FeatureUi.dp(activity, 12);
        box.addView(code, gap);
        SemesterDialog.dateButtons(activity, box, range);

        int count = helper.countActiveEnrollments(subjectId);
        CheckBox students = new CheckBox(activity);
        students.setId(R.id.newTermStudents);
        students.setText("Chép cả " + count + " sinh viên của lớp cũ");
        students.setTextSize(16);
        students.setMinHeight(FeatureUi.dp(activity, 48));
        if (count > 0) box.addView(students);

        android.widget.ScrollView scroll = new android.widget.ScrollView(activity);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Mở lớp kì mới\n" + AttendanceSummary.subjectName(helper, subjectId))
                .setView(scroll)
                .setPositiveButton("Mở lớp", null)
                .setNegativeButton("Hủy", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String newId = code.getText().toString().trim();
            try {
                helper.openNewTerm(subjectId, newId, range[0], range[1], students.isChecked());
            } catch (RuntimeException failure) {
                AppNotice.makeText(activity, SemesterDialog.reason(activity, failure), Toast.LENGTH_LONG).show();
                return;
            }
            dialog.dismiss();
            AppNotice.makeText(activity, "Đã mở lớp " + newId, Toast.LENGTH_SHORT).show();
            SyncWorkScheduler.triggerSyncIfServerMode(activity);
            saved.run();
        });
    }
}
