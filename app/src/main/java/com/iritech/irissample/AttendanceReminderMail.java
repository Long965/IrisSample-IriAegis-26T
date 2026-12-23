package com.iritech.irissample;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.List;

/** Soạn sẵn email nhắc chuyên cần trong ứng dụng mail; giảng viên đọc lại rồi tự bấm gửi. */
final class AttendanceReminderMail {
    private AttendanceReminderMail() { }

    /** Một email chung: sinh viên ở BCC để không thấy địa chỉ của nhau, không nêu tỉ lệ của riêng ai. */
    static void group(AppCompatActivity activity, String subjectName, String subjectId, List<String> emails) {
        String[] to = emails.toArray(new String[0]);
        open(activity, "bcc", Intent.EXTRA_BCC, to, title(subjectName, subjectId),
                "Chào bạn,\n\nBạn đang vắng gần hoặc quá " + AttendanceSummary.DANGER_PERCENT
                        + "% số buổi của môn " + subjectName + ". Bạn chú ý đi học đầy đủ, "
                        + "nếu có nhầm lẫn hãy phản hồi sớm cho giảng viên.\n\nTrân trọng.");
    }

    /** Email riêng cho một sinh viên, kèm các ngày vắng của chính sinh viên đó. */
    static void personal(AppCompatActivity activity, String subjectName, String subjectId, AttendanceSummary.Row row) {
        open(activity, "to", Intent.EXTRA_EMAIL, new String[]{row.email.trim()}, title(subjectName, subjectId),
                personalBody(subjectName, row));
    }

    static String personalBody(String subjectName, AttendanceSummary.Row row) {
        StringBuilder body = new StringBuilder("Chào ").append(row.fullName).append(" (").append(row.studentId)
                .append("),\n\nBạn đã vắng ").append(row.absent()).append('/').append(row.total)
                .append(" buổi (").append(row.absentPercent()).append("%) của môn ").append(subjectName).append(":\n");
        for (String day : row.absentDays) body.append("- ").append(day).append('\n');
        if (row.excused() > 0) body.append("Buổi có phép (không tính): ")
                .append(TextUtils.join(", ", row.excusedDays.keySet())).append('\n');
        return body.append("\nBạn chú ý đi học đầy đủ, nếu có nhầm lẫn hãy phản hồi sớm cho giảng viên.\n\nTrân trọng.")
                .toString();
    }

    private static String title(String subjectName, String subjectId) {
        return "Nhắc chuyên cần môn " + subjectName + " (" + subjectId + ")";
    }

    private static void open(AppCompatActivity activity, String field, String extra, String[] to,
                             String title, String body) {
        // Địa chỉ lặp lại trong URI vì có ứng dụng mail bỏ qua extra.
        Intent mail = new Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:?" + field + "="
                + Uri.encode(TextUtils.join(",", to), "@,")
                + "&subject=" + Uri.encode(title) + "&body=" + Uri.encode(body)));
        mail.putExtra(extra, to);
        mail.putExtra(Intent.EXTRA_SUBJECT, title);
        mail.putExtra(Intent.EXTRA_TEXT, body);
        try {
            activity.startActivity(mail);
        } catch (ActivityNotFoundException noMailApp) {
            AppNotice.makeText(activity, "Máy chưa cài ứng dụng email", Toast.LENGTH_LONG).show();
        }
    }
}
