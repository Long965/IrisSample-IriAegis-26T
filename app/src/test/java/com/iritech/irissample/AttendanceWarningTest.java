package com.iritech.irissample;
import org.junit.Test;
import static org.junit.Assert.*;
public class AttendanceWarningTest {
    @Test public void explicitAbsenceOnlyUsesNonzeroEligibleDenominator() {
        assertTrue(AttendanceWarning.flagged(1,5,20)); assertFalse(AttendanceWarning.flagged(1,6,20));
        assertFalse(AttendanceWarning.flagged(0,0,20)); assertFalse(AttendanceWarning.flagged(6,5,20));
        assertFalse(AttendanceWarning.flagged(1,5,Double.NaN)); assertFalse(AttendanceWarning.flagged(1,5,0));
        assertFalse(AttendanceWarning.flagged(0,5,20));
    }
}
