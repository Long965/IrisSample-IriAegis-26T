package com.iritech.irissample;

import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Gộp LivenessApiClient (gọi FastAPI backend) và FlashChallengeController (quản lý trạng thái phiên Flash).
 * Không trực tiếp lấy frame từ Camera; FaceCaptureActivity truyền dữ liệu/sự kiện vào.
 */
public class LivenessChallengeManager {

    private static final String TAG = "LivenessChallengeMgr";

    public static final String BASE_URL_EMULATOR = "http://10.0.2.2:8000";
    public static final String BASE_URL_LAN      = "http://192.168.2.103:8000";

    private static final String CHALLENGE_PATH = "api/v1/liveness/challenge";
    private static final String VERIFY_PATH    = "api/v1/verify-liveness";
    private static final MediaType MEDIA_TYPE_JPEG = MediaType.parse("image/jpeg");

    // ==================== DATA MODELS ====================

    public enum State {
        IDLE,              // Chưa có phiên Challenge
        READY,             // Đã nhận Challenge, sẵn sàng chụp baseline và bắt đầu nhịp Flash đầu
        FLASHING,          // Đang hiển thị màu Flash hiện tại, chờ đủ thời gian ổn định
        CAPTURING_COLOR,   // Đang trong cửa sổ nhận ảnh cho màu hiện tại
        COMPLETED,         // Đã thu thập đủ ảnh cho toàn bộ màu trong Challenge
        EXPIRED,           // Hết hạn TTL của phiên Challenge
        ERROR              // Xảy ra lỗi trong quá trình chạy phiên
    }

    public static final class FlashColor {
        public final String id;
        public final String name;
        public final String hex;
        public final int[] rgb;
        public final int androidColor;

        public FlashColor(String id, String name, String hex, int[] rgb) {
            this.id = id != null ? id : "";
            this.name = name != null ? name : this.id;
            this.hex = hex != null ? hex : "#FF0000";

            int[] safeRgb = (rgb != null && rgb.length >= 3)
                    ? new int[]{clampInt(rgb[0]), clampInt(rgb[1]), clampInt(rgb[2])}
                    : new int[]{255, 0, 0};
            this.rgb = safeRgb;

            int parsed;
            try {
                parsed = Color.parseColor(this.hex);
            } catch (Exception e) {
                parsed = Color.rgb(safeRgb[0], safeRgb[1], safeRgb[2]);
            }
            this.androidColor = parsed;
        }

        private static int clampInt(int v) {
            return Math.max(0, Math.min(255, v));
        }
    }

    public static final class FlashChallenge {
        public final String challengeToken;
        public final int ttlSeconds;
        public final List<FlashColor> colors;

        public FlashChallenge(String challengeToken, int ttlSeconds, List<FlashColor> colors) {
            this.challengeToken = challengeToken;
            this.ttlSeconds = ttlSeconds;
            this.colors = Collections.unmodifiableList(new ArrayList<>(colors));
        }
    }

    public static final class VerifyResponse {
        public final boolean success;
        public final boolean isMatched;
        public final boolean requiresRegistration;
        public final String message;
        public final double realScore;
        public final double spoofScore;
        public final double shiftScore;
        public final double matchSimilarity;

        public VerifyResponse(boolean success, boolean isMatched, boolean requiresRegistration,
                              String message, double realScore, double spoofScore,
                              double shiftScore, double matchSimilarity) {
            this.success = success;
            this.isMatched = isMatched;
            this.requiresRegistration = requiresRegistration;
            this.message = message;
            this.realScore = realScore;
            this.spoofScore = spoofScore;
            this.shiftScore = shiftScore;
            this.matchSimilarity = matchSimilarity;
        }
    }

    public static final class FlashStepTiming {
        public final int colorIndex;
        public final FlashColor color;
        public final long startElapsedMs;
        public final long endElapsedMs;
        public final File capturedFile;

        public FlashStepTiming(int colorIndex, FlashColor color,
                               long startElapsedMs, long endElapsedMs, File capturedFile) {
            this.colorIndex = colorIndex;
            this.color = color;
            this.startElapsedMs = startElapsedMs;
            this.endElapsedMs = endElapsedMs;
            this.capturedFile = capturedFile;
        }
    }

    // ==================== CALLBACKS & LISTENER ====================

