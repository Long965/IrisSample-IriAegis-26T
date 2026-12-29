package com.iritech.irissample.flash;

import com.google.gson.*;
import java.io.IOException;
import java.io.Reader;
import java.util.*;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import okhttp3.*;

/**
 * Observed Team 3 SAMPLE contract, not an approved production Flash service.
 * Deliberately package-private with NO Activity/factory call site. The sample verify endpoint also
 * matches MobileFaceNet and writes attendance. Its combined result must never be used as Flash proof.
 */
final class FlashServerClient {
    interface Clock { long nowMs(); }
    interface Listener<T> {
        void onSuccess(T value);
        void onError(Error error, int httpStatus);
    }
    enum Error { INVALID_REQUEST, INVALID_RESPONSE, EXPIRED, HTTP, NETWORK }
    static final class Challenge {
        final List<FlashPalette.Color> colors;
        final long expiresAtMs;
        private final long notBeforeMs;
        private final FlashServerClient owner;
        private final String token, entityId;
        private boolean consumed;
        private final long generation;
        private Challenge(FlashServerClient owner, String token, String entityId,
                          long requestedAtMs, long expiresAtMs, List<FlashPalette.Color> colors) {
            this.owner = owner; this.token = token; this.entityId = entityId;
            this.expiresAtMs = expiresAtMs; this.colors = FlashPalette.validate(colors);
            notBeforeMs = requestedAtMs + 1200;
            generation = owner.generation;
        }
    }
    static final class ColorImage {
        final String colorId;
        private final byte[] jpeg;
        ColorImage(String colorId, byte[] jpeg) {
            this.colorId = colorId; this.jpeg = copyImage(jpeg);
        }
    }
    static final class CombinedResult {
        final boolean combinedMatched;
        final double shift;
        private CombinedResult(boolean matched, double shift) { combinedMatched = matched; this.shift = shift; }
    }

    private static final MediaType JPEG = MediaType.parse("image/jpeg");
    private final OkHttpClient client;
    private final HttpUrl origin;
    private final Executor delivery;
    private final Clock clock;
    private final Set<Call> active = new HashSet<>();
    private volatile long generation;

    FlashServerClient(OkHttpClient configuredClient, HttpUrl configuredOrigin, Executor delivery, Clock clock) {
        if (configuredClient == null || configuredOrigin == null || !configuredOrigin.isHttps()
                || !configuredOrigin.encodedPath().equals("/") || configuredOrigin.query() != null
                || configuredOrigin.fragment() != null || !configuredOrigin.username().isEmpty()
                || !configuredOrigin.password().isEmpty() || delivery == null || clock == null) {
            throw new IllegalArgumentException("An explicit configured HTTPS origin and transport are required");
        }
        // Retain injected authentication/interceptors/trust configuration. Never retry one-use uploads.
        client = configuredClient.newBuilder().retryOnConnectionFailure(false)
                .followRedirects(false).followSslRedirects(false).callTimeout(35, TimeUnit.SECONDS).build();
        origin = configuredOrigin; this.delivery = delivery; this.clock = clock;
    }

    synchronized void requestChallenge(String entityId, Listener<Challenge> callback) {
        long requestedAt = clock.nowMs();
        String binding = entityId == null || entityId.trim().isEmpty() ? null : entityId.trim();
        HttpUrl.Builder url = origin.newBuilder().addPathSegments("api/v1/liveness/challenge");
        if (binding != null) url.addQueryParameter("entity_id", binding);
        execute(new Request.Builder().url(url.build()).get().build(), callback,
                json -> parseChallenge(json, binding, requestedAt));
    }

