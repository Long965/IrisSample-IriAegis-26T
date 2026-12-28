package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.MutableLiveData;
import androidx.lifecycle.ViewModel;
import androidx.lifecycle.ViewModelProvider;

import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import okhttp3.Call;

/** Only explicit choices, keyed by the particular submission, survive a rotation. */
public class FaceReviewActivity extends AppCompatActivity {
    private static final int PAGE_SIZE = 8;
    private static final String REQUESTS = "face-requests";

    public static final class Review extends ViewModel {
        final long revision = AccessPolicy.sessionRevision();
        final MutableLiveData<Boolean> changed = new MutableLiveData<>();
        final Set<String> selected = new HashSet<>();
        JSONArray items;
        Call request;
        int start;
        boolean busy;
        String notice = "";

        JSONObject decision(boolean approve) throws JSONException {
            JSONArray ids = new JSONArray();
            for (int i = 0; i < items.length(); i++) {
                JSONObject row = items.optJSONObject(i);
                if (row != null && selected.contains(row.optString("request_id"))) {
                    ids.put(row.get("request_id"));
                }
            }
            return new JSONObject().put("approve", approve ? ids : new JSONArray())
                    .put("reject", approve ? new JSONArray() : ids);
        }

        void send(Context app, String subject, JSONObject decision) {
            if (busy || revision != AccessPolicy.sessionRevision()) return;
            busy = true;
            selected.clear();
            items = null;
            start = 0;
            changed.setValue(true);
            request = TermApi.request(app, subject, decision == null ? REQUESTS : REQUESTS + "/decision",
                    decision, (data, error) -> {
                request = null;
                busy = false;
                if (revision != AccessPolicy.sessionRevision()) return;
                if (error != null || data == null) {
                    notice = (decision == null && !notice.isEmpty() ? notice + "\n" : "")
                            + TermApi.message(error == null ? "INVALID_RESPONSE" : error);
                } else if (decision != null) {
                    notice = result(data);
                    try {
                        SyncWorkScheduler.triggerSyncIfServerMode(app);
                    } catch (RuntimeException unavailable) {
                        notice += "\nChưa đồng bộ được. Hãy mở mục Đồng bộ để thử lại.";
                    }
                    send(app, subject, null);
                    return;
                } else {
                    items = data.optJSONArray("items");
                    if (items == null) notice = (notice.isEmpty() ? "" : notice + "\n")
                            + TermApi.message("INVALID_RESPONSE");
                }
                changed.setValue(true);
            });
        }

        @Override protected void onCleared() {
            if (request != null) request.cancel();
            items = null;
            selected.clear();
        }
    }

    static String result(JSONObject data) {
        JSONArray approved = data.optJSONArray("approved"), rejected = data.optJSONArray("rejected");
        JSONArray failed = data.optJSONArray("failed");
        if (approved == null || rejected == null || failed == null) return TermApi.message("INVALID_RESPONSE");
        StringBuilder text = new StringBuilder("Đã duyệt ").append(approved.length())
                .append(", từ chối ").append(rejected.length()).append(" yêu cầu.");
        for (int i = 0; i < failed.length(); i++) {
            JSONObject row = failed.optJSONObject(i);
            if (row == null) return TermApi.message("INVALID_RESPONSE");
            String student = row.isNull("student_id") ? "" : row.optString("student_id");
            String why = row.isNull("reason") ? "" : row.optString("reason");
            text.append('\n').append(student).append(" · ").append(reason(why));
        }
        return text.toString();
    }

    static String reason(String code) {
        String hint = com.iritech.irissample.network.ApiError.faceHint(code);
        if (hint != null) return hint;
        switch (code) {
            case "FACE_DUPLICATE": return "Khuôn mặt này đã được đăng ký cho người khác.";
            case "PHOTO_DUPLICATE":
            case "DUPLICATE_PHOTO": return "Ảnh này đã được dùng cho sinh viên khác.";
            case "FACE_ALREADY_REGISTERED": return "Sinh viên đã có khuôn mặt. Ảnh cũ được giữ nguyên.";
            case "NOT_ENROLLED": return "Sinh viên không còn trong lớp.";
            case "REQUEST_EXPIRED":
            case "REQUEST_NOT_FOUND":
            case "FACE_REQUEST_NOT_FOUND": return "Yêu cầu đã hết hạn hoặc đã được xử lý.";
            case "INVALID_FACE":
            case "INVALID_PHOTO": return "Không đọc được khuôn mặt. Hãy nhờ sinh viên chụp lại.";
            default: return "Không xử lý được yêu cầu. Hãy kiểm tra lại danh sách.";
        }
    }

