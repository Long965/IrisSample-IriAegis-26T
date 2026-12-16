package com.iritech.irissample;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import org.junit.Test;
import static org.junit.Assert.*;

public class StudentCsvEncodingTest {
    static final String[] NAMES = {"Nguyễn Văn A", "Trần Thị B", "Lê Văn C", "Phạm Thị D",
            "Hoàng Văn E", "Bùi Thị H", "Đặng Văn I", "Đỗ Thị Ánh"};

    static String csv(String prefix) {
        StringBuilder csv = new StringBuilder("student_id,full_name\n");
        for (int i = 0; i < NAMES.length; i++)
            csv.append(prefix).append(i).append(',').append(NAMES[i]).append('\n');
        return csv.toString();
    }

    static StudentCsvParser.Result read(byte[] bytes) throws Exception {
        return StudentCsvReader.read(new ByteArrayInputStream(bytes));
    }

    @Test public void utf8AndBomPreserveAllVietnameseNames() throws Exception {
        for (String bom : new String[]{"", "\uFEFF"}) {
            StudentCsvParser.Result parsed = read((bom + csv("SV")).getBytes(StandardCharsets.UTF_8));
            assertEquals(0, parsed.skipped);
            assertEquals(NAMES.length, parsed.students.size());
            for (int i = 0; i < NAMES.length; i++) assertEquals(NAMES[i], parsed.students.get(i).fullName);
        }
    }

    @Test public void preservesQuotedFieldParsingAndExistingNameNormalization() throws Exception {
        StudentCsvParser.Result parsed = read(("\uFEFFstudent_id,full_name,checkin_password\n"
                + "SV1,\"Nguyễn, Văn A\",\"pass,\"\"word\"\"\"\n").getBytes(StandardCharsets.UTF_8));
        assertEquals("Nguyễn, Văn A", parsed.students.get(0).fullName);
        assertEquals("pass,\"word\"", parsed.students.get(0).checkinPassword);
    }

    @Test public void rejectsWindows1258BytesInsteadOfSilentlyReplacingThem() throws Exception {
        // Windows-1258 fixture: Đỗ Thị Ánh (ô + combining tilde, i + combining dot).
        byte[] bytes = windows1258Fixture();
        try (BufferedReader legacy = new BufferedReader(new InputStreamReader(
                new ByteArrayInputStream(bytes), StandardCharsets.UTF_8))) {
            legacy.readLine();
            assertTrue(legacy.readLine().contains("\uFFFD"));
        }
        assertThrows(StudentCsvReader.EncodingException.class, () -> read(bytes));
    }

    static byte[] windows1258Fixture() throws Exception {
        java.io.ByteArrayOutputStream bytes = new java.io.ByteArrayOutputStream();
        bytes.write("student_id,full_name\nSV1,".getBytes(StandardCharsets.US_ASCII));
        bytes.write(new byte[]{(byte) 0xD0, (byte) 0xF4, (byte) 0xDE, 0x20, 0x54, 0x68,
                0x69, (byte) 0xF2, 0x20, (byte) 0xC1, 0x6E, 0x68, 0x0A});
        return bytes.toByteArray();
    }

    @Test public void rejectsMalformedAndTruncatedUtf8AfterValidRows() {
        for (byte[] suffix : new byte[][]{{(byte) 0xC3, 0x28}, {(byte) 0xE1, (byte) 0xBA}}) {
            byte[] prefix = (csv("SV") + "BROKEN,").getBytes(StandardCharsets.UTF_8);
            byte[] bytes = java.util.Arrays.copyOf(prefix, prefix.length + suffix.length);
            System.arraycopy(suffix, 0, bytes, prefix.length, suffix.length);
            StudentCsvReader.EncodingException error = assertThrows(StudentCsvReader.EncodingException.class,
                    () -> read(bytes));
            assertEquals(StudentCsvReader.ENCODING_ERROR, error.getMessage());
        }
    }

    @Test public void replacementCharacterIsFatalEvenInHeaderOptionalOrMalformedRows() {
        for (String csv : new String[]{"student_id,full_name,\uFFFD\n",
                csv("SV") + "BAD,\uFFFD\n",
                "student_id,full_name,photo_path\nSV1,Valid,\uFFFD\n",
                "student_id,full_name,checkin_password\nSV1,Valid,\uFFFD\n",
                csv("SV") + "BAD,\"unclosed\uFFFD\n"}) {
            assertThrows(StudentCsvReader.EncodingException.class,
                    () -> read(csv.getBytes(StandardCharsets.UTF_8)));
            assertThrows(StudentCsvReader.EncodingException.class,
                    () -> StudentCsvParser.parse(new BufferedReader(new StringReader(csv))));
        }
    }

    @Test public void encodingErrorsTakePriorityOverSchemaErrorsAcrossReaderBuffers() {
        String prefix = "wrong_header\n" + String.join("", java.util.Collections.nCopies(20000, "a"));
        byte[] valid = prefix.getBytes(StandardCharsets.UTF_8);
        byte[] invalid = java.util.Arrays.copyOf(valid, valid.length + 1);
        invalid[valid.length] = (byte) 0xC3;
        assertThrows(StudentCsvReader.EncodingException.class, () -> read(invalid));
        assertThrows(StudentCsvReader.EncodingException.class,
                () -> read((prefix + "\uFFFD").getBytes(StandardCharsets.UTF_8)));
    }
}
