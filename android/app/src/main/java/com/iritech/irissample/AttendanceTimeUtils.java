package com.iritech.irissample;

import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tính khung giờ điểm danh dựa trên ca học (time_slot) của môn học.
 * Định dạng time_slot: "Thứ 2 - 7:00 đến 9:00"
 *
 * Quy tắc:
 * - [Bắt đầu, Bắt đầu+15p]     : ON_TIME_WINDOW - cho điểm danh đúng giờ
 * - (Bắt đầu+15p, Kết thúc]    : WAIT_END        - chặn, chờ cuối buổi
 * - (Kết thúc, Kết thúc+15p]   : LATE_WINDOW     - cho điểm danh muộn
 * - Ngoài các khung trên       : CLOSED          - chặn, ngoài giờ điểm danh
 */
public class AttendanceTimeUtils {

    public static final String STATUS_ON_TIME_WINDOW = "ON_TIME_WINDOW";
    public static final String STATUS_WAIT_END        = "WAIT_END";
    public static final String STATUS_LATE_WINDOW     = "LATE_WINDOW";
    public static final String STATUS_CLOSED          = "CLOSED";

    public static class TimeWindow {
        public final String startTime;   // giờ bắt đầu ca học
        public final String onTimeLimit; // startTime + 15p
        public final String endTime;     // giờ kết thúc ca học
        public final String lateLimit;   // endTime + 15p
        public final int dayOfWeek;       // Calendar day, 0 when no weekday was supplied
        public final boolean configured;

        public TimeWindow(String startTime, String onTimeLimit, String endTime, String lateLimit,
                          int dayOfWeek, boolean configured) {
            this.startTime = startTime;
            this.onTimeLimit = onTimeLimit;
            this.endTime = endTime;
            this.lateLimit = lateLimit;
            this.dayOfWeek = dayOfWeek;
            this.configured = configured;
        }
    }

    /**
     * Parse "Thứ 2 - 7:00 đến 9:00" -> khung giờ điểm danh.
     * Môn chưa cấu hình ca học được điểm danh không giới hạn giờ.
     */
    public static TimeWindow parseTimeSlot(String timeSlotStr) {
        String startTime = "08:00:00";
        String endTime = "09:00:00";
        int dayOfWeek = 0;
        boolean configured = false;

        if (timeSlotStr != null) {
            try {
                String slot = timeSlotStr.trim().toLowerCase(Locale.ROOT);
                if (!slot.matches("^(thứ\\s*[2-7]|chủ nhật)\\s*-\\s*\\d{1,2}:\\d{2}\\s+đến\\s+\\d{1,2}:\\d{2}$"))
                    throw new IllegalArgumentException("Invalid time slot format");
                Matcher weekday = Pattern.compile("thứ\\s*([2-7])").matcher(slot);
                if (weekday.find()) dayOfWeek = Integer.parseInt(weekday.group(1));
                else if (slot.contains("chủ nhật")) dayOfWeek = Calendar.SUNDAY;

                String[] parts = slot.split("đến", 2);
                if (parts.length == 2) {
                    Matcher start = Pattern.compile("(\\d{1,2}:\\d{2})").matcher(parts[0]);
                    Matcher end = Pattern.compile("(\\d{1,2}:\\d{2})").matcher(parts[1]);
                    if (start.find() && end.find()) {
                        String parsedStart = toHms(start.group(1));
                        String parsedEnd = toHms(end.group(1));
                        if (parsedStart.compareTo(parsedEnd) < 0) {
                            startTime = parsedStart;
                            endTime = parsedEnd;
                            configured = true;
                        }
                    }
                }
            } catch (RuntimeException ignored) {
                // Ca học không hợp lệ vẫn được coi là chưa cấu hình.
            }
        }

        String onTimeLimit = addMinutes(startTime, 15);
        String lateLimit = addMinutes(endTime, 15);
        return new TimeWindow(startTime, onTimeLimit, endTime, lateLimit,
                dayOfWeek, configured);
    }

    private static String toHms(String hourMinStr) {
        String[] hm = hourMinStr.split(":");
        int hour = Integer.parseInt(hm[0].trim());
        int min = Integer.parseInt(hm[1].trim());
        if (hour < 0 || hour > 23 || min < 0 || min > 59) {
            throw new IllegalArgumentException("Invalid time slot");
        }
        return String.format(Locale.US, "%02d:%02d:00", hour, min);
    }

    private static String addMinutes(String hms, int minutesToAdd) {
        String[] p = hms.split(":");
        int hour = Integer.parseInt(p[0]);
        int min = Integer.parseInt(p[1]) + minutesToAdd;
        hour += min / 60;
        min = min % 60;
        hour = hour % 24; // đề phòng ca học gần nửa đêm
        return String.format(Locale.US, "%02d:%02d:00", hour, min);
    }

    /** Giờ hiện tại theo giờ VN, dạng "HH:mm:ss" để so sánh chuỗi trực tiếp. */
    public static String getCurrentTimeHms() {
        Calendar cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return String.format(Locale.US, "%02d:%02d:%02d",
                cal.get(Calendar.HOUR_OF_DAY),
                cal.get(Calendar.MINUTE),
                cal.get(Calendar.SECOND));
    }

    /** Xác định trạng thái điểm danh tại thời điểm hiện tại so với khung giờ ca học. */
    public static String evaluateCheckinWindow(String currentTimeHms, TimeWindow w) {
        Calendar now = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return evaluateCheckinWindow(currentTimeHms, now.get(Calendar.DAY_OF_WEEK), w);
    }

    public static String evaluateCheckinWindow(String currentTimeHms, int dayOfWeek, TimeWindow w) {
        if (!w.configured) return STATUS_ON_TIME_WINDOW;
        if (w.dayOfWeek != 0 && w.dayOfWeek != dayOfWeek) return STATUS_CLOSED;
        if (currentTimeHms.compareTo(w.startTime) < 0) {
            return STATUS_CLOSED; // chưa tới giờ học
        }
        if (currentTimeHms.compareTo(w.onTimeLimit) <= 0) {
            return STATUS_ON_TIME_WINDOW;
        }
        if (currentTimeHms.compareTo(w.endTime) <= 0) {
            return STATUS_WAIT_END;
        }
        if (currentTimeHms.compareTo(w.lateLimit) <= 0) {
            return STATUS_LATE_WINDOW;
        }
        return STATUS_CLOSED;
    }

    public static String formatVietnamDate(long epochMs) {
        SimpleDateFormat format = new SimpleDateFormat("dd/MM/yyyy", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return format.format(new Date(epochMs));
    }
}
