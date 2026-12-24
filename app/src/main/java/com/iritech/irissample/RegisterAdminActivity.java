package com.iritech.irissample;

import androidx.appcompat.app.AppCompatActivity;

import android.app.DatePickerDialog;
import android.content.Intent;

import android.os.Bundle;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;

import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;

import java.util.Calendar;

import java.util.Locale;

public class RegisterAdminActivity extends AppCompatActivity {
    static final String IDENTITY = "registration_identity";
    private static final String BOOTSTRAP = "registration_bootstrap";

    private EditText editTextEmail;
    private EditText editTextPassword;
    private EditText editTextConfirmPassword;
    private EditText editTextFullName;
    private EditText editTextAdminCode; // Mã số giảng viên (chỉ cho Admin thường)
    private EditText editTextDob;
    private EditText editTextPhone;
    private Spinner spinnerGender;
    private EditText editTextDescription;
    private TextView textViewError;
    private Button buttonRegister;
    private Button buttonCancel;
    private TextView textViewTitle;
    private TextView textViewSubtitle;
    private com.google.android.material.textfield.TextInputLayout tilEmail;
    private com.google.android.material.textfield.TextInputLayout tilPassword;
    private com.google.android.material.textfield.TextInputLayout tilConfirmPassword;
    private com.google.android.material.textfield.TextInputLayout tilFullName;
    private Button buttonEnrollIris;
    private TextView textViewIrisStatus;

    private DatabaseHelper dbHelper;
    private Bundle screenIdentity;
    private boolean isCreatingSuperAdmin;
    private String superAdminEmail; // Email Super Admin đang đăng nhập (dùng khi tạo Admin mới)

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        dbHelper = DatabaseHelper.getInstance(this);
        isCreatingSuperAdmin = savedInstanceState == null ? !dbHelper.isSuperAdminExists()
                : savedInstanceState.getBoolean(BOOTSTRAP, false);
        superAdminEmail = getIntent().getStringExtra("SUPER_ADMIN_EMAIL");
        screenIdentity = savedInstanceState == null ? getIntent().getBundleExtra(IDENTITY)
                : savedInstanceState.getBundle(IDENTITY);
        if (screenIdentity == null && savedInstanceState == null) {
            screenIdentity = ExistingStudentEnrollmentRepository.identity(this);
        }
        if (!requireRegistrationAccess()) return;
        setContentView(R.layout.activity_register_admin);
        if (!isCreatingSuperAdmin) FeatureUi.backArrow(this);

        // Khoi tao views
        editTextEmail = findViewById(R.id.editTextEmail);
        editTextPassword = findViewById(R.id.editTextPassword);
        editTextConfirmPassword = findViewById(R.id.editTextConfirmPassword);
        editTextFullName = findViewById(R.id.editTextFullName);
        editTextAdminCode = findViewById(R.id.editTextAdminCode); // Mã số giảng viên
        editTextDob = findViewById(R.id.editTextDob);
        editTextPhone = findViewById(R.id.editTextPhone);
        spinnerGender = findViewById(R.id.spinnerGender);
        editTextDescription = findViewById(R.id.editTextDescription);
        textViewError = findViewById(R.id.textViewError);
        buttonRegister = findViewById(R.id.buttonRegister);
        buttonCancel = findViewById(R.id.buttonCancel);
        textViewTitle = findViewById(R.id.textViewTitle);
        textViewSubtitle = findViewById(R.id.textViewSubtitle);
        tilEmail = findViewById(R.id.tilEmail);
        tilPassword = findViewById(R.id.tilPassword);
        tilConfirmPassword = findViewById(R.id.tilConfirmPassword);
        tilFullName = findViewById(R.id.tilFullName);
        buttonEnrollIris = findViewById(R.id.buttonEnrollIris);
        textViewIrisStatus = findViewById(R.id.textViewIrisStatus);

        FormValidator.setupTil(tilEmail, editTextEmail);
        FormValidator.setupTil(tilPassword, editTextPassword);
        FormValidator.setupTil(tilConfirmPassword, editTextConfirmPassword);
        FormValidator.setupTil(tilFullName, editTextFullName);

