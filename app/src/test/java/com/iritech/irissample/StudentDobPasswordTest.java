package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class StudentDobPasswordTest {
    @Test public void generatesEightDigitPasswordFromValidDates() {
        assertEquals("15082004", StudentDobPassword.passwordFromDob("15/08/2004"));
        assertEquals("05032005", StudentDobPassword.passwordFromDob("5/3/2005"));
        assertEquals("29022004", StudentDobPassword.passwordFromDob("29-02-2004"));
        assertTrue(StudentDobPassword.isValidDob("01/01/2000"));
    }

    @Test public void rejectsInvalidOrImpossibleDates() {
        assertNull(StudentDobPassword.passwordFromDob(null));
        assertNull(StudentDobPassword.passwordFromDob(""));
        assertNull(StudentDobPassword.passwordFromDob("29/02/2005")); // non-leap year
        assertNull(StudentDobPassword.passwordFromDob("31/04/2004"));
        assertNull(StudentDobPassword.passwordFromDob("2004-08-15"));
        assertNull(StudentDobPassword.passwordFromDob("abc"));
        assertFalse(StudentDobPassword.isValidDob("32/01/2004"));
    }

    @Test public void activationEmailIncludesLoginAndChangePasswordGuidance() {
        String text = StudentDobPassword.activationEmailDetails("SV001", "sv001@example.invalid", "15082004");
        assertTrue(text.contains("IriAegis"));
        assertTrue(text.contains("sv001@example.invalid"));
        assertTrue(text.contains("15082004"));
        assertTrue(text.contains("đổi mật khẩu"));
    }
}
