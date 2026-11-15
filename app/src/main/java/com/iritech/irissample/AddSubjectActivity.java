package com.iritech.irissample;

import android.database.Cursor;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Activity để thêm/sửa môn học
 * - Chế độ ADD: Tạo mới môn học
 * - Chế độ EDIT: Sửa môn học hiện có
 * - Super Admin: có dropdown chọn giảng viên
 * - Admin: tự gán chính mình làm giảng viên
 */
public class AddSubjectActivity extends AppCompatActivity {

    private EditText edtSubjectId, edtSubjectName, edtTimeSlot;
    private Button btnSaveSubject;
    private LinearLayout layoutInstructorSection;
    private Spinner spinnerInstructor;
    private TextView txtInstructorHint;
    private DatabaseHelper dbHelper;
    private String currentUserEmail;
    private String currentAdminId;
    private String currentRole;
    private boolean isSuperAdmin;

    // Chế độ: "ADD" hoặc "EDIT"
    private String mode = "ADD";
    private String editSubjectId = null;

    // Danh sách admin cho dropdown
    private List<String> adminIdList = new ArrayList<>();
    private List<String> adminNameList = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_add_subject);

        // Khởi tạo views
        edtSubjectId = findViewById(R.id.edtSubjectId);
        edtSubjectName = findViewById(R.id.edtSubjectName);
        edtTimeSlot = findViewById(R.id.edtTimeSlot);
        btnSaveSubject = findViewById(R.id.btnSaveSubject);
        layoutInstructorSection = findViewById(R.id.layoutInstructorSection);
        spinnerInstructor = findViewById(R.id.spinnerInstructor);
        txtInstructorHint = findViewById(R.id.txtInstructorHint);

        dbHelper = DatabaseHelper.getInstance(this);
        currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        mode = getIntent().getStringExtra("MODE") != null ? getIntent().getStringExtra("MODE") : "ADD";
        editSubjectId = getIntent().getStringExtra("SUBJECT_ID");
        AccessPolicy.Action action = "EDIT".equals(mode)
                ? AccessPolicy.Action.SUBJECT_EDIT : AccessPolicy.Action.SUBJECT_CREATE;
        if (!AccessPolicy.matchesIntentEmail(getIntent())
                || !AccessPolicy.require(this, dbHelper, action, editSubjectId)) {
            finish();
            return;
        }
        currentUserEmail = AccessPolicy.email();

        // Lấy admin_id và role từ email
        currentAdminId = dbHelper.getAdminIdByEmail(currentUserEmail);
        currentRole = dbHelper.getAdminRole(currentUserEmail);
        isSuperAdmin = "SUPER_ADMIN".equals(currentRole);

        setupInstructorDropdown();
        setupEditMode();

        // Listener cho nút lưu
        btnSaveSubject.setOnClickListener(v -> saveSubject());
    }

    /**
     * Setup dropdown chọn giảng viên (chỉ cho Super Admin)
     */
    private void setupInstructorDropdown() {
        if (!isSuperAdmin) {
            layoutInstructorSection.setVisibility(View.GONE);
            return;
        }

        layoutInstructorSection.setVisibility(View.VISIBLE);

        // Lấy danh sách Admin (giảng viên)
        adminIdList.clear();
        adminNameList.clear();

        // Option đầu tiên: "Phân công sau"
        adminIdList.add(null);
        adminNameList.add("— Phân công sau —");

        Cursor cursor = dbHelper.getAllAdmins();
        if (cursor != null && cursor.moveToFirst()) {
            do {
                String id = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ID));
                String name = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_FULL_NAME));
                String code = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_CODE));
                adminIdList.add(id);
                adminNameList.add(name + (code != null ? " (" + code + ")" : ""));
            } while (cursor.moveToNext());
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }

        if (adminIdList.size() <= 1) {
            // Không có Admin nào → hiện thông báo
            txtInstructorHint.setText("Chưa có giảng viên nào trong hệ thống. Môn sẽ được lưu ở trạng thái Chưa phân công.");
            txtInstructorHint.setVisibility(View.VISIBLE);
            spinnerInstructor.setEnabled(false);
        } else {
            txtInstructorHint.setText("Bạn có thể gán giảng viên sau trong phần Sửa môn.");
            txtInstructorHint.setVisibility(View.VISIBLE);
        }

        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, adminNameList);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        spinnerInstructor.setAdapter(adapter);
    }

    /**
     * Setup chế độ sửa (pre-fill dữ liệu)
     */
    private void setupEditMode() {
        if (!"EDIT".equals(mode) || editSubjectId == null) return;

        edtSubjectId.setText(editSubjectId);
        edtSubjectId.setEnabled(false); // Không cho sửa mã môn
        btnSaveSubject.setText("Cập nhật môn học");

        Cursor cursor = dbHelper.getSubjectById(editSubjectId);
        if (cursor != null && cursor.moveToFirst()) {
            String name = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_NAME));
            String timeSlot = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_TIME_SLOT));
            String instructorId = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID));

            edtSubjectName.setText(name);
            edtTimeSlot.setText(timeSlot != null ? timeSlot : "");

            // Chọn đúng giảng viên trong spinner (cho Super Admin)
            if (isSuperAdmin && instructorId != null) {
                for (int i = 0; i < adminIdList.size(); i++) {
                    if (instructorId.equals(adminIdList.get(i))) {
                        spinnerInstructor.setSelection(i);
                        break;
                    }
                }
            }
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }
    }

    /**
     * Lưu hoặc cập nhật môn học vào database
     */
    private void saveSubject() {
        isSuperAdmin = AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null);
        currentAdminId = dbHelper.getAdminIdByEmail(AccessPolicy.email());
        if (!AccessPolicy.can(dbHelper, "EDIT".equals(mode)
                ? AccessPolicy.Action.SUBJECT_EDIT : AccessPolicy.Action.SUBJECT_CREATE, editSubjectId)) return;
        String id = edtSubjectId.getText().toString().trim();
        String name = edtSubjectName.getText().toString().trim();
        String timeSlot = edtTimeSlot.getText().toString().trim();

        // 1. Validation mã môn học (subject_id)
        if (TextUtils.isEmpty(id)) {
            edtSubjectId.setError("Vui lòng nhập mã môn học");
            Toast.makeText(this, "Vui lòng nhập mã môn học", Toast.LENGTH_SHORT).show();
            edtSubjectId.requestFocus();
            return;
        }

        if (!SubjectValidator.isValidSubjectId(id)) {
            edtSubjectId.setError("Mã môn học không hợp lệ (chỉ gồm 2-20 ký tự chữ cái không dấu, chữ số, '-' hoặc '_')");
            Toast.makeText(this, "Mã môn học không hợp lệ (chỉ gồm 2-20 ký tự chữ cái không dấu, chữ số, '-' hoặc '_')", Toast.LENGTH_LONG).show();
            edtSubjectId.requestFocus();
            return;
        }

        // 2. Validation tên môn học (subject_name)
        if (TextUtils.isEmpty(name)) {
            edtSubjectName.setError("Vui lòng nhập tên môn học");
            Toast.makeText(this, "Vui lòng nhập tên môn học", Toast.LENGTH_SHORT).show();
            edtSubjectName.requestFocus();
            return;
        }

        if (!SubjectValidator.isValidSubjectName(name)) {
            edtSubjectName.setError("Tên môn học phải chứa ít nhất một ký tự chữ cái hoặc chữ số hợp lệ");
            Toast.makeText(this, "Tên môn học phải chứa ít nhất một ký tự chữ cái hoặc chữ số hợp lệ", Toast.LENGTH_LONG).show();
            edtSubjectName.requestFocus();
            return;
        }

        // 3. Validation khung giờ học (time_slot)
        if (!SubjectValidator.isValidTimeSlot(timeSlot)) {
            String errorMsg = "Định dạng ca học không hợp lệ. Ví dụ: Thứ 2 - 7:00 đến 9:00 hoặc Chủ nhật - 18:00 đến 20:00";
            edtTimeSlot.setError(errorMsg);
            Toast.makeText(this, errorMsg, Toast.LENGTH_LONG).show();
            edtTimeSlot.requestFocus();
            return;
        }

        // Xác định instructor_id
        String instructorId;
        if (isSuperAdmin) {
            int selectedPos = spinnerInstructor.getSelectedItemPosition();
            instructorId = (selectedPos > 0) ? adminIdList.get(selectedPos) : null;
        } else {
            // Admin tự gán chính mình
            instructorId = currentAdminId;
        }

        if ("EDIT".equals(mode)) {
            // Chế độ sửa
            boolean success;
            if (isSuperAdmin) {
                success = dbHelper.updateSubjectBySuperAdmin(id, name, timeSlot, instructorId);
            } else {
                success = dbHelper.updateSubjectByAdmin(id, currentAdminId, name, timeSlot);
            }
            if (success) {
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                Toast.makeText(this, "Cập nhật môn học thành công!", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                Toast.makeText(this, "Lỗi khi cập nhật môn học", Toast.LENGTH_SHORT).show();
            }
        } else {
            // Chế độ thêm mới
            long result = dbHelper.createSubject(id, name, timeSlot, currentAdminId, instructorId);
            if (result != -1) {
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                Toast.makeText(this, "Thêm môn học thành công!", Toast.LENGTH_SHORT).show();
                finish();
            } else {
                Toast.makeText(this, "Lỗi: Mã môn học đã tồn tại", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
