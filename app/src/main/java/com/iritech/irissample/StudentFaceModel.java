package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.os.Handler;
import android.os.Looper;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import com.iritech.irissample.network.ApiError;
import java.io.IOException;
import java.util.Arrays;
import okhttp3.Call;
import okhttp3.Callback;
import okhttp3.MediaType;
import okhttp3.MultipartBody;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;
import org.json.JSONException;
import org.json.JSONObject;

/** One in-flight capture or submission across configuration changes. No saved state. */
public final class StudentFaceModel extends ViewModel {
    static final String TITLE = "Khuôn mặt điểm danh";
    static final int OPEN_FACE = Activity.RESULT_FIRST_USER + 7;
    static final int CAPTURE = 204;
    enum State {
        LOADING("Đang kiểm tra…"), MISSING("Chưa đăng ký"), PENDING("Chờ giảng viên duyệt"),
        REGISTERED("Đã đăng ký"), CAMERA("Đang chụp ảnh…"), SENDING("Đang gửi yêu cầu…"),
        ERROR("Chạm để kiểm tra lại");
        final String label;
        State(String label) { this.label = label; }
    }

    final MutableLiveData<State> state = new MutableLiveData<>();
    private Call active;
    private StudentSession owner;
    private State beforeCapture;
    String error;
    boolean needsUpdate;

    void attach(StudentSession session) {
        if (owner == null) owner = session;
    }

    void refresh(Context context) {
        StudentSession current = StudentSession.current(context);
        if (current == null || current != owner || active != null || state.getValue() == State.CAMERA) return;
        enqueue(context.getApplicationContext(), null);
    }