    synchronized void verify(Challenge challenge, String entityId, String folder, String subjectId,
                FlashFrame.Box box, byte[] baselineJpeg, List<ColorImage> images, Listener<CombinedResult> callback) {
        try {
            if (challenge == null || challenge.owner != this || clock.nowMs() >= challenge.expiresAtMs) {
                reject(callback, Error.EXPIRED); return;
            }
            if (challenge.generation != generation) { reject(callback, Error.INVALID_REQUEST); return; }
            if (clock.nowMs() < challenge.notBeforeMs || entityId == null || entityId.trim().isEmpty() || box == null
                    || !("students".equals(folder) || "admins".equals(folder))
                    || challenge.entityId != null && !challenge.entityId.equals(entityId)
                    || images == null || images.size() != challenge.colors.size()) {
                reject(callback, Error.INVALID_REQUEST); return;
            }
            MultipartBody.Builder body = new MultipartBody.Builder().setType(MultipartBody.FORM)
                    .addFormDataPart("entity_id", entityId).addFormDataPart("folder", folder)
                    .addFormDataPart("challenge_token", challenge.token)
                    .addFormDataPart("bbox_x", Double.toString(box.x)).addFormDataPart("bbox_y", Double.toString(box.y))
                    .addFormDataPart("bbox_w", Double.toString(box.width)).addFormDataPart("bbox_h", Double.toString(box.height))
                    .addFormDataPart("baseline_file", "baseline.jpg", RequestBody.create(JPEG, copyImage(baselineJpeg)));
            if (subjectId != null && !subjectId.trim().isEmpty()) body.addFormDataPart("subject_id", subjectId);
            for (int i = 0; i < images.size(); i++) {
                ColorImage image = images.get(i);
                if (image == null || !challenge.colors.get(i).id.equals(image.colorId)) {
                    reject(callback, Error.INVALID_REQUEST); return;
                }
                body.addFormDataPart("flash_files", "flash_" + i + ".jpg", RequestBody.create(JPEG, image.jpeg));
            }
            synchronized (challenge) {
                if (challenge.consumed) { reject(callback, Error.INVALID_REQUEST); return; }
                challenge.consumed = true;
            }
            execute(new Request.Builder().url(origin.newBuilder().addPathSegments("api/v1/verify-liveness").build())
                    .post(body.build()).build(), callback, json -> {
                if (clock.nowMs() >= challenge.expiresAtMs) throw new Expired();
                boolean success = bool(json, "success");
                if (!success) return new CombinedResult(false, 0);
                boolean matched = bool(json, "is_matched");
                JsonObject metrics = json.getAsJsonObject("metrics");
                double shift = number(metrics, "shift_score");
                return new CombinedResult(matched, shift);
            });
        } catch (IllegalArgumentException e) { reject(callback, Error.INVALID_REQUEST); }
    }

    synchronized void cancelAll() {
        generation++;
        for (Call call : active) call.cancel();
        active.clear();
    }

    private Challenge parseChallenge(JsonObject json, String entityId, long requestedAt) throws Expired {
        if (!bool(json, "success")) throw new IllegalArgumentException("Challenge refused");
        String token = string(json, "challenge_token");
        if (token.trim().isEmpty() || token.equalsIgnoreCase("null") || token.length() > 512) {
            throw new IllegalArgumentException("Invalid token");
        }
        double ttl = number(json, "ttl");
        if (ttl < 1 || ttl > 65 || ttl != Math.rint(ttl) || requestedAt < 0) {
            throw new IllegalArgumentException("Invalid TTL");
        }
        long expires = requestedAt + (long) ttl * 1000;
        if (expires < requestedAt || clock.nowMs() >= expires) throw new Expired();
        JsonArray rawColors = json.getAsJsonArray("colors");
        if (rawColors == null || (rawColors.size() != 3 && rawColors.size() != 4)) {
            throw new IllegalArgumentException("Invalid colors");
        }
        List<FlashPalette.Color> colors = new ArrayList<>();
        for (JsonElement entry : rawColors) {
            JsonObject color = entry.getAsJsonObject();
            FlashPalette.Color canonical = FlashPalette.byId(string(color, "id"));
            if (string(color, "name").trim().isEmpty() || !canonical.hex.equalsIgnoreCase(string(color, "hex"))) {
                throw new IllegalArgumentException("Invalid color metadata");
            }
            JsonArray rgb = color.getAsJsonArray("rgb");
            if (rgb == null || rgb.size() != 3) throw new IllegalArgumentException("Invalid RGB");
            int[] expected = {canonical.red, canonical.green, canonical.blue};
            for (int i = 0; i < 3; i++) {
                if (!rgb.get(i).isJsonPrimitive() || !rgb.get(i).getAsJsonPrimitive().isNumber()
                        || rgb.get(i).getAsDouble() != expected[i]) throw new IllegalArgumentException("Invalid RGB");
            }
            colors.add(canonical);
        }
        return new Challenge(this, token, entityId, requestedAt, expires, colors);
    }

