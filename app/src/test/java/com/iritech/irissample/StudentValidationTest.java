package com.iritech.irissample;

import org.junit.Test;
import static org.junit.Assert.*;

public class StudentValidationTest {
    @Test public void contactPolicyIsOptionalAndTrimsOutsideWhitespace() {
        assertTrue(StudentValidation.validEmail(null)); assertTrue(StudentValidation.validEmail("  "));
        assertTrue(StudentValidation.validEmail(" an@gmail.com "));
        assertTrue(StudentValidation.validPhone(" 0912345678 ")); assertTrue(StudentValidation.validPhone(""));
        for (String value : new String[]{"emailkhonghople", "test@", "a@b", "a b@gmail.com", "a@b .com"}) assertFalse(value, StudentValidation.validEmail(value));
        for (String value : new String[]{"abc123xyz", "0912a45678", "+84912345678", "123", "091 2345678"}) assertFalse(value, StudentValidation.validPhone(value));
    }
    @Test public void unicodeLetterIsRequiredWithoutRestrictingRealNamePunctuation() {
        for (String name : new String[]{"An", "Đặng Thị Ánh", "Nguye\u0302\u0303n", "O’Neil", "Jean-Luc", "Nguyễn, Văn An", "Trần; Bình", "\uD840\uDC00"}) {
            assertTrue(name, StudentValidation.validName(name));
            StudentValidation.requireValid("S",name,"","");
        }
        for (String name : new String[]{null,""," ","...",",,,",";;;","!@#$%","12345","\u0301\u0300","\uD83D\uDE00","\u00a0\t"}) {
            assertFalse(String.valueOf(name),StudentValidation.validName(name));
            assertEquals(StudentValidation.NAME_LETTER_REQUIRED,assertThrows(IllegalArgumentException.class,
                    ()->StudentValidation.requireValid("S",name,"","")).getMessage());
        }
    }
}
