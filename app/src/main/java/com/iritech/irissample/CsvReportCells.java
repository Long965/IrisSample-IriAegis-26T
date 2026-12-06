package com.iritech.irissample;

/** Spreadsheet-safe text cells for reports; never use this transformation for import. */
final class CsvReportCells {
    private CsvReportCells() { }

    static String join(String delimiter, String... fields) {
        StringBuilder row = new StringBuilder();
        for (int i = 0; i < fields.length; i++) {
            if (i > 0) row.append(delimiter);
            row.append(cell(fields[i], delimiter));
        }
        return row.toString();
    }

    static String cell(String value, String delimiter) {
        if (value == null) value = "";
        int first = 0;
        boolean leadingControl = false;
        while (first < value.length()) {
            char c = value.charAt(first);
            if (!(Character.isWhitespace(c) || Character.isSpaceChar(c) || c == '\uFEFF')) break;
            leadingControl |= c == '\t' || c == '\r' || c == '\n';
            first++;
        }
        boolean formula = first < value.length() && "=+-@".indexOf(value.charAt(first)) >= 0;
        // A lone dash is the existing report's missing-time placeholder.
        if (leadingControl || (formula && !"-".equals(value))) value = "'" + value;
        boolean quoted = value.contains(delimiter) || value.contains("\"")
                || value.contains("\r") || value.contains("\n");
        String escaped = value.replace("\"", "\"\"");
        return quoted ? "\"" + escaped + "\"" : escaped;
    }
}
