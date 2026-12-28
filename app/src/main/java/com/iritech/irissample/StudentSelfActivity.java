package com.iritech.irissample;

import android.content.Context;
import android.content.DialogInterface;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.util.AttributeSet;
import android.util.Patterns;
import android.view.inputmethod.InputMethodManager;
import android.widget.ProgressBar;
import androidx.core.widget.TextViewCompat;
import java.text.SimpleDateFormat;
import java.util.Collections;
import android.content.Intent;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.SwitchCompat;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;
import retrofit2.Retrofit;
import retrofit2.converter.gson.GsonConverterFactory;

/** Màn hình của sinh viên: chỉ dữ liệu của chính mình, đọc thẳng từ máy chủ, không dùng dữ liệu của giảng viên trên máy. */
public class StudentSelfActivity extends AppCompatActivity {
    private static final int SCAN_QR = 203;
    private static final int HOME = 0, COURSES = 1, ME = 2;
    private static final int HOME_CLASSES = 5, HOME_CHECKINS = 3;
    private static final int NO_FORM = 0, CONTACT_FORM = 1, PASSWORD_FORM = 2, PROFILE = 3, HISTORY = 4;
    private static final int ALL = 0, IN_TERM = 1, TODAY = 2;
    private static final int MIN_PASSWORD = 6, MAX_PASSWORD = 128;

    private StudentSession session;
    private StudentFaceModel faces;
    private View faceRow;
    private StudentSelfApi api;
    private LinearLayout content;
    private View loading;
    private SwipeRefreshLayout refresh;
    private Toolbar toolbar;
    private TextView tvStudentNotificationBadge;
    private StudentFaceModel.State lastFaceState;
    private Call<?> pending;
    /** Các lượt đọc thêm, lỗi thì bỏ qua: trang vẫn dùng được khi thiếu chúng. */
    private final List<Call<?>> extras = new ArrayList<>();
    private boolean writing, passwordResultLost, stopped, openingScanner;
    private int page = HOME, form = NO_FORM, requestGeneration;
    private int coursesOffset, historyOffset, quick = ALL;
    /** Lịch sử của riêng một môn; null là mọi môn. */
    private String historySubject, historyName;
    private String courseQuery = "";
    private StudentSelfApi.CoursePage coursePage;
    private final Map<String, StudentSelfApi.Course> catalog = new java.util.LinkedHashMap<>();
    private View homeView;
    private final Runnable refreshHome = () -> {
        if (!isFinishing() && !isDestroyed() && !stopped && !openingScanner
                && homeView != null && page == HOME && form == NO_FORM && StudentSession.current(this) == session) {
            renderSchedule(homeView);
            scheduleHomeRefresh();
        }
    };
    private final Map<String, StudentSelfApi.CourseSummary> attendance = new HashMap<>();
    private String draftEmail, draftPhone;
    private EditText contactEmail, contactPhone;
    private final OnBackPressedCallback back = new OnBackPressedCallback(false) {
        @Override public void handleOnBackPressed() {
            // Đang gửi mà thoát ra thì người dùng không biết máy chủ đã lưu hay chưa.
            if (writing) return;
            if (form == CONTACT_FORM) openForm(PROFILE);
            else open(form == NO_FORM ? HOME : page);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        tour.restore(state);
        session = StudentSession.current(this);
        if (session == null) { requireLogin(0); return; }
        setContentView(R.layout.activity_student_self);
        content = findViewById(R.id.studentSelfContent);
        loading = findViewById(R.id.studentSelfLoading);
        toolbar = findViewById(R.id.studentSelfToolbar);
        tvStudentNotificationBadge = findViewById(R.id.tvStudentNotificationBadge);
        View btnStudentNotif = findViewById(R.id.btnStudentNotifications);
        if (btnStudentNotif != null) {
            btnStudentNotif.setOnClickListener(v -> openStudentNotifications());
        }
        updateStudentNotificationBadge();
        refresh = findViewById(R.id.studentSelfRefresh);
        refresh.setColorSchemeResources(R.color.colorPrimaryDark);
        refresh.setProgressBackgroundColorSchemeResource(R.color.colorCard);
        refresh.setOnRefreshListener(() -> { refresh.setRefreshing(false); load(); });
        toolbar.setNavigationOnClickListener(v -> getOnBackPressedDispatcher().onBackPressed());
        getOnBackPressedDispatcher().addCallback(this, back);
        findViewById(R.id.studentNavHome).setOnClickListener(v -> open(HOME));
        findViewById(R.id.studentNavCourses).setOnClickListener(v -> open(COURSES));
        findViewById(R.id.studentNavMe).setOnClickListener(v -> open(ME));
        api = createApi(session);
        faces = new androidx.lifecycle.ViewModelProvider(this).get(StudentFaceModel.class);
        faces.attach(session);
        faces.state.observe(this, status -> {
            if (StudentSession.current(this) != session) {
                requireLogin(R.string.student_self_expired);
                return;
            }
            if (faceRow != null) showFace(status);
            recordStudentFaceNotification(status);
            if (faces.error != null) {
                AppNotice.makeText(this, faces.error, Toast.LENGTH_LONG).show();
                faces.error = null;
            }
        });
        if (state != null) {
            page = Math.max(HOME, Math.min(ME, state.getInt("page", HOME)));
            form = state.getInt("form", NO_FORM);
            coursesOffset = Math.max(0, state.getInt("offset_courses", 0));
            historyOffset = Math.max(0, state.getInt("offset_history", 0));
            historySubject = state.getString("history_subject");
            historyName = state.getString("history_name");
            courseQuery = state.getString("course_query", "");
            quick = state.getInt("course_quick", ALL);
            passwordResultLost = state.getBoolean("password_pending");
            draftEmail = state.getString("contact_email");
            draftPhone = state.getString("contact_phone");
        }
        load();
    }

    protected StudentSelfApi createApi(StudentSession session) {
        return new Retrofit.Builder().baseUrl(session.server).client(session.client)
                .addConverterFactory(GsonConverterFactory.create()).build().create(StudentSelfApi.class);
    }

    @Override protected void onResume() {
        super.onResume();
        openingScanner = false;
        if (session != null && !isFinishing() && StudentSession.current(this) != session) {
            requireLogin(R.string.student_self_expired);
        } else if (session != null && !isFinishing()) {
            if (stopped && page == HOME && form == NO_FORM) {
                load(); // "Đang học", "Hôm nay" có thể đã cũ sau khi app nằm nền.
            }
            if (homeView != null && page == HOME && form == NO_FORM) scheduleHomeRefresh();
            startStudentRealtimeNotificationPolling();
        }
        stopped = false;
    }

    @Override protected void onPause() {
        if (content != null) content.removeCallbacks(refreshHome);
        stopStudentRealtimeNotificationPolling();
        super.onPause();
    }

    @Override protected void onStop() { stopped = true; super.onStop(); }

    private void open(int target) {
        page = target;
        form = NO_FORM;
        draftEmail = null; draftPhone = null;
        load();
    }

    /** Đọc lại trang đang xem; phản hồi của lượt đọc trước bị bỏ qua. */
    private void load() {
        if (StudentSession.current(this) != session) { requireLogin(R.string.student_self_expired); return; }
        content.removeCallbacks(refreshHome);
        cancelCalls();
        int generation = ++requestGeneration;
        FeatureUi.markActiveNav(this, page == HOME ? R.id.studentNavHome
                        : page == COURSES ? R.id.studentNavCourses : R.id.studentNavMe,
                R.id.studentNavHome, R.id.studentNavCourses, R.id.studentNavMe);
        chrome();
        clearContent();
        if (form == PASSWORD_FORM || form == NO_FORM && page == ME) {
            loading.setVisibility(View.GONE);
            if (form == PASSWORD_FORM) passwordForm(); else me();
            return;
        }
        loading.setVisibility(View.VISIBLE);
        if (form == HISTORY) {
            start(api.history(historyOffset, historySubject), generation, body -> {
                if (body == null || body.items == null) throw new IllegalStateException();
                history(body);
            });
        } else if (form != NO_FORM) {
            start(api.profile(), generation, body -> {
                if (body == null || body.student == null || !session.studentId.equals(body.student.student_id)) {
                    throw new IllegalStateException();
                }
                if (form == CONTACT_FORM) contactForm(body.student); else profile(body.student);
            });
        } else {
            catalog.clear();
            loadCourses(0, generation, null);
        }
    }

    private void loadCourses(int offset, int generation, StudentSelfApi.CoursePage selected) {
        start(api.courses(offset), generation, body -> {
            if (body == null || body.items == null) throw new IllegalStateException();
            int before = catalog.size();
            for (StudentSelfApi.Course item : body.items) {
                if (item != null && !blank(item.subject_id) && !catalog.containsKey(item.subject_id)) {
                    catalog.put(item.subject_id, item);
                }
            }
            StudentSelfApi.CoursePage visible = selected == null || offset == coursesOffset ? body : selected;
            if (body.has_more) {
                if (body.limit <= 0 || before == catalog.size() || offset > Integer.MAX_VALUE - body.limit)
                    throw new IllegalStateException();
                loading.setVisibility(View.VISIBLE);
                loadCourses(offset + body.limit, generation, visible);
                return;
            }
            if (page == HOME) {
                body.items = new ArrayList<>(catalog.values());
                body.total = body.items.size();
                home(body, generation);
                scheduleHomeRefresh();
            } else {
                if (coursesOffset > offset) coursesOffset = 0;
                courses(visible, generation);
            }
        });
    }

    private void scheduleHomeRefresh() {
        content.removeCallbacks(refreshHome);
        if (getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED))
            content.postDelayed(refreshHome, 60000L - Math.floorMod(now(), 60000L));
    }

