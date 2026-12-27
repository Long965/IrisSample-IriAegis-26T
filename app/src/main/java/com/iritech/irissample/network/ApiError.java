package com.iritech.irissample.network;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import retrofit2.Response;

/**
 * Reads error bodies from the backend. The API contract documents two shapes:
 * <ul>
 *   <li>{@code {"error":{"code","message","details"}}} (ErrorResponse)</li>
 *   <li>{@code {"error":"CODE","message":"..."}} (AuthErrorResponse)</li>
 * </ul>
 * Both are accepted so a contract-conformant server never loses its error code.
 */
public final class ApiError {
    private ApiError() {}

    /** Parsed error; every field is empty (never null) when the body is unreadable. */
    public static final class Parsed {
        public final String code;
        public final String message;
        /** Object from {@code error.details}, or null. */
        public final JsonObject details;

        Parsed(String code, String message, JsonObject details) {
            this.code = code;
            this.message = message;
            this.details = details;
        }
    }

    public static String faceReason(Parsed error) {
        if ("FACE_QUALITY_FAILED".equals(error.code) && error.details != null) {
            JsonElement reason = error.details.get("reason");
            if (reason != null && reason.isJsonPrimitive()) {
                String value = reason.getAsString();
                if (faceHint(value) != null) return value;
            }
        }
        return error.code;
    }

    public static String faceHint(String code) {
        switch (code == null ? "" : code) {
            case "MASK_DETECTED": return "Hãy tháo khẩu trang và chụp lại.";
            case "FACE_OCCLUDED": return "Hãy để toàn bộ khuôn mặt trong khung hình và bỏ vật che mặt.";
            case "BLURRY": return "Ảnh bị mờ. Hãy giữ yên máy và chụp lại.";
            case "SPOOF_DETECTED": return "Không xác nhận được người thật. Hãy nhìn trực tiếp vào camera.";
            case "MULTIPLE_FACES": return "Chỉ để một người trong khung hình.";
            case "FACE_NOT_DETECTED": return "Không thấy khuôn mặt. Hãy nhìn thẳng vào camera.";
            case "FACE_QUALITY_FAILED": return "Ảnh chưa đạt chất lượng. Hãy chụp lại ở nơi đủ sáng.";
            case "FACE_SERVICE_ERROR": return "Dịch vụ xác thực khuôn mặt tạm thời không khả dụng. Hãy thử lại sau.";
            default: return null;
        }
    }

    private static final Parsed EMPTY = new Parsed("", "", null);

    public static Parsed parse(String body) {
        try {
            if (body == null || body.trim().isEmpty()) return EMPTY;
            JsonElement root = new JsonParser().parse(body);
            if (!root.isJsonObject()) return EMPTY;
            JsonObject object = root.getAsJsonObject();
            JsonElement error = object.get("error");
            if (error != null && error.isJsonObject()) {
                JsonObject nested = error.getAsJsonObject();
                JsonElement details = nested.get("details");
                return new Parsed(text(nested, "code"), text(nested, "message"),
                        details != null && details.isJsonObject() ? details.getAsJsonObject() : null);
            }
            if (error != null && error.isJsonPrimitive()) {
                return new Parsed(error.getAsString().trim(), text(object, "message"), null);
            }
        } catch (RuntimeException ignored) {
            // An invalid error body must not hide the HTTP status.
        }
        return EMPTY;
    }

    public static Parsed parse(Response<?> response) {
        try (okhttp3.ResponseBody body = response.errorBody()) {
            return body == null ? EMPTY : parse(body.string());
        } catch (java.io.IOException | RuntimeException ignored) {
            return EMPTY;
        }
    }

    public static String message(Response<?> response) {
        Parsed error = parse(response);
        if (!error.message.isEmpty()) {
            String code = error.code.isEmpty() ? "HTTP " + response.code() : error.code;
            return code + ": " + error.message;
        }
        return "HTTP " + response.code();
    }

    public static String code(Response<?> response) {
        return parse(response).code;
    }

    private static String text(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value != null && value.isJsonPrimitive() ? value.getAsString().trim() : "";
    }
}
