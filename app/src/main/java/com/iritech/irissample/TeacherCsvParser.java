package com.iritech.irissample;

import android.util.Patterns;
import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Parse-only teacher preview. Credentials stay in memory and are never part of messages. */
final class TeacherCsvParser {
    static final String INVALID_HEADER = "File CSV không đúng mẫu giảng viên";
    static final class Row {
        final int line;
        final String email, name, password, phone, code;
        Row(int line, List<String> cells) {
            this.line = line;
            email = cells.get(0).trim(); name = cells.get(1).trim(); password = cells.get(2).trim();
            phone = cells.size() > 3 ? cells.get(3).trim() : "";
            code = cells.size() > 4 ? cells.get(4).trim() : "";
        }
    }
    static final class Result {
        final List<Row> rows = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        int invalid;
        void error(int line, String reason) { invalid++; errors.add("Dòng " + line + ": " + reason); }
    }

    static boolean isHeader(String header) {
        if (header == null) return false;
        if (header.startsWith("\uFEFF")) header = header.substring(1);
        try {
            List<String> columns = StudentCsvParser.fields(header);
            if (columns.size() < 3 || columns.size() > 5) return false;
            String[] expected = {"email", "full_name", "password", "phone", "admin_code"};
            for (int i = 0; i < columns.size(); i++)
                if (!expected[i].equals(columns.get(i).trim().toLowerCase(Locale.ROOT))) return false;
            return true;
        } catch (IllegalArgumentException malformed) { return false; }
    }

    static Result parse(BufferedReader reader) throws IOException {
        StudentCsvParser.BoundedLines lines = new StudentCsvParser.BoundedLines(reader);
        String header = lines.readLine(1);
        if (!isHeader(header)) throw new IllegalArgumentException(INVALID_HEADER);
        if (header.startsWith("\uFEFF")) header = header.substring(1);
        int columns = StudentCsvParser.fields(header).size();
        Result result = new Result();
        Set<String> emails = new HashSet<>(), codes = new HashSet<>();
        int lineNumber = 1;
        String line;
        while ((line = lines.readLine(lineNumber + 1)) != null) {
            lineNumber++;
            if (line.trim().isEmpty()) continue;
            List<String> cells;
            try { cells = StudentCsvParser.fields(line); }
            catch (IllegalArgumentException malformed) {
                result.error(lineNumber, "CSV sai định dạng"); continue;
            }
            if (cells.size() != columns) { result.error(lineNumber, "Sai số cột"); continue; }
            Row row = new Row(lineNumber, cells);
            if (!Patterns.EMAIL_ADDRESS.matcher(row.email).matches() || row.name.isEmpty()
                    || row.password.isEmpty() || (!row.phone.isEmpty() && !row.phone.matches("^0\\d{9}$"))
                    || (!row.code.isEmpty() && !row.code.matches("^GV\\d{9}$"))) {
                result.error(lineNumber, "Thiếu hoặc sai email, họ tên, mật khẩu, số điện thoại hoặc mã giảng viên");
                continue;
            }
            // Keep exact legacy email/code identity semantics; do not silently normalize credentials.
            if (emails.contains(row.email) || (!row.code.isEmpty() && codes.contains(row.code))) {
                result.error(lineNumber, "Trùng email hoặc mã giảng viên trong tệp"); continue;
            }
            emails.add(row.email);
            if (!row.code.isEmpty()) codes.add(row.code);
            result.rows.add(row);
        }
        return result;
    }
}
