package com.iritech.irissample;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import static org.junit.Assert.*;

public class SmartSearchEngineTest {
    private final List<SmartSearchEngine.Entry> entries = Arrays.asList(
            new SmartSearchEngine.Entry(SmartSearchEngine.Kind.COURSE, "C01", "Lập trình Android", "", ""),
            new SmartSearchEngine.Entry(SmartSearchEngine.Kind.STUDENT, "SV02", "Nguyễn Văn Đạt", "", ""),
            new SmartSearchEngine.Entry(SmartSearchEngine.Kind.FUNCTION, "profile", "Hồ sơ của tôi", "",
                    "mo ho so cua toi thong tin ca nhan"));

    @Test public void accentCaseWordOrderAndPrefixesMatch() {
        assertEquals("C01", SmartSearchEngine.search(entries, "ANDROID lập tr").get(0).entry.id);
        assertEquals("SV02", SmartSearchEngine.search(entries, "nguyen dat").get(0).entry.id);
        assertEquals("SV02", SmartSearchEngine.search(entries, "sv02").get(0).entry.id);
    }
    @Test public void entityPrefixesAndSingleTypoWorkWithoutBroadeningToOtherTypes() {
        assertEquals("C01", SmartSearchEngine.search(entries, "Tìm môn Androi").get(0).entry.id);
        assertEquals("C01", SmartSearchEngine.search(entries, "tìm môn androud").get(0).entry.id);
        assertEquals("SV02", SmartSearchEngine.search(entries, "tìm sinh viên nguyen dat").get(0).entry.id);
        assertTrue(SmartSearchEngine.search(entries, "tìm sinh viên Android").isEmpty());
    }
    @Test public void emptyQueryOnlySuggestsFunctionsAndUnsupportedRequestsDoNotExecute() {
        assertEquals(1, SmartSearchEngine.search(entries, "").size());
        assertEquals("profile", SmartSearchEngine.search(entries, "Mở hồ sơ của tôi").get(0).entry.id);
        assertTrue(SmartSearchEngine.search(entries, "xóa tất cả sinh viên").isEmpty());
        assertTrue(SmartSearchEngine.search(entries, "z".repeat(201)).isEmpty());
        assertTrue(SmartSearchEngine.search(entries, "   !!!   ").stream()
                .allMatch(match -> match.entry.kind == SmartSearchEngine.Kind.FUNCTION));
    }
    @Test public void vietnameseNormalizationIsIndependentOfDeviceLocale() {
        Locale previous = Locale.getDefault();
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"));
            assertEquals("diem danh", SmartSearchEngine.normalize("ĐIỂM DANH"));
        } finally { Locale.setDefault(previous); }
    }
}