    public interface ApiCallback<T> {
        void onSuccess(T result);
        void onError(String message, int httpCode);
    }

    public interface SessionListener {
        void onStateChanged(State newState, String detail);
        void onDisplayFlashColor(int colorIndex, FlashColor color);
        void onChallengeCompleted(File baselineFile, List<File> flashFiles);
        void onChallengeReset(String reason, boolean deleteTempFiles);
    }

    // ==================== NETWORK FIELDS ====================

    private final HttpUrl baseUrl;
    private final OkHttpClient httpClient;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Set<Call> activeCalls = Collections.newSetFromMap(new ConcurrentHashMap<>());
    private final AtomicLong requestGeneration = new AtomicLong(0);

    // ==================== SESSION STATE FIELDS ====================

    private final long minDisplayDurationMs;
    private final long maxStepDurationMs;
    private final SessionListener listener;

    private State state = State.IDLE;
    private String challengeToken;
    private long expiresAtElapsedMs;
    private List<FlashColor> colors = Collections.emptyList();

    private int currentColorIndex = -1;
    private long currentStepStartElapsedMs;
    private long currentStepEndElapsedMs;

    private File baselineFile;
    private final List<File> flashFiles = new ArrayList<>();
    private final List<FlashStepTiming> stepTimings = new ArrayList<>();

    // ==================== CONSTRUCTORS ====================

    public LivenessChallengeManager(long minDisplayDurationMs, long maxStepDurationMs, SessionListener listener) {
        this(isProbablyEmulator() ? BASE_URL_EMULATOR : BASE_URL_LAN,
                minDisplayDurationMs, maxStepDurationMs, listener);
    }

    public LivenessChallengeManager(String baseUrl, long minDisplayDurationMs,
                                    long maxStepDurationMs, SessionListener listener) {
        if (minDisplayDurationMs < 0) {
            throw new IllegalArgumentException("minDisplayDurationMs phải >= 0");
        }
        if (maxStepDurationMs <= minDisplayDurationMs) {
            throw new IllegalArgumentException("maxStepDurationMs phải lớn hơn minDisplayDurationMs");
        }

        String normalized = (baseUrl != null && !baseUrl.trim().isEmpty())
                ? baseUrl.trim() : BASE_URL_LAN;
        if (!normalized.endsWith("/")) normalized += "/";
        HttpUrl parsed = HttpUrl.parse(normalized);
        if (parsed == null) {
            throw new IllegalArgumentException("Base URL không hợp lệ: " + baseUrl);
        }

        this.baseUrl = parsed;
        this.minDisplayDurationMs = minDisplayDurationMs;
        this.maxStepDurationMs = maxStepDurationMs;
        this.listener = listener;

        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(10, TimeUnit.SECONDS)
                .readTimeout(25, TimeUnit.SECONDS)
                .writeTimeout(25, TimeUnit.SECONDS)
                .callTimeout(35, TimeUnit.SECONDS)
                .build();
    }

    private static boolean isProbablyEmulator() {
        return (Build.FINGERPRINT != null && (Build.FINGERPRINT.startsWith("generic")
                || Build.FINGERPRINT.startsWith("unknown")))
                || (Build.MODEL != null && (Build.MODEL.contains("google_sdk")
                || Build.MODEL.contains("Emulator")
                || Build.MODEL.contains("Android SDK built for x86")))
                || (Build.MANUFACTURER != null && Build.MANUFACTURER.contains("Genymotion"));
    }

    // ==================== 1. API: GET CHALLENGE ====================

    /**
     * Gọi bất đồng bộ GET /api/v1/liveness/challenge.
     * entityId có thể null/rỗng nếu backend không bắt buộc.
     */
    public void requestFlashChallenge(String entityId, ApiCallback<FlashChallenge> callback) {
        HttpUrl.Builder urlBuilder = baseUrl.newBuilder().addPathSegments(CHALLENGE_PATH);
        if (entityId != null && !entityId.trim().isEmpty()) {
            urlBuilder.addQueryParameter("entity_id", entityId.trim());
        }

        Request request = new Request.Builder()
                .url(urlBuilder.build())
                .get()
                .build();

        executeRequest(request, callback, this::parseChallenge);
    }

