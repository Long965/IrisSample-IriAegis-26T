package com.iritech.irissample;

/** Shared contact policy for forms, CSV and persistence. */
public final class StudentValidation {
    public static final String NAME_LETTER_REQUIRED = "Họ tên sinh viên phải chứa ít nhất một chữ cái hợp lệ.";
    private StudentValidation() { }
    public static boolean validName(String value) {
        String name = StudentNameNormalizer.normalize(value);
        for (int offset = 0; offset < name.length();) {
            int codePoint = name.codePointAt(offset);
            if (Character.isLetter(codePoint)) return true;
            offset += Character.charCount(codePoint);
        }
        return false;
    }
    public static String trim(String value) { return value == null ? "" : value.trim(); }
    public static boolean validEmail(String value) {
        String email = trim(value);
        return email.isEmpty() || email.matches("^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$");
    }
    public static boolean validPhone(String value) {
        String phone = trim(value);
        return phone.isEmpty() || phone.matches("^0[0-9]{9}$");
    }
    public static void requireValid(String id, String name, String email, String phone) {
        if (trim(id).isEmpty()) throw new IllegalArgumentException("Thiếu mã hoặc tên sinh viên");
        if (!validName(name)) throw new IllegalArgumentException(NAME_LETTER_REQUIRED);
        if (!validEmail(email)) throw new IllegalArgumentException("Email không hợp lệ");
        if (!validPhone(phone)) throw new IllegalArgumentException("Số điện thoại phải gồm 10 chữ số, bắt đầu bằng 0");
    }
}