    Review review;
    private String subject;
    private LinearLayout body, actions;
    private Button approve, reject;
    private TextView count;
    private final Set<String> loading = new HashSet<>();
    private final ArrayList<Call> photos = new ArrayList<>();
    private final ExecutorService disk = Executors.newSingleThreadExecutor();
    private int generation;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        review = new ViewModelProvider(this).get(Review.class);
        if (!current()) return;
        subject = getIntent().getStringExtra("subject_id");
        body = FeatureUi.screen(this, "Duyệt khuôn mặt");
        // Keep both decisions in reach while comparing pictures further down.
        LinearLayout root = (LinearLayout) body.getParent().getParent();
        actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.VERTICAL);
        int gutter = FeatureUi.dp(this, 16);
        actions.setPadding(gutter, 0, gutter, 0);
        root.addView(actions, -1, -2);
        count = FeatureUi.text(actions, "");
        FeatureUi.label(count);
        count.setGravity(Gravity.CENTER);
        approve = button(actions, "Duyệt");
        reject = button(actions, "Từ chối");
        FeatureUi.primary(approve);
        FeatureUi.pair(actions, approve, reject);
        approve.setOnClickListener(v -> decide(true));
        reject.setOnClickListener(v -> decide(false));
        if (review.items == null && !review.busy && review.notice.isEmpty()) load();
        review.changed.observe(this, ignored -> render());
        render();
    }

    private boolean current() {
        if (isFinishing() || isDestroyed()) return false;
        if (review.revision == AccessPolicy.sessionRevision() && TermApi.current(this, false)) return true;
        finish();
        return false;
    }

    private Button button(LinearLayout parent, String label) {
        Button button = FeatureUi.button(parent, label);
        button.setMaxLines(1);
        androidx.core.widget.TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(
                button, 10, 18, 1, android.util.TypedValue.COMPLEX_UNIT_DIP);
        return button;
    }

    @Override protected void onResume() {
        super.onResume();
        current();
    }

    void load() {
        review.notice = "";
        review.send(getApplicationContext(), subject, null);
    }

    private void decide(boolean accept) {
        if (!current() || review.busy || !canDecide()) return;
        try {
            review.send(getApplicationContext(), subject, review.decision(accept));
        } catch (JSONException invalid) {
            review.notice = "Không tạo được danh sách. Hãy chọn lại sinh viên.";
            render();
        }
    }

    private void clearPhotos() {
        generation++;
        loading.clear();
        for (Call call : photos) call.cancel();
        photos.clear();
    }

    @Override protected void onDestroy() {
        clearPhotos();
        disk.shutdownNow();
        super.onDestroy();
    }

    private void render() {
        if (!current()) return;
        clearPhotos();
        body.removeAllViews();
        actions.setVisibility(View.GONE);
        ((ScrollView) body.getParent()).scrollTo(0, 0);
        if (!review.notice.isEmpty()) FeatureUi.status(FeatureUi.text(body, review.notice));
        if (review.busy) {
            FeatureUi.text(body, "Đang xử lý…");
            return;
        }
        if (review.items == null || review.items.length() == 0) {
            if (review.items != null) FeatureUi.text(body, "Không có yêu cầu chờ duyệt.");
            FeatureUi.button(body, "Tải lại").setOnClickListener(v -> { if (current()) load(); });
            return;
        }
        FeatureUi.status(FeatureUi.text(body,
                "Hãy kiểm tra ảnh gửi có đúng là sinh viên này trước khi chọn và duyệt."));
        actions.setVisibility(View.VISIBLE);
        int end = Math.min(review.items.length(), review.start + PAGE_SIZE);
        for (int i = review.start; i < end; i++) {
            JSONObject row = review.items.optJSONObject(i);
            if (row == null || row.isNull("request_id") || row.isNull("student_id")
                    || row.optString("student_id").trim().isEmpty() || row.optString("request_id").trim().isEmpty()) {
                FeatureUi.text(body, "Yêu cầu thiếu thông tin. Hãy tải lại danh sách.");
                continue;
            }
            addStudent(row);
        }
        updateButtons();
        if (review.items.length() > PAGE_SIZE) {
            Button prev = button(body, "Trang trước"), next = button(body, "Trang sau");
            FeatureUi.pair(body, prev, next);
            prev.setEnabled(review.start > 0);
            next.setEnabled(end < review.items.length());
            prev.setOnClickListener(v -> page(-PAGE_SIZE));
            next.setOnClickListener(v -> page(PAGE_SIZE));
        }
        FeatureUi.button(body, "Tải lại").setOnClickListener(v -> { if (current()) load(); });
    }

    private void page(int offset) {
        review.start += offset;
        render();
    }

    private boolean canDecide() {
        return review.items != null && !review.selected.isEmpty()
                && java.util.Collections.disjoint(review.selected, loading);
    }

    private void updateButtons() {
        count.setText("Đã chọn " + review.selected.size() + " / " + review.items.length());
        approve.setEnabled(canDecide());
        reject.setEnabled(canDecide());
    }

    private void addStudent(JSONObject row) {
        String student = row.optString("student_id"), id = row.optString("request_id");
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        FeatureUi.card(card);
        body.addView(card);
        CheckBox choice = new CheckBox(this);
        FeatureUi.body(choice);
        choice.setBackgroundResource(R.drawable.iris_row);
        choice.setMinHeight(FeatureUi.dp(this, 64));
        String name = row.isNull("full_name") ? "" : row.optString("full_name").trim();
        String label = name.isEmpty() ? student : name + "\n" + student;
        if (row.optBoolean("replaces_existing")) label += "\nCập nhật khuôn mặt đã đăng ký";
        choice.setText(label);
        choice.setTag(id);
        choice.setChecked(review.selected.contains(id));
        choice.setEnabled(false);
        choice.setOnCheckedChangeListener((v, checked) -> {
            if (checked) review.selected.add(id);
            else review.selected.remove(id);
            updateButtons();
        });
        card.addView(choice);
        LinearLayout pair = new LinearLayout(this);
        pair.setBaselineAligned(false);
        card.addView(pair, -1, -2);
        String path = "subjects/" + Uri.encode(subject) + "/" + REQUESTS + "/" + Uri.encode(id) + "/photo";
        addPhoto(pair, path, choice);
        if (row.optBoolean("has_reference_photo")) addPhoto(pair, student, null);
    }

    private void addPhoto(LinearLayout pair, String key, CheckBox choice) {
        boolean reference = choice == null;
        LinearLayout column = new LinearLayout(this);
        column.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        if (reference) params.setMarginStart(FeatureUi.dp(this, 8));
        pair.addView(column, params);
        String label = reference ? "Ảnh hồ sơ" : "Ảnh gửi";
        ImageView photo = new ImageView(this);
        photo.setContentDescription(label);
        photo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        column.addView(photo, -1, FeatureUi.dp(this, 132));
        TextView caption = FeatureUi.text(column, "Đang tải…");
        FeatureUi.label(caption);
        caption.setGravity(Gravity.CENTER);
        int version = generation;
        if (!reference) loading.add((String) choice.getTag());
        TermApi.Photo callback = (bitmap, error) -> {
            if (version != generation || !current()) return;
            if (!reference) {
                loading.remove((String) choice.getTag());
                if (bitmap == null) choice.setChecked(false);
                updateButtons();
            }
            if (bitmap == null) {
                photo.setVisibility(View.GONE);
                caption.setText(reference ? "Thiếu ảnh hồ sơ. Hãy đồng bộ rồi tải lại."
                        : TermApi.message(error));
                return;
            }
            photo.setImageBitmap(bitmap);
            caption.setText(label);
            if (!reference) choice.setEnabled(true);
        };
        if (reference) loadReference(key, callback);
        else {
            Call call = loadPhoto(key, callback);
            if (call != null) photos.add(call);
        }
    }

    Call loadPhoto(String path, TermApi.Photo callback) {
        return TermApi.photo(getApplicationContext(), path, callback);
    }

    // StudentPhotoCodec already stores the server reference during the normal sync.
    void loadReference(String student, TermApi.Photo callback) {
        Context app = getApplicationContext();
        disk.execute(() -> {
            Bitmap result = null;
            try (Cursor c = DatabaseHelper.getInstance(app).getReadableDatabase().rawQuery(
                    "SELECT s.photo_path FROM students s JOIN enrollments e ON e.student_id=s.student_id "
                            + "WHERE e.subject_id=? AND s.student_id=? AND s.deleted_at IS NULL LIMIT 1",
                    new String[]{subject, student})) {
                if (c.moveToFirst() && review.revision == AccessPolicy.sessionRevision()) {
                    result = ImageCache.loadBitmapSafe(c.getString(0), 256, 256);
                }
            } catch (RuntimeException unavailable) {
                // A missing local record must never be substituted with another student's image.
            }
            Bitmap image = result;
            runOnUiThread(() -> callback.done(image, null));
        });
    }
}
