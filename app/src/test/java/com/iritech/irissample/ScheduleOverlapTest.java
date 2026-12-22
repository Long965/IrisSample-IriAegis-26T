package com.iritech.irissample;
import org.junit.Test;
import static org.junit.Assert.*;
public class ScheduleOverlapTest {
    private boolean overlap(String a,String b) {
        return ScheduleOverlap.overlaps(a,"2026-12-01","2026-12-31",b,"01/12/2026","31/12/2026");
    }
    @Test public void partialAndContained() {
        assertTrue(overlap("Thứ 2 - 7:00 đến 9:00","Thứ 2 - 08:00 đến 10:00"));
        assertTrue(overlap("Thứ 2 - 7:00 đến 9:00","Thứ 2 - 07:30 đến 08:30"));
    }
    @Test public void adjacentAndDifferentDays() {
        assertFalse(overlap("Thứ 2 - 7:00 đến 9:00","Thứ 2 - 09:00 đến 11:00"));
        assertFalse(overlap("Thứ 2 - 7:00 đến 9:00","Thứ 3 - 07:00 đến 09:00"));
    }
    @Test public void multipleDaysAndSundayTail() {
        assertTrue(overlap("Thứ 2, Thứ 4 - 7:00 đến 9:00","Thứ 4 - 08:00 đến 10:00"));
        assertTrue(overlap("Chủ nhật - 23:00 đến 01:00","Thứ 2 - 00:30 đến 02:00"));
    }
    @Test public void noActualSessionAndDisjointTerms() {
        assertFalse(ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00","2026-12-01","2026-12-02","Thứ 2 - 7:00 đến 9:00","2026-12-01","2026-12-02"));
        assertFalse(ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00","2026-12-01","2026-12-31","Thứ 2 - 7:00 đến 9:00","2027-01-01","2027-01-31"));
    }
    @Test public void legacyBoundsAndMissingSlot() {
        assertTrue(ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00",null,null,"Thứ 2 - 7:00 đến 9:00",null,null));
        assertFalse(overlap(null,"Thứ 2 - 7:00 đến 9:00"));
    }
    @Test public void semesterLastDayTail() {
        assertTrue(ScheduleOverlap.overlaps("Chủ nhật - 23:00 đến 01:00","2026-12-06","2026-12-06","Thứ 2 - 00:30 đến 02:00","2026-12-07","2026-12-07"));
    }
    @Test(expected=IllegalArgumentException.class) public void malformedIsRejected() { overlap("invalid","Thứ 2 - 7:00 đến 9:00"); }
    @Test public void overnightComparisonIsSymmetric() {
        assertTrue(overlap("Thứ 2 - 00:30 đến 02:00","Chủ nhật - 23:00 đến 01:00"));
        assertFalse(overlap("Chủ nhật - 23:00 đến 01:00","Thứ 2 - 01:00 đến 02:00"));
    }
    @Test public void oneMissingBoundUsesTheOtherSchedulesActualTerm() {
        assertTrue(ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00",null,null,"Thứ 2 - 8:00 đến 10:00","2026-12-07","2026-12-07"));
        assertFalse(ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00",null,"2026-12-06","Thứ 2 - 8:00 đến 10:00","2026-12-07",null));
    }
    @Test(expected=IllegalArgumentException.class) public void invalidDateIsRejected() {
        ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00","31/02/2026",null,"Thứ 2 - 8:00 đến 10:00",null,null);
    }
    @Test(expected=IllegalArgumentException.class) public void reversedTermIsRejected() {
        ScheduleOverlap.overlaps("Thứ 2 - 7:00 đến 9:00","2026-12-31","2026-12-01","Thứ 2 - 8:00 đến 10:00",null,null);
    }    @Test public void unchangedScheduleCanBeRecognizedDespiteFormatting() {
        assertTrue(ScheduleOverlap.sameSlot("Thứ 2, Thứ 4 - 7:00 đến 9:00","Thứ 4, Thứ 2 - 07:00 đến 09:00"));
        assertTrue(ScheduleOverlap.sameSlot(null,""));
        assertFalse(ScheduleOverlap.sameSlot("Thứ 2 - 7:00 đến 9:00","Thứ 2 - 8:00 đến 9:00"));
    }}
