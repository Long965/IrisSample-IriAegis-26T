package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.LayoutInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.EditText;
import android.widget.PopupMenu;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.iritech.irissample.adapter.SubjectWithSchedulesAdapter;
import com.iritech.irissample.model.SubjectWithSchedules;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

public class SubjectListFragment extends Fragment {
    private DatabaseHelper dbHelper;
    private SubjectWithSchedulesAdapter adapter;
    private final List<SubjectWithSchedules> subjects = new ArrayList<>();
    private final List<SubjectWithSchedules> allSubjects = new ArrayList<>();
    private final List<String> instructorIds = new ArrayList<>();
    private RecyclerView recycler;
    private View emptyState;
    private EditText search;
    private Spinner instructorFilter;
    private Spinner assignmentFilter;
    private String currentEmail;
    private String currentAdminId;
    private String currentRole;
    private String selectedInstructorId;
    private int selectedAssignment;
    private static final int ALL = 0, ACTIVE = 1, TODAY = 2;
    private int quick;
    private ActiveCourses active = new ActiveCourses();
    private Bundle screenIdentity;
    private okhttp3.Call countsCall;

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container,
            @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_subjects, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle state) {
        dbHelper = DatabaseHelper.getInstance(requireContext());
        currentEmail = AccessPolicy.email();
        if (currentEmail == null
                || !AccessPolicy.require(requireActivity(), dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)) {
            requireActivity().finish();
            return;
        }
        currentAdminId = dbHelper.getAdminIdByEmail(currentEmail);
        currentRole = dbHelper.getAdminRole(currentEmail);
        screenIdentity = state == null ? ExistingStudentEnrollmentRepository.identity(requireContext())
                : state.getBundle("subject_list_identity");
        if (screenIdentity == null) screenIdentity = ExistingStudentEnrollmentRepository.identity(requireContext());
        screenIdentity.putString(SubjectCsvImportViewModel.ROLE, currentRole);

        recycler = view.findViewById(R.id.recyclerSubjects);
        emptyState = view.findViewById(R.id.layoutEmptyState);
        search = view.findViewById(R.id.editSearchSubject);
        instructorFilter = view.findViewById(R.id.filterSubjectInstructor);
        assignmentFilter = view.findViewById(R.id.filterSubjectAssignment);
        adapter = new SubjectWithSchedulesAdapter(requireContext(), subjects);
        adapter.checkinShortcut = true;
        recycler.setLayoutManager(new LinearLayoutManager(requireContext()));
        recycler.setHasFixedSize(true);
        recycler.setItemViewCacheSize(20);
        recycler.setAdapter(adapter);
        setupActions();
        setupFilters(state);
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { filterSubjects(); }
            @Override public void afterTextChanged(Editable s) { }
        });
        View filters = view.findViewById(R.id.layoutSubjectFilters);
        view.findViewById(R.id.btnSubjectFilters).setOnClickListener(v ->
                FilterSheet.open(requireContext(), getViewLifecycleOwner(), filters, () -> {
                    instructorFilter.setSelection(0);
                    assignmentFilter.setSelection(0);
                }));
        PullRefresh.attach(view.findViewById(R.id.refreshSubjects), recycler, this::loadSubjects);
        setUpAddButton(view.findViewById(R.id.btnAddSubject));
        loadSubjects();
    }

    /** Một nút + duy nhất; có cả hai quyền thì hỏi thêm tay hay nhập từ file. */
    private void setUpAddButton(FloatingActionButton add) {
        boolean canCreate = AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null);
        boolean canImport = ImportPermissions.canImportSubjects(dbHelper, currentEmail);
        add.setVisibility(canCreate || canImport ? View.VISIBLE : View.GONE);
        add.setOnClickListener(v -> {
            if (!canImport) { addSubject(); return; }
            if (!canCreate) { importSubjects(); return; }
            PopupMenu menu = new PopupMenu(requireContext(), add);
            menu.getMenu().add(0, 0, 0, "Thêm môn học");
            menu.getMenu().add(0, 1, 1, "Nhập từ tệp CSV");
            menu.setOnMenuItemClickListener(item -> {
                if (item.getItemId() == 0) addSubject(); else importSubjects();
                return true;
            });
            menu.show();
        });
    }

    private void addSubject() {
        if (!hasScreenAccess() || !AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
        startActivity(new Intent(requireContext(), AddSubjectActivity.class)
                .putExtra("USER_EMAIL", currentEmail).putExtra("MODE", "ADD"));
    }

    private void importSubjects() {
        if (!hasScreenAccess() || !ImportPermissions.canImportSubjects(dbHelper, currentEmail)
                || !AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
        startActivity(new Intent(requireContext(), SubjectCsvImportActivity.class)
                .putExtra("USER_EMAIL", currentEmail)
                .putExtra(SubjectCsvImportActivity.IDENTITY, new Bundle(screenIdentity)));
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putBundle("subject_list_identity", screenIdentity);
        outState.putString("subject_filter_instructor", selectedInstructorId);
        outState.putInt("subject_filter_assignment", selectedAssignment);
        outState.putInt("subject_filter_quick", quick);
        if (search != null) outState.putString("subject_filter_search", search.getText().toString());
    }

    @Override
    public void onResume() {
        super.onResume();
        if (recycler != null && isAdded()) {
            loadSubjects();
            com.iritech.irissample.sync.worker.SyncWorkScheduler.startForegroundAutoSync(
                    requireActivity(), () -> {
                        loadSubjects();
                        if (getActivity() instanceof MainActivity) {
                            ((MainActivity) getActivity()).refreshDashboard();
                        }
                    });
        }
    }

    @Override
    public void onPause() {
        if (countsCall != null) countsCall.cancel();
        com.iritech.irissample.sync.worker.SyncWorkScheduler.stopForegroundAutoSync();
        super.onPause();
    }

    private void setupFilters(Bundle state) {
        if (state != null) {
            selectedInstructorId = state.getString("subject_filter_instructor");
            selectedAssignment = Math.max(0, Math.min(2, state.getInt("subject_filter_assignment")));
            search.setText(state.getString("subject_filter_search", ""));
            quick = state.getInt("subject_filter_quick");
        }
        ArrayAdapter<CharSequence> choices = ArrayAdapter.createFromResource(requireContext(),
                R.array.subject_assignment_filters, R.layout.item_instructor_selected);
        choices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        assignmentFilter.setAdapter(choices);
        assignmentFilter.setSelection(selectedAssignment);
        assignmentFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedAssignment = position;
                filterSubjects();
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void setupActions() {
        adapter.setOnSubjectActionListener(new SubjectWithSchedulesAdapter.OnSubjectActionListener() {
            @Override public void onSubjectClick(SubjectWithSchedules subject) { showDetails(subject); }
            @Override public void onViewStudentsClick(SubjectWithSchedules subject) {
                openSubjectScreen(subject, AccessPolicy.Action.STUDENT_VIEW, StudentListActivity.class);
            }
            @Override public void onCheckinClick(SubjectWithSchedules subject) {
                if (!canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE)) {
                    AppNotice.makeText(requireContext(), R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
                    return;
                }
                if (AttendanceRoster.requireStudents(requireContext(), subject.getSubjectId()))
                    startActivity(StudentListActivity.checkinIntent(requireContext(), subject.getSubjectId()));
            }
            @Override public void onHistoryClick(SubjectWithSchedules subject) {
                openSubjectScreen(subject, AccessPolicy.Action.ATTENDANCE, AttendanceManagementActivity.class);
            }
            @Override public void onImportStudentsClick(SubjectWithSchedules subject) {
                openSubjectScreen(subject, AccessPolicy.Action.STUDENT_IMPORT, ImportCsvActivity.class);
            }
            @Override public void onMoreOptionsClick(SubjectWithSchedules subject, View anchor) {
                showSubjectMenu(subject, anchor);
            }
        });
    }

    private void loadSubjects() {
        if (!isAdded() || recycler == null) return;
        if (!hasScreenAccess()) {
            AppNotice.makeText(requireContext(), R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
            return;
        }
        allSubjects.clear();
        active = ActiveCourses.load(dbHelper);
        try (Cursor cursor = "SUPER_ADMIN".equals(currentRole)
                ? dbHelper.getAllSubjectsWithInstructor() : dbHelper.getSubjectsByInstructor(currentAdminId)) {
            if (cursor != null && cursor.moveToFirst()) {
                do {
                    int instructorNameIndex = cursor.getColumnIndex("instructor_name");
                    SubjectWithSchedules subject = new SubjectWithSchedules(
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_ID)),
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_NAME)),
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_TIME_SLOT)),
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_CREATED_BY)),
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID)),
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_STATUS)),
                            instructorNameIndex >= 0 ? cursor.getString(instructorNameIndex) : null,
                            cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_CREATED_AT)));
                    subject.setStudentCount(cursor.getInt(cursor.getColumnIndexOrThrow("student_count")));
                    subject.setInTerm(active.ids.contains(subject.getSubjectId())
                            || active.undated.containsKey(subject.getSubjectId()));
                    allSubjects.add(subject);
                } while (cursor.moveToNext());
            }
        }
        buildInstructorFilter();
        filterSubjects();
        if (countsCall != null) countsCall.cancel();
        if (screenIdentity.getBoolean("serverMode") && !allSubjects.isEmpty()) {
            refreshCounts(new SubjectRemote(requireContext(), null, AccessPolicy.Action.SUBJECT_LIST), 0);
        }
    }

    private void refreshCounts(SubjectRemote remote, int offset) {
        countsCall = remote.counts(offset, (counts, next) -> {
            if (!isResumed() || !hasScreenAccess()) return;
            for (SubjectWithSchedules subject : allSubjects) {
                Integer count = counts.get(subject.getSubjectId());
                if (count != null) subject.setStudentCount(count);
            }
            adapter.notifyDataSetChanged();
            if (next > offset) refreshCounts(remote, next);
        });
    }

    private void buildInstructorFilter() {
        instructorFilter.setOnItemSelectedListener(null);
        instructorIds.clear();
        instructorIds.add(null);
        List<String> labels = new ArrayList<>();
        labels.add(getString(R.string.subject_all_instructors));
        for (SubjectWithSchedules subject : allSubjects) {
            String id = subject.getInstructorId();
            if (subject.isAssigned() && !instructorIds.contains(id)) {
                instructorIds.add(id);
                String name = subject.getInstructorName();
                labels.add(name == null || name.trim().isEmpty() ? id : name + " (" + id + ")");
            }
        }
        int position = instructorIds.indexOf(selectedInstructorId);
        if (position < 0) {
            position = 0;
            selectedInstructorId = null;
        }
        ArrayAdapter<String> choices = new ArrayAdapter<>(requireContext(),
                R.layout.item_instructor_selected, labels);
        choices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        instructorFilter.setAdapter(choices);
        instructorFilter.setSelection(position);
        instructorFilter.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position >= 0 && position < instructorIds.size()) {
                    selectedInstructorId = instructorIds.get(position);
                    filterSubjects();
                }
            }
            @Override public void onNothingSelected(AdapterView<?> parent) { }
        });
    }

    private void filterSubjects() {
        if (search == null || adapter == null) return;
        subjects.clear();
        String query = search.getText().toString().trim();
        for (SubjectWithSchedules subject : allSubjects) {
            boolean matchesText = query.isEmpty()
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(subject.getSubjectName(), query)
                    || VietnameseStringUtils.containsIgnoreCaseAndAccents(subject.getSubjectId(), query)
                    || (subject.getInstructorName() != null
                    && VietnameseStringUtils.containsIgnoreCaseAndAccents(subject.getInstructorName(), query));
            boolean matchesInstructor = selectedInstructorId == null
                    || selectedInstructorId.equals(subject.getInstructorId());
            boolean matchesAssignment = selectedAssignment == 0
                    || (selectedAssignment == 1 && subject.isAssigned())
                    || (selectedAssignment == 2 && !subject.isAssigned());
            if (matchesText && matchesInstructor && matchesAssignment
                    && matchesQuick(subject, quick)) subjects.add(subject);
        }
        showChips();
        Collections.sort(subjects, (a, b) ->
                Boolean.compare(isNow(b), isNow(a)));
        adapter.notifyDataSetChanged();
        if (subjects.isEmpty()) {
            boolean filtered = !allSubjects.isEmpty();
            TextView title = emptyState.findViewById(R.id.tvEmptyMessage);
            TextView hint = emptyState.findViewById(R.id.tvEmptySubMessage);
            title.setText(filtered ? R.string.subject_empty_filtered : R.string.subject_empty_title);
            hint.setText(filtered ? R.string.subject_empty_filter_hint : R.string.subject_empty_add_hint);
            hint.setVisibility(filtered || AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)
                    ? View.VISIBLE : View.GONE);
        }
        emptyState.setVisibility(subjects.isEmpty() ? View.VISIBLE : View.GONE);
        recycler.setVisibility(subjects.isEmpty() ? View.GONE : View.VISIBLE);
    }

    private static boolean isToday(SubjectWithSchedules subject) {
        return subject.isInTerm() && AttendanceTimeUtils.isValidTimeSlot(subject.getTimeSlot())
                && AttendanceTimeUtils.isScheduledToday(subject.getTimeSlot());
    }

    private static boolean isNow(SubjectWithSchedules subject) {
        return subject.isInTerm() && ClassTime.isNow(subject.getTimeSlot());
    }

    private boolean matchesQuick(SubjectWithSchedules subject, int filter) {
        return filter == ALL || (filter == TODAY ? isToday(subject) : active.ids.contains(subject.getSubjectId()));
    }

    /** Mở từ thẻ "Môn đang diễn ra" ở Trang chủ: danh sách khớp đúng con số trên thẻ. */
    void showActive() {
        quick = ACTIVE;
        if (getView() != null) filterSubjects();
    }

    private void showChips() {
        String[] labels = {"Tất cả", "Đang diễn ra", "Học hôm nay"};
        for (int i = 0; i < labels.length; i++) {
            int count = 0;
            for (SubjectWithSchedules subject : allSubjects) if (matchesQuick(subject, i)) count++;
            labels[i] += " (" + count + ")";
        }
        requireView().<FilterChips>findViewById(R.id.subjectChips).show(labels, quick, index -> {
            quick = index;
            filterSubjects();
        });
        requireView().findViewById(R.id.btnSubjectFilters)
                .setSelected(selectedInstructorId != null || selectedAssignment != 0);
    }

    private boolean hasScreenAccess() {
        return screenIdentity != null
                && new ExistingStudentEnrollmentRepository(requireContext(), null, screenIdentity).sameIdentity()
                && AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_LIST, null)
                && Objects.equals(screenIdentity.getString(SubjectCsvImportViewModel.ROLE),
                dbHelper.getAdminRole(AccessPolicy.email()));
    }

    private boolean canAccessSubject(SubjectWithSchedules subject, AccessPolicy.Action action) {
        if (!hasScreenAccess() || !Objects.equals(currentEmail, AccessPolicy.email())
                || !AccessPolicy.can(dbHelper, action, subject.getSubjectId())) return false;
        try (Cursor cursor = dbHelper.getSubjectById(subject.getSubjectId())) {
            return cursor != null && cursor.moveToFirst();
        }
    }

    private void openSubjectScreen(SubjectWithSchedules subject, AccessPolicy.Action action,
            Class<? extends Activity> screen) {
        if (!canAccessSubject(subject, action)) {
            AppNotice.makeText(requireContext(), R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
            return;
        }
        startActivity(new Intent(requireContext(), screen)
                .putExtra("subject_id", subject.getSubjectId())
                .putExtra("USER_EMAIL", currentEmail));
    }

    private void showDetails(SubjectWithSchedules subject) {
        if (!canAccessSubject(subject, AccessPolicy.Action.SUBJECT_VIEW)) return;
        String details = "Mã môn học: " + subject.getSubjectId() + "\n\n"
                + "Tên môn học: " + subject.getSubjectName() + "\n\n"
                + "Khung giờ: " + (subject.getTimeSlot() == null ? "Chưa thiết lập" : subject.getTimeSlot())
                + "\n\nGiảng viên: " + (subject.getInstructorName() == null
                ? "Chưa phân công" : subject.getInstructorName());
        AlertDialog dialog = new AlertDialog.Builder(requireContext()).setTitle(subject.getSubjectName())
                .setMessage(details + "\n\nSĩ số: " + subject.getStudentCount()).setPositiveButton("Đóng", null).show();
        if (screenIdentity.getBoolean("serverMode")) {
            SubjectRemote remote = new SubjectRemote(requireContext(), subject.getSubjectId(), AccessPolicy.Action.SUBJECT_VIEW);
            okhttp3.Call call = remote.counts(0, (counts, next) -> {
                Integer count = counts.get(subject.getSubjectId());
                if (isResumed() && dialog.isShowing() && count != null && hasScreenAccess()) {
                    subject.setStudentCount(count);
                    dialog.setMessage(details + "\n\nSĩ số: " + count);
                    adapter.notifyDataSetChanged();
                }
            });
            if (call != null) dialog.setOnDismissListener(ignored -> call.cancel());
        }
    }

    private void showSubjectMenu(SubjectWithSchedules subject, View anchor) {
        if (!hasScreenAccess()) {
            AppNotice.makeText(requireContext(), R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!"SUPER_ADMIN".equals(currentRole)
                && !dbHelper.isSubjectOwnedByAdmin(subject.getSubjectId(), currentAdminId)) {
            AppNotice.makeText(requireContext(), "Bạn không có quyền chỉnh sửa môn học này", Toast.LENGTH_SHORT).show();
            return;
        }
        PopupMenu popup = new PopupMenu(requireContext(), anchor);
        popup.getMenuInflater().inflate(R.menu.menu_subject_options, popup.getMenu());
        if (canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE)) {
            popup.getMenu().findItem(R.id.action_qr_attendance).setVisible(
                    QrAttendanceActivity.available(requireContext(), subject.getSubjectId()))
                    .setEnabled(AttendanceRoster.hasStudents(requireContext(), subject.getSubjectId()));
            popup.getMenu().findItem(R.id.qr_local_hint).setVisible(
                    !new com.iritech.irissample.sync.data.AndroidSyncPrefs(requireContext()).isServerMode());
        }
        popup.getMenu().findItem(R.id.action_class_accounts).setVisible(
                canAccessSubject(subject, AccessPolicy.Action.SUBJECT_VIEW)
                        && TermApi.allowed(requireContext(), subject.getSubjectId(), true));
        MenuItem assign = popup.getMenu().findItem(R.id.action_assign_instructor);
        if (assign != null) assign.setVisible(canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE));
        popup.getMenu().findItem(R.id.action_new_term).setVisible(!DemoData.SUBJECT_ID.equals(subject.getSubjectId()));
        popup.setOnMenuItemClickListener(item -> {
            if (item.getItemId() == R.id.action_class_accounts) {
                if (canAccessSubject(subject, AccessPolicy.Action.SUBJECT_VIEW)
                        && TermApi.allowed(requireContext(), subject.getSubjectId(), true))
                    startActivity(TermApi.intent(requireContext(), subject.getSubjectId(), true));
                return true;
            }
            if (item.getItemId() == R.id.action_qr_attendance) {
                if (canAccessSubject(subject, AccessPolicy.Action.ATTENDANCE)
                        && QrAttendanceActivity.available(requireContext(), subject.getSubjectId())
                        && AttendanceRoster.requireStudents(requireContext(), subject.getSubjectId()))
                    startActivity(QrAttendanceActivity.intent(requireContext(), subject.getSubjectId()));
                return true;
            }
            if (item.getItemId() == R.id.action_new_term) {
                if (canAccessSubject(subject, AccessPolicy.Action.SUBJECT_EDIT))
                    NewTermDialog.show(requireActivity(), subject.getSubjectId(), this::loadSubjects);
                return true;
            }
            if (item.getItemId() == R.id.action_edit_subject) {
                if (canAccessSubject(subject, AccessPolicy.Action.SUBJECT_EDIT)) {
                    startActivity(new Intent(requireContext(), AddSubjectActivity.class)
                            .putExtra("USER_EMAIL", currentEmail).putExtra("MODE", "EDIT")
                            .putExtra("SUBJECT_ID", subject.getSubjectId()));
                }
                return true;
            }
            if (item.getItemId() == R.id.action_subject_semester) {
                if (canAccessSubject(subject, AccessPolicy.Action.SUBJECT_EDIT))
                    SemesterDialog.show(requireActivity(), subject.getSubjectId(), this::loadSubjects);
                return true;
            }
            if (item.getItemId() == R.id.action_delete_subject) {
                new AlertDialog.Builder(requireContext()).setTitle("Xóa môn học")
                        .setMessage("Bạn có chắc muốn xóa môn học \"" + subject.getSubjectName()
                                + "\" cùng dữ liệu ghi danh và điểm danh?")
                        .setPositiveButton("Xóa", (dialog, which) -> {
                            if (!canAccessSubject(subject, AccessPolicy.Action.SUBJECT_EDIT)) return;
                            try {
                                synchronized (DatabaseWriteLock.class) {
                                    if (!dbHelper.deleteSubject(subject.getSubjectId())) {
                                        AppNotice.makeText(requireContext(), "Không thể xóa môn học. Vui lòng thử lại.",
                                                Toast.LENGTH_SHORT).show();
                                        return;
                                    }
                                }
                                loadSubjects();
                                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(requireContext());
                                AppNotice.makeText(requireContext(), "Đã xóa môn học", Toast.LENGTH_SHORT).show();
                            } catch (RuntimeException failure) {
                                AppNotice.makeText(requireContext(), "Không thể xóa môn học. Vui lòng thử lại.",
                                        Toast.LENGTH_SHORT).show();
                            }
                        }).setNegativeButton("Hủy", null).show();
                return true;
            }
            if (item.getItemId() == R.id.action_assign_instructor) {
                if ("SUPER_ADMIN".equals(currentRole)
                        && canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) {
                    showAssignInstructorDialog(subject);
                }
                return true;
            }
            return false;
        });
        popup.show();
    }

    private void showAssignInstructorDialog(SubjectWithSchedules subject) {
        if (!canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) return;
        List<String> ids = new ArrayList<>();
        List<String> labels = new ArrayList<>();
        ids.add(null);
        labels.add("— Chưa phân công —");
        try (Cursor cursor = dbHelper.getAllInstructors()) {
            if (cursor != null && cursor.moveToFirst()) {
                do {
                    String id = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ID));
                    String name = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
                    String code = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_CODE));
                    ids.add(id);
                    labels.add(code == null || code.isEmpty() ? name : name + " (" + code + ")");
                } while (cursor.moveToNext());
            }
        }
        ArrayAdapter<String> choices = new ArrayAdapter<>(requireContext(),
                R.layout.item_instructor_selected, labels);
        choices.setDropDownViewResource(R.layout.item_instructor_dropdown);
        Spinner spinner = new Spinner(requireContext());
        FeatureUi.spinner(spinner);
        spinner.setAdapter(choices);
        int selected = ids.indexOf(subject.getInstructorId());
        spinner.setSelection(Math.max(0, selected));
        new AlertDialog.Builder(requireContext()).setTitle("Phân công giảng viên")
                .setMessage("Chọn giảng viên phụ trách môn " + subject.getSubjectName())
                .setView(spinner)
                .setPositiveButton("Lưu", (dialog, which) -> {
                    if (!canAccessSubject(subject, AccessPolicy.Action.ADMIN_MANAGE)) {
                        AppNotice.makeText(requireContext(), R.string.subject_access_changed, Toast.LENGTH_SHORT).show();
                        return;
                    }
                    boolean saved;
                    try { saved = dbHelper.assignInstructor(subject.getSubjectId(),
                            ids.get(spinner.getSelectedItemPosition())); } catch (ScheduleConflictGuard.Conflict conflict) {
                        AppNotice.makeText(requireContext(), conflict.message(requireContext()), Toast.LENGTH_LONG).show();
                        return;
                    }
                    if (!saved) {
                        AppNotice.makeText(requireContext(), "Không thể phân công giảng viên",
                                Toast.LENGTH_SHORT).show();
                        return;
                    }
                    com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(requireContext());
                    boolean serverMode = new com.iritech.irissample.sync.data.AndroidSyncPrefs(requireContext())
                            .isServerMode();
                    AppNotice.makeText(requireContext(), serverMode ? R.string.subject_assignment_queued
                            : R.string.subject_assignment_saved, Toast.LENGTH_LONG).show();
                    loadSubjects();
                }).setNegativeButton("Hủy", null).show();
    }
}
