package com.iritech.irissample;

import java.io.BufferedReader;
import java.io.StringReader;
import org.junit.Test;
import static org.junit.Assert.*;

public class SubjectCsvParserTest {
    private static final String HEADER = "subject_id,subject_name\n";
    private SubjectCsvParser.Result parse(String csv) throws Exception {
        return SubjectCsvParser.parse(new BufferedReader(new StringReader(csv)));
    }
    @Test public void mapsBomQuotedSwappedHeadersAndPreservesInstructorForLaterDecision() throws Exception {
        SubjectCsvParser.Result result = parse("\uFEFF\"SUBJECT_NAME\",instructor_id,subject_id,time_slot\r\n"
                + "\"Môn, \"\"QA\"\"\",teacher@example.invalid, QA01 ,\"Thứ 2, Thứ 3 - 07:00 đến 09:00\"\r\n");
        assertEquals(1, result.rows.size()); assertEquals(0, result.invalid);
        SubjectCsvParser.Row row = result.rows.get(0);
        assertEquals(2, row.line); assertEquals("QA01", row.id); assertEquals("Môn, \"QA\"", row.name);
        assertEquals("teacher@example.invalid", row.instructor);
        assertEquals("Thứ 2, Thứ 3 - 07:00 đến 09:00", row.timeSlot);
    }
    @Test public void supportsLegacyRequiredColumnsAndIgnoredExtraColumn() throws Exception {
        SubjectCsvParser.Row row = parse("subject_name,subject_id,extra\nQA Name,QA01,ignored\n").rows.get(0);
        assertEquals("QA01", row.id); assertEquals("", row.timeSlot); assertEquals("", row.instructor);
        assertEquals(0, parse(HEADER).rows.size());
    }
    @Test public void rejectsMissingDuplicateEmptyAndMalformedHeadersWithoutEchoingCells() {
        for (String header : new String[]{"", "email,full_name", "subject_id,subject_name,SUBJECT_ID",
                "subject_id,subject_name,", "subject_id,\"private-marker"}) {
            assertEquals(SubjectCsvParser.INVALID_HEADER, assertThrows(IllegalArgumentException.class,
                    () -> parse(header + "\n")).getMessage());
        }
    }
    @Test public void reportsPhysicalLineErrorsWithoutPrivateCells() throws Exception {
        SubjectCsvParser.Result result = parse(HEADER + "\r\nprivate-marker!,QA\r\nQA01,\"unclosed\r\n"
                + "QA02,Name,extra\r\nQA03,Valid Name\r\n");
        assertEquals(3, result.invalid); assertEquals(1, result.rows.size());
        assertEquals(6, result.rows.get(0).line);
        assertTrue(result.errors.get(0).startsWith("Dòng 3:"));
        assertTrue(result.errors.get(1).startsWith("Dòng 4:"));
        assertFalse(result.errors.toString().contains("private-marker"));
        assertFalse(result.errors.toString().contains("unclosed"));
    }
    @Test public void firstValidDuplicateWinsButInvalidRowDoesNotReserveId() throws Exception {
        SubjectCsvParser.Result result = parse(HEADER + "QA01,!\nQA01,Original Name\nQA01,Replacement Name\n");
        assertEquals(2, result.invalid); assertEquals(1, result.rows.size());
        assertEquals("Original Name", result.rows.get(0).name); assertEquals(3, result.rows.get(0).line);
    }
    @Test public void usesExistingScheduleRulesIncludingOvernightWithoutChangingPolicy() throws Exception {
        SubjectCsvParser.Result result = parse("subject_id,subject_name,time_slot\n"
                + "QA01,Name,Thứ 2 - 23:00 đến 01:00\n"
                + "QA02,Name,Thứ 2 - 09:00 đến 07:00\n"
                + "QA03,Name,Thứ 2 - 25:00 đến 26:00\n"
                + "QA04,Name,\n");
        assertEquals(2, result.rows.size()); assertEquals(2, result.invalid);
        assertEquals("QA01", result.rows.get(0).id); assertEquals("QA04", result.rows.get(1).id);
    }
    @Test public void boundsPhysicalRowsIncludingBlankLinesAndLineAllocation() throws Exception {
        StringBuilder csv = new StringBuilder(HEADER);
        for (int i = 0; i < StudentCsvParser.MAX_DATA_ROWS; i++) csv.append('\n');
        assertEquals(0, parse(csv.toString()).rows.size());
        csv.append('\n');
        assertEquals(StudentCsvParser.TOO_MANY_ROWS, assertThrows(IllegalArgumentException.class,
                () -> parse(csv.toString())).getMessage());
        String large = new String(new char[StudentCsvParser.MAX_LINE_CHARS + 1]).replace('\0', 'x');
        assertEquals(StudentCsvParser.LINE_TOO_LONG, assertThrows(IllegalArgumentException.class,
                () -> parse(HEADER + large)).getMessage());
    }
    @Test public void boundsDocumentEvenWhenEveryLineIsIndividuallySmall() {
        StringBuilder csv = new StringBuilder(HEADER);
        String line = new String(new char[1000]).replace('\0', 'x');
        while (csv.length() <= StudentCsvParser.MAX_DOCUMENT_CHARS) csv.append(line).append('\n');
        assertEquals(StudentCsvParser.DOCUMENT_TOO_LARGE, assertThrows(IllegalArgumentException.class,
                () -> parse(csv.toString())).getMessage());
    }
}
