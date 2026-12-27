package com.iritech.irissample;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import com.google.gson.JsonObject;
import com.iritech.irissample.auth.TokenAuthenticator;
import okhttp3.MultipartBody;
import com.iritech.irissample.network.ApiError;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;

import okhttp3.Call;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/** No disk cache, request logging or redirects. The student client owns its token refresh. */
final class QrApi {
    private static final String SESSIONS = "api/v1/attendance/qr/sessions";
    private static final MediaType JSON = MediaType.parse("application/json; charset=utf-8");
    private static final OkHttpClient ADMIN = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false).build();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private QrApi() {}

    interface Callback {
        void onResult(JSONObject data, String error, int attemptsLeft);
    }

    private static final String CAPABILITIES = "api/v1/attendance/qr/capabilities";

    static boolean supportsPhoto(JSONObject data) {
        return data != null && Boolean.TRUE.equals(data.opt("enabled"))
                && "IRIAEGIS_QR_V1".equals(data.optString("protocol"))
                && "LOCAL_ACTIVE_PASSIVE_PHOTO_V1".equals(data.optString("capture_contract"))
                && "SERVER_R50_PHOTO_V1".equals(data.optString("verification_contract"))
                && "r50".equalsIgnoreCase(data.optString("face_model"))
                && "multipart/form-data".equalsIgnoreCase(data.optString("checkin_content_type"))
                && "IRIAEGIS_CONTEXT_V1".equals(data.optString("context_contract"));
    }

    static Call capabilities(StudentSession session, Callback callback) {
        return enqueue(studentClient(session), new Request.Builder().url(session.server + CAPABILITIES),
                null, callback);
    }

    static Call capabilities(Context context, Callback callback) {
        return lecturer(context, null, null, callback);
    }

    static Call open(Context context, String subjectId, Callback callback) {
        JsonObject body = new JsonObject();
        body.addProperty("subject_id", subjectId);
        return lecturer(context, null, body, callback);
    }

    static Call poll(Context context, String id, Callback callback) {
        return lecturer(context, id, null, callback);
    }

    static Call close(Context context, String id, Callback callback) {
        return lecturer(context, id, new JsonObject(), callback);
    }

    private static Call lecturer(Context context, String id, JsonObject body, Callback callback) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        String token = prefs.getAuthToken().trim();
        if (!prefs.isServerMode() || token.isEmpty() || AccessPolicy.email() == null)
            return fail(callback, "UNAUTHORIZED");
        try {
            String base = SyncApiFactory.normalizeAndValidateBaseUrl(prefs.getServerUrl());
            HttpUrl.Builder url = HttpUrl.get(base + (id == null && body == null ? CAPABILITIES : SESSIONS)).newBuilder();
            if (id != null) {
                url.addPathSegment(id);
                if (body != null) url.addPathSegment("close");
            }
            OkHttpClient client = ADMIN.newBuilder()
                    .authenticator(new TokenAuthenticator(context.getApplicationContext(), base)).build();
            Request.Builder request = new Request.Builder().url(url.build())
                    .header("Authorization", "Bearer " + token);
            if (id != null && body != null) {
                request.post(RequestBody.create(null, new byte[0]));
                body = null;
            }
            return enqueue(client, request, body, callback);
        } catch (IllegalArgumentException invalid) {
            return fail(callback, "NETWORK");
        }
    }

    static Call scan(StudentSession session, String code, Callback callback) {
        if (code == null || !code.startsWith("IRIQR1.")) return fail(callback, "QR_INVALID");
        JsonObject body = new JsonObject();
        body.addProperty("code", code);
        return student(session, "qr-scan", body, callback);
    }

    static Call checkin(StudentSession session, String ticket, byte[] image, Callback callback) {
        if (ticket == null || ticket.trim().isEmpty()) return fail(callback, "TICKET_EXPIRED");
        if (!validPhoto(image)) return fail(callback, "INVALID_FACE");
        Request.Builder request = new Request.Builder().url(session.server + "api/v1/student/me/qr-checkin")
                .post(photoBody(ticket, image));
        return enqueue(studentClient(session), request, null, callback);
    }

    static boolean validPhoto(byte[] image) {
        return image != null && image.length > 0 && image.length <= 5 * 1024 * 1024;
    }

    static MultipartBody photoBody(String ticket, byte[] image) {
        MultipartBody.Builder form = new MultipartBody.Builder().setType(MultipartBody.FORM);
        if (ticket != null) form.addFormDataPart("ticket", ticket);
        return form.addFormDataPart(ticket == null ? "photo" : "image", "face.jpg",
                RequestBody.create(MediaType.parse("image/jpeg"), okio.ByteString.of(image))).build();
    }

    private static OkHttpClient studentClient(StudentSession session) {
        return session.client.newBuilder().followRedirects(false).followSslRedirects(false)
                .retryOnConnectionFailure(false).build();
    }

    private static Call student(StudentSession session, String endpoint, JsonObject body, Callback callback) {
        Request.Builder request = new Request.Builder().url(session.server + "api/v1/student/me/" + endpoint);
        return enqueue(studentClient(session), request, body, callback);
    }

    private static Call fail(Callback callback, String error) {
        MAIN.post(() -> callback.onResult(null, error, -1));
        return null;
    }

    private static Call enqueue(OkHttpClient client, Request.Builder request, JsonObject body, Callback callback) {
        request.header("Cache-Control", "no-store").header("Accept", "application/json");
        if (body != null) request.post(RequestBody.create(JSON, body.toString()));
        Call call = client.newCall(request.build());
        call.enqueue(new okhttp3.Callback() {
            @Override public void onFailure(Call call, IOException e) {
                deliver(null, "NETWORK", -1);
            }

            @Override public void onResponse(Call call, Response response) throws IOException {
                try (Response result = response) {
                    parse(result.code(), result.body() == null ? "" : result.body().string(), this::deliver);
                } catch (IOException e) {
                    onFailure(call, e);
                }
            }

            private void deliver(JSONObject data, String error, int attempts) {
                MAIN.post(() -> {
                    if (!call.isCanceled()) callback.onResult(data, error, attempts);
                });
            }
        });
        return call;
    }

    static void parse(int status, String body, Callback callback) {
        if (status == 200 || status == 201) {
            try {
                callback.onResult(new JSONObject(body == null ? "" : body), null, -1);
            } catch (JSONException invalid) {
                callback.onResult(null, "INVALID_RESPONSE", -1);
            }
            return;
        }
        ApiError.Parsed error = ApiError.parse(body);
        String code = com.iritech.irissample.network.ApiError.faceReason(error);
        if (status == 503 && code.isEmpty()) code = "SERVICE_UNAVAILABLE";
        else if (status == 401 || (status == 403 && !"NOT_ENROLLED".equals(code))) code = "UNAUTHORIZED";
        else if (status == 429) code = "TOO_MANY_ATTEMPTS";
        else if (code.isEmpty()) code = "INVALID_RESPONSE";
        int attempts = -1;
        if (error.details != null && error.details.has("attempts_left")) {
            try {
                attempts = error.details.get("attempts_left").getAsInt();
            } catch (RuntimeException ignored) { /* Optional hint. */ }
        }
        callback.onResult(null, code, attempts);
    }

    static String message(String code, int attempts) {
        String hint = ApiError.faceHint(code);
        if (hint != null) return hint;
        switch (code == null ? "" : code) {
            case "QR_UNSUPPORTED": return "Máy chủ chưa hỗ trợ điểm danh QR bằng ảnh R50. Hãy liên hệ quản trị viên.";
            case "QR_INVALID": return "Mã không hợp lệ. Hãy quét mã điểm danh do giảng viên mở.";
            case "QR_EXPIRED": return "Mã đã hết hạn. Hãy quét mã mới trên màn hình giảng viên.";
            case "QR_CLOSED": return "Phiên điểm danh đã kết thúc. Hãy mở phiên mới nếu vẫn trong giờ học.";
            case "NOT_ENROLLED": return "Bạn chưa có tên trong lớp. Hãy nhờ giảng viên kiểm tra danh sách.";
            case "NOT_CLASS_TIME": return "Ngoài giờ quét mã. Hãy kiểm tra lịch học và quét trong 15 phút đầu buổi học hoặc 15 phút sau khi tan.";
            case "FACE_NOT_REGISTERED": return "Bạn chưa đăng ký khuôn mặt. Hãy mở “Khuôn mặt điểm danh” trong mục Tôi để đăng ký.";
            case "TOO_MANY_ATTEMPTS": return "Bạn đã thử quá nhiều lần. Hãy liên hệ giảng viên để được hỗ trợ.";
            case "TICKET_EXPIRED": return "Lượt xác thực đã hết hạn. Hãy quét lại mã điểm danh.";
            case "FACE_NOT_MATCHED":
                if (attempts == 0) return "Khuôn mặt không khớp và đã hết lượt thử. Hãy liên hệ giảng viên.";
                return "Khuôn mặt không khớp. Hãy nhìn thẳng và thử lại."
                        + (attempts > 0 ? " Bạn còn " + attempts + " lượt." : "");
            case "INVALID_FACE": return "Không đọc được khuôn mặt. Hãy đến nơi đủ sáng và thử lại.";
            case "CHECKIN_CANCELLED": return "Giảng viên đã hủy điểm danh hôm nay. Hãy liên hệ giảng viên để kiểm tra.";
            case "SERVICE_UNAVAILABLE": return "Máy chủ tạm thời không thể điểm danh. Hãy thử lại sau.";
            case "UNAUTHORIZED": return "Phiên đăng nhập hết hạn hoặc bạn không có quyền. Hãy đăng nhập lại.";
            case "NETWORK": return "Không kết nối được máy chủ. Hãy kiểm tra mạng và thử lại.";
            default: return "Không xác nhận được kết quả. Hãy kiểm tra lại điểm danh và thử lại.";
        }
    }
}
