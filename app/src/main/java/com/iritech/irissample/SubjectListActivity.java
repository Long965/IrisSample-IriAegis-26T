package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.PopupMenu;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.iritech.irissample.adapter.SubjectWithSchedulesAdapter;
import com.iritech.irissample.model.SubjectWithSchedules;
import com.google.android.material.floatingactionbutton.FloatingActionButton;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Activity hiển thị danh sách môn học
 * - Super Admin: thấy tất cả môn, import CSV, gán giảng viên
 * - Admin: chỉ thấy môn của mình
 */
public class SubjectListActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_IMPORT_SUBJECTS_CSV = 100;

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
    private boolean isSuperAdmin;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_subject_list);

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
        isSuperAdmin = "SUPER_ADMIN".equals(currentRole);
        if (!ImportPermissions.canImportSubjects(dbHelper, currentUserEmail)) {
            Toast.makeText(this, "Bạn không có quyền quản lý môn học", Toast.LENGTH_LONG).show();
            finish();
            return;
        }

        setupRecyclerView();
        loadSubjects();
        setupSearch();

        // Nút thêm môn học
        btnAddSubject.setOnClickListener(v -> {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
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
        recyclerSubjects.setAdapter(adapter);

        // Listener cho các hành động
        adapter.setOnSubjectActionListener(new SubjectWithSchedulesAdapter.OnSubjectActionListener() {
            @Override
            public void onSubjectClick(SubjectWithSchedules subject) {
                showSubjectDetailDialog(subject);
            }

            @Override
            public void onViewStudentsClick(SubjectWithSchedules subject) {
                if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_VIEW, subject.getSubjectId())) return;
                Intent intent = new Intent(SubjectListActivity.this, StudentListActivity.class);
                intent.putExtra("subject_id", subject.getSubjectId());
                intent.putExtra("USER_EMAIL", currentUserEmail);
                startActivity(intent);
            }

            @Override
            public void onImportStudentsClick(SubjectWithSchedules subject) {
                if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.STUDENT_IMPORT, subject.getSubjectId())) return;
                Intent intent = new Intent(SubjectListActivity.this, ImportCsvActivity.class);
                intent.putExtra("subject_id", subject.getSubjectId());
                intent.putExtra("USER_EMAIL", currentUserEmail);
                startActivity(intent);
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

                allSubjectList.add(subject);
            } while (cursor.moveToNext());
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }

        // Apply search filter
        filterSubjects();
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
        String searchText = editSearchSubject.getText().toString().toLowerCase().trim();

        for (SubjectWithSchedules subject : allSubjectList) {
            boolean matchSearch = searchText.isEmpty()
                    || subject.getSubjectName().toLowerCase().contains(searchText)
                    || subject.getSubjectId().toLowerCase().contains(searchText)
                    || (subject.getInstructorName() != null && subject.getInstructorName().toLowerCase().contains(searchText));

            if (matchSearch) {
                subjectList.add(subject);
            }
        }

        adapter.notifyDataSetChanged();
        updateEmptyState();
    }

    /**
     * Hiển thị menu context (Sửa/Xóa)
     */
    private void showSubjectMenu(SubjectWithSchedules subject, View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_subject_options, popup.getMenu());

        // Ẩn/hiện menu item tùy role
        if (!isSuperAdmin) {
            // Admin chỉ sửa/xóa môn của mình
            boolean isOwned = dbHelper.isSubjectOwnedByAdmin(subject.getSubjectId(), currentAdminId);
            popup.getMenu().findItem(R.id.action_edit_subject).setVisible(isOwned);
            popup.getMenu().findItem(R.id.action_delete_subject).setVisible(isOwned);
        }

        popup.setOnMenuItemClickListener(item -> {
            int itemId = item.getItemId();

            if (itemId == R.id.action_edit_subject) {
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
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_EDIT, subject.getSubjectId())) return;
        // Kiểm tra quyền: Admin chỉ xóa được môn của mình
        if (!isSuperAdmin && !dbHelper.isSubjectOwnedByAdmin(subject.getSubjectId(), currentAdminId)) {
            Toast.makeText(this, "Bạn không có quyền xóa môn học này", Toast.LENGTH_SHORT).show();
            return;
        }

        SQLiteDatabase db = dbHelper.getWritableDatabase();
        
        boolean deleted = false;
        try {
            db.beginTransaction();
            
            // Bảng schedules đã bị xóa - bỏ qua
            
            // Xóa enrollments
            db.delete(DatabaseHelper.TABLE_ENROLLMENTS, 
                     DatabaseHelper.COL_SUBJECT_ID + " = ?", 
                     new String[]{subject.getSubjectId()});
            
            // Xóa checkin_history
            db.delete(DatabaseHelper.TABLE_CHECKIN_HISTORY, 
                     DatabaseHelper.COL_SUBJECT_ID + " = ?", 
                     new String[]{subject.getSubjectId()});
            
            // Xóa subject
            db.delete(DatabaseHelper.TABLE_SUBJECTS, 
                     DatabaseHelper.COL_SUBJECT_ID + " = ?", 
                     new String[]{subject.getSubjectId()});
            
            db.setTransactionSuccessful();
            deleted = true;
            Toast.makeText(this, "Đã xóa môn học", Toast.LENGTH_SHORT).show();
            loadSubjects(); // Reload danh sách
            
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Lỗi: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        } finally {
            db.endTransaction();
        }
        if (deleted) com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
    }

    /**
     * Mở file picker để chọn CSV import môn học
     */
    private void openSubjectCsvPicker() {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        intent.setType("text/*");
        startActivityForResult(Intent.createChooser(intent, "Chọn file CSV môn học"), REQUEST_CODE_IMPORT_SUBJECTS_CSV);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_CODE_IMPORT_SUBJECTS_CSV && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            importSubjectsFromCsv(uri);
        }
    }

    /**
     * Import môn học từ file CSV (hỗ trợ cột instructor_id và ánh xạ động theo header)
     * Header bắt buộc chứa các cột: subject_id, subject_name (thứ tự bất kỳ)
     * Cột tùy chọn: time_slot, instructor_id
     */
    private void importSubjectsFromCsv(Uri uri) {
        if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.SUBJECT_CREATE, null)) return;
        isSuperAdmin = AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null);
        currentAdminId = dbHelper.getAdminIdByEmail(AccessPolicy.email());
        if (!ImportPermissions.canImportSubjects(dbHelper, currentUserEmail)) {
            Toast.makeText(this, "Bạn không có quyền import môn học", Toast.LENGTH_LONG).show();
            return;
        }
        try (InputStream inputStream = getContentResolver().openInputStream(uri);
             BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"))) {

            // Check BOM
            reader.mark(1);
            if (reader.read() != 0xFEFF) {
                reader.reset();
            }

            String headerLine = reader.readLine();
            if (headerLine == null || headerLine.trim().isEmpty()) {
                Toast.makeText(this, "File CSV rỗng hoặc không có dữ liệu!", Toast.LENGTH_LONG).show();
                return;
            }

            // Parse header columns
            String[] headerCols = headerLine.split(",", -1);
            Map<String, Integer> headerIndexMap = new HashMap<>();
            for (int i = 0; i < headerCols.length; i++) {
                String colName = headerCols[i].trim().toLowerCase(Locale.ROOT);
                if (colName.startsWith("\"") && colName.endsWith("\"") && colName.length() >= 2) {
                    colName = colName.substring(1, colName.length() - 1).trim();
                }
                headerIndexMap.put(colName, i);
            }

            // Validate required columns: subject_id and subject_name
            if (!headerIndexMap.containsKey("subject_id") || !headerIndexMap.containsKey("subject_name")) {
                Toast.makeText(this, "File CSV không hợp lệ: Thiếu cột bắt buộc 'subject_id' hoặc 'subject_name' trong header!", Toast.LENGTH_LONG).show();
                return;
            }

            Integer valSubjId = headerIndexMap.get("subject_id");
            Integer valSubjName = headerIndexMap.get("subject_name");
            if (valSubjId == null || valSubjName == null) {
                Toast.makeText(this, "File CSV không hợp lệ: Thiếu cột bắt buộc 'subject_id' hoặc 'subject_name' trong header!", Toast.LENGTH_LONG).show();
                return;
            }

            List<String> allLines = new ArrayList<>();
            String line;
            while ((line = reader.readLine()) != null) {
                allLines.add(line);
            }
            reader.close();

            if (allLines.isEmpty()) {
                Toast.makeText(this, "File CSV không có dữ liệu dòng nào!", Toast.LENGTH_LONG).show();
                return;
            }

            // stats array: [0] = successCount, [1] = warningCount, [2] = errorCount
            int[] stats = new int[]{0, 0, 0};

            // Start processing rows interactively
            processNextCsvRow(allLines, 0, stats, new ArrayList<>(), new ArrayList<>(), headerIndexMap);

        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Lỗi khi import CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void processNextCsvRow(List<String> allLines, int index,
                                   int[] stats,
                                   List<String> errors, List<String> warnings,
                                   Map<String, Integer> headerIndexMap) {
        try {
            if (index >= allLines.size()) {
                // Done! Show report
                showImportReport(stats[0], stats[1], stats[2], warnings, errors);
                loadSubjects();
                if (stats[0] > 0) com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                return;
            }

            String line = allLines.get(index);
            int lineNumber = index + 2; // header is line 1
            line = line.trim();
            if (line.isEmpty()) {
                processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);
                return;
            }

            String[] tokens = line.split(",", -1);
            Integer valSubjId = headerIndexMap.get("subject_id");
            Integer valSubjName = headerIndexMap.get("subject_name");
            int idxSubjectId = valSubjId != null ? valSubjId : 0;
            int idxSubjectName = valSubjName != null ? valSubjName : 1;
            Integer idxTimeSlot = headerIndexMap.get("time_slot");
            Integer idxInstructorId = headerIndexMap.get("instructor_id");

            String subjectId = idxSubjectId < tokens.length ? stripQuotes(tokens[idxSubjectId].trim()) : "";
            String subjectName = idxSubjectName < tokens.length ? stripQuotes(tokens[idxSubjectName].trim()) : "";
            String timeSlot = (idxTimeSlot != null && idxTimeSlot < tokens.length) ? stripQuotes(tokens[idxTimeSlot].trim()) : "";
            String rawInstructorId = (idxInstructorId != null && idxInstructorId < tokens.length) ? stripQuotes(tokens[idxInstructorId].trim()) : "";

            if (!SubjectValidator.isValidSubjectId(subjectId)) {
                errors.add("Dòng " + lineNumber + ": Mã môn học '" + subjectId + "' không hợp lệ");
                stats[2]++;
                processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);
                return;
            }
            if (!SubjectValidator.isValidSubjectName(subjectName)) {
                errors.add("Dòng " + lineNumber + ": Tên môn học '" + subjectName + "' không hợp lệ");
                stats[2]++;
                processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);
                return;
            }
            if (!SubjectValidator.isValidTimeSlot(timeSlot)) {
                errors.add("Dòng " + lineNumber + ": Khung giờ học '" + timeSlot + "' không hợp lệ");
                stats[2]++;
                processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);
                return;
            }

            // Check instructor mismatch for non-superadmin
            if (!isSuperAdmin && !rawInstructorId.isEmpty() && !rawInstructorId.equals(currentAdminId)) {
                String resolvedRawId = dbHelper.findAdminId(rawInstructorId);
                // Prompt dialog for user choice (Assign to self vs Assign to specified vs Skip)
                new AlertDialog.Builder(this)
                    .setTitle("Xác nhận giảng viên phụ trách môn học")
                    .setMessage("Dòng " + lineNumber + ": Môn học '" + subjectId + " - " + subjectName + "' trong file CSV được chỉ định cho giảng viên khác ('" + rawInstructorId + "'). Bạn muốn gán môn học này cho ai?")
                    .setPositiveButton("Gán cho tôi (" + currentUserEmail + ")", (dialog, which) -> {
                        insertSubjectAndContinue(allLines, index, stats, errors, warnings, headerIndexMap, subjectId, subjectName, timeSlot, currentAdminId);
                    })
                    .setNeutralButton("Gán theo file CSV", (dialog, which) -> {
                        if (resolvedRawId != null) {
                            insertSubjectAndContinue(allLines, index, stats, errors, warnings, headerIndexMap, subjectId, subjectName, timeSlot, resolvedRawId);
                        } else {
                            warnings.add("Dòng " + lineNumber + ": instructor_id '" + rawInstructorId + "' không tồn tại → Gán cho bạn");
                            stats[1]++;
                            insertSubjectAndContinue(allLines, index, stats, errors, warnings, headerIndexMap, subjectId, subjectName, timeSlot, currentAdminId);
                        }
                    })
                    .setNegativeButton("Bỏ qua dòng này", (dialog, which) -> {
                        errors.add("Dòng " + lineNumber + ": Đã bỏ qua theo lựa chọn của người dùng");
                        stats[2]++;
                        processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);
                    })
                    .setCancelable(false)
                    .show();
                return;
            }

            // Normal flow (Super Admin or matching instructor)
            String instructorId = currentAdminId;
            if (!rawInstructorId.isEmpty()) {
                String foundAdminId = dbHelper.findAdminId(rawInstructorId);
                if (foundAdminId != null) {
                    instructorId = foundAdminId;
                } else {
                    warnings.add("Dòng " + lineNumber + ": instructor_id '" + rawInstructorId + "' không tồn tại → Chưa phân công");
                    stats[1]++;
                    instructorId = null;
                }
            }

            long result = dbHelper.createSubject(subjectId, subjectName,
                    timeSlot.isEmpty() ? null : timeSlot,
                    currentAdminId, instructorId);

            if (result != -1) {
                stats[0]++;
            } else {
                errors.add("Dòng " + lineNumber + ": subject_id '" + subjectId + "' đã tồn tại – bỏ qua");
                stats[2]++;
            }

            processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);

        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Lỗi khi import CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private void insertSubjectAndContinue(List<String> allLines, int index,
                                          int[] stats,
                                          List<String> errors, List<String> warnings,
                                          Map<String, Integer> headerIndexMap,
                                          String subjectId, String subjectName, String timeSlot, String instructorId) {
        long result = dbHelper.createSubject(subjectId, subjectName,
                timeSlot.isEmpty() ? null : timeSlot,
                currentAdminId, instructorId);

        if (result != -1) {
            stats[0]++;
        } else {
            int lineNumber = index + 2;
            errors.add("Dòng " + lineNumber + ": subject_id '" + subjectId + "' đã tồn tại – bỏ qua");
            stats[2]++;
        }

        processNextCsvRow(allLines, index + 1, stats, errors, warnings, headerIndexMap);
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

    private String stripQuotes(String str) {
        if (str != null && str.startsWith("\"") && str.endsWith("\"") && str.length() >= 2) {
            return str.substring(1, str.length() - 1).trim();
        }
        return str;
    }

    /**
     * Hiển thị báo cáo kết quả import CSV
     */
    private void showImportReport(int success, int warnings, int errorCount,
                                   List<String> warningList, List<String> errorList) {
        StringBuilder msg = new StringBuilder();
        msg.append("[OK] ").append(success).append(" môn đã thêm thành công\n");
        if (warnings > 0) {
            msg.append("[!] ").append(warnings).append(" môn không tìm thấy giảng viên -> Chưa phân công\n");
        }
        if (errorCount > 0) {
            msg.append("[X] ").append(errorCount).append(" dòng bị bỏ qua\n");
        }

        // Chi tiết lỗi/cảnh báo
        if (!warningList.isEmpty() || !errorList.isEmpty()) {
            msg.append("\nChi tiết:\n");
            for (String w : warningList) msg.append("  - ").append(w).append("\n");
            for (String e : errorList) msg.append("  - ").append(e).append("\n");
        }

        new AlertDialog.Builder(this)
            .setTitle("Kết quả Import CSV")
            .setMessage(msg.toString().trim())
            .setPositiveButton("Xem danh sách môn", (d, w) -> loadSubjects())
            .setNegativeButton("Đóng", null)
            .show();
    }

    /**
     * Update trạng thái empty state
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
        com.iritech.irissample.sync.worker.SyncWorkScheduler.startForegroundAutoSync(this, this::loadSubjects);
    }

    @Override
    protected void onPause() {
        super.onPause();
        com.iritech.irissample.sync.worker.SyncWorkScheduler.stopForegroundAutoSync();
    }

    /**
     * Hiển thị dialog chi tiết môn học khi click vào item
     */
    private void showSubjectDetailDialog(SubjectWithSchedules subject) {
        StringBuilder info = new StringBuilder();
        info.append("Ma mon hoc: ").append(subject.getSubjectId()).append("\n\n");
        info.append("Ten mon hoc: ").append(subject.getSubjectName()).append("\n\n");

        String timeSlot = subject.getTimeSlot();
        if (timeSlot != null && !timeSlot.isEmpty()) {
            info.append("Khung gio hoc: ").append(timeSlot).append("\n\n");
        }

        if (subject.isAssigned() && subject.getInstructorName() != null) {
            info.append("Giang vien: ").append(subject.getInstructorName()).append("\n\n");
        } else {
            info.append("Giang vien: Chua phan cong\n\n");
        }

        info.append("Trang thai: ").append(subject.isAssigned() ? "Da phan cong" : "Chua phan cong").append("\n\n");

        if (subject.getCreatedAt() != null && !subject.getCreatedAt().isEmpty()) {
            info.append("Ngay tao: ").append(subject.getCreatedAt());
        }

        AlertDialog dialog = new AlertDialog.Builder(this)
            .setTitle(subject.getSubjectName())
            .setMessage(info.toString().trim())
            .setPositiveButton("Dong", null)
            .create();
        dialog.setCanceledOnTouchOutside(true);
        dialog.show();
    }
}
