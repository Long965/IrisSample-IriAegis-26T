package com.iritech.irissample;

import com.iritech.irissample.model.AttendanceRecord;
import java.lang.reflect.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class AttendanceReportTimeRobolectricTest {
    private AttendanceManagementActivity activity(String slot) throws Exception {
        AttendanceManagementActivity activity = Robolectric.buildActivity(AttendanceManagementActivity.class).get();
        Field field = AttendanceManagementActivity.class.getDeclaredField("subjectTimeSlotStr");
        field.setAccessible(true); field.set(activity, slot);
        return activity;
    }
    private String[] window(AttendanceManagementActivity activity) throws Exception {
        Method method = AttendanceManagementActivity.class.getDeclaredMethod("computeStartTimeWindow");
        method.setAccessible(true); return (String[]) method.invoke(activity);
    }
    private String status(AttendanceManagementActivity activity, String time, String[] window) throws Exception {
        Method method = AttendanceManagementActivity.class.getDeclaredMethod("classifyCheckinStatus", String.class, String.class, String.class);
        method.setAccessible(true); return (String) method.invoke(activity, time, window[0], window[1]);
    }
    @Test public void overnightReportUsesRecorderWindowAtAndAfterBoundary() throws Exception {
        AttendanceManagementActivity activity = activity("Thứ 6 - 23:50 đến 00:30");
        String[] window = window(activity);
        assertEquals("00:05:00", window[1]);
        assertEquals(AttendanceRecord.STATUS_ON_TIME, status(activity, "23:50:00", window));
        assertEquals(AttendanceRecord.STATUS_ON_TIME, status(activity, "00:05:00", window));
        assertEquals(AttendanceRecord.STATUS_LATE, status(activity, "00:05:01", window));
        assertEquals(AttendanceRecord.STATUS_LATE, status(activity, "00:35", window));
    }
    @Test public void daytimeReportPreservesLegacyEarlyArrivalClassification() throws Exception {
        AttendanceManagementActivity activity = activity("Thứ 6 - 08:00 đến 10:00");
        String[] window = window(activity);
        assertEquals(AttendanceRecord.STATUS_ON_TIME, status(activity, "07:45:00", window));
        assertEquals(AttendanceRecord.STATUS_ON_TIME, status(activity, "08:15:00", window));
        assertEquals(AttendanceRecord.STATUS_LATE, status(activity, "08:15:01", window));
    }

    @Test public void mixedDateRangeIsInclusiveAndRejectsOutsideDays() throws Exception {
        AttendanceManagementActivity activity = activity("Thứ 6 - 08:00 đến 10:00");
        assertTrue(inRange(activity, "2026-12-03", "03/12/2026", "04/12/2026"));
        assertTrue(inRange(activity, "04/12/2026", "2026-12-03", "2026-12-04"));
        assertFalse(inRange(activity, "2026-12-02", "03/12/2026", "2026-12-04"));
        assertFalse(inRange(activity, "05/12/2026", "2026-12-03", "04/12/2026"));
        assertTrue(inRange(activity, "29/02/2024", "2024-02-29", "2024-02-29"));
    }

    @Test public void invalidAndReversedRangesDoNotAdmitHistory() throws Exception {
        AttendanceManagementActivity activity = activity("Thứ 6 - 08:00 đến 10:00");
        assertFalse(inRange(activity, "31/02/2026", "01/02/2026", "31/03/2026"));
        assertFalse(inRange(activity, "2026-02-29", "2026-02-01", "2026-03-31"));
        assertFalse(inRange(activity, "2026-12-03 trailing", "2026-12-01", "2026-12-04"));
        assertFalse(inRange(activity, "2026-12-03", "bad", "2026-12-04"));
        assertFalse(inRange(activity, "2026-12-03", "2026-12-04", "2026-12-01"));
        assertFalse(inRange(activity, null, null, null));
        assertTrue(inRange(activity, "2026-12-03", null, null));
    }

    private boolean inRange(AttendanceManagementActivity activity, String date, String start, String end) throws Exception {
        Method method = AttendanceManagementActivity.class.getDeclaredMethod("isDateInRange", String.class, String.class, String.class);
        method.setAccessible(true);
        return (Boolean) method.invoke(activity, date, start, end);
    }
}
