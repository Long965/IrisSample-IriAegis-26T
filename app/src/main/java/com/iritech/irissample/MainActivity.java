package com.iritech.irissample;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Build;
import android.os.Environment;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;
import android.database.sqlite.SQLiteDatabase;

/*import com.iritech.android.widget.alertdialog.BestImageDialog;
import com.iritech.android.widget.alertdialog.SettingDialog;
import com.iritech.android.widget.alertdialog.RegisterLicenseDialog;
import com.iritech.iris.CaptureActivity;
import com.iritech.iris.Constants;
import com.iritech.iris.LicenseInfo;
import com.iritech.iris.Utilities;
import com.iritech.iris.DeveloperSettings;
import com.iritech.mqel704.GemResult;
import com.iritech.mqel704.ImageData;
import com.iritech.mqel704.ImageFormat;
import com.iritech.mqel704.ImageKind;*/

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.simple.parser.JSONParser;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.biometric.BiometricPrompt;
import androidx.biometric.BiometricManager;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.fragment.app.FragmentActivity;

import java.util.concurrent.Executor;

public class MainActivity extends AppCompatActivity {

    private static final int PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE = 1;
    private static final int PERMISSIONS_REQUEST_CAMERA = 2;
    private static final int PERMISSIONS_READ_PHONE_STATE = 3;
    private static final int PERMISSIONS_ACCESS_NETWORK_STATE = 4;
    private static final int REQUEST_IRIS_PERMISSIONS = 5;
    private static final int REQUEST_ADMIN_DEVICE_CREDENTIAL = 6;
    private static final String STATE_ADMIN_CREDENTIAL_PENDING = "admin_device_credential_pending";

    private enum MenuActionState { IDLE, AUTHENTICATING_ADMIN, NAVIGATING }

    private MenuActionState menuActionState = MenuActionState.IDLE;
    private boolean navigationDepartureObserved;
    private boolean adminDeviceCredentialPending;
    private int adminAuthGeneration;
    private int selectedTab;

    private Intent pendingIrisIntent;
    private int pendingRequestCode;

    String enrollImgPath = (Environment.getExternalStorageDirectory().toString() + File.separator
            + "iritech" + File.separator + "enroll");
    String verifyImgPath = (Environment.getExternalStorageDirectory().toString() + File.separator
            + "iritech" + File.separator + "verify");
    String mUserId;
    private int REQUEST_CODE_IDENTIFY = 1111;
    private int REQUEST_CODE_CAPTURE = 1112;
    private int REQUEST_CODE_ENROLL = 1113;
    private int REQUEST_CODE_VERIFY = 1114;
    private int REQUEST_CODE_UNENROLL = 1115;
    private EditText editUserId;

    private int mResultCode;
    private String mAction;
    private int mRequestCode;

    Button btnMonHoc;
    Button btnQuanLyAdmin;
    androidx.cardview.widget.CardView cardMonHoc;
    androidx.cardview.widget.CardView cardQuanLyAdmin;
    androidx.cardview.widget.CardView cardMockCheckin;
    androidx.cardview.widget.CardView cardSinhVien;

    private DatabaseHelper dbHelper;
    private DashboardViewModel dashboard;
    private SchedulePanel schedulePanel;
    private final HomeFaceReviewTracker faceReviewTracker = new HomeFaceReviewTracker();
    private View cardDuyetKhuonMat;
    private TextView homeFaceReviewHint;
    private View openFaceReview;
    private TextView meFaceReviewHint;
    private TextView tvNotificationBadge;
    private android.widget.ImageView imgNotificationBell;

    private String currentUserEmail;
    private String currentUserRole;
    private String currentUserName;

    private static class Subject {
        String id;
        String name;
        Subject(String id, String name) {
            this.id = id;
            this.name = name;
        }
    }

