package com.iritech.irissample;

/** Môn nào đang đến giờ học: từ 15 phút trước giờ vào đến hết hạn điểm danh muộn. */
public final class ClassTime {
    private static final int EARLY_MINUTES = 15;

    private ClassTime() { }

    public static boolean isNow(String timeSlot) {
        if (!AttendanceTimeUtils.isValidTimeSlot(timeSlot)
                || !AttendanceTimeUtils.isScheduledToday(timeSlot)) return false;
        AttendanceTimeUtils.TimeWindow window = AttendanceTimeUtils.parseTimeSlot(timeSlot);
        return within(window.startTime, window.lateLimit, AttendanceTimeUtils.getCurrentTimeHms());
    }

    static boolean within(String start, String lateLimit, String now) {
        return seconds(now) >= seconds(start) - EARLY_MINUTES * 60 && seconds(now) <= seconds(lateLimit);
    }

    private static int seconds(String hms) {
        String[] parts = hms.split(":");
        return Integer.parseInt(parts[0]) * 3600 + Integer.parseInt(parts[1]) * 60
                + (parts.length > 2 ? Integer.parseInt(parts[2]) : 0);
    }
}
