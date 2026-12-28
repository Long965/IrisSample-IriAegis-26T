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
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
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
            AppNotice.makeText(this, "Phiên làm việc đã thay đổi. Vui lòng mở lại hồ sơ.", Toast.LENGTH_LONG).show();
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
        if (state.accessEndedAfterWithdrawal && model.sameIdentity()) {
            AppNotice.makeText(this, "Đã hủy ghi danh. Bạn không còn quyền xem hồ sơ này.", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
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
        setBottomSpacing(header, R.dimen.ui_spacing_lg);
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
        name.setTextColor(getColor(R.color.iris_on_ink));
        name.setMaxLines(2); name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setTextIsSelectable(true);
        who.addView(name);
        TextView code = new TextView(this);
        code.setText("Mã sinh viên: " + profile.id);
        code.setTextSize(14);
        code.setTextColor(getColor(R.color.iris_on_ink));
        code.setTextIsSelectable(true);
        LinearLayout.LayoutParams codeParams = new LinearLayout.LayoutParams(-2, -2);
        codeParams.topMargin = spacing(R.dimen.ui_spacing_sm); who.addView(code, codeParams);
        who.addView(badge(profile.disabled), badgeParams());
        header.addView(who, new LinearLayout.LayoutParams(0, -2, 1));
        content.addView(header);

        // One card for the contact details instead of one box per line.
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        FeatureUi.card(details);
        setBottomSpacing(details, R.dimen.ui_spacing_lg);
        detailRow(details, "Email", value(profile.email), true);
        detailRow(details, "Điện thoại", value(profile.phone), true);
        detailRow(details, "Môn đang tham gia", String.valueOf(profile.courses.size()), false);
        content.addView(details);

        if (!profile.disabled) {
            Button edit = FeatureUi.button(content, "Chỉnh sửa thông tin");
            FeatureUi.primary(edit);
            edit.setOnClickListener(clicked -> { if (model.sameIdentity()) edit(profile); else finish(); });
            if (profile.superAdmin) {
                if (new AndroidSyncPrefs(this).isServerMode()) {
                    button(getString(R.string.student_account_title),
                            () -> startActivity(StudentAccountActivity.intent(this, studentId)));
                } else {
                    FeatureUi.explain(FeatureUi.text(content, getString(R.string.feature_student_account_online)));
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
        bodyParams.topMargin = spacing(R.dimen.ui_spacing_sm);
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
        if (profile.courses.isEmpty()) {
            AppNotice.makeText(this, "Chỉ sửa được sinh viên thuộc môn bạn phụ trách.", Toast.LENGTH_LONG).show();
            return;
        }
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
                    .setMessage(SubjectRemote.CONFIRM)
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
                if (!courseFilter.equals(ids.get(position))) { courseFilter = ids.get(position); historyPage = 0; applyFilterSheet(); }
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        showFilterRow(profile, filter);
        showSessionStrip(profile);
        List<StudentDetailRepository.Checkin> visible = new ArrayList<>();
        for (StudentDetailRepository.Checkin row : profile.history) {
            String date = DatabaseHelper.dateKey(row.date);
            if (!courseFilter.isEmpty() && !courseFilter.equals(row.courseId)) continue;
            if (!fromDate.isEmpty() && (date == null || date.compareTo(DatabaseHelper.dateKey(fromDate)) < 0)) continue;
            if (!toDate.isEmpty() && (date == null || date.compareTo(DatabaseHelper.dateKey(toDate)) > 0)) continue;
            visible.add(row);
        }
        text("Lịch sử điểm danh", true);
        if (!fromDate.isEmpty() || !toDate.isEmpty()) button("Xóa bộ lọc ngày", () -> {
            fromDate = ""; toDate = ""; historyPage = 0; render();
        });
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


    /** Môn đang xem + nút lọc; chọn môn và khoảng ngày nằm trong bảng từ dưới lên. */
    private void showFilterRow(StudentDetailRepository.Profile profile, Spinner courses) {
        LinearLayout row = new LinearLayout(this);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        TextView current = new TextView(this);
        String dates = fromDate.isEmpty() && toDate.isEmpty() ? "Mọi ngày"
                : (fromDate.isEmpty() ? "..." : fromDate) + " → " + (toDate.isEmpty() ? "nay" : toDate);
        current.setText(courses.getSelectedItem() + "\n" + dates);
        FeatureUi.body(current);
        row.addView(current, new LinearLayout.LayoutParams(0, -2, 1));
        android.widget.ImageButton open = new android.widget.ImageButton(this);
        open.setId(R.id.btnDetailFilters);
        open.setImageResource(R.drawable.ic_filter);
        open.setColorFilter(androidx.core.content.ContextCompat.getColor(this, R.color.colorPrimaryDark));
        open.setBackgroundResource(R.drawable.bg_filter_button);
        open.setContentDescription(getString(R.string.filter_open));
        open.setSelected(!courseFilter.isEmpty() || !fromDate.isEmpty() || !toDate.isEmpty());
        int size = spacing(R.dimen.ui_input_height);
        row.addView(open, new LinearLayout.LayoutParams(size, size));
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.bottomMargin = spacing(R.dimen.ui_spacing_md);
        content.addView(row, rowParams);

        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setVisibility(View.GONE);
        TextView label = new TextView(this);
        label.setText("Môn học");
        FeatureUi.label(label);
        panel.addView(label);
        FeatureUi.spinner(courses);
        panel.addView(courses);
        Button from = FeatureUi.button(panel, "Từ ngày: " + (fromDate.isEmpty() ? "Tất cả" : fromDate));
        Button to = FeatureUi.button(panel, "Đến ngày: " + (toDate.isEmpty() ? "Tất cả" : toDate));
        content.addView(panel);
        open.setOnClickListener(v -> {
            if (!model.sameIdentity()) { finish(); return; }
            filterSheet = FilterSheet.open(this, this, panel, () -> {
                courseFilter = ""; fromDate = ""; toDate = ""; historyPage = 0;
                applyFilterSheet();
            });
        });
        // Chọn ngày xong thì đóng bảng để thấy ngay kết quả.
        from.setOnClickListener(v -> pickDate(true));
        to.setOnClickListener(v -> pickDate(false));
    }

    private com.google.android.material.bottomsheet.BottomSheetDialog filterSheet;

    private void applyFilterSheet() {
        if (filterSheet != null) filterSheet.dismiss();
        filterSheet = null;
        content.post(this::render);
    }

    /** Mỗi ô là một buổi của môn: có mặt, vắng hoặc có phép. Chọn một môn mới có dải ô. */
    private void showSessionStrip(StudentDetailRepository.Profile profile) {
        for (StudentDetailRepository.Course course : profile.courses) {
            if (!courseFilter.isEmpty() && !courseFilter.equals(course.id)) continue;
            AttendanceSummary.Row row = profile.absences.get(course.id);
            if (row == null || row.total == 0) continue;
            SessionStrip.add(content, course.toString(), row, profile.sessionDays.get(course.id),
                    v -> AbsenceDialogs.absences(this, course.id, row, model::refresh));
        }
    }

    private void pickDate(boolean from) {
        Calendar calendar = Calendar.getInstance();
        new DatePickerDialog(this, (view, year, month, day) -> {
            String selected = String.format(Locale.ROOT, "%02d/%02d/%04d", day, month + 1, year);
            String start = from ? selected : fromDate, end = from ? toDate : selected;
            if (!start.isEmpty() && !end.isEmpty() && DatabaseHelper.dateKey(start).compareTo(DatabaseHelper.dateKey(end)) > 0) {
                AppNotice.makeText(this, "Ngày bắt đầu phải trước hoặc bằng ngày kết thúc.", Toast.LENGTH_LONG).show(); return;
            }
            fromDate = start; toDate = end; historyPage = 0; applyFilterSheet();
        }, calendar.get(Calendar.YEAR), calendar.get(Calendar.MONTH), calendar.get(Calendar.DAY_OF_MONTH)).show();
    }



    private void text(String label, boolean heading) {
        TextView view = new TextView(this);
        view.setText(label); FeatureUi.body(view);
        view.setTextIsSelectable(true);
        FeatureUi.card(view);
        if (heading) {
            FeatureUi.heading(view);
            // Include the preceding item's bottom margin in the 16dp group gap.
            int previousGap = content.getChildCount() == 0 ? 0
                    : ((LinearLayout.LayoutParams) content.getChildAt(content.getChildCount() - 1)
                            .getLayoutParams()).bottomMargin;
            ((LinearLayout.LayoutParams) view.getLayoutParams()).topMargin =
                    content.getChildCount() == 0 ? 0
                            : Math.max(0, spacing(R.dimen.ui_spacing_lg) - previousGap);
        }
        content.addView(view);
    }
    private void button(String label, Runnable action) {
        Button view = FeatureUi.button(content, label);
        view.setOnClickListener(clicked -> { if (model.sameIdentity()) action.run(); else finish(); });
    }
    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private int spacing(int resource) { return getResources().getDimensionPixelSize(resource); }
    private void setBottomSpacing(View view, int resource) {
        ((LinearLayout.LayoutParams) view.getLayoutParams()).bottomMargin = spacing(resource);
    }
    private static String value(String value) { return value == null || value.trim().isEmpty() ? "Chưa cập nhật" : value; }
}
