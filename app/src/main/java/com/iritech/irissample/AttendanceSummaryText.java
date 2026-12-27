package com.iritech.irissample;

import android.content.Context;

/** Cửa cho lớp ở package adapter lấy dòng cảnh báo của một môn. */
public final class AttendanceSummaryText {
    private AttendanceSummaryText() { }

    public static boolean canCheckin(Context context, String subjectId) {
        return AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subjectId);
    }

    /** Dòng cảnh báo và tỉ lệ có mặt (phần trăm); -1 là chưa có buổi nào hoặc không được xem. */
    public static final class Info {
        public final String warning;
        public final int present;
        Info(String warning, int present) { this.warning = warning; this.present = present; }
    }

    public static Info info(Context context, String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)) return new Info("", -1);
        AttendanceSummary summary = AttendanceSummary.of(helper, subjectId);
        int attended = 0, total = 0;
        for (AttendanceSummary.Row row : summary.rows) { attended += row.attended; total += row.total; }
        return new Info(summary.warningText(), total == 0 ? -1 : Math.round(attended * 100f / total));
    }

    public static String of(Context context, String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        if (!AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)) return "";
        return AttendanceSummary.of(helper, subjectId).warningText();
    }
}
