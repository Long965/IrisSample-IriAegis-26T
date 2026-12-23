package com.iritech.irissample;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.database.Cursor;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import java.util.ArrayList;
import java.util.List;

/** Nhấn giữ một sinh viên để sao chép mã hoặc email. */
final class CopyStudentInfo {
    private CopyStudentInfo() { }

    static void show(Context context, String studentId) {
        String email = "";
        try (Cursor cursor = DatabaseHelper.getInstance(context).getReadableDatabase()
                .rawQuery("SELECT email FROM students WHERE student_id=?", new String[]{studentId})) {
            if (cursor.moveToFirst() && cursor.getString(0) != null) email = cursor.getString(0).trim();
        }
        List<String> values = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        values.add(studentId);
        labels.add("Sao chép mã: " + studentId);
        if (!email.isEmpty()) {
            values.add(email);
            labels.add("Sao chép email: " + email);
        }
        new AlertDialog.Builder(context)
                .setItems(labels.toArray(new String[0]), (dialog, which) -> {
                    ClipboardManager clipboard =
                            (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
                    clipboard.setPrimaryClip(ClipData.newPlainText("student", values.get(which)));
                    AppNotice.makeText(context, "Đã sao chép", Toast.LENGTH_SHORT).show();
                })
                .show();
    }
}
