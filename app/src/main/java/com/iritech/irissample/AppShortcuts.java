package com.iritech.irissample;

import android.content.Intent;

/** Lối tắt khi nhấn giữ icon: đi qua LoginActivity trước rồi mới tới màn đích. */
final class AppShortcuts {
    static final String EXTRA = "app_shortcut";
    static final String COURSES = "com.iritech.irissample.SHORTCUT_COURSES";
    static final String SCHEDULE = "com.iritech.irissample.SHORTCUT_SCHEDULE";

    private AppShortcuts() { }

    /** Chỉ chuyển hai giá trị đã biết, không chuyển dữ liệu lạ từ bên ngoài vào app. */
    static void forward(Intent from, Intent to) {
        String action = from == null ? null : from.getAction();
        if (COURSES.equals(action) || SCHEDULE.equals(action)) to.putExtra(EXTRA, action);
    }
}
