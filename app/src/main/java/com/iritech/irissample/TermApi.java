package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.iritech.irissample.auth.TokenAuthenticator;
import com.iritech.irissample.network.ApiError;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.util.concurrent.TimeUnit;

import okhttp3.Call;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

final class TermApi {
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final OkHttpClient CLIENT = new OkHttpClient.Builder()
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .readTimeout(90, TimeUnit.SECONDS).build();

    private TermApi() {}

    static Intent intent(Context context, String subject, boolean accounts) {
        return new Intent(context, accounts ? ClassAccountsActivity.class : FaceReviewActivity.class)
                .putExtra("subject_id", subject).putExtra("USER_EMAIL", AccessPolicy.email())
                .putExtra("identity", ExistingStudentEnrollmentRepository.identity(context));
    }

    static boolean allowed(Context context, String subject, boolean accounts) {
        return subject != null && !subject.trim().isEmpty() && !".".equals(subject) && !"..".equals(subject)
                && QrAttendanceActivity.available(context, subject)
                && (!accounts || AccessPolicy.can(DatabaseHelper.getInstance(context),
                        AccessPolicy.Action.ADMIN_MANAGE, null));
    }

    static boolean current(Activity activity, boolean accounts) {
        Intent intent = activity.getIntent();
        String id = intent.getStringExtra("subject_id");
        Bundle actor = intent.getBundleExtra("identity");
        return !activity.isFinishing() && !activity.isDestroyed() && actor != null
                && AccessPolicy.matchesIntentEmail(intent)
                && new ExistingStudentEnrollmentRepository(activity, id, actor).sameIdentity()
                && allowed(activity, id, accounts);
    }

    interface Callback { void done(JSONObject data, String error); }
    interface Photo { void done(Bitmap image, String error); }

    static Call request(Context context, String subject, String suffix, JSONObject post, Callback callback) {
        return send(context.getApplicationContext(), subject, "subjects/" + Uri.encode(subject) + "/" + suffix,
                post, callback, null);
    }

    static Call photo(Context context, String path, Photo callback) {
        String[] parts = path == null ? new String[0] : path.split("/");
        String requestId = parts.length == 5 ? Uri.decode(parts[3]) : "";
        if (parts.length != 5 || !"subjects".equals(parts[0]) || !"face-requests".equals(parts[2])
                || !"photo".equals(parts[4]) || requestId.trim().isEmpty()
                || ".".equals(requestId) || "..".equals(requestId)) {
            MAIN.post(() -> callback.done(null, "INVALID_RESPONSE"));
            return null;
        }
        return send(context.getApplicationContext(), Uri.decode(parts[1]), path, null, null, callback);
    }

