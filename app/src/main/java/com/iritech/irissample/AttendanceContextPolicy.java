package com.iritech.irissample;

import java.util.Locale;

/** Device-local presence signal, not proof of identity or server-enforced attendance. */
final class AttendanceContextPolicy {
    enum Mode { OFF, GPS, WIFI, BOTH }
    enum Verdict { PASS, OUTSIDE, UNAVAILABLE }

    static boolean validBssid(String value) {
        return value != null && value.matches("(?i)[0-9a-f]{2}(:[0-9a-f]{2}){5}")
                && !value.equalsIgnoreCase("02:00:00:00:00:00")
                && !value.equalsIgnoreCase("00:00:00:00:00:00")
                && !value.equalsIgnoreCase("ff:ff:ff:ff:ff:ff");
    }

    static Verdict evaluate(Mode mode, double lat, double lon, double radius, String expectedBssid,
                            double observedLat, double observedLon, double accuracy, long ageMs,
                            boolean mock, boolean hasFix, String actualBssid) {
        if (mode == null) return Verdict.UNAVAILABLE;
        if (mode == Mode.OFF) return Verdict.PASS;
        if (mode == Mode.GPS || mode == Mode.BOTH) {
            if (!coordinates(lat, lon) || !coordinates(observedLat, observedLon)
                    || !finite(radius) || radius < 10 || radius > 2000 || !hasFix || mock
                    || !finite(accuracy) || accuracy <= 0 || accuracy > 100 || accuracy > radius
                    || ageMs < 0 || ageMs > 30000) return Verdict.UNAVAILABLE;
            double p1 = Math.toRadians(lat), p2 = Math.toRadians(observedLat);
            double dp = p2 - p1, dl = Math.toRadians(observedLon - lon);
            double a = Math.sin(dp / 2) * Math.sin(dp / 2)
                    + Math.cos(p1) * Math.cos(p2) * Math.sin(dl / 2) * Math.sin(dl / 2);
            double distance = 6371000 * 2 * Math.asin(Math.sqrt(Math.max(0, Math.min(1, a))));
            // Conservative uncertainty margin; GPS accuracy is statistical, not a guarantee.
            if (distance + accuracy > radius) return Verdict.OUTSIDE;
        }
        if (mode == Mode.WIFI || mode == Mode.BOTH) {
            if (!validBssid(expectedBssid) || !validBssid(actualBssid)) return Verdict.UNAVAILABLE;
            if (!expectedBssid.toLowerCase(Locale.ROOT).equals(actualBssid.toLowerCase(Locale.ROOT)))
                return Verdict.OUTSIDE;
        }
        return Verdict.PASS;
    }

    static boolean coordinates(double lat, double lon) {
        return finite(lat) && finite(lon) && lat >= -90 && lat <= 90 && lon >= -180 && lon <= 180;
    }
    private static boolean finite(double value) { return !Double.isNaN(value) && !Double.isInfinite(value); }
}