        // Setup Spinner cho gioi tinh
        String[] genders = {"Nam", "Nữ", "Khác"};
        ArrayAdapter<String> genderAdapter = new ArrayAdapter<>(this,
                R.layout.item_instructor_selected, genders);
        genderAdapter.setDropDownViewResource(R.layout.item_instructor_dropdown);
        spinnerGender.setAdapter(genderAdapter);

        // QUAN TRONG: Kiem tra dang tao Super Admin hay Admin thuong
        findViewById(R.id.buttonUseServerMode).setVisibility(isCreatingSuperAdmin ? View.VISIBLE : View.GONE);
        findViewById(R.id.buttonUseServerMode).setOnClickListener(v ->
                startActivity(new Intent(this, ServerSettingsActivity.class)));
        if (!isCreatingSuperAdmin && !AccessPolicy.require(this, dbHelper,
                AccessPolicy.Action.ADMIN_MANAGE, null)) return;

        if (isCreatingSuperAdmin) {
            // Lan dau tien - tao Super Admin
            textViewTitle.setText("Đăng ký quản trị viên");
            textViewSubtitle.setText("Tạo tài khoản quản trị viên đầu tiên");
            buttonCancel.setVisibility(View.GONE); // Khong cho huy khi tao Super Admin
            editTextAdminCode.setVisibility(View.GONE); // Super Admin không cần mã số
        } else {
            // Da co Super Admin - dang tao Admin thuong
            textViewTitle.setText("Thêm giảng viên");
            textViewSubtitle.setText("Tạo tài khoản đăng nhập cho giảng viên");
            editTextAdminCode.setVisibility(View.VISIBLE); // Hiển thị field mã số

            // Lấy email Super Admin từ Intent (để xác thực khi tạo Admin mới)
            superAdminEmail = getIntent().getStringExtra("SUPER_ADMIN_EMAIL");
            if (!java.util.Objects.equals(superAdminEmail, AccessPolicy.email())) {
                AppNotice.makeText(this, "Lỗi: Không tìm thấy thông tin quản trị viên", Toast.LENGTH_SHORT).show();
                finish();
                return;
            }
        }

        // Setup DatePickerDialog cho ngày sinh
        setupDatePicker();

