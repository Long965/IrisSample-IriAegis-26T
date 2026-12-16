package com.iritech.irissample;

import android.Manifest;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Bundle;
import android.os.Environment;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.Button;
import android.widget.AdapterView;
import android.widget.Spinner;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.widget.SwitchCompat;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.ViewModelProvider;

import com.iritech.irissample.sync.data.AndroidSyncPrefs;

/*import com.iritech.android.widget.alertdialog.BestImageDialog;
import com.iritech.iris.CaptureActivity;
import com.iritech.iris.Constants;
import com.iritech.iris.DeveloperSettings;
import com.iritech.iris.LicenseInfo;
import com.iritech.mqel704.GemResult;*/

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.TimeZone;

public class StudentListActivity extends AppCompatActivity {
    private AttendanceContextGuard.Monitor contextMonitor;

    private int REQUEST_CODE_IDENTIFY = 1111;
    private int REQUEST_CODE_CAPTURE  = 1112;
    private int REQUEST_CODE_ENROLL   = 1113;
    private int REQUEST_CODE_UNENROLL = 1115;

    private static final int REQUEST_CODE_FACE_CAPTURE = 1002;
    private static final int REQUEST_ONLINE_FACE_CAPTURE = 1003;

    private String selectedStudentId = null;
    private String pendingLocalStudentId;
    private final java.util.concurrent.ExecutorService attendanceWorker =
            java.util.concurrent.Executors.newSingleThreadExecutor();
    private String currentSubjectId  = null;
    private int mResultCode;
    private static final int PERMISSIONS_REQUEST_WRITE_EXTERNAL_STORAGE = 100;
    private static final int REQUEST_IRIS_PERMISSIONS = 101;

    private Intent pendingIrisIntent;
    private int pendingRequestCode;

    private boolean isAllStudentsMode = false;

    ListView listViewStudents;
    EditText edtSearch;
    SwitchCompat switchFilterAttendance;
    DatabaseHelper dbHelper;

    ArrayList<String> studentList     = new ArrayList<>();
    ArrayList<String> studentIds      = new ArrayList<>();
    ArrayList<String> studentSubs     = new ArrayList<>();
    ArrayList<String> studentPhotos   = new ArrayList<>();
    ArrayList<String> filteredStudentList = new ArrayList<>();
    ArrayList<String> filteredStudentIds  = new ArrayList<>();
    ArrayList<String> filteredStudentSubs = new ArrayList<>();
    ArrayList<String> filteredStudentPhotos = new ArrayList<>();

    StudentAdapter adapter;
    StudentListViewModel listModel;
    StudentRosterExportModel rosterExport;
    private static final int SAVE_ROSTER = 1201;
    private final HashSet<String> attended = new HashSet<>();
    private boolean listLoaded, listFailed;
    private static final int STUDENTS_PER_PAGE = 20;
    private int studentPage;
    private String lastSearchText;
    private boolean lastAttendanceFilter;
    private int studentSort;
    private int lastSort;
    private Spinner courseFilter;
    private String courseId = "", lastCourseId = "";
    private final ArrayList<String> courseIds = new ArrayList<>();
    private final java.util.Map<String, java.util.Set<String>> coursesByStudent = new java.util.HashMap<>();
    private final java.util.Map<String, Integer> courseCounts = new java.util.HashMap<>();
    private boolean countsInOwnScope;
    private boolean batchMode;
    private final HashSet<String> batchSelected = new HashSet<>();
    private Bundle batchIdentity;
    private Button btnPreviousStudentPage, btnNextStudentPage;
    private TextView tvStudentPage;
    private Button btnIdentify;
    private CharSequence identifyLabel;
    private AndroidSyncPrefs syncPrefs;
    private ServerFaceRequest onlineRequest;
    private String pendingOnlineStudentId;

    // Bộ lắng nghe sự kiện dùng chung tối ưu
    private final StudentAdapter.OnStudentActionListener mStudentActionListener = new StudentAdapter.OnStudentActionListener() {
        @Override
        public void onEditClick(String studentId) {
            if (isAllStudentsMode && !AccessPolicy.can(dbHelper,
                    AccessPolicy.Action.STUDENT_DELETE_GLOBAL, null)) {
                chooseOwnedSubject(studentId, subjectId -> openStudentEditor(studentId, subjectId));
                return;
            }
            openStudentEditor(studentId, currentSubjectId);
        }

        private void openStudentEditor(String studentId, String subjectId) {
            Intent intent = new Intent(StudentListActivity.this, AddStudentActivity.class);
            if (subjectId != null) intent.putExtra("subject_id", subjectId);
            intent.putExtra("student_id", studentId);
            startActivityForResult(intent, 1001);
        }

        @Override
        public void onDeleteClick(String studentId) {
            if (isAllStudentsMode && !AccessPolicy.can(dbHelper,
                    AccessPolicy.Action.STUDENT_DELETE_GLOBAL, null)) {
                chooseOwnedSubject(studentId, subjectId -> confirmDelete(studentId, subjectId));
                return;
            }
            confirmDelete(studentId);
        }

        @Override
        public void onStudentSelected(String studentId) {
            selectedStudentId = studentId;
        }
    };

