package com.iritech.irissample;

import org.junit.Test;
import java.io.BufferedReader;
import java.io.StringReader;
import static org.junit.Assert.*;

public class StudentCsvParserTest {
    private StudentCsvParser.Result parse(String csv) throws Exception {
        return StudentCsvParser.parse(new BufferedReader(new StringReader(csv)));
    }

    @Test public void readsSampleSchemaAndQuotedVietnameseName() throws Exception {
        StudentCsvParser.Result result = parse("student_id,full_name,phone,email,photo_path\n"
                + "SV001,Nguyễn Văn A,0123456789,a@example.com,\n"
                + "SV002,\"Trần, Thị B\",0987654321,b@example.com,avatar.jpg\n");
        assertEquals(2, result.students.size());
        assertEquals("Trần, Thị B", result.students.get(1).fullName);
        assertEquals("", result.students.get(0).checkinPassword);
        assertNull(result.students.get(0).photoPath);
        assertEquals("avatar.jpg", result.students.get(1).photoPath);
        assertEquals(0, result.skipped);
    }

    @Test public void skipsBadRowsAndAcceptsHeaderOnly() throws Exception {
        assertEquals(0, parse("student_id,full_name\n").students.size());
        StudentCsvParser.Result result = parse("student_id,full_name\n,Missing id\nS1,\"Unclosed\nS2,Valid\n");
        assertEquals(1, result.students.size());
        assertEquals(2, result.skipped);
    }

    @Test public void rejectsEmptyFileAndMissingRequiredHeader() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> parse(""));
        assertThrows(IllegalArgumentException.class, () -> parse("phone,email\n1,a\n"));
    }

    @Test public void handlesBomReorderedColumnsAndOptionalPassword() throws Exception {
        StudentCsvParser.Result result = parse("\uFEFFfull_name,checkin_password,student_id\n"
                + "\"Đỗ \"\"An\"\"\",1234,SV3\n");
        assertEquals(1, result.students.size());
        assertEquals("Đỗ \"An\"", result.students.get(0).fullName);
        assertEquals("1234", result.students.get(0).checkinPassword);
        assertEquals("SV3", result.students.get(0).studentId);
    }

    @Test public void countsMalformedAndMissingRequiredRowsWithoutDiscardingValidRows() throws Exception {
        StudentCsvParser.Result result = parse("student_id,full_name,phone\n"
                + "S1,Valid,0123456789\nS2,Too few\nS3,\"Bad\"quote,456\nS4,Valid too,0987654321\n");
        assertEquals(2, result.students.size());
        assertEquals(2, result.skipped);
    }

    @Test public void parserRejectsDuplicateIdsInSameFile() throws Exception {
        StudentCsvParser.Result result = parse("student_id,full_name\nS1,First\nS1,Second\n");
        assertEquals(1, result.students.size());
        assertEquals(1, result.skipped);
    }

    @Test public void rejectsInvalidEmailAndPhone() throws Exception {
        StudentCsvParser.Result result = parse("student_id,full_name,email,phone\n"
                + "S1,One,invalid,0123456789\n"
                + "S2,Two,valid@example.com,123\n"
                + "S3,Three,valid@example.com,0123456789\n");
        assertEquals(1, result.students.size());
        assertEquals(2, result.skipped);
    }

    @Test public void normalizesFormattedPhoneNumbers() throws Exception {
        StudentCsvParser.Result result = parse("student_id,full_name,phone\n"
                + "S1,One,+84987654321\n"
                + "S2,Two,0987 654 321\n"
                + "S3,Three,0987-654-321\n");
        assertEquals(3, result.students.size());
        assertEquals("0987654321", result.students.get(0).phone);
        assertEquals("0987654321", result.students.get(1).phone);
        assertEquals("0987654321", result.students.get(2).phone);
    }
}
