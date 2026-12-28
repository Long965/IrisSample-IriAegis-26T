package com.iritech.irissample;

import android.text.InputFilter;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

/** Hộp thoại đánh dấu vắng có phép và loại buổi quét nhầm; dùng chung cho các màn chuyên cần. */
final class AbsenceDialogs {
    private AbsenceDialogs() { }

    /** Các buổi vắng của một sinh viên; bấm một ngày để đánh dấu hoặc bỏ có phép. */
    static void absences(AppCompatActivity activity, String subjectId, AttendanceSummary.Row row, Runnable changed) {
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle(row.fullName + " (" + row.studentId + ")\n" + row.absenceText())
                .setNegativeButton("Đóng", null);
        dialog.setPositiveButton("Ngày ghi danh", (d, w) -> chooseJoinDate(activity, subjectId, row, changed));
        if (row.absent() > 0) dialog.setNeutralButton("Soạn email nhắc", (d, w) -> {
            if (row.email.trim().isEmpty()) {
                AppNotice.makeText(activity, "Sinh viên chưa có email", Toast.LENGTH_SHORT).show();
                return;
            }
            AttendanceReminderMail.personal(activity, AttendanceSummary.subjectName(
                    DatabaseHelper.getInstance(activity), subjectId), subjectId, row);
        });
        List<String> days = new ArrayList<>(row.absentDays);
        days.addAll(row.excusedDays.keySet());
        if (days.isEmpty()) {
            dialog.setMessage("Chưa vắng buổi nào").show();
            return;
        }
        java.util.Collections.sort(days, (a, b) -> AttendanceAdjustments.key(a).compareTo(AttendanceAdjustments.key(b)));
        CharSequence[] labels = new CharSequence[days.size()];
        for (int i = 0; i < labels.length; i++) {
            String reason = row.excusedDays.get(days.get(i));
            labels[i] = days.get(i) + (reason == null ? " • Vắng" : " • Có phép: " + reason);
        }
        dialog.setItems(labels, (d, which) -> {
            String day = days.get(which);
            String reason = row.excusedDays.get(day);
            if (reason == null) askReason(activity, subjectId, row, day, changed);
            else confirmRemove(activity, subjectId, row, day, reason, changed);
        }).show();
    }

    private static void chooseJoinDate(AppCompatActivity activity, String subjectId, AttendanceSummary.Row row,
                                       Runnable changed) {
        java.util.Calendar date = java.util.Calendar.getInstance(SmartSchedulePlanner.ZONE);
        if (row.joined != null) date.set(Integer.parseInt(row.joined.substring(0, 4)),
                Integer.parseInt(row.joined.substring(4, 6)) - 1, Integer.parseInt(row.joined.substring(6)));
        android.app.DatePickerDialog picker = new android.app.DatePickerDialog(activity, (v, y, m, d) -> {
            String label = String.format(java.util.Locale.ROOT, "%02d/%02d/%04d", d, m + 1, y);
            new AlertDialog.Builder(activity).setTitle("Tính chuyên cần từ " + label + "?")
                    .setMessage(row.fullName + " sẽ không bị tính vắng trước ngày này. Đồng bộ khi kết nối máy chủ.")
                    .setPositiveButton("Lưu", (x, w) -> apply(activity, subjectId, changed, "Đã lưu ngày ghi danh",
                            () -> AttendanceAdjustments.setJoinDate(activity, subjectId, row.studentId, label)))
                    .setNegativeButton("Hủy", null).show();
        }, date.get(java.util.Calendar.YEAR), date.get(java.util.Calendar.MONTH), date.get(java.util.Calendar.DAY_OF_MONTH));
        if (row.joined != null) picker.setButton(android.content.DialogInterface.BUTTON_NEUTRAL, "Tính cả kỳ",
                (d, w) -> apply(activity, subjectId, changed, "Đã tính cả kỳ",
                        () -> AttendanceAdjustments.setJoinDate(activity, subjectId, row.studentId, null)));
        picker.show();
    }

