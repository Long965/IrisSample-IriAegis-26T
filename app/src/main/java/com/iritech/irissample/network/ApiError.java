package com.iritech.irissample.network;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import retrofit2.Response;

/** Reads the backend's {"error":{"code","message"}} response. */
public final class ApiError {
    private ApiError() {}

    public static String message(Response<?> response) {
        JsonObject error = readError(response);
        try {
            if (error != null && error.has("message")) {
                String message = error.get("message").getAsString();
                String code = error.has("code") ? error.get("code").getAsString() : "HTTP " + response.code();
                return code + ": " + message;
            }
        } catch (RuntimeException ignored) {
            // An invalid error body must not hide the HTTP status.
        }
        return "HTTP " + response.code();
    }

    public static String code(Response<?> response) {
        JsonObject error = readError(response);
        return error != null && error.has("code") && error.get("code").isJsonPrimitive()
                ? error.get("code").getAsString() : "";
    }

    private static JsonObject readError(Response<?> response) {
        try (okhttp3.ResponseBody body = response.errorBody()) {
            if (body == null) return null;
            return new JsonParser().parse(body.string()).getAsJsonObject().getAsJsonObject("error");
        } catch (java.io.IOException | RuntimeException ignored) {
            return null;
        }
    }
}