    private static Call send(Context app, String subject, String path, JSONObject post, Callback json, Photo photo) {
        boolean accounts = path.endsWith("/student-accounts");
        ExistingStudentEnrollmentRepository actor = new ExistingStudentEnrollmentRepository(
                app, subject, ExistingStudentEnrollmentRepository.identity(app));
        final Call call;
        try {
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(app);
            String base = SyncApiFactory.normalizeAndValidateBaseUrl(prefs.getServerUrl());
            Request.Builder request = new Request.Builder().url(base + "api/v1/" + path)
                    .header("Cache-Control", "no-store").header("Accept", photo == null ? "application/json" : "image/jpeg")
                    .header("Authorization", "Bearer " + prefs.getAuthToken());
            if (post != null) request.post(RequestBody.create(MediaType.parse("application/json; charset=utf-8"), post.toString()));
            call = CLIENT.newBuilder().authenticator(new TokenAuthenticator(app, base))
                    .addNetworkInterceptor(chain -> {
                        if (!actor.sameIdentity() || !allowed(app, subject, accounts)) throw new IOException();
                        return chain.proceed(chain.request());
                    }).build().newCall(request.build());
        } catch (IllegalArgumentException invalid) {
            MAIN.post(() -> {
                if (photo != null) photo.done(null, "CONFIG");
                else json.done(null, "CONFIG");
            });
            return null;
        }
        call.enqueue(new okhttp3.Callback() {
            private void deliver(JSONObject data, Bitmap image, String error) {
                MAIN.post(() -> {
                    if (call.isCanceled()) {
                        if (image != null) image.recycle();
                        return;
                    }
                    boolean valid = actor.sameIdentity() && allowed(app, subject, accounts);
                    if (!valid && image != null) image.recycle();
                    String code = valid ? error : "FORBIDDEN";
                    if (photo != null) photo.done(valid ? image : null, code);
                    else json.done(valid ? data : null, code);
                });
            }

            @Override public void onFailure(Call ignored, IOException failure) {
                deliver(null, null, "NETWORK");
            }

            @Override public void onResponse(Call ignored, Response response) {
                try (Response r = response) {
                    if (!r.isSuccessful()) {
                        String code = ApiError.faceReason(ApiError.parse(r.body() == null ? "" : r.body().string()));
                        if (r.code() == 401) code = "UNAUTHORIZED";
                        else if (r.code() == 403) code = "FORBIDDEN";
                        else if (r.code() == 429) code = "RATE_LIMIT";
                        else if (r.code() >= 500 && ApiError.faceHint(code) == null) code = "SERVICE_UNAVAILABLE";
                        deliver(null, null, code.isEmpty() ? "INVALID_RESPONSE" : code);
                    } else if (r.body() == null) {
                        deliver(null, null, "INVALID_RESPONSE");
                    } else if (photo != null) {
                        byte[] bytes = r.body().bytes();
                        BitmapFactory.Options options = new BitmapFactory.Options();
                        options.inJustDecodeBounds = true;
                        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                        while (Math.max(options.outWidth, options.outHeight) / Math.max(1, options.inSampleSize) > 640)
                            options.inSampleSize = Math.max(1, options.inSampleSize) * 2;
                        options.inJustDecodeBounds = false;
                        Bitmap image = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
                        deliver(null, image, image == null ? "INVALID_PHOTO" : null);
                    } else {
                        deliver(new JSONObject(r.body().string()), null, null);
                    }
                } catch (IOException failure) {
                    onFailure(call, failure);
                } catch (JSONException | RuntimeException invalid) {
                    deliver(null, null, "INVALID_RESPONSE");
                }
            }
        });
        return call;
    }

    static String message(String code) {
        String hint = ApiError.faceHint(code);
        if (hint != null) return hint;
        switch (code == null ? "" : code) {
            case "CONFIG": return "Hãy kiểm tra địa chỉ máy chủ trong phần cấu hình.";
            case "NETWORK": return "Mất kết nối với máy chủ. Hãy kiểm tra mạng rồi tải lại danh sách.";
            case "FORBIDDEN": return "Bạn không có quyền thực hiện thao tác này trong lớp.";
            case "UNAUTHORIZED": return "Phiên làm việc đã hết hạn. Hãy đăng nhập lại.";
            case "NOT_FOUND":
            case "SUBJECT_NOT_FOUND": return "Không tìm thấy môn học. Hãy đồng bộ lại danh sách môn.";
            case "REQUEST_NOT_FOUND": return "Yêu cầu đã hết hạn hoặc đã được xử lý.";
            case "INVALID_PHOTO": return "Không đọc được ảnh. Hãy tải lại ảnh trước khi duyệt.";
            case "RATE_LIMIT": return "Bạn thao tác quá nhanh. Hãy thử lại sau ít phút.";
            case "SERVICE_UNAVAILABLE": return "Máy chủ đang bận. Hãy kiểm tra lại danh sách sau ít phút.";
            case "INVALID_RESPONSE": return "Không đọc được kết quả từ máy chủ. Hãy tải lại danh sách.";
            default: return "Không thực hiện được yêu cầu. Hãy kiểm tra lại danh sách lớp.";
        }
    }
}