    private static void askReason(AppCompatActivity activity, String subjectId, AttendanceSummary.Row row,
                                  String day, Runnable changed) {
        EditText input = new EditText(activity);
        input.setId(R.id.absenceReason);
        input.setHint("Lý do, ví dụ: ốm có giấy khám");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(AttendanceAdjustments.MAX_REASON)});
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Vắng có phép ngày " + day)
                .setView(boxed(activity, input))
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Hủy", null)
                .create();
        dialog.show();
        // Chưa nhập lý do thì giữ hộp thoại lại.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (input.getText().toString().trim().isEmpty()) {
                input.setError("Cần nhập lý do");
                return;
            }
            dialog.dismiss();
            apply(activity, subjectId, changed, "Đã đánh dấu có phép", () -> AttendanceAdjustments.excuse(activity,
                    subjectId, row.studentId, day, input.getText().toString()));
        });
    }

    private static void confirmRemove(AppCompatActivity activity, String subjectId, AttendanceSummary.Row row,
                                      String day, String reason, Runnable changed) {
        new AlertDialog.Builder(activity)
                .setTitle("Bỏ dấu có phép ngày " + day + "?")
                .setMessage("Lý do đã ghi: " + reason + "\nBuổi này sẽ được tính là vắng.")
                .setPositiveButton("Bỏ có phép", (d, w) -> apply(activity, subjectId, changed, "Đã bỏ dấu có phép",
                        () -> AttendanceAdjustments.unexcuse(activity, subjectId, row.studentId, day)))
                .setNegativeButton("Hủy", null).show();
    }

    /** Mọi buổi của môn; bấm một buổi để loại khỏi thống kê hoặc khôi phục. */
    static void sessions(AppCompatActivity activity, String subjectId, Runnable changed) {
        DatabaseHelper helper = DatabaseHelper.getInstance(activity);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)) return;
        AttendanceSummary summary = AttendanceSummary.of(helper, subjectId);
        List<String> days = new ArrayList<>(summary.sessionDays);
        days.addAll(summary.ignoredDays);
        AlertDialog.Builder dialog = new AlertDialog.Builder(activity)
                .setTitle("Các buổi đã điểm danh").setNegativeButton("Đóng", null)
                .setNeutralButton("Thêm buổi", (d, w) -> chooseSession(activity, subjectId, summary, changed));
        if (days.isEmpty()) {
            dialog.setMessage("Môn học chưa có buổi điểm danh nào").show();
            return;
        }
        java.util.Collections.sort(days, (a, b) -> AttendanceAdjustments.key(b).compareTo(AttendanceAdjustments.key(a)));
        CharSequence[] labels = new CharSequence[days.size()];
        for (int i = 0; i < labels.length; i++) {
            String day = days.get(i);
            if (summary.ignoredDays.contains(day)) {
                labels[i] = day + " • Đã loại khỏi thống kê";
                continue;
            }
            int present = 0, eligible = 0;
            for (AttendanceSummary.Row row : summary.rows) {
                if (!row.eligible(day)) continue;
                eligible++;
                if (!row.absentDays.contains(day) && !row.excusedDays.containsKey(day)) present++;
            }
            labels[i] = day + " • Có mặt " + present + "/" + eligible;
        }
        dialog.setItems(labels, (d, which) -> {
            String day = days.get(which);
            boolean ignore = !summary.ignoredDays.contains(day);
            AlertDialog.Builder options = new AlertDialog.Builder(activity);
            if (day.length() > 10) options.setNeutralButton("Gộp ca", (x, w) ->
                    new AlertDialog.Builder(activity).setTitle("Gộp " + day + " vào ca trước?")
                            .setMessage("Giữ nguyên các lượt quét. Dấu vắng có phép và trạng thái loại riêng của ca này sẽ bị xóa.")
                            .setNegativeButton("Hủy", null)
                            .setPositiveButton("Gộp ca", (confirm, button) -> apply(activity, subjectId, changed, "Đã gộp ca",
                                    () -> AttendanceAdjustments.mergeShift(activity, subjectId, day))).show());
            options.setTitle(ignore ? "Loại buổi " + day + "?" : "Khôi phục buổi " + day + "?")
                    .setMessage(ignore ? "Dùng khi quét nhầm ngoài giờ học. Buổi này không còn tính vào số buổi "
                            + "và tỉ lệ vắng. Lượt điểm danh đã lưu vẫn được giữ, khôi phục lại được."
                            : "Buổi này sẽ được tính lại vào số buổi và tỉ lệ vắng.")
                    .setPositiveButton(ignore ? "Loại buổi" : "Khôi phục", (x, w) -> apply(activity, subjectId, changed,
                            ignore ? "Đã loại buổi " + day : "Đã khôi phục buổi " + day,
                            () -> AttendanceAdjustments.setIgnored(activity, subjectId, day, ignore)))
                    .setNegativeButton("Hủy", null).show();
        }).show();
    }

    private static void chooseSession(AppCompatActivity activity, String subjectId,
                                      AttendanceSummary summary, Runnable changed) {
        java.util.Calendar today = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        new android.app.DatePickerDialog(activity, (picker, year, month, day) -> {
            String date = String.format(java.util.Locale.ROOT, "%02d/%02d/%04d", day, month + 1, year);
            if (summary.ignoredDays.contains(date)) {
                AppNotice.makeText(activity, "Hãy khôi phục buổi đã loại trước", Toast.LENGTH_LONG).show();
            } else if (summary.sessionDays.contains(date)) {
                new android.app.TimePickerDialog(activity, (clock, h, m) ->
                        confirmSession(activity, subjectId, date + String.format(java.util.Locale.ROOT,
                                " %02d:%02d", h, m), changed), 13, 0, true).show();
            } else confirmSession(activity, subjectId, date, changed);
        }, today.get(java.util.Calendar.YEAR), today.get(java.util.Calendar.MONTH),
                today.get(java.util.Calendar.DAY_OF_MONTH)).show();
    }

    private static void confirmSession(AppCompatActivity activity, String subjectId, String label, Runnable changed) {
        new AlertDialog.Builder(activity).setTitle("Thêm buổi " + label + "?")
                .setMessage((label.length() == 10 ? "Ngày chưa có lượt quét. "
                        : "Các lượt quét từ giờ này đến trước ca kế tiếp sẽ thuộc ca mới. ")
                        + "Sinh viên thuộc lớp chưa điểm danh sẽ được tính vắng. Đồng bộ khi kết nối máy chủ.")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Thêm buổi", (d, w) -> apply(activity, subjectId, changed, "Đã thêm buổi",
                        () -> AttendanceAdjustments.addSession(activity, subjectId, label))).show();
    }

    /** Tổng số buổi cả kì, để tính mỗi sinh viên còn được vắng mấy buổi. */
    static void plannedSessions(AppCompatActivity activity, String subjectId, Runnable changed) {
        int current = AttendanceAdjustments.plannedSessions(
                DatabaseHelper.getInstance(activity).getReadableDatabase(), subjectId);
        EditText input = new EditText(activity);
        input.setId(R.id.plannedSessions);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setHint("Ví dụ: 15");
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});
        if (current > 0) input.setText(String.valueOf(current));
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("Tổng số buổi cả kì")
                .setMessage("Dùng để tính mỗi sinh viên còn được vắng mấy buổi trước khi quá "
                        + AttendanceSummary.DANGER_PERCENT + "%. Để trống nếu không muốn hiện.")
                .setView(boxed(activity, input))
                .setPositiveButton("Lưu", null)
                .setNegativeButton("Hủy", null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String typed = input.getText().toString().trim();
            int sessions = typed.isEmpty() ? 0 : Integer.parseInt(typed);
            if (sessions > AttendanceAdjustments.MAX_SESSIONS || (!typed.isEmpty() && sessions == 0)) {
                input.setError("Nhập từ 1 đến " + AttendanceAdjustments.MAX_SESSIONS);
                return;
            }
            dialog.dismiss();
            apply(activity, subjectId, changed, "Đã lưu", () ->
                    AttendanceAdjustments.setPlannedSessions(activity, subjectId, sessions));
        });
    }

    private static LinearLayout boxed(AppCompatActivity activity, EditText input) {
        FeatureUi.input(input);
        LinearLayout box = new LinearLayout(activity);
        int side = FeatureUi.dp(activity, 20);
        box.setPadding(side, FeatureUi.dp(activity, 8), side, 0);
        box.addView(input);
        return box;
    }

    private static void apply(AppCompatActivity activity, String subjectId, Runnable changed, String done, Runnable write) {
        try {
            write.run();
        } catch (RuntimeException failure) {
            AppNotice.makeText(activity, failure.getMessage() == null ? "Chưa lưu được" : failure.getMessage(),
                    Toast.LENGTH_LONG).show();
            return;
        }
        AppNotice.makeText(activity, done, Toast.LENGTH_SHORT).show();
        AttendanceCalendarSync.publish(activity, subjectId, true);
        changed.run();
    }
}