    private static class StudentAttendance {
        String studentId;
        String fullName;
        String attendanceStatus;
        StudentAttendance(String studentId, String fullName, String attendanceStatus) {
            this.studentId = studentId;
            this.fullName = fullName;
            this.attendanceStatus = attendanceStatus;
        }
        @Override
        public String toString() {
            return studentId + " - " + fullName + " - " +
                    (attendanceStatus != null ? attendanceStatus : "Chưa điểm danh");
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        tour.restore(savedInstanceState);
        setContentView(R.layout.activity_main);
        for (int heading : new int[]{R.id.homeScope, R.id.homeQuick}) {
            androidx.core.view.ViewCompat.setAccessibilityHeading(findViewById(heading), true);
        }

        //CaptureActivity.setUSBActivity(this);
        dbHelper = DatabaseHelper.getInstance(this);

        currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        currentUserRole  = getIntent().getStringExtra("USER_ROLE");
        currentUserName  = getIntent().getStringExtra("USER_NAME");
        if (!AccessPolicy.matchesIntentEmail(getIntent())
                || !AccessPolicy.require(this, dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)) return;
        currentUserEmail = AccessPolicy.email();
        currentUserRole = dbHelper.getAdminRole(currentUserEmail);
        findViewById(R.id.navHome).setOnClickListener(v -> showTab(0));
        findViewById(R.id.navCourses).setOnClickListener(v -> showTab(1));
        findViewById(R.id.navMe).setOnClickListener(v -> showTab(2));
        findViewById(R.id.openProfile).setOnClickListener(v -> menuAction(R.id.action_profile));
        findViewById(R.id.openBackup).setOnClickListener(v -> menuAction(R.id.action_backup_restore));
        findViewById(R.id.openServer).setOnClickListener(v -> menuAction(R.id.action_settings));
        logoutTask = new androidx.lifecycle.ViewModelProvider(this).get(LogoutTask.class);
        logoutTask.stage.observe(this, this::showLogoutStage);
        findViewById(R.id.openLogout).setOnClickListener(v -> menuAction(R.id.action_logout));
        androidx.appcompat.widget.SwitchCompat darkModeSwitch =
                findViewById(R.id.switchDarkMode);
        darkModeSwitch.setChecked(IrisApplication.isDarkModeEnabled(this));
        darkModeSwitch.setOnCheckedChangeListener((button, enabled) ->
                IrisApplication.setDarkModeEnabled(this, enabled));

        if (getSupportFragmentManager().findFragmentByTag("subjects_tab") == null) {
            getSupportFragmentManager().beginTransaction()
                    .add(R.id.tabCourses, new SubjectListFragment(), "subjects_tab")
                    .commitNow();
        }
        getOnBackPressedDispatcher().addCallback(this, meBack);
        int initialTab = savedInstanceState != null
                ? savedInstanceState.getInt("selected_tab",
                        savedInstanceState.getBoolean("tab_me") ? 2 : 0)
                : AppShortcuts.COURSES.equals(getIntent().getStringExtra(AppShortcuts.EXTRA)) ? 1
                : (getIntent().getBooleanExtra("show_me", false) ? 2 : 0);
        showTab(initialTab);
        getIntent().putExtra("USER_EMAIL", currentUserEmail);
        getIntent().putExtra("USER_ROLE", currentUserRole);

        schedulePanel = new SchedulePanel(findViewById(R.id.smartScheduleContent), false, this::openMenuActivity);
        if (savedInstanceState == null && AppShortcuts.SCHEDULE.equals(getIntent().getStringExtra(AppShortcuts.EXTRA)))
            openMenuActivity(SmartScheduleActivity.intent(this));
        if (savedInstanceState == null && AppShortcuts.NEXT_CLASS.equals(getIntent().getStringExtra(AppShortcuts.EXTRA)))
            schedulePanel.openNextWhenReady();
        findViewById(R.id.openSchedule).setOnClickListener(v -> openMenuActivity(SmartScheduleActivity.intent(this)));
        findViewById(R.id.openGuide).setOnClickListener(v -> RoleGuide.show(this, currentUserRole, () -> offerTour(true)));
        findViewById(R.id.openSyncCenter).setOnClickListener(v -> openMenuActivity(SyncCenterActivity.intent(this)));


        dashboard = new androidx.lifecycle.ViewModelProvider(this).get(DashboardViewModel.class);
        dashboard.initialize(getApplicationContext());
        dashboard.state().observe(this, snapshot -> {
            TextView stats = findViewById(R.id.dashboardSummary);
            stats.setVisibility(snapshot == null ? View.GONE : View.VISIBLE);
            if (snapshot != null) {
                String text = snapshot.subjects + " môn đang diễn ra · " + snapshot.students + " SV đang học"
                        + (snapshot.global ? " / " + snapshot.totalStudents + " SV toàn trường" : "");
                if (snapshot.online) {
                    text += "\nDữ liệu trên máy · " + (snapshot.lastSync <= 0 ? "Chưa đồng bộ"
                            : "Đồng bộ lúc " + android.text.format.DateFormat.format("HH:mm dd/MM/yyyy", snapshot.lastSync));
                    if (snapshot.sessions == null) text += "\nChưa tải được thống kê phiên từ máy chủ";
                }
                stats.setText(text);
            }
            HomeAttention.show(this, findViewById(R.id.homeAttention), snapshot, this::openMenuActivity,
                    () -> dashboard.refresh());
        });

        if (savedInstanceState != null
                && savedInstanceState.getBoolean(STATE_ADMIN_CREDENTIAL_PENDING)) {
            adminDeviceCredentialPending = true;
            menuActionState = MenuActionState.AUTHENTICATING_ADMIN;
        }

        if (savedInstanceState == null || savedInstanceState.getBoolean("setup_prompt_open"))
            checkFirstLoginAndShowDialog();
        new Thread(() -> {
            try {
                dbHelper.hashPlaintextCheckinPasswords();
                // Membership changes require an explicit enrollment, including legacy inactive rows.
            } catch (RuntimeException failure) {
                Log.w("MainActivity", "Could not hash old check-in passwords", failure);
            }
        }, "hash-checkin-passwords").start();

        try {
            PackageInfo pInfo = this.getPackageManager().getPackageInfo(this.getPackageName(), 0);
            String version = pInfo.versionName;
            TextView tvVersion = findViewById(R.id.tv_version);
            tvVersion.setText("Phiên bản: " + version);
        } catch (PackageManager.NameNotFoundException e) {
            e.printStackTrace();
        }

        cardMonHoc      = findViewById(R.id.cardMonHoc);
        cardQuanLyAdmin = findViewById(R.id.cardQuanLyAdmin);
        cardMockCheckin = findViewById(R.id.cardMockCheckin);
        cardSinhVien    = findViewById(R.id.cardSinhVien);
        cardDuyetKhuonMat = findViewById(R.id.cardDuyetKhuonMat);
        homeFaceReviewHint = findViewById(R.id.homeFaceReviewHint);
        openFaceReview = findViewById(R.id.openFaceReview);
        meFaceReviewHint = findViewById(R.id.meFaceReviewHint);
        tvNotificationBadge = findViewById(R.id.tvNotificationBadge);
        imgNotificationBell = findViewById(R.id.imgNotificationBell);
        View.OnClickListener reviewClick = v -> HomeFaceReviewTracker.open(
                this, faceReviewTracker.latest(), this::openMenuActivity, this::refreshFaceReview);
        if (cardDuyetKhuonMat != null) cardDuyetKhuonMat.setOnClickListener(reviewClick);
        if (openFaceReview != null) openFaceReview.setOnClickListener(reviewClick);
        View btnNotifications = findViewById(R.id.btnNotifications);
        if (btnNotifications != null) {
            btnNotifications.setOnClickListener(v -> openNotifications());
        }

        btnMonHoc      = findViewById(R.id.btnMonHoc);
        btnQuanLyAdmin = findViewById(R.id.btnQuanLyAdmin);

        // Môn học
        cardMonHoc.setOnClickListener(v -> {
            if (AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)) showTab(1);
        });
        btnMonHoc.setOnClickListener(v -> showTab(1));

