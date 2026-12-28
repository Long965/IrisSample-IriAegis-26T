package com.iritech.irissample;

import android.Manifest;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.app.Activity;
import android.app.DatePickerDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.util.Patterns;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.github.mikephil.charting.charts.PieChart;
import com.github.mikephil.charting.components.Legend;
import com.github.mikephil.charting.data.PieData;
import com.github.mikephil.charting.data.PieDataSet;
import com.github.mikephil.charting.data.PieEntry;
import com.github.mikephil.charting.formatter.ValueFormatter;
import com.google.android.material.tabs.TabLayout;
import com.iritech.irissample.adapter.AttendanceRecordAdapter;
import com.iritech.irissample.adapter.EmailRecipientAdapter;
import com.iritech.irissample.model.AttendanceRecord;
import com.iritech.irissample.model.EmailRecipient;
import com.iritech.irissample.sync.data.EmailRecipientRemote;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

import java.io.BufferedReader;
import java.io.OutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public class AttendanceManagementActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_STORAGE_PERMISSION = 101;
    static final int REQUEST_CODE_IMPORT_EMAIL_CSV = 102;
    private static final int REQUEST_CODE_CREATE_CSV_DOCUMENT = 104;

    private static final String CSV_DELIMITER = ";";

    private static final String EXPORT_MODE_DAY = "DAY";
    private static final String EXPORT_MODE_SEMESTER = "SEMESTER";
    private String exportMode = EXPORT_MODE_DAY;

    private TextView textSubjectInfo, textRecordCount;
    private RelativeLayout layoutEmailTab;

    private LinearLayout layoutViewTab;
    private TabLayout subTabLayout;

    private EditText editEmailAddress, editRecipientName;
    private Button btnAddEmail, btnImportEmailCsv, btnSendEmail;
    private CheckBox checkBoxSelectAll;
    private TextView textSelectedCount, textEmptyEmailList;
    private RecyclerView recyclerEmailList;
    private EmailRecipientAdapter emailAdapter;
    private List<EmailRecipient> emailRecipientList = new ArrayList<>();

    private TabLayout viewModeTabLayout;
    private Button btnSelectDateRange;

    private ScrollView layoutSubTabOverview;
    private PieChart pieChartAttendance;
    private TextView txtNoChartDataMessage;
    private View gridChartStats;
    private TextView txtStatRow1, txtStatRow2, txtStatRow3, txtStatRow4;

    private LinearLayout layoutSubTabDetail;
    /** Cùng thứ tự với các nhãn lọc nhanh trên danh sách. */
    private static final String[] STATUSES = {AttendanceRecord.STATUS_ON_TIME, AttendanceRecord.STATUS_LATE,
            AttendanceRecord.STATUS_ABSENT, AttendanceRecord.STATUS_EXCUSED};
    private static final String[] STATUS_NAMES = {"Đúng giờ", "Đi muộn", "Vắng mặt", "Có phép"};
    private static final String[] SORTS = {"Mặc định", "Theo tên", "Theo mã sinh viên"};
    private int selectedStatus;
    private int reportSort;
    private TextView textViewStats, textEmptyAttendanceList;
    private RecyclerView recyclerAttendanceList;
    private AttendanceRecordAdapter attendanceAdapter;

    private DatabaseHelper dbHelper;
    private Bundle reportIdentity;
    private okhttp3.Call summaryCall;
    private SubjectRemote.Summary serverSummary;
    private String localRecordCount;
    private AndroidSyncPrefs syncPrefs;
    private boolean observingOnlineRecords;
    private String currentSubjectId;
    private String currentSubjectName = "";
    private String subjectTimeSlotStr = "";
    private String currentInstructorName = "";

    private List<AttendanceRecord> fullRecordList = new ArrayList<>();
    private List<AttendanceRecord> displayRecordList = new ArrayList<>();
    private String filterStartDate = null;
    private String filterEndDate = null;

    private boolean isSemesterMode = false;
    private String singleDaySelectedDate;

    private boolean hasCheckinDataForPeriod = false;

    // ĐÃ THÊM: Biến cờ hiệu kiểm tra trạng thái xuất file
    private boolean isFileExported = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_attendance_management);

        dbHelper = DatabaseHelper.getInstance(this);
        currentSubjectId = getIntent().getStringExtra("subject_id");
        reportIdentity = savedInstanceState == null
                ? ExistingStudentEnrollmentRepository.identity(this)
                : savedInstanceState.getBundle("report_identity");
        if (!ensureReportAccess()) return;

        if (currentSubjectId == null) {
            AppNotice.makeText(this, "Không tìm thấy mã môn học!", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        syncPrefs = new AndroidSyncPrefs(this);
        String todayStr = today();
        singleDaySelectedDate = todayStr;
        filterStartDate = todayStr;
        filterEndDate = todayStr;

        initViews();
        setupToolbar();
        setupEmailPage();
        setupSubTabs();
        setupViewModeTabs();
        setupEmailComponent();
        setupAttendanceComponent();
        setupReportFilters(savedInstanceState);
        setupAutoReport();
        findViewById(R.id.btnAttendanceWarning).setOnClickListener(v -> startActivity(
                new Intent(this, AttendanceWarningActivity.class).putExtra("subject_id", currentSubjectId)));

        findViewById(R.id.btnMissingToday).setOnClickListener(v -> showMissingToday());

        btnSelectDateRange.setText("Ngày: " + todayStr);

        loadSubjectInfo();
        if (savedInstanceState != null) {
            singleDaySelectedDate = savedInstanceState.getString("report_date", todayStr);
            if (savedInstanceState.getBoolean("report_semester")) {
                viewModeTabLayout.getTabAt(1).select();
            } else {
                switchToDayMode();
            }
            exportMode = savedInstanceState.getString("report_export_mode", EXPORT_MODE_DAY);
            isFileExported = savedInstanceState.getBoolean("report_exported");
            ArrayList<Bundle> recipients = savedInstanceState.getParcelableArrayList("report_recipients");
            if (recipients != null && !isOnlineReport()) {
                for (Bundle item : recipients) {
                    EmailRecipient recipient = new EmailRecipient();
                    recipient.setEmailAddress(item.getString("email"));
                    recipient.setRecipientName(item.getString("name"));
                    recipient.setSelected(item.getBoolean("selected"));
                    emailRecipientList.add(recipient);
                }
            }
            emailAdapter.notifyDataSetChanged();
            checkEmailListEmptyState();
            updateSelectedCount(emailAdapter.getSelectedCount());
            selectedStatus = Math.max(0, Math.min(STATUSES.length - 1, savedInstanceState.getInt("report_status")));
            this.<android.widget.Spinner>findViewById(R.id.spinnerReportSort).setSelection(reportSort);
            applyFilterAndRefresh();
            showEmailPage(savedInstanceState.getBoolean("report_email"));
            isFileExported = savedInstanceState.getBoolean("report_exported");
        } else {
            applyFilterAndRefresh();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing() || !isOnlineReport()) return;
        refreshOnlineRecords();
        SyncWorkScheduler.startForegroundAutoSync(this, this::refreshOnlineRecords);
        observingOnlineRecords = true;
    }

    @Override
    protected void onPause() {
        if (summaryCall != null) summaryCall.cancel();
        if (observingOnlineRecords) {
            SyncWorkScheduler.stopForegroundAutoSync();
            observingOnlineRecords = false;
        }
        super.onPause();
    }

    private void refreshOnlineRecords() {
        loadSubjectInfo();
        applyFilterAndRefresh();
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        state.putBundle("report_identity", reportIdentity);
        if (layoutEmailTab == null || layoutViewTab == null) return;
        state.putString("report_date", singleDaySelectedDate);
        state.putBoolean("report_semester", isSemesterMode);
        state.putString("report_export_mode", exportMode);
        state.putBoolean("report_exported", isFileExported);
        state.putBoolean("report_email", layoutEmailTab.getVisibility() == View.VISIBLE);
        state.putInt("report_status", selectedStatus);
        state.putInt("report_sort", reportSort);
        ArrayList<Bundle> recipients = new ArrayList<>();
        for (EmailRecipient recipient : emailRecipientList) {
            Bundle item = new Bundle();
            item.putString("email", recipient.getEmailAddress());
            item.putString("name", recipient.getRecipientName());
            item.putBoolean("selected", recipient.isSelected());
            recipients.add(item);
        }
        state.putParcelableArrayList("report_recipients", recipients);
    }

    private void initViews() {
        textSubjectInfo = findViewById(R.id.textSubjectInfo);
        textRecordCount = findViewById(R.id.textRecordCount);

        layoutEmailTab = findViewById(R.id.layoutEmailTab);

        layoutViewTab = findViewById(R.id.layoutViewTab);
        subTabLayout = findViewById(R.id.subTabLayout);

        editEmailAddress = findViewById(R.id.editEmailAddress);
        editRecipientName = findViewById(R.id.editRecipientName);
        btnAddEmail = findViewById(R.id.btnAddEmail);
        btnImportEmailCsv = findViewById(R.id.btnImportEmailCsv);
        checkBoxSelectAll = findViewById(R.id.checkBoxSelectAll);
        textSelectedCount = findViewById(R.id.textSelectedCount);
        textEmptyEmailList = findViewById(R.id.textEmptyEmailList);
        recyclerEmailList = findViewById(R.id.recyclerEmailList);
        btnSendEmail = findViewById(R.id.btnSendEmail);
        btnSendEmail.setVisibility(canEmail() ? View.VISIBLE : View.GONE);

        viewModeTabLayout = findViewById(R.id.viewModeTabLayout);
        btnSelectDateRange = findViewById(R.id.btnSelectDateRange);

        layoutSubTabOverview = findViewById(R.id.layoutSubTabOverview);
        pieChartAttendance = findViewById(R.id.pieChartAttendance);
        txtNoChartDataMessage = findViewById(R.id.txtNoChartDataMessage);
        gridChartStats = findViewById(R.id.gridChartStats);
        txtStatRow1 = findViewById(R.id.txtStatRow1);
        txtStatRow2 = findViewById(R.id.txtStatRow2);
        txtStatRow3 = findViewById(R.id.txtStatRow3);
        txtStatRow4 = findViewById(R.id.txtStatRow4);

        layoutSubTabDetail = findViewById(R.id.layoutSubTabDetail);
        textViewStats = findViewById(R.id.textViewStats);
        textEmptyAttendanceList = findViewById(R.id.textEmptyAttendanceList);
        recyclerAttendanceList = findViewById(R.id.recyclerAttendanceList);
    }

    private void setupToolbar() {
        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
            toolbar.setNavigationOnClickListener(v -> onBackPressed());
        }
    }

    private final androidx.activity.OnBackPressedCallback closeEmailPage =
            new androidx.activity.OnBackPressedCallback(false) {
                @Override public void handleOnBackPressed() { showEmailPage(false); }
            };

    private void setupEmailPage() {
        getOnBackPressedDispatcher().addCallback(this, closeEmailPage);
    }

    /** Gửi báo cáo là một trang phụ mở từ menu, bấm quay lại để về thống kê. */
    private void showEmailPage(boolean open) {
        boolean allowed = open && canEmail();
        layoutEmailTab.setVisibility(allowed ? View.VISIBLE : View.GONE);
        layoutViewTab.setVisibility(allowed ? View.GONE : View.VISIBLE);
        closeEmailPage.setEnabled(allowed);
        if (getSupportActionBar() != null)
            getSupportActionBar().setTitle(allowed ? "Gửi báo cáo qua email" : "Quản lý điểm danh");
    }

    private final androidx.activity.result.ActivityResultLauncher<String> pdfPicker = registerForActivityResult(
            new androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/pdf"),
            uri -> { if (uri != null) writePdf(uri); });

    private void pickPdfFile() {
        if (!ensureReportAccess()) return;
        if (!isSemesterMode && !hasCheckinDataForPeriod) {
            AppNotice.makeText(this, "Ngày này chưa có dữ liệu điểm danh", Toast.LENGTH_SHORT).show();
            return;
        }
        pdfPicker.launch("BangDiemDanh_" + currentSubjectId + "_"
                + (isSemesterMode ? "HocKi" : sanitizeDateForFileName(filterStartDate)) + ".pdf");
    }

    private void writePdf(Uri uri) {
        if (!ensureReportAccess()) return;
        try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
            if (output == null) throw new IOException();
            pdf().write(output);
            AppNotice.makeText(this, "Đã lưu tệp PDF", Toast.LENGTH_SHORT).show();
        } catch (IOException | RuntimeException failed) {
            android.util.Log.w("AttendanceReport", "PDF export failed", failed);
            AppNotice.makeText(this, "Không lưu được tệp PDF", Toast.LENGTH_LONG).show();
        }
    }

    /** Đúng danh sách đang xem: theo ngày thì có cột ký của từng sinh viên, theo kì thì là số buổi. */
    AttendancePdf pdf() {
        List<AttendanceRecord> records = new ArrayList<>(fullRecordList);
        Collections.sort(records, (a, b) -> a.getStudentId().compareToIgnoreCase(b.getStudentId()));
        List<String[]> rows = new ArrayList<>();
        int number = 0;
        if (isSemesterMode) {
            for (AttendanceRecord r : records) rows.add(new String[]{String.valueOf(++number), r.getStudentId(),
                    r.getFullName(), String.valueOf(r.getOnTimeSessionCount()), String.valueOf(r.getLateSessionCount()),
                    String.valueOf(r.getExcusedSessionCount()), String.valueOf(r.getAbsentSessionCount())});
            int sessions = semesterSessions;
            return new AttendancePdf("BẢNG TỔNG HỢP ĐIỂM DANH", currentSubjectName, currentInstructorName,
                    filterStartDate + " - " + filterEndDate, "Số buổi: " + sessions + " • Sĩ số: " + records.size(),
                    new String[]{"STT", "Mã SV", "Họ tên", "Đúng giờ", "Muộn", "Có phép", "Vắng"},
                    new int[]{5, 15, 32, 11, 9, 11, 9}, rows);
        }
        int[] counts = new int[STATUSES.length];
        for (AttendanceRecord r : records) {
            int status = java.util.Arrays.asList(STATUSES).indexOf(r.getStatus());
            if (status >= 0) counts[status]++;
            rows.add(new String[]{String.valueOf(++number), r.getStudentId(), r.getNameWithShift(),
                    r.getCheckinTime() == null ? "" : r.getShortTime(), status < 0 ? "" : STATUS_NAMES[status], ""});
        }
        StringBuilder summary = new StringBuilder((dailySessions > 1 ? "Số lượt: " : "Sĩ số: ") + records.size());
        for (int i = 0; i < counts.length; i++) summary.append(" • ").append(STATUS_NAMES[i]).append(": ").append(counts[i]);
        return new AttendancePdf("BẢNG ĐIỂM DANH", currentSubjectName, currentInstructorName, filterStartDate,
                summary.toString(), new String[]{"STT", "Mã SV", "Họ tên", "Giờ", "Trạng thái", "Ký tên"},
                new int[]{5, 16, 33, 10, 14, 15}, rows);
    }

    private void setupAutoReport() {
        androidx.appcompat.widget.SwitchCompat auto = findViewById(R.id.switchAutoReport);
        String own = dbHelper.getAdminIdByEmail(AccessPolicy.email());
        boolean mine = false;
        try (Cursor subject = dbHelper.getReadableDatabase().rawQuery(
                "SELECT instructor_id FROM subjects WHERE subject_id=?", new String[]{currentSubjectId})) {
            if (subject.moveToFirst()) mine = own != null && own.equals(subject.getString(0));
        }
        // Lịch nhắc chỉ chạy cho môn mình trực tiếp dạy, nên chỉ môn đó tự gửi được.
        auto.setVisibility(canEmail() && mine && isOnlineReport() ? View.VISIBLE : View.GONE);
        String reportClass = AutoReport.classIdentity(this, currentSubjectId);
        auto.setChecked(AutoReport.enabled(this, currentSubjectId));
        auto.setOnClickListener(v -> {
            if (!auto.isChecked()) {
                AutoReport.disable(this, currentSubjectId);
                AppNotice.makeText(this, "Đã tắt tự gửi báo cáo", Toast.LENGTH_SHORT).show();
                return;
            }
            auto.setChecked(false);
            String[] selection = emailAdapter.getSelectedEmails();
            if (selection.length == 0 || selection.length > 20) {
                AppNotice.makeText(this, "Chọn từ 1 đến 20 người nhận trước.", Toast.LENGTH_LONG).show();
                return;
            }
            if (SmartScheduleReminders.scope(this) == null
                    || !AttendanceTimeUtils.isValidTimeSlot(subjectTimeSlotStr)) {
                AppNotice.makeText(this, "Môn học cần có lịch dạy để biết lúc nào tan lớp.", Toast.LENGTH_LONG).show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Tự gửi báo cáo sau mỗi buổi?")
                    .setMessage("Sau giờ tan lớp, máy chủ sẽ gửi báo cáo điểm danh của buổi đó tới:\n\n"
                            + android.text.TextUtils.join("\n", selection)
                            + "\n\nCần có mạng lúc tan lớp. Nhắc lịch dạy cũng được bật. Bạn tắt lại ở đây bất cứ lúc nào.")
                    .setPositiveButton("Đồng ý", (dialog, which) -> {
                        if (!canEmail() || !isOnlineReport() || !AutoReport.enable(this, currentSubjectId, selection, reportClass)) {
                            AppNotice.makeText(this, "Lớp hoặc tài khoản đã thay đổi. Hãy mở lại môn học.", Toast.LENGTH_LONG).show();
                            return;
                        }
                        SmartScheduleReminders.enable(this, true);
                        auto.setChecked(true);
                    })
                    .setNegativeButton("Không", null)
                    .show();
        });
    }

    private boolean canEmail() {
        return AccessPolicy.can(dbHelper, AccessPolicy.Action.EMAIL_SEND, currentSubjectId);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        if (currentSubjectId == null || isFinishing()) return false;
        getMenuInflater().inflate(R.menu.menu_attendance_report, menu);
        menu.findItem(R.id.action_report_email).setVisible(canEmail());
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_report_export) showExportModeDialog();
        else if (id == R.id.action_report_pdf) pickPdfFile();
        else if (id == R.id.action_report_email) showEmailPage(true);
        else if (id == R.id.action_sessions)
            AbsenceDialogs.sessions(this, currentSubjectId, this::applyFilterAndRefresh);
        else return super.onOptionsItemSelected(item);
        return true;
    }

    private void setupSubTabs() {
        subTabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
            @Override
            public void onTabSelected(TabLayout.Tab tab) {
                if (tab.getPosition() == 0) {
                    layoutSubTabOverview.setVisibility(View.VISIBLE);
                    layoutSubTabDetail.setVisibility(View.GONE);
                    calculateAndShowChart();
                } else {
                    layoutSubTabOverview.setVisibility(View.GONE);
                    layoutSubTabDetail.setVisibility(View.VISIBLE);
                    loadAttendanceRecords();
                }
            }

            @Override
            public void onTabUnselected(TabLayout.Tab tab) {}

            @Override
            public void onTabReselected(TabLayout.Tab tab) {}
        });

        btnSelectDateRange.setOnClickListener(v -> {
            if (isSemesterMode) {
                AppNotice.makeText(this, "Đang xem theo kì học, chuyển sang \"Theo ngày\" để chọn ngày cụ thể.", Toast.LENGTH_SHORT).show();
                return;
            }
            pickSingleDate();
        });
    }

    private void setupViewModeTabs() {
        if (viewModeTabLayout != null) {
            viewModeTabLayout.removeAllTabs();
            viewModeTabLayout.addTab(viewModeTabLayout.newTab().setText("Theo ngày"));
            viewModeTabLayout.addTab(viewModeTabLayout.newTab().setText("Theo kì"));


            viewModeTabLayout.addOnTabSelectedListener(new TabLayout.OnTabSelectedListener() {
                @Override
                public void onTabSelected(TabLayout.Tab tab) {
                    if (tab.getPosition() == 0) {
                        switchToDayMode();
                    } else {
                        switchToSemesterMode();
                    }
                }

                @Override
                public void onTabUnselected(TabLayout.Tab tab) {}

                @Override
                public void onTabReselected(TabLayout.Tab tab) {}
            });
        }
    }

    /** Lượt điểm danh ghi theo ngày Việt Nam nên báo cáo cũng phải theo, dù máy đặt múi giờ khác. */
    private static String today() {
        SimpleDateFormat day = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        day.setTimeZone(SmartSchedulePlanner.ZONE);
        return day.format(new java.util.Date());
    }

    private void switchToDayMode() {
        isSemesterMode = false;

        if (singleDaySelectedDate == null) {
            singleDaySelectedDate = today();
        }
        filterStartDate = singleDaySelectedDate;
        filterEndDate = singleDaySelectedDate;

        btnSelectDateRange.setText("Ngày: " + singleDaySelectedDate);
        btnSelectDateRange.setEnabled(true);
        btnSelectDateRange.setAlpha(1f);

        applyFilterAndRefresh();
    }

    private void switchToSemesterMode() {
        isSemesterMode = true;

        String[] range = dbHelper.getSubjectSemesterRange(currentSubjectId);
        if (range != null && range[0] != null && range[1] != null) {
            filterStartDate = range[0];
            filterEndDate = range[1];
            btnSelectDateRange.setText("Kì học: " + range[0] + " → " + range[1]);
        } else {
            filterStartDate = null;
            filterEndDate = null;
            btnSelectDateRange.setText("Kì học: Không xác định");
        }

        btnSelectDateRange.setEnabled(false);
        btnSelectDateRange.setAlpha(0.5f);

        applyFilterAndRefresh();
    }

    private void pickSingleDate() {
        Calendar cal = Calendar.getInstance(SmartSchedulePlanner.ZONE);
        final SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        sdf.setTimeZone(SmartSchedulePlanner.ZONE);
        sdf.setLenient(false);
        if (singleDaySelectedDate != null) {
            try {
                java.util.Date selectedDate = sdf.parse(singleDaySelectedDate);
                if (selectedDate != null) cal.setTime(selectedDate);
            } catch (java.text.ParseException invalidDate) {
                // Giữ ngày hôm nay nếu ngày đã lưu không hợp lệ.
            }
        }

        new DatePickerDialog(this, (view, year, month, dayOfMonth) -> {
            cal.set(year, month, dayOfMonth);
            String pickedDate = sdf.format(cal.getTime());
            singleDaySelectedDate = pickedDate;
            filterStartDate = pickedDate;
            filterEndDate = pickedDate;
            btnSelectDateRange.setText("Ngày: " + pickedDate);
            applyFilterAndRefresh();
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private EmailRecipientRemote recipientRemote;

    private int recipientRequests;
    private boolean refreshRecipients;
    private boolean sendingReport;

    private void showRecipients() {
        emailAdapter.notifyDataSetChanged();
        checkEmailListEmptyState();
        updateSelectedCount(emailAdapter.getSelectedCount());
    }

    private void beginRecipientRequest() {
        recipientRequests++;
        btnAddEmail.setEnabled(false);
        btnImportEmailCsv.setEnabled(false);
        btnSendEmail.setEnabled(false);
    }

    private void finishRecipientRequest() {
        if (--recipientRequests != 0) return;
        if (refreshRecipients) {
            refreshRecipients = false;
            loadServerRecipients();
            return;
        }
        btnAddEmail.setEnabled(true);
        btnImportEmailCsv.setEnabled(true);
        btnSendEmail.setEnabled(!sendingReport);
    }

    private EmailRecipientRemote.Result<Boolean> recipientSyncResult(String action) {
        beginRecipientRequest();
        return new EmailRecipientRemote.Result<Boolean>() {
            @Override public void onSuccess(Boolean value) {
                runOnUiThread(() -> {
                    if (!isDestroyed() && !isFinishing()) finishRecipientRequest();
                });
            }
            @Override public void onError(String code, int status) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    AppNotice.makeText(AttendanceManagementActivity.this,
                            "Không " + action + " được người nhận trên máy chủ: "
                                    + UserErrorMessages.recipientError(code, status), Toast.LENGTH_LONG).show();
                    refreshRecipients = true;
                    finishRecipientRequest();
                });
            }
        };
    }

    private void loadServerRecipients() {
        if (!recipientRemote.isAvailable()
                || !AccessPolicy.can(dbHelper, AccessPolicy.Action.EMAIL_SEND, currentSubjectId)) return;
        beginRecipientRequest();
        recipientRemote.load(currentSubjectId, new EmailRecipientRemote.Result<List<EmailRecipient>>() {
            @Override public void onSuccess(List<EmailRecipient> items) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    emailRecipientList.clear();
                    emailRecipientList.addAll(items);
                    showRecipients();
                    finishRecipientRequest();
                });
            }
            @Override public void onError(String code, int status) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    finishRecipientRequest();
                    btnSendEmail.setEnabled(false);
                    AppNotice.makeText(AttendanceManagementActivity.this,
                            UserErrorMessages.recipientError(code, status), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void addRecipients(List<EmailRecipient> recipients) {
        if (!isOnlineReport()) {
            emailRecipientList.addAll(recipients);
            showRecipients();
            return;
        }
        if (!recipientRemote.isAvailable()) {
            AppNotice.makeText(this, "Hãy đăng nhập lại để lưu người nhận.", Toast.LENGTH_LONG).show();
            return;
        }
        beginRecipientRequest();
        recipientRemote.addAll(currentSubjectId, recipients, new EmailRecipientRemote.Result<Integer>() {
            @Override public void onSuccess(Integer saved) {
                complete("Đã lưu " + saved + " người nhận trên máy chủ.");
            }
            @Override public void onError(String code, int status) {
                complete(UserErrorMessages.recipientError(code, status));
            }
            private void complete(String message) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    AppNotice.makeText(AttendanceManagementActivity.this, message, Toast.LENGTH_LONG).show();
                    refreshRecipients = true;
                    finishRecipientRequest();
                });
            }
        });
    }

    private void setupEmailComponent() {
        recipientRemote = new EmailRecipientRemote(this);
        recyclerEmailList.setLayoutManager(new LinearLayoutManager(this));
        recyclerEmailList.setHasFixedSize(true);
        recyclerEmailList.setItemViewCacheSize(20);
        emailAdapter = new EmailRecipientAdapter(this, emailRecipientList);

        emailAdapter.setOnRecipientActionListener(new EmailRecipientAdapter.OnRecipientActionListener() {
            @Override
            public void onDeleteClick(EmailRecipient recipient) {
                if (recipientRemote.isAvailable() && recipient.getEmailId() > 0) {
                    recipientRemote.delete(currentSubjectId, recipient.getEmailId(), recipientSyncResult("xóa"));
                }
                emailRecipientList.remove(recipient);
                emailAdapter.notifyDataSetChanged();
                checkEmailListEmptyState();
                updateSelectedCount(emailAdapter.getSelectedCount());
            }

            @Override
            public void onSelectionChanged(int selectedCount) {
                updateSelectedCount(selectedCount);
            }

            @Override
            public void onRecipientSelectionChanged(EmailRecipient recipient) {
                if (recipientRemote.isAvailable() && recipient.getEmailId() > 0) {
                    recipientRemote.setSelected(currentSubjectId, recipient, recipientSyncResult("cập nhật"));
                }
            }
        });
        loadServerRecipients();

        recyclerEmailList.setAdapter(emailAdapter);

        btnAddEmail.setOnClickListener(v -> {
            String email = editEmailAddress.getText().toString().trim();
            String name = editRecipientName.getText().toString().trim();

            if (email.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                AppNotice.makeText(this, "Địa chỉ email không hợp lệ!", Toast.LENGTH_SHORT).show();
                return;
            }
            if (hasEmailRecipient(email)) {
                AppNotice.makeText(this, "Email này đã có trong danh sách người nhận",
                        Toast.LENGTH_SHORT).show();
                return;
            }

            EmailRecipient recipient = new EmailRecipient();
            recipient.setEmailAddress(email);
            recipient.setRecipientName(name.isEmpty() ? "Người nhận" : name);
            recipient.setSelected(true);

            addRecipients(java.util.Collections.singletonList(recipient));

            editEmailAddress.setText("");
            editRecipientName.setText("");
        });

        btnImportEmailCsv.setOnClickListener(v -> {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.EMAIL_SEND, currentSubjectId)) {
                AppNotice.makeText(this, "Chỉ quản trị viên được nhập email báo cáo", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
            intent.setType("text/*");
            startActivityForResult(intent, REQUEST_CODE_IMPORT_EMAIL_CSV);
        });

        checkBoxSelectAll.setOnClickListener(buttonView -> {
            if (emailAdapter != null) {
                emailAdapter.selectAll(checkBoxSelectAll.isChecked());
            }
        });

        btnSendEmail.setOnClickListener(v -> {
            if (!ensureReportAccess()) return;
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.EMAIL_SEND, currentSubjectId)) {
                AppNotice.makeText(this, "Chỉ quản trị viên được gửi email báo cáo", Toast.LENGTH_SHORT).show();
                return;
            }
            com.iritech.irissample.sync.data.AndroidSyncPrefs syncPrefs =
                    new com.iritech.irissample.sync.data.AndroidSyncPrefs(this);
            boolean useServer = syncPrefs.isServerMode();
            if (useServer && (syncPrefs.getAuthToken() == null
                    || syncPrefs.getAuthToken().trim().isEmpty())) {
                AppNotice.makeText(this, "Hãy đăng nhập bằng tài khoản máy chủ để gửi email báo cáo",
                        Toast.LENGTH_LONG).show();
                return;
            }
            if (useServer) {
                String[] selection = emailAdapter.getSelectedEmails();
                if (selection.length == 0 || selection.length > 20) {
                    AppNotice.makeText(this, "Chọn từ 1 đến 20 người nhận.", Toast.LENGTH_LONG).show();
                    return;
                }
                sendingReport = true;
                AppNotice.makeText(this, "Đang gửi yêu cầu gửi báo cáo tới máy chủ...", Toast.LENGTH_SHORT).show();
                final CharSequence serverButtonText = btnSendEmail.getText();
                btnSendEmail.setEnabled(false);
                btnSendEmail.setText(R.string.report_email_sending);
                EmailService.sendSubjectReport(this, currentSubjectId, filterStartDate, filterEndDate, selection,
                        new EmailService.EmailCallback() {
                    @Override public void onSuccess() {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            sendingReport = false;
                            btnSendEmail.setEnabled(recipientRequests == 0);
                            btnSendEmail.setText(serverButtonText);
                            AppNotice.makeText(AttendanceManagementActivity.this,
                                    "Gửi email báo cáo thành công!", Toast.LENGTH_LONG).show();
                        });
                    }
                    @Override public void onError(String error) {
                        runOnUiThread(() -> {
                            if (isDestroyed() || isFinishing()) return;
                            sendingReport = false;
                            btnSendEmail.setEnabled(recipientRequests == 0);
                            btnSendEmail.setText(serverButtonText);
                            if (recipientRequests == 0) loadServerRecipients();
                            AppNotice.makeText(AttendanceManagementActivity.this,
                                    "Gửi email thất bại: " + error, Toast.LENGTH_LONG).show();
                        });
                    }
                });
                return;
            }
            // ĐÃ SỬA: Ràng buộc yêu cầu xuất file CSV trước khi gửi
            if (!isFileExported) {
                AppNotice.makeText(this, "Hãy xuất tệp CSV trước (⋮ > Xuất tệp CSV) rồi gửi email!", Toast.LENGTH_LONG).show();
                return;
            }

            String[] recipients = emailAdapter.getSelectedEmails();
            if (recipients == null || recipients.length == 0) {
                AppNotice.makeText(this, "Nhập địa chỉ email, bấm Thêm vào danh sách và chọn ít nhất một email để gửi báo cáo", Toast.LENGTH_LONG).show();
                return;
            }

            java.io.File reportDir = new java.io.File(getCacheDir(), "attendance_reports");
            if (!reportDir.isDirectory() && !reportDir.mkdirs()) {
                AppNotice.makeText(this, "Không tạo được thư mục báo cáo", Toast.LENGTH_SHORT).show();
                return;
            }
            java.io.File tempCsvFile;
            try {
                tempCsvFile = java.io.File.createTempFile("BaoCaoDiemDanh_", ".csv", reportDir);
            } catch (java.io.IOException e) {
                AppNotice.makeText(this, "Lỗi khi tạo tệp đính kèm!", Toast.LENGTH_SHORT).show();
                return;
            }
            try {
                writeAttachmentCsv(tempCsvFile);
            } catch (java.io.IOException | SecurityException e) {
                tempCsvFile.delete();
                AppNotice.makeText(this, "Lỗi khi tạo tệp đính kèm!", Toast.LENGTH_SHORT).show();
                return;
            }

            String subject = "Báo cáo điểm danh môn: " + currentSubjectName;
            if (!useServer) {
                Uri attachment = FileProvider.getUriForFile(this,
                        BuildConfig.APPLICATION_ID + ".fileprovider", tempCsvFile);
                Intent mailIntent = new Intent(Intent.ACTION_SEND);
                mailIntent.setType("message/rfc822");
                mailIntent.putExtra(Intent.EXTRA_EMAIL, recipients);
                mailIntent.putExtra(Intent.EXTRA_SUBJECT, subject);
                mailIntent.putExtra(Intent.EXTRA_TEXT, "Đính kèm báo cáo điểm danh môn "
                        + currentSubjectName + ".");
                mailIntent.putExtra(Intent.EXTRA_STREAM, attachment);
                mailIntent.setClipData(ClipData.newRawUri("Báo cáo điểm danh", attachment));
                mailIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try {
                    startActivity(Intent.createChooser(mailIntent, "Chọn ứng dụng email để gửi báo cáo"));
                } catch (ActivityNotFoundException e) {
                    tempCsvFile.delete();
                    AppNotice.makeText(this, "Chưa có ứng dụng email để gửi báo cáo",
                            Toast.LENGTH_LONG).show();
                }
                return;
            }
        });
    }

    private void setupAttendanceComponent() {
        recyclerAttendanceList.setLayoutManager(new LinearLayoutManager(this));
        recyclerAttendanceList.setHasFixedSize(true);
        recyclerAttendanceList.setItemViewCacheSize(20);
        attendanceAdapter = new AttendanceRecordAdapter(this, displayRecordList);
        attendanceAdapter.setOnItemClickListener(this::showStudentStatsDialog);
        recyclerAttendanceList.setAdapter(attendanceAdapter);

    }

    private void setupReportFilters(@Nullable Bundle state) {
        if (state != null) reportSort = Math.max(0, Math.min(SORTS.length - 1, state.getInt("report_sort")));
        android.widget.Spinner sort = findViewById(R.id.spinnerReportSort);
        android.widget.ArrayAdapter<String> labels = new android.widget.ArrayAdapter<>(this,
                R.layout.item_instructor_selected, SORTS);
        labels.setDropDownViewResource(R.layout.item_instructor_dropdown);
        sort.setAdapter(labels);
        sort.setSelection(reportSort);
        sort.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (reportSort == position) return;
                reportSort = position;
                filterAttendanceList();
            }
            @Override public void onNothingSelected(android.widget.AdapterView<?> parent) { }
        });
        View panel = findViewById(R.id.layoutReportFilters);
        findViewById(R.id.btnReportFilters).setOnClickListener(v -> FilterSheet.open(this, this, panel, () -> {
            viewModeTabLayout.getTabAt(0).select();
            sort.setSelection(0);
        }));
    }

    private void loadSubjectInfo() {
        SQLiteDatabase db = dbHelper.getReadableDatabase();

        String query = "SELECT s." + DatabaseHelper.COL_SUBJECT_NAME + ", s." + DatabaseHelper.COL_TIME_SLOT + ", a." + DatabaseHelper.COL_ADMIN_FULL_NAME +
                " FROM " + DatabaseHelper.TABLE_SUBJECTS + " s" +
                " LEFT JOIN " + DatabaseHelper.TABLE_ADMIN + " a ON s." + DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID + " = a." + DatabaseHelper.COL_ADMIN_ID +
                " WHERE s." + DatabaseHelper.COL_SUBJECT_ID + " = ?";

        try (Cursor subjectCursor = db.rawQuery(query, new String[]{currentSubjectId})) {
            if (subjectCursor.moveToFirst()) {
                currentSubjectName = subjectCursor.getString(0);
                subjectTimeSlotStr = subjectCursor.getString(1);
                currentInstructorName = subjectCursor.getString(2);

                if (currentInstructorName == null) {
                    currentInstructorName = "Chưa phân công";
                }
                if (subjectTimeSlotStr == null) subjectTimeSlotStr = "";

                if (textSubjectInfo != null) {
                    textSubjectInfo.setText("Môn học: " + currentSubjectName);
                }
            }
        }

    }

    private void updateLocalCount(AttendanceSummary summary) {
        int count = 0;
        for (AttendanceSummary.Row row : summary.rows) count += row.attended;
        localRecordCount = "Số lượt điểm danh: " + count;
        if (textRecordCount != null) textRecordCount.setText(localRecordCount);
    }

    private void applyFilterAndRefresh() {
        // ĐÃ SỬA: Reset cờ hiệu khi thay đổi tiêu chí bộ lọc thông tin
        isFileExported = false;

        loadAttendanceRecords();
        refreshServerSummary();
        if (subTabLayout.getSelectedTabPosition() == 0) {
            calculateAndShowChart();
        }
    }

    private void refreshServerSummary() {
        if (summaryCall != null) summaryCall.cancel();
        serverSummary = null;
        if (textRecordCount == null || !isOnlineReport()) return;
        textRecordCount.setText("Trên máy · " + localRecordCount);
        if (!TermApi.allowed(this, currentSubjectId, false) || !ensureReportAccess()) return;
        final String path;
        try {
            path = SubjectRemote.summaryPath(filterStartDate, filterEndDate);
        } catch (IllegalArgumentException invalidRange) {
            return;
        }
        summaryCall = TermApi.request(this, currentSubjectId, path, null, (data, error) -> {
            if (isFinishing() || isDestroyed() || data == null || !ensureReportAccess()) return;
            try {
                serverSummary = new SubjectRemote.Summary(currentSubjectId, data);
                textRecordCount.setText(serverSummary.label());
            } catch (org.json.JSONException invalid) {
                // Keep the labelled, locally synchronized count when the response is incomplete.
            }
        });
    }

    private AttendanceTimeUtils.TimeWindow reportTimeWindow;

    private String[] computeStartTimeWindow() {
        reportTimeWindow = null;
        if (AttendanceTimeUtils.isValidTimeSlot(subjectTimeSlotStr)) {
            reportTimeWindow = AttendanceTimeUtils.parseTimeSlot(subjectTimeSlotStr);
            return new String[]{reportTimeWindow.startTime, reportTimeWindow.onTimeLimit};
        }
        // Preserve the legacy reporting fallback for subjects without a schedule.
        return new String[]{"08:00:00", "08:15:00"};
    }

    private String classifyCheckinStatus(String checkinTime, String startTimeStart, String startTimeLimit) {
        if (checkinTime == null) {
            return AttendanceRecord.STATUS_ON_TIME;
        }
        if (reportTimeWindow != null) {
            try {
                return AttendanceTimeUtils.isLateRecordedCheckin(checkinTime, reportTimeWindow)
                        ? AttendanceRecord.STATUS_LATE : AttendanceRecord.STATUS_ON_TIME;
            } catch (RuntimeException invalidLegacyTime) {
                // Existing malformed legacy rows remain readable until session migration.
            }
        }
        if (checkinTime.compareTo(startTimeLimit) > 0) {
            return AttendanceRecord.STATUS_LATE;
        }
        return AttendanceRecord.STATUS_ON_TIME;
    }

    private boolean isDateInRange(String dateStr, String startStr, String endStr) {
        if (dateStr == null) return false;
        if (startStr == null || endStr == null) return true;
        try {
            SimpleDateFormat sdf = new SimpleDateFormat("yyyyMMdd", Locale.ROOT);
            sdf.setLenient(false);
            String dateKey = DatabaseHelper.dateKey(dateStr);
            String startKey = DatabaseHelper.dateKey(startStr);
            String endKey = DatabaseHelper.dateKey(endStr);
            if (!dateKey.matches("[0-9]{8}") || !startKey.matches("[0-9]{8}")
                    || !endKey.matches("[0-9]{8}")) return false;
            java.util.Date d = sdf.parse(dateKey);
            java.util.Date start = sdf.parse(startKey);
            java.util.Date end = sdf.parse(endKey);
            if (d == null || start == null || end == null) return false;
            return !d.before(start) && !d.after(end);
        } catch (Exception e) {
            return false;
        }
    }

    private boolean isOnlineReport() {
        return syncPrefs != null && syncPrefs.isServerMode();
    }

    private String displayCheckinDate(String date) {
        if (date != null && date.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return date.substring(8) + "/" + date.substring(5, 7) + "/" + date.substring(0, 4);
        }
        return date;
    }

    private void loadAttendanceRecords() {
        fullRecordList.clear();

        if (isSemesterMode) {
            loadSemesterAggregateRecords();
            displayRecordList.clear();
            displayRecordList.addAll(fullRecordList);
            filterAttendanceList();
            return;
        }

        AttendanceSummary summary = AttendanceSummary.load(dbHelper.getReadableDatabase(), currentSubjectId,
                filterStartDate, filterEndDate);
        updateLocalCount(summary);
        dailySessions = summary.totalSessions;
        hasCheckinDataForPeriod = dailySessions > 0;
        fullRecordList.addAll(dayRecords(summary));
        displayRecordList.clear();
        displayRecordList.addAll(fullRecordList);
        filterAttendanceList();
    }

    private int dailySessions;

    // Same roster, exclusions and first scan per shift for screen, PDF and CSV.
    private List<AttendanceRecord> dayRecords(AttendanceSummary summary) {
        List<AttendanceRecord> records = new ArrayList<>();
        String[] window = computeStartTimeWindow();
        for (String label : summary.sessionDays) {
            String key = AttendanceAdjustments.key(label);
            for (AttendanceSummary.Row row : summary.rows) {
                if (!row.eligible(label)) continue;
                String time = row.firstTimes.get(key);
                String status;
                if (time == null) status = row.excusedDays.containsKey(label)
                        ? AttendanceRecord.STATUS_EXCUSED : AttendanceRecord.STATUS_ABSENT;
                else status = isLate(key, time, window) ? AttendanceRecord.STATUS_LATE : AttendanceRecord.STATUS_ON_TIME;
                AttendanceRecord record = new AttendanceRecord(row.studentId, row.fullName, status, label, time);
                if (summary.totalSessions > 1 || label.length() > 10)
                    record.setShift(label.length() > 10 ? label.substring(11) : "Ca đầu");
                records.add(record);
            }
        }
        Collections.sort(records, (a, b) -> a.getFullName().compareToIgnoreCase(b.getFullName()));
        return records;
    }

    private int semesterSessions;

    private int lateSessions(AttendanceSummary.Row row, String[] window) {
        int late = 0;
        for (Map.Entry<String,String> entry : row.firstTimes.entrySet()) {
            if (isLate(entry.getKey(), entry.getValue(), window)) late++;
        }
        return late;
    }

    private boolean isLate(String slot, String time, String[] window) {
        if (slot.length() == 8 || time.length() < 5)
            return AttendanceRecord.STATUS_LATE.equals(classifyCheckinStatus(time, window[0], window[1]));
        int start = Integer.parseInt(slot.substring(9, 11)) * 60 + Integer.parseInt(slot.substring(12));
        if (!time.matches("[0-9]{2}:[0-9]{2}(:[0-9]{2})?")) return false;
        int seconds = Integer.parseInt(time.substring(0, 2)) * 3600 + Integer.parseInt(time.substring(3, 5)) * 60;
        if (time.length() == 8) seconds += Integer.parseInt(time.substring(6));
        return seconds > (start + 15) * 60;
    }

    private void loadSemesterAggregateRecords() {
        AttendanceSummary summary = AttendanceSummary.load(dbHelper.getReadableDatabase(), currentSubjectId,
                filterStartDate, filterEndDate);
        updateLocalCount(summary);
        semesterSessions = summary.totalSessions;
        String[] window = computeStartTimeWindow();
        for (AttendanceSummary.Row row : summary.rows) {
            int late = lateSessions(row, window);
            AttendanceRecord record = new AttendanceRecord(row.studentId, row.fullName, row.attended - late,
                    late, row.absent(), row.total);
            record.setExcusedSessionCount(row.excused());
            fullRecordList.add(record);
        }
    }

    private void calculateAndShowChart() {
        AttendanceSummary summary = AttendanceSummary.load(dbHelper.getReadableDatabase(), currentSubjectId,
                filterStartDate, filterEndDate);
        int totalClassStudents = summary.rows.size();
        int ignoredHere = summary.ignoredDays.size();
        List<String> sessionDates = summary.sessionDays;
        TextView adjustments = findViewById(R.id.textReportAdjustments);
        if (adjustments != null) adjustments.setVisibility(View.GONE);
        if (sessionDates.isEmpty()) {
            if (txtNoChartDataMessage != null) txtNoChartDataMessage.setText(ignoredHere > 0
                    ? "Buổi này đã được loại khỏi thống kê.\nMở ⋮ > Các buổi đã điểm danh để khôi phục."
                    : isOnlineReport() ? "Chưa có dữ liệu trên máy để phân tích đúng giờ và đi muộn."
                    : "Không có dữ liệu điểm danh cho thời gian này.");
            pieChartAttendance.setVisibility(View.GONE);
            if (txtNoChartDataMessage != null) txtNoChartDataMessage.setVisibility(View.VISIBLE);

            txtStatRow1.setText(String.format(Locale.getDefault(), "%d SV", totalClassStudents));
            String zero = isSemesterMode ? "0%" : "0 SV";
            txtStatRow2.setText(zero);
            txtStatRow3.setText(zero);
            txtStatRow4.setText(zero);
            return;
        }

        pieChartAttendance.setVisibility(View.VISIBLE);
        if (txtNoChartDataMessage != null) txtNoChartDataMessage.setVisibility(View.GONE);

        int globalOnTimeCount = 0;
        int globalLateCount = 0;
        int globalAbsentCount = 0;
        int globalExcusedCount = 0;

        String[] timeWindow = computeStartTimeWindow();
        for (AttendanceSummary.Row row : summary.rows) {
            int late = lateSessions(row, timeWindow);
            globalLateCount += late;
            globalOnTimeCount += row.attended - late;
            globalAbsentCount += row.absent();
            globalExcusedCount += row.excused();
        }

        int grandTotalEvaluations = globalOnTimeCount + globalLateCount + globalAbsentCount + globalExcusedCount;
        if (grandTotalEvaluations == 0) {
            grandTotalEvaluations = totalClassStudents > 0 ? totalClassStudents : 1;
        }

        double onTimePercent = (globalOnTimeCount * 100.0) / grandTotalEvaluations;
        double latePercent = (globalLateCount * 100.0) / grandTotalEvaluations;
        double absentPercent = (globalAbsentCount * 100.0) / grandTotalEvaluations;

        if (isSemesterMode) {
            txtStatRow1.setText(String.format(Locale.getDefault(), "%d SV", totalClassStudents));
            txtStatRow2.setText(String.format(Locale.getDefault(), "%.0f%%", onTimePercent));
            txtStatRow3.setText(String.format(Locale.getDefault(), "%.0f%%", latePercent));
            txtStatRow4.setText(String.format(Locale.getDefault(), "%.0f%%", absentPercent));
        } else {
            int displayTotal = (totalClassStudents > 0) ? totalClassStudents : (globalOnTimeCount + globalLateCount);
            txtStatRow1.setText(String.format(Locale.getDefault(), "%d SV", displayTotal));
            String unit = summary.totalSessions > 1 ? "%d lượt" : "%d SV";
            txtStatRow2.setText(String.format(Locale.getDefault(), unit, globalOnTimeCount));
            txtStatRow3.setText(String.format(Locale.getDefault(), unit, globalLateCount));
            txtStatRow4.setText(String.format(Locale.getDefault(), unit, globalAbsentCount));
        }

        String notes = (!isSemesterMode && summary.totalSessions > 1
                ? "Biểu đồ tính theo lượt của " + summary.totalSessions + " ca.\n" : "")
                + (globalExcusedCount > 0 ? "Vắng có phép: " + globalExcusedCount + " lượt (không tính vắng)" : "")
                + (globalExcusedCount > 0 && ignoredHere > 0 ? "\n" : "")
                + (ignoredHere > 0 ? "Đã loại " + ignoredHere + " buổi quét nhầm khỏi thống kê" : "");
        if (adjustments != null) {
            if (isOnlineReport()) notes = "Biểu đồ theo dữ liệu trên máy."
                    + (notes.isEmpty() ? "" : "\n" + notes);
            adjustments.setText(notes);
            adjustments.setVisibility(notes.isEmpty() ? View.GONE : View.VISIBLE);
        }

        List<PieEntry> entries = new ArrayList<>();
        entries.add(new PieEntry(globalOnTimeCount, "Đúng giờ"));
        entries.add(new PieEntry(globalLateCount, "Đi muộn"));
        entries.add(new PieEntry(globalAbsentCount, "Vắng mặt"));
        if (globalExcusedCount > 0) entries.add(new PieEntry(globalExcusedCount, "Có phép"));

        PieDataSet dataSet = new PieDataSet(entries, "");
        dataSet.setColors(ContextCompat.getColor(this, R.color.colorSuccess), ContextCompat.getColor(this, R.color.colorWarning), ContextCompat.getColor(this, R.color.colorError), ContextCompat.getColor(this, R.color.colorInfo));
        dataSet.setSliceSpace(3f);
        dataSet.setSelectionShift(6f);
        dataSet.setValueTextColor(ContextCompat.getColor(this, R.color.chart_value_text));
        dataSet.setValueTextSize(14f);

        PieData pieData = new PieData(dataSet);
        final int finalGrand = grandTotalEvaluations;

        pieData.setValueFormatter(new ValueFormatter() {
            @Override
            public String getFormattedValue(float value) {
                if (value <= 0) return "";
                double percent = (value * 100.0) / finalGrand;
                // Small slices have too little room for readable percentage labels.
                if (percent < 5) return "";
                return String.format(Locale.getDefault(), "%.0f%%", percent);
            }
        });

        pieChartAttendance.setData(pieData);
        pieChartAttendance.setUsePercentValues(false);
        pieChartAttendance.getDescription().setEnabled(false);
        // Donut with the overall presence rate in the middle; colors follow the light/dark theme.
        pieChartAttendance.setDrawHoleEnabled(true);
        pieChartAttendance.setHoleRadius(58f);
        pieChartAttendance.setTransparentCircleRadius(62f);
        pieChartAttendance.setHoleColor(ContextCompat.getColor(this, R.color.colorCard));
        pieChartAttendance.setTransparentCircleColor(ContextCompat.getColor(this, R.color.colorCard));
        pieChartAttendance.setTransparentCircleAlpha(90);
        double presentPercent = ((globalOnTimeCount + globalLateCount) * 100.0) / finalGrand;
        android.text.SpannableString center = new android.text.SpannableString(String.format(Locale.getDefault(),
                "%.0f%%\nCó mặt", presentPercent));
        int split = center.toString().indexOf('\n');
        center.setSpan(new android.text.style.RelativeSizeSpan(1.9f), 0, split, 0);
        center.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD), 0, split, 0);
        center.setSpan(new android.text.style.ForegroundColorSpan(ContextCompat.getColor(this, R.color.colorTextSecondary)),
                split, center.length(), 0);
        pieChartAttendance.setCenterText(center);
        pieChartAttendance.setCenterTextSize(14f);
        pieChartAttendance.setCenterTextColor(ContextCompat.getColor(this, R.color.colorTextPrimary));
        pieChartAttendance.setDrawCenterText(true);
        pieChartAttendance.setExtraOffsets(4f, 4f, 4f, 4f);
        // Status names belong in the legend; zero-value entries share an angle
        // and their labels overlap when drawn directly on the chart.
        pieChartAttendance.setDrawEntryLabels(false);
        pieChartAttendance.setEntryLabelColor(Color.WHITE);
        pieChartAttendance.setEntryLabelTextSize(12f);
        pieChartAttendance.setRotationEnabled(true);
        pieChartAttendance.setHighlightPerTapEnabled(true);

        Legend legend = pieChartAttendance.getLegend();
        legend.setEnabled(true);
        legend.setVerticalAlignment(Legend.LegendVerticalAlignment.BOTTOM);
        legend.setHorizontalAlignment(Legend.LegendHorizontalAlignment.CENTER);
        legend.setOrientation(Legend.LegendOrientation.HORIZONTAL);
        legend.setDrawInside(false);
        legend.setWordWrapEnabled(true);
        legend.setTextSize(13f);
        legend.setTextColor(ContextCompat.getColor(this, R.color.colorTextSecondary));
        legend.setXEntrySpace(15f);
        legend.setYOffset(5f);

        List<com.github.mikephil.charting.components.LegendEntry> legendEntries = new ArrayList<>();
        legendEntries.add(new com.github.mikephil.charting.components.LegendEntry("Đúng giờ", Legend.LegendForm.CIRCLE, 10f, 2f, null, ContextCompat.getColor(this, R.color.colorSuccess)));
        legendEntries.add(new com.github.mikephil.charting.components.LegendEntry("Đi muộn", Legend.LegendForm.CIRCLE, 10f, 2f, null, ContextCompat.getColor(this, R.color.colorWarning)));
        legendEntries.add(new com.github.mikephil.charting.components.LegendEntry("Vắng mặt", Legend.LegendForm.CIRCLE, 10f, 2f, null, ContextCompat.getColor(this, R.color.colorError)));
        if (globalExcusedCount > 0) legendEntries.add(new com.github.mikephil.charting.components.LegendEntry("Có phép", Legend.LegendForm.CIRCLE, 10f, 2f, null, ContextCompat.getColor(this, R.color.colorInfo)));
        legend.setCustom(legendEntries);

        pieChartAttendance.animateY(800);
        pieChartAttendance.invalidate();
    }

    private int countStatus(String status) {
        int count = 0;
        for (AttendanceRecord record : fullRecordList) {
            if (isSemesterMode ? record.sessionCount(status) > 0 : status.equals(record.getStatus())) count++;
        }
        return isSemesterMode || hasCheckinDataForPeriod ? count : 0;
    }

    private void showStatusChips() {
        String[] labels = new String[STATUSES.length];
        for (int i = 0; i < labels.length; i++) labels[i] = STATUS_NAMES[i] + " (" + countStatus(STATUSES[i]) + ")";
        this.<FilterChips>findViewById(R.id.reportStatusChips).show(labels, selectedStatus, index -> {
            selectedStatus = index;
            filterAttendanceList();
        });
        findViewById(R.id.btnReportFilters).setSelected(isSemesterMode || reportSort != 0);
    }

    private void filterAttendanceList() {
        String targetStatus = STATUSES[selectedStatus];
        showStatusChips();
        List<AttendanceRecord> filteredList = new ArrayList<>();

        if (isSemesterMode) {
            filteredList.addAll(fullRecordList);
        } else {
            for (AttendanceRecord r : fullRecordList) {
                boolean matchesStatus = targetStatus.equals(r.getStatus());
                if (matchesStatus) {
                    filteredList.add(r);
                }
            }
        }

        if (!isSemesterMode && !hasCheckinDataForPeriod) {
            textEmptyAttendanceList.setText("Không có dữ liệu điểm danh cho thời gian này.");
            textEmptyAttendanceList.setVisibility(View.VISIBLE);
            recyclerAttendanceList.setVisibility(View.GONE);
        } else if (fullRecordList.isEmpty()) {
            textEmptyAttendanceList.setText("Không có dữ liệu điểm danh cho thời gian này.");
            textEmptyAttendanceList.setVisibility(View.VISIBLE);
            recyclerAttendanceList.setVisibility(View.GONE);
        } else if (filteredList.isEmpty()) {
            String statusLabel = STATUS_NAMES[selectedStatus].toLowerCase(Locale.ROOT);
            textEmptyAttendanceList.setText("Không có sinh viên nào " + statusLabel + ".");
            textEmptyAttendanceList.setVisibility(View.VISIBLE);
            recyclerAttendanceList.setVisibility(View.GONE);
        } else {
            textEmptyAttendanceList.setVisibility(View.GONE);
            recyclerAttendanceList.setVisibility(View.VISIBLE);
        }

        if (reportSort == 1) Collections.sort(filteredList, (a, b) ->
                String.valueOf(a.getFullName()).compareToIgnoreCase(String.valueOf(b.getFullName())));
        if (reportSort == 2) Collections.sort(filteredList, (a, b) ->
                a.getStudentId().compareToIgnoreCase(b.getStudentId()));
        displayRecordList.clear();
        displayRecordList.addAll(filteredList);
        if (attendanceAdapter != null) {
            attendanceAdapter.setDisplayStatus(targetStatus);
            attendanceAdapter.notifyDataSetChanged();
        }

        if (isSemesterMode) {
            textViewStats.setVisibility(View.GONE);
        } else {
            textViewStats.setVisibility(View.VISIBLE);
            String statusLabel = STATUS_NAMES[selectedStatus].toLowerCase(Locale.ROOT);

            int displayCount = hasCheckinDataForPeriod ? filteredList.size() : 0;
            textViewStats.setText("Tổng số (" + statusLabel + "): " + displayCount + (dailySessions > 1 ? " lượt" : " sinh viên"));
        }
    }

    private void showStudentStatsDialog(AttendanceRecord record) {
        if (isOnlineReport() && !ensureReportAccess()) return;
        if (serverSummary != null && isOnlineReport()) {
            String stats = serverSummary.students.get(record.getStudentId());
            new AlertDialog.Builder(this).setTitle(record.getFullName())
                    .setMessage("MSSV: " + record.getStudentId() + "\n" + btnSelectDateRange.getText()
                            + "\n\n" + (stats == null ? "Không có trong báo cáo chuyên cần hiện tại."
                            : stats + "\nSố buổi đã kết thúc: " + serverSummary.sessions))
                    .setPositiveButton("Đóng", null).show();
            return;
        }
        int onTimeCount;
        int lateCount;
        int absentCount;
        int excusedCount;
        int totalSessions;

        if (record.isSemesterAggregate()) {
            excusedCount = record.getExcusedSessionCount();
            onTimeCount = record.getOnTimeSessionCount();
            lateCount = record.getLateSessionCount();
            absentCount = record.getAbsentSessionCount();
            totalSessions = record.getTotalSessionCount();
        } else {
            AttendanceSummary.Row row = AttendanceSummary.of(dbHelper, currentSubjectId).row(record.getStudentId());
            if (row == null) return;
            lateCount = lateSessions(row, computeStartTimeWindow());
            onTimeCount = row.attended - lateCount;
            totalSessions = row.total;
            excusedCount = row.excused();
            absentCount = row.absent();
        }

        View dialogView = LayoutInflater.from(this).inflate(R.layout.dialog_student_attendance_stats, null);
        TextView tvName = dialogView.findViewById(R.id.dialogStudentName);
        TextView tvId = dialogView.findViewById(R.id.dialogStudentId);
        TextView tvOnTime = dialogView.findViewById(R.id.dialogOnTimeCount);
        TextView tvLate = dialogView.findViewById(R.id.dialogLateCount);
        TextView tvAbsent = dialogView.findViewById(R.id.dialogAbsentCount);
        TextView tvTotal = dialogView.findViewById(R.id.dialogTotalSessions);

        tvName.setText(record.getFullName());
        tvId.setText("MSSV: " + record.getStudentId());
        tvOnTime.setText(onTimeCount + " buổi");
        tvLate.setText(lateCount + " buổi");
        tvAbsent.setText(absentCount + " buổi");
        tvTotal.setText("Tổng số buổi học: " + totalSessions
                + (excusedCount == 0 ? "" : " • Có phép: " + excusedCount));

        new AlertDialog.Builder(this)
                .setView(dialogView)
                .setPositiveButton("Đóng", null)
                .show();
    }

    private void showMissingToday() {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)) return;
        String today = today();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String slot = AttendanceRecorder.currentSlot(db, currentSubjectId, DatabaseHelper.dateKey(today), new java.util.Date());
        AttendanceSummary summary = AttendanceSummary.load(db, currentSubjectId, today, today);
        String label = today + slot.substring(8);
        if (summary.ignoredDays.contains(label)) {
            AppNotice.makeText(this, "Ca này đã bị loại khỏi thống kê", Toast.LENGTH_LONG).show();
            return;
        }
        StringBuilder names = new StringBuilder();
        int count = 0;
        for (AttendanceSummary.Row row : summary.rows) {
            if (!row.eligible(label) || row.firstTimes.containsKey(slot) || row.excusedDays.containsKey(label)) continue;
            names.append("\n• ").append(row.fullName).append(" (").append(row.studentId).append(')');
            count++;
        }
        new AlertDialog.Builder(this)
                .setTitle("Chưa điểm danh · " + label)
                .setMessage(count == 0 ? "Không còn sinh viên nào" : count + " sinh viên:" + names)
                .setPositiveButton("Đóng", null).show();
    }

    private void showExportModeDialog() {
        if (!ensureReportAccess()) return;
        String todayOrSelectedDate = (singleDaySelectedDate != null) ? singleDaySelectedDate :
                today();

        CharSequence[] options = new CharSequence[]{
                "Xuất theo ngày (" + todayOrSelectedDate + ")",
                "Xuất theo kì học"
        };

        new AlertDialog.Builder(this)
                .setTitle("Chọn phạm vi xuất dữ liệu")
                .setItems(options, (dialog, which) -> {
                    isFileExported = false;
                    exportMode = (which == 0) ? EXPORT_MODE_DAY : EXPORT_MODE_SEMESTER;
                    checkStoragePermissionAndExport();
                })
                .setNegativeButton("Hủy", null)
                .show();
    }

    private void checkStoragePermissionAndExport() {
        openCreateDocumentPicker(); // SAF grants access to this document without storage permission.
    }

    private String sanitizeDateForFileName(String date) {
        return date != null ? date.replace("/", "-") : "";
    }

    private void openCreateDocumentPicker() {
        if (!ensureReportAccess()) return;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/csv");

        String fileName;
        if (EXPORT_MODE_SEMESTER.equals(exportMode)) {
            String[] range = dbHelper.getSubjectSemesterRange(currentSubjectId);
            String rangeSafe = (range != null && range[0] != null && range[1] != null)
                    ? (sanitizeDateForFileName(range[0]) + "_" + sanitizeDateForFileName(range[1]))
                    : "KyHoc";
            fileName = "DiemDanh_" + currentSubjectId + "_KiHoc_" + rangeSafe + ".csv";
        } else {
            String exportDate = (singleDaySelectedDate != null) ? singleDaySelectedDate :
                    today();
            fileName = "DiemDanh_" + currentSubjectId + "_Ngay_" + sanitizeDateForFileName(exportDate) + ".csv";
        }

        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        startActivityForResult(intent, REQUEST_CODE_CREATE_CSV_DOCUMENT);
    }

    private String joinCsv(String... fields) {
        return CsvReportCells.join(CSV_DELIMITER, fields);
    }

    private void writeLine(OutputStream fos, String line) throws IOException {
        fos.write((line + "\r\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    private boolean ensureReportAccess() {
        boolean allowed = LegacyAttendanceCsvTransfer.allowed(this, getIntent(), currentSubjectId,
                reportIdentity, false);
        if (!allowed) {
            isFileExported = false;
            AppNotice.makeText(this, "Phiên làm việc hoặc quyền truy cập đã thay đổi", Toast.LENGTH_SHORT).show();
            finish();
        }
        return allowed;
    }

    private void writeCsvToUri(Uri uri) {
        if (!ensureReportAccess()) return;
        isFileExported = false;
        try {
            writeGuardedCsv(false, () -> getContentResolver().openOutputStream(uri, "wt"));
        } catch (IOException | SecurityException e) {
            AppNotice.makeText(this, "Lỗi khi ghi tệp CSV!", Toast.LENGTH_SHORT).show();
            return;
        }
        isFileExported = true;
        AppNotice.makeText(this, "Xuất dữ liệu CSV thành công!", Toast.LENGTH_LONG).show();
    }

    private void writeAttachmentCsv(java.io.File file) throws IOException {
        writeGuardedCsv(true, () -> new java.io.FileOutputStream(file));
    }

    private void writeGuardedCsv(boolean attachment, CsvDocumentTransfer.Output output) throws IOException {
        LegacyAttendanceCsvTransfer.write(this, getIntent(), currentSubjectId, reportIdentity, attachment,
                () -> !isFinishing() && !isDestroyed(), output, fos -> {
                    if (EXPORT_MODE_SEMESTER.equals(exportMode)) writeSemesterModeCsv(fos);
                    else writeDayModeCsv(fos);
                });
    }

    private void writeDayModeCsv(OutputStream fos) throws IOException {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String exportDate = (singleDaySelectedDate != null) ? singleDaySelectedDate :
                today();

        AttendanceSummary summary = AttendanceSummary.load(db, currentSubjectId, exportDate, exportDate);
        List<AttendanceRecord> records = dayRecords(summary);
        Map<String, String> emails = new HashMap<>();
        for (AttendanceSummary.Row row : summary.rows) emails.put(row.studentId, row.email);

        fos.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});

        writeLine(fos, "THÔNG TIN MÔN HỌC");
        writeLine(fos, joinCsv("Mã môn học: " + currentSubjectId));
        writeLine(fos, joinCsv("Tên môn học: " + currentSubjectName));
        writeLine(fos, joinCsv("Giảng viên phụ trách: " + currentInstructorName));
        writeLine(fos, joinCsv("Ngày điểm danh: " + exportDate));
        writeLine(fos, "");

        boolean shifts = !records.isEmpty() && !records.get(0).getShift().isEmpty();
        String header = joinCsv("Mã Sinh Viên", "Họ Tên", "Email", "Trạng Thái", "Giờ Điểm Danh");
        writeLine(fos, shifts ? header + ";Ca học" : header);
        for (AttendanceRecord record : records) {
            String time = record.getCheckinTime();
            String status = AttendanceRecord.STATUS_EXCUSED.equals(record.getStatus()) ? "Vắng có phép" :
                    STATUS_NAMES[java.util.Arrays.asList(STATUSES).indexOf(record.getStatus())];
            String line = joinCsv(record.getStudentId(), record.getFullName(), emails.get(record.getStudentId()),
                    status, time == null ? "-" : time);
            writeLine(fos, shifts ? line + ";" + record.getShift() : line);
        }
    }

    private void writeSemesterModeCsv(OutputStream fos) throws IOException {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String[] range = dbHelper.getSubjectSemesterRange(currentSubjectId);
        String semStart = (range != null) ? range[0] : null;
        String semEnd = (range != null) ? range[1] : null;

        AttendanceSummary summary = AttendanceSummary.load(db, currentSubjectId, semStart, semEnd);
        List<AttendanceSummary.Row> enrolledStudents = new ArrayList<>(summary.rows);
        Collections.sort(enrolledStudents, (a, b) -> a.fullName.compareToIgnoreCase(b.fullName));
        List<String> sessionDates = summary.sessionDays;

        String[] timeWindow = computeStartTimeWindow();

        fos.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});

        writeLine(fos, "THÔNG TIN MÔN HỌC");
        writeLine(fos, joinCsv("Mã môn học: " + currentSubjectId));
        writeLine(fos, joinCsv("Tên môn học: " + currentSubjectName));
        writeLine(fos, joinCsv("Giảng viên phụ trách: " + currentInstructorName));
        String semesterLabel = (semStart != null && semEnd != null)
                ? ("Thời gian kì học: " + semStart + " đến " + semEnd)
                : "Thời gian kì học: Không xác định";
        writeLine(fos, joinCsv(semesterLabel));
        writeLine(fos, "");

        List<String> header = new ArrayList<>();
        Collections.addAll(header, "Mã Sinh Viên", "Họ Tên", "Email");
        header.addAll(sessionDates);
        writeLine(fos, joinCsv(header.toArray(new String[0])));
        for (AttendanceSummary.Row row : enrolledStudents) {
            List<String> values = new ArrayList<>();
            Collections.addAll(values, row.studentId, row.fullName, row.email);
            for (String label : sessionDates) {
                String key = AttendanceAdjustments.key(label);
                String time = row.firstTimes.get(key);
                if (!row.eligible(label)) values.add("Chưa ghi danh");
                else if (time == null) values.add(row.excusedDays.containsKey(label) ? "Vắng có phép" : "Vắng mặt");
                else values.add(time + " - " + (isLate(key, time, timeWindow) ? "Đi muộn" : "Đúng giờ"));
            }
            writeLine(fos, joinCsv(values.toArray(new String[0])));
        }
    }

    private void checkEmailListEmptyState() {
        if (emailRecipientList.isEmpty()) {
            textEmptyEmailList.setVisibility(View.VISIBLE);
            recyclerEmailList.setVisibility(View.GONE);
        } else {
            textEmptyEmailList.setVisibility(View.GONE);
            recyclerEmailList.setVisibility(View.VISIBLE);
        }
    }

    private void updateSelectedCount(int count) {
        textSelectedCount.setText("Đã chọn: " + count + " email");
        checkBoxSelectAll.setChecked(!emailRecipientList.isEmpty()
                && count == emailRecipientList.size());
    }

    private boolean hasEmailRecipient(String email) {
        for (EmailRecipient recipient : emailRecipientList) {
            String existing = recipient.getEmailAddress();
            if (existing != null && email.trim().equalsIgnoreCase(existing.trim())) return true;
        }
        return false;
    }

    private void importEmailsFromCsv(Uri uri) {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.EMAIL_SEND, currentSubjectId)) return;
        try (InputStream is = getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(is, java.nio.charset.StandardCharsets.UTF_8))) {

            String line;
            int count = 0;
            int duplicates = 0;
            List<EmailRecipient> imported = new ArrayList<>();
            java.util.Set<String> addresses = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            boolean firstLine = true;
            while ((line = reader.readLine()) != null) {
                if (firstLine) {
                    if (line.startsWith("\uFEFF")) line = line.substring(1);
                    firstLine = false;
                }
                if (!line.trim().isEmpty()) {
                    String[] tokens = StudentCsvParser.fields(line).toArray(new String[0]);
                    if (tokens.length >= 1) {
                        String email = tokens[0].trim();
                        if ("email".equalsIgnoreCase(email) || "email_address".equalsIgnoreCase(email))
                            continue;
                        String name = tokens.length >= 2 && !tokens[1].trim().isEmpty() ? tokens[1].trim() : "Người nhận";
                        if (Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
                            if (hasEmailRecipient(email) || !addresses.add(email)) {
                                duplicates++;
                                continue;
                            }
                            EmailRecipient recipient = new EmailRecipient();
                            recipient.setEmailAddress(email);
                            recipient.setRecipientName(name);
                            recipient.setSelected(true);

                            imported.add(recipient);
                            count++;
                        }
                    }
                }
            }
            if (!imported.isEmpty()) {
                addRecipients(imported);
                if (isOnlineReport()) return;
            }
            String message = "Đã nhập " + count + " email từ CSV";
            if (duplicates > 0) message += "; bỏ qua " + duplicates + " email trùng";
            AppNotice.makeText(this, message, Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            e.printStackTrace();
            AppNotice.makeText(this, "Lỗi khi đọc tệp CSV!", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (requestCode == REQUEST_CODE_IMPORT_EMAIL_CSV && uri != null) {
                importEmailsFromCsv(uri);
            } else if (requestCode == REQUEST_CODE_CREATE_CSV_DOCUMENT && uri != null) {
                writeCsvToUri(uri);
            }
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_CODE_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                openCreateDocumentPicker();
            } else {
                AppNotice.makeText(this, "Cần cấp quyền để xuất báo cáo!", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
