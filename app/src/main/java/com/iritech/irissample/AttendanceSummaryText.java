package com.iritech.irissample;

import android.content.Context;

/** Cửa cho lớp ở package adapter lấy dòng cảnh báo của một môn. */
public final class AttendanceSummaryText {
    private AttendanceSummaryText() { }

    public static boolean canCheckin(Context context, String subjectId) {
        return AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subjectId);
    }

    public static String of(Context context, String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)) return "";
        return AttendanceSummary.of(helper, subjectId).warningText();
    }
}
