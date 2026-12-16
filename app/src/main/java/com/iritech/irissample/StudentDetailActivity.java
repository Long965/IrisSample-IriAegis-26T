package com.iritech.irissample;

import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.lifecycle.ViewModelProvider;
import com.google.android.material.tabs.TabLayout;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;

/** Four-tab staff profile. Student self-service uses a separate authenticated principal. */
public final class StudentDetailActivity extends AppCompatActivity {
    private static final int HISTORY_PAGE_SIZE = 50;
    private StudentDetailViewModel model;
    private StudentDetailViewModel.State state;
    private LinearLayout content;
    private TabLayout tabs;
    private String studentId, courseFilter = "", fromDate = "", toDate = "";
    private int historyPage;

    static void open(Context context, String studentId) {
        context.startActivity(new Intent(context, StudentDetailActivity.class)
                .putExtra("student_id", studentId).putExtra("USER_EMAIL", AccessPolicy.email()));
    }

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        setContentView(R.layout.activity_student_detail);
        studentId = getIntent().getStringExtra("student_id");
        if (studentId == null || studentId.trim().isEmpty() || !AccessPolicy.matchesIntentEmail(getIntent())) {
            finish(); return;
        }
        Toolbar toolbar = findViewById(R.id.studentDetailToolbar);
        toolbar.setNavigationOnClickListener(view -> finish());
        content = findViewById(R.id.studentDetailContent);
        tabs = findViewById(R.id.studentDetailTabs);
        int[] titles = {R.string.student_detail_info, R.string.student_detail_courses,
                R.string.student_detail_attendance};
        for (int title : titles) tabs.addTab(tabs.newTab().setText(title));
        if (saved != null) {
            courseFilter = saved.getString("course", "");
            fromDate = saved.getString("from", ""); toDate = saved.getString("to", "");
            historyPage = saved.getInt("history_page", 0);
            TabLayout.Tab selected = tabs.getTabAt(Math.max(0, Math.min(2, saved.getInt("tab", 0))));
            if (selected != null) selected.select();
        }
        tabs.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override public void onTabSelected(TabLayout.Tab tab) { render(); }
            @Override public void onTabUnselected(TabLayout.Tab tab) { }
            @Override public void onTabReselected(TabLayout.Tab tab) { }
        });
        model = new ViewModelProvider(this).get(StudentDetailViewModel.class);
        model.initialize(getApplicationContext(), AccessPolicy.email(), studentId);
        model.state().observe(this, value -> { state = value; render(); });
    }

    @Override protected void onResume() {
        super.onResume();
        if (model == null) return;
        if (!model.sameIdentity()) {
            content.removeAllViews();
            Toast.makeText(this, "Phiên làm việc đã thay đổi. Vui lòng mở lại hồ sơ.", Toast.LENGTH_LONG).show();
            finish(); return;
        }
        model.refresh();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        if (tabs != null) out.putInt("tab", tabs.getSelectedTabPosition());
        out.putString("course", courseFilter);
        out.putString("from", fromDate); out.putString("to", toDate); out.putInt("history_page", historyPage);
        super.onSaveInstanceState(out);
    }

    private void render() {
        if (content == null || state == null) return;
        content.removeAllViews();
        findViewById(R.id.studentDetailLoading).setVisibility(state.loading ? View.VISIBLE : View.GONE);
        if (state.loading) { text(getString(R.string.waiting_profile), false); return; }
        if (state.error != null || !model.sameIdentity()) {
            text(state.error != null ? state.error : "Phiên làm việc đã thay đổi.", false);
            button(getString(R.string.student_detail_retry), model::refresh);
            return;
        }
        StudentDetailRepository.Profile profile = state.profile;
        if (profile == null) {
            text(getString(R.string.detail_missing), false);
            button(getString(R.string.student_detail_retry), model::refresh);
            return;
        }
        switch (tabs.getSelectedTabPosition()) {
            case 1: courses(profile); break;
            case 2: attendance(profile); break;
            default: information(profile);
        }
    }

    private void information(StudentDetailRepository.Profile profile) {
        // Header card: round photo on the left, name, code and a status badge on the right.
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(android.view.Gravity.CENTER_VERTICAL);
        FeatureUi.card(header);
        header.setBackgroundResource(R.drawable.home_banner);
        header.setPadding(dp(16), dp(16), dp(16), dp(16));
        ImageView avatar = new ImageView(this);
        avatar.setContentDescription("Ảnh đại diện sinh viên");
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        if (state.avatar == null) {
            avatar.setBackgroundResource(R.drawable.home_round_icon);
            avatar.setPadding(dp(16), dp(16), dp(16), dp(16));
            avatar.setImageResource(R.drawable.ic_command_account);
        }
        else avatar.setImageBitmap(state.avatar);
        avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override public void getOutline(View view, android.graphics.Outline outline) {
                outline.setOval(0, 0, view.getWidth(), view.getHeight());
            }
        });
        avatar.setClipToOutline(true);
        LinearLayout.LayoutParams imageSize = new LinearLayout.LayoutParams(dp(72), dp(72));
        imageSize.setMarginEnd(dp(16));
        header.addView(avatar, imageSize);
        LinearLayout who = new LinearLayout(this);
        who.setOrientation(LinearLayout.VERTICAL);
        TextView name = new TextView(this);
        name.setText(value(profile.name));
        name.setTextSize(20);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        name.setTextColor(android.graphics.Color.WHITE);
        name.setMaxLines(2); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextIsSelectable(true);
        who.addView(name);
        TextView code = new TextView(this);
        code.setText("Mã sinh viên: " + profile.id);
        code.setTextSize(14);
        code.setTextColor(android.graphics.Color.WHITE);
        code.setTextIsSelectable(true);
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(-2, -2);
        codeParams.topMargin = dp(2); who.addView(code, codeParams);
        who.addView(badge(profile.disabled), badgeParams());
        header.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(header);

        // One card for the contact details instead of one box per line.
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        FeatureUi.card(details);
        detailRow(details, "Email", value(profile.email), true);
        detailRow(details, "Điện thoại", value(profile.phone), true);
        detailRow(details, "Môn đang tham gia", String.valueOf(profile.courses.size()), false);
        content.addView(details);

        if (!profile.disabled) {
            Button edit = FeatureUi.button(content, "Chỉnh sửa thông tin");
            FeatureUi.primary(edit);
            edit.setOnClickListener(clicked -> { if (model.sameIdentity()) edit(profile); else finish(); });
        }
        if (getResources().getBoolean(R.bool.show_session_tools)) {
            if (!profile.disabled && profile.superAdmin) {
                if (new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) {
                    button(getString(R.string.student_account_title), () ->
                            startActivity(StudentAccountActivity.intent(this, studentId)));
                } else {
                    TextView note = FeatureUi.text(content, getString(R.string.feature_student_account_online));
                    FeatureUi.explain(note);
                }
            }
        }
    }

    private TextView badge(boolean disabled) {
        TextView badge = new TextView(this);
        badge.setText(disabled ? "Đã vô hiệu hóa" : "Đang hoạt động");
        badge.setTextSize(12);
        badge.setTypeface(null, android.graphics.Typeface.BOLD);
        int tone = androidx.core.content.ContextCompat.getColor(this,
                disabled ? R.color.colorTextSecondary : R.color.colorPrimaryDark);
        badge.setTextColor(tone);
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(dp(12));
        pill.setColor(getColor(R.color.home_surface));
        badge.setBackground(pill);
        badge.setPadding(dp(10), dp(3), dp(10), dp(3));
        return badge;
    }

    private LinearLayout.LayoutParams badgeParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = dp(8);
        return params;
    }

    /** A small grey label over its value; thin divider below unless it is the last row. */
    private void detailRow(LinearLayout parent, String label, String value, boolean divider) {
        TextView title = new TextView(this);
        title.setText(label);
        title.setTextSize(12);
        title.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.colorTextSecondary));
        parent.addView(title);
        TextView body = new TextView(this);
        body.setText(value);
        body.setTextSize(16);
        body.setTextColor(androidx.core.content.ContextCompat.getColor(this, R.color.colorTextPrimary));
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
        bodyParams.topMargin = dp(2);
        parent.addView(body, bodyParams);
        if (!divider) return;
        View line = new View(this);
        line.setBackgroundColor(androidx.core.graphics.ColorUtils.setAlphaComponent(
                androidx.core.content.ContextCompat.getColor(this, R.color.colorTextSecondary), 40));
        LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, dp(1));
        lineParams.topMargin = dp(12); lineParams.bottomMargin = dp(12);
        parent.addView(line, lineParams);
    }

    private void edit(StudentDetailRepository.Profile profile) {
        if (profile.superAdmin) { openEditor(null); return; }
        if (profile.courses.isEmpty()) return;
        String[] labels = new String[profile.courses.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = profile.courses.get(i).toString();
        new AlertDialog.Builder(this).setTitle("Chọn môn phụ trách")
                .setItems(labels, (dialog, index) -> openEditor(profile.courses.get(index).id))
                .setNegativeButton(android.R.string.cancel, null).show();
    }

    private void openEditor(String subjectId) {
        Intent intent = new Intent(this, AddStudentActivity.class).putExtra("student_id", studentId);
        if (subjectId != null) intent.putExtra("subject_id", subjectId);
        startActivity(intent);
    }

    private void courses(StudentDetailRepository.Profile profile) {
        text("Môn học đang tham gia", true);
        if (profile.courses.isEmpty()) text("Chưa có môn học trong phạm vi xem.", false);
        for (StudentDetailRepository.Course course : profile.courses) {
            text(course.toString(), true);
            text("Giảng viên: " + value(course.teacher) + "\nLịch học: " + value(course.schedule), false);
            if (!profile.disabled) button("Gỡ khỏi môn học", () -> new AlertDialog.Builder(this)
                    .setTitle("Gỡ khỏi " + course.id + "?")
                    .setMessage("Chỉ gỡ ghi danh. Hồ sơ và lịch sử điểm danh đã lưu được giữ nguyên.")
                    .setPositiveButton("Gỡ ghi danh", (dialog, which) -> model.changeMembership(course.id, false))
                    .setNegativeButton(android.R.string.cancel, null).show());
        }
        if (!profile.disabled && !profile.availableCourses.isEmpty()) {
            button("Thêm vào môn học", () -> {
                String[] labels = new String[profile.availableCourses.size()];
                for (int i = 0; i < labels.length; i++) labels[i] = profile.availableCourses.get(i).toString();
                new AlertDialog.Builder(this).setTitle("Chọn môn học")
                        .setItems(labels, (dialog, index) -> model.changeMembership(profile.availableCourses.get(index).id, true))
                        .setNegativeButton(android.R.string.cancel, null).show();
            });
        }
    }

    private void attendance(StudentDetailRepository.Profile profile) {
        LinkedHashMap<String, String> courses = new LinkedHashMap<>();
        courses.put("", "Tất cả môn học");
        for (StudentDetailRepository.Course course : profile.courses) courses.put(course.id, course.toString());
        for (StudentDetailRepository.Checkin row : profile.history) courses.put(row.courseId, row.courseId + " · " + row.courseName);
        if (getResources().getBoolean(R.bool.show_session_tools)) {
            text("Báo cáo buổi học", true);
            if (!new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) {
                text("Báo cáo buổi học cần chế độ máy chủ. Vui lòng đăng nhập máy chủ để xem kết quả theo buổi.", false);
            } else {
                DatabaseHelper helper = DatabaseHelper.getInstance(this);
                for (java.util.Map.Entry<String, String> course : courses.entrySet()) {
                    if (!course.getKey().isEmpty() && AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, course.getKey())) {
                        button("Báo cáo buổi học · " + course.getValue(), () -> openSessionReport(course.getKey()));
                    }
                }
                if (courses.size() == 1) text("Chưa có môn học trong phạm vi xem.", false);
                List<StudentDetailRepository.Course> lookup = new ArrayList<>();
                for (StudentDetailRepository.Course course : profile.reportCourses) {
                    if (!courses.containsKey(course.id)
                            && AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, course.id)) lookup.add(course);
                }
                if (!lookup.isEmpty()) {
                    text(getString(R.string.student_detail_session_lookup_notice), false);
                    button(getString(R.string.student_detail_session_lookup), () -> {
                    if (!model.sameIdentity() || !AccessPolicy.matchesIntentEmail(getIntent())) return;
                    String[] labels = new String[lookup.size()];
                    for (int i = 0; i < labels.length; i++) labels[i] = lookup.get(i).toString();
                    new AlertDialog.Builder(this).setTitle(R.string.student_detail_session_lookup)
                            .setItems(labels, (dialog, index) -> openSessionReport(lookup.get(index).id))
                            .setNegativeButton(android.R.string.cancel, null).show();
                    });
                }
            }
        }
        text("Lịch sử điểm danh", true);
        text(getString(R.string.student_detail_legacy_attendance), false);
        List<String> ids = new ArrayList<>(courses.keySet());
        Spinner filter = new Spinner(this);
        ArrayAdapter<String> choices = new ArrayAdapter<>(this, R.layout.item_instructor_selected,
                new ArrayList<>(courses.values()));
        choices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        filter.setAdapter(choices);
        int selected = ids.indexOf(courseFilter);
        if (selected < 0) { courseFilter = ""; selected = 0; }
        filter.setSelection(selected);
        filter.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (!courseFilter.equals(ids.get(position))) { courseFilter = ids.get(position); historyPage = 0; render(); }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        content.addView(filter);
        button("Từ ngày: " + (fromDate.isEmpty() ? "Tất cả" : fromDate), () -> pickDate(true));
        button("Đến ngày: " + (toDate.isEmpty() ? "Tất cả" : toDate), () -> pickDate(false));
        if (!fromDate.isEmpty() || !toDate.isEmpty()) button("Xóa bộ lọc ngày", () -> {
            fromDate = ""; toDate = ""; historyPage = 0; render();
        });
        List<StudentDetailRepository.Checkin> visible = new ArrayList<>();
        for (StudentDetailRepository.Checkin row : profile.history) {
            String date = DatabaseHelper.dateKey(row.date);
            if (!courseFilter.isEmpty() && !courseFilter.equals(row.courseId)) continue;
            if (!fromDate.isEmpty() && (date == null || date.compareTo(DatabaseHelper.dateKey(fromDate)) < 0)) continue;
            if (!toDate.isEmpty() && (date == null || date.compareTo(DatabaseHelper.dateKey(toDate)) > 0)) continue;
            visible.add(row);
        }
        text("Đã ghi nhận: " + visible.size() + " lượt điểm danh", true);
        if (visible.isEmpty()) { text("Chưa có kết quả trong khoảng đã chọn.", false); return; }
        int pages = (visible.size() + HISTORY_PAGE_SIZE - 1) / HISTORY_PAGE_SIZE;
        historyPage = Math.max(0, Math.min(historyPage, pages - 1));
        int start = historyPage * HISTORY_PAGE_SIZE;
        for (int i = start; i < Math.min(start + HISTORY_PAGE_SIZE, visible.size()); i++) {
            StudentDetailRepository.Checkin row = visible.get(i);
            text(row.courseId + " · " + row.courseName, true);
            text(value(row.date) + "  ·  " + value(row.time), false);
        }
        text("Trang " + (historyPage + 1) + "/" + pages, false);
        if (historyPage > 0) button("Trang trước", () -> { historyPage--; render(); });
        if (historyPage + 1 < pages) button("Trang sau", () -> { historyPage++; render(); });
    }

    private void openSessionReport(String subjectId) {
        DatabaseHelper helper = DatabaseHelper.getInstance(this);
        if (!model.sameIdentity() || !AccessPolicy.matchesIntentEmail(getIntent())
                || !new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()
                || !AccessPolicy.can(helper, AccessPolicy.Action.ATTENDANCE, subjectId)) return;
        try (android.database.Cursor subject = helper.getSubjectById(subjectId)) {
            if (subject == null || !subject.moveToFirst()) {
                Toast.makeText(this, "Môn học không còn khả dụng. Vui lòng tải lại hồ sơ.", Toast.LENGTH_LONG).show();
                return;
            }
        }
        startActivity(AttendanceSessionActivity.reportIntent(this, subjectId).putExtra("report_student", studentId));
    }

    private void pickDate(boolean from) {
        Calendar calendar = Calendar.getInstance();
        new DatePickerDialog(this, (view, year, month, day) -> {
            String selected = String.format(Locale.ROOT, "%02d/%02d/%04d", day, month + 1, year);
            String start = from ? selected : fromDate, end = from ? toDate : selected;
            if (!start.isEmpty() && !end.isEmpty() && DatabaseHelper.dateKey(start).compareTo(DatabaseHelper.dateKey(end)) > 0) {
                Toast.makeText(this, "Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.", Toast.LENGTH_LONG).show(); return;
            }
            fromDate = start; toDate = end; historyPage = 0; render();
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show();
    }



    private void text(String label, boolean heading) {
        TextView view = new TextView(this);
        view.setText(label); FeatureUi.body(view);
        view.setTextIsSelectable(true);
        FeatureUi.card(view);
        if (heading) FeatureUi.heading(view);
        content.addView(view);
    }
    private void button(String label, Runnable action) {
        Button view = FeatureUi.button(content, label);
        view.setOnClickListener(clicked -> { if (model.sameIdentity()) action.run(); else finish(); });
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private static String value(String value) { return value == null || value.trim().isEmpty() ? "Chưa cập nhật" : value; }
}
