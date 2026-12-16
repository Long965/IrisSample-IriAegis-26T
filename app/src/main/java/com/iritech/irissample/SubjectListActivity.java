package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;


import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.MenuItem;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.AdapterView;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;


import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.iritech.irissample.adapter.SubjectWithSchedulesAdapter;
import com.iritech.irissample.model.SubjectWithSchedules;
import com.google.android.material.floatingactionbutton.FloatingActionButton;




import java.util.ArrayList;

import java.util.List;



/**
 * Activity hiển thị danh sách môn học
 * - Super Admin: thấy tất cả môn, import CSV, gán giảng viên
 * - Admin: chỉ thấy môn của mình
 */
public class SubjectListActivity extends AppCompatActivity {



    private RecyclerView recyclerSubjects;
    private View layoutEmptyState;
    private EditText editSearchSubject;
    private DatabaseHelper dbHelper;
    private SubjectWithSchedulesAdapter adapter;
    private List<SubjectWithSchedules> subjectList;
    private List<SubjectWithSchedules> allSubjectList;
    private FloatingActionButton btnAddSubject;
    private ImageButton btnImportSubjectsCsv;
    private String currentUserEmail;
    private String currentAdminId;
    private String currentRole;
    private Bundle screenIdentity;
    private boolean isSuperAdmin;
    private Spinner instructorFilter;
    private Spinner assignmentFilter;
    private final List<String> filterInstructorIds = new ArrayList<>();
    private String selectedInstructorId;
    private int selectedAssignment;
    private retrofit2.Call<AdminStatusRepository.Directory> assignmentRequest;

    private void setUpShell(boolean filtersOpen) {
        showFilters(filtersOpen);
        findViewById(R.id.btnSubjectFilters).setOnClickListener(v ->
                showFilters(findViewById(R.id.layoutSubjectFilters).getVisibility() != View.VISIBLE));
        findViewById(R.id.navHome).setOnClickListener(v -> openHome(false));
        findViewById(R.id.navMe).setOnClickListener(v -> openHome(true));
        FeatureUi.markActiveNav(this, R.id.navCourses);
    }

    private void showFilters(boolean open) {
        findViewById(R.id.layoutSubjectFilters).setVisibility(open ? View.VISIBLE : View.GONE);
        ((TextView) findViewById(R.id.btnSubjectFilters)).setText(
                open ? R.string.subject_filters_close : R.string.subject_filters_open);
    }

    private void openHome(boolean me) {
        startActivity(new Intent(this, MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP)
                .putExtra("USER_EMAIL", AccessPolicy.email())
                .putExtra("show_me", me));
        finish();
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_subject_list);
        setUpShell(savedInstanceState != null && savedInstanceState.getBoolean("filters_open"));

        recyclerSubjects = findViewById(R.id.recyclerSubjects);
        layoutEmptyState = findViewById(R.id.layoutEmptyState);
        editSearchSubject = findViewById(R.id.editSearchSubject);
        btnAddSubject = findViewById(R.id.btnAddSubject);
        btnImportSubjectsCsv = findViewById(R.id.btnImportSubjectsCsv);
        
