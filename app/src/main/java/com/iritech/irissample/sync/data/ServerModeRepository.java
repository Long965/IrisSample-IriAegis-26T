package com.iritech.irissample.sync.data;

import android.content.Context;
import android.util.Log;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iritech.irissample.CheckinCredential;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.api.SyncApiService;
import com.iritech.irissample.sync.model.CheckinFaceResponse;
import com.iritech.irissample.sync.util.MultipartHelper;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import okhttp3.MultipartBody;
import okhttp3.RequestBody;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

/**
 * Lớp Helper xử lý các cuộc gọi API ở chế độ Server Mode (Đăng ký online, Điểm danh online qua mặt).
 * Cung cấp callback cho UI Activity (Thành viên B) gọi dễ dàng.
 */
public class ServerModeRepository {

    public interface ApiCallback<T> {
        void onSuccess(T result);
        void onError(String errorMessage, String errorCode);
    }

    private final SyncApiService apiService;

    private static final String TAG = "ServerFaceApi";
    private static final Executor HASH_WORKER = Executors.newSingleThreadExecutor();

    /** Phan {"error":{...}} cua server; moi truong rong neu khong doc duoc. */
    private static final class ServerError {
        String code = "";
        String message = "";
        String studentId = "";

        /** Doc errorBody (chi doc duoc mot lan) va ghi log ma loi de debug. */
        static ServerError read(String path, Response<?> response) {
            ServerError result = new ServerError();
            com.iritech.irissample.network.ApiError.Parsed error =
                    com.iritech.irissample.network.ApiError.parse(response);
            if (error.code.matches("[A-Z0-9_]{1,64}")) result.code = com.iritech.irissample.network.ApiError.faceReason(error);
            result.message = error.message;
            if (error.details != null) result.studentId = text(error.details, "student_id");
            Log.w(TAG, "POST " + path + " http=" + response.code() + " error.code=" + result.code);
            return result;
        }

        private static String text(JsonObject object, String key) {
            JsonElement value = object.get(key);
            return value != null && value.isJsonPrimitive() ? value.getAsString().trim() : "";
        }

        /** "HTTP_422:VALIDATION_ERROR", hoac "HTTP_422" khi khong co ma. */
        String callbackCode(int status) {
            return "HTTP_" + status + (code.isEmpty() ? "" : ":" + code);
        }

        /** Thong bao can du lieu tu server; cac ma khac giu thong bao mac dinh. */
        String callbackMessage(String fallback) {
            if ("VALIDATION_ERROR".equals(code) && !message.isEmpty()) return message;
            if ("FACE_ALREADY_REGISTERED".equals(code) && !studentId.isEmpty()) {
                return "Khuôn mặt này đã được đăng ký cho sinh viên khác (mã " + studentId + ").";
            }
            return fallback;
        }
    }

    public ServerModeRepository(Context context) {
        this.apiService = SyncApiFactory.createService(new AndroidSyncPrefs(context));
    }