    /** Silent foreground poll for real-time in-app face review notifications. */
    void refreshSilent(Context context) {
        StudentSession current = StudentSession.current(context);
        State cur = state.getValue();
        if (current == null || current != owner || active != null
                || cur == State.CAMERA || cur == State.SENDING) return;
        Context app = context.getApplicationContext();
        Request request = new Request.Builder()
                .url(owner.server + "api/v1/student/me/face")
                .header("Cache-Control", "no-store")
                .header("Accept", "application/json")
                .build();
        Call call = owner.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false)
                .build().newCall(request);
        call.enqueue(new Callback() {
            @Override public void onFailure(Call c, IOException ignored) { /* Silent poll ignores network blips. */ }
            @Override public void onResponse(Call c, Response response) {
                try (Response res = response) {
                    if (res.code() != 200 || res.body() == null) return;
                    String body = res.body().string();
                    new Handler(Looper.getMainLooper()).post(() -> {
                        if (owner != StudentSession.current(app) || active != null) return;
                        try {
                            JSONObject json = new JSONObject(body);
                            if (json.opt("registered") instanceof Boolean && json.opt("pending") instanceof Boolean) {
                                needsUpdate = json.optBoolean("needs_update");
                                State next = json.getBoolean("pending") ? State.PENDING
                                        : json.getBoolean("registered") && !needsUpdate ? State.REGISTERED : State.MISSING;
                                if (state.getValue() != next) {
                                    state.setValue(next);
                                }
                            }
                        } catch (JSONException ignored) { }
                    });
                } catch (IOException ignored) { }
            }
        });
    }

    Intent capture(Context context) {
        State status = state.getValue();
        if (owner == null || owner != StudentSession.current(context) || active != null
                || (status != State.MISSING && status != State.PENDING)) return null;
        beforeCapture = status;
        state.setValue(State.CAMERA);
        return new Intent(context, FaceCaptureActivity.class)
                .putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_FACE_REQUEST)
                .putExtra(FaceCaptureActivity.EXTRA_QR_IDENTITY, owner.qrIdentity)
                .putExtra(FaceCaptureActivity.EXTRA_REQUIRE_LIVENESS, true);
    }

    void captured(Context context, int result, Intent data) {
        byte[] jpeg = data == null ? null : data.getByteArrayExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
        float[] vector = data == null ? null : data.getFloatArrayExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING);
        try {
            if (state.getValue() != State.CAMERA || owner != StudentSession.current(context)) return;
            if (result != Activity.RESULT_OK || data == null) {
                state.setValue(beforeCapture);
            } else if (data.getBooleanExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, true)
                    || !data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, false)
                    || !QrApi.validPhoto(jpeg)) {
                error = message("INVALID_FACE");
                state.setValue(beforeCapture);
            } else {
                enqueue(context.getApplicationContext(), jpeg);
            }
        } finally {
            wipe(jpeg, vector);
            if (data != null) {
                data.removeExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
                data.removeExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING);
            }
        }
    }

    private static void wipe(byte[] photo, float[] vector) {
        if (photo != null) Arrays.fill(photo, (byte) 0);
        if (vector != null) Arrays.fill(vector, 0f);
    }

    private void enqueue(Context app, byte[] photo) {
        boolean post = photo != null;
        Request.Builder request = new Request.Builder()
                .url(owner.server + "api/v1/student/me/" + (post ? "face-request" : "face"))
                .header("Cache-Control", "no-store").header("Accept", "application/json");
        if (post) request.post(QrApi.photoBody(null, photo));
        active = owner.client.newBuilder().retryOnConnectionFailure(false).followRedirects(false)
                .build().newCall(request.build());
        state.setValue(post ? State.SENDING : State.LOADING);
        active.enqueue(new Callback() {
            @Override public void onFailure(Call call, IOException ignored) { finish(call, 0, ""); }
            @Override public void onResponse(Call call, Response response) {
                try (Response result = response) {
                    finish(call, result.code(), result.body() == null ? "" : result.body().string());
                } catch (IOException ignored) { onFailure(call, ignored); }
            }
            private void finish(Call call, int status, String body) {
                new Handler(Looper.getMainLooper()).post(() -> {
                    if (active != call || call.isCanceled()) return;
                    active = null;
                    if (owner != StudentSession.current(app)) {
                        state.setValue(State.ERROR);
                        return;
                    }
                    if (status == 401) StudentSession.clear();
                    apply(post, status, body);
                });
            }
        });
    }

    void apply(boolean post, int status, String body) {
        if (status == (post ? 202 : 200)) {
            try {
                JSONObject json = new JSONObject(body);
                if (post && Boolean.TRUE.equals(json.opt("pending"))) {
                    state.setValue(State.PENDING);
                    return;
                }
                if (!post && json.opt("registered") instanceof Boolean && json.opt("pending") instanceof Boolean) {
                    needsUpdate = json.optBoolean("needs_update");
                    state.setValue(json.getBoolean("pending") ? State.PENDING
                            : json.getBoolean("registered") && !needsUpdate ? State.REGISTERED : State.MISSING);
                    return;
                }
            } catch (JSONException ignored) { /* Never display the raw response. */ }
        }
        String code = status == 429 ? "LIMIT" : status == 413 ? "PHOTO_TOO_LARGE"
                : status == 0 ? "NETWORK" : status == 403 ? "FORBIDDEN" : ApiError.faceReason(ApiError.parse(body));
        error = message(code);
        state.setValue("FACE_ALREADY_REGISTERED".equals(code) ? State.REGISTERED : State.ERROR);
    }

    static String message(String code) {
        String hint = ApiError.faceHint(code);
        if (hint != null) return hint;
        switch (code) {
            case "FACE_ALREADY_REGISTERED": return "Bạn đã đăng ký khuôn mặt. Hãy liên hệ giảng viên nếu cần thay đổi.";
            case "LIMIT": return "Bạn đã đạt giới hạn gửi ảnh. Hãy thử lại sau.";
            case "FORBIDDEN": return "Tài khoản này không có quyền đăng ký khuôn mặt.";
            case "NETWORK": return "Không kết nối được máy chủ. Hãy kiểm tra mạng rồi chạm để tải lại trạng thái.";
            case "PHOTO_TOO_LARGE": return "Ảnh quá lớn. Hãy chụp lại.";
            case "INVALID_PHOTO":
            case "INVALID_FACE": return "Không xác minh được khuôn mặt. Hãy nhìn thẳng và chụp lại ở nơi đủ sáng.";
            default: return "Chưa xác nhận được yêu cầu. Hãy chạm để tải lại trạng thái khuôn mặt.";
        }
    }

    @Override protected void onCleared() {
        if (active != null) active.cancel();
        active = null;
        owner = null;
    }
}