    private FlashChallenge parseChallenge(JSONObject json) throws Exception {
        if (!json.optBoolean("success", false)) {
            throw new IllegalStateException(
                    json.optString("message", "Backend không cấp được Challenge"));
        }

        String token = json.optString("challenge_token", "").trim();
        int ttl = json.optInt("ttl", 0);
        if (token.isEmpty() || "null".equalsIgnoreCase(token)) {
            throw new IllegalStateException("challenge_token không hợp lệ");
        }
        if (ttl <= 0) {
            throw new IllegalStateException("ttl phải lớn hơn 0");
        }

        JSONArray colorArray = json.optJSONArray("colors");
        if (colorArray == null || colorArray.length() == 0) {
            throw new IllegalStateException("Challenge không có danh sách màu");
        }

        List<FlashColor> parsedColors = new ArrayList<>();
        Set<String> seenIds = new HashSet<>();
        for (int i = 0; i < colorArray.length(); i++) {
            JSONObject cObj = colorArray.optJSONObject(i);
            if (cObj == null) {
                throw new IllegalStateException("Phần tử colors[" + i + "] không hợp lệ");
            }

            String id = cObj.optString("id", "color_" + i).trim();
            String name = cObj.optString("name", id).trim();
            String hex = cObj.optString("hex", "#FF0000").trim();
            if (!seenIds.add(id)) {
                throw new IllegalStateException("Challenge chứa id màu bị trùng: " + id);
            }

            int[] rgb = new int[]{255, 0, 0};
            JSONArray rgbArr = cObj.optJSONArray("rgb");
            if (rgbArr != null && rgbArr.length() >= 3) {
                rgb[0] = rgbArr.optInt(0, 255);
                rgb[1] = rgbArr.optInt(1, 0);
                rgb[2] = rgbArr.optInt(2, 0);
            }
            parsedColors.add(new FlashColor(id, name, hex, rgb));
        }

        return new FlashChallenge(token, ttl, parsedColors);
    }

    // ==================== 2. API: POST VERIFY LIVENESS ====================

    /**
     * Gửi kết quả của phiên hiện tại lên POST /api/v1/verify-liveness.
     * Tự dùng challengeToken, baselineFile, flashFiles đang lưu trong Manager.
     */
    public void verifyCurrentSession(
            String entityId,
            String folder,
            String subjectId,
            float bboxX,
            float bboxY,
            float bboxW,
            float bboxH,
            ApiCallback<VerifyResponse> callback
    ) {
        if (challengeToken == null || challengeToken.trim().isEmpty()) {
            notifyError(callback, "Chưa có challenge_token hợp lệ", -1);
            return;
        }
        if (!isValidFile(baselineFile)) {
            notifyError(callback, "Ảnh baseline không tồn tại hoặc rỗng", -1);
            return;
        }
        if (flashFiles.size() != colors.size() || colors.isEmpty()) {
            notifyError(callback,
                    "Số lượng ảnh Flash (" + flashFiles.size() + ") không khớp số màu (" + colors.size() + ")",
                    -1);
            return;
        }
        for (int i = 0; i < flashFiles.size(); i++) {
            if (!isValidFile(flashFiles.get(i))) {
                notifyError(callback, "Ảnh Flash thứ " + (i + 1) + " không hợp lệ", -1);
                return;
            }
        }

        String safeFolder = (folder != null && !folder.trim().isEmpty()) ? folder.trim() : "students";

        MultipartBody.Builder mp = new MultipartBody.Builder()
                .setType(MultipartBody.FORM)
                .addFormDataPart("entity_id", entityId != null ? entityId.trim() : "")
                .addFormDataPart("folder", safeFolder)
                .addFormDataPart("challenge_token", challengeToken)
                .addFormDataPart("bbox_x", String.valueOf(clamp01(bboxX)))
                .addFormDataPart("bbox_y", String.valueOf(clamp01(bboxY)))
                .addFormDataPart("bbox_w", String.valueOf(clamp01(bboxW)))
                .addFormDataPart("bbox_h", String.valueOf(clamp01(bboxH)))
                .addFormDataPart("baseline_file", baselineFile.getName(),
                        RequestBody.create(baselineFile, MEDIA_TYPE_JPEG));

        if (subjectId != null && !subjectId.trim().isEmpty()) {
            mp.addFormDataPart("subject_id", subjectId.trim());
        }

        for (int i = 0; i < flashFiles.size(); i++) {
            File f = flashFiles.get(i);
            mp.addFormDataPart(
                    "flash_files",
                    "flash_" + i + ".jpg",
                    RequestBody.create(f, MEDIA_TYPE_JPEG)
            );
        }

        Request request = new Request.Builder()
                .url(baseUrl.newBuilder().addPathSegments(VERIFY_PATH).build())
                .post(mp.build())
                .build();

        executeRequest(request, callback, this::parseVerifyResponse);
    }

