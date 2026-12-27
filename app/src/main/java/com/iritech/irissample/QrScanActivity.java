package com.iritech.irissample;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import org.json.JSONObject;
import java.util.Arrays;
import okhttp3.Call;

/** Sinh viên quét mã, kiểm tra tên môn rồi mới mở camera trước. */
public class QrScanActivity extends AppCompatActivity {
    static final String TITLE = "Quét mã điểm danh";
    static final int FACE = 201;
    private static final int CAMERA = 202;
    private enum Phase { SCAN, READING, READY, CAPTURE, SENDING, DONE, ERROR }

    /** Chỉ giữ vé và trạng thái trong bộ nhớ qua lần đổi cấu hình. */
    public static final class Flow extends ViewModel implements QrApi.Callback {
        android.content.Context app;
        StudentSession owner;
        Phase phase = Phase.SCAN;
        String ticket, id, name, message, time;
        boolean already, denied, needsRegistration;
        long deadline;
        Call request;
        final MutableLiveData<Boolean> changed = new MutableLiveData<>();

        @Override public void onResult(JSONObject data, String error, int attemptsLeft) {
            request = null;
            if (error == null) {
                if (phase == Phase.READING) scanned(data);
                else if (phase == Phase.SENDING) success(data);
            } else if ("UNAUTHORIZED".equals(error)) {
                synchronized (StudentSession.class) {
                    if (StudentSession.current(app) == owner) StudentSession.clear();
                }
            } else {
                needsRegistration = "FACE_NOT_REGISTERED".equals(error);
                boolean retry = "INVALID_FACE".equals(error) || com.iritech.irissample.network.ApiError.faceHint(error) != null
                        || "FACE_NOT_MATCHED".equals(error) && attemptsLeft > 0;
                fail(QrApi.message(error, attemptsLeft), retry);
            }
            changed.setValue(true);
        }

        private static boolean missing(JSONObject data, String... keys) {
            for (String key : keys) {
                if (!(data.opt(key) instanceof String) || data.optString(key).trim().isEmpty()) return true;
            }
            return false;
        }

        void scanned(JSONObject data) {
            int seconds = data.optInt("ticket_seconds");
            if (missing(data, "subject_id", "subject_name", "ticket") || seconds <= 0 || seconds > 120
                    || !(data.opt("already_checked_in") instanceof Boolean)) {
                fail(QrApi.message("INVALID_RESPONSE", -1), false);
                return;
            }
            id = data.optString("subject_id");
            name = data.optString("subject_name");
            ticket = data.optString("ticket");
            already = data.optBoolean("already_checked_in");
            deadline = SystemClock.elapsedRealtime() + seconds * 1000L;
            phase = Phase.READY;
            message = null;
        }

        void success(JSONObject data) {
            String status = data.optString("status");
            if (missing(data, "subject_id", "subject_name", "checkin_time", "checkin_date")
                    || !data.optString("subject_id").equals(id)
                    || !("created".equals(status) || "already_exists".equals(status))) {
                fail(QrApi.message("INVALID_RESPONSE", -1), false);
                return;
            }
            name = data.optString("subject_name");
            time = data.optString("checkin_time");
            already = "already_exists".equals(status);
            ticket = null;
            phase = Phase.DONE;
        }

        void fail(String text, boolean retryFace) {
            message = text;
            if (!retryFace) ticket = null;
            phase = ticket == null ? Phase.ERROR : Phase.READY;
        }

        boolean compatible;
        void checkCapabilities() {
            if (request != null) return;
            request = QrApi.capabilities(owner, (data, error, attempts) -> {
                request = null;
                if (phase != Phase.SCAN) return;
                if (owner != StudentSession.current(app)) {
                    changed.setValue(true);
                    return;
                }
                if (error != null || !QrApi.supportsPhoto(data)) {
                    onResult(null, error == null ? "QR_UNSUPPORTED" : error, attempts);
                    return;
                }
                compatible = true;
                changed.setValue(true);
            });
        }

        @Override protected void onCleared() {
            if (request != null) request.cancel();
            ticket = null;
        }
    }