    private void chrome() {
        boolean inForm = this.form != 0;
        this.back.setEnabled(inForm || this.page != 0);
        this.toolbar.setNavigationIcon(inForm ? ContextCompat.getDrawable(this, R.drawable.ic_modern_back_dark) : null);
        this.toolbar.setTitle(form == CONTACT_FORM ? R.string.student_self_edit_contact : (form == PASSWORD_FORM ? R.string.student_self_change_password : (form == PROFILE ? R.string.row_openprofile : (form == HISTORY ? R.string.row_history : R.string.modern_brand))));
        boolean ink = !inForm && this.page != 1;
        FeatureUi.inkHeader(this, this.toolbar, ink);
        padContent(!ink);
        findViewById(R.id.studentSelfScroll).setBackgroundColor(color(ink ? R.color.iris_ink : R.color.colorBackground));
        ((ProgressBar)this.loading).setIndeterminateTintList(ColorStateList.valueOf(color(ink ? R.color.iris_glow : R.color.colorPrimary)));
        refresh.setEnabled(form != CONTACT_FORM && form != PASSWORD_FORM);
        findViewById(R.id.studentSelfNav).setVisibility(inForm ? View.GONE : View.VISIBLE);
        if (form == PASSWORD_FORM) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_SECURE);
        }

    }

    private void padContent(boolean gutter) {
        int space = gutter ? getResources().getDimensionPixelSize(R.dimen.ui_gutter) : 0;
        this.content.setPadding(space, space, space, space);
    }

    private int color(int id) {
        return ContextCompat.getColor(this, id);
    }

    private void clearContent() {
        homeView = null;
        faceRow = null;
        this.contactEmail = null;
        this.contactPhone = null;
        View focused = this.content.findFocus();
        if (focused != null) {
            hideKeyboard(focused);
        }

        this.content.removeAllViews();
        findViewById(R.id.studentSelfScroll).scrollTo(0, 0);
    }

    private void hideKeyboard(View field) {
        field.clearFocus();
        ((InputMethodManager)getSystemService(Context.INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(field.getWindowToken(), 0);
    }

    private void home(StudentSelfApi.CoursePage body, int generation) {
        View home = LayoutInflater.from(this).inflate(R.layout.view_student_home, this.content, false);
        set(home, R.id.studentHomeGreeting, getString(R.string.hello_user, new Object[]{blank(this.session.fullName) ? getString(R.string.student_role) : this.session.fullName.trim()}));
        set(home, R.id.studentHomeCourses, body.total != null && body.total >= body.items.size()
                ? body.total.toString() : body.items.size() + (body.has_more ? "+" : ""));
        home.findViewById(R.id.studentHomeCoursesCard).setOnClickListener((v) -> {
            this.coursesOffset = 0;
            open(COURSES);
        });
        home.findViewById(R.id.studentHomePresentCard).setOnClickListener((v) -> openHistory(null, null));
        homeView = home;
        renderSchedule(home);
        this.content.addView(home);
        extra(this.api.summary(), generation, (summary) -> {
            if (summary.items != null && this.session.studentId.equals(summary.student_id)) {
                int total = 0;
                boolean known = false;
                boolean missing = false;

                for (StudentSelfApi.CourseSummary item : summary.items) {
                    if (item != null && item.present_count != null) {
                        total += item.present_count;
                        known = true;
                    } else {
                        missing = true;
                    }
                }

                if (known) {
                    set(home, R.id.studentHomePresent, total + (missing ? "+" : ""));
                }

            }
        });
        extra(this.api.history(0, null), generation, (history) -> {
            if (history.items != null && !history.items.isEmpty()) {
                LinearLayout recent = (LinearLayout)home.findViewById(R.id.studentHomeRecent);

                for (int i = 0; i < history.items.size() && i < 3; ++i) {
                    checkin(recent, (StudentSelfApi.History)history.items.get(i), false);
                }

                home.findViewById(R.id.studentHomeRecentTitle).setVisibility(recent.getChildCount() == 0 ? View.GONE : View.VISIBLE);
            }
        });
    }

    private void renderSchedule(View home) {
        Map<String, StudentSelfApi.Course> byId = new HashMap<>();
        List<SmartSchedulePlanner.Course> schedule = new ArrayList<>();

        for (StudentSelfApi.Course course : catalog.values()) {
            if (course != null && !blank(course.subject_id)) {
                byId.put(course.subject_id, course);
                schedule.add(new SmartSchedulePlanner.Course(course.subject_id, blank(course.subject_name) ? course.subject_id : course.subject_name, course.time_slot, course.semester_start_date, course.semester_end_date));
            }
        }

        long now = now();
        List<SmartSchedulePlanner.Occurrence> classes = SmartSchedulePlanner.upcoming(schedule, now, 7);
        TextView title = (TextView)home.findViewById(R.id.homeClass);
        IrisRing ring = (IrisRing)home.findViewById(R.id.homeRing);
        home.findViewById(R.id.homePhase).setVisibility(View.VISIBLE);
        home.findViewById(R.id.homeTime).setVisibility(View.VISIBLE);
        if (classes.isEmpty()) {
            home.findViewById(R.id.homePhase).setVisibility(View.GONE);
            home.findViewById(R.id.homeTime).setVisibility(View.GONE);
            ring.show(0, 0, "", "");
            title.setTextSize(18.0F);
            title.setText(R.string.student_home_empty);
        } else {
            SmartSchedulePlanner.Occurrence first = (SmartSchedulePlanner.Occurrence)classes.get(0);
            boolean ongoing = first.ongoing(now);
            if (ongoing) {
                long left = (first.end - now + 60000L - 1L) / 60000L;
                ring.show(40, (int)(40L * (now - first.start) / (first.end - first.start)), String.valueOf(left), getString(R.string.student_ring_left));
            } else {
                ring.show(40, 0, hour(first.start), dayName(first.start, now));
            }

            String teacher = ((StudentSelfApi.Course)byId.get(first.course.id)).instructor_name;
            set(home, R.id.homePhase, getString(ongoing ? R.string.home_now : R.string.home_next));
            title.setText(first.course.name);
            set(home, R.id.homeTime, dayName(first.start, now) + ", " + hours(first) + " • " + SchedulePanel.remaining(ongoing ? first.end - now : first.start - now, ongoing) + (blank(teacher) ? "" : "\n" + teacher.trim()));
        }

        boolean inClass = !classes.isEmpty() && ((SmartSchedulePlanner.Occurrence)classes.get(0)).ongoing(now);
        Runnable showCourses = () -> {
            this.coursesOffset = 0;
            open(COURSES);
        };
        String coursesLabel = getString(R.string.student_home_action);
        set(home, R.id.homeAction, inClass ? QrScanActivity.TITLE : coursesLabel);
        home.findViewById(R.id.studentHomeBanner).setOnClickListener((v) -> {
            if (inClass) {
                scan();
            } else {
                showCourses.run();
            }

        });
        View scanRow = home.findViewById(R.id.studentHomeScan);
        if (inClass) {
            scanRow.setVisibility(View.GONE);
        } else {
            scanRow.setVisibility(View.VISIBLE);
            bindRow(scanRow, R.drawable.ic_student_qr, QrScanActivity.TITLE, "Mã QR và khuôn mặt", this::scan);
        }
        View more = home.findViewById(R.id.studentHomeOpenCourses);
        if (inClass) {
            more.setVisibility(View.VISIBLE);
            bindRow(more, R.drawable.ic_home_calendar, coursesLabel, "Lịch học và chuyên cần", showCourses);
        } else {
            more.setVisibility(View.GONE);
        }

        LinearLayout week = (LinearLayout)home.findViewById(R.id.studentHomeWeek);

        week.removeAllViews();
        for (int i = 1; i < classes.size() && i <= 5; ++i) {
            SmartSchedulePlanner.Occurrence item = (SmartSchedulePlanner.Occurrence)classes.get(i);
            row(week, R.drawable.ic_home_calendar, item.course.name, dayName(item.start, now) + " • " + hours(item), null);
        }

        home.findViewById(R.id.studentHomeWeekTitle).setVisibility(week.getChildCount() == 0 ? View.GONE : View.VISIBLE);
    }

    private void scan() {
        if (!this.openingScanner) {
            if (StudentSession.current(this) != this.session) {
                requireLogin(R.string.student_self_expired);
            } else {
                this.openingScanner = true;
                startActivityForResult((new Intent(this, QrScanActivity.class)).putExtra(FaceCaptureActivity.EXTRA_QR_IDENTITY, this.session.qrIdentity), SCAN_QR);
            }
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == StudentFaceModel.CAPTURE && faces != null) {
            faces.captured(this, result, data);
        } else if (request == SCAN_QR && result == StudentFaceModel.OPEN_FACE && session != null) {
            open(ME);
            if (faceRow != null) faceRow.post(() -> {
                if (faceRow != null) faceRow.requestRectangleOnScreen(
                        new android.graphics.Rect(0, 0, faceRow.getWidth(), faceRow.getHeight()));
            });
        } else if (request == SCAN_QR && result == RESULT_OK) {
            this.stopped = true;
        }

    }

    protected long now() {
        return System.currentTimeMillis();
    }

    private String dayName(long time, long now) {
        Calendar day = Calendar.getInstance(SmartSchedulePlanner.ZONE, Locale.ROOT);
        day.setTimeInMillis(now);
        int today = day.get(6);
        int year = day.get(1);
        day.add(5, 1);
        int tomorrow = day.get(6);
        int tomorrowYear = day.get(1);
        day.setTimeInMillis(time);
        int value = day.get(6);
        if (value == today && day.get(1) == year) {
            return getString(R.string.student_home_today);
        } else if (value == tomorrow && day.get(1) == tomorrowYear) {
            return getString(R.string.student_home_tomorrow);
        } else {
            int weekday = day.get(7);
            return (weekday == 1 ? "Chủ nhật" : "Thứ " + weekday) + String.format(Locale.ROOT, ", %02d/%02d", day.get(5), day.get(2) + 1);
        }
    }

    private static String hours(SmartSchedulePlanner.Occurrence item) {
        return hour(item.start) + " – " + hour(item.end);
    }

    private static String hour(long time) {
        SimpleDateFormat format = new SimpleDateFormat("HH:mm", Locale.ROOT);
        format.setTimeZone(SmartSchedulePlanner.ZONE);
        return format.format(time);
    }

    private void courses(StudentSelfApi.CoursePage body, int generation) {
        this.coursePage = body;
        attendance.clear();
        if (body.items.isEmpty()) {
            FeatureUi.text(this.content, getString(R.string.student_self_empty));
        } else {
            View view = LayoutInflater.from(this).inflate(R.layout.view_student_courses, this.content, false);
            this.content.addView(view);
            EditText search = (EditText)view.findViewById(R.id.studentCourseSearch);
            search.setText(this.courseQuery);
            search.setOnEditorActionListener((field, action, event) -> {
                hideKeyboard(field);
                return true;
            });
            search.addTextChangedListener(new TextWatcher() {
                public void beforeTextChanged(CharSequence text, int start, int count, int after) {
                }

                public void onTextChanged(CharSequence text, int start, int before, int count) {
                    StudentSelfActivity.this.courseQuery = text.toString();
                    StudentSelfActivity.this.showCourses();
                }

                public void afterTextChanged(Editable text) {
                }
            });
            showCourses();
            extra(this.api.summary(), generation, (summary) -> {
                if (summary.items != null && this.session.studentId.equals(summary.student_id)) {
                    for (StudentSelfApi.CourseSummary item : summary.items) {
                        if (item != null && !blank(item.subject_id) && item.present_count != null) {
                            attendance.put(item.subject_id, item);
                        }
                    }

                    showCourses();
                }
            });
        }

        int firstControl = content.getChildCount();
        pages(this.coursesOffset, body.limit, body.has_more, (offset) -> this.coursesOffset = offset);
        for (int i = firstControl; i < content.getChildCount(); i++) content.getChildAt(i).setTag("coursePaging");
        updateCoursePaging();
    }

    private void updateCoursePaging() {
        for (int i = 0; i < content.getChildCount(); i++) {
            View child = content.getChildAt(i);
            if ("coursePaging".equals(child.getTag()))
                child.setVisibility(quick == ALL && courseQuery.trim().isEmpty() ? View.VISIBLE : View.GONE);
        }
    }

    private boolean onCurrentPage(String id) {
        for (StudentSelfApi.Course item : coursePage.items)
            if (item != null && id.equals(item.subject_id)) return true;
        return false;
    }

    private void showCourses() {
        updateCoursePaging();
        LinearLayout list = (LinearLayout)this.content.findViewById(R.id.studentCourseList);
        if (list != null && this.coursePage != null) {
            list.removeAllViews();
            long now = now();
            String query = this.courseQuery.trim().toLowerCase(Locale.ROOT);
            int[] counts = new int[3];

            for (StudentSelfApi.Course course : catalog.values()) {
                if (course != null && !blank(course.subject_id)) {
                    String name = blank(course.subject_name) ? course.subject_id : course.subject_name;
                    if ((name + " " + course.subject_id).toLowerCase(Locale.ROOT).contains(query)) {
                        boolean term = SmartSchedulePlanner.inSemester(course.semester_start_date, course.semester_end_date, now);
                        SmartSchedulePlanner.Occurrence today = classToday(course, now);
                        counts[ALL]++;
                        if (term) {
                            counts[IN_TERM]++;
                        }

                        if (today != null) {
                            counts[TODAY]++;
                        }

                        if (quick == ALL && (!query.isEmpty() || onCurrentPage(course.subject_id))
                                || quick == IN_TERM && term || quick == TODAY && today != null) {
                            list.addView(courseCard(list, course, name, today != null && now >= today.start - 900000L && now < today.end));
                        }
                    }
                }
            }

            if (list.getChildCount() == 0) {
                FeatureUi.text(list, getString(R.string.student_course_none));
            }

            ((FilterChips)this.content.findViewById(R.id.studentCourseChips)).show(new String[]{getString(R.string.student_course_all, new Object[]{counts[0]}), getString(R.string.student_course_term, new Object[]{counts[1]}), getString(R.string.student_course_today, new Object[]{counts[2]})}, this.quick, (index) -> {
                this.quick = index;
                showCourses();
            });
        }
    }

    private View courseCard(LinearLayout list, StudentSelfApi.Course course, String name, boolean now) {
        View card = LayoutInflater.from(this).inflate(R.layout.item_student_course, list, false);

        for (int line : new int[]{R.id.studentCourseTime, R.id.studentCourseTeacher, R.id.studentCourseDates}) {
            smallIcon((TextView)card.findViewById(line));
        }

        set(card, R.id.studentCourseId, course.credits == null ? course.subject_id
                : course.subject_id + " · " + course.credits + " tín chỉ");
        set(card, R.id.studentCourseName, name);
        set(card, R.id.studentCourseTime, now ? getString(R.string.student_course_now, new Object[]{course.time_slot}) : course.time_slot);
        set(card, R.id.studentCourseTeacher, course.instructor_name);
        set(card, R.id.studentCourseDates, !blank(course.semester_start_date) && !blank(course.semester_end_date) ? day(course.semester_start_date) + " – " + day(course.semester_end_date) : null);
        StudentSelfApi.CourseSummary summary = attendance.get(course.subject_id);
        Integer count = summary == null ? null : summary.present_count;
        String label = count == null ? null : getString(R.string.student_self_present_count, count);
        Double rate = summary == null ? null : summary.attendance_rate;
        boolean hasRate = rate != null && rate >= 0 && rate <= 1;
        if (count != null && (hasRate || summary.excused_count != null)) {
            if (summary.absent_count != null) label += " · Vắng " + summary.absent_count + " buổi";
            if (summary.excused_count != null && summary.excused_count > 0) {
                label += " · Có phép " + summary.excused_count + " buổi";
                if (summary.absence_rate != null)
                    label += String.format(new Locale("vi", "VN"), " · Vắng không phép %.1f%%", summary.absence_rate * 100);
            }
            if (hasRate) label += String.format(new Locale("vi", "VN"), " · Có mặt %.1f%%", rate * 100);
        }
        set(card, R.id.studentCoursePresent, label);
        IrisRing ring = (IrisRing)card.findViewById(R.id.studentCourseRing);
        if (count == null) {
            ring.show(0, 0, "–", "");
        } else {
            ring.show(24, hasRate ? (int) Math.round(rate * 24) : 0, String.valueOf(count), "");
            ring.setContentDescription(count + " " + getString(R.string.student_ring_sessions));
        }

        inkHead(card, ring, course.subject_id, now);
        if (!blank(course.description)) {
            LinearLayout details = (LinearLayout) card.findViewById(R.id.studentCourseName).getParent();
            TextView description = new TextView(this);
            description.setText(course.description.trim());
            description.setTextColor(card.<TextView>findViewById(R.id.studentCourseName).getCurrentTextColor());
            description.setTextSize(14);
            description.setPadding(0, FeatureUi.dp(this, 6), 0, 0);
            details.addView(description);
        }
        card.findViewById(R.id.studentCourseHistory).setOnClickListener((v) -> openHistory(course.subject_id, name));
        return card;
    }

    private void inkHead(View card, IrisRing ring, String subjectId, boolean now) {
        int ink = CourseTone.forSubject(subjectId).paint(card.findViewById(R.id.studentCourseHead), ring);
        card.findViewById(R.id.studentCourseDivider).setVisibility(View.GONE);
        ((TextView)card.findViewById(R.id.studentCourseId)).setTextColor(ink);
        ((TextView)card.findViewById(R.id.studentCourseName)).setTextColor(ink);
        ((TextView)card.findViewById(R.id.studentCoursePresent)).setTextColor(ink);
        if (now) {
            ((TextView)card.findViewById(R.id.studentCourseTime)).setTypeface(null, Typeface.BOLD);
        }

        for (int id : new int[]{R.id.studentCourseTime, R.id.studentCourseTeacher, R.id.studentCourseDates}) {
            TextView line = (TextView)card.findViewById(id);
            line.setTextColor(ink);
            TextViewCompat.setCompoundDrawableTintList(line, ColorStateList.valueOf(ink));
        }

    }

    private SmartSchedulePlanner.Occurrence classToday(StudentSelfApi.Course course, long now) {
        Calendar midnight = Calendar.getInstance(SmartSchedulePlanner.ZONE, Locale.ROOT);
        midnight.setTimeInMillis(now);
        midnight.set(11, 0);
        midnight.set(12, 0);
        midnight.set(13, 0);
        midnight.set(14, 0);

        for (SmartSchedulePlanner.Occurrence item : SmartSchedulePlanner.upcoming(Collections.singletonList(new SmartSchedulePlanner.Course(course.subject_id, course.subject_id, course.time_slot, course.semester_start_date, course.semester_end_date)), midnight.getTimeInMillis(), 1)) {
            if (item.start >= midnight.getTimeInMillis()) {
                return item;
            }
        }

        return null;
    }

    private void openHistory(String subjectId, String name) {
        this.historySubject = subjectId;
        this.historyName = name;
        this.historyOffset = 0;
        openForm(HISTORY);
    }

    private void history(StudentSelfApi.HistoryPage body) {
        if (this.historyName != null) {
            TextView title = FeatureUi.text(this.content, this.historyName);
            FeatureUi.heading(title);
            ((LinearLayout.LayoutParams)title.getLayoutParams()).topMargin = 0;
        }

        int before = this.content.getChildCount();

        for (StudentSelfApi.History item : body.items) {
            checkin(this.content, item, this.historySubject != null);
        }

        if (this.content.getChildCount() == before) {
            FeatureUi.text(this.content, getString(R.string.self_empty_history));
        }

        pages(this.historyOffset, body.limit, body.has_more, (offset) -> this.historyOffset = offset);
    }

    private void checkin(LinearLayout parent, StudentSelfApi.History item, boolean oneSubject) {
        if (item != null) {
            String date = day(item.checkin_date);
            if (oneSubject) {
                row(parent, R.drawable.ic_modern_check, value(date), item.checkin_time, null);
            } else {
                row(parent, R.drawable.ic_modern_check, blank(item.subject_name) ? value(item.subject_id) : item.subject_name, value(date) + (blank(item.checkin_time) ? "" : " • " + item.checkin_time), null);
            }
        }
    }

    /** Dòng giống mục Tôi của giảng viên; không có thao tác thì bỏ mũi tên. */
    private void row(LinearLayout parent, int icon, String title, String hint, Runnable action) {
        View row = LayoutInflater.from(this).inflate(R.layout.item_student_row, parent, false);
        bindRow(row, icon, title, hint, action);
        parent.addView(row);
    }

    private void bindRow(View row, int icon, String title, String hint, Runnable action) {
        row.<ImageView>findViewById(R.id.studentRowIcon).setImageResource(icon);
        set(row, R.id.studentRowTitle, title);
        set(row, R.id.studentRowHint, hint);
        row.findViewById(R.id.studentRowChevron).setVisibility(action == null ? View.GONE : View.VISIBLE);
        row.setOnClickListener(action == null ? null : v -> action.run());
        row.setClickable(action != null);
        row.setFocusable(action != null);
    }

    // ==================== TÔI ====================

    private void me() {
        View me = LayoutInflater.from(this).inflate(R.layout.view_student_me, this.content, false);
        // The shared student row keeps its divider outside the account tab.
        android.util.TypedValue ripple = new android.util.TypedValue();
        if (me.getContext().getTheme().resolveAttribute(androidx.appcompat.R.attr.selectableItemBackground, ripple, true)) {
            for (int id : new int[]{R.id.studentMeProfile, R.id.studentMePassword, R.id.studentMeHistory}) {
                me.findViewById(id).setBackgroundResource(ripple.resourceId);
            }
        }
        String name = blank(this.session.fullName) ? getString(R.string.student_role) : this.session.fullName.trim();
        ((IrisRing)me.findViewById(R.id.personRing)).show(40, 40, IrisRing.initials(name), "");
        set(me, R.id.personName, name);
        set(me, R.id.personRole, getString(R.string.student_me_role, new Object[]{this.session.studentId}));
        bindRow(me.findViewById(R.id.studentMeProfile), R.drawable.ic_command_account, getString(R.string.row_openprofile), getString(R.string.student_me_profile_hint), () -> openForm(PROFILE));
        bindRow(me.findViewById(R.id.studentMePassword), R.drawable.ic_modern_shield, getString(R.string.student_self_change_password), getString(R.string.student_me_password_hint), () -> openForm(PASSWORD_FORM));
        bindRow(me.findViewById(R.id.studentMeHistory), R.drawable.ic_modern_check, getString(R.string.row_history), getString(R.string.student_me_history_hint), () -> openHistory(null, null));
        View history = me.findViewById(R.id.studentMeHistory);
        LinearLayout study = (LinearLayout) history.getParent();
        faceRow = LayoutInflater.from(this).inflate(R.layout.item_student_row, study, false);
        if (ripple.resourceId != 0) faceRow.setBackgroundResource(ripple.resourceId);
        faceRow.setTag("student-face");
        study.addView(faceRow, study.indexOfChild(history));
        StudentFaceModel.State status = faces.state.getValue();
        showFace(status == null ? StudentFaceModel.State.LOADING : status);
        refreshFace(faces);
        me.findViewById(R.id.openGuide).setOnClickListener(v -> RoleGuide.show(this, "STUDENT", () -> offerTour(true)));
        SwitchCompat dark = me.findViewById(R.id.studentMeDark);
        dark.setSaveEnabled(false);
        dark.setChecked(IrisApplication.isDarkModeEnabled(this));
        dark.setOnCheckedChangeListener((button, enabled) -> IrisApplication.setDarkModeEnabled(this, enabled));
        me.findViewById(R.id.studentSelfLogout).setOnClickListener((v) -> askLogout());
        ((TextView)me.findViewById(R.id.studentMeVersion)).setText(getString(R.string.student_me_version, new Object[]{BuildConfig.VERSION_NAME}));
        this.content.addView(me);
    }

    void refreshFace(StudentFaceModel model) {
        model.refresh(this);
    }

    private void showFace(StudentFaceModel.State status) {
        Runnable action = null;
        if (status == StudentFaceModel.State.ERROR) action = () -> {
            if (StudentSession.current(this) != session) requireLogin(R.string.student_self_expired);
            else refreshFace(faces);
        };
        if (status == StudentFaceModel.State.MISSING) action = this::captureFace;
        if (status == StudentFaceModel.State.PENDING) action = () ->
                new AlertDialog.Builder(this).setTitle("Gửi lại ảnh?")
                        .setMessage("Ảnh mới sẽ thay thế ảnh đang chờ giảng viên duyệt. Yêu cầu chờ duyệt tối đa 24 giờ.")
                        .setNegativeButton(android.R.string.cancel, null)
                        .setPositiveButton("Chụp lại", (dialog, which) -> captureFace()).show();
        bindRow(faceRow, R.drawable.ic_command_account, StudentFaceModel.TITLE,
                status == StudentFaceModel.State.MISSING && faces.needsUpdate ? "Cần cập nhật ảnh khuôn mặt" : status.label,
                action);
        TextView title = faceRow.findViewById(R.id.studentRowTitle);
        title.setMaxLines(1);
        TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(title, 12, 16, 1,
                android.util.TypedValue.COMPLEX_UNIT_DIP);
    }

    private void captureFace() {
        if (StudentSession.current(this) != session) {
            requireLogin(R.string.student_self_expired);
            return;
        }
        Intent capture = faces.capture(this);
        if (capture != null) startActivityForResult(capture, StudentFaceModel.CAPTURE);
    }

    private void profile(StudentSelfApi.Profile profile) {
        LinearLayout header = new LinearLayout(this);
        header.setGravity(16);
        FeatureUi.card(header);
        header.setBackgroundResource(R.drawable.home_banner);
        IrisRing avatar = new IrisRing(this, null);
        avatar.setOnInk(true);
        avatar.show(40, 40, IrisRing.initials(profile.full_name), "");
        int gap = FeatureUi.dp(this, 16);
        int size = FeatureUi.dp(this, 80);
        ((LinearLayout.LayoutParams)header.getLayoutParams()).bottomMargin = gap;
        LinearLayout.LayoutParams avatarParams = new LinearLayout.LayoutParams(size, size);
        avatarParams.setMarginEnd(gap);
        header.addView(avatar, avatarParams);
        LinearLayout who = new LinearLayout(this);
        who.setOrientation(LinearLayout.VERTICAL);
        bannerLine(who, value(profile.full_name), 20, true);
        bannerLine(who, getString(R.string.student_self_code, new Object[]{profile.student_id}), 14, false);
        if (!blank(profile.class_name)) {
            bannerLine(who, getString(R.string.student_self_class, new Object[]{profile.class_name.trim()}), 14, false);
        }

        header.addView(who, new LinearLayout.LayoutParams(0, -2, 1.0F));
        this.content.addView(header);
        LinearLayout details = new LinearLayout(this);
        details.setOrientation(LinearLayout.VERTICAL);
        FeatureUi.card(details);
        ((LinearLayout.LayoutParams)details.getLayoutParams()).bottomMargin = gap;
        detail(details, R.string.student_self_login_email, profile.login_email);
        detail(details, R.string.student_self_contact_email, profile.email);
        detail(details, R.string.student_self_contact_phone, profile.phone);
        this.content.addView(details);
        Button edit = button(R.string.student_self_edit_contact, () -> openForm(CONTACT_FORM));
        FeatureUi.primary(edit);
    }

    private void bannerLine(LinearLayout parent, String text, int size, boolean bold) {
        TextView line = new TextView(this);
        line.setText(text);
        line.setTextSize((float)size);
        line.setTextColor(color(R.color.iris_on_ink));
        if (bold) {
            line.setTypeface(null, Typeface.BOLD);
        }

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = parent.getChildCount() == 0 ? 0 : FeatureUi.dp(this, 8);
        parent.addView(line, params);
    }

    private void detail(LinearLayout parent, int label, String text) {
        if (parent.getChildCount() > 0) {
            View line = new View(this);
            line.setBackgroundColor(ContextCompat.getColor(this, R.color.colorDivider));
            LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, FeatureUi.dp(this, 1));
            lineParams.topMargin = lineParams.bottomMargin = FeatureUi.dp(this, 12);
            parent.addView(line, lineParams);
        }

        TextView title = new TextView(this);
        title.setText(label);
        title.setTextSize(12.0F);
        title.setTextColor(ContextCompat.getColor(this, R.color.colorTextSecondary));
        parent.addView(title);
        TextView body = new TextView(this);
        body.setText(value(text));
        body.setTextSize(16.0F);
        body.setTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary));
        body.setTextIsSelectable(true);
        LinearLayout.LayoutParams bodyParams = new LinearLayout.LayoutParams(-1, -2);
        bodyParams.topMargin = FeatureUi.dp(this, 8);
        parent.addView(body, bodyParams);
    }

    private void askLogout() {
        (new AlertDialog.Builder(this)).setTitle(R.string.student_self_logout).setMessage(R.string.student_self_logout_ask).setPositiveButton(R.string.student_self_logout, (dialog, which) -> {
            StudentSession.signOut();
            requireLogin(0);
        }).setNegativeButton(android.R.string.cancel, (DialogInterface.OnClickListener)null).show();
    }

    private void openForm(int target) {
        this.draftEmail = null;
        this.draftPhone = null;
        this.form = target;
        load();
    }

    private void contactForm(StudentSelfApi.Profile profile) {
        FeatureUi.text(this.content, getString(R.string.student_self_contact_help));
        this.contactEmail = field(R.id.studentContactEmail, R.string.student_self_contact_email, 33);
        this.contactEmail.setText(this.draftEmail == null ? profile.email : this.draftEmail);
        this.contactPhone = field(R.id.studentContactPhone, R.string.student_self_contact_phone, 3);
        this.contactPhone.setText(this.draftPhone == null ? profile.phone : this.draftPhone);
        TextView message = message();
        Button save = button(R.string.student_self_save_contact, null);
        FeatureUi.primary(save);
        EditText emailField = this.contactEmail;
        EditText phoneField = this.contactPhone;
        save.setOnClickListener((v) -> {
            if (currentRequest(this.requestGeneration)) {
                String email = emailField.getText().toString().trim();
                String phone = phoneField.getText().toString().trim();
                if (email.length() <= 255 && phone.length() <= 50 && (email.isEmpty() || Patterns.EMAIL_ADDRESS.matcher(email).matches())) {
                    enable(false, save, emailField, phoneField);
                    message.setText(R.string.student_self_contact_saving);
                    write(this.api.updateContact(new StudentSelfApi.Contact(email, phone)), (code, body) -> {
                        boolean saved = code >= 200 && code < 300 && body != null && body.student != null && this.session.studentId.equals(body.student.student_id);
                        if (saved) {
                            openForm(PROFILE);
                        } else {
                            enable(true, save, emailField, phoneField);
                            message.setText(R.string.student_self_contact_failed);
                        }
                    });
                } else {
                    message.setText(R.string.student_self_contact_invalid);
                }
            }
        });
    }

    private void passwordForm() {
        EditText old = secret(R.id.studentPasswordOld, R.string.student_self_password_old);
        EditText fresh = secret(R.id.studentPasswordNew, R.string.student_self_password_new);
        EditText again = secret(R.id.studentPasswordConfirm, R.string.student_self_password_confirm);
        CheckBox show = new CheckBox(this);
        show.setText(R.string.student_self_password_show);
        show.setTextSize(15.0F);
        show.setTextColor(ContextCompat.getColor(this, R.color.colorTextSecondary));
        show.setMinHeight(getResources().getDimensionPixelSize(R.dimen.ui_touch_target));
        show.setSaveEnabled(false);
        show.setOnCheckedChangeListener((box, checked) -> {
            for (EditText field : new EditText[]{old, fresh, again}) {
                field.setInputType(1 | (checked ? 144 : 128));
                field.setSelection(field.length());
            }

        });
        LinearLayout.LayoutParams showParams = new LinearLayout.LayoutParams(-1, -2);
        showParams.bottomMargin = getResources().getDimensionPixelSize(R.dimen.ui_spacing_md);
        this.content.addView(show, showParams);
        TextView message = message();
        if (this.passwordResultLost) {
            message.setText(R.string.student_self_password_unknown);
        }

        this.passwordResultLost = false;
        Button save = button(R.string.student_self_password_save, null);
        save.setId(R.id.studentPasswordSave);
        FeatureUi.primary(save);
        save.setOnClickListener((v) -> {
            if (currentRequest(this.requestGeneration)) {
                String oldText = old.getText().toString();
                String newText = fresh.getText().toString();
                if (!oldText.isEmpty() && newText.length() >= 6 && newText.length() <= 128 && newText.equals(newText.trim())) {
                    if (!newText.equals(again.getText().toString())) {
                        message.setText(R.string.student_self_password_mismatch);
                    } else if (newText.equals(oldText)) {
                        message.setText(R.string.student_self_password_same);
                    } else {
                        for (EditText field : new EditText[]{old, fresh, again}) {
                            field.setText("");
                        }

                        enable(false, save, old, fresh, again);
                        message.setText(R.string.student_self_contact_saving);
                        write(this.api.changePassword(new StudentSelfApi.Passwords(oldText, newText)), (code, body) -> {
                            if (code >= 200 && code < 300) {
                                StudentSession.clear();
                                requireLogin(R.string.student_self_password_saved);
                            } else {
                                enable(true, save, old, fresh, again);
                                message.setText(code != 0 && code != 502 && code != 504 ? (code == 400 ? R.string.student_self_password_wrong : (code != 404 && code != 405 ? R.string.student_self_password_failed : R.string.student_self_password_unsupported)) : R.string.student_self_password_unknown);
                            }
                        });
                    }
                } else {
                    message.setText(R.string.student_self_password_short);
                }
            }
        });
    }

    private EditText secret(int id, int label) {
        EditText field = field(id, label, InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        field.setSaveEnabled(false);
        return field;
    }

    // ==================== DÙNG CHUNG ====================

    private interface Render<T> { void show(T body); }
    private interface Written<T> { void done(int code, T body); }

    private <T> void start(Call<T> call, int generation, Render<T> render) {
        pending = call;
        call.enqueue(new Callback<T>() {
            @Override public void onResponse(@NonNull Call<T> request, @NonNull Response<T> response) {
                if (!currentRequest(generation) || ended(response.code())) return;
                loading.setVisibility(View.GONE);
                if (!response.isSuccessful()) { error(); return; }
                try { render.show(response.body()); } catch (RuntimeException invalidResponse) { error(); }
            }
            @Override public void onFailure(@NonNull Call<T> request, @NonNull Throwable ignored) {
                if (!currentRequest(generation)) return;
                loading.setVisibility(View.GONE);
                error();
            }
        });
    }

    private <T> void extra(Call<T> call, int generation, Render<T> render) {
        extras.add(call);
        call.enqueue(new Callback<T>() {
            @Override public void onResponse(@NonNull Call<T> request, @NonNull Response<T> response) {
                if (!currentRequest(generation) || !response.isSuccessful() || response.body() == null) return;
                try { render.show(response.body()); } catch (RuntimeException damagedRow) { /* Phần thêm hỏng thì bỏ qua. */ }
            }
            @Override public void onFailure(@NonNull Call<T> request, @NonNull Throwable ignored) { }
        });
    }

    /** Gửi thay đổi đúng một lần; lỗi mạng báo mã 0 để người dùng tự bấm lại. */
    private <T> void write(Call<T> call, Written<T> written) {
        cancelCalls();
        int generation = ++requestGeneration;
        writing = true;
        call.enqueue(new Callback<T>() {
            @Override public void onResponse(@NonNull Call<T> request, @NonNull Response<T> response) {
                writing = false;
                if (currentRequest(generation) && !ended(response.code())) written.done(response.code(), response.body());
            }
            @Override public void onFailure(@NonNull Call<T> request, @NonNull Throwable ignored) {
                writing = false;
                if (currentRequest(generation)) written.done(0, null);
            }
        });
    }

    private boolean currentRequest(int generation) {
        if (isFinishing() || isDestroyed() || generation != requestGeneration) return false;
        if (StudentSession.current(this) != session) { requireLogin(R.string.student_self_expired); return false; }
        return true;
    }

    private boolean ended(int code) {
        if (code != 401 && code != 403) return false;
        StudentSession.clear();
        requireLogin(R.string.student_self_expired);
        return true;
    }

    private void error() {
        clearContent();
        padContent(true);
        FeatureUi.text(this.content, getString(R.string.student_self_error));
        button(R.string.student_self_retry, this::load);
        if (page == HOME && form == NO_FORM) {
            row(this.content, R.drawable.ic_student_qr, QrScanActivity.TITLE, "Mã QR và khuôn mặt", this::scan);
        }

    }

    private interface Move { void to(int offset); }

    private void pages(int offset, int limit, boolean more, Move move) {
        Button previous = offset > 0 ? button(R.string.student_self_previous, () -> {
            move.to(Math.max(0, offset - Math.max(1, limit))); load();
        }) : null;
        Button next = more && limit > 0 ? button(R.string.student_self_next, () -> {
            move.to(offset + limit); load();
        }) : null;
        if (previous != null && next != null) FeatureUi.pair(content, previous, next);
    }

    private EditText field(int id, int label, int type) {
        TextView title = new TextView(this);
        title.setText(label);
        title.setLabelFor(id);
        FeatureUi.label(title);
        content.addView(title);
        EditText field = new EditText(this);
        field.setId(id);
        // Đặt một dòng trước: gọi sau thì Android bỏ mất phần che mật khẩu.
        field.setSingleLine(true);
        field.setInputType(type);
        FeatureUi.input(field);
        content.addView(field);
        return field;
    }

    private TextView message() {
        TextView message = FeatureUi.text(content, "");
        message.setId(R.id.studentSelfMessage);
        FeatureUi.status(message);
        return message;
    }

    private Button button(int label, Runnable action) {
        Button button = FeatureUi.button(content, getString(label));
        if (action != null) button.setOnClickListener(v -> action.run());
        return button;
    }

    private static void enable(boolean enabled, View... views) {
        for (View view : views) view.setEnabled(enabled);
    }

    /** Không có dữ liệu thì ẩn cả dòng thay vì để dấu gạch. */
    private static void set(View card, int id, String text) {
        TextView view = card.findViewById(id);
        view.setText(text);
        view.setVisibility(blank(text) ? View.GONE : View.VISIBLE);
    }

    /** Ba hình gốc khác cỡ nhau; đưa về cùng 14dp như thẻ môn của giảng viên để chữ thẳng hàng. */
    private void smallIcon(TextView line) {
        android.graphics.drawable.Drawable icon = line.getCompoundDrawablesRelative()[0];
        icon.setBounds(0, 0, FeatureUi.dp(this, 14), FeatureUi.dp(this, 14));
        line.setCompoundDrawablesRelative(icon, null, null, null);
    }

    private static boolean blank(String text) { return text == null || text.trim().isEmpty(); }
    private String value(String text) { return blank(text) ? getString(R.string.student_self_missing) : text.trim(); }

    /** Máy chủ có thể trả ngày kiểu 2026-12-26; app luôn hiện 26/12/2026. */
    private static String day(String date) {
        if (date == null || !date.matches("\\d{4}-\\d{2}-\\d{2}.*")) return date;
        return date.substring(8, 10) + "/" + date.substring(5, 7) + "/" + date.substring(0, 4);
    }

    private void cancelCalls() {
        if (pending != null) pending.cancel();
        for (Call<?> call : extras) call.cancel();
        extras.clear();
    }

    private static final long STUDENT_REALTIME_POLL_MS = 15_000L;
    private final android.os.Handler studentNotifHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable studentNotifPoller = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed() || session == null
                    || StudentSession.current(StudentSelfActivity.this) != session) return;
            if (faces != null) faces.refreshSilent(StudentSelfActivity.this);
            studentNotifHandler.postDelayed(this, STUDENT_REALTIME_POLL_MS);
        }
    };

    private void startStudentRealtimeNotificationPolling() {
        studentNotifHandler.removeCallbacks(studentNotifPoller);
        studentNotifHandler.postDelayed(studentNotifPoller, STUDENT_REALTIME_POLL_MS);
    }

    private void stopStudentRealtimeNotificationPolling() {
        studentNotifHandler.removeCallbacks(studentNotifPoller);
    }

    private String studentNotificationRecipient() {
        if (session == null) return "";
        return AppNotificationStore.recipientKey("STUDENT", session.studentId, session.server);
    }

    private void recordStudentFaceNotification(StudentFaceModel.State status) {
        if (session == null || status == null) return;
        StudentFaceModel.State prev = lastFaceState;
        lastFaceState = status;
        if (prev == null || prev == status) return;
        String title = null, body = null, key = null;
        if (prev == StudentFaceModel.State.PENDING && status == StudentFaceModel.State.REGISTERED) {
            title = "Khuôn mặt đã được duyệt";
            body = "Bạn đã có thể tham gia điểm danh bằng khuôn mặt.";
            key = "face_status:" + session.studentId + ":APPROVED:" + System.currentTimeMillis() / 60000L;
        } else if (prev == StudentFaceModel.State.PENDING && status == StudentFaceModel.State.MISSING) {
            title = "Yêu cầu khuôn mặt bị từ chối";
            body = "Hãy vào mục Khuôn mặt điểm danh để chụp và gửi lại.";
            key = "face_status:" + session.studentId + ":REJECTED:" + System.currentTimeMillis() / 60000L;
        } else if (status == StudentFaceModel.State.PENDING && prev == StudentFaceModel.State.SENDING) {
            title = "Đã gửi ảnh khuôn mặt";
            body = "Yêu cầu đang chờ giảng viên duyệt.";
            key = "face_status:" + session.studentId + ":PENDING:" + System.currentTimeMillis() / 60000L;
        }
        if (title != null && AppNotificationStore.recordIfNew(this, studentNotificationRecipient(),
                new AppNotificationStore.NotificationItem(key, AppNotificationStore.TYPE_FACE_STATUS,
                        title, body, null, System.currentTimeMillis(), false))) {
            updateStudentNotificationBadge();
            AppNotice.makeText(this, title + " — " + body, Toast.LENGTH_LONG).show();
        }
    }

    private void updateStudentNotificationBadge() {
        if (tvStudentNotificationBadge == null || isFinishing() || isDestroyed()) return;
        int unread = AppNotificationStore.unreadCount(this, studentNotificationRecipient());
        if (unread > 0) {
            tvStudentNotificationBadge.setText(unread > 99 ? "99+" : String.valueOf(unread));
            tvStudentNotificationBadge.setVisibility(View.VISIBLE);
        } else {
            tvStudentNotificationBadge.setVisibility(View.GONE);
        }
    }

    private void openStudentNotifications() {
        if (session == null || StudentSession.current(this) != session) {
            requireLogin(R.string.student_self_expired);
            return;
        }
        NotificationBellDialog.show(this, studentNotificationRecipient(), this::updateStudentNotificationBadge, item -> {
            if (isFinishing() || isDestroyed() || StudentSession.current(this) != session) return;
            open(ME);
        });
    }

    private void requireLogin(int reason) {
        if (isFinishing()) return;
        AppNotificationStore.cancelSystemNotifications(this);
        if (reason != 0) AppNotice.makeText(this, getString(reason), Toast.LENGTH_LONG).show();
        startActivity(new Intent(this, LoginActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }

    @Override protected void onSaveInstanceState(@NonNull Bundle state) {
        state.putInt("page", page);
        state.putInt("form", form);
        state.putBoolean("password_pending", writing && form == PASSWORD_FORM);
        state.putInt("offset_courses", coursesOffset);
        state.putInt("offset_history", historyOffset);
        state.putString("history_subject", historySubject);
        state.putString("history_name", historyName);
        state.putString("course_query", courseQuery);
        state.putInt("course_quick", quick);
        state.putString("contact_email", contactEmail == null ? draftEmail : contactEmail.getText().toString());
        state.putString("contact_phone", contactPhone == null ? draftPhone : contactPhone.getText().toString());
        tour.save(state);
        super.onSaveInstanceState(state);
    }

    private final RoleGuide.Tour tour = new RoleGuide.Tour();

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) offerTour(false);
    }

    private void offerTour(boolean replay) {
        if (session != null && form == NO_FORM && StudentSession.current(this) == session)
            tour.offer(this, "STUDENT", session.server, session.studentId, replay);
    }

    @Override protected void onDestroy() {
        tour.destroy();
        stopStudentRealtimeNotificationPolling();
        requestGeneration++;
        cancelCalls();
        super.onDestroy();
    }
}
