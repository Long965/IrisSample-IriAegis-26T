package com.iritech.irissample;

import android.app.Application;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.AndroidViewModel;
import androidx.lifecycle.LiveData;
import androidx.lifecycle.MutableLiveData;
import com.google.android.material.snackbar.Snackbar;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.ServerModeRepository;
import com.iritech.irissample.sync.model.CheckinFaceResponse;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;
import java.util.UUID;

/** Owns the upload and its staged file across Activity recreation. */
public final class ServerFaceRequest extends AndroidViewModel {
    static final String OFFLINE = "Chưa có kết nối mạng, không thể xác thực online";
    static final String MISMATCH = "Khuôn mặt không khớp";
    static final String SERVER_BUSY = "Hệ thống nhận diện trên máy chủ đang bận, thử lại sau";
    static final String INVALID_RESPONSE = "Phản hồi từ máy chủ không hợp lệ. Hãy thử lại.";
    static final String CHECKIN_SUCCESS = "Điểm danh thành công";
    static final String REGISTRATION_SUCCESS = "Thêm sinh viên thành công";
    private static final String INVALID_PHOTO = "Ảnh khuôn mặt không hợp lệ. Hãy chọn hoặc chụp lại.";
    private static final String AUTH_REQUIRED = "Phiên đăng nhập máy chủ đã thay đổi. Hãy đăng nhập lại.";

    enum Phase { IDLE, UPLOADING, SUCCESS, ERROR }

    static final class State {
        private Runnable afterRegistration;
        final Phase phase;
        final String message;
        final String studentId;
        final String checkinTime;
        final String checkinDate;

        State(Phase phase, String message) {
            this(phase, message, null, null, null);
        }

        State(Phase phase, String message, String studentId, String checkinTime, String checkinDate) {
            this.phase = phase;
            this.message = message;
            this.studentId = studentId;
            this.checkinTime = checkinTime;
            this.checkinDate = checkinDate;
        }
    }

    private interface Upload<T> {
        void send(ServerModeRepository repository, ServerModeRepository.ApiCallback<T> callback);
    }

    private interface ResponseError<T> {
        String get(T response);
    }

    private final MutableLiveData<State> state = new MutableLiveData<>(new State(Phase.IDLE, null));
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AndroidSyncPrefs prefs;
    private final ServerModeRepository repositoryOverride;
    private File activePhoto;
    private boolean cleared;

    public ServerFaceRequest(Application application) {
        this(application, null);
    }

    ServerFaceRequest(Application application, ServerModeRepository repository) {
        super(application);
        prefs = new AndroidSyncPrefs(application);
        repositoryOverride = repository;
    }

    LiveData<State> state() { return state; }
    boolean isUploading() { return activePhoto != null; }
    boolean ownsPhoto(String path) { return activePhoto != null && activePhoto.getPath().equals(path); }

    void clearFeedback() {
        if (!isUploading()) state.setValue(new State(Phase.IDLE, null));
    }

    void identify(String subjectId, File photo) {
        this.<JsonObject>submit(photo, true, (repository, callback) -> repository.identifyFace(subjectId, photo, callback),
                response -> null, null, response -> identified(response, subjectId));
    }

    static State identified(JsonObject data, String subjectId) {
        try {
            if (data == null || data.has("error") && !data.get("error").isJsonNull()
                    || !subjectId.equals(data.get("subject_id").getAsString())) return null;
            String status = data.get("status").getAsString();
            boolean duplicate = "already_exists".equals(status);
            if (!duplicate && !"created".equals(status)
                    || !data.get("created").getAsJsonPrimitive().isBoolean()
                    || !data.get("already_checked_in").getAsJsonPrimitive().isBoolean()
                    || data.get("created").getAsBoolean() == duplicate
                    || data.get("already_checked_in").getAsBoolean() != duplicate) return null;
            String id = data.get("student_id").getAsString().trim();
            String date = isoDate(data.get("checkin_date").getAsString());
            String time = data.get("checkin_time").getAsString();
            if (id.isEmpty() || !date.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                    || !time.matches("[0-9]{2}:[0-9]{2}(:[0-9]{2})?")) return null;
            return new State(Phase.SUCCESS, duplicate ? ALREADY : CHECKIN_SUCCESS, id, time,
                    date.substring(8) + "/" + date.substring(5,7) + "/" + date.substring(0,4));
        } catch (RuntimeException malformed) {
            return null;
        }
    }

    private static String isoDate(String date) {
        if (date != null && date.matches("[0-9]{2}/[0-9]{2}/[0-9]{4}"))
            return date.substring(6) + "-" + date.substring(3,5) + "-" + date.substring(0,2);
        return date;
    }

    static final String ALREADY = "Đã điểm danh trước đó";

