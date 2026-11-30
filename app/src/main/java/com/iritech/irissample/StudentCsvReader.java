package com.iritech.irissample;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.StringReader;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/** Strict UTF-8 boundary shared by both student CSV import entry points. */
final class StudentCsvReader {
    private StudentCsvReader() { }

    static final String ENCODING_ERROR = "File CSV không đúng mã hóa UTF-8 hoặc chứa ký tự lỗi (�). "
            + "Vui lòng lưu lại file dưới dạng CSV UTF-8 rồi thử lại.";

    static final class EncodingException extends IllegalArgumentException {
        EncodingException() { super(ENCODING_ERROR); }
        EncodingException(Throwable cause) { super(ENCODING_ERROR, cause); }
    }

    /** Consumes and validates the complete file before any caller can persist its rows. */
    static StudentCsvParser.Result read(InputStream input) throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(input,
                StandardCharsets.UTF_8.newDecoder()
                        .onMalformedInput(CodingErrorAction.REPORT)
                        .onUnmappableCharacter(CodingErrorAction.REPORT)))) {
            // Decode the whole file first: a schema error near the start must not hide
            // corrupt bytes later in the file or report them as ordinary row errors.
            StringBuilder csv = new StringBuilder();
            char[] buffer = new char[8192];
            int count;
            while ((count = reader.read(buffer)) != -1) csv.append(buffer, 0, count);
            String contents = csv.toString();
            requireUncorrupted(contents);
            return StudentCsvParser.parse(new BufferedReader(new StringReader(contents)));
        } catch (CharacterCodingException invalidEncoding) {
            throw new EncodingException(invalidEncoding);
        }
    }

    static void requireUncorrupted(String... values) {
        for (String value : values) {
            if (value != null && value.indexOf('\uFFFD') >= 0) throw new EncodingException();
        }
    }
}
