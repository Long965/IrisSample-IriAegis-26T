package com.iritech.irissample;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import java.text.SimpleDateFormat;
import java.util.*;

/** Rank a scan by its class day, keeping early next-day scans after evening scans. */
final class ShiftClock {
    private final String schedule;
    private final Map<String, String> limits = new HashMap<>();
    private final TreeMap<String, String> starts = new TreeMap<>();

    ShiftClock(SQLiteDatabase db, String subject) {
        try (Cursor c = db.rawQuery("SELECT time_slot FROM subjects WHERE subject_id=?", new String[]{subject})) {
            schedule = c.moveToFirst() ? c.getString(0) : null;
        }
        try (Cursor c = db.rawQuery("SELECT day FROM local_class_sessions WHERE subject_id=?", new String[]{subject})) {
            while (c.moveToNext()) {
                String slot = c.getString(0);
                if (slot.length() == 14) starts.put(rank(slot.substring(0,8), slot.substring(9)), slot);
            }
        }
    }

    private String limit(String day) {
        String result = limits.get(day);
        if (result != null) return result;
        result = "";
        if (AttendanceTimeUtils.isValidTimeSlot(schedule)) {
            AttendanceTimeUtils.TimeWindow w = AttendanceTimeUtils.parseTimeSlot(schedule);
            if (w.endTime.compareTo(w.startTime) < 0) {
                SimpleDateFormat date = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
                date.setTimeZone(SmartSchedulePlanner.ZONE);
                try {
                    SmartSchedulePlanner.Course course = new SmartSchedulePlanner.Course("", "", schedule, null, null);
                    for (SmartSchedulePlanner.Occurrence row : SmartSchedulePlanner.upcoming(
                            Collections.singletonList(course), date.parse(day).getTime(), 1)) {
                        if (date.format(new Date(row.start)).equals(day)) result = w.lateLimit.substring(0,5);
                    }
                } catch (java.text.ParseException ignored) { /* Unscheduled legacy row. */ }
            }
        }
        limits.put(day, result);
        return result;
    }

    String rank(String day, String clock) {
        if (clock == null || clock.length() < 5) return day;
        return day + (clock.substring(0,5).compareTo(limit(day)) <= 0 ? "1" : "0") + clock;
    }

    String slot(String day, String clock) {
        Map.Entry<String,String> match = starts.floorEntry(rank(day, clock));
        return match == null || !match.getValue().startsWith(day) ? day : match.getValue();
    }

    String wallTime(String slot) {
        if (slot.length() == 8 || slot.substring(9).compareTo(limit(slot.substring(0, 8))) > 0) return slot;
        SimpleDateFormat format = new SimpleDateFormat("yyyyMMdd HH:mm", Locale.ROOT);
        format.setTimeZone(SmartSchedulePlanner.ZONE);
        try {
            Calendar time = Calendar.getInstance(SmartSchedulePlanner.ZONE, Locale.ROOT);
            time.setTime(format.parse(slot));
            time.add(Calendar.DATE, 1);
            return format.format(time.getTime());
        } catch (java.text.ParseException invalid) {
            throw new IllegalArgumentException("Ca không hợp lệ", invalid);
        }
    }

    String previous(String slot) {
        String day = slot.substring(0,8);
        Map.Entry<String,String> match = starts.lowerEntry(rank(day, slot.substring(9)));
        return match == null || !match.getValue().startsWith(day) ? day : match.getValue();
    }
}