    private VerifyResponse parseVerifyResponse(JSONObject json) {
        boolean success = json.optBoolean("success", false);
        boolean isMatched = json.optBoolean("is_matched", false);
        boolean requiresReg = json.optBoolean("requires_registration", false);
        String message = json.optString("message", success ? "Xác thực thành công!" : "Xác thực thất bại!");

        double realScore = 0.0;
        double spoofScore = 0.0;
        double shiftScore = 0.0;
        double matchSim = 0.0;

        JSONObject metrics = json.optJSONObject("metrics");
        if (metrics != null) {
            realScore = metrics.optDouble("real_score", 0.0);
            spoofScore = metrics.optDouble("spoof_score", 0.0);
            shiftScore = metrics.optDouble("shift_score", 0.0);
            matchSim = metrics.optDouble("match_similarity", 0.0);
        }

        Log.d(TAG, String.format("Verify -> success=%b, matched=%b, real=%.3f, shift=%.3f, sim=%.3f | %s",
                success, isMatched, realScore, shiftScore, matchSim, message));

        return new VerifyResponse(success, isMatched, requiresReg, message,
                realScore, spoofScore, shiftScore, matchSim);
    }

    // ==================== 3. SESSION CONTROLLER LOGIC ====================

    public void startChallenge(FlashChallenge challenge) {
        clearSessionData(false);

        if (challenge == null
                || challenge.challengeToken == null
                || challenge.challengeToken.trim().isEmpty()
                || challenge.ttlSeconds <= 0
                || challenge.colors == null
                || challenge.colors.isEmpty()) {
            setError("Dữ liệu Challenge không hợp lệ", false);
            return;
        }

        long now = SystemClock.elapsedRealtime();
        this.challengeToken = challenge.challengeToken.trim();
        this.expiresAtElapsedMs = now + (challenge.ttlSeconds * 1000L);
        this.colors = Collections.unmodifiableList(new ArrayList<>(challenge.colors));
        this.currentColorIndex = -1;
        this.currentStepStartElapsedMs = 0L;
        this.currentStepEndElapsedMs = 0L;

        setState(State.READY, "Đã nhận Challenge (" + colors.size() + " màu), chờ ảnh baseline");
    }

    public boolean setBaselineAndBeginFlash(File baselineImageFile) {
        if (checkExpired()) return false;
        if (state != State.READY) {
            setError("Không thể đặt baseline ở trạng thái " + state, false);
            return false;
        }
        if (!isValidFile(baselineImageFile)) {
            setError("Ảnh baseline không hợp lệ", false);
            return false;
        }

        this.baselineFile = baselineImageFile;
        moveToColorStep(0);
        return true;
    }

    public boolean openCaptureWindowForCurrentColor() {
        if (checkExpired()) return false;
        if (state != State.FLASHING || currentColorIndex < 0 || currentColorIndex >= colors.size()) {
            return false;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - currentStepStartElapsedMs < minDisplayDurationMs) {
            return false;
        }
        setState(State.CAPTURING_COLOR, "Đang nhận ảnh màu " + (currentColorIndex + 1) + "/" + colors.size());
        return true;
    }

