package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

import org.json.JSONArray;
import org.json.JSONObject;

import okhttp3.Call;

/** The server owns the class window, rotation and attendance list. */
public final class QrAttendanceActivity extends AppCompatActivity {
    static final String LOCAL_HINT = "Hãy đăng nhập ở chế độ máy chủ để mở mã QR điểm danh.";
    private final Handler timer = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::countDown;
    private final Runnable poll = this::load;
    private ExistingStudentEnrollmentRepository identity;
    private AndroidSyncPrefs prefs;
    private String subjectId, sessionId;
    private int requestVersion, period;
    private long rotateAt;
    private boolean closing;
    private Call request;
    private LinearLayout card;
    private TextView title, count, status, latest;
    private final TextView[] names = new TextView[5];
    private IrisRing ring;
    private QrView qr;
    private Button retry, close;

    static Intent intent(Context context, String subjectId) {
        return new Intent(context, QrAttendanceActivity.class)
                .putExtra("subject_id", subjectId)
                .putExtra("USER_EMAIL", AccessPolicy.email())
                .putExtra("identity", ExistingStudentEnrollmentRepository.identity(context));
    }

    static boolean available(Context context, String subjectId) {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        return !TextUtils.isEmpty(subjectId) && prefs.isServerMode()
                && !prefs.isAccountTransitionPending() && !prefs.isScopeInvalid()
                && !TextUtils.isEmpty(prefs.getAuthToken().trim())
                && AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.ATTENDANCE, subjectId);
    }

    private boolean allowed() {
        if (isFinishing() || isDestroyed()) return false;
        if (AccessPolicy.matchesIntentEmail(getIntent())
                && identity != null && identity.sameIdentity()
                && available(this, subjectId)) return true;
        AppNotice.makeText(this, prefs.isServerMode() ? "Hãy đăng nhập lại bằng tài khoản phụ trách môn học."
                : LOCAL_HINT, Toast.LENGTH_LONG).show();
        finish();
        return false;
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        prefs = new AndroidSyncPrefs(this);
        subjectId = getIntent().getStringExtra("subject_id");
        Bundle actor = getIntent().getBundleExtra("identity");
        if (actor != null) identity = new ExistingStudentEnrollmentRepository(this, subjectId, actor);
        if (!allowed()) return;
        if (state != null) sessionId = state.getString("session");
        if (sessionId == null && !AttendanceRoster.requireStudents(this, subjectId)) { finish(); return; }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        LinearLayout page = FeatureUi.screen(this, "Điểm danh bằng QR");
        status = new TextView(this);
        FeatureUi.status(status);
        page.addView(status, -1, -2);
        status.setText("Đang tải mã QR…");

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setVisibility(View.GONE);
        page.addView(card, -1, -2);
        LinearLayout head = new LinearLayout(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(8), dp(8), dp(8));
        card.addView(head, -1, -2);
        LinearLayout labels = new LinearLayout(this);
        labels.setOrientation(LinearLayout.VERTICAL);
        head.addView(labels, new LinearLayout.LayoutParams(0, -2, 1));
        ring = new IrisRing(this, null);
        head.addView(ring, dp(78), dp(78));
        int ink = CourseTone.forSubject(subjectId).paint(head, ring);
        title = line(labels);
        title.setMaxLines(2);
        title.setTextSize(19);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setTextColor(ink);
        count = line(labels);
        count.setMaxLines(2);
        count.setTextSize(14);
        count.setTextColor(ink);
        qr = new QrView(this);
        card.addView(qr, -1, -2);

        retry = FeatureUi.button(page, "Thử lại");
        retry.setVisibility(View.GONE);
        retry.setOnClickListener(v -> load());
        close = FeatureUi.button(page, "Kết thúc");
        FeatureUi.primary(close);
        ((LinearLayout.LayoutParams) close.getLayoutParams()).topMargin = dp(12);
        close.setVisibility(sessionId == null ? View.GONE : View.VISIBLE);
        close.setOnClickListener(v -> endSession());
        latest = line(page);
        latest.setText("Vừa điểm danh");
        latest.setTypeface(Typeface.DEFAULT_BOLD);
        latest.setVisibility(View.GONE);
        for (int i = 0; i < names.length; i++) {
            names[i] = line(page);
            names[i].setVisibility(View.GONE);
            names[i].setBackgroundResource(R.drawable.iris_row);
        }
    }

    private int dp(int value) { return FeatureUi.dp(this, value); }

    private TextView line(LinearLayout parent) {
        TextView text = new TextView(this);
        FeatureUi.body(text);
        text.setMaxLines(1);
        text.setEllipsize(TextUtils.TruncateAt.END);
        text.setPadding(0, dp(4), 0, dp(4));
        parent.addView(text, -1, -2);
        return text;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("session", sessionId);
        super.onSaveInstanceState(state);
    }

    @Override protected void onResume() {
        super.onResume();
        if (!closing && !isFinishing()) load();
    }

    @Override protected void onPause() {
        stopPolling();
        if (card != null) hideSession();
        super.onPause();
    }

    @Override protected void onDestroy() {
        stopPolling();
        super.onDestroy();
    }

    private void stopPolling() {
        timer.removeCallbacksAndMessages(null);
        requestVersion++;
        if (request != null) request.cancel();
        request = null;
    }

    private void load() {
        if (closing || !allowed()) return;
        timer.removeCallbacks(poll);
        if (sessionId != null && SystemClock.elapsedRealtime() >= rotateAt) hideSession();
        if (request != null) { request.cancel(); request = null; }
        retry.setVisibility(View.GONE);
        if (card.getVisibility() != View.VISIBLE) status.setText("Đang tải mã QR…");
        int version = ++requestVersion;

        QrApi.Callback callback = (data, error, attempts) -> {
            if (version != requestVersion || !allowed()) return;
            request = null;
            if ("QR_CLOSED".equals(error)) {
                done(QrApi.message(error, attempts));
            } else if (error != null) {
                failed(QrApi.message(error, attempts));
                if (sessionId != null && ("NETWORK".equals(error) || "SERVICE_UNAVAILABLE".equals(error)))
                    timer.postDelayed(poll, 5000);
            } else {
                render(data);
                if (card.getVisibility() == View.VISIBLE) {
                    long now = SystemClock.elapsedRealtime();
                    timer.postDelayed(poll, Math.max(100, rotateAt - now));
                }
            }
        };
        if (sessionId != null) {
            request = QrApi.poll(this, sessionId, callback);
        } else {
            request = QrApi.capabilities(this, (data, error, attempts) -> {
                if (version != requestVersion || !allowed()) return;
                if (error != null || !QrApi.supportsPhoto(data)) {
                    callback.onResult(null, error == null ? "QR_UNSUPPORTED" : error, attempts);
                    return;
                }
                if (!AttendanceRoster.requireStudents(this, subjectId)) { finish(); return; }
                request = QrApi.open(this, subjectId, callback);
            });
        }
    }

    private void hideSession() {
        card.setVisibility(View.GONE);
        latest.setVisibility(View.GONE);
        for (TextView name : names) name.setVisibility(View.GONE);
    }

    private void failed(String message) {
        stopPolling();
        hideSession();
        status.setText(message);
        retry.setVisibility(View.VISIBLE);
    }

    void render(JSONObject data) {
        String id = data.optString("qr_session_id");
        String code = data.optString("code");
        if (TextUtils.isEmpty(id) || !subjectId.equals(data.optString("subject_id"))
                || sessionId != null && !sessionId.equals(id) || !code.startsWith("IRIQR1.")) {
            failed("Mã QR không hợp lệ. Hãy tải lại.");
            return;
        }
        sessionId = id;
        close.setVisibility(View.VISIBLE);
        try {
            qr.setCode(code);
        } catch (WriterException | IllegalArgumentException invalid) {
            failed("Không thể hiển thị mã QR. Hãy tải lại.");
            return;
        }
        status.setText("");
        card.setVisibility(View.VISIBLE);
        title.setText(data.optString("subject_name"));
        count.setText(data.optInt("checked_in") + "/" + data.optInt("enrolled") + " sinh viên đã điểm danh");
        JSONArray recent = data.optJSONArray("recent");
        latest.setVisibility(recent == null || recent.length() == 0 ? View.GONE : View.VISIBLE);
        for (int i = 0; i < names.length; i++) {
            JSONObject student = recent == null ? null : recent.optJSONObject(i);
            names[i].setVisibility(student == null ? View.GONE : View.VISIBLE);
            if (student != null) names[i].setText(student.optString("checkin_time")
                    + "   " + student.optString("full_name"));
        }
        int rotate = data.optInt("rotate_seconds", 15);
        period = rotate > 0 ? rotate : 15;
        double refresh = data.optDouble("refresh_in", period);
        if (Double.isNaN(refresh) || Double.isInfinite(refresh) || refresh < 0) refresh = period;
        rotateAt = SystemClock.elapsedRealtime() + Math.round(refresh * 1000);
        timer.removeCallbacks(tick);
        countDown();
    }

    private void countDown() {
        long remaining = rotateAt - SystemClock.elapsedRealtime();
        int seconds = (int) Math.max(0, (remaining + 999) / 1000);
        ring.show(period, seconds, seconds + "s", "đổi mã");
        if (remaining > 0) timer.postDelayed(tick, (remaining - 1) % 1000 + 1);
    }

    private void endSession() {
        if (closing || sessionId == null || !allowed()) return;
        stopPolling();
        closing = true;
        close.setEnabled(false);
        retry.setVisibility(View.GONE);
        hideSession();
        status.setText("Đang kết thúc điểm danh…");
        // Closing is an explicit user action. Let it complete even if the screen goes away.
        QrApi.close(this, sessionId, (data, error, attempts) -> {
            closing = false;
            if ("QR_CLOSED".equals(error) || error == null && data != null && data.optBoolean("closed")) {
                done("Đã kết thúc điểm danh.");
            } else if (allowed()) {
                close.setEnabled(true);
                status.setText("Chưa xác nhận được việc kết thúc. "
                        + QrApi.message(error == null ? "NETWORK" : error, attempts));
            }
        });
    }

    private void done(String message) {
        if (identity.sameIdentity())
            SyncWorkScheduler.triggerSyncIfServerMode(getApplicationContext());
        if (!allowed()) return;
        AppNotice.makeText(this, message, Toast.LENGTH_LONG).show();
        finish();
    }

    /** Draw whole modules, including ZXing's four-module quiet zone, without interpolation. */
    private static final class QrView extends View {
        private final Paint black = new Paint();
        private String code;
        private BitMatrix matrix;

        QrView(Context context) {
            super(context);
            setTag("attendance-qr");
            setContentDescription("Mã QR điểm danh");
            setBackgroundColor(Color.WHITE);
            if (android.os.Build.VERSION.SDK_INT >= 29) setForceDarkAllowed(false);
            black.setColor(Color.BLACK);
        }

        void setCode(String value) throws WriterException {
            if (value.equals(code)) return;
            matrix = new QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 1, 1);
            code = value;
            invalidate();
        }

        @Override protected void onMeasure(int widthSpec, int heightSpec) {
            int width = MeasureSpec.getSize(widthSpec);
            setMeasuredDimension(width, Math.min(width, FeatureUi.dp(getContext(), 480)));
        }

        @Override protected void onDraw(Canvas canvas) {
            if (matrix == null) return;
            int n = matrix.getWidth();
            int step = Math.min(getWidth(), getHeight()) / n;
            int left = (getWidth() - step * n) / 2;
            int top = (getHeight() - step * n) / 2;
            for (int y = 0; y < n; y++) {
                for (int x = 0; x < n; x++) {
                    if (!matrix.get(x, y)) continue;
                    int l = left + step * x, t = top + step * y;
                    canvas.drawRect(l, t, l + step, t + step, black);
                }
            }
        }
    }
}
