package com.iritech.irissample;

import org.junit.Test;
import java.util.Calendar;
import java.util.TimeZone;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

public class AttendanceTimeUtilsTest {

    @Test public void rejectsMalformedOrOutOfOrderClassTimes() {
        assertFalse(AttendanceTimeUtils.parseTimeSlot("Thứ 9 - 7:00 đến 9:00").configured);
        assertFalse(AttendanceTimeUtils.parseTimeSlot("Thứ 2 - 25:00 đến 9:00").configured);
        assertFalse(AttendanceTimeUtils.parseTimeSlot("Thứ 2 - 9:00 đến 7:00").configured);
        assertFalse(AttendanceTimeUtils.parseTimeSlot("9:00 đến 10:00").configured);
    }

    @Test
    public void scheduledClassOnlyAcceptsCorrectWeekdayAndWindow() {
        AttendanceTimeUtils.TimeWindow window = AttendanceTimeUtils.parseTimeSlot("Thứ 2 - 7:00 đến 9:00");
        assertEquals(AttendanceTimeUtils.STATUS_ON_TIME_WINDOW,
                AttendanceTimeUtils.evaluateCheckinWindow("07:10:00", Calendar.MONDAY, window));
        assertEquals(AttendanceTimeUtils.STATUS_CLOSED,
                AttendanceTimeUtils.evaluateCheckinWindow("07:10:00", Calendar.TUESDAY, window));
        assertEquals(AttendanceTimeUtils.STATUS_WAIT_END,
                AttendanceTimeUtils.evaluateCheckinWindow("08:00:00", Calendar.MONDAY, window));
        assertEquals(AttendanceTimeUtils.STATUS_LATE_WINDOW,
                AttendanceTimeUtils.evaluateCheckinWindow("09:10:00", Calendar.MONDAY, window));
    }

    @Test
    public void vietnamDateDoesNotFollowDeviceTimezone() {
        TimeZone previous = TimeZone.getDefault();
        try {
            TimeZone.setDefault(TimeZone.getTimeZone("America/Los_Angeles"));
            assertEquals("14/11/2026", AttendanceTimeUtils.formatVietnamDate(1794589200000L));
        } finally {
            TimeZone.setDefault(previous);
        }
    }

    @Test
    public void unscheduledClassRemainsAvailable() {
        AttendanceTimeUtils.TimeWindow window = AttendanceTimeUtils.parseTimeSlot(null);
        assertEquals(AttendanceTimeUtils.STATUS_ON_TIME_WINDOW,
                AttendanceTimeUtils.evaluateCheckinWindow("18:00:00", Calendar.SUNDAY, window));
    }
}
