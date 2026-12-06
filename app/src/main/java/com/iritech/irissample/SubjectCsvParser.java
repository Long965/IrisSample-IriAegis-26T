package com.iritech.irissample;

import java.io.BufferedReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Bounded, write-free preview using the existing subject validation and dynamic column mapping. */
final class SubjectCsvParser {
    static final String INVALID_HEADER = "File CSV thiếu cột subject_id hoặc subject_name, hoặc có cột trùng tên";
    static final class Row {
        final int line;
        final String id, name, timeSlot, instructor;
        Row(int line, String id, String name, String timeSlot, String instructor) {
            this.line = line; this.id = id; this.name = name;
            this.timeSlot = timeSlot; this.instructor = instructor;
        }
    }
    static final class Result {
        final List<Row> rows = new ArrayList<>();
        final List<String> errors = new ArrayList<>();
        int invalid;
        void error(int line, String reason) { invalid++; errors.add("Dòng " + line + ": " + reason); }
    }

    static Result parse(BufferedReader reader) throws IOException {
        StudentCsvParser.BoundedLines lines = new StudentCsvParser.BoundedLines(reader);
        String header = lines.readLine(1);
        if (header == null) throw new IllegalArgumentException(INVALID_HEADER);
        if (header.startsWith("\uFEFF")) header = header.substring(1);
        List<String> columns;
        try { columns = StudentCsvParser.fields(header); }
        catch (IllegalArgumentException malformed) { throw new IllegalArgumentException(INVALID_HEADER); }
        Map<String, Integer> index = new HashMap<>();
        for (int i = 0; i < columns.size(); i++) {
            String key = columns.get(i).trim().toLowerCase(Locale.ROOT);
            if (key.isEmpty() || index.put(key, i) != null) throw new IllegalArgumentException(INVALID_HEADER);
        }
        if (!index.containsKey("subject_id") || !index.containsKey("subject_name"))
            throw new IllegalArgumentException(INVALID_HEADER);
        Result result = new Result();
        Set<String> ids = new HashSet<>();
        int number = 1;
        String line;
        while ((line = lines.readLine(number + 1)) != null) {
            number++;
            if (line.trim().isEmpty()) continue;
            List<String> cells;
            try { cells = StudentCsvParser.fields(line); }
            catch (IllegalArgumentException malformed) { result.error(number, "CSV sai định dạng"); continue; }
            if (cells.size() != columns.size()) { result.error(number, "Sai số cột"); continue; }
            String id = value(cells, index, "subject_id"), name = value(cells, index, "subject_name");
            String time = value(cells, index, "time_slot");
            if (!SubjectValidator.isValidSubjectId(id)) { result.error(number, "Mã môn học không hợp lệ"); continue; }
            if (!SubjectValidator.isValidSubjectName(name)) { result.error(number, "Tên môn học không hợp lệ"); continue; }
            if (!SubjectValidator.isValidTimeSlot(time)) { result.error(number, "Khung giờ học không hợp lệ"); continue; }
            if (!ids.add(id)) { result.error(number, "Trùng mã môn học trong tệp; không ghi đè"); continue; }
            // Resolving instructor identity/assignment belongs to the authorized preview/commit layer.
            result.rows.add(new Row(number, id, name, time, value(cells, index, "instructor_id")));
        }
        return result;
    }
    private static String value(List<String> cells, Map<String, Integer> index, String key) {
        Integer position = index.get(key);
        return position == null ? "" : cells.get(position).trim();
    }
}
