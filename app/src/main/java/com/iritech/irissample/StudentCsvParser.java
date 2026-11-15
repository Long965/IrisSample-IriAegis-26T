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
    static final class Result {
        final List<StudentEntity> students = new ArrayList<>();
        int skipped;
    }

    static Result parse(BufferedReader reader) throws IOException {
        String header = reader.readLine();
        if (header == null) throw new IllegalArgumentException("File CSV rỗng");
        if (header.startsWith("\uFEFF")) header = header.substring(1);
        List<String> columns = fields(header);
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < columns.size(); i++) index.put(columns.get(i).trim().toLowerCase(java.util.Locale.ROOT), i);
        if (!index.containsKey("student_id") || !index.containsKey("full_name")) {
            throw new IllegalArgumentException("Thiếu cột student_id hoặc full_name");
        }

        Result result = new Result();
        Set<String> seenIds = new HashSet<>();
        String line;
        // shortcut: quoted newlines are not supported, use a streaming CSV reader if sample schema needs them.
        while ((line = reader.readLine()) != null) {
            if (line.trim().isEmpty()) continue;
            try {
                List<String> row = fields(line);
                if (row.size() != columns.size()) throw new IllegalArgumentException("Sai số cột");
                String id = value(row, index, "student_id");
                String name = value(row, index, "full_name");
                if (id.isEmpty() || name.isEmpty()) throw new IllegalArgumentException("Thiếu mã hoặc tên");
                String email = value(row, index, "email");
                String phone = value(row, index, "phone");
                if (!email.isEmpty() && !email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$"))
                    throw new IllegalArgumentException("Email không hợp lệ");
                if (!phone.isEmpty()) {
                    phone = phone.replaceAll("[\\s\\-\\.]", "");
                    if (phone.startsWith("+84")) {
                        phone = "0" + phone.substring(3);
                    } else if (phone.startsWith("84") && phone.length() == 11) {
                        phone = "0" + phone.substring(2);
                    }
                    if (!phone.matches("^0\\d{9}$")) {
                        throw new IllegalArgumentException("Số điện thoại không hợp lệ");
                    }
                }
                if (!seenIds.add(id)) throw new IllegalArgumentException("Trùng mã sinh viên");
                String photo = value(row, index, "photo_path");
                result.students.add(new StudentEntity(id, name, email,
                        phone, photo.isEmpty() || "NULL".equalsIgnoreCase(photo) ? null : photo,
                        value(row, index, "checkin_password"), null));
            } catch (IllegalArgumentException invalidRow) {
                result.skipped++;
            }
        }
        return result;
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
            } else if (c == '"' && field.length() == 0 && !closed) quoted = true;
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
