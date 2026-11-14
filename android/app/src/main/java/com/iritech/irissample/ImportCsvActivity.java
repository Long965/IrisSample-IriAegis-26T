package com.iritech.irissample;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.net.Uri;
import android.os.Bundle;
import android.widget.Button;
import android.widget.Toast;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

public class ImportCsvActivity extends AppCompatActivity {

    private static final int REQUEST_CODE_PICK_CSV = 1;

    private String subjectId;
    private DatabaseHelper dbHelper;
    private Button btnChooseCsv;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_import_csv);

        btnChooseCsv = findViewById(R.id.btnChooseCsv);
        dbHelper = new DatabaseHelper(this);
        subjectId = getIntent().getStringExtra("subject_id");

        // ĐÃ ĐỔI: Gọi trực tiếp openFilePicker() khi click nút
        btnChooseCsv.setOnClickListener(v -> openFilePicker());
    }

    // ĐÃ SỬA: Cập nhật cấu trúc openFilePicker mới, cấu hình flag và định dạng file ưu tiên
    private void openFilePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);

        // Cho phép chọn mọi loại file
        intent.setType("*/*");

        // Ưu tiên csv
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{
                "text/csv",
                "application/csv",
                "text/comma-separated-values",
                "text/plain"
        });

        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        intent.addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);

        startActivityForResult(intent, REQUEST_CODE_PICK_CSV);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);

        if (requestCode == REQUEST_CODE_PICK_CSV && resultCode == Activity.RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                // Đảm bảo quyền đọc được duy trì khi xử lý luồng dữ liệu (Persistable URI Permission)
                try {
                    getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
                } catch (SecurityException e) {
                    e.printStackTrace();
                }
                importCsv(uri);
            }
        }
    }

    private void importCsv(Uri uri) {
        try {
            InputStream inputStream = getContentResolver().openInputStream(uri);
            if (inputStream == null) {
                Toast.makeText(this, "Không thể mở tệp nguồn.", Toast.LENGTH_SHORT).show();
                return;
            }
            BufferedReader reader = new BufferedReader(new InputStreamReader(inputStream, "UTF-8"));

            // Check for BOM and skip if present
            reader.mark(1);
            if (reader.read() != 0xFEFF) {
                reader.reset();
            }

            String line;
            int count = 0;
            int lineNumber = 0;
            SQLiteDatabase db = dbHelper.getWritableDatabase();

            // Skip the header line
            String header = reader.readLine();
            lineNumber++;
            if (header == null || !header.replace("\uFEFF", "").trim().toLowerCase(java.util.Locale.ROOT)
                    .matches("student_id,\\s*full_name,\\s*phone,\\s*email(,\\s*checkin_password)?(,\\s*photo_path)?")) {
                throw new IllegalArgumentException("File CSV phải có cột student_id,full_name,phone,email");
            }
            String[] columns = header.split(",", -1);
            boolean fifthIsPhoto = columns.length == 5 && columns[4].trim().equalsIgnoreCase("photo_path");
            java.util.Set<String> seenIds = new java.util.HashSet<>();

            while ((line = reader.readLine()) != null) {
                lineNumber++;
                line = line.trim();

                // Skip empty lines
                if (line.isEmpty()) {
                    continue;
                }

                // Split by comma, but keep empty tokens
                String[] tokens = line.split(",", -1);

                // Cần ít nhất 4 cột: student_id, full_name, phone, email để validate cơ bản
                if (tokens.length == columns.length) {
                    String studentId = tokens[0].trim();
                    String fullName = tokens[1].trim();
                    String phone = tokens.length > 2 ? tokens[2].trim() : "";
                    String email = tokens.length > 3 ? tokens[3].trim() : "";

                    // 2. THAY ĐỔI: Tách thêm trường checkinPassword và dời photoPath xuống vị trí tiếp theo
                    String checkinPassword = tokens.length > 4 && !fifthIsPhoto ? tokens[4].trim() : "";
                    String photoPath = fifthIsPhoto ? tokens[4].trim() : tokens.length > 5 ? tokens[5].trim() : "";

                    // Validate required fields
                    if (studentId.isEmpty() || fullName.isEmpty()) {
                        continue;
                    }
                    if ((!email.isEmpty() && !android.util.Patterns.EMAIL_ADDRESS.matcher(email).matches())
                            || (!phone.isEmpty() && !phone.matches("^0\\d{9}$"))
                            || !seenIds.add(studentId)) continue;
                    try (Cursor existing = db.rawQuery("SELECT 1 FROM " + DatabaseHelper.TABLE_STUDENTS
                            + " WHERE " + DatabaseHelper.COL_STUDENT_ID + " = ? LIMIT 1", new String[]{studentId})) {
                        if (existing.moveToFirst()) continue;
                    }

                    // 3 & 4. THAY ĐỔI: Sửa câu lệnh INSERT và mảng Object[] để chèn cột COL_CHECKIN_PASSWORD vào DB
                    db.execSQL("INSERT OR IGNORE INTO " + DatabaseHelper.TABLE_STUDENTS + " (" +
                                    DatabaseHelper.COL_STUDENT_ID + ", " +
                                    DatabaseHelper.COL_FULL_NAME + ", " +
                                    DatabaseHelper.COL_PHONE + ", " +
                                    DatabaseHelper.COL_EMAIL + ", " +
                                    DatabaseHelper.COL_CHECKIN_PASSWORD + ", " +
                                    DatabaseHelper.COL_PHOTO_PATH + ") VALUES (?, ?, ?, ?, ?, ?)",
                            new Object[]{
                                    studentId,
                                    fullName,
                                    phone,
                                    email,
                                    checkinPassword,
                                    photoPath.isEmpty() || photoPath.equals("NULL") ? null : photoPath
                            });

                    // Insert into TABLE_ENROLLMENTS with default values (pre-attendance state)
                    if (subjectId != null && !subjectId.isEmpty()) db.execSQL("INSERT OR IGNORE INTO " + DatabaseHelper.TABLE_ENROLLMENTS + " (" +
                                    DatabaseHelper.COL_STUDENT_ID + ", " +
                                    DatabaseHelper.COL_SUBJECT_ID + ", " +
                                    DatabaseHelper.COL_ENROLLMENT_STATUS + ") VALUES (?, ?, ?)",
                            new Object[]{studentId, subjectId, "Not Enrolled"});
                    count++;
                }
            }

            reader.close();

            if (count > 0) {
                com.iritech.irissample.sync.worker.SyncWorkScheduler.triggerSyncIfServerMode(this);
                Toast.makeText(this, "Đã thêm " + count + " sinh viên vào danh sách.", Toast.LENGTH_LONG).show();
                setResult(RESULT_OK);
                finish();
            } else {
                Toast.makeText(this, "Không có sinh viên nào được thêm. Kiểm tra lại file CSV.", Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            e.printStackTrace();
            Toast.makeText(this, "Lỗi khi import CSV: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }
}