    void checkIn(String studentId, String subjectId, File photo) {
        Date now = new Date();
        TimeZone vietnam = TimeZone.getTimeZone("Asia/Ho_Chi_Minh");
        SimpleDateFormat dateFormat = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.ROOT);
        dateFormat.setTimeZone(vietnam);
        timeFormat.setTimeZone(vietnam);
        String slot = AttendanceRecorder.currentSlot(DatabaseHelper.getInstance(getApplication()).getReadableDatabase(),
                subjectId, dateFormat.format(now).replace("-", ""), now);
        String date = slot.substring(0,4) + "-" + slot.substring(4,6) + "-" + slot.substring(6,8);
        String time = timeFormat.format(now);
        // Preserve legacy UUIDs for the first class and separate additional shifts.
        String key = "attendance:" + studentId.length() + ":" + studentId + subjectId + ":" + date + slot.substring(8);
        String uuid = UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)).toString();
        this.<CheckinFaceResponse>submit(photo, true,
                (repository, callback) -> repository.checkinFaceOnline(
                        studentId, subjectId, time, date, uuid, photo, callback),
                response -> checkinError(response, studentId),
                null, response -> {
                    if (response == null || !response.consistentWith(studentId, subjectId)) return null;
                    String originalDate = isoDate(response.getCheckinDate());
                    String originalTime = response.getCheckinTime();
                    if (!response.isDuplicate() && originalDate == null && originalTime == null) {
                        // Legacy matched-only replies have no server receipt.
                        return new State(Phase.SUCCESS, CHECKIN_SUCCESS, studentId, time, AttendanceRecorder.displayDay(slot));
                    }
                    if (originalDate == null || originalTime == null
                            || !originalDate.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")
                            || !originalTime.matches("[0-9]{2}:[0-9]{2}(:[0-9]{2})?")) return null;
                    return new State(Phase.SUCCESS, response.isDuplicate() ? ALREADY : CHECKIN_SUCCESS,
                            studentId, originalTime, originalDate.substring(8) + "/"
                            + originalDate.substring(5, 7) + "/" + originalDate.substring(0, 4));
                });
    }

    void register(String id, String name, String email, String phone, String subjectId, String password, File photo) {
        register(id, name, email, phone, subjectId, password, null, photo);
    }

    void register(String id, String name, String email, String phone, String subjectId, String password,
                  String dob, File photo) {
        this.<JsonObject>submit(photo, false,
                (repository, callback) -> repository.registerStudentOnline(
                        id, name, email, phone, subjectId, password, dob, photo, callback),
                response -> {
                    if (response == null) return INVALID_RESPONSE;
                    JsonElement student = response.get("student_id");
                    if (student == null && response.has("student") && response.get("student").isJsonObject()) {
                        student = response.getAsJsonObject("student").get("student_id");
                    }
                    JsonElement error = response.get("error");
                    return student != null && student.isJsonPrimitive()
                            && student.getAsJsonPrimitive().isString() && id.equals(student.getAsString())
                            && (error == null || error.isJsonNull())
                            ? null : INVALID_RESPONSE;
                }, null, response -> {
                    String feedback = StudentInvitation.message(response);
                    if (!REGISTRATION_SUCCESS.equals(feedback)) return new State(Phase.SUCCESS, feedback);
                    if (email == null || email.trim().isEmpty()) return new State(Phase.SUCCESS, StudentInvitation.NO_EMAIL);
                    if (!StudentDobPassword.isValidDob(dob)) return new State(Phase.SUCCESS, StudentInvitation.NO_DOB);
                    if (!AccessPolicy.can(DatabaseHelper.getInstance(getApplication()), AccessPolicy.Action.ADMIN_MANAGE, null))
                        return new State(Phase.SUCCESS, StudentInvitation.UNCONFIRMED);
                    // Legacy servers need a separate call. Keep it with the request across rotation.
                    State result = new State(Phase.SUCCESS, StudentInvitation.PENDING);
                    result.afterRegistration = () -> StudentDobPassword.provisionAndEmail(
                            getApplication(), id, name, email, dob);
                    return result;
                });
    }

    private static String checkinError(CheckinFaceResponse response, String studentId) {
        if (response == null || !response.hasMatchResult()) return INVALID_RESPONSE;
        if (!response.isMatched()) return UserErrorMessages.from(null, MISMATCH);
        if (response.hasError()
                || (response.getStudentId() != null && !studentId.equals(response.getStudentId()))) {
            return INVALID_RESPONSE;
        }
        return null;
    }

    private <T> void submit(File photo, boolean checkin, Upload<T> upload, ResponseError<T> responseError,
                            State success) {
        submit(photo, checkin, upload, responseError, success, null);
    }

    private interface SuccessMapper<T> { State get(T data); }

    private <T> void submit(File photo, boolean checkin, Upload<T> upload, ResponseError<T> responseError,
                            State success, SuccessMapper<T> mapper) {
        if (isUploading() || cleared) {
            if (checkin && photo != null && !ownsPhoto(photo.getPath())) FacePhotoFiles.deleteTemp(photo.getPath());
            return;
        }
        if (!hasNetwork(getApplication())) {
            reject(photo, checkin, checkin ? OFFLINE : "Chưa có kết nối mạng, không thể đăng ký online");
            return;
        }
        if (!isValidPhoto(photo)) {
            reject(photo, checkin, INVALID_PHOTO);
            return;
        }
        String token = prefs.getAuthToken();
        if (!prefs.isServerMode() || prefs.isScopeInvalid() || token == null || token.trim().isEmpty()) {
            reject(photo, checkin, AUTH_REQUIRED);
            return;
        }

        long session = prefs.getSessionGeneration();
        String serverUrl = prefs.getServerUrl();
        activePhoto = photo;
        state.setValue(new State(Phase.UPLOADING, null));
        try {
            ServerModeRepository repository = repositoryOverride != null
                    ? repositoryOverride : new ServerModeRepository(getApplication());
            upload.send(repository, new ServerModeRepository.ApiCallback<T>() {
                @Override public void onSuccess(T response) {
                    main.post(() -> {
                        State result = mapper == null ? success : mapper.get(response);
                        complete(photo, checkin, session, serverUrl,
                                result == null ? INVALID_RESPONSE : responseError.get(response), result);
                    });
                }

                @Override public void onError(String message, String code) {
                    main.post(() -> complete(photo, checkin, session, serverUrl, apiError(message, code, checkin), success));
                }
            });
        } catch (RuntimeException e) {
            Log.w("ServerFaceRequest", "Could not start online face request");
            complete(photo, checkin, session, serverUrl, apiError(null, "SERVICE_UNAVAILABLE", checkin), success);
        }
    }

    private void reject(File photo, boolean checkin, String message) {
        if (checkin && photo != null) FacePhotoFiles.deleteTemp(photo.getPath());
        state.setValue(new State(Phase.ERROR, message));
    }

    private void complete(File photo, boolean checkin, long session, String serverUrl, String error, State success) {
        if (activePhoto != photo) return;
        if (!prefs.isServerMode() || prefs.isScopeInvalid() || prefs.getSessionGeneration() != session
                || !Objects.equals(serverUrl, prefs.getServerUrl())) {
            error = AUTH_REQUIRED;
        }
        activePhoto = null;
        if (checkin || error == null || cleared) FacePhotoFiles.deleteTemp(photo.getPath());
        if (error == null) {
            if (success != null && success.afterRegistration != null) {
                Runnable provision = success.afterRegistration;
                success.afterRegistration = null;
                provision.run();
            }
            try {
                SyncWorkScheduler.triggerSyncIfServerMode(getApplication());
            } catch (RuntimeException e) {
                Log.w("ServerFaceRequest", "Could not schedule sync after server confirmation");
            }
        }
        if (!cleared) {
            state.setValue(error == null
                    ? success
                    : new State(Phase.ERROR, error));
        }
    }

    @Override protected void onCleared() {
        cleared = true;
    }

    static boolean isValidPhoto(File photo) {
        return photo != null && photo.isFile() && photo.canRead() && photo.length() > 0;
    }

    private static boolean hasNetwork(Context context) {
        ConnectivityManager manager = context.getSystemService(ConnectivityManager.class);
        if (manager == null) return false;
        Network active = manager.getActiveNetwork();
        if (active == null) return false;
        NetworkCapabilities capabilities = manager.getNetworkCapabilities(active);
        return capabilities != null && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
    }

    /** Thong bao theo ma loi that cua server; null neu khong biet de dung cach cu. */
    private static String serverReason(String serverCode, boolean checkin) {
        if (serverCode == null) return null;
        String hint = com.iritech.irissample.network.ApiError.faceHint(serverCode);
        if (hint != null) return hint;
        switch (serverCode) {
            case "FACE_NOT_REGISTERED":
            case "FACE_NOT_ENROLLED":
                return "Chưa có mẫu khuôn mặt hợp lệ. Hãy đăng ký hoặc duyệt khuôn mặt trước khi điểm danh.";
            case "FACE_REFERENCE_STALE":
                return "Mẫu khuôn mặt đã lưu không còn hiệu lực. Hãy cập nhật lại khuôn mặt.";
            case "FACE_PENDING_APPROVAL":
                return "Khuôn mặt sinh viên đang chờ giảng viên duyệt nên chưa thể điểm danh.";
            case "FACE_REJECTED":
                return "Yêu cầu khuôn mặt trước đó đã bị từ chối. Sinh viên cần gửi lại ảnh khuôn mặt.";
            case "NOT_CLASS_TIME":
                return "Ngoài giờ điểm danh. Hãy kiểm tra lịch học của môn.";
            case "FACE_NOT_MATCHED":
            case "FACE_MISMATCH":
            case "FACE_VERIFICATION_FAILED":
            case "AMBIGUOUS_MATCH":
                return MISMATCH;
            case "MISSING_VECTOR_512":
            case "MISSING_MODEL_512":
                return "Sinh viên chưa có dữ liệu khuôn mặt hợp lệ trên máy chủ. Hãy cập nhật ảnh sinh viên.";
            case "MODEL_MISMATCH":
                return "Mô hình nhận diện của máy chủ không khớp dữ liệu đã lưu. Liên hệ quản trị máy chủ.";
            case "NOT_ENROLLED":
            case "STUDENT_NOT_ENROLLED":
                return "Sinh viên chưa ghi danh môn học này.";
            case "STUDENT_NOT_FOUND":
                return "Không tìm thấy sinh viên trên máy chủ.";
            case "SUBJECT_NOT_FOUND":
                return "Không tìm thấy môn học trên máy chủ.";
            case "FACE_NOT_DETECTED":
            case "INVALID_IMAGE_OR_VECTOR":
            case "INVALID_FACE_IMAGE":
                return checkin
                        ? "Không nhận diện được khuôn mặt trong ảnh. Hãy chụp lại."
                        : "Ảnh phải có đúng một khuôn mặt rõ nét. Hãy chụp lại, tránh có người khác trong khung hình.";
            case "FACE_ALREADY_REGISTERED":
                return "Khuôn mặt này đã được đăng ký cho sinh viên khác.";
            case "SUBJECT_REQUIRED":
                return "Máy chủ yêu cầu môn học. Hãy chọn môn học rồi thử lại.";
            case "STUDENT_CONFLICT":
                return "Mã sinh viên đã tồn tại trên máy chủ.";
            case "FACE_SERVICE_UNAVAILABLE":
            case "FACE_SERVICE_ERROR":
            case "FACE_SERVICE_TIMEOUT":
                return "Dịch vụ nhận diện của máy chủ chưa sẵn sàng. Thử lại sau.";
            default:
                return null;
        }
    }

    private static String apiError(String message, String code, boolean checkin) {
        String fallback;
        String raw = code == null ? "" : code;
        String serverCode = null;
        int colon = raw.indexOf(':');
        if (colon > 0) { serverCode = raw.substring(colon + 1); raw = raw.substring(0, colon); }
        // Hai ma nay can noi dung tu server (truong bi loi, ma sinh vien trung mat).
        if (("VALIDATION_ERROR".equals(serverCode) || "FACE_ALREADY_REGISTERED".equals(serverCode))
                && message != null && !message.trim().isEmpty()) {
            return message;
        }
        String specific = serverReason(serverCode, checkin);
        if (specific != null) return specific;
        switch (raw) {
            case "HTTP_422": return checkin ? MISMATCH : "Dữ liệu đăng ký không hợp lệ.";
            case "HTTP_503": return SERVER_BUSY;
            case "HTTP_400": fallback = checkin ? "Dữ liệu điểm danh không hợp lệ." : "Dữ liệu đăng ký không hợp lệ."; break;
            case "HTTP_409": fallback = checkin ? "Chưa xác nhận được điểm danh. Hãy tải lại danh sách." : "Mã sinh viên đã tồn tại trên máy chủ."; break;
            case "HTTP_401": fallback = AUTH_REQUIRED; break;
            case "HTTP_403": fallback = "Tài khoản không có quyền thực hiện thao tác này trên máy chủ."; break;
            case "HTTP_404": fallback = "Không tìm thấy dữ liệu hoặc chức năng trên máy chủ."; break;
            case "HTTP_200":
            case "HTTP_201":
            case "HTTP_204": fallback = INVALID_RESPONSE; break;
            case "INVALID_FILE":
            case "INVALID_PHOTO": fallback = INVALID_PHOTO; break;
            case "NETWORK_ERROR": fallback = "Không thể nhận phản hồi hợp lệ từ máy chủ. Kiểm tra kết nối và thử lại."; break;
            default: fallback = "Không thể thực hiện thao tác với máy chủ. Kiểm tra cấu hình và thử lại.";
        }
        return UserErrorMessages.fromValidation(message, fallback);
    }

    static void showFeedback(View anchor, String message, boolean success) {
        Snackbar snackbar = Snackbar.make(anchor, message, Snackbar.LENGTH_LONG);
        View view = snackbar.getView();
        view.setBackgroundResource(success ? R.drawable.bg_success_box : R.drawable.bg_error_box);
        TextView text = view.findViewById(com.google.android.material.R.id.snackbar_text);
        text.setTextColor(ContextCompat.getColor(view.getContext(), R.color.colorTextPrimary));
        snackbar.show();
    }
}
