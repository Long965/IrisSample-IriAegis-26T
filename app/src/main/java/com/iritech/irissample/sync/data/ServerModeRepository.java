package com.iritech.irissample.sync.data;

import android.content.Context;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.iritech.irissample.sync.api.SyncApiFactory;
import com.iritech.irissample.sync.api.SyncApiService;
import com.iritech.irissample.sync.model.CheckinFaceResponse;
import com.iritech.irissample.sync.util.MultipartHelper;
import java.io.File;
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

    /**
     * Doc ma loi that cua server ({"error":{"code":"..."}}) de UI hien dung ly do.
     * Tra ve ":" + code, hoac chuoi rong neu khong doc duoc (app cu van chay nhu truoc).
     */
    static String serverCodeSuffix(Response<?> response) {
        try {
            okhttp3.ResponseBody body = response == null ? null : response.errorBody();
            if (body == null) return "";
            JsonElement root = new JsonParser().parse(body.string());
            if (!root.isJsonObject() || !root.getAsJsonObject().has("error")) return "";
            JsonElement error = root.getAsJsonObject().get("error");
            if (!error.isJsonObject() || !error.getAsJsonObject().has("code")) return "";
            String code = error.getAsJsonObject().get("code").getAsString();
            return code.matches("[A-Z0-9_]{1,64}") ? ":" + code : "";
        } catch (Exception e) {
            return "";
        }
    }

    public ServerModeRepository(Context context) {
        this.apiService = SyncApiFactory.createService(new AndroidSyncPrefs(context));
    }

    /**
     * Gửi ảnh điểm danh khuôn mặt trực tuyến (POST /api/v1/attendance/face)
     */
    public void checkinFaceOnline(String studentId, String subjectId, String checkinTime, String checkinDate, String uuid, File photoFile, final ApiCallback<CheckinFaceResponse> callback) {
        if (apiService == null) {
            if (callback != null) callback.onError("Dịch vụ API chưa được khởi tạo hoặc chưa cấu hình Server URL", "SERVICE_UNAVAILABLE");
            return;
        }

        MultipartBody.Part imagePart = MultipartHelper.prepareImagePart("image", photoFile);
        if (imagePart == null) {
            if (callback != null) callback.onError("File ảnh không tồn tại hoặc không hợp lệ", "INVALID_FILE");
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
                                String code = "HTTP_" + response.code() + serverCodeSuffix(response);
                                String msg = response.code() == 422 ? "Khuôn mặt không khớp hoặc chưa ghi danh môn học" :
                                             response.code() == 503 ? "Hệ thống nhận diện Server tạm thời không khả dụng" :
                                             "Lỗi máy chủ (" + response.code() + ")";
                                callback.onError(msg, code);
                            }
                        }
                    }

                    @Override
                    public void onFailure(Call<CheckinFaceResponse> call, Throwable t) {
                        if (callback != null) callback.onError(t.getMessage() != null ? t.getMessage() : "Lỗi kết nối mạng", "NETWORK_ERROR");
                    }
                });
    }

    /**
     * Đăng ký sinh viên mới trực tuyến bằng ảnh (POST /api/v1/students)
     */
    public void registerStudentOnline(String studentId, String fullName, String email, String phone, String subjectId,
                                      String checkinPassword, File photoFile, final ApiCallback<JsonObject> callback) {
        if (apiService == null) {
            if (callback != null) callback.onError("Dịch vụ API chưa được khởi tạo", "SERVICE_UNAVAILABLE");
            return;
        }

        MultipartBody.Part photoPart = MultipartHelper.prepareImagePart("photo", photoFile);
        if (photoPart == null) {
            if (callback != null) callback.onError("File ảnh đăng ký bắt buộc và phải hợp lệ", "INVALID_PHOTO");
            return;
        }

        RequestBody idPart = MultipartHelper.createTextBody(studentId);
        RequestBody namePart = MultipartHelper.createTextBody(fullName);
        RequestBody emailPart = MultipartHelper.createTextBody(email);
        RequestBody phonePart = MultipartHelper.createTextBody(phone);
        RequestBody subjectPart = MultipartHelper.createTextBody(subjectId);
        RequestBody passwordPart = MultipartHelper.createTextBody(checkinPassword);

        apiService.registerStudentOnline(idPart, namePart, emailPart, phonePart, subjectPart, passwordPart, photoPart)
                .enqueue(new Callback<JsonObject>() {
                    @Override
                    public void onResponse(Call<JsonObject> call, Response<JsonObject> response) {
                        if ((response.code() == 201 || response.code() == 200) && response.body() != null) {
                            if (callback != null) callback.onSuccess(response.body());
                        } else {
                            if (callback != null) {
                                String msg = response.code() == 409 ? "Mã sinh viên đã tồn tại trên Server" :
                                             response.code() == 422 ? "Ảnh không chứa khuôn mặt hợp lệ" :
                                             "Đăng ký thất bại (" + response.code() + ")";
                                callback.onError(msg, "HTTP_" + response.code() + serverCodeSuffix(response));
                            }
                        }
                    }

                    @Override
                    public void onFailure(Call<JsonObject> call, Throwable t) {
                        if (callback != null) callback.onError("Lỗi kết nối mạng khi đăng ký", "NETWORK_ERROR");
                    }
                });
    }
}
