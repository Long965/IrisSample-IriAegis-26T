package com.iritech.irissample;

import com.iritech.irissample.network.ReportJob;
import java.util.*;
import org.junit.Test;
import static org.junit.Assert.*;

public class AttendanceDateTest {
    @Test public void requiredLegacyAndIsoExamplesAreCanonicalAndIdempotent() {
        for (String[] pair : new String[][]{{"28/12/2026","2026-12-28"}, {"2026-12-28","2026-12-28"},
                {"01/01/2027","2027-01-01"}, {"05/09/2027","2027-09-05"}, {"31/12/2026","2026-12-31"},
                {"30/04/2027","2027-04-30"}, {"29/02/2028","2028-02-29"}, {"29/02/2000","2000-02-29"}}) {
            assertEquals(pair[1], AttendanceDate.toIso(pair[0]));
            assertEquals(pair[1], AttendanceDate.toIso(AttendanceDate.toIso(pair[0])));
            assertEquals(pair[1], ReportJob.isoDate(pair[0]));
        }
    }
    @Test public void invalidCalendarDatesAndFormatsNeverRollOverOrGuess() {
        for (String value : new String[]{null, "", " ", "2026/12/28", "28-12-2026", "2026-1-01", "1/01/2027",
                "2026-12-28suffix", "2026-12-28T00:00:00Z", " 2026-12-28", "2026-12-28 ",
                "2027-02-29", "29/02/1900", "31/02/2026", "2026-04-31", "2026-00-10", "2026-13-01",
                "2026-01-00", "0000-01-01", "٢٠٢٦-١٢-٢٨"}) {
            assertNull(value, AttendanceDate.toIso(value)); assertNull(AttendanceDate.toDisplay(value));
            assertNull(ReportJob.isoDate(value));
        }
    }
    @Test public void displayRemainsLegacyWhileWireIsIso() {
        assertEquals("28/12/2026", AttendanceDate.toDisplay("2026-12-28"));
        assertEquals("28/12/2026", AttendanceDate.toDisplay("28/12/2026"));
    }
    @Test public void calendarParsingIsIndependentOfDeviceTimezoneAndLocale() {
        TimeZone saved = TimeZone.getDefault(); Locale locale = Locale.getDefault();
        try {
            for (String zone : new String[]{"UTC", "America/Los_Angeles", "Pacific/Kiritimati", "Asia/Ho_Chi_Minh"}) {
                TimeZone.setDefault(TimeZone.getTimeZone(zone)); Locale.setDefault(new Locale("th", "TH"));
                assertEquals("2028-02-29", AttendanceDate.toIso("29/02/2028"));
                assertEquals("2026-12-31", AttendanceDate.formatVietnam(utc(2026,12,31,16,59,59)));
                assertEquals("2027-01-01", AttendanceDate.formatVietnam(utc(2026,12,31,17,0,0)));
            }
        } finally { TimeZone.setDefault(saved); Locale.setDefault(locale); }
    }
    @Test public void vietnamClockKeepsLeapDayAcrossMidnight() {
        assertEquals("2028-02-29", AttendanceDate.formatVietnam(utc(2028,2,28,17,0,0)));
        assertEquals("2028-03-01", AttendanceDate.formatVietnam(utc(2028,2,29,17,0,0)));
    }
    @Test(expected = IllegalArgumentException.class) public void missingInstantIsRejected() {
        AttendanceDate.formatVietnam(null);
    }
    private static Date utc(int year, int month, int day, int hour, int minute, int second) {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"), Locale.ROOT);
        c.clear(); c.set(year, month-1, day, hour, minute, second); return c.getTime();
    }
}