    private Flow flow;
    private LinearLayout body;
    private QrCamera camera;
    private boolean foreground;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        flow = new ViewModelProvider(this).get(Flow.class);
        if (flow.owner == null) {
            flow.app = getApplicationContext();
            flow.owner = StudentSession.current(this);
        }
        String expected = getIntent().getStringExtra(FaceCaptureActivity.EXTRA_QR_IDENTITY);
        if (!current()) return;
        if (!flow.owner.qrIdentity.equals(expected)) { finish(); return; }
        body = FeatureUi.screen(this, TITLE);
        body.setGravity(Gravity.CENTER_HORIZONTAL);
        flow.changed.observe(this, changed -> render());
        render();
    }

    private boolean current() {
        if (isDestroyed() || isFinishing()) return false;
        StudentSession active = StudentSession.current(this);
        if (active != null && flow.owner == active) return true;
        if (active == null && AccessPolicy.email() == null) {
            AppNotice.makeText(this, getString(R.string.student_self_expired), Toast.LENGTH_LONG).show();
            startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        }
        finish();
        return false;
    }

    @Override protected void onResume() {
        super.onResume();
        foreground = true;
        if (!current()) return;
        if (flow.phase == Phase.SCAN) render();
        else if (flow.phase == Phase.READY && !flow.already) expired();
    }

    @Override protected void onPause() {
        foreground = false;
        stopCamera();
        super.onPause();
    }

    private void stopCamera() {
        if (camera != null) camera.close();
        camera = null;
    }

    private void render() {
        if (!current()) return;
        stopCamera();
        body.removeAllViews();
        switch (flow.phase) {
            case SCAN:
                if (foreground) showScanner();
                break;
            case READING:
            case SENDING:
                body.addView(new ProgressBar(this));
                note(flow.phase == Phase.READING ? "Đang kiểm tra mã…" : "Đang xác minh khuôn mặt…");
                break;
            case READY:
                course(false);
                note(flow.message != null ? flow.message : flow.already
                        ? "Bạn đã điểm danh môn này hôm nay. Bạn có thể trở về trang chủ."
                        : "Nhìn thẳng vào camera và làm theo hướng dẫn. Ứng dụng chỉ dùng khuôn mặt cho lần điểm danh này.");
                if (flow.already) {
                    setResult(RESULT_OK);
                    action("Về trang chủ", this::finish);
                }
                else action("Xác minh khuôn mặt", this::capture);
                break;
            case CAPTURE:
                note("Đang chờ xác minh khuôn mặt…");
                break;
            case ERROR:
                note(flow.message);
                if (flow.needsRegistration) {
                    action(StudentFaceModel.TITLE, () -> {
                        setResult(StudentFaceModel.OPEN_FACE);
                        finish();
                    });
                } else action("Quét lại", () -> { flow.phase = Phase.SCAN; render(); });
                break;
            case DONE:
                setResult(RESULT_OK);
                course(true);
                action("Về trang chủ", this::finish);
                break;
        }
    }

    private void showScanner() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            note("Ứng dụng cần camera để quét mã của giảng viên và xác minh khuôn mặt của bạn.");
            if (flow.denied && !shouldShowRequestPermissionRationale(Manifest.permission.CAMERA)) {
                action("Mở cài đặt quyền", () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + getPackageName()))));
            } else action("Cho phép dùng camera", () -> requestPermissions(new String[]{Manifest.permission.CAMERA}, CAMERA));
            return;
        }
        if (!flow.compatible) {
            note("Đang kiểm tra hỗ trợ QR của máy chủ…");
            flow.checkCapabilities();
            return;
        }
        note("Đưa mã QR của giảng viên vào giữa khung.");
        camera = new QrCamera(this, body, this::readCode, () -> {
            flow.fail("Không mở được camera sau. Hãy đóng ứng dụng đang dùng camera rồi quét lại.", false);
            render();
        });
    }

    @Override public void onRequestPermissionsResult(int request, @NonNull String[] permissions, @NonNull int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == CAMERA && current() && flow.phase == Phase.SCAN) {
            flow.denied = results.length == 0 || results[0] != PackageManager.PERMISSION_GRANTED;
            render();
        }
    }

    private void readCode(String code) {
        if (!foreground || !current() || flow.phase != Phase.SCAN || !code.startsWith("IRIQR1.")) return;
        flow.phase = Phase.READING;
        render();
        flow.request = QrApi.scan(flow.owner, code, flow);
    }

    private boolean expired() {
        if (SystemClock.elapsedRealtime() < flow.deadline) return false;
        flow.fail(QrApi.message("TICKET_EXPIRED", -1), false);
        render();
        return true;
    }

    private void capture() {
        if (!current() || flow.phase != Phase.READY || expired()) return;
        flow.phase = Phase.CAPTURE;
        render();
        startActivityForResult(new Intent(this, FaceCaptureActivity.class)
                .putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_QR_CHECKIN)
                .putExtra(FaceCaptureActivity.EXTRA_QR_IDENTITY, flow.owner.qrIdentity)
                .putExtra(FaceCaptureActivity.EXTRA_REQUIRE_LIVENESS, true), FACE);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != FACE) { super.onActivityResult(request, result, data); return; }
        byte[] jpeg = data == null ? null : data.getByteArrayExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
        float[] vector = data == null ? null : data.getFloatArrayExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING);
        try {
            if (!current() || flow.phase != Phase.CAPTURE || expired()) return;
            if (result != RESULT_OK || data == null) {
                flow.fail("Bạn đã dừng xác minh. Hãy thử lại khi sẵn sàng.", true);
            } else if (data.getBooleanExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, true)) {
                flow.fail("Chưa xác nhận được người thật. Hãy nhìn vào camera và làm lại theo hướng dẫn.", true);
            } else if (!data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, false)
                    || !QrApi.validPhoto(jpeg)) {
                flow.fail(QrApi.message("INVALID_FACE", -1), true);
            } else {
                flow.phase = Phase.SENDING;
                submit(jpeg);
            }
            render();
        } finally {
            if (jpeg != null) Arrays.fill(jpeg, (byte) 0);
            if (data != null) data.removeExtra(FaceCaptureActivity.RESULT_FACE_JPEG);
            if (vector != null) Arrays.fill(vector, 0f);
            if (data != null) data.removeExtra(FaceCaptureActivity.RESULT_MBF_EMBEDDING);
        }
    }

    void submit(byte[] image) {
        flow.request = QrApi.checkin(flow.owner, flow.ticket, image, flow);
    }

    private void course(boolean done) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        FeatureUi.card(card);
        body.addView(card);
        IrisRing ring = new IrisRing(this, null);
        int ink = CourseTone.forSubject(flow.id).paint(card, ring);
        if (CourseTone.forSubject(flow.id) == CourseTone.MINT) ring.setOnInk(true);
        int size = FeatureUi.dp(this, 156);
        card.addView(ring, size, size);
        if (done) ring.show(40, 40, "✓", "");
        else ring.show(40, 20, "1/2", "Đã quét mã");
        line(card, done ? (flow.already ? "Đã điểm danh trước đó" : "Điểm danh thành công") : "Môn học", ink, 15);
        line(card, flow.name, ink, 21);
        line(card, done ? flow.time : flow.id, ink, 16);
    }

    private void line(LinearLayout card, String text, int color, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextColor(color);
        view.setTextSize(size);
        if (size > 16) view.setTypeface(Typeface.DEFAULT_BOLD);
        view.setGravity(Gravity.CENTER);
        view.setMaxLines(2);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setPadding(0, FeatureUi.dp(this, 8), 0, 0);
        card.addView(view, -1, -2);
    }

    private void note(String text) {
        TextView view = FeatureUi.text(body, text);
        view.setGravity(Gravity.CENTER);
        view.setTextIsSelectable(false);
    }

    private void action(String text, Runnable click) {
        Button button = FeatureUi.button(body, text);
        FeatureUi.primary(button);
        button.setOnClickListener(v -> click.run());
    }
}