    /** Course screen: attendance stays on the surface, management sits behind the menu button. */
    private void setUpCourseScreen() {
        ((android.widget.LinearLayout.LayoutParams) findViewById(R.id.btnIdentify).getLayoutParams()).setMarginEnd(0);
        try (android.database.Cursor subject = dbHelper.getSubjectById(currentSubjectId)) {
            if (subject.moveToFirst()) ((TextView) findViewById(R.id.tvStudentListTitle)).setText(
                    subject.getString(subject.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_NAME)));
        }
        findViewById(R.id.layoutRosterAdd).setVisibility(View.GONE);
        findViewById(R.id.layoutRosterFiles).setVisibility(View.GONE);
        findViewById(R.id.btnExport).setVisibility(View.GONE);
        findViewById(R.id.btnPhotoGroup).setOnClickListener(v -> openGroup(false));
        findViewById(R.id.btnLiveGroup).setOnClickListener(v -> openGroup(true));
        View more = findViewById(R.id.btnCourseMore);
        more.setVisibility(View.VISIBLE);
        more.setOnClickListener(v -> showCourseMenu());
        updateGroupActions();
    }

    private void updateGroupActions() {
        findViewById(R.id.layoutGroupActions).setVisibility(
                currentSubjectId != null && !syncPrefs.isServerMode() ? View.VISIBLE : View.GONE);
    }

    private void openGroup(boolean live) {
        if (syncPrefs.isServerMode()
                || !AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)) return;
        startActivity(live ? LiveGroupActivity.intent(this, currentSubjectId)
                : GroupFaceActivity.intent(this, currentSubjectId));
    }

    private void setUpAllStudentsScreen() {
        findViewById(R.id.layoutRosterFiles).setVisibility(View.GONE);
        View more = findViewById(R.id.btnCourseMore);
        more.setVisibility(View.VISIBLE);
        more.setOnClickListener(v -> {
            List<CharSequence> labels = new ArrayList<>();
            List<Runnable> actions = new ArrayList<>();
            addButtonAction(labels, actions, R.id.btnCsvTemplate);
            addButtonAction(labels, actions, R.id.btnExportRoster);
            new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.course_more)
                    .setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> actions.get(which).run())
                    .show();
        });
    }

    private void showCourseMenu() {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)) return;
        boolean online = syncPrefs.isServerMode();
        List<CharSequence> labels = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        labels.add(getString(R.string.context_title));
        actions.add(() -> startActivity(AttendanceContextActivity.intent(this, currentSubjectId)));
        if (!online) {
            labels.add(getString(R.string.exception_title));
            actions.add(() -> startActivity(AttendanceExceptionActivity.intent(this, currentSubjectId)));
        }
        if (!online || getResources().getBoolean(R.bool.show_session_tools)) {
            labels.add(getString(R.string.pdf_title));
            actions.add(() -> startActivity(AttendancePdfActivity.intent(this, currentSubjectId)));
        }
        if (online && getResources().getBoolean(R.bool.show_session_tools)) {
            labels.add(getString(R.string.cross_title));
            actions.add(() -> startActivity(CrossDeviceActivity.intent(this, currentSubjectId)));
            labels.add(getString(R.string.course_sessions));
            actions.add(() -> startActivity(AttendanceSessionActivity.intent(this, currentSubjectId)));
        }
        // The hidden buttons keep their own permission checks and enabled state.
        addButtonAction(labels, actions, R.id.btnAddStudent);
        addButtonAction(labels, actions, R.id.btnImportCsv);
        addButtonAction(labels, actions, R.id.btnCsvTemplate);
        addButtonAction(labels, actions, R.id.btnExportRoster);
        addButtonAction(labels, actions, R.id.btnExport);
        new androidx.appcompat.app.AlertDialog.Builder(this).setTitle(R.string.course_more)
                .setItems(labels.toArray(new CharSequence[0]), (dialog, which) -> {
                    if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)
                            || online != syncPrefs.isServerMode()) return;
                    actions.get(which).run();
                }).show();
    }

    private void addButtonAction(List<CharSequence> labels, List<Runnable> actions, int id) {
        Button button = findViewById(id);
        boolean offered = id == R.id.btnExport || button.getVisibility() == View.VISIBLE;
        if (!offered || !button.isEnabled()) return;
        labels.add(button.getText());
        actions.add(button::performClick);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_student_list);
        FeatureUi.backArrow(this);
        for (int id : new int[] {R.id.btnExportRoster, R.id.btnCsvTemplate,
                R.id.btnStudentBatchSelect, R.id.btnStudentBatchAssign})
            FeatureUi.styleButton(findViewById(id), false);

        if (savedInstanceState != null) {
            selectedStudentId = savedInstanceState.getString("selectedStudentId");
            studentPage = savedInstanceState.getInt("studentPage", 0);
            pendingOnlineStudentId = savedInstanceState.getString("pendingOnlineStudentId");
            pendingLocalStudentId = savedInstanceState.getString("pendingLocalStudentId");
        }

        //LicenseInfo licenseInfo = LicenseInfo.getInstance();
        //if (!licenseInfo.isInitialized()) licenseInfo.initialize(this);

        listViewStudents       = findViewById(R.id.listViewStudents);
        listViewStudents.setScrollingCacheEnabled(false);
        View emptyView = findViewById(R.id.layoutEmptyState);
        if (emptyView != null) {
            listViewStudents.setEmptyView(emptyView);
        }
        edtSearch              = findViewById(R.id.edtSearch);
        switchFilterAttendance = findViewById(R.id.switchFilterAttendance);
        if (savedInstanceState != null) {
            edtSearch.setText(savedInstanceState.getString("studentSearch", ""));
            switchFilterAttendance.setChecked(savedInstanceState.getBoolean("studentAttendanceFilter"));
            studentSort = Math.max(0, Math.min(3, savedInstanceState.getInt("studentSort", 0)));
            courseId = savedInstanceState.getString("studentCourse", "");
        }
        Spinner sort = findViewById(R.id.spinnerStudentSort);
        android.widget.ArrayAdapter<CharSequence> sortChoices = android.widget.ArrayAdapter.createFromResource(
                this, R.array.student_sort_options, R.layout.item_instructor_selected);
        sortChoices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        sort.setAdapter(sortChoices);
        sort.setSelection(studentSort);
        dbHelper               = DatabaseHelper.getInstance(this);
        batchIdentity = savedInstanceState == null ? ExistingStudentEnrollmentRepository.identity(this)
                : savedInstanceState.getBundle("batchIdentity");
        if (batchIdentity == null) batchIdentity = ExistingStudentEnrollmentRepository.identity(this);
        if (savedInstanceState != null) {
            batchMode = savedInstanceState.getBoolean("batchMode");
            ArrayList<String> restored = savedInstanceState.getStringArrayList("batchSelected");
            if (restored != null) batchSelected.addAll(restored);
        }
        if (!new ExistingStudentEnrollmentRepository(this, null, batchIdentity).sameIdentity()) {
            batchMode = false;
            batchSelected.clear();
            batchIdentity = ExistingStudentEnrollmentRepository.identity(this);
        }
        getSupportFragmentManager().setFragmentResultListener(StudentBatchEnrollmentDialog.RESULT, this,
                (requestKey, result) -> {
                    batchSelected.clear(); batchMode = false; updateBatchSelection();
                    reloadStudents(currentSubjectId);
                });
        getSupportFragmentManager().setFragmentResultListener(
                ExistingStudentEnrollmentDialog.RESULT, this,
                (requestKey, result) -> reloadStudents(currentSubjectId));
        syncPrefs = new AndroidSyncPrefs(this);
        btnPreviousStudentPage = findViewById(R.id.btnPreviousStudentPage);
        btnNextStudentPage = findViewById(R.id.btnNextStudentPage);
        tvStudentPage = findViewById(R.id.tvStudentPage);
        btnPreviousStudentPage.setOnClickListener(v -> changeStudentPage(-1));
        btnNextStudentPage.setOnClickListener(v -> changeStudentPage(1));

        currentSubjectId = getIntent().getStringExtra("subject_id");
        if (!AccessPolicy.matchesIntentEmail(getIntent())
                || !AccessPolicy.require(this, dbHelper,
                currentSubjectId == null || currentSubjectId.isEmpty()
                        ? AccessPolicy.Action.STUDENT_GLOBAL_VIEW : AccessPolicy.Action.STUDENT_VIEW,
                currentSubjectId)) {
            finish();
            return;
        }

        if (currentSubjectId == null || currentSubjectId.isEmpty()) {
            isAllStudentsMode = true;
        }

        View layoutAttendanceActions = findViewById(R.id.layoutAttendanceActions);
        if (layoutAttendanceActions != null) {
            layoutAttendanceActions.setVisibility(isAllStudentsMode ? View.GONE : View.VISIBLE);
        }

        if (isAllStudentsMode) currentSubjectId = null;
        if (!isAllStudentsMode) setUpCourseScreen();
        else setUpAllStudentsScreen();
        if (!isAllStudentsMode) { batchMode = false; batchSelected.clear(); }
        findViewById(R.id.layoutStudentBatch).setVisibility(isAllStudentsMode ? View.VISIBLE : View.GONE);
        findViewById(R.id.btnStudentBatchSelect).setOnClickListener(v -> {
            batchMode = !batchMode; batchSelected.clear(); updateBatchSelection();
            if (batchMode) batchIdentity = ExistingStudentEnrollmentRepository.identity(this);
        });
        findViewById(R.id.btnStudentBatchAssign).setOnClickListener(v -> {
            if (batchMode && !batchSelected.isEmpty()) StudentBatchEnrollmentDialog.show(this, batchSelected, batchIdentity);
        });
        updateBatchSelection();
        if (!isAllStudentsMode) courseId = "";
        courseFilter = findViewById(R.id.spinnerStudentCourse);
        courseFilter.setVisibility(isAllStudentsMode ? View.VISIBLE : View.GONE);
        courseFilter.setEnabled(false);
        lastCourseId = courseId;
        lastSearchText = edtSearch.getText().toString();
        lastAttendanceFilter = !isAllStudentsMode && switchFilterAttendance.isChecked();
        lastSort = studentSort;
        btnPreviousStudentPage.setEnabled(false);
        btnNextStudentPage.setEnabled(false);
        ((TextView) findViewById(R.id.tvEmptyMessage)).setText(R.string.student_list_loading);
        ((TextView) findViewById(R.id.tvEmptySubMessage)).setText("");
        listModel = new androidx.lifecycle.ViewModelProvider(this).get(StudentListViewModel.class);
        listModel.initialize(getApplicationContext(), currentSubjectId);
        rosterExport = new androidx.lifecycle.ViewModelProvider(this).get(StudentRosterExportModel.class);
        rosterExport.initialize(this, currentSubjectId);
        rosterExport.result.observe(this, success -> {
            if (success == null) return;
            rosterExport.consumeResult();
            Toast.makeText(this, success ? R.string.student_roster_saved : R.string.student_roster_failed,
                    Toast.LENGTH_LONG).show();
            updateRosterExport();
        });
        if (savedInstanceState != null && savedInstanceState.getBoolean("roster_busy") && !rosterExport.busy()) {
            Toast.makeText(this, R.string.student_roster_interrupted, Toast.LENGTH_LONG).show();
        }
        findViewById(R.id.btnExportRoster).setOnClickListener(v -> {
            if (!listLoaded || listFailed || !AccessPolicy.matchesIntentEmail(getIntent())
                    || !listModel.authorized() || !rosterExport.prepare(filteredStudentIds)) return;
            updateRosterExport();
            try {
                startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT)
                        .addCategory(Intent.CATEGORY_OPENABLE).setType("text/csv")
                        .putExtra(Intent.EXTRA_TITLE, "students.csv"), SAVE_ROSTER);
            } catch (android.content.ActivityNotFoundException | SecurityException unavailable) {
                rosterExport.cancelPicker();
                updateRosterExport();
                Toast.makeText(this, R.string.student_roster_failed, Toast.LENGTH_LONG).show();
            }
        });
        updateRosterExport();
        listModel.state().observe(this, state -> {
            studentList.clear(); studentIds.clear(); studentSubs.clear(); studentPhotos.clear();
            attended.clear();
            coursesByStudent.clear();
            courseCounts.clear();
            boolean allowed = listModel.authorized();
            listFailed = state.failed || !allowed;
            listLoaded = true;
            if (!listFailed) {
                studentList.addAll(state.data.names); studentIds.addAll(state.data.ids);
                studentSubs.addAll(state.data.subjects); studentPhotos.addAll(state.data.photos);
                attended.addAll(state.data.attended);
                coursesByStudent.putAll(state.data.coursesByStudent);
                courseCounts.putAll(state.data.courseCounts);
                countsInOwnScope = state.data.countsInOwnScope;
            }
            batchSelected.retainAll(studentIds);
            updateCourseFilter(listFailed ? new StudentListRepository.Snapshot() : state.data);
            applyFilters();
            if (!allowed) finish();
        });
        FirstTimeHint.show(this, "student_list", FirstTimeHint.STUDENT_HOLD);

        setupSearch();
        setupAttendanceFilter();
        switchFilterAttendance.setVisibility(isAllStudentsMode ? View.GONE : View.VISIBLE);
        sort.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (studentSort == position) return;
                studentSort = position;
                applyFilters();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });
        courseFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                // Ignore obsolete callbacks queued before a refreshed adapter/selection.
                if (position != courseFilter.getSelectedItemPosition() || position >= courseIds.size()) return;
                String selected = courseIds.get(position);
                if (courseId.equals(selected)) return;
                courseId = selected;
                applyFilters();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) {}
        });

        Button btnAddStudent = findViewById(R.id.btnAddStudent);
        if (!isAllStudentsMode) btnAddStudent.setText(R.string.subject_add_students);
        btnAddStudent.setOnClickListener(v -> {
            if (isAllStudentsMode && !AccessPolicy.can(dbHelper,
                    AccessPolicy.Action.STUDENT_EDIT, null)) {
                chooseOwnedSubject(null, subjectId -> showAddStudentOptions(subjectId));
                return;
            }
            if (!isAllStudentsMode && !AccessPolicy.can(dbHelper,
                    AccessPolicy.Action.STUDENT_EDIT, currentSubjectId)) return;
            if (isAllStudentsMode) openAddStudent(null);
            else showAddStudentOptions(currentSubjectId);
        });

        Button btnImportCsv = findViewById(R.id.btnImportCsv);
        String currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        btnImportCsv.setVisibility(ImportPermissions.canImportStudents(dbHelper, currentUserEmail, currentSubjectId)
                ? View.VISIBLE : View.GONE);
        btnImportCsv.setOnClickListener(v -> {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_IMPORT, currentSubjectId)) return;
            if (!ImportPermissions.canImportStudents(dbHelper, currentUserEmail, currentSubjectId)) return;
            Intent intent = new Intent(StudentListActivity.this, ImportCsvActivity.class);
            intent.putExtra("USER_EMAIL", currentUserEmail);
            if (!isAllStudentsMode) {
                intent.putExtra("subject_id", currentSubjectId);
            }
            startActivityForResult(intent, 1001);
        });

        View template = findViewById(R.id.btnCsvTemplate);
        template.setVisibility(btnImportCsv.getVisibility());
        template.setOnClickListener(v -> {
            if (!AccessPolicy.matchesIntentEmail(getIntent())
                    || !ImportPermissions.canImportStudents(dbHelper, currentUserEmail, currentSubjectId)) return;
            Intent intent = new Intent(this, CsvTemplateActivity.class).putExtra("USER_EMAIL", currentUserEmail);
            if (!isAllStudentsMode) intent.putExtra("subject_id", currentSubjectId);
            startActivity(intent);
        });

        btnIdentify = findViewById(R.id.btnIdentify);
        identifyLabel = btnIdentify.getText();
        onlineRequest = new ViewModelProvider(this).get(ServerFaceRequest.class);
        onlineRequest.state().observe(this, this::showOnlineCheckinState);
        btnIdentify.setOnClickListener(v -> {
            if (!AttendanceContextGuard.require(this, currentSubjectId)) return;
            boolean online = syncPrefs.isServerMode();
            if (online && (pendingOnlineStudentId != null || onlineRequest.isUploading() || checkinBusy)) return;
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)) return;
            if (currentSubjectId == null || currentSubjectId.isEmpty()) {
                Toast.makeText(this, "Vui lòng mở một môn học để điểm danh", Toast.LENGTH_SHORT).show();
                return;
            }
            if (selectedStudentId == null) {
                Toast.makeText(StudentListActivity.this, "Vui lòng chọn sinh viên", Toast.LENGTH_SHORT).show();
                return;
            }

            // FIX: Chặn điểm danh lần 2 trong cùng buổi học để không làm sai lệch thống kê
            if (!isAllStudentsMode && currentSubjectId != null && !currentSubjectId.isEmpty()) {
                Calendar nowCal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
                SimpleDateFormat todayFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
                todayFormat.setTimeZone(nowCal.getTimeZone());
                String todayStr = todayFormat.format(nowCal.getTime());

                if (hasStudentCheckedInToday(selectedStudentId, todayStr)) {
                    CheckinFeedback.failure(this);
                    new AlertDialog.Builder(StudentListActivity.this)
                            .setTitle("Thông báo")
                            .setMessage("Sinh viên đã điểm danh cho buổi học hôm nay rồi.")
                            .setPositiveButton("Đã hiểu", null)
                            .show();
                    return;
                }
            }

            // FIX: Kiểm tra khung giờ điểm danh NGAY khi bấm nút "Điểm danh",
            // trước khi hiện hộp thoại nhập mật khẩu. Nếu ngoài giờ thì báo luôn
            // và không mở hộp thoại mật khẩu.
            if (!isAllStudentsMode && currentSubjectId != null && !currentSubjectId.isEmpty()) {
                String timeSlot = null;
                SQLiteDatabase db = dbHelper.getReadableDatabase();
                try (Cursor timeSlotCursor = db.rawQuery(
                        "SELECT " + DatabaseHelper.COL_TIME_SLOT +
                                " FROM " + DatabaseHelper.TABLE_SUBJECTS +
                                " WHERE " + DatabaseHelper.COL_SUBJECT_ID + " = ?",
                        new String[]{currentSubjectId})) {
                if (timeSlotCursor != null && timeSlotCursor.moveToFirst()) {
                    timeSlot = timeSlotCursor.getString(0);
                }
                }

                if (!AttendanceTimeUtils.isValidTimeSlot(timeSlot)) {
                    Toast.makeText(this, "Khung giờ học không hợp lệ; hãy sửa môn học trước khi điểm danh", Toast.LENGTH_LONG).show();
                    return;
                }
                AttendanceTimeUtils.TimeWindow window = AttendanceTimeUtils.parseTimeSlot(timeSlot);
                String nowHms = AttendanceTimeUtils.getCurrentTimeHms();
                String windowStatus = AttendanceTimeUtils.evaluateCheckinWindow(nowHms, window);
                boolean isToday = AttendanceTimeUtils.isScheduledToday(timeSlot);
                if (!isToday || AttendanceTimeUtils.STATUS_CLOSED.equals(windowStatus)
                        || AttendanceTimeUtils.STATUS_WAIT_END.equals(windowStatus)) {
                    Toast.makeText(this, !isToday
                            ? "Cảnh báo: hôm nay không phải ngày học của môn này; vẫn có thể tiếp tục."
                            : "Cảnh báo: hiện ngoài khung giờ điểm danh; vẫn có thể tiếp tục.",
                            Toast.LENGTH_LONG).show();
                }

                /*if (AttendanceTimeUtils.STATUS_WAIT_END.equals(windowStatus)) {
                    new AlertDialog.Builder(StudentListActivity.this)
                            .setTitle("Chưa đến giờ điểm danh")
                            .setMessage("Đã quá 15 phút đầu giờ học.\n" +
                                    "Vui lòng chờ đến cuối buổi (sau " + window.endTime.substring(0, 5) +
                                    ") để điểm danh muộn.")
                            .setPositiveButton("Đã hiểu", null)
                            .show();
                    return;
                }

                if (AttendanceTimeUtils.STATUS_CLOSED.equals(windowStatus)) {
                    new AlertDialog.Builder(StudentListActivity.this)
                            .setTitle("Ngoài thời gian điểm danh")
                            .setMessage("Hiện không trong thời gian cho phép điểm danh của môn học này.")
                            .setPositiveButton("Đóng", null)
                            .show();
                    return;
                }*/
                // ON_TIME_WINDOW hoặc LATE_WINDOW -> hợp lệ, tiếp tục nhập mật khẩu
            }

            // Local Mode student attendance requires a valid MBF 512D reference.
            // Server Mode remains photo/API based and keeps its existing flow.
            if (!online && !FaceReferenceGuard.hasMbf512ReferenceFace(this, dbHelper, selectedStudentId)) {
                FaceReferenceGuard.showMissingReferenceDialog(this);
                return;
            }

            showPasswordDialog(online);
        });

        Button btnExport = findViewById(R.id.btnExport);
        btnExport.setOnClickListener(v -> {
            if (!AccessPolicy.matchesIntentEmail(getIntent())
                    || !AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)) return;
            if (isAllStudentsMode || currentSubjectId == null || currentSubjectId.isEmpty()) {
                Toast.makeText(StudentListActivity.this, "Vui lòng vào một môn học cụ thể trước khi xuất dữ liệu điểm danh!", Toast.LENGTH_LONG).show();
                return;
            }

            Intent intent = new Intent(StudentListActivity.this, AttendanceManagementActivity.class);

            // Đổi về "subject_id" viết thường để khớp với trang nhận
            intent.putExtra("subject_id", currentSubjectId);
            intent.putExtra("USER_EMAIL", currentUserEmail);

            startActivity(intent);
        });
    }

    private void updateCheckinButton() {
        boolean uploading = onlineRequest.isUploading();
        btnIdentify.setEnabled(pendingOnlineStudentId == null && !uploading);
        btnIdentify.setText(uploading ? "Đang xác thực online..." : identifyLabel);
    }

    private void showOnlineCheckinState(ServerFaceRequest.State state) {
        if (isDestroyed() || isFinishing()) return;
        updateCheckinButton();
        if (state.phase == ServerFaceRequest.Phase.SUCCESS) {
            onlineRequest.clearFeedback();
            reloadStudents(currentSubjectId);
            CheckinFeedback.success(this);
            showAttendanceSuccess(state.studentId, state.checkinTime, state.checkinDate);
        } else if (state.phase == ServerFaceRequest.Phase.ERROR) {
            onlineRequest.clearFeedback();
            CheckinFeedback.failure(this);
            if (ServerFaceRequest.OFFLINE.equals(state.message)) {
                Toast.makeText(this, state.message, Toast.LENGTH_LONG).show();
            } else {
                ServerFaceRequest.showFeedback(btnIdentify, state.message, false);
            }
        }
    }

    private void openAddStudent(String subjectId) {
        Intent intent = new Intent(this, AddStudentActivity.class);
        if (subjectId != null) intent.putExtra("subject_id", subjectId);
        startActivityForResult(intent, 1001);
    }

    private void showAddStudentOptions(String subjectId) {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_EDIT, subjectId)) return;
        new AlertDialog.Builder(this)
                .setTitle(R.string.subject_add_students)
                .setItems(new String[]{getString(R.string.student_create_manual),
                        getString(R.string.student_choose_existing)}, (dialog, which) -> {
                    if (which == 0) openAddStudent(subjectId);
                    else ExistingStudentEnrollmentDialog.show(this, subjectId);
                }).setNegativeButton(android.R.string.cancel, null).show();
    }

    private interface SubjectSelection {
        void onSelected(String subjectId);
    }

    private void chooseOwnedSubject(String studentId, SubjectSelection selection) {
        String adminId = dbHelper.getAdminIdByEmail(AccessPolicy.email());
        if (adminId == null) return;
        ArrayList<String> ids = new ArrayList<>();
        ArrayList<String> names = new ArrayList<>();
        try (Cursor subjects = dbHelper.getSubjectsByInstructor(adminId)) {
            while (subjects.moveToNext()) {
                String id = subjects.getString(subjects.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_ID));
                if (studentId != null) {
                    try (Cursor enrolled = dbHelper.getReadableDatabase().rawQuery(
                            "SELECT 1 FROM " + DatabaseHelper.TABLE_ENROLLMENTS
                                    + " WHERE " + DatabaseHelper.COL_STUDENT_ID + " = ? AND "
                                    + DatabaseHelper.COL_SUBJECT_ID + " = ?",
                            new String[]{studentId, id})) {
                        if (!enrolled.moveToFirst()) continue;
                    }
                }
                ids.add(id);
                names.add(subjects.getString(subjects.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_NAME))
                        + " (" + id + ")");
            }
        }
        if (ids.isEmpty()) {
            Toast.makeText(this, studentId == null
                    ? "Bạn chưa có môn học để thêm sinh viên"
                    : "Sinh viên không thuộc môn học bạn phụ trách", Toast.LENGTH_LONG).show();
            return;
        }
        new AlertDialog.Builder(this).setTitle("Chọn môn học")
                .setItems(names.toArray(new String[0]), (dialog, which) -> {
                    String id = ids.get(which);
                    if (AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_EDIT, id))
                        selection.onSelected(id);
                }).setNegativeButton("Hủy", null).show();
    }

    // ==================== LOAD DATA ====================

    private void reloadStudents(String subjectId) {
        if (listModel == null) return;
        if (!listModel.authorized()) {
            studentList.clear(); studentIds.clear(); studentSubs.clear(); studentPhotos.clear();
            attended.clear();
            listLoaded = true;
            listFailed = true;
            applyFilters();
            finish();
            return;
        }
        listModel.refresh();
    }

    // ==================== SEARCH & FILTER ====================

    private void setupSearch() {
        edtSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { applyFilters(); }
            @Override public void afterTextChanged(Editable s) {}
        });
    }

    private void setupAttendanceFilter() {
        switchFilterAttendance.setOnCheckedChangeListener((buttonView, isChecked) -> applyFilters());
    }

    private void updateCourseFilter(StudentListRepository.Snapshot snapshot) {
        if (!isAllStudentsMode) return;
        ArrayList<String> labels = new ArrayList<>();
        labels.add(getString(R.string.student_course_filter_all));
        labels.addAll(snapshot.courseLabels);
        courseIds.clear(); courseIds.add(""); courseIds.addAll(snapshot.courseIds);
        int selected = courseIds.indexOf(courseId);
        if (selected < 0) { courseId = ""; selected = 0; }
        android.widget.ArrayAdapter<String> options = new android.widget.ArrayAdapter<>(this,
                R.layout.item_instructor_selected, labels);
        options.setDropDownViewResource(R.layout.item_instructor_dropdown);
        courseFilter.setAdapter(options);
        courseFilter.setSelection(selected);
        courseFilter.setEnabled(!listFailed);
    }

    private void applyFilters() {
        if (!listLoaded) {
            if (!edtSearch.getText().toString().equals(lastSearchText)
                    || (!isAllStudentsMode && switchFilterAttendance.isChecked()) != lastAttendanceFilter
                    || studentSort != lastSort || !courseId.equals(lastCourseId)) studentPage = 0;
            return;
        }
        filteredStudentList.clear();
        filteredStudentIds.clear();
        filteredStudentSubs.clear();
        filteredStudentPhotos.clear();

        String searchText        = edtSearch.getText().toString();
        boolean filterNotAttended = !isAllStudentsMode && switchFilterAttendance.isChecked();
        boolean filtersChanged = lastSearchText != null && (!lastSearchText.equals(searchText)
                || lastAttendanceFilter != filterNotAttended || lastSort != studentSort
                || !courseId.equals(lastCourseId));
        if (filtersChanged) studentPage = 0;
        lastSearchText = searchText;
        lastAttendanceFilter = filterNotAttended;
        lastSort = studentSort;
        lastCourseId = courseId;

        for (int i : StudentListOrder.indices(studentList, studentIds, studentSort)) {
            String studentName = studentList.get(i);
            String studentId   = studentIds.get(i);
            String studentSub  = studentSubs.get(i);

            boolean matchesSearch = searchText.isEmpty()
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(studentName, searchText)
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(studentId, searchText);

            if (!matchesSearch) continue;
            if (!courseId.isEmpty()) {
                java.util.Set<String> courses = coursesByStudent.get(studentId);
                if (courses == null || !courses.contains(courseId)) continue;
            }

            if (filterNotAttended) {
                if (!attended.contains(studentId)) {
                    filteredStudentList.add(studentName);
                    filteredStudentIds.add(studentId);
                    filteredStudentSubs.add(studentSub);
                    filteredStudentPhotos.add(i < studentPhotos.size() ? studentPhotos.get(i) : null);
                }
            } else {
                filteredStudentList.add(studentName);
                filteredStudentIds.add(studentId);
                filteredStudentSubs.add(studentSub);
                    filteredStudentPhotos.add(i < studentPhotos.size() ? studentPhotos.get(i) : null);
            }
        }

        TextView tvEmptyMessage = findViewById(R.id.tvEmptyMessage);
        TextView tvEmptySubMessage = findViewById(R.id.tvEmptySubMessage);
        if (tvEmptyMessage != null) {
            if (listFailed) {
                tvEmptyMessage.setText(R.string.student_list_load_error);
                if (tvEmptySubMessage != null) tvEmptySubMessage.setText(R.string.student_list_retry_hint);
            } else if (!searchText.trim().isEmpty() || switchFilterAttendance.isChecked() || !courseId.isEmpty()) {
                tvEmptyMessage.setText("Không tìm thấy sinh viên nào phù hợp");
                if (tvEmptySubMessage != null) tvEmptySubMessage.setText("Thử tìm kiếm với từ khóa khác");
            } else {
                tvEmptyMessage.setText("Chưa có sinh viên nào");
                if (tvEmptySubMessage != null) tvEmptySubMessage.setText(isAllStudentsMode
                        ? "Bấm 'Thêm sinh viên' hoặc 'Nhập CSV' để thêm sinh viên"
                        : "Bấm ⋮ để thêm sinh viên hoặc nhập CSV");
            }
        }

        renderStudentPage(filtersChanged);
        updateRosterExport();
    }

    private void updateRosterExport() {
        Button button = findViewById(R.id.btnExportRoster);
        boolean busy = rosterExport != null && rosterExport.busy();
        button.setText(busy ? getString(R.string.student_roster_busy)
                : getString(R.string.student_roster_export, filteredStudentIds.size()));
        button.setEnabled(listLoaded && !listFailed && !filteredStudentIds.isEmpty() && !busy);
    }

    private void updateBatchSelection() {
        ((Button) findViewById(R.id.btnStudentBatchSelect)).setText(batchMode
                ? getString(R.string.student_batch_cancel, batchSelected.size()) : getString(R.string.student_batch_select));
        View assign = findViewById(R.id.btnStudentBatchAssign);
        assign.setVisibility(batchMode ? View.VISIBLE : View.GONE);
        assign.setEnabled(batchMode && !batchSelected.isEmpty() && !listFailed);
        if (adapter != null) adapter.setBatchSelection(batchMode, batchSelected, id -> {
            if (!batchSelected.remove(id)) batchSelected.add(id);
            updateBatchSelection();
        });
    }

    private void changeStudentPage(int delta) {
        int pages = Math.max(1, (filteredStudentIds.size() + STUDENTS_PER_PAGE - 1) / STUDENTS_PER_PAGE);
        int target = Math.max(0, Math.min(studentPage + delta, pages - 1));
        if (target == studentPage) return;
        studentPage = target;
        renderStudentPage(true);
    }

    private void renderStudentPage(boolean resetScroll) {
        int first = listViewStudents.getFirstVisiblePosition();
        View topView = listViewStudents.getChildAt(0);
        int top = topView == null ? listViewStudents.getPaddingTop() : topView.getTop();
        String anchor = adapter != null && first >= 0 && first < adapter.getCount()
                ? adapter.getStudentId(first) : null;
        int total = filteredStudentIds.size();
        int pages = Math.max(1, (total + STUDENTS_PER_PAGE - 1) / STUDENTS_PER_PAGE);
        studentPage = Math.max(0, Math.min(studentPage, pages - 1));
        int start = studentPage * STUDENTS_PER_PAGE;
        int end = Math.min(start + STUDENTS_PER_PAGE, total);
        ArrayList<String> names = new ArrayList<>(filteredStudentList.subList(start, end));
        ArrayList<String> ids = new ArrayList<>(filteredStudentIds.subList(start, end));
        ArrayList<String> subjects = new ArrayList<>(filteredStudentSubs.subList(start, end));
        ArrayList<String> photos = new ArrayList<>(filteredStudentPhotos.subList(start, end));
        ArrayList<Integer> counts = new ArrayList<>();
        for (String id : ids) {
            Integer count = courseCounts.get(id);
            counts.add(count == null ? 0 : count);
        }
        boolean changed;
        if (adapter == null) {
            adapter = new StudentAdapter(this, names, ids, subjects, photos, counts, countsInOwnScope, mStudentActionListener);
            adapter.compactRows = true;
            listViewStudents.setAdapter(adapter);
            changed = true;
        } else {
            changed = adapter.updateData(names, ids, subjects, photos, counts, countsInOwnScope);
        }
        findViewById(R.id.layoutStudentPager).setVisibility(pages > 1 ? View.VISIBLE : View.GONE);
        btnPreviousStudentPage.setEnabled(studentPage > 0);
        btnNextStudentPage.setEnabled(studentPage < pages - 1);
        tvStudentPage.setText(getString(R.string.student_page_summary, studentPage + 1, pages));
        ((TextView) findViewById(R.id.tvStudentPageRange)).setText(
                getString(R.string.student_page_range, total == 0 ? 0 : start + 1, end, total));
        updateBatchSelection();
        if (resetScroll) {
            selectedStudentId = null;
            adapter.clearSelection();
            listViewStudents.setSelectionFromTop(0, listViewStudents.getPaddingTop());
        } else if (changed && anchor != null && ids.contains(anchor)) {
            listViewStudents.setSelectionFromTop(ids.indexOf(anchor), top);
        }
    }

    private boolean hasStudentCheckedInToday(String studentId, String today) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String query = "SELECT COUNT(*) FROM " + DatabaseHelper.TABLE_CHECKIN_HISTORY +
                " WHERE " + DatabaseHelper.COL_STUDENT_ID + " = ? AND " +
                DatabaseHelper.COL_SUBJECT_ID + " = ? AND " +
                DatabaseHelper.sqlDateKey(DatabaseHelper.COL_CHECKIN_DATE) + " = ?";
        boolean hasCheckedIn = false;
        try (Cursor cursor = db.rawQuery(query, new String[]{studentId, currentSubjectId, DatabaseHelper.dateKey(today)})) {
            if (cursor.moveToFirst()) hasCheckedIn = cursor.getInt(0) > 0;
        }
        return hasCheckedIn;
    }

    private String checkinDateColumn() {
        return DatabaseHelper.sqlDateKey(DatabaseHelper.COL_CHECKIN_DATE);
    }

    private String checkinDateValue(String date) {
        return DatabaseHelper.dateKey(date);
    }

    private void markAttendance(String studentId) {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)) return;
        if (currentSubjectId == null || currentSubjectId.isEmpty()) return;
        Calendar calendar = Calendar.getInstance(TimeZone.getTimeZone("Asia/Ho_Chi_Minh"));
        SimpleDateFormat timeFormat = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.ROOT);
        timeFormat.setTimeZone(calendar.getTimeZone());
        dateFormat.setTimeZone(calendar.getTimeZone());
        String currentTime = timeFormat.format(calendar.getTime());
        String currentDate = dateFormat.format(calendar.getTime());

        // FIX: Chốt chặn an toàn - không cho ghi điểm danh trùng trong cùng ngày/môn học
        // (phòng trường hợp gọi markAttendance() từ luồng nhận diện tự động, bỏ qua bước
        // kiểm tra ở nút "Điểm danh").
        if (!isAllStudentsMode && currentSubjectId != null && !currentSubjectId.isEmpty()
                && hasStudentCheckedInToday(studentId, currentDate)) {
            CheckinFeedback.failure(this);
            new AlertDialog.Builder(StudentListActivity.this)
                    .setTitle("Thông báo")
                    .setMessage("Sinh viên này đã điểm danh cho buổi học hôm nay rồi.\n" +
                            "Không thể điểm danh lại để tránh ảnh hưởng đến thống kê điểm danh.")
                    .setPositiveButton("Đã hiểu", null)
                    .show();
            return;
        }

        final String subjectId = currentSubjectId;
        attendanceWorker.execute(() -> {
            try {
                boolean recorded = AttendanceRecorder.record(this, studentId, subjectId);
                if (recorded) com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    if (recorded) {
                        CheckinFeedback.success(this);
                        showAttendanceSuccess(studentId, currentTime, currentDate);
                        applyFilters();
                    } else {
                        CheckinFeedback.failure(this);
                        Toast.makeText(this, "Sinh viên đã điểm danh hôm nay", Toast.LENGTH_LONG).show();
                    }
                });
            } catch (RuntimeException failure) {
                runOnUiThread(() -> {
                    if (isDestroyed() || isFinishing()) return;
                    CheckinFeedback.failure(this);
                    Toast.makeText(this,
                            UserErrorMessages.from(failure, "Không thể lưu điểm danh"), Toast.LENGTH_LONG).show();
                });
            }
        });
    }

    private void showAttendanceSuccess(String studentId, String currentTime, String currentDate) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String studentName = studentId;
        try (Cursor cursor = db.rawQuery("SELECT " + DatabaseHelper.COL_FULL_NAME + " FROM " + DatabaseHelper.TABLE_STUDENTS +
                " WHERE " + DatabaseHelper.COL_STUDENT_ID + " = ?", new String[]{studentId})) {
            if (cursor.moveToFirst()) studentName = cursor.getString(0);
        }

        BestImageDialog dialog = new BestImageDialog(this);
        dialog.setTitle("Thông báo!");
        dialog.show();

        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(
                    (int)(getResources().getDisplayMetrics().widthPixels * 0.9),
                    android.view.WindowManager.LayoutParams.WRAP_CONTENT
            );
        }

        dialog.setBestImages(null, null, null);
        dialog.setMessage("Điểm danh thành công!\n\nSinh viên: " + studentName + "\nThời gian: " + currentTime + "\nNgày: " + currentDate
                + OfflineNote.of(this));

        reloadStudents(currentSubjectId);
    }

    // ==================== ACTIVITY RESULT ====================

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("selectedStudentId", selectedStudentId);
        outState.putInt("studentPage", studentPage);
        outState.putString("studentSearch", edtSearch.getText().toString());
        outState.putBoolean("studentAttendanceFilter", switchFilterAttendance.isChecked());
        outState.putInt("studentSort", studentSort);
        outState.putString("studentCourse", courseId);
        outState.putBoolean("batchMode", batchMode);
        outState.putStringArrayList("batchSelected", new ArrayList<>(batchSelected));
        outState.putBundle("batchIdentity", batchIdentity);
        outState.putBoolean("roster_busy", rosterExport != null && rosterExport.busy());
        outState.putString("pendingOnlineStudentId", pendingOnlineStudentId);
        outState.putString("pendingLocalStudentId", pendingLocalStudentId);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == SAVE_ROSTER) {
            if (rosterExport == null) return;
            if (resultCode != RESULT_OK || data == null || data.getData() == null) {
                rosterExport.cancelPicker();
            } else if (!AccessPolicy.matchesIntentEmail(getIntent()) || !rosterExport.authorized()) {
                rosterExport.cancelPicker();
                Toast.makeText(this, R.string.student_roster_failed, Toast.LENGTH_LONG).show();
            } else {
                rosterExport.export(data.getData());
            }
            updateRosterExport();
            return;
        }
        //if (data != null) mResultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, -1);

        if (requestCode == 1001 && resultCode == RESULT_OK) {
            reloadStudents(currentSubjectId);
            if (!isFinishing() && data != null && data.getBooleanExtra(AddStudentActivity.EXTRA_ONLINE_REGISTRATION, false)) {
                ServerFaceRequest.showFeedback(btnIdentify, ServerFaceRequest.REGISTRATION_SUCCESS, true);
            }
            return;
        }

        if (requestCode == REQUEST_ONLINE_FACE_CAPTURE) {
            handleOnlineCapture(resultCode, data);
            return;
        }

        if (requestCode == REQUEST_CODE_FACE_CAPTURE) {
            String expectedStudentId = pendingLocalStudentId;
            pendingLocalStudentId = null;
            if (syncPrefs.isServerMode()) return;
            if (resultCode == RESULT_OK && data != null) {
                String photoPath = data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
                boolean isFaceMatched = data.getBooleanExtra(FaceCaptureActivity.RESULT_FACE_MATCHED, false);

                if (isFaceMatched && photoPath == null) {
                    String capturedStudentId = data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID);
                    if (expectedStudentId != null && expectedStudentId.equals(capturedStudentId)) {
                        markAttendance(capturedStudentId);
                    } else {
                        CheckinFeedback.failure(this);
                        Toast.makeText(this, "Phiên điểm danh không hợp lệ. Vui lòng thử lại.", Toast.LENGTH_LONG).show();
                    }
                } else {
                    CheckinFeedback.failure(this);
                    Toast.makeText(this, "Xác thực khuôn mặt thất bại. Không thể điểm danh!", Toast.LENGTH_LONG).show();
                }
            } else if (resultCode == RESULT_CANCELED) {
                Toast.makeText(this, "Đã hủy luồng quét khuôn mặt.", Toast.LENGTH_SHORT).show();
            }
            return;
        }

        /*if (mResultCode != GemResult.IDDK_UVC_DEVICE_ACCESS_DENIED) {
            if (resultCode == RESULT_OK) {
                if (requestCode == REQUEST_CODE_IDENTIFY) {
                    processIdentifyResult(data);
                } else if (requestCode == REQUEST_CODE_ENROLL) {
                    processEnrollResult(data);
                } else if (requestCode == REQUEST_CODE_UNENROLL) {
                    processUnenrollResult(data);
                } else if (requestCode == 1001) {
                    reloadStudents(currentSubjectId);
                } else {
                    Toast.makeText(this, "Thành công", Toast.LENGTH_SHORT).show();
                }
            } else {
                Toast.makeText(getApplicationContext(), "Không thể chụp ảnh. Vui lòng thử lại.", Toast.LENGTH_LONG).show();
            }
        }*/
    }

    // ==================== FACE DETECTION FLOW ====================

    private void startOnlineFaceCapture(String studentId) {
        if (!AccessPolicy.canEditStudent(dbHelper, currentSubjectId, studentId)) return;
        pendingOnlineStudentId = studentId;
        updateCheckinButton();
        Intent intent = new Intent(this, FaceCaptureActivity.class);
        intent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, studentId);
        intent.putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_CHECKIN);
        intent.putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_STUDENTS);
        intent.putExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY, true);
        intent.putExtra("subject_id", currentSubjectId);
        startActivityForResult(intent, REQUEST_ONLINE_FACE_CAPTURE);
    }

    private void handleOnlineCapture(int resultCode, @Nullable Intent data) {
        String studentId = pendingOnlineStudentId;
        pendingOnlineStudentId = null;
        updateCheckinButton();
        if (resultCode != RESULT_OK) return;
        String path = data == null ? null : data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH);
        if (isFinishing() || isDestroyed() || !syncPrefs.isServerMode() || studentId == null
                || !AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, currentSubjectId)
                || !AccessPolicy.canEditStudent(dbHelper, currentSubjectId, studentId)
                || (data != null && !studentId.equals(data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID)))) {
            FacePhotoFiles.deleteTemp(path);
            return;
        }
        if (data != null && data.getBooleanExtra(FaceCaptureActivity.RESULT_LIVENESS_FAILED, false)) {
            FacePhotoFiles.deleteTemp(path);
            CheckinFeedback.failure(this);
            ServerFaceRequest.showFeedback(btnIdentify,
                    "Xác thực người thật thất bại. Vui lòng thử lại.", false);
            return;
        }
        onlineRequest.checkIn(studentId, currentSubjectId, path == null ? null : new File(path));
    }

    private void startFaceCaptureFlow(String studentId) {
        if (!FaceReferenceGuard.hasReferenceFace(this, dbHelper, studentId)) {
            FaceReferenceGuard.showMissingReferenceDialog(this);
            return;
        }

        SQLiteDatabase db = dbHelper.getReadableDatabase();
        String existingPhotoPath = null;

        try (Cursor cursor = db.rawQuery("SELECT " + DatabaseHelper.COL_PHOTO_PATH +
                " FROM " + DatabaseHelper.TABLE_STUDENTS +
                " WHERE " + DatabaseHelper.COL_STUDENT_ID + " = ?", new String[]{studentId})) {
            if (cursor.moveToFirst()) {
                existingPhotoPath = cursor.getString(0);
            }
        }

        pendingLocalStudentId = studentId;
        Intent intent = new Intent(StudentListActivity.this, FaceCaptureActivity.class);
        intent.putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID, studentId);
        intent.putExtra(FaceCaptureActivity.EXTRA_EXISTING_PHOTO, existingPhotoPath);
        intent.putExtra(FaceCaptureActivity.EXTRA_MODE, FaceCaptureActivity.MODE_CHECKIN);
        intent.putExtra(FaceCaptureActivity.EXTRA_FOLDER, FaceCaptureActivity.FOLDER_STUDENTS);
        intent.putExtra("subject_id", currentSubjectId);
        startActivityForResult(intent, REQUEST_CODE_FACE_CAPTURE);
    }

    private void processIdentifyResult(Intent data) {
        /*int resultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, -1);
        if (resultCode == 0) {
            int resultCount    = data.getIntExtra(Constants.EXTRA_MATCHING_COUNT, 0);
            String resultItems = data.getStringExtra(Constants.EXTRA_MATCHING_ITEMS);
            if (resultCount > 0 && resultItems != null) {
                String studentId = extractStudentIdFromResult(resultItems);
                if (studentId != null && !studentId.isEmpty()) {
                    if (isStudentInSubject(studentId, currentSubjectId)) {
                        markAttendance(studentId);
                    } else {
                        BestImageDialog dialog = new BestImageDialog(this);
                        dialog.setTitle("Thông báo!");
                        dialog.show();
                        dialog.setBestImages(null, null, null);
                        dialog.setMessage("Sinh viên không thuộc lớp này");
                    }
                } else {
                    Toast.makeText(this, "Không thể xác định sinh viên từ kết quả", Toast.LENGTH_SHORT).show();
                }
            } else {
                Toast.makeText(this, "Không tìm thấy sinh viên khớp", Toast.LENGTH_SHORT).show();
            }
        } else {
            String resultMsg = data.getStringExtra(Constants.EXTRA_RESULT_MSG);
            Toast.makeText(this, "Lỗi điểm danh: " + resultMsg, Toast.LENGTH_SHORT).show();
        }*/
    }

    private boolean isStudentInSubject(String studentId, String subjectId) {
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        boolean exists = false;
        try (Cursor cursor = db.rawQuery("SELECT COUNT(*) FROM " + DatabaseHelper.TABLE_ENROLLMENTS +
                        " WHERE " + DatabaseHelper.COL_STUDENT_ID + " = ? AND " + DatabaseHelper.COL_SUBJECT_ID + " = ?",
                new String[]{studentId, subjectId})) {
            if (cursor.moveToFirst()) exists = cursor.getInt(0) > 0;
        }
        return exists;
    }

    private String extractStudentIdFromResult(String resultItems) {
        try {
            if (resultItems.contains("ID: ")) {
                int startIndex = resultItems.indexOf("ID: ") + 4;
                int endIndex   = resultItems.indexOf(", distance:", startIndex);
                if (endIndex > startIndex)
                    return resultItems.substring(startIndex, endIndex).trim();
            }
        } catch (Exception e) { e.printStackTrace(); }
        return null;
    }

    private void processEnrollResult(Intent data) {
        /*int resultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, 0);
        if (resultCode == 0) {
            Toast.makeText(this, "Ghi danh thành công!", Toast.LENGTH_SHORT).show();
            reloadStudents(currentSubjectId);
        } else {
            Toast.makeText(this, "Lỗi ghi danh: " + data.getStringExtra(Constants.EXTRA_RESULT_MSG), Toast.LENGTH_SHORT).show();
        }*/
    }

    private void processUnenrollResult(Intent data) {
        /*int resultCode = data.getIntExtra(Constants.EXTRA_RESULT_CODE, 0);
        if (resultCode == 0) {
            Toast.makeText(this, "Hủy ghi danh thành công!", Toast.LENGTH_SHORT).show();
            reloadStudents(currentSubjectId);
        } else {
            Toast.makeText(this, "Lỗi hủy ghi danh: " + data.getStringExtra(Constants.EXTRA_RESULT_MSG), Toast.LENGTH_SHORT).show();
        }*/
    }

    private boolean checkinBusy;
    private void showPasswordDialog(boolean online) {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Nhập mật khẩu");

        final EditText input = new EditText(this);
        input.setHint("Nhập mật khẩu điểm danh");
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER | android.text.InputType.TYPE_NUMBER_VARIATION_PASSWORD);
        input.setSaveEnabled(false);
        if (android.os.Build.VERSION.SDK_INT >= 26) input.setImportantForAutofill(android.view.View.IMPORTANT_FOR_AUTOFILL_NO);
        builder.setView(PasswordUi.withShowToggle(this, input));

        builder.setPositiveButton("Xác nhận", null);
        builder.setNegativeButton("Hủy", null);
        AlertDialog dialog = builder.create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String password = input.getText().toString().trim();
            if (checkinBusy) return;
            final String requestedId = selectedStudentId, requestedSubject = currentSubjectId;
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, requestedSubject)) return;
            checkinBusy = true;
            CheckinAuthentication.verify(this, dbHelper, requestedId, password, studentName -> {
                checkinBusy = false;
                if (!Objects.equals(requestedId, selectedStudentId)
                        || !Objects.equals(requestedSubject, currentSubjectId)
                        || syncPrefs.isServerMode() != online
                        || !AccessPolicy.can(dbHelper, AccessPolicy.Action.ATTENDANCE, requestedSubject)) return;

                if (studentName == null) {
                    CheckinFeedback.failure(StudentListActivity.this);
                    Toast.makeText(StudentListActivity.this, "Sai mật khẩu điểm danh", Toast.LENGTH_SHORT).show();
                    return;
                }

                // Khung giờ điểm danh đã được kiểm tra ngay khi bấm nút "Điểm danh"
                // (xem onClickListener của btnIdentify trong onCreate).
                dialog.dismiss();
                if (online) startOnlineFaceCapture(requestedId);
                else startFaceCaptureFlow(requestedId);
            });
        }));
        dialog.show();
    }

    // ==================== XÓA / HỦY GHI DANH SINH VIÊN ====================

    /**
     * FIX: Trước đây hàm này luôn gọi dbHelper.deleteStudent(studentId), hàm này xóa
     * sinh viên khỏi TOÀN BỘ hệ thống (mọi enrollments + checkin_history ở mọi môn học).
     * Hậu quả: nếu 1 sinh viên học 2 môn, xóa ở màn hình môn A sẽ làm sinh viên biến mất
     * luôn ở môn B.
     *
     * Nay tách thành 2 trường hợp:
     *  - isAllStudentsMode == true (màn "Tất cả sinh viên"): xóa vĩnh viễn khỏi hệ thống,
     *    dùng dbHelper.deleteStudent().
     *  - isAllStudentsMode == false (đang ở trong 1 môn học cụ thể): chỉ hủy ghi danh khỏi
     *    môn học hiện tại, dùng dbHelper.unenrollStudentFromSubject(), các môn khác không
     *    bị ảnh hưởng.
     */
    private void confirmDelete(String studentId) {
        confirmDelete(studentId, currentSubjectId);
    }

    private void confirmDelete(String studentId, String subjectId) {
        boolean deleteGlobally = isAllStudentsMode && subjectId == null;
        if (!AccessPolicy.can(dbHelper, deleteGlobally
                ? AccessPolicy.Action.STUDENT_DELETE_GLOBAL : AccessPolicy.Action.STUDENT_UNENROLL,
                subjectId)) return;
        if (deleteGlobally) {
            new AlertDialog.Builder(this)
                    .setTitle("Vô hiệu hóa hồ sơ sinh viên")
                    .setMessage("Sinh viên sẽ ngừng tham gia điểm danh. Hồ sơ, môn học và lịch sử điểm danh được giữ lại.")
                    .setPositiveButton("Vô hiệu hóa", (dialog, which) -> {
                        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_DELETE_GLOBAL, null)) return;
                        boolean success = dbHelper.deleteStudent(studentId);
                        if (success) {
                            Toast.makeText(StudentListActivity.this, "Đã vô hiệu hóa hồ sơ sinh viên", Toast.LENGTH_SHORT).show();
                            if (studentId.equals(selectedStudentId)) {
                                selectedStudentId = null;
                            }
                            reloadStudents(currentSubjectId);
                            com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                        } else {
                            Toast.makeText(StudentListActivity.this, "Xóa thất bại", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Hủy", null)
                    .show();
        } else {
            new AlertDialog.Builder(this)
                    .setTitle("Xóa sinh viên khỏi môn học")
                    .setMessage("Bạn có chắc muốn xóa sinh viên này khỏi môn học hiện tại?\n" +
                            "Sinh viên vẫn được giữ nguyên ở các môn học khác (nếu có).")
                    .setPositiveButton("Xóa", (dialog, which) -> {
                        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_UNENROLL, subjectId)) return;
                        boolean success = dbHelper.unenrollStudentFromSubject(studentId, subjectId);
                        if (success) {
                            Toast.makeText(StudentListActivity.this, "Đã xóa sinh viên khỏi môn học", Toast.LENGTH_SHORT).show();
                            if (studentId.equals(selectedStudentId)) {
                                selectedStudentId = null;
                            }
                            reloadStudents(currentSubjectId);
                            com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                        } else {
                            Toast.makeText(StudentListActivity.this, "Xóa thất bại", Toast.LENGTH_SHORT).show();
                        }
                    })
                    .setNegativeButton("Hủy", null)
                    .show();
        }
    }

    /**
     * Xóa file ảnh khuôn mặt của sinh viên khỏi bộ nhớ.
     * Chỉ gọi khi xóa VĨNH VIỄN sinh viên khỏi hệ thống (isAllStudentsMode == true),
     * để tránh file mồ côi gây ra lỗi phát hiện gian lận khi đăng ký khuôn mặt mới.
     * Không gọi khi chỉ hủy ghi danh khỏi 1 môn học, vì sinh viên còn có thể ở môn khác.
     */
    @Override
    protected void onResume() {
        super.onResume();
        if (currentSubjectId != null && !isFinishing() && syncPrefs != null) updateGroupActions();
        contextMonitor = new AttendanceContextGuard.Monitor(this, currentSubjectId);
        reloadStudents(currentSubjectId);
        com.iritech.irissample.sync.worker.SyncWorkScheduler.startForegroundAutoSync(
                this, () -> reloadStudents(currentSubjectId));
    }

    @Override
    protected void onPause() {
        if (contextMonitor != null) { contextMonitor.close(); contextMonitor = null; }
        super.onPause();
        com.iritech.irissample.sync.worker.SyncWorkScheduler.stopForegroundAutoSync();
    }

    @Override
    protected void onDestroy() {
        if (adapter != null) adapter.close();
        attendanceWorker.shutdown();
        super.onDestroy();
    }

    private void deleteStudentPhotoFile(String studentId) {
        File dir = new File(getExternalFilesDir(null), "students");
        if (!dir.exists()) return;

        String[] prefixes = {"face_", "avatar_"};
        for (String prefix : prefixes) {
            File file = new File(dir, prefix + studentId + ".jpg");
            if (file.exists()) {
                boolean deleted = file.delete();
                if (!deleted) {
                    android.util.Log.w("StudentListActivity",
                            "Không thể xóa file ảnh: " + file.getAbsolutePath());
                }
            }
        }
    }

    // ==================== PERMISSIONS ====================

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_IRIS_PERMISSIONS) {
            boolean allGranted = grantResults.length > 0;
            for (int r : grantResults)
                if (r != PackageManager.PERMISSION_GRANTED) { allGranted = false; break; }
            if (allGranted && pendingIrisIntent != null) {
                //LicenseCheckHelper.checkLicenseAndStartCapture(this, pendingIrisIntent, pendingRequestCode);
                pendingIrisIntent = null;
            } else {
                Toast.makeText(this, "Cần cấp quyền Camera và bộ nhớ để sử dụng tính năng.", Toast.LENGTH_LONG).show();
            }
        }
    }
}
