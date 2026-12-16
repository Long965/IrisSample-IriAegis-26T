package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;

import androidx.appcompat.app.AlertDialog;

/** Lời hướng dẫn hiện đúng một lần cho mỗi màn hình, cho các thao tác khó tự phát hiện. */
final class FirstTimeHint {
    static final String STUDENT_HOLD = "Nhấn giữ một sinh viên để sao chép mã hoặc email.";

    private FirstTimeHint() { }

    static void show(Activity activity, String key, String message) {
        SharedPreferences seen = activity.getSharedPreferences("first_time_hints", Context.MODE_PRIVATE);
        if (seen.getBoolean(key, false)) return;
        seen.edit().putBoolean(key, true).apply();
        new AlertDialog.Builder(activity)
                .setTitle("Mẹo")
                .setMessage(message)
                .setPositiveButton("Đã hiểu", null)
                .show();
    }
}