    public boolean submitFlashFrame(boolean faceDetected, File capturedColorFile) {
        if (checkExpired()) return false;

        if (!faceDetected) {
            reset("Mất khuôn mặt trong quá trình Flash", true);
            return false;
        }
        if (state != State.FLASHING && state != State.CAPTURING_COLOR) {
            return false;
        }
        if (currentColorIndex < 0 || currentColorIndex >= colors.size()) {
            setError("Chỉ số màu hiện tại không hợp lệ", true);
            return false;
        }

        long now = SystemClock.elapsedRealtime();
        if (now - currentStepStartElapsedMs > maxStepDurationMs) {
            reset("Quá thời gian xử lý nhịp Flash màu thứ " + (currentColorIndex + 1), true);
            return false;
        }
        if (now - currentStepStartElapsedMs < minDisplayDurationMs) {
            return false;
        }
        if (!isValidFile(capturedColorFile)) {
            setError("Ảnh Flash của màu " + getCurrentColor().name + " không hợp lệ", true);
            return false;
        }

        flashFiles.add(capturedColorFile);
        currentStepEndElapsedMs = now;
        stepTimings.add(new FlashStepTiming(
                currentColorIndex,
                getCurrentColor(),
                currentStepStartElapsedMs,
                currentStepEndElapsedMs,
                capturedColorFile
        ));

        int nextIndex = currentColorIndex + 1;
        if (nextIndex < colors.size()) {
            moveToColorStep(nextIndex);
        } else {
            setState(State.COMPLETED, "Đã thu thập đủ " + flashFiles.size() + " ảnh Flash");
            if (listener != null) {
                listener.onChallengeCompleted(
                        baselineFile,
                        Collections.unmodifiableList(new ArrayList<>(flashFiles))
                );
            }
        }
        return true;
    }

    public boolean tickTimeouts() {
        if (state == State.IDLE || state == State.COMPLETED || state == State.EXPIRED) {
            return false;
        }
        if (checkExpired()) {
            return true;
        }
        if ((state == State.FLASHING || state == State.CAPTURING_COLOR)
                && currentStepStartElapsedMs > 0L
                && (SystemClock.elapsedRealtime() - currentStepStartElapsedMs) > maxStepDurationMs) {
            reset("Hết thời gian cho nhịp Flash hiện tại", true);
            return true;
        }
        return false;
    }

    public void onFaceLost() {
        if (state == State.FLASHING || state == State.CAPTURING_COLOR || state == State.READY) {
            reset("Mất khuôn mặt", true);
        }
    }

    public void reset(String reason, boolean deleteTempFiles) {
        cancelRequests();
        clearSessionData(deleteTempFiles);
        this.state = State.IDLE;
        if (listener != null) {
            listener.onChallengeReset(reason != null ? reason : "Đã reset phiên Flash", deleteTempFiles);
            listener.onStateChanged(State.IDLE, reason);
        }
    }

    public void cancelRequests() {
        requestGeneration.incrementAndGet();
        for (Call call : activeCalls) {
            call.cancel();
        }
        activeCalls.clear();
    }

    // ==================== INTERNAL HELPERS ====================

    private interface JsonParser<T> {
        T parse(JSONObject json) throws Exception;
    }

    private <T> void executeRequest(Request request, ApiCallback<T> callback, JsonParser<T> parser) {
        final long generation = requestGeneration.get();
        final Call call = httpClient.newCall(request);
        activeCalls.add(call);

        call.enqueue(new Callback() {
            @Override
            public void onFailure(Call call, IOException e) {
                activeCalls.remove(call);
                if (call.isCanceled()) return;
                notifyErrorIfCurrent(generation, callback,
                        "Lỗi mạng hoặc timeout: " + e.getMessage(), -1);
            }

            @Override
            public void onResponse(Call call, Response response) {
                activeCalls.remove(call);
                try (Response res = response) {
                    String rawBody = res.body() != null ? res.body().string() : "";
                    if (!res.isSuccessful()) {
                        notifyErrorIfCurrent(generation, callback,
                                extractErrorMessage(rawBody, res.code()), res.code());
                        return;
                    }
                    if (rawBody.isEmpty()) {
                        notifyErrorIfCurrent(generation, callback,
                                "Server trả về rỗng (HTTP " + res.code() + ")", res.code());
                        return;
                    }

                    JSONObject json = new JSONObject(rawBody);
                    T result = parser.parse(json);
                    if (callback != null) {
                        mainHandler.post(() -> {
                            if (generation == requestGeneration.get()) {
                                callback.onSuccess(result);
                            }
                        });
                    }
                } catch (JSONException e) {
                    notifyErrorIfCurrent(generation, callback, "JSON response không hợp lệ", -1);
                } catch (Exception e) {
                    notifyErrorIfCurrent(generation, callback,
                            "Lỗi xử lý dữ liệu: " + e.getMessage(), -1);
                }
            }
        });
    }