        buttonRegister.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Nếu đang tạo Admin thường (Super Admin tạo), yêu cầu xác thực Device Lock
                if (!isCreatingSuperAdmin) {
                    authenticateDeviceLockForCreateAdmin();
                } else {
                    // Tạo Super Admin không cần xác thực
                    attemptRegister();
                }
            }
        });

        buttonCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        buttonEnrollIris.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                enrollIrisForAdmin();
            }
        });
    }

    private boolean hasRegistrationAccess() {
        if (isFinishing() || isDestroyed() || dbHelper == null || screenIdentity == null) return false;
        if (!isCreatingSuperAdmin) {
            return java.util.Objects.equals(superAdminEmail, AccessPolicy.email())
                    && new ExistingStudentEnrollmentRepository(this, null, screenIdentity).sameIdentity()
                    && AccessPolicy.can(dbHelper, AccessPolicy.Action.ADMIN_MANAGE, null);
        }
        // An anonymous first-account form may only survive within its original local scope.
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(this);
        Bundle current = ExistingStudentEnrollmentRepository.identity(this);
        if (prefs.isServerMode() || screenIdentity.getBoolean("serverMode")
                || prefs.isAccountTransitionPending() || prefs.isScopeInvalid()
                || dbHelper.isSuperAdminExists()) return false;
        for (String key : new String[]{"email", "server", "account", "scope"}) {
            if (!java.util.Objects.equals(screenIdentity.getString(key), current.getString(key))) return false;
        }
        return true;
    }

    private boolean requireRegistrationAccess() {
        if (hasRegistrationAccess()) return true;
        for (EditText input : new EditText[]{editTextEmail, editTextPassword, editTextConfirmPassword,
                editTextFullName, editTextAdminCode, editTextDob, editTextPhone, editTextDescription}) {
            if (input != null) input.setText("");
        }
        finish();
        return false;
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putBundle(IDENTITY, screenIdentity);
        state.putBoolean(BOOTSTRAP, isCreatingSuperAdmin);
        super.onSaveInstanceState(state);
    }

    private void attemptRegister() {
        if (!requireRegistrationAccess()) return;
        // Lay du lieu tu form
        String email = editTextEmail.getText().toString().trim();
        String password = editTextPassword.getText().toString().trim();
        String confirmPassword = editTextConfirmPassword.getText().toString().trim();
        String fullName = editTextFullName.getText().toString().trim();
        String adminCode = editTextAdminCode.getText().toString().trim(); // Mã số giảng viên
        String dob = editTextDob.getText().toString().trim();
        String phone = editTextPhone.getText().toString().trim();
        String gender = spinnerGender.getSelectedItem().toString();
        String description = editTextDescription.getText().toString().trim();

        // Validate du lieu (kiem tra tat ca o cung luc)
        hideError();
        boolean vEmail = FormValidator.required(tilEmail, editTextEmail, "Vui lòng nhập email");
        boolean vPass = FormValidator.required(tilPassword, editTextPassword, "Vui lòng nhập mật khẩu");
        boolean vConfirm = FormValidator.required(tilConfirmPassword, editTextConfirmPassword, "Vui lòng xác nhận mật khẩu");
        boolean vName = FormValidator.required(tilFullName, editTextFullName, "Vui lòng nhập họ và tên");
        boolean vCode = isCreatingSuperAdmin || FormValidator.required(editTextAdminCode, "Vui lòng nhập mã số giảng viên");

        if (!vEmail || !vPass || !vConfirm || !vName || !vCode) {
            if (!vEmail) {
                editTextEmail.requestFocus();
            } else if (!vPass) {
                editTextPassword.requestFocus();
            } else if (!vConfirm) {
                editTextConfirmPassword.requestFocus();
            } else if (!vName) {
                editTextFullName.requestFocus();
            } else {
                editTextAdminCode.requestFocus();
            }
            return;
        }

        if (!isValidEmail(email)) {
            tilEmail.setError("Địa chỉ email không hợp lệ. Vui lòng kiểm tra và nhập lại.");
            editTextEmail.requestFocus();
            return;
        }

        if (password.length() < 6) {
            tilPassword.setError("Mật khẩu phải có ít nhất 6 ký tự");
            editTextPassword.requestFocus();
            return;
        }

        // Kiem tra password khop nhau
        if (!password.equals(confirmPassword)) {
            tilConfirmPassword.setError("Mật khẩu xác nhận không khớp");
            editTextConfirmPassword.requestFocus();
            return;
        }

        // Validate mã số giảng viên (chỉ khi tạo Admin thường)
        if (!isCreatingSuperAdmin && !adminCode.matches("^GV\\d{9}$")) {
            editTextAdminCode.setBackgroundResource(R.drawable.edit_text_error);
            editTextAdminCode.setError("Mã số giảng viên không đúng định dạng (VD: GV202612345)");
            editTextAdminCode.requestFocus();
            return;
        }

        // Validate số điện thoại (phải đúng 10 số)
        if (!phone.isEmpty() && !phone.matches("^0\\d{9}$")) {
            editTextPhone.setBackgroundResource(R.drawable.edit_text_error);
            editTextPhone.setError("Số điện thoại phải đúng 10 chữ số");
            editTextPhone.requestFocus();
            return;
        }

        // Kiem tra email da ton tai chua
        if (dbHelper.isEmailExists(email)) {
            tilEmail.setError("Email đã tồn tại trong hệ thống");
            editTextEmail.requestFocus();
            return;
        }
        if (!isCreatingSuperAdmin && dbHelper.isAdminCodeExists(adminCode)) {
            editTextAdminCode.setBackgroundResource(R.drawable.edit_text_error);
            editTextAdminCode.setError("Mã giảng viên đã tồn tại trong hệ thống");
            editTextAdminCode.requestFocus();
            return;
        }

        // Luu vao database
        boolean success;
        synchronized (DatabaseWriteLock.class) {
            if (!requireRegistrationAccess()) return;
            if (isCreatingSuperAdmin) {
                // Tao Super Admin
                success = dbHelper.insertSuperAdmin(email, password, fullName,
                        dob, phone, gender, null, description);
            } else {
                // Tao Admin thuong
                success = dbHelper.insertAdmin(email, password, fullName,
                        dob, phone, gender, null, description, adminCode);
            }
        }

        if (success) {
            try {
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
            } catch (RuntimeException schedulingFailure) {
                android.util.Log.w("RegisterAdmin", "Account created; sync scheduling unavailable");
            }
            String message = isCreatingSuperAdmin ?
                    "Tạo quản trị viên thành công!" :
                    "Thêm giảng viên thành công!";
            AppNotice.makeText(this, message, Toast.LENGTH_SHORT).show();

            if (isCreatingSuperAdmin) {
                // Đăng ký trước khi đăng nhập không có token để gửi email qua server.

                // Sau khi tao Super Admin -> quay ve LoginActivity
                Intent intent = new Intent(RegisterAdminActivity.this, LoginActivity.class);
                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
                startActivity(intent);
            } else {
                // Super Admin tạo Admin thường - gửi email với mã số đã nhập
                try {
                    EmailService.sendAccountNotification(this, "account_created",
                            email, fullName, "Mã giảng viên: " + adminCode);
                } catch (RuntimeException notificationFailure) {
                    android.util.Log.w("RegisterAdmin", "Account created; notification unavailable");
                }
            }
            finish();
        } else {
            showError("Lỗi khi lưu vào database");
        }
    }

    private void hideError() {
        if (textViewError != null) {
            textViewError.setText("");
            textViewError.setVisibility(View.GONE);
        }
    }

    private void showError(String message) {
        textViewError.setText(message);
        textViewError.setVisibility(View.VISIBLE);
    }

    /**
     * Setup DatePickerDialog cho trường ngày sinh
     * Giới hạn: Từ 1980 đến năm hiện tại
     * Sử dụng Spinner Mode để chọn năm nhanh hơn
     */
    private void setupDatePicker() {
        final Calendar calendar = Calendar.getInstance();
        final SimpleDateFormat dateFormat = new SimpleDateFormat("dd/MM/yyyy", Locale.getDefault());

        // Disable keyboard input, chỉ cho chọn từ DatePicker
        editTextDob.setFocusable(false);
        editTextDob.setClickable(true);

        editTextDob.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // Đặt năm mặc định là 1995 (tuổi hợp lý cho giảng viên/admin)
                // Thay vì năm hiện tại (2026) để không phải lướt ngược lại quá nhiều
                int defaultYear = 1995;
                int defaultMonth = 0; // January
                int defaultDay = 1;

                // Nếu đã có ngày được chọn trước đó, dùng ngày đó
                String currentDob = editTextDob.getText().toString();
                if (!currentDob.isEmpty()) {
                    try {
                        calendar.setTime(dateFormat.parse(currentDob));
                        defaultYear = calendar.get(Calendar.YEAR);
                        defaultMonth = calendar.get(Calendar.MONTH);
                        defaultDay = calendar.get(Calendar.DAY_OF_MONTH);
                    } catch (Exception e) {
                        // Keep default values
                    }
                }

                DatePickerDialog datePickerDialog = new DatePickerDialog(
                        RegisterAdminActivity.this,
                        android.R.style.Theme_Holo_Light_Dialog_NoActionBar, // Theme cho spinner mode
                        new DatePickerDialog.OnDateSetListener() {
                            @Override
                            public void onDateSet(android.widget.DatePicker view, int selectedYear, int selectedMonth, int selectedDay) {
                                calendar.set(selectedYear, selectedMonth, selectedDay);
                                editTextDob.setText(dateFormat.format(calendar.getTime()));
                            }
                        },
                        defaultYear, defaultMonth, defaultDay
                );

                // Chuyển sang Spinner Mode (3 cột: Ngày | Tháng | Năm) - dễ cuộn hơn
                datePickerDialog.getDatePicker().setCalendarViewShown(false);
                datePickerDialog.getDatePicker().setSpinnersShown(true);

                // Giới hạn năm: Từ 1980 đến năm hiện tại
                Calendar minDate = Calendar.getInstance();
                minDate.set(1980, 0, 1); // 01/01/1980
                datePickerDialog.getDatePicker().setMinDate(minDate.getTimeInMillis());

                Calendar maxDate = Calendar.getInstance(); // Năm hiện tại
                datePickerDialog.getDatePicker().setMaxDate(maxDate.getTimeInMillis());

                datePickerDialog.show();
            }
        });
    }

    /**
     * Lấy mã số giảng viên từ database sau khi tạo Admin
     */
    private String getAdminCodeByEmail(String email) {
        android.database.Cursor cursor = dbHelper.getAdminByEmail(email);
        String adminCode = null;

        if (cursor != null && cursor.moveToFirst()) {
            int codeIndex = cursor.getColumnIndex(DatabaseHelper.COL_ADMIN_CODE);
            if (codeIndex != -1) {
                adminCode = cursor.getString(codeIndex);
            }
            cursor.close();
        } else if (cursor != null) {
            cursor.close(); // truy vấn rỗng: vẫn phải đóng Cursor
        }

        return adminCode != null ? adminCode : "N/A";
    }

    /**
     * Xác thực Device Lock trước khi Super Admin tạo Admin mới
     */
    private void authenticateDeviceLockForCreateAdmin() {
        if (!requireRegistrationAccess()) return;
        // Debug log
        android.util.Log.d("RegisterAdmin", "authenticateDeviceLockForCreateAdmin called");

        // Sử dụng superAdminEmail (lấy từ Intent) để xác thực, KHÔNG phải editTextEmail (email admin mới)
        BiometricAuthHelper.showBiometricPrompt(
                this,
                "Xác thực để tạo giảng viên mới",
                "Sử dụng vân tay hoặc mã PIN thiết bị",
                superAdminEmail,
                dbHelper,
                new BiometricAuthHelper.AuthCallback() {
                    @Override
                    public void onAuthSuccess() {
                        attemptRegister();
                    }

                    @Override
                    public void onAuthFailed() {
                        if (!requireRegistrationAccess()) return;
                        AppNotice.makeText(RegisterAdminActivity.this,
                                "Xác thực không khớp", Toast.LENGTH_SHORT).show();
                    }

                    @Override
                    public void onAuthError(String error) {
                        if (!requireRegistrationAccess()) return;
                        AppNotice.makeText(RegisterAdminActivity.this,
                                "Xác thực thất bại: " + error, Toast.LENGTH_SHORT).show();
                    }
                }
        );
    }

    /** Email hợp lệ theo chuẩn của Android (vd: "super@." hoặc "abc@" sẽ bị từ chối). */
    private static boolean isValidEmail(String email) {
        if (email == null) return false;
        String trimmed = email.trim();
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()) {
            return false;
        }
        int atIndex = trimmed.lastIndexOf('@');
        if (atIndex == -1 || atIndex >= trimmed.length() - 1) return false;
        String domain = trimmed.substring(atIndex + 1);
        if (!domain.contains(".") || domain.startsWith(".") || domain.endsWith(".")) return false;
        return true;
    }

    private void enrollIrisForAdmin() {
        if (!requireRegistrationAccess()) return;
        new android.app.AlertDialog.Builder(this)
                .setTitle("Ghi danh mống mắt chưa khả dụng")
                .setMessage("Chưa có luồng ghi danh Iris được xác nhận trong phiên bản này. Tài khoản mới sẽ không được đánh dấu đã ghi danh mống mắt.")
                .setPositiveButton("Đóng", null)
                .show();
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isCreatingSuperAdmin
                && new com.iritech.irissample.sync.data.AndroidSyncPrefs(this).isServerMode()) {
            startActivity(new Intent(this, LoginActivity.class));
            finish();
        }
        if (!isFinishing()) requireRegistrationAccess();
    }
}