    private interface Parser<T> { T parse(JsonObject json) throws Expired; }
    private static final class Expired extends IOException { }

    private <T> void execute(Request request, Listener<T> callback, Parser<T> parser) {
        final long ticket;
        final Call call = client.newCall(request);
        synchronized (this) { ticket = generation; active.add(call); }
        call.enqueue(new Callback() {
            @Override public void onFailure(Call ignored, IOException e) {
                synchronized (FlashServerClient.this) { active.remove(call); }
                post(ticket, () -> callback.onError(Error.NETWORK, 0));
            }
            @Override public void onResponse(Call ignored, Response response) {
                T value = null;
                Error failure = null;
                int status = 0;
                try (Response res = response) {
                    if (!res.isSuccessful()) { failure = Error.HTTP; status = res.code(); }
                    else value = parser.parse(new JsonParser().parse(readJson(res.body())).getAsJsonObject());
                } catch (Expired e) { failure = Error.EXPIRED; }
                catch (IOException e) { failure = Error.NETWORK; }
                catch (RuntimeException e) { failure = Error.INVALID_RESPONSE; }
                finally { synchronized (FlashServerClient.this) { active.remove(call); } }
                final T parsed = value;
                final Error error = failure;
                final int code = status;
                // Client callback exceptions cannot turn a delivered success into a second error callback.
                post(ticket, () -> { if (error == null) callback.onSuccess(parsed); else callback.onError(error, code); });
            }
        });
    }

    private synchronized <T> void reject(Listener<T> callback, Error error) {
        post(generation, () -> callback.onError(error, 0));
    }
    private void post(long ticket, Runnable callback) {
        delivery.execute(() -> {
            synchronized (FlashServerClient.this) { if (generation == ticket) callback.run(); }
        });
    }
    private static byte[] copyImage(byte[] jpeg) {
        if (jpeg == null || jpeg.length == 0 || jpeg.length > 5 * 1024 * 1024) {
            throw new IllegalArgumentException("Invalid image");
        }
        return jpeg.clone();
    }
    private static String readJson(ResponseBody body) throws IOException {
        if (body == null) throw new IllegalArgumentException("Empty response");
        StringBuilder text = new StringBuilder();
        Reader reader = body.charStream();
        char[] buffer = new char[2048];
        int n;
        while ((n = reader.read(buffer)) != -1) {
            if (text.length() + n > 65536) throw new IllegalArgumentException("Oversized response");
            text.append(buffer, 0, n);
        }
        return text.toString();
    }
    private static JsonPrimitive primitive(JsonObject object, String key) {
        if (object == null || !object.has(key) || !object.get(key).isJsonPrimitive()) {
            throw new IllegalArgumentException("Missing field");
        }
        return object.getAsJsonPrimitive(key);
    }
    private static String string(JsonObject object, String key) {
        JsonPrimitive p = primitive(object, key);
        if (!p.isString()) throw new IllegalArgumentException("Expected string");
        return p.getAsString();
    }
    private static boolean bool(JsonObject object, String key) {
        JsonPrimitive p = primitive(object, key);
        if (!p.isBoolean()) throw new IllegalArgumentException("Expected boolean");
        return p.getAsBoolean();
    }
    private static double number(JsonObject object, String key) {
        JsonPrimitive p = primitive(object, key);
        if (!p.isNumber() || !FlashFrame.finite(p.getAsDouble())) throw new IllegalArgumentException("Expected finite number");
        return p.getAsDouble();
    }
}