    /**
     * Gửi ảnh điểm danh khuôn mặt trực tuyến (POST /api/v1/attendance/face)
     */
    public void identifyFace(String subjectId, File photo, ApiCallback<JsonObject> callback) {
        MultipartBody.Part image = MultipartHelper.prepareImagePart("image", photo);
        if (image == null || apiService == null) {
            callback.onError(null, image == null ? "INVALID_FILE" : "SERVICE_UNAVAILABLE");
            return;
        }
        apiService.identifyFace(MultipartHelper.createTextBody(subjectId), image)
                .enqueue(new Callback<JsonObject>() {
                    @Override public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                        if (response.code() == 200 || response.code() == 201) {
                            JsonObject body = response.body();
                            String status = response.code() == 201 ? "created" : "already_exists";
                            callback.onSuccess(body != null && status.equals(ServerError.text(body, "status")) ? body : null);
                        } else {
                            ServerError error = ServerError.read("/api/v1/attendance/face/identify", response);
                            callback.onError(null, error.callbackCode(response.code()));
                        }
                    }
                    @Override public void onFailure(Call<JsonObject> call, Throwable failure) {
                        callback.onError(null, "NETWORK_ERROR");
                    }
                });
    }

    public void checkinFaceOnline(String studentId, String subjectId, String checkinTime, String checkinDate, String uuid, File photoFile, final ApiCallback<CheckinFaceResponse> callback) {
        if (apiService == null) {
            if (callback != null) callback.onError("Dịch vụ API chưa được khởi tạo hoặc chưa cấu hình địa chỉ máy chủ", "SERVICE_UNAVAILABLE");
            return;
        }

        MultipartBody.Part imagePart = MultipartHelper.prepareImagePart("image", photoFile);
        if (imagePart == null) {
            if (callback != null) callback.onError("Tệp ảnh không tồn tại hoặc không hợp lệ", "INVALID_FILE");
            return;
        }

        RequestBody studentIdPart = MultipartHelper.createTextBody(studentId);
        RequestBody subjectIdPart = MultipartHelper.createTextBody(subjectId);
        RequestBody timePart = MultipartHelper.createTextBody(checkinTime);
        RequestBody datePart = MultipartHelper.createTextBody(checkinDate);
        RequestBody uuidPart = MultipartHelper.createTextBody(uuid);

        apiService.checkinFaceOnline(studentIdPart, subjectIdPart, timePart, datePart, uuidPart, imagePart)
                .enqueue(new Callback<CheckinFaceResponse>() {
                    @Override
                    public void onResponse(Call<CheckinFaceResponse> call, Response<CheckinFaceResponse> response) {
                        if (response.isSuccessful() && response.body() != null) {
                            if (callback != null) callback.onSuccess(response.body());
                        } else {
                            if (callback != null) {
                                ServerError error = ServerError.read("/api/v1/attendance/face", response);
                                String msg = response.code() == 422 ? "Khuôn mặt không khớp hoặc chưa ghi danh môn học" :
                                             response.code() == 503 ? "Hệ thống nhận diện trên máy chủ tạm thời không khả dụng" :
                                             "Lỗi máy chủ (" + response.code() + ")";
                                callback.onError(error.callbackMessage(msg), error.callbackCode(response.code()));
                            }
                        }
                    }

                    @Override
                    public void onFailure(Call<CheckinFaceResponse> call, Throwable t) {
                        Log.w(TAG, "POST /api/v1/attendance/face failed: " + t.getClass().getSimpleName());
                        if (callback != null) callback.onError(t.getMessage() != null ? t.getMessage() : "Lỗi kết nối mạng", "NETWORK_ERROR");
                    }
                });
    }

    /**
     * Đăng ký sinh viên mới trực tuyến bằng ảnh (POST /api/v1/students)
     */
    public void registerStudentOnline(String studentId, String fullName, String email, String phone, String subjectId,
                                      String checkinPassword, File photoFile, final ApiCallback<JsonObject> callback) {
        registerStudentOnline(studentId, fullName, email, phone, subjectId, checkinPassword, null, photoFile, callback);
    }

    public void registerStudentOnline(String studentId, String fullName, String email, String phone, String subjectId,
                                      String checkinPassword, String dob, File photoFile, final ApiCallback<JsonObject> callback) {
        if (apiService == null) {
            if (callback != null) callback.onError("Dịch vụ API chưa được khởi tạo", "SERVICE_UNAVAILABLE");
            return;
        }

        MultipartBody.Part photoPart = MultipartHelper.prepareImagePart("photo", photoFile);
        if (photoPart == null) {
            if (callback != null) callback.onError("Tệp ảnh đăng ký bắt buộc và phải hợp lệ", "INVALID_PHOTO");
            return;
        }

        // PBKDF2 mat vai tram ms den vai giay: khong duoc bam tren main thread.
        HASH_WORKER.execute(() -> {
            try {
                sendRegistration(studentId, fullName, email, phone, subjectId,
                        CheckinCredential.hash(checkinPassword), dob, photoPart, callback);
            } catch (RuntimeException e) {
                Log.w(TAG, "Could not start student registration: " + e.getClass().getSimpleName());
                if (callback != null) callback.onError("Không thể gửi yêu cầu đăng ký", "SERVICE_UNAVAILABLE");
            }
        });
    }

    private void sendRegistration(String studentId, String fullName, String email, String phone, String subjectId,
                                  String passwordHash, String dob, MultipartBody.Part photoPart,
                                  final ApiCallback<JsonObject> callback) {
        RequestBody idPart = MultipartHelper.createTextBody(studentId);
        RequestBody namePart = MultipartHelper.createTextBody(fullName);
        RequestBody emailPart = MultipartHelper.createTextBody(email);
        RequestBody phonePart = MultipartHelper.createTextBody(phone);
        RequestBody subjectPart = subjectId == null || subjectId.trim().isEmpty()
                ? null : MultipartHelper.createTextBody(subjectId);
        RequestBody passwordPart = MultipartHelper.createTextBody(passwordHash);

        apiService.registerStudentOnline(idPart, namePart, emailPart, phonePart, subjectPart, passwordPart,
                dob == null || dob.trim().isEmpty() ? null : MultipartHelper.createTextBody(dob.trim()), photoPart)
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                        if ((response.code() == 201 || response.code() == 200) && response.body() != null) {
                            if (callback != null) callback.onSuccess(response.body());
                        } else {
                            ServerError error = ServerError.read("/api/v1/students", response);
                            if (callback != null) {
                                String msg = response.code() == 409 ? "Mã sinh viên đã tồn tại trên máy chủ" :
                                             response.code() == 422 ? "Dữ liệu đăng ký không hợp lệ." :
                                             "Đăng ký thất bại (" + response.code() + ")";
                                callback.onError(error.callbackMessage(msg), error.callbackCode(response.code()));
                            }
                        }
                    }

                    @Override
                    public void onFailure(Call<JsonObject> call, Throwable t) {
                        Log.w(TAG, "POST /api/v1/students failed: " + t.getClass().getSimpleName());
                        if (callback != null) callback.onError("Lỗi kết nối mạng khi đăng ký", "NETWORK_ERROR");
                    }
                });
    }
}
