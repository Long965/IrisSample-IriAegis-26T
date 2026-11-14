package com.iritech.irissample;

import android.Manifest;
import android.content.Intent;
import android.net.Uri;
import android.app.ProgressDialog;
import android.content.DialogInterface;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.IOException;

/**
 * Activity quản lý Backup và Restore Database
 * CHỈ Super Admin mới có quyền truy cập activity này
 * 
 * Chức năng:
 * - Backup database ra file mã hóa
 * - Restore database từ file backup
 * - Xem thông tin backup
 * - Xóa backup cũ
 */
public class BackupRestoreActivity extends AppCompatActivity {
    
    private static final int REQUEST_STORAGE_PERMISSION = 200;
    private static final int REQUEST_EXPORT_BACKUP = 201;
    private static final int REQUEST_IMPORT_BACKUP = 202;
    private File pendingExport;
    
    private Button btnBackup;
    private Button btnRestore;
    private Button btnViewBackups;
    private Button btnDeleteBackups;
    private TextView textViewBackupInfo;
    private TextView textViewStatus;
    
    private BackupRestoreHelper backupHelper;
    private DatabaseHelper dbHelper;
    private String currentUserEmail;
    
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_backup_restore);
        
        // Khởi tạo helpers
        backupHelper = new BackupRestoreHelper(this);
        dbHelper = new DatabaseHelper(this);
        
        // Lấy email user hiện tại
        currentUserEmail = getIntent().getStringExtra("USER_EMAIL");
        
        // Kiểm tra quyền Super Admin
        if (!isSuperAdmin()) {
            Toast.makeText(this, "Chỉ Super Admin mới có quyền truy cập!", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        
        initializeViews();
        setupListeners();
        if (savedInstanceState != null && savedInstanceState.getString("pending_export") != null) {
            pendingExport = new File(savedInstanceState.getString("pending_export"));
        }
        checkStoragePermission();
        updateBackupInfo();
    }
    
    private void initializeViews() {
        btnBackup = findViewById(R.id.btnBackup);
        btnRestore = findViewById(R.id.btnRestore);
        btnViewBackups = findViewById(R.id.btnViewBackups);
        btnDeleteBackups = findViewById(R.id.btnDeleteBackups);
        textViewBackupInfo = findViewById(R.id.textViewBackupInfo);
        textViewStatus = findViewById(R.id.textViewStatus);
    }
    
    private void setupListeners() {
        btnBackup.setOnClickListener(v -> showBackupDialog());
        btnRestore.setOnClickListener(v -> showRestoreDialog());
        btnViewBackups.setOnClickListener(v -> showBackupsList());
        btnDeleteBackups.setOnClickListener(v -> confirmDeleteAllBackups());
    }
    
    /**
     * Kiểm tra user có phải Super Admin không
     */
    private boolean isSuperAdmin() {
        if (currentUserEmail == null) {
            return false;
        }
        try (Cursor cursor = dbHelper.getAdminByEmail(currentUserEmail)) {
            if (cursor == null || !cursor.moveToFirst()) return false;
            String role = cursor.getString(cursor.getColumnIndexOrThrow(DatabaseHelper.COL_ADMIN_ROLE));
            return "SUPER_ADMIN".equals(role);
        }
    }
    
    /**
     * Kiểm tra quyền truy cập storage
     */
    private void checkStoragePermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && Build.VERSION.SDK_INT <= 28) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    != PackageManager.PERMISSION_GRANTED) {
                ActivityCompat.requestPermissions(this,
                        new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                Manifest.permission.READ_EXTERNAL_STORAGE},
                        REQUEST_STORAGE_PERMISSION);
            }
        }
    }
    
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions,
                                          @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQUEST_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "Quyền truy cập storage đã được cấp", Toast.LENGTH_SHORT).show();
            } else {
                Toast.makeText(this, "Cần quyền truy cập storage để backup/restore",
                        Toast.LENGTH_LONG).show();
            }
        }
    }
    
    /**
     * Hiển thị dialog để backup database
     */
    private void showBackupDialog() {
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Backup Database");
        builder.setMessage("Nhập mật khẩu Super Admin để mã hóa file backup.\n\n" +
                          "LƯU Ý: Hãy nhớ mật khẩu này! Bạn sẽ cần nó để restore sau này.");
        
        // Tạo input field cho password
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Mật khẩu Super Admin");
        builder.setView(input);
        
        builder.setPositiveButton("Backup", (dialog, which) -> {
            String password = input.getText().toString().trim();
            
            if (password.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập mật khẩu", Toast.LENGTH_SHORT).show();
                return;
            }
            
            // Verify password trước khi backup
            if (!dbHelper.verifyAdminPassword(currentUserEmail, password)) {
                Toast.makeText(this, "Mật khẩu không đúng!", Toast.LENGTH_SHORT).show();
                return;
            }
            
            performBackup(password);
        });
        
        builder.setNegativeButton("Hủy", null);
        builder.show();
    }
    
    /**
     * Thực hiện backup database
     */
    private void performBackup(String password) {
        ProgressDialog progressDialog = new ProgressDialog(this);
        progressDialog.setMessage("Đang backup database...");
        progressDialog.setCancelable(false);
        progressDialog.show();
        
        // Chạy backup trong background thread
        new Thread(() -> {
            File backupFile = backupHelper.backupDatabase(password);
            
            runOnUiThread(() -> {
                progressDialog.dismiss();
                
                if (backupFile != null) {
                    BackupRestoreHelper.BackupInfo info = backupHelper.getBackupInfo(backupFile);
                    pendingExport = backupFile;
                    
                    new AlertDialog.Builder(this)
                        .setTitle("Backup thành công!")
                        .setMessage("File backup đã được lưu tại:\n\n" +
                                   info.filePath + "\n\n" +
                                   "Kích thước: " + info.getFormattedSize() + "\n" +
                                   "Thời gian: " + info.getFormattedDate() + "\n\n" +
                                   "Lưu ra thiết bị để giữ bản sao khi gỡ ứng dụng. Nhớ mật khẩu để khôi phục.")
                        .setPositiveButton("Lưu ra thiết bị", (d, w) -> exportBackup())
                        .setNegativeButton("Để sau", null)
                        .show();
                    
                    updateBackupInfo();
                } else {
                    new AlertDialog.Builder(this)
                        .setTitle("Backup thất bại")
                        .setMessage("Không thể tạo file backup. Vui lòng kiểm tra:\n" +
                                   "- Quyền truy cập storage\n" +
                                   "- Dung lượng đĩa còn trống")
                        .setPositiveButton("OK", null)
                        .show();
                }
            });
        }).start();
    }
    
    /**
     * Hiển thị dialog để restore database
     */
    private void showRestoreDialog() {
        // Tìm file backup
        File latestBackup = backupHelper.findLatestBackup();
        
        if (latestBackup == null) {
            importBackup();
            return;
        }

        showRestoreDialog(latestBackup);
    }

    private void showRestoreDialog(File latestBackup) {
        
        BackupRestoreHelper.BackupInfo info = backupHelper.getBackupInfo(latestBackup);
        
        AlertDialog.Builder builder = new AlertDialog.Builder(this);
        builder.setTitle("Restore Database");
        builder.setMessage("Tìm thấy file backup:\n\n" +
                          "Tên: " + info.fileName + "\n" +
                          "Kích thước: " + info.getFormattedSize() + "\n" +
                          "Thời gian: " + info.getFormattedDate() + "\n\n" +
                          "CẢNH BÁO: Restore sẽ XÓA TOÀN BỘ dữ liệu hiện tại!\n\n" +
                          "Nhập mật khẩu Super Admin đã dùng để mã hóa file này:");
        
        final EditText input = new EditText(this);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        input.setHint("Mật khẩu");
        builder.setView(input);
        
        builder.setPositiveButton("Restore", (dialog, which) -> {
            String password = input.getText().toString().trim();
            
            if (password.isEmpty()) {
                Toast.makeText(this, "Vui lòng nhập mật khẩu", Toast.LENGTH_SHORT).show();
                return;
            }
            
            performRestore(latestBackup, password);
        });
        
        builder.setNegativeButton("Hủy", (d, w) -> cleanupImportedBackup(latestBackup));
        builder.setOnCancelListener(d -> cleanupImportedBackup(latestBackup));
        builder.setNeutralButton("Chọn file khác", (d, w) -> {
            cleanupImportedBackup(latestBackup);
            importBackup();
        });
        builder.show();
    }
    
    /**
     * Thực hiện restore database
     */
    private void performRestore(File backupFile, String password) {
        ProgressDialog progressDialog = new ProgressDialog(this);
        progressDialog.setMessage("Đang restore database...");
        progressDialog.setCancelable(false);
        progressDialog.show();
        
        // Chạy restore trong background thread
        new Thread(() -> {
            boolean success = backupHelper.restoreDatabase(backupFile, password);
            cleanupImportedBackup(backupFile);
            
            runOnUiThread(() -> {
                progressDialog.dismiss();
                
                if (success) {
                    new AlertDialog.Builder(this)
                        .setTitle("Restore thành công!")
                        .setMessage("Database đã được khôi phục.\n\n" +
                                   "App sẽ khởi động lại để áp dụng thay đổi.")
                        .setCancelable(false)
                        .setPositiveButton("Khởi động lại", (dialog, which) -> {
                            // Restart app
                            restartApp();
                        })
                        .show();
                } else {
                    new AlertDialog.Builder(this)
                        .setTitle("Restore thất bại")
                        .setMessage("Không thể restore database.\n\n" +
                                   "Nguyên nhân có thể:\n" +
                                   "- Sai mật khẩu\n" +
                                   "- File backup bị hỏng\n" +
                                   "- File không phải do app này tạo ra")
                        .setPositiveButton("Thử lại", (dialog, which) -> showRestoreDialog())
                        .setNegativeButton("Hủy", null)
                        .show();
                }
            });
        }).start();
    }
    
    /**
     * Hiển thị danh sách các file backup
     */
    private void showBackupsList() {
        // TODO: Implement list view for all backups
        File latestBackup = backupHelper.findLatestBackup();
        
        if (latestBackup == null) {
            Toast.makeText(this, "Không có file backup nào", Toast.LENGTH_SHORT).show();
            return;
        }
        
        BackupRestoreHelper.BackupInfo info = backupHelper.getBackupInfo(latestBackup);
        
        new AlertDialog.Builder(this)
            .setTitle("File Backup gần nhất")
            .setMessage("Tên: " + info.fileName + "\n" +
                       "Đường dẫn: " + info.filePath + "\n" +
                       "Kích thước: " + info.getFormattedSize() + "\n" +
                       "Thời gian: " + info.getFormattedDate())
            .setPositiveButton("Lưu ra thiết bị", (d, w) -> {
                pendingExport = latestBackup;
                exportBackup();
            })
            .setNegativeButton("Đóng", null)
            .show();
    }
    
    /**
     * Xác nhận xóa tất cả backup
     */
    private void confirmDeleteAllBackups() {
        new AlertDialog.Builder(this)
            .setTitle("Xóa tất cả backup")
            .setMessage("Bạn có chắc muốn xóa TẤT CẢ file backup?\n\n" +
                       "Hành động này KHÔNG THỂ HOÀN TÁC!")
            .setPositiveButton("Xóa", (dialog, which) -> deleteAllBackups())
            .setNegativeButton("Hủy", null)
            .show();
    }
    
    /**
     * Xóa tất cả file backup
     */
    private void deleteAllBackups() {
        int deletedCount = backupHelper.deleteAllBackups();
        
        if (deletedCount > 0) {
            Toast.makeText(this, "Đã xóa " + deletedCount + " file backup", Toast.LENGTH_SHORT).show();
            updateBackupInfo();
        } else {
            Toast.makeText(this, "Không có file backup nào để xóa", Toast.LENGTH_SHORT).show();
        }
    }
    
    /**
     * Cập nhật thông tin backup hiện tại
     */
    private void updateBackupInfo() {
        File latestBackup = backupHelper.findLatestBackup();
        
        if (latestBackup != null) {
            BackupRestoreHelper.BackupInfo info = backupHelper.getBackupInfo(latestBackup);
            textViewBackupInfo.setText("File backup gần nhất:\n\n" +
                                      "Tên: " + info.fileName + "\n" +
                                      "Kích thước: " + info.getFormattedSize() + "\n" +
                                      "Thời gian: " + info.getFormattedDate());
            textViewBackupInfo.setVisibility(View.VISIBLE);
            
            btnRestore.setEnabled(true);
            btnDeleteBackups.setEnabled(true);
        } else {
            textViewBackupInfo.setText("Chưa có file backup nào");
            textViewBackupInfo.setVisibility(View.VISIBLE);
            
            btnRestore.setEnabled(true);
            btnDeleteBackups.setEnabled(false);
        }
    }

    private void exportBackup() {
        if (pendingExport == null || !pendingExport.isFile()) return;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("application/octet-stream");
        intent.putExtra(Intent.EXTRA_TITLE, pendingExport.getName());
        startActivityForResult(intent, REQUEST_EXPORT_BACKUP);
    }

    private void importBackup() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQUEST_IMPORT_BACKUP);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (pendingExport != null) state.putString("pending_export", pendingExport.getPath());
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        if (requestCode != REQUEST_EXPORT_BACKUP && requestCode != REQUEST_IMPORT_BACKUP) return;
        if (!isSuperAdmin()) return;
        Uri uri = data.getData();
        File source = pendingExport;
        new Thread(() -> {
            File imported = null;
            try {
                if (requestCode == REQUEST_EXPORT_BACKUP) {
                    if (source == null || !source.isFile()) throw new IOException("Không tìm thấy file backup");
                    try (InputStream in = new FileInputStream(source);
                         OutputStream out = getContentResolver().openOutputStream(uri, "wt")) {
                        copyBackup(in, out);
                    }
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) Toast.makeText(this, "Đã lưu backup ra thiết bị", Toast.LENGTH_LONG).show();
                    });
                } else {
                    imported = File.createTempFile("import_backup_", ".enc", getCacheDir());
                    try (InputStream in = getContentResolver().openInputStream(uri);
                         OutputStream out = new FileOutputStream(imported)) {
                        copyBackup(in, out);
                    }
                    File ready = imported;
                    runOnUiThread(() -> {
                        if (!isFinishing() && !isDestroyed()) showRestoreDialog(ready);
                        else ready.delete();
                    });
                }
            } catch (Exception e) {
                if (imported != null) imported.delete();
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed()) Toast.makeText(this, "Không thể đọc/ghi backup: " + e.getMessage(), Toast.LENGTH_LONG).show();
                });
            }
        }).start();
    }

    private static void copyBackup(InputStream in, OutputStream out) throws IOException {
        if (in == null || out == null) throw new IOException("Không thể mở tài liệu");
        byte[] buffer = new byte[8192];
        int count;
        while ((count = in.read(buffer)) != -1) out.write(buffer, 0, count);
    }

    private void cleanupImportedBackup(File file) {
        if (file.getName().startsWith("import_backup_") && getCacheDir().equals(file.getParentFile())) {
            file.delete();
        }
    }
    
    /**
     * Restart app
     */
    private void restartApp() {
        android.content.Intent intent = getPackageManager()
            .getLaunchIntentForPackage(getPackageName());
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP);
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
        System.exit(0);
    }
}
