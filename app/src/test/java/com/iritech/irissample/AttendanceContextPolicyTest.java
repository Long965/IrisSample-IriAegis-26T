package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class AttendanceContextPolicyTest {
    private AttendanceContextPolicy.Verdict gps(double lat, double accuracy, long age, boolean mock) {
        return AttendanceContextPolicy.evaluate(AttendanceContextPolicy.Mode.GPS, 10, 106, 100, "",
                lat, 106, accuracy, age, mock, true, null);
    }
    @Test public void gpsRejectsOldMockInaccurateAndOutsideFixes() {
        assertEquals(AttendanceContextPolicy.Verdict.PASS, gps(10, 5, 100, false));
        assertEquals(AttendanceContextPolicy.Verdict.OUTSIDE, gps(11, 5, 100, false));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, gps(10, 101, 100, false));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, gps(10, 5, 30001, false));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, gps(10, 5, -1, false));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, gps(10, 5, 100, true));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, gps(Double.NaN, 5, 100, false));
    }
    @Test public void wifiRequiresRealBssidAndBothDoesNotSilentlyFallback() {
        for (String value : new String[]{null, "", "Classroom", "02:00:00:00:00:00", "ff:ff:ff:ff:ff:ff"})
            assertFalse(AttendanceContextPolicy.validBssid(value));
        assertEquals(AttendanceContextPolicy.Verdict.PASS, AttendanceContextPolicy.evaluate(
                AttendanceContextPolicy.Mode.WIFI, 0, 0, 0, "12:34:56:78:9a:bc", 0, 0, 0, -1, false, false, "12:34:56:78:9A:BC"));
        assertEquals(AttendanceContextPolicy.Verdict.OUTSIDE, AttendanceContextPolicy.evaluate(
                AttendanceContextPolicy.Mode.WIFI, 0, 0, 0, "12:34:56:78:9a:bc", 0, 0, 0, -1, false, false, "12:34:56:78:9a:bd"));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, AttendanceContextPolicy.evaluate(
                AttendanceContextPolicy.Mode.BOTH, 10, 106, 100, "12:34:56:78:9a:bc", 10, 106, 5, 100, false, true, null));
    }
    @Test public void offRemainsBackwardsCompatibleAndUnknownModesFailClosed() {
        assertEquals(AttendanceContextPolicy.Verdict.PASS, AttendanceContextPolicy.evaluate(
                AttendanceContextPolicy.Mode.OFF, 0, 0, 0, null, 0, 0, 0, -1, true, false, null));
        assertEquals(AttendanceContextPolicy.Verdict.UNAVAILABLE, AttendanceContextPolicy.evaluate(
                null, 0, 0, 0, null, 0, 0, 0, -1, true, false, null));
    }
}