        dbHelper = DatabaseHelper.getInstance(this);
        currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        if (!AccessPolicy.matchesIntentEmail(getIntent())
                || !AccessPolicy.require(this, dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)) {
            finish();
            return;
        }
        currentUserEmail = AccessPolicy.email();
        currentAdminId = dbHelper.getAdminIdByEmail(currentUserEmail);
        currentRole = dbHelper.getAdminRole(currentUserEmail);
        screenIdentity = savedInstanceState == null ? ExistingStudentEnrollmentRepository.identity(this)
                : savedInstanceState.getBundle("subject_list_identity");
        if (savedInstanceState == null)
            screenIdentity.putString(SubjectCsvImportViewModel.ROLE, currentRole);
        if (!hasScreenAccess()) { finish(); return; }
        isSuperAdmin = "SUPER_ADMIN".equals(currentRole);
        if (!ImportPermissions.canImportSubjects(dbHelper, currentUserEmail)) {
            Toast.makeText(this, "Bạn không có quyền quản lý môn học", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        setupRecyclerView();
        setupFilters(savedInstanceState);
        loadSubjects();
        setupSearch();

        // Nút thêm môn học
        btnAddSubject.setOnClickListener(v -> {
            if (!hasScreenAccess() || !AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
            Intent intent = new Intent(SubjectListActivity.this, AddSubjectActivity.class);
            intent.putExtra("USER_EMAIL", currentUserEmail);
            intent.putExtra("MODE", "ADD");
            startActivity(intent);
        });

        // Nút import môn học từ CSV (Super Admin và Admin)
        btnImportSubjectsCsv.setVisibility(View.VISIBLE);
        btnImportSubjectsCsv.setOnClickListener(v -> openSubjectCsvPicker());
    }

    /**
     * Setup RecyclerView với adapter
     */
    private void setupRecyclerView() {
        allSubjectList = new ArrayList<>();
        subjectList = new ArrayList<>();
        adapter = new SubjectWithSchedulesAdapter(this, subjectList);
        recyclerSubjects.setLayoutManager(new LinearLayoutManager(this));
        recyclerSubjects.setHasFixedSize(true);
        recyclerSubjects.setItemViewCacheSize(20);
        recyclerSubjects.setAdapter(adapter);

        // Listener cho các hành động
        adapter.setOnSubjectActionListener(new SubjectWithSchedulesAdapter.OnSubjectActionListener() {
            @Override
            public void onSubjectClick(SubjectWithSchedules subject) {
                showSubjectDetailDialog(subject);
            }

            @Override
            public void onViewStudentsClick(SubjectWithSchedules subject) {
                openSubjectScreen(subject, AccessPolicy.Action.STUDENT_VIEW, StudentListActivity.class);
            }

            @Override
            public void onHistoryClick(SubjectWithSchedules subject) {
                openSubjectScreen(subject, AccessPolicy.Action.ATTENDANCE, AttendanceManagementActivity.class);
            }

            @Override
            public void onImportStudentsClick(SubjectWithSchedules subject) {
                openSubjectScreen(subject, AccessPolicy.Action.STUDENT_IMPORT, ImportCsvActivity.class);
            }

            @Override
            public void onMoreOptionsClick(SubjectWithSchedules subject, View anchor) {
                showSubjectMenu(subject, anchor);
            }
        });
    }

    /**
     * Load danh sách môn học từ database (phân quyền theo role)
     */
    private void loadSubjects() {
        allSubjectList.clear();
        subjectList.clear();
        if (!hasScreenAccess()) { adapter.notifyDataSetChanged(); finish(); return; }

        // Super Admin: thấy tất cả, Admin: chỉ thấy môn của mình
        Cursor cursor;
        if (isSuperAdmin) {
            cursor = dbHelper.getAllSubjectsWithInstructor();
        } else {
            cursor = dbHelper.getSubjectsByInstructor(currentAdminId);
        }

        if (cursor != null && cursor.moveToFirst()) {
            do {
                String subjectId = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_ID));
                String subjectName = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_NAME));
                String timeSlot = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_TIME_SLOT));
                String createdBy = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_CREATED_BY));
                String instructorId = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID));
                String subjectStatus = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_STATUS));
                String createdAt = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_CREATED_AT));

                // Lấy tên giảng viên từ LEFT JOIN
                int instrNameIdx = cursor.getColumnIndex("instructor_name");
                String instructorName = (instrNameIdx != -1) ? cursor.getString(instrNameIdx) : null;

                SubjectWithSchedules subject = new SubjectWithSchedules(
                    subjectId, subjectName, timeSlot, createdBy,
                    instructorId, subjectStatus, instructorName, createdAt);
                subject.setStudentCount(cursor.getInt(cursor.getColumnIndexOrThrow("student_count")));

                allSubjectList.add(subject);
            } while (cursor.moveToNext());
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }

        rebuildInstructorFilter();
        filterSubjects();
    }

    private void setupFilters(Bundle state) {
        instructorFilter = findViewById(R.id.filterSubjectInstructor);
        assignmentFilter = findViewById(R.id.filterSubjectAssignment);
        if (state != null) {
            selectedInstructorId = state.getString("subject_filter_instructor");
            selectedAssignment = Math.max(0, Math.min(2, state.getInt("subject_filter_assignment")));
            editSearchSubject.setText(state.getString("subject_filter_search", ""));
        }
        ArrayAdapter<CharSequence> choices = ArrayAdapter.createFromResource(this,
                R.array.subject_assignment_filters, R.layout.item_instructor_selected);
        choices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        assignmentFilter.setAdapter(choices);
        assignmentFilter.setSelection(selectedAssignment);
        assignmentFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedAssignment = position;
                filterSubjects();
            }
            public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void rebuildInstructorFilter() {
        instructorFilter.setOnItemSelectedListener(null);
        filterInstructorIds.clear();
        filterInstructorIds.add(null);
        List<String> labels = new ArrayList<>();
        labels.add(getString(R.string.subject_all_instructors));
        for (SubjectWithSchedules subject : allSubjectList) {
            String id = subject.getInstructorId();
            if (subject.isAssigned() && !filterInstructorIds.contains(id)) {
                filterInstructorIds.add(id);
                String name = subject.getInstructorName();
                labels.add(name == null || name.trim().isEmpty() ? id : name + " (" + id + ")");
            }
        }
        int position = filterInstructorIds.indexOf(selectedInstructorId);
        if (position < 0) { position = 0; selectedInstructorId = null; }
        ArrayAdapter<String> choices = new ArrayAdapter<>(this,
                R.layout.item_instructor_selected, labels);
        choices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        instructorFilter.setAdapter(choices);
        instructorFilter.setSelection(position);
        instructorFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < filterInstructorIds.size()) {
                    selectedInstructorId = filterInstructorIds.get(position);
                    filterSubjects();
                }
            }
            public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    @Override protected void onSaveInstanceState(Bundle outState) {
        outState.putBoolean("filters_open",
                findViewById(R.id.layoutSubjectFilters).getVisibility() == View.VISIBLE);
        outState.putBundle("subject_list_identity", screenIdentity);
        outState.putString("subject_filter_instructor", selectedInstructorId);
        outState.putInt("subject_filter_assignment", selectedAssignment);
        outState.putString("subject_filter_search", editSearchSubject.getText().toString());
        super.onSaveInstanceState(outState);
    }

    private void setupSearch() {
        editSearchSubject.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
                filterSubjects();
            }

            @Override
            public void afterTextChanged(Editable s) {
            }
        });
    }

    private void filterSubjects() {
        subjectList.clear();
        String searchText = editSearchSubject.getText().toString().trim();

        for (SubjectWithSchedules subject : allSubjectList) {
            boolean matchSearch = searchText.isEmpty()
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(subject.getSubjectName(), searchText)
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(subject.getSubjectId(), searchText)
                    || (subject.getInstructorName() != null && VietnameseStringUtils.containsIgnoreCaseAndAccents(subject.getInstructorName(), searchText));

            boolean matchInstructor = selectedInstructorId == null
                    || selectedInstructorId.equals(subject.getInstructorId());
            boolean matchAssignment = selectedAssignment == 0
                    || (selectedAssignment == 1 && subject.isAssigned())
                    || (selectedAssignment == 2 && !subject.isAssigned());
            if (matchSearch && matchInstructor && matchAssignment) {
                subjectList.add(subject);
            }
        }

        // Môn đang đến giờ học lên đầu; sắp xếp ổn định nên các môn còn lại giữ thứ tự cũ.
        java.util.Collections.sort(subjectList, (a, b) -> Boolean.compare(
                ClassTime.isNow(b.getTimeSlot()), ClassTime.isNow(a.getTimeSlot())));

        adapter.notifyDataSetChanged();
        updateEmptyState();
    }

    /**
     * Hiển thị menu context (Sửa/Xóa)
     */
    private void showSubjectMenu(SubjectWithSchedules subject, View anchor) {
        // Kiểm tra quyền: Admin chỉ sửa/xóa môn của mình
        if (!isSuperAdmin) {
            boolean isOwned = dbHelper.isSubjectOwnedByAdmin(subject.getSubjectId(), currentAdminId);
            if (!isOwned) {
                Toast.makeText(this, "Bạn không có quyền chỉnh sửa môn học này", Toast.LENGTH_SHORT).show();
                return;
            }
        }

        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_subject_options, popup.getMenu());

        MenuItem assignItem = popup.getMenu().findItem(R.id.action_assign_instructor);
        if (assignItem != null) {
            assignItem.setVisible(isSuperAdmin);
        }

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();

            if (itemId == R.id.action_assign_instructor) {
                showAssignInstructorDialog(subject);
                return true;
            } else if (itemId == R.id.action_edit_subject) {
                openEditSubject(subject);
                return true;
            } else if (itemId == R.id.action_delete_subject) {
                confirmDeleteSubject(subject);
                return true;
            }

            return false;
        });

        popup.show();
    }

    /**
     * Mở màn hình sửa môn học
     */
    private void openEditSubject(SubjectWithSchedules subject) {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_EDIT, subject.getSubjectId())) return;
        Intent intent = new Intent(this, AddSubjectActivity.class);
        intent.putExtra("USER_EMAIL", currentUserEmail);
        intent.putExtra("MODE", "EDIT");
        intent.putExtra("SUBJECT_ID", subject.getSubjectId());
        startActivity(intent);
    }

    /**
     * Xác nhận xóa môn học
     */
    private void confirmDeleteSubject(SubjectWithSchedules subject) {
        new AlertDialog.Builder(this)
            .setTitle("Xóa Môn Học")
            .setMessage("Bạn có chắc muốn xóa môn học \"" + subject.getSubjectName() + "\"?\n\n" +
                       "Lưu ý: Tất cả sinh viên đã đăng ký và dữ liệu điểm danh sẽ bị xóa!")
            .setPositiveButton("Xóa", (dialog, which) -> deleteSubject(subject))
            .setNegativeButton("Hủy", null)
            .show();
    }

    /**
     * Xóa môn học khỏi database
     */
    private void deleteSubject(SubjectWithSchedules subject) {
        boolean deleted;
        try {
            synchronized (DatabaseWriteLock.class) {
                if (!canAccessSubject(subject, AccessPolicy.Action.SUBJECT_EDIT)) return;
                deleted = dbHelper.deleteSubject(subject.getSubjectId());
            }
        } catch (RuntimeException unavailable) {
            Toast.makeText(this, "Không thể xóa môn học. Vui lòng thử lại.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (deleted) {
            Toast.makeText(this, "Đã xóa môn học", Toast.LENGTH_SHORT).show();
            loadSubjects();
            com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
        }
    }
    /**
     * Mở file picker để chọn CSV import môn học
     */
    private void openSubjectCsvPicker() {
        if (!hasScreenAccess() || !AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
        startActivity(new Intent(this, SubjectCsvImportActivity.class)
                .putExtra("USER_EMAIL", currentUserEmail)
                .putExtra(SubjectCsvImportActivity.IDENTITY, new Bundle(screenIdentity)));
    }

    private boolean hasScreenAccess() {
        return screenIdentity != null
                && new ExistingStudentEnrollmentRepository(this, null, screenIdentity).sameIdentity()
                && AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)
                && java.util.Objects.equals(screenIdentity.getString(SubjectCsvImportViewModel.ROLE),
                        dbHelper.getAdminRole(AccessPolicy.email()));
    }
    public static boolean isSubjectCsvHeader(String header) {
        if (header == null) return false;
        if (header.startsWith("\uFEFF")) header = header.substring(1);
        String[] columns = header.split(",", -1);
        if (columns.length != 3 && columns.length != 4) return false;
        String[] expected = {"subject_id", "subject_name", "time_slot", "instructor_id"};
        for (int i = 0; i < columns.length; i++) {
            if (!expected[i].equals(columns[i].trim().toLowerCase(java.util.Locale.ROOT))) return false;
        }
        return true;
    }

    /**
     * Cập nhật trạng thái danh sách trống
     */
    private void updateEmptyState() {
        if (subjectList.isEmpty()) {
            layoutEmptyState.setVisibility(View.VISIBLE);
            recyclerSubjects.setVisibility(View.GONE);
        } else {
            layoutEmptyState.setVisibility(View.GONE);
            recyclerSubjects.setVisibility(View.VISIBLE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isFinishing()) return;
        loadSubjects();
        if (isFinishing()) return;
        com.iritech.irissample.sync.worker.SyncWorkScheduler.startForegroundAutoSync(this, this::loadSubjects);
    }

    @Override
    protected void onPause() {
        super.onPause();
        com.iritech.irissample.sync.worker.SyncWorkScheduler.stopForegroundAutoSync();
    }

    @Override protected void onDestroy() {
        if (assignmentRequest != null) assignmentRequest.cancel();
        assignmentRequest = null;
        super.onDestroy();
    }

    /**
     * Hiển thị dialog chi tiết môn học khi click vào item
     */
    private boolean canAccessSubject(SubjectWithSchedules subject, AccessPolicy.Action action) {
        if (!hasScreenAccess() || currentUserEmail == null || !currentUserEmail.equals(AccessPolicy.email())
                || !AccessPolicy.can(dbHelper, action, subject.getSubjectId())) return false;
        try (Cursor cursor = dbHelper.getSubjectById(subject.getSubjectId())) {
            return cursor != null && cursor.moveToFirst();
        }
    }

    private void openSubjectScreen(SubjectWithSchedules subject, AccessPolicy.Action action,
                                   Class<? extends Activity> screen) {
        // The dialog/card may outlive an assignment, account, or signed-in principal change.
        if (!canAccessSubject(subject, action)) {
            Toast.makeText(this, R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
            return;
        }
        Intent intent = new Intent(this, screen);
        intent.putExtra("subject_id", subject.getSubjectId());
        intent.putExtra("USER_EMAIL", currentUserEmail);
        startActivity(intent);
    }

    private void showSubjectDetailDialog(SubjectWithSchedules subject) {
        if (!canAccessSubject(subject, AccessPolicy.Action.SUBJECT_VIEW)) return;
        StringBuilder info = new StringBuilder();
        if (subject.getStudentCount() >= 0) {
            info.append(getString(R.string.subject_student_count, subject.getStudentCount())).append("\n\n");
        }
        info.append("Mã môn học: ").append(subject.getSubjectId()).append("\n\n");
        info.append("Tên môn học: ").append(subject.getSubjectName()).append("\n\n");

        String timeSlot = subject.getTimeSlot();
        if (timeSlot != null && !timeSlot.isEmpty()) {
            info.append("Khung giờ học: ").append(timeSlot).append("\n\n");
        }

        if (subject.isAssigned() && subject.getInstructorName() != null) {
            info.append("Giảng viên: ").append(subject.getInstructorName()).append("\n\n");
        } else {
            info.append("Giảng viên: Chưa phân công\n\n");
        }

        info.append("Trạng thái: ").append(subject.isAssigned() ? "Đã phân công" : "Chưa phân công").append("\n\n");

        if (subject.getCreatedAt() != null && !subject.getCreatedAt().isEmpty()) {
            info.append("Ngày tạo: ").append(subject.getCreatedAt());
        }

        View content = getLayoutInflater().inflate(R.layout.dialog_subject_detail, null);
        ((TextView) content.findViewById(R.id.subjectDetailInfo)).setText(info.toString().trim());
        View roster = content.findViewById(R.id.subjectDetailStudents);
        View csv = content.findViewById(R.id.subjectDetailImport);
        // Only retain the direct import shortcuts if the course menu is inaccessible.
        boolean directImport = canAccessSubject(subject, AccessPolicy.Action.STUDENT_IMPORT)
                && !(canAccessSubject(subject, AccessPolicy.Action.STUDENT_VIEW)
                && canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE));
        View template = content.findViewById(R.id.subjectDetailTemplate);
        template.setVisibility(directImport ? View.VISIBLE : View.GONE);
        template.setOnClickListener(v -> openSubjectScreen(subject, AccessPolicy.Action.STUDENT_IMPORT, CsvTemplateActivity.class));
        if (getResources().getBoolean(R.bool.show_session_tools)) {
            View reports = content.findViewById(R.id.subjectDetailReports);
            View sessions = content.findViewById(R.id.subjectDetailSessions);
            boolean online = new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode();
            content.findViewById(R.id.subjectDetailOnlineNotice).setVisibility(!online
                    && canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE) ? View.VISIBLE : View.GONE);
            FeatureUi.styleButton((android.widget.Button) sessions, true);
            FeatureUi.styleButton((android.widget.Button) reports, false);
            sessions.setEnabled(online); reports.setEnabled(online);
            sessions.setVisibility(canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE) ? View.VISIBLE : View.GONE);
            sessions.setOnClickListener(v -> {
                if (new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()
                        && canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE))
                    startActivity(AttendanceSessionActivity.intent(this, subject.getSubjectId()));
            });
            reports.setVisibility(canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE) ? View.VISIBLE : View.GONE);
            reports.setOnClickListener(v -> {
                if (new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()
                        && canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE))
                    startActivity(AttendanceSessionActivity.reportIntent(this, subject.getSubjectId()));
            });
        }
        View legacyReports = content.findViewById(R.id.subjectDetailLegacyReports);
        legacyReports.setVisibility(View.GONE);
        legacyReports.setOnClickListener(v -> openSubjectScreen(subject, AccessPolicy.Action.ATTENDANCE, AttendanceManagementActivity.class));
        roster.setVisibility(View.GONE);
        csv.setVisibility(directImport ? View.VISIBLE : View.GONE);
        roster.setOnClickListener(v -> openSubjectScreen(subject, AccessPolicy.Action.STUDENT_VIEW, StudentListActivity.class));
        csv.setOnClickListener(v -> openSubjectScreen(subject, AccessPolicy.Action.STUDENT_IMPORT, ImportCsvActivity.class));
        AlertDialog.Builder builder = new AlertDialog.Builder(this)
            .setTitle(subject.getSubjectName())
            .setView(content)
            .setPositiveButton("Đóng", null);

        if (canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) {
            builder.setNeutralButton("Phân công GV", (dialog, which) -> {
                if (canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) showAssignInstructorDialog(subject);
            });
        }

        AlertDialog dialog = builder.create();
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }

    /**
     * Dialog phân công giảng viên nhanh cho môn học (chỉ dành cho Super Admin)
     */
    private void showAssignInstructorDialog(SubjectWithSchedules subject) {
        if (!canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) return;

        if (new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) {
            if (assignmentRequest != null) assignmentRequest.cancel();
            try {
                AdminStatusRepository repository = createAssignmentRepository();
                Toast.makeText(this, "Đang tải giảng viên từ server…", Toast.LENGTH_SHORT).show();
                loadAssignmentPage(subject, repository, 0, -1, new ArrayList<>(), new ArrayList<>(), new java.util.HashSet<>());
            } catch (IllegalArgumentException | SecurityException unavailable) {
                assignmentUnavailable();
            }
            return;
        }

        List<String> instructorIds = new ArrayList<>();
        List<String> instructorNames = new ArrayList<>();

        instructorIds.add(null);
        instructorNames.add("— Chưa phân công (Hủy phân công) —");

        Cursor cursor = dbHelper.getAllInstructors();
        if (cursor != null && cursor.moveToFirst()) {
            do {
                String id = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ID));
                String name = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
                String code = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_CODE));
                String role = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ROLE));
                instructorIds.add(id);
                StringBuilder label = new StringBuilder(name);
                if (code != null && !code.isEmpty()) {
                    label.append(" (").append(code).append(")");
                }
                if ("SUPER_ADMIN".equals(role)) {
                    label.append(" (Super Admin)");
                }
                instructorNames.add(label.toString());
            } while (cursor.moveToNext());
            cursor.close();
        } else if (cursor != null) {
            cursor.close();
        }

        showAssignmentChoices(subject, instructorIds, instructorNames, null);
    }

    protected AdminStatusRepository createAssignmentRepository() {
        return new AdminStatusRepository(this, AttendanceSessionRepository.identity(this));
    }

    private void assignmentUnavailable() {
        assignmentRequest = null;
        if (!isDestroyed() && !isFinishing()) Toast.makeText(this,
                "Không thể xác minh danh sách giảng viên. Vui lòng tải lại.", Toast.LENGTH_LONG).show();
    }

    private void loadAssignmentPage(SubjectWithSchedules subject, AdminStatusRepository repository,
            int offset, int total, List<String> ids, List<String> names, java.util.Set<String> seen) {
        if (isDestroyed() || isFinishing() || !repository.authorized()
                || !canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) return;
        retrofit2.Call<AdminStatusRepository.Directory> request = repository.search(null, offset);
        assignmentRequest = request;
        request.enqueue(new retrofit2.Callback<AdminStatusRepository.Directory>() {
            @Override public void onResponse(retrofit2.Call<AdminStatusRepository.Directory> call,
                    retrofit2.Response<AdminStatusRepository.Directory> response) {
                if (call != assignmentRequest || isDestroyed() || isFinishing()) return;
                if (!repository.authorized() || !canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) {
                    assignmentUnavailable(); return;
                }
                AdminStatusRepository.Directory page = response.body();
                if (!response.isSuccessful() || page == null || page.items == null || page.total == null
                        || page.limit == null || page.limit != 100 || page.offset == null || page.offset != offset
                        || page.count == null || page.count != page.items.size() || page.count > 100
                        || page.total < (long)offset + page.count || (total >= 0 && page.total != total)
                        || (page.count == 0 && offset < page.total)) {
                    assignmentUnavailable(); return;
                }
                for (AdminStatusRepository.Admin admin : page.items) {
                    if (admin == null || admin.admin_id == null || admin.admin_id.trim().isEmpty()
                            || admin.admin_id.length() > 255 || admin.is_active == null
                            || !("ADMIN".equals(admin.role) || "SUPER_ADMIN".equals(admin.role))
                            || !seen.add(admin.admin_id)) { assignmentUnavailable(); return; }
                    if (!admin.is_active) continue;
                    ids.add(admin.admin_id);
                    names.add((admin.full_name == null ? admin.admin_id : admin.full_name)
                            + " (" + admin.admin_id + ")" + ("SUPER_ADMIN".equals(admin.role) ? " (Super Admin)" : ""));
                }
                int next = offset + page.count;
                if (next < page.total) {
                    loadAssignmentPage(subject, repository, next, page.total, ids, names, seen);
                } else {
                    assignmentRequest = null;
                    ids.add(0, null); names.add(0, "— Chưa phân công (Hủy phân công) —");
                    showAssignmentChoices(subject, ids, names, repository);
                }
            }
            @Override public void onFailure(retrofit2.Call<AdminStatusRepository.Directory> call, Throwable failure) {
                if (call == assignmentRequest) assignmentUnavailable();
            }
        });
    }

    private void showAssignmentChoices(SubjectWithSchedules subject, List<String> instructorIds,
            List<String> instructorNames, AdminStatusRepository repository) {
        // An unavailable current assignee must never silently become an unassignment.
        String unavailableId = subject.getInstructorId() != null && !instructorIds.contains(subject.getInstructorId())
                ? subject.getInstructorId() : null;
        if (unavailableId != null) {
            instructorIds.add(unavailableId);
            instructorNames.add("Phân công hiện tại không khả dụng (" + unavailableId + ") — hãy chọn lại");
        }
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(LinearLayout.VERTICAL);
        int padding = (int) (16 * getResources().getDisplayMetrics().density);
        layout.setPadding(padding, padding, padding, padding);

        TextView label = new TextView(this);
        label.setText("Chọn giảng viên phụ trách môn " + subject.getSubjectName() + ":");
        FeatureUi.label(label);
        label.setPadding(0, 0, 0, (int) (8 * getResources().getDisplayMetrics().density));
        layout.addView(label);

        Spinner spinner = new Spinner(this); FeatureUi.spinner(spinner);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                R.layout.item_instructor_selected, instructorNames);
        adapter.setDropDownViewResource(R.layout.item_instructor_dropdown);
        spinner.setAdapter(adapter);

        String currentInstructorId = subject.getInstructorId();
        if (currentInstructorId != null) {
            for (int i = 0; i < instructorIds.size(); i++) {
                if (currentInstructorId.equals(instructorIds.get(i))) {
                    spinner.setSelection(i);
                    break;
                }
            }
        }
        layout.addView(spinner);

        new AlertDialog.Builder(this)
                .setTitle("Phân công giảng viên")
                .setView(layout)
                .setPositiveButton("Lưu", (dialog, which) -> {
                    if (!canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) {
                        Toast.makeText(this, R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    if (repository != null && !repository.authorized()) { assignmentUnavailable(); return; }
                    int selectedPos = spinner.getSelectedItemPosition();
                    String selectedId = (selectedPos > 0) ? instructorIds.get(selectedPos) : null;
                    if (unavailableId != null && unavailableId.equals(selectedId)) { assignmentUnavailable(); return; }
                    boolean success = dbHelper.assignInstructor(subject.getSubjectId(), selectedId);
                    if (success) {
                        com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                        boolean serverMode = new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode();
                        Toast.makeText(this, serverMode ? R.string.subject_assignment_queued
                                : R.string.subject_assignment_saved, Toast.LENGTH_LONG).show();
                        loadSubjects();
                    } else {
                        Toast.makeText(this, "Không thể phân công giảng viên", Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("Hủy", null)
                .show();
    }
}
