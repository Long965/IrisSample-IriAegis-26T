package com.iritech.irissample;

/** Normalizes a student name only, after its input field has been identified. */
public final class StudentNameNormalizer {
    private StudentNameNormalizer() { }

    private static boolean isEdge(char c) { return c == ',' || c == ' '; }

    public static String normalize(String fullName) {
        if (fullName == null) return "";
        StringBuilder result = new StringBuilder(fullName.length());
        boolean pendingSpace = false;
        for (int offset = 0; offset < fullName.length();) {
            int codePoint = fullName.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint == ';'
                    || Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
                pendingSpace = result.length() > 0;
            } else {
                if (pendingSpace) result.append(' ');
                result.appendCodePoint(codePoint);
                pendingSpace = false;
            }
        }
        // A comma inside a name is kept (quoted CSV field); stray ones at either end are not.
        int start = 0, end = result.length();
        while (start < end && isEdge(result.charAt(start))) start++;
        while (end > start && isEdge(result.charAt(end - 1))) end--;
        return result.substring(start, end);
    }
}
