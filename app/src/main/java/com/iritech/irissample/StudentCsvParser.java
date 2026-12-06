package com.iritech.irissample;

import com.iritech.irissample.database.StudentEntity;
import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Set;

/** Reads the header used by sample_students_import.csv; only id and name are required. */
final class StudentCsvParser {
    // Engineering bounds for the retained preview, independent of business enrollment limits.
    static final int MAX_DATA_ROWS = 10_000;
    static final int MAX_LINE_CHARS = 16_384;
    static final int MAX_DOCUMENT_CHARS = 4 * 1024 * 1024;
    static final String TOO_MANY_ROWS = "CSV vượt quá 10.000 dòng dữ liệu. Hãy chia nhỏ tệp.";
    static final String LINE_TOO_LONG = "CSV có dòng vượt quá 16.384 ký tự. Hãy kiểm tra tệp.";
    static final String DOCUMENT_TOO_LARGE = "CSV vượt quá 4.194.304 ký tự. Hãy chia nhỏ tệp.";

    static final class Result {
        final List<StudentEntity> students = new ArrayList<>();
        int skipped;
        final List<String> errors = new ArrayList<>();
        final List<Integer> lineNumbers = new ArrayList<>();
        void error(int line, String reason) { skipped++; errors.add("Dòng " + line + ": " + reason); }

    }

    static Result parse(BufferedReader reader) throws IOException {
        BoundedLines lines = new BoundedLines(reader);
        String header = lines.readLine(1);
        if (header == null) throw new IllegalArgumentException("File CSV rỗng");
        StudentCsvReader.requireUncorrupted(header);
        if (header.startsWith("\uFEFF")) header = header.substring(1);
        List<String> columns = fields(header);
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < columns.size(); i++) {
            String column = columns.get(i).trim().toLowerCase(java.util.Locale.ROOT);
            if (index.put(column, i) != null) {
                throw new IllegalArgumentException("File CSV có cột trùng tên: " + column);
            }
        }
        if (!index.containsKey("student_id") || !index.containsKey("full_name")) {
            throw new IllegalArgumentException("Thiếu cột student_id hoặc full_name");
        }

        Result result = new Result();
        Set<String> seenIds = new HashSet<>();
        String line;
        int lineNumber = 1;
        // shortcut: quoted newlines are not supported, use a streaming CSV reader if sample schema needs them.
        while ((line = lines.readLine(lineNumber + 1)) != null) {
            lineNumber++;
            // File-level corruption must escape the per-row validation catch below.
            StudentCsvReader.requireUncorrupted(line);
            if (line.trim().isEmpty()) continue;
            try {
                List<String> row = fields(line);
                if (row.size() != columns.size()) throw new IllegalArgumentException("Sai số cột");
                String id = value(row, index, "student_id");
                String name = StudentNameNormalizer.normalize(value(row, index, "full_name"));
                if (id.isEmpty() || name.isEmpty()) throw new IllegalArgumentException("Thiếu mã hoặc tên");
                String email = value(row, index, "email");
                String phone = value(row, index, "phone");
                if (!phone.isEmpty()) {
                    phone = phone.replaceAll("[\\s\\-\\.]", "");
                    if (phone.startsWith("+84")) {
                        phone = "0" + phone.substring(3);
                    } else if (phone.startsWith("84") && phone.length() == 11) {
                        phone = "0" + phone.substring(2);
                    }
                }
                StudentValidation.requireValid(id, name, email, phone);
                if (!seenIds.add(id)) throw new IllegalArgumentException("Trùng mã sinh viên");
                String photo = value(row, index, "photo_path");
                result.students.add(new StudentEntity(id, name, email,
                        phone, photo.isEmpty() || "NULL".equalsIgnoreCase(photo) ? null : photo,
                        value(row, index, "checkin_password"), null));
                result.lineNumbers.add(lineNumber);
            } catch (IllegalArgumentException invalidRow) {
                result.error(lineNumber, invalidRow.getMessage());
            }
        }
        return result;
    }

    /** Bounds allocation before a physical line is materialized, including malformed input. */
    static final class BoundedLines {
        private final BufferedReader reader;
        private int characters;
        private boolean skipLf;
        BoundedLines(BufferedReader reader) { this.reader = reader; }

        String readLine(int number) throws IOException {
            StringBuilder line = new StringBuilder();
            boolean present = false;
            int character;
            while ((character = reader.read()) != -1) {
                if (++characters > MAX_DOCUMENT_CHARS) throw new IllegalArgumentException(DOCUMENT_TOO_LARGE);
                if (skipLf) {
                    skipLf = false;
                    if (character == '\n') continue;
                }
                if (number > MAX_DATA_ROWS + 1) throw new IllegalArgumentException(TOO_MANY_ROWS);
                present = true;
                if (character == '\r') { skipLf = true; break; }
                if (character == '\n') break;
                if (line.length() == MAX_LINE_CHARS) throw new IllegalArgumentException(LINE_TOO_LONG);
                line.append((char) character);
            }
            return present ? line.toString() : null;
        }
    }

    private static String value(List<String> row, Map<String, Integer> index, String name) {
        Integer column = index.get(name);
        return column == null ? "" : row.get(column).trim();
    }

    static List<String> fields(String line) {
        List<String> result = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        boolean closed = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') { field.append('"'); i++; }
                else if (c == '"') { quoted = false; closed = true; }
                else field.append(c);
            } else if (c == '"' && field.toString().trim().isEmpty() && !closed) { field.setLength(0); quoted = true; }
            else if (c == '"') throw new IllegalArgumentException("CSV sai định dạng");
            else if (c == ',') { result.add(field.toString()); field.setLength(0); closed = false; }
            else if (closed && !Character.isWhitespace(c)) throw new IllegalArgumentException("CSV sai định dạng");
            else if (!closed) field.append(c);
        }
        if (quoted) throw new IllegalArgumentException("CSV thiếu dấu ngoặc kép");
        result.add(field.toString());
        return result;
    }
}