    private String extractErrorMessage(String body, int code) {
        try {
            JSONObject json = new JSONObject(body);
            return json.optString("message", json.optString("detail", "HTTP " + code));
        } catch (JSONException e) {
            return "HTTP " + code + ": " + body;
        }
    }

    private void notifyErrorIfCurrent(long generation, ApiCallback<?> callback, String message, int code) {
        if (callback == null) return;
        mainHandler.post(() -> {
            if (generation == requestGeneration.get()) {
                callback.onError(message, code);
            }
        });
    }

    private void notifyError(ApiCallback<?> callback, String message, int code) {
        if (callback == null) return;
        mainHandler.post(() -> callback.onError(message, code));
    }

    private void moveToColorStep(int index) {
        this.currentColorIndex = index;
        this.currentStepStartElapsedMs = SystemClock.elapsedRealtime();
        this.currentStepEndElapsedMs = 0L;
        setState(State.FLASHING, "Hiển thị màu " + (index + 1) + "/" + colors.size());
        if (listener != null) {
            listener.onDisplayFlashColor(index, getCurrentColor());
        }
    }

    private boolean checkExpired() {
        if (state == State.IDLE || state == State.COMPLETED || state == State.EXPIRED) {
            return state == State.EXPIRED;
        }
        if (expiresAtElapsedMs > 0L && SystemClock.elapsedRealtime() >= expiresAtElapsedMs) {
            cancelRequests();
            clearSessionData(true);
            this.state = State.EXPIRED;
            if (listener != null) {
                listener.onChallengeReset("Phiên Challenge đã hết hạn TTL", true);
                listener.onStateChanged(State.EXPIRED, "Hết thời hạn Challenge");
            }
            return true;
        }
        return false;
    }

    private void setError(String detail, boolean deleteTempFiles) {
        clearSessionData(deleteTempFiles);
        this.state = State.ERROR;
        if (listener != null) {
            listener.onStateChanged(State.ERROR, detail);
        }
    }

    private void setState(State newState, String detail) {
        this.state = newState;
        if (listener != null) {
            listener.onStateChanged(newState, detail);
        }
    }

    private void clearSessionData(boolean deleteTempFiles) {
        if (deleteTempFiles) {
            deleteFileQuietly(baselineFile);
            for (File f : flashFiles) deleteFileQuietly(f);
        }
        baselineFile = null;
        flashFiles.clear();
        stepTimings.clear();
        colors = Collections.emptyList();
        challengeToken = null;
        expiresAtElapsedMs = 0L;
        currentColorIndex = -1;
        currentStepStartElapsedMs = 0L;
        currentStepEndElapsedMs = 0L;
    }

    private static boolean isValidFile(File f) {
        return f != null && f.exists() && f.isFile() && f.canRead() && f.length() > 0;
    }

    private static float clamp01(float val) {
        if (Float.isNaN(val) || val < 0f) return 0f;
        if (val > 1f) return 1f;
        return val;
    }

    private static void deleteFileQuietly(File file) {
        if (file != null && file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    // ==================== GETTERS ====================

    public State getState() { return state; }
    public String getBaseUrl() { return baseUrl.toString(); }
    public String getChallengeToken() { return challengeToken; }
    public List<FlashColor> getColors() { return colors; }
    public int getCurrentColorIndex() { return currentColorIndex; }
    public File getBaselineFile() { return baselineFile; }
    public List<File> getFlashFiles() { return Collections.unmodifiableList(new ArrayList<>(flashFiles)); }
    public List<FlashStepTiming> getStepTimings() { return Collections.unmodifiableList(new ArrayList<>(stepTimings)); }
    public long getCurrentStepStartElapsedMs() { return currentStepStartElapsedMs; }
    public long getCurrentStepEndElapsedMs() { return currentStepEndElapsedMs; }
    public boolean isCompleted() { return state == State.COMPLETED; }

    public FlashColor getCurrentColor() {
        return (currentColorIndex >= 0 && currentColorIndex < colors.size())
                ? colors.get(currentColorIndex) : null;
    }

    public long getRemainingTimeMs() {
        if (expiresAtElapsedMs <= 0L) return 0L;
        return Math.max(0L, expiresAtElapsedMs - SystemClock.elapsedRealtime());
    }
}