        // Mock Checkin
        showDemoCard();
        cardMockCheckin.setOnClickListener(v -> {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.DEMO, null)) return;
            Intent intent = new Intent(MainActivity.this, MockCheckinActivity.class);
            intent.putExtra("USER_EMAIL", currentUserEmail);
            openMenuActivity(intent);
        });

        findViewById(R.id.btnDemoData).setOnClickListener(v -> toggleDemoData());
        seedDemoDataOnce();
        showDemoButton();

        cardQuanLyAdmin.setOnClickListener(v -> authenticateDeviceLockForAdminManagement());
        bindManagement();

        // Mock Checkin Card - chỉ hiện khi Mock Mode bật
        //DeveloperSettings devSettings = new DeveloperSettings(this);
        //if (devSettings.isMockModeEnabled()) {
        //    cardMockCheckin.setVisibility(View.VISIBLE);
        //} else {
        //    cardMockCheckin.setVisibility(View.GONE);
        //}

        cardSinhVien.setOnClickListener(v -> {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_GLOBAL_VIEW, null)) return;
            Intent intent = new Intent(MainActivity.this, StudentListActivity.class);
            intent.putExtra("USER_EMAIL", currentUserEmail);
            intent.putExtra("USER_ROLE", currentUserRole);
            if (!"SUPER_ADMIN".equals(currentUserRole)) {
                intent.putExtra(StudentListActivity.EXTRA_QUICK_FILTER, StudentListActivity.QUICK_ACTIVE);
            }
            openMenuActivity(intent);
        });

        // Chỉ giữ sáng khi trang chủ đang hiện; wake lock cũ giữ cả khi đã rời app.
        getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        loadConfigs();

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);

        checkPermissions(this);
    }

    /** Chỉ có ở bản thử (debug) và khi chưa nối máy chủ. */
    private boolean demoAllowed() {
        return BuildConfig.DEBUG
                && !new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()
                && AccessPolicy.can(dbHelper, AccessPolicy.Action.DEMO, null);
    }

    /** Mở app lần đầu là có sẵn môn mẫu; đã xóa thì không tự tạo lại. */
    private void seedDemoDataOnce() {
        android.content.SharedPreferences prefs = getSharedPreferences("demo_data", MODE_PRIVATE);
        if (!demoAllowed() || prefs.getBoolean("seeded", false)) return;
        DemoData.create(dbHelper, dbHelper.getAdminIdByEmail(currentUserEmail));
        prefs.edit().putBoolean("seeded", true).apply();
    }

    private void showDemoCard() {
        int visibility = AccessPolicy.can(dbHelper, AccessPolicy.Action.DEMO, null) ? View.VISIBLE : View.GONE;
        cardMockCheckin.setVisibility(visibility);
        findViewById(R.id.titleDemo).setVisibility(visibility);
    }

    private void showDemoButton() {
        Button button = findViewById(R.id.btnDemoData);
        boolean visible = demoAllowed();
        button.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (visible) button.setText(DemoData.exists(dbHelper) ? "Xóa dữ liệu mẫu" : "Tạo dữ liệu mẫu");
    }

    private void toggleDemoData() {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.DEMO, null)) return;
        if (!DemoData.exists(dbHelper)) {
            boolean created = DemoData.create(dbHelper, dbHelper.getAdminIdByEmail(currentUserEmail));
            AppNotice.makeText(this, created
                    ? "Đã tạo \"Môn mẫu\" với 6 sinh viên. Vào Môn học để xem."
                    : "Mã môn " + DemoData.SUBJECT_ID + " đang được dùng.", Toast.LENGTH_LONG).show();
            showDemoButton();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Xóa dữ liệu mẫu")
                .setMessage("Xóa môn mẫu, sinh viên mẫu và các lượt điểm danh thử của chúng?")
                .setPositiveButton("Xóa", (dialog, which) -> {
                    DemoData.remove(dbHelper);
                    showDemoButton();
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private AlertDialog firstLoginPrompt;

    private void checkFirstLoginAndShowDialog() {
        if (dbHelper.isFirstLogin(currentUserEmail)) {
            String title, message;
            if ("SUPER_ADMIN".equals(currentUserRole)) {
                title   = "Chào mừng quản trị viên!";
                message = "Bạn đang đăng nhập lần đầu tiên.\n\n" +
                        "Vui lòng cập nhật Avatar của bạn ngay bây giờ để sử dụng đầy đủ tính năng của hệ thống.";
            } else {
                title   = "Chào mừng giảng viên!";
                message = "Bạn đang đăng nhập lần đầu tiên.\n\n" +
                        "Vui lòng thực hiện các bước sau:\n" +
                        "1. Cập nhật Avatar\n" +
                        "2. Đổi mật khẩu (mật khẩu do quản trị viên tạo)\n\n" +
                        "Để đảm bảo bảo mật và sử dụng đầy đủ tính năng.";
            }

            firstLoginPrompt = new AlertDialog.Builder(this)
                    .setTitle(title)
                    .setMessage(message)
                    .setCancelable(false)
                    .setPositiveButton("Cập nhật ngay", (dialog, which) -> {
                        Intent intent = new Intent(MainActivity.this, ProfileActivity.class);
                        intent.putExtra(ProfileActivity.IDENTITY, ExistingStudentEnrollmentRepository.identity(this));
                        intent.putExtra("USER_EMAIL", currentUserEmail);
                        intent.putExtra("IS_FIRST_LOGIN", true);
                        openMenuActivity(intent);
                    })
                    .setNegativeButton("Để sau", (dialog, which) -> dialog.dismiss())
                    .setIcon(android.R.drawable.ic_dialog_alert)
                    .show();
        }
    }

    private void checkAndRequestLicense() {
        /*DeveloperSettings devSettings = new DeveloperSettings(this);
        if (devSettings.isMockModeEnabled()) return;

        LicenseInfo licInfo = LicenseInfo.getInstance();
        if (!licInfo.isInitialized()) licInfo.initialize(this);

        if (!licInfo.isLicenseExisted()) {
            new AlertDialog.Builder(this)
                    .setTitle("Cấu hình License")
                    .setMessage("Để sử dụng tính năng nhận diện mống mắt, bạn cần nhập Customer ID và License ID.\n\n" +
                            "Bạn có thể:\n• Nhập ngay bây giờ\n• Hoặc bật Mock Mode (Dev) trong Settings để test không cần license")
                    .setCancelable(false)
                    .setPositiveButton("Nhập License", (dialog, which) ->
                            LicenseCheckHelper.showLicenseDialog(MainActivity.this))
                    .setNegativeButton("Bật Mock Mode", (dialog, which) -> {
                        new DeveloperSettings(MainActivity.this).setMockModeEnabled(true);
                        AppNotice.makeText(MainActivity.this,
                                "Đã bật Mock Mode - Không cần license để test",
                                Toast.LENGTH_LONG).show();
                        dialog.dismiss();
                    })
                    .setNeutralButton("Để sau", (dialog, which) -> {
                        AppNotice.makeText(MainActivity.this,
                                "Bạn có thể nhập License sau trong Settings",
                                Toast.LENGTH_LONG).show();
                        dialog.dismiss();
                    })
                    .setIcon(android.R.drawable.ic_dialog_info)
                    .show();
        }*/
    }

    /** Cập nhật lối tắt theo quyền thực tế của tài khoản. */
    private void bindManagement() {

        boolean global = "SUPER_ADMIN".equals(currentUserRole);
        cardQuanLyAdmin.setVisibility(global && AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null)
                ? View.VISIBLE : View.GONE);
        cardSinhVien.setVisibility(AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_GLOBAL_VIEW, null)
                ? View.VISIBLE : View.GONE);
        cardMonHoc.setVisibility(AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)
                ? View.VISIBLE : View.GONE);
        this.<TextView>findViewById(R.id.homeStudentsLabel).setText(global
                ? R.string.management_students_admin : R.string.management_students_teacher);
        this.<TextView>findViewById(R.id.homeStudents).setText(global
                ? R.string.management_students_admin_hint : R.string.management_students_teacher_hint);
        this.<TextView>findViewById(R.id.homeCoursesLabel).setText(global
                ? R.string.management_courses_admin : R.string.management_courses_teacher);
        this.<TextView>findViewById(R.id.homeCourses).setText(global
                ? R.string.management_courses_admin_hint : R.string.management_courses_teacher_hint);
    }

    void refreshDashboard() {
        if (dashboard != null) dashboard.refresh();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        if (intent.hasExtra("show_me")) showTab(intent.getBooleanExtra("show_me", false) ? 2 : 0);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing() || cardQuanLyAdmin == null || dbHelper == null
                || !AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)) {
            finish();
            return;
        }
        currentUserEmail = AccessPolicy.email();
        String previousRole = currentUserRole;
        currentUserRole = dbHelper.getAdminRole(currentUserEmail);
        TextView greeting = findViewById(R.id.homeGreeting);
        greeting.setText(android.text.TextUtils.isEmpty(currentUserName)
                ? getString("SUPER_ADMIN".equals(currentUserRole) ? R.string.hello_admin : R.string.hello_teacher)
                : getString(R.string.hello_user, currentUserName));
        String role = getString("SUPER_ADMIN".equals(currentUserRole) ? R.string.me_role_admin : R.string.me_role_teacher);
        boolean named = !android.text.TextUtils.isEmpty(currentUserName);
        this.<IrisRing>findViewById(R.id.personRing).show(40, 40, IrisRing.initials(named ? currentUserName : role), "");
        this.<TextView>findViewById(R.id.personName).setText(named ? currentUserName : role);
        TextView roleLine = findViewById(R.id.personRole);
        roleLine.setText(role);
        roleLine.setVisibility(named ? View.VISIBLE : View.GONE);
        getIntent().putExtra("USER_EMAIL", currentUserEmail);
        getIntent().putExtra("USER_ROLE", currentUserRole);
        if (!java.util.Objects.equals(previousRole, currentUserRole)) invalidateOptionsMenu();
        if (dashboard != null) dashboard.refresh();
        if (schedulePanel != null) schedulePanel.start();
        SmartScheduleReminders.refresh(this);
        NextClassWidget.signedIn(this, currentUserEmail);
        if (cardMockCheckin != null) showDemoCard();
        bindManagement();
        refreshFaceReview(false);
        updateNotificationBadge();
        startRealtimeNotificationPolling();
        // A credential result can launch Admin before this onResume runs. Only
        // unlock after actually leaving for a destination and coming back.
        if (menuActionState == MenuActionState.NAVIGATING && navigationDepartureObserved) {
            menuActionState = MenuActionState.IDLE;
            navigationDepartureObserved = false;
        }
        /*if (mResultCode == GemResult.IDDK_UVC_DEVICE_ACCESS_DENIED) {
            startCaptureActivity(mAction, mRequestCode);
        }*/
    }

    @Override
    protected void onPause() {
        stopRealtimeNotificationPolling();
        if (schedulePanel != null) schedulePanel.stop();
        if (menuActionState == MenuActionState.NAVIGATING) {
            navigationDepartureObserved = true;
        }
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        outState.putBoolean(STATE_ADMIN_CREDENTIAL_PENDING, adminDeviceCredentialPending);
        outState.putInt("selected_tab", selectedTab);
        outState.putBoolean("tab_me", selectedTab == 2);
        outState.putBoolean("setup_prompt_open", firstLoginPrompt != null && firstLoginPrompt.isShowing());
        tour.save(outState);
        super.onSaveInstanceState(outState);
    }

    private final androidx.activity.OnBackPressedCallback meBack =
            new androidx.activity.OnBackPressedCallback(false) {
                @Override public void handleOnBackPressed() { showTab(0); }
            };

    private void showTab(boolean me) {
        showTab(me ? 2 : 0);
    }

    private void showTab(int tab) {
        int nextTab = Math.max(0, Math.min(2, tab));
        if (nextTab != selectedTab) {
            View next = nextTab == 1 ? findViewById(R.id.tabCourses)
                    : nextTab == 2 ? findViewById(R.id.tabMe) : findViewById(R.id.tabHome);
            next.animate().cancel();
            next.setAlpha(0f);
            next.setVisibility(View.VISIBLE);
            next.animate().alpha(1f).setDuration(150L).start();
        }
        selectedTab = nextTab;
        View home = findViewById(R.id.tabHome);
        View courses = findViewById(R.id.tabCourses);
        View me = findViewById(R.id.tabMe);
        if (selectedTab != 0) hideTab(home);
        if (selectedTab != 1) hideTab(courses);
        if (selectedTab != 2) hideTab(me);
        int selectedNav = selectedTab == 1 ? R.id.navCourses
                : selectedTab == 2 ? R.id.navMe : R.id.navHome;
        FeatureUi.markActiveNav(this, selectedNav);
        FeatureUi.inkHeader(this, findViewById(R.id.toolbar), selectedTab != 1);
        if (imgNotificationBell != null) {
            androidx.core.widget.ImageViewCompat.setImageTintList(imgNotificationBell,
                    android.content.res.ColorStateList.valueOf(androidx.core.content.ContextCompat.getColor(
                            this, selectedTab != 1 ? R.color.iris_on_ink : R.color.home_ink)));
        }
        findViewById(R.id.openBackup).setVisibility(
                "SUPER_ADMIN".equals(currentUserRole) ? View.VISIBLE : View.GONE);
        meBack.setEnabled(selectedTab != 0);
    }

    private void hideTab(View tab) {
        tab.animate().cancel();
        tab.setAlpha(1f);
        tab.setVisibility(View.GONE);
    }

    private boolean canStartMenuAction() {
        return menuActionState == MenuActionState.IDLE && !isFinishing() && !isDestroyed();
    }

    private void openMenuActivity(Intent intent) {
        if (!canStartMenuAction()) return;
        menuActionState = MenuActionState.NAVIGATING;
        startMenuActivity(intent);
    }

    private void startMenuActivity(Intent intent) {
        navigationDepartureObserved = false;
        try {
            startActivity(intent);
        } catch (RuntimeException e) {
            menuActionState = MenuActionState.IDLE;
            throw e;
        }
    }

    private void loadConfigs() {
        JSONParser jsonParser = new JSONParser();
        try (FileReader reader = new FileReader("/sdcard/iritech/irissample.json")) {
            Object obj = jsonParser.parse(reader);
            JSONObject jsonObject = new JSONObject(obj.toString());
            JSONArray permissionList = jsonObject.getJSONArray("permissions");
            for (int i = 0; i < permissionList.length(); i++) {
                JSONObject permission = permissionList.getJSONObject(i);
                String permissionName = permission.getString("name");
                int permissionCode = permission.getInt("code");
                if (ContextCompat.checkSelfPermission(this, permissionName) !=
                        PackageManager.PERMISSION_GRANTED) {
                    ActivityCompat.requestPermissions(this,
                            new String[]{permissionName}, permissionCode);
                }
            }
        } catch (Exception var) {
            var.printStackTrace();
        }
    }

    private void startCaptureActivity(String actionType, int requestCode) {
        /*mUserId = editUserId.getText().toString().trim();
        if (mUserId.isEmpty() && (actionType.equals(Constants.ACTION_VERIFY)
                || actionType.equals(Constants.ACTION_ENROLL))) {
            BestImageDialog dialog = new BestImageDialog(this);
            dialog.setTitle("Thông tin!");
            dialog.show();
            dialog.setBestImages(null, null, null);
            dialog.setMessage("  Vui lòng nhập User ID  ");
            return;
        }
        Intent intent = new Intent(getApplicationContext(), CaptureActivity.class);
        intent.setAction(actionType);
        intent.putExtra(Constants.EXTRA_USER_ID, mUserId);
        checkIrisPermissionsAndStart(intent, requestCode);*/
    }

    private void checkIrisPermissionsAndStart(Intent intent, int requestCode) {
        boolean hasWrite = ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
        boolean hasCamera = ContextCompat.checkSelfPermission(this,
                Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED;

        if (hasWrite && hasCamera) {
            //LicenseCheckHelper.checkLicenseAndStartCapture(this, intent, requestCode);
            return;
        }

        pendingIrisIntent   = intent;
        pendingRequestCode  = requestCode;
        ActivityCompat.requestPermissions(this,
                new String[]{
                        Manifest.permission.WRITE_EXTERNAL_STORAGE,
                        Manifest.permission.CAMERA
                },
                REQUEST_IRIS_PERMISSIONS);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_ADMIN_DEVICE_CREDENTIAL) {
            if (!adminDeviceCredentialPending
                    || menuActionState != MenuActionState.AUTHENTICATING_ADMIN) return;
            adminDeviceCredentialPending = false;
            if (resultCode == RESULT_OK) openAdminManagement();
            else {
                menuActionState = MenuActionState.IDLE;
                AppNotice.makeText(this, "Xác thực bị hủy", Toast.LENGTH_SHORT).show();
            }
            return;
        }
        if (data != null) {
            //mResultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, -1);
        }
        /*if (mResultCode != GemResult.IDDK_UVC_DEVICE_ACCESS_DENIED) {
            if (resultCode == RESULT_OK) {
                processResult(requestCode, data);
            } else {
                AppNotice.makeText(getApplicationContext(),
                        "Hoạt động chụp ảnh thất bại", Toast.LENGTH_LONG).show();
            }
        }*/
    }

    private void processResult(int requestCode, Intent data) {
        /*if (requestCode == REQUEST_CODE_CAPTURE) {
            processCaptureResult(data, verifyImgPath, mUserId, "best");
        } else if (requestCode == REQUEST_CODE_ENROLL) {
            processCaptureResult(data, enrollImgPath, mUserId, "best");
        } else {
            Bitmap leftBm = null, rightBm = null, unknownBm = null;
            int resultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, -1);
            String msg = data.getStringExtra(Constants.EXTRA_RESULT_MSG);
            msg += (resultCode != GemResult.IDDK_OK ? " (" + resultCode + ")" : "");
            if (requestCode == REQUEST_CODE_VERIFY) {
                if (resultCode == 0) {
                    boolean matchingResult = data.getBooleanExtra(
                            Constants.EXTRA_MATCHING_RESULT, false);
                    msg = matchingResult ? "Xác minh thành công" : "Xác minh thất bại! Không khớp";
                }
            } else if (requestCode == REQUEST_CODE_IDENTIFY) {
                if (resultCode == 0) {
                    int resultCount = data.getIntExtra(Constants.EXTRA_MATCHING_COUNT, 0);
                    String resultItems = data.getStringExtra(Constants.EXTRA_MATCHING_ITEMS);
                    msg = "Khớp với " + resultCount + " người dùng: " + resultItems;
                }
            }
            BestImageDialog dialog = new BestImageDialog(this);
            dialog.setTitle("Thông tin!");
            dialog.show();
            dialog.setBestImages(leftBm, rightBm, unknownBm);
            dialog.setMessage(msg);
        }*/
    }

    private void processCaptureResult(Intent data, String folderPath,
                                      String prefix, String filePurpose) {
        /*String imageExt    = ".bmp";
        String templateExt = ".tpl";
        Bitmap leftBm = null, rightBm = null, unknownBm = null;

        int resultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, 0);
        String resultMsg = data.getStringExtra(Constants.EXTRA_RESULT_MSG);

        if (resultCode == 0) {
            resultMsg = "Thành công! Dữ liệu đã chụp được lưu tại: \n" + folderPath;
            byte[] leftTemplateBuffer  = data.getByteArrayExtra(Constants.EXTRA_LEFT_TEMPLATE);
            byte[] rightTemplateBuffer = data.getByteArrayExtra(Constants.EXTRA_RIGHT_TEMPLATE);

            Calendar c = Calendar.getInstance();
            prefix = prefix + String.format(Locale.US, "_%02d%02d%02d_%02d%02d%02d_",
                    c.get(Calendar.YEAR), c.get(Calendar.MONTH), c.get(Calendar.DAY_OF_MONTH),
                    c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE), c.get(Calendar.SECOND));

            saveFile(folderPath, prefix, filePurpose + "L" + templateExt, leftTemplateBuffer);
            saveFile(folderPath, prefix, filePurpose + "R" + templateExt, rightTemplateBuffer);

            ImageData leftImage    = new ImageData();
            ImageData rightImage   = new ImageData();
            ImageData unknownImage = new ImageData();
            byte[] bmpLeft = null, bmpRight = null, bmpUnknown = null;

            CaptureActivity.getResultImages(leftImage, rightImage, unknownImage);
            if (leftImage.getData() != null) {
                bmpLeft = Utilities.convertRawImageToBitmap(leftImage.getData(),
                        leftImage.getWidth(), leftImage.getHeight());
                saveFile(folderPath, prefix, filePurpose + "L" + imageExt, bmpLeft);
            }
            if (rightImage.getData() != null) {
                bmpRight = Utilities.convertRawImageToBitmap(rightImage.getData(),
                        rightImage.getWidth(), rightImage.getHeight());
                saveFile(folderPath, prefix, filePurpose + "R" + imageExt, bmpRight);
            }
            if (unknownImage.getData() != null) {
                bmpUnknown = Utilities.convertRawImageToBitmap(unknownImage.getData(),
                        unknownImage.getWidth(), unknownImage.getHeight());
                saveFile(folderPath, prefix, filePurpose + "U" + imageExt, bmpUnknown);
            }

            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inMutable = true;
            if (bmpLeft    != null) leftBm    = BitmapFactory.decodeByteArray(bmpLeft,    0, bmpLeft.length,    options);
            if (bmpRight   != null) rightBm   = BitmapFactory.decodeByteArray(bmpRight,   0, bmpRight.length,   options);
            if (bmpUnknown != null) unknownBm = BitmapFactory.decodeByteArray(bmpUnknown, 0, bmpUnknown.length, options);
        } else {
            resultMsg += " (" + resultCode + ")";
        }

        BestImageDialog dialog = new BestImageDialog(this);
        dialog.setTitle("Thông tin!");
        dialog.show();
        dialog.setBestImages(leftBm, rightBm, unknownBm);
        dialog.setMessage(resultMsg);*/
    }

    private void saveFile(String filePath, String prefix, String fileName, byte[] byteArray) {
        if (byteArray == null) return;
        String filePathName = filePath + File.separator + prefix + fileName;
        File folder = new File(filePath);
        File file   = new File(filePathName);
        try {
            if (!folder.exists()) folder.mkdirs();
            if (!file.exists())   file.createNewFile();
            try (FileOutputStream bos = new FileOutputStream(file)) {
                bos.write(byteArray);
                bos.flush();
            }
        } catch (IOException ex) {
            ex.printStackTrace();
        }
    }

    private void checkStoragePermission() {
        if (ContextCompat.checkSelfPermission(this,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            if (ActivityCompat.shouldShowRequestPermissionRationale(this,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                new AlertDialog.Builder(this)
                        .setTitle("Thông tin!")
                        .setMessage("Vui lòng cho phép quyền ghi vào bộ nhớ ngoài.")
                        .setPositiveButton(android.R.string.ok, (d, w) ->
                                ActivityCompat.requestPermissions(this,
                                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                                        PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE))
                        .show();
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE);
            }
        } else {
            initFolder();
        }
    }

    private boolean checkCameraPermission() {
        if (ContextCompat.checkSelfPermission(this,
                Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            if (ActivityCompat.shouldShowRequestPermissionRationale(this,
                    Manifest.permission.CAMERA)) {
                new AlertDialog.Builder(this)
                        .setTitle("Thông tin!")
                        .setMessage("Vui lòng cho phép quyền sử dụng camera.")
                        .setPositiveButton(android.R.string.ok, (d, w) ->
                                ActivityCompat.requestPermissions(this,
                                        new String[]{Manifest.permission.CAMERA},
                                        PERMISSIONS_REQUEST_CAMERA))
                        .show();
            } else {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.CAMERA},
                        PERMISSIONS_REQUEST_CAMERA);
            }
            return false;
        }
        return true;
    }

    private void initFolder() {
        File enrollFolder = new File(enrollImgPath);
        if (!enrollFolder.exists()) enrollFolder.mkdirs();
        File verifyFolder = new File(verifyImgPath);
        if (!verifyFolder.exists()) verifyFolder.mkdirs();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
                                           @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_IRIS_PERMISSIONS) {
            boolean allGranted = grantResults.length > 0;
            for (int result : grantResults) {
                if (result != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            }
            if (allGranted && pendingIrisIntent != null) {
                //LicenseCheckHelper.checkLicenseAndStartCapture(
                 //       this, pendingIrisIntent, pendingRequestCode);
                pendingIrisIntent = null;
            } else {
                AppNotice.makeText(this,
                        "Cần cấp quyền Camera và bộ nhớ để sử dụng tính năng mống mắt.",
                        Toast.LENGTH_LONG).show();
            }
            return;
        }
        switch (requestCode) {
            case PERMISSIONS_REQUEST_CAMERA:
                // A denial must not start another permission Activity. A new
                // user action can request the permission again when needed.
                break;
            case PERMISSIONS_READ_PHONE_STATE:
                checkStorage(this);
                break;
            case PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE:
                if (Build.VERSION.SDK_INT <= Build.VERSION_CODES.P && grantResults.length > 0 &&
                        grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                    initFolder();
                }
                checkNetWork(this);
                break;
        }
    }

    public static void writeWakeLock() {
        String path = "/sys/power/wake_lock";
        BufferedWriter bw = null;
        try {
            bw = new BufferedWriter(new FileWriter(path));
            bw.write("dont_sleep");
            bw.newLine();
            bw.flush();
        } catch (IOException e) {
            Log.d("writeWakeLock", "IOException : " + e);
        } finally {
            if (bw != null) {
                try { bw.close(); } catch (IOException e) {
                    Log.d("writeWakeLock", "IOException : " + e);
                }
            }
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        // The same actions live in the "Tôi" tab, so the toolbar stays clean.
        for (int i = 0; i < menu.size(); i++) menu.getItem(i).setVisible(false);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        return menuAction(item.getItemId()) || super.onOptionsItemSelected(item);
    }

    private boolean menuAction(int id) {
        if (id == R.id.action_profile) {
            Intent intent = new Intent(this, ProfileActivity.class);
            intent.putExtra(ProfileActivity.IDENTITY, ExistingStudentEnrollmentRepository.identity(this));
            intent.putExtra("USER_EMAIL", currentUserEmail);
            openMenuActivity(intent);
            return true;
        } else if (id == R.id.action_backup_restore) {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.BACKUP, null)) return true;
            Intent intent = new Intent(this, BackupRestoreActivity.class);
            intent.putExtra("USER_EMAIL", currentUserEmail);
            openMenuActivity(intent);
            return true;
        } else if (id == R.id.action_schedule) {
            openMenuActivity(SmartScheduleActivity.intent(this));
            return true;
        } else if (id == R.id.action_sync_center) {
            openMenuActivity(SyncCenterActivity.intent(this));
            return true;
        } else if (id == R.id.action_settings) {
            openMenuActivity(new Intent(this, ServerSettingsActivity.class));
            return true;
        } else if (id == R.id.action_logout) {
            if (canStartMenuAction()) logout(false);
            return true;
        }
        return false;
    }

    private LogoutTask logoutTask;
    private AlertDialog logoutDialog;
    private android.widget.TextView logoutText;

    public static class LogoutTask extends androidx.lifecycle.ViewModel {
        enum Stage { EXIT, SYNC, DONE, FAILED }
        final androidx.lifecycle.MutableLiveData<Stage> stage = new androidx.lifecycle.MutableLiveData<>();
        RuntimeException failure;

        void start(android.content.Context app, boolean keepUnsent) {
            if (stage.getValue() != null) return;
            stage.setValue(Stage.EXIT);
            new Thread(() -> {
                try {
                    ServerSessionCoordinator.logout(app, keepUnsent, () -> stage.postValue(Stage.SYNC));
                    stage.postValue(Stage.DONE);
                } catch (RuntimeException e) {
                    failure = e;
                    stage.postValue(Stage.FAILED);
                }
            }, "server-session-logout").start();
        }
    }

    private void logout(boolean keepUnsent) {
        if (logoutTask.stage.getValue() != null) return;
        faceReviewTracker.cancel();
        AppNotificationStore.cancelSystemNotifications(this);
        logoutTask.start(getApplicationContext(), keepUnsent);
    }

    private void showLogoutStage(LogoutTask.Stage stage) {
        if (stage == null || isFinishing() || isDestroyed()) return;
        if (stage == LogoutTask.Stage.EXIT || stage == LogoutTask.Stage.SYNC) {
            if (logoutDialog == null) {
                int pad = Math.round(16 * getResources().getDisplayMetrics().density);
                int spinnerSize = Math.round(22 * getResources().getDisplayMetrics().density);
                int gap = Math.round(10 * getResources().getDisplayMetrics().density);
                int primaryDark = ContextCompat.getColor(this, R.color.colorPrimaryDark);
                android.widget.LinearLayout row = new android.widget.LinearLayout(this);
                row.setGravity(android.view.Gravity.CENTER);
                row.setPadding(pad, pad, pad, pad);
                android.widget.ProgressBar spinner = new android.widget.ProgressBar(this);
                spinner.setIndeterminateTintList(android.content.res.ColorStateList.valueOf(primaryDark));
                row.addView(spinner, spinnerSize, spinnerSize);
                logoutText = new android.widget.TextView(this);
                logoutText.setPaddingRelative(gap, 0, 0, 0);
                logoutText.setTextSize(15);
                logoutText.setTextColor(primaryDark);
                logoutText.setTypeface(logoutText.getTypeface(), android.graphics.Typeface.BOLD);
                logoutText.setAccessibilityLiveRegion(android.view.View.ACCESSIBILITY_LIVE_REGION_POLITE);
                row.addView(logoutText);
                logoutDialog = new AlertDialog.Builder(this).setView(row).setCancelable(false).show();
            }
            logoutText.setText(stage == LogoutTask.Stage.SYNC ? "Đang đồng bộ dữ liệu…" : "Đang đăng xuất…");
            return;
        }
        if (logoutDialog != null) logoutDialog.dismiss();
        logoutDialog = null;
        logoutText = null;
        if (stage == LogoutTask.Stage.FAILED) {
            RuntimeException error = logoutTask.failure;
            logoutTask.stage.setValue(null);
            if (error instanceof ServerSessionCoordinator.UnsentChanges) {
                askUnsentLogout(((ServerSessionCoordinator.UnsentChanges) error).count);
            } else {
                AppNotice.makeText(this, error.getMessage() != null ? error.getMessage()
                        : "Chưa thể đăng xuất. Dữ liệu được giữ nguyên.", Toast.LENGTH_LONG).show();
            }
            return;
        }
        AppNotice.makeText(this, "Đã đăng xuất", Toast.LENGTH_SHORT).show();
        getSharedPreferences("user_prefs", MODE_PRIVATE).edit().clear().apply();
        Intent intent = new Intent(this, LoginActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(intent);
        finish();
    }

    private void askUnsentLogout(int count) {
        if (isFinishing() || isDestroyed()) return;
        new AlertDialog.Builder(this)
                .setTitle("Còn " + count + " thay đổi chưa gửi")
                .setMessage("Chưa gửi được lên máy chủ. Nếu vẫn đăng xuất, dữ liệu được giữ trên máy này và gửi tiếp "
                        + "khi bạn đăng nhập lại đúng tài khoản. Người khác chưa đăng nhập được máy này cho tới lúc đó.")
                .setPositiveButton("Thử lại", (dialog, which) -> logout(false))
                .setNeutralButton("Vẫn đăng xuất", (dialog, which) -> logout(true))
                .setNegativeButton("Hủy", null)
                .show();
    }

    private static void checkPermissions(final Context context) {
        if (ContextCompat.checkSelfPermission(context,
                Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED) {
            if (ActivityCompat.shouldShowRequestPermissionRationale((Activity) context,
                    Manifest.permission.READ_PHONE_STATE)) {
                new AlertDialog.Builder(context)
                        .setTitle("Thông tin!")
                        .setMessage("Cần cho phép quyền đọc trạng thái điện thoại.")
                        .setPositiveButton(android.R.string.ok, (d, w) ->
                                ActivityCompat.requestPermissions((Activity) context,
                                        new String[]{Manifest.permission.READ_PHONE_STATE},
                                        PERMISSIONS_READ_PHONE_STATE))
                        .show();
            } else {
                ActivityCompat.requestPermissions((Activity) context,
                        new String[]{Manifest.permission.READ_PHONE_STATE},
                        PERMISSIONS_READ_PHONE_STATE);
            }
        } else {
            checkStorage(context);
        }
    }

    private static void checkStorage(final Context context) {
        // The manifest declares legacy storage only through API 28. Requesting
        // it on newer Android versions is denied and used to restart this loop.
        if (Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
            checkNetWork(context);
            return;
        }
        if (ContextCompat.checkSelfPermission(context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            if (ActivityCompat.shouldShowRequestPermissionRationale((Activity) context,
                    Manifest.permission.WRITE_EXTERNAL_STORAGE)) {
                new AlertDialog.Builder(context)
                        .setTitle("Thông tin!")
                        .setMessage("Cần cho phép quyền truy cập bộ nhớ ngoài.")
                        .setPositiveButton(android.R.string.ok, (d, w) ->
                                ActivityCompat.requestPermissions((Activity) context,
                                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                                        PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE))
                        .show();
            } else {
                ActivityCompat.requestPermissions((Activity) context,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE},
                        PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE);
            }
        } else {
            checkNetWork(context);
        }
    }

    private static void checkNetWork(final Context context) {
        if (ContextCompat.checkSelfPermission(context,
                Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
            if (ActivityCompat.shouldShowRequestPermissionRationale((Activity) context,
                    Manifest.permission.ACCESS_NETWORK_STATE)) {
                new AlertDialog.Builder(context)
                        .setTitle("Thông tin!")
                        .setMessage("Cần cho phép quyền truy cập trạng thái mạng.")
                        .setPositiveButton(android.R.string.ok, (d, w) ->
                                ActivityCompat.requestPermissions((Activity) context,
                                        new String[]{Manifest.permission.ACCESS_NETWORK_STATE},
                                        PERMISSIONS_ACCESS_NETWORK_STATE))
                        .show();
            } else {
                ActivityCompat.requestPermissions((Activity) context,
                        new String[]{Manifest.permission.ACCESS_NETWORK_STATE},
                        PERMISSIONS_ACCESS_NETWORK_STATE);
            }
        }
    }

    private void authenticateDeviceLockForAdminManagement() {
        if (!canStartMenuAction() || !"SUPER_ADMIN".equals(currentUserRole)
                || !"SUPER_ADMIN".equals(dbHelper.getAdminRole(currentUserEmail))) return;
        menuActionState = MenuActionState.AUTHENTICATING_ADMIN;
        final int attempt = ++adminAuthGeneration;
        try {
            // AndroidX cannot build a DEVICE_CREDENTIAL-only prompt below API 30.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R
                    && BiometricManager.from(this).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_WEAK)
                    != BiometricManager.BIOMETRIC_SUCCESS) {
                KeyguardManager lock = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
                if (lock != null && lock.isDeviceSecure()) {
                    Intent challenge = lock.createConfirmDeviceCredentialIntent(
                            "Xác thực để quản lý giảng viên", "Nhập mã khóa thiết bị");
                    if (challenge != null) {
                        adminDeviceCredentialPending = true;
                        startActivityForResult(challenge, REQUEST_ADMIN_DEVICE_CREDENTIAL);
                        return;
                    }
                }
            }
            BiometricAuthHelper.showBiometricPrompt(
                    this,
                    "Xác thực để quản lý giảng viên",
                    "Sử dụng vân tay, khuôn mặt hoặc mã PIN thiết bị",
                    currentUserEmail,
                    dbHelper,
                    new BiometricAuthHelper.AuthCallback() {
                        @Override public void onAuthSuccess() {
                            if (!isCurrentAdminAuthentication(attempt)) return;
                            openAdminManagement();
                        }
                        @Override public void onAuthFailed() {
                            if (!isCurrentAdminAuthentication(attempt)) return;
                            menuActionState = MenuActionState.IDLE;
                            AppNotice.makeText(MainActivity.this,
                                    "Xác thực bị hủy", Toast.LENGTH_SHORT).show();
                        }
                        @Override public void onAuthError(String errorMessage) {
                            if (!isCurrentAdminAuthentication(attempt)) return;
                            menuActionState = MenuActionState.IDLE;
                            AppNotice.makeText(MainActivity.this,
                                    errorMessage, Toast.LENGTH_SHORT).show();
                        }
                    }
            );
        } catch (RuntimeException e) {
            adminDeviceCredentialPending = false;
            menuActionState = MenuActionState.IDLE;
            throw e;
        }
    }

    private boolean isCurrentAdminAuthentication(int attempt) {
        return menuActionState == MenuActionState.AUTHENTICATING_ADMIN
                && adminAuthGeneration == attempt && !isFinishing() && !isDestroyed();
    }

    private void openAdminManagement() {
        if (menuActionState != MenuActionState.AUTHENTICATING_ADMIN
                || isFinishing() || isDestroyed()) return;
        if (!"SUPER_ADMIN".equals(currentUserRole)
                || !AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null)) {
            menuActionState = MenuActionState.IDLE;
            return;
        }
        Intent intent = new Intent(this, AdminListActivity.class);
        intent.putExtra("USER_EMAIL", currentUserEmail);
        menuActionState = MenuActionState.NAVIGATING;
        startMenuActivity(intent);
    }

    private static final long REALTIME_NOTIFICATION_POLL_MS = 15_000L;
    private final android.os.Handler realtimeNotifHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable realtimeNotifPoller = new Runnable() {
        @Override public void run() {
            if (isFinishing() || isDestroyed()) return;
            refreshFaceReview(true);
            realtimeNotifHandler.postDelayed(this, REALTIME_NOTIFICATION_POLL_MS);
        }
    };

    private void startRealtimeNotificationPolling() {
        realtimeNotifHandler.removeCallbacks(realtimeNotifPoller);
        realtimeNotifHandler.postDelayed(realtimeNotifPoller, REALTIME_NOTIFICATION_POLL_MS);
    }

    private void stopRealtimeNotificationPolling() {
        realtimeNotifHandler.removeCallbacks(realtimeNotifPoller);
    }

    private String staffNotificationRecipient() {
        String server = new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).getServerUrl();
        return AppNotificationStore.recipientKey(currentUserRole, currentUserEmail, server);
    }

    private void refreshFaceReview() {
        refreshFaceReview(false);
    }

    private void refreshFaceReview(boolean silent) {
        faceReviewTracker.refresh(this, currentUserRole, currentUserEmail, silent, state -> {
            if (isFinishing() || isDestroyed()) return;
            int vis = state.visible ? View.VISIBLE : View.GONE;
            if (cardDuyetKhuonMat != null) cardDuyetKhuonMat.setVisibility(vis);
            if (openFaceReview != null) openFaceReview.setVisibility(vis);
            findViewById(R.id.meAttendanceTitle).setVisibility(vis);
            String summary = state.summaryText();
            if (homeFaceReviewHint != null) homeFaceReviewHint.setText(summary);
            if (meFaceReviewHint != null) meFaceReviewHint.setText(summary);
        }, newCount -> {
            if (isFinishing() || isDestroyed()) return;
            updateNotificationBadge();
            if (newCount > 0) {
                String msg = newCount == 1
                        ? "Có 1 yêu cầu duyệt khuôn mặt mới — chạm biểu tượng chuông để xem"
                        : "Có " + newCount + " yêu cầu duyệt khuôn mặt mới — chạm biểu tượng chuông để xem";
                AppNotice.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show();
            }
        });
    }

    private void updateNotificationBadge() {
        if (tvNotificationBadge == null || isFinishing() || isDestroyed()) return;
        int unread = AppNotificationStore.unreadCount(this, staffNotificationRecipient());
        if (unread > 0) {
            tvNotificationBadge.setText(unread > 99 ? "99+" : String.valueOf(unread));
            tvNotificationBadge.setVisibility(View.VISIBLE);
        } else {
            tvNotificationBadge.setVisibility(View.GONE);
        }
    }

    private void openNotifications() {
        String recipient = staffNotificationRecipient();
        NotificationBellDialog.show(this, recipient, this::updateNotificationBadge, item -> {
            if (isFinishing() || isDestroyed()) return;
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)) return;
            if (AppNotificationStore.TYPE_FACE_REQUEST.equals(item.type)
                    && item.subjectId != null
                    && TermApi.allowed(this, item.subjectId, false)) {
                openMenuActivity(TermApi.intent(this, item.subjectId, false));
            }
        });
    }

    private final RoleGuide.Tour tour = new RoleGuide.Tour();

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) offerTour(false);
    }

    private void offerTour(boolean replay) {
        if (firstLoginPrompt != null && firstLoginPrompt.isShowing()) return;
        if (dbHelper == null || adminDeviceCredentialPending) return;
        Bundle id = ExistingStudentEnrollmentRepository.identity(this);
        tour.offer(this, currentUserRole, id.getBoolean("serverMode") ? id.getString("server") : "local",
                currentUserEmail, replay);
    }

    @Override
    protected void onDestroy() {
        if (logoutDialog != null) logoutDialog.dismiss();
        tour.destroy();
        stopRealtimeNotificationPolling();
        faceReviewTracker.cancel();
        if (schedulePanel != null) schedulePanel.close();
        menuActionState = MenuActionState.IDLE;
        adminDeviceCredentialPending = false;
        adminAuthGeneration++;
        super.onDestroy();
    }
}
