package com.iritech.irissample;

import java.text.*;
import java.util.*;
import java.util.regex.*;

/** Compares real weekly occurrences in Vietnam time, including overnight tails. */
public final class ScheduleOverlap {
    private ScheduleOverlap() { }
    private static final long DAY = 86400000L;
    private static final TimeZone ZONE = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
    private static Long date(String value) {
        if (value == null || value.trim().isEmpty()) return null;
        for (String pattern : new String[]{"dd/MM/yyyy", "yyyy-MM-dd"}) {
            SimpleDateFormat format = new SimpleDateFormat(pattern, Locale.ROOT);
            format.setTimeZone(ZONE); format.setLenient(false);
            ParsePosition position = new ParsePosition(0);
            Date parsed = format.parse(value, position);
            if (parsed != null && position.getIndex() == value.length()) return parsed.getTime();
        }
        throw new IllegalArgumentException("Ngày học kì không hợp lệ");
    }
    private static final class Schedule {
        long from, to;
        int start, end;
        final Set<Integer> days = new HashSet<>();
        Schedule(String slot, String first, String last) {
            if (!AttendanceTimeUtils.isValidTimeSlot(slot))
                throw new IllegalArgumentException("Không thể xác minh lịch học cũ; hãy sửa lịch trước khi tiếp tục");
            Long f = date(first), t = date(last);
            from = f == null ? Long.MIN_VALUE / 4 : f;
            to = t == null ? Long.MAX_VALUE / 4 : t;
            if (from > to) throw new IllegalArgumentException("Ngày học kì không hợp lệ");
            Matcher times = Pattern.compile("(\\d{1,2}):(\\d{2})").matcher(slot);
            times.find(); start = Integer.parseInt(times.group(1))*60 + Integer.parseInt(times.group(2));
            times.find(); end = Integer.parseInt(times.group(1))*60 + Integer.parseInt(times.group(2));
            if (end < start) end += 1440;
            Matcher day = Pattern.compile("thứ\\s*([2-7])|chủ nhật", Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE).matcher(slot);
            while (day.find()) days.add(day.group(1) == null ? 1 : Integer.parseInt(day.group(1)));
        }
    }
    /** Môn chưa có lịch thì không có gì để kiểm tra. */
    static boolean valid(String slot, String from, String to) {
        if (slot == null || slot.trim().isEmpty()) return true;
        try { new Schedule(slot, from, to); return true; }
        catch (IllegalArgumentException invalid) { return false; }
    }
    static boolean sameSlot(String a, String b) {
        if (Objects.equals(a,b)) return true;
        if (a == null || a.trim().isEmpty()) return b == null || b.trim().isEmpty();
        if (b == null || b.trim().isEmpty()) return false;
        if (!AttendanceTimeUtils.isValidTimeSlot(a) || !AttendanceTimeUtils.isValidTimeSlot(b)) return false;
        Schedule x = new Schedule(a,null,null), y = new Schedule(b,null,null);
        return x.start == y.start && x.end == y.end && x.days.equals(y.days);
    }    public static boolean overlaps(String a, String af, String at, String b, String bf, String bt) {
        if (a == null || a.trim().isEmpty() || b == null || b.trim().isEmpty()) return false;
        Schedule x = new Schedule(a, af, at), y = new Schedule(b, bf, bt);
        for (int offset = -1; offset <= 1; offset++) {
            long lower = Math.max(x.from, y.from - offset*DAY);
            long upper = Math.min(x.to, y.to - offset*DAY);
            if (lower > upper || x.start >= offset*1440 + y.end || offset*1440 + y.start >= x.end) continue;
            // Missing legacy bounds mean unbounded recurrence, as in SmartSchedulePlanner.
            long anchor = lower < -62135596800000L ? (upper > 253402214400000L ? 1704042000000L : upper - 6*DAY) : lower;
            Calendar calendar = Calendar.getInstance(ZONE, Locale.ROOT);
            calendar.setTimeInMillis(anchor);
            for (int i = 0; i < 7 && calendar.getTimeInMillis() <= upper; i++, calendar.add(Calendar.DATE, 1)) {
                int weekday = calendar.get(Calendar.DAY_OF_WEEK);
                int other = Math.floorMod(weekday - 1 + offset, 7) + 1;
                if (x.days.contains(weekday) && y.days.contains(other)) return true;
            }
        }
        return false;
    }
}
