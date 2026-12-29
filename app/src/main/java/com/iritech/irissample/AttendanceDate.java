package com.iritech.irissample;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Date-only attendance contract. Parsing never converts through a timestamp/timezone. */
public final class AttendanceDate {
    private AttendanceDate() {}

    /** Strict ISO or legacy calendar date to ISO; null means missing/invalid, never a guessed day. */
    public static String toIso(String value) {
        if (value == null) return null;
        final String iso;
        if (value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) {
            iso = value;
        } else if (value.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}")) {
            iso = value.substring(6) + "-" + value.substring(3, 5) + "-" + value.substring(0, 2);
        } else return null;

        int year = Integer.parseInt(iso.substring(0, 4));
        int month = Integer.parseInt(iso.substring(5, 7));
        int day = Integer.parseInt(iso.substring(8, 10));
        if (year == 0 || month < 1 || month > 12 || day < 1) return null;
        boolean leap = year % 4 == 0 && (year % 100 != 0 || year % 400 == 0);
        int days = month == 2 ? (leap ? 29 : 28)
                : (month == 4 || month == 6 || month == 9 || month == 11 ? 30 : 31);
        return day <= days ? iso : null;
    }

    /** UI-only representation; do not persist or send this string. */
    public static String toDisplay(String value) {
        String iso = toIso(value);
        return iso == null ? null : iso.substring(8) + "/" + iso.substring(5, 7) + "/" + iso.substring(0, 4);
    }

    /** Preserve the existing attendance business clock, independent of the device timezone/locale. */
    public static String formatVietnam(Date instant) {
        if (instant == null) throw new IllegalArgumentException("Missing attendance instant");
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        return format.format(instant);
    }
}
