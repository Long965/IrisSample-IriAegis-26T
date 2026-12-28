package com.iritech.irissample;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.os.Environment;
import android.os.Build;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.data.SQLiteSyncRepository;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import android.util.Log;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Helper class quản lý Backup và Restore database
 * Tích hợp với EncryptionHelper để mã hóa/giải mã an toàn
 * 
 * Flow Backup:
 * 1. Super Admin bấm "Backup Database"
 * 2. Nhập password để mã hóa
 * 3. File database được mã hóa và lưu ra bộ nhớ ngoài
 * 4. File backup: /Documents/IrisSample/backup_YYYYMMDD_HHMMSS.enc
 * 
 * Flow Restore:
 * 1. App khởi động → Quét thư mục backup
 * 2. Nếu tìm thấy file backup → Hiện dialog "Phát hiện backup cũ"
 * 3. Nhập password Super Admin để giải mã
 * 4. Nếu đúng password → Restore database → Restart app
 * 5. Nếu sai password → Báo lỗi, cho phép thử lại hoặc bỏ qua
 */
public class BackupRestoreHelper {
    
    private static final String TAG = "BackupRestoreHelper";
    
    // Tên thư mục lưu backup trong bộ nhớ ngoài
    private static final String BACKUP_FOLDER_NAME = "IrisSample";
    private static final String BACKUP_FILE_PREFIX = "backup_";
    private static final String BACKUP_FILE_EXTENSION = ".enc";
    
    // Tên database file (phải khớp với DatabaseHelper)
    private static final String DATABASE_NAME = "attendance.db";
    
    // Tên thư mục avatar trong file ZIP backup
    private static final String ZIP_AVATAR_FOLDER = "avatars";
    
    private Context context;
    private DatabaseHelper dbHelper;
    private final ExistingStudentEnrollmentRepository deletionIdentity;
    
    public BackupRestoreHelper(Context context) {
        this.context = context.getApplicationContext();
        this.dbHelper = DatabaseHelper.getInstance(context);
        this.deletionIdentity = new ExistingStudentEnrollmentRepository(this.context, null,
                ExistingStudentEnrollmentRepository.identity(this.context));
    }
    
    /**
     * Backup database + avatar images ra file được mã hóa
     * Format mới: ZIP(DB + avatars) → Encrypt → .enc
     * Tương thích ngược: restore vẫn hỗ trợ format cũ (raw DB)
     * 
     * @param password Mật khẩu Super Admin để mã hóa
     * @return File backup đã tạo, hoặc null nếu thất bại
     */
    public File backupDatabase(String password) {
        synchronized (SyncWorkScheduler.class) {
            synchronized (DatabaseWriteLock.class) {
                try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
                    LocalOperationAudit.Operation operation = audit.begin(LocalOperationAudit.Action.DATABASE_BACKUP);
                    File result = null;
                    try { result = backupDatabaseLocked(password); return result; }
                    finally { audit.finish(operation, result != null); }
                } catch (RuntimeException deniedOrUnavailable) {
                    Log.w(TAG, "Backup denied or local audit unavailable");
                    return null;
                }
            }
        }
    }

    private File backupDatabaseLocked(String password) {
        File tempZip = null;
        try {
            if (!AccessPolicy.can(dbHelper, AccessPolicy.Action.BACKUP, null)) {
                Log.w(TAG, "Backup denied: no active Super Admin session");
                return null;
            }
            JsonObject identity = backupIdentity();
            // 1. Lấy danh sách avatar files TRƯỚC KHI đóng DB
            Map<String, File> avatarFiles = getAvatarFiles();
            
            // 2. Đóng database trước khi backup (để tránh file bị lock)
            FaceDatabase.closeInstance();
            DatabaseHelper.resetInstance();
            this.dbHelper = DatabaseHelper.getInstance(context);
            
            // 3. Lấy đường dẫn file database hiện tại
            File dbFile = context.getDatabasePath(DATABASE_NAME);
            
            if (!dbFile.exists()) {
                Log.e(TAG, "Database file not found: " + dbFile.getAbsolutePath());
                return null;
            }
            
            // 4. Tạo thư mục backup nếu chưa có
            File backupFolder = getBackupFolder();
            if (!backupFolder.exists()) {
                if (!backupFolder.mkdirs()) {
                    Log.e(TAG, "Failed to create backup folder");
                    return null;
                }
            }
            
            // 5. Tạo tên file backup với timestamp
            String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(new Date());
            String backupFileName = BACKUP_FILE_PREFIX + timestamp + BACKUP_FILE_EXTENSION;
            File backupFile = new File(backupFolder, backupFileName);
            
            // 6. Tạo temp ZIP chứa DB + avatar images
            tempZip = new File(context.getCacheDir(), "temp_backup.zip");
            try (SQLiteDatabase snapshot = SQLiteDatabase.openDatabase(dbFile.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
                snapshot.beginTransaction();
                try {
                    if (AttendanceArchive.exists(snapshot) && android.database.DatabaseUtils.longForQuery(
                            snapshot, "SELECT COUNT(*) FROM " + AttendanceArchive.TABLE, null) > 0) {
                        File clean = File.createTempFile("attendance_export_", ".db", context.getCacheDir());
                        try {
                            copyFile(dbFile, clean);
                            try (SQLiteDatabase copy = SQLiteDatabase.openDatabase(clean.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
                                copy.delete(AttendanceArchive.TABLE, null, null);
                                copy.execSQL("VACUUM");
                            }
                            createBackupZip(clean, avatarFiles, tempZip, identity);
                        } finally { SQLiteDatabase.deleteDatabase(clean); }
                    } else createBackupZip(dbFile, avatarFiles, tempZip, identity);
                }
                finally { snapshot.endTransaction(); }
            }
            
            // 7. Mã hóa ZIP file
            Log.d(TAG, "Starting backup encryption...");
            Log.d(TAG, "Source ZIP: " + tempZip.getAbsolutePath() + " (" + tempZip.length() + " bytes)");
            Log.d(TAG, "Destination: " + backupFile.getAbsolutePath());
            Log.d(TAG, "Avatar files included: " + avatarFiles.size());
            
            boolean success = EncryptionHelper.encryptFile(tempZip, backupFile, password);
            
            // 8. Xóa temp ZIP
            tempZip.delete();
            
            if (success) {
                Log.d(TAG, "Backup completed successfully");
                Log.d(TAG, "Backup file size: " + backupFile.length() + " bytes");
                return backupFile;
            } else {
                Log.e(TAG, "Backup encryption failed");
                return null;
            }
            
        } catch (Exception e) {
            Log.e(TAG, "Backup failed", e);
            return null;
        } finally {
            new File(context.getCacheDir(), "temp_backup.zip").delete();
            if (tempZip != null && tempZip.exists()) {
                tempZip.delete();
            }
        }
    }
    
    /**
     * Restore database + avatar images từ file backup được mã hóa
     * Hỗ trợ cả format mới (ZIP chứa DB + avatars) và format cũ (raw DB)
     * 
     * @param backupFile File backup cần restore
     * @param password Mật khẩu Super Admin để giải mã
     * @return true nếu restore thành công, false nếu thất bại (sai password)
     */
    public boolean restoreDatabase(File backupFile, String password) {
        synchronized (SyncWorkScheduler.class) {
            synchronized (DatabaseWriteLock.class) {
                try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
                    LocalOperationAudit.Operation operation = audit.begin(LocalOperationAudit.Action.DATABASE_RESTORE);
                    boolean result = false;
                    try { result = restoreDatabaseLocked(backupFile, password); return result; }
                    finally { audit.finish(operation, result); }
                } catch (RuntimeException deniedOrUnavailable) {
                    Log.w(TAG, "Restore denied or local audit unavailable");
                    return false;
                }
            }
        }
    }

    private boolean restoreDatabaseLocked(File backupFile, String password) {
        Map<File, File> stagedAvatars = new LinkedHashMap<>();
        try {
            dbHelper = DatabaseHelper.getInstance(context);
            if (dbHelper.isSuperAdminExists() && !AccessPolicy.can(dbHelper, AccessPolicy.Action.BACKUP, null)) return false;
            AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
            if (prefs.isServerMode()) {
                SQLiteSyncRepository repo = new SQLiteSyncRepository(context);
                if (repo.getPendingCount() > 0 || repo.getFailedCount() > 0)
                    throw new IOException("Hãy đồng bộ hết thay đổi trước khi khôi phục.");
            }
            File oldStaging = new File(context.getCacheDir(), "restore_attendance.db");
            if (oldStaging.exists() && !oldStaging.delete()) throw new IOException("Cannot reset restore staging");
            // 1. Kiểm tra file backup có tồn tại không
            if (!backupFile.exists()) {
                Log.e(TAG, "Backup file not found: " + backupFile.getAbsolutePath());
                return false;
            }
            
            // 2. Đóng database hiện tại
            DatabaseHelper.resetInstance();
            
            // 3. Lấy đường dẫn file database
            File dbFile = context.getDatabasePath(DATABASE_NAME);
            
            // 4. Tạo file tạm để giải mã trước
            File tempFile = new File(context.getCacheDir(), "temp_restore.dat");
            
            // 5. Giải mã file backup
            Log.d(TAG, "Starting restore decryption...");
            Log.d(TAG, "Source: " + backupFile.getAbsolutePath());
            Log.d(TAG, "Temp destination: " + tempFile.getAbsolutePath());
            
            boolean success = EncryptionHelper.decryptFile(backupFile, tempFile, password);
            
            if (!success) {
                Log.e(TAG, "Restore decryption failed - Wrong password or corrupted file");
                tempFile.delete();
                return false;
            }
            
            // 6. Kiểm tra format: ZIP (DB + avatars) hay raw DB (backup cũ)
            if (isZipFile(tempFile)) {
                Log.d(TAG, "Detected ZIP format backup (DB + avatars)");
                restoreFromZip(tempFile, new File(context.getCacheDir(), "restore_attendance.db"), stagedAvatars);
            } else {
                if (prefs.isServerMode()) throw new IOException("Bản sao lưu cũ không có thông tin máy chủ và tài khoản.");
                Log.d(TAG, "Detected legacy format backup (DB only)");
                copyFile(tempFile, new File(context.getCacheDir(), "restore_attendance.db"));
            }
            
            File stagedDb = new File(context.getCacheDir(), "restore_attendance.db");
            try (SQLiteDatabase restored = SQLiteDatabase.openDatabase(stagedDb.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
                try (Cursor check = restored.rawQuery("PRAGMA integrity_check", null)) {
                    if (!check.moveToFirst() || !"ok".equals(check.getString(0))) throw new IOException("Invalid backup database");
                }
                if (restored.getVersion() < 20 || restored.getVersion() > com.iritech.irissample.database.StudentSchema.VERSION)
                    throw new IOException("Unsupported backup schema");
                if (prefs.isServerMode()) {
                    try (Cursor pending = restored.rawQuery("SELECT COUNT(*) FROM sync_outbox", null)) {
                        if (!pending.moveToFirst() || pending.getInt(0) != 0)
                            throw new IOException("Bản sao lưu còn thay đổi chưa đồng bộ. Không thể phát lại an toàn.");
                    }
                }
                // Do not import a different device's stale first-CV1 side database after restore.
                restored.execSQL("CREATE TABLE IF NOT EXISTS cv1_import_state(id INTEGER NOT NULL PRIMARY KEY)");
                restored.execSQL("INSERT OR IGNORE INTO cv1_import_state(id) VALUES(1)");
            }
            File replacement = new File(dbFile.getParentFile(), "attendance.db.restoring");
            copyFile(stagedDb, replacement);
            File previous = new File(dbFile.getParentFile(), "attendance.db.before_restore");
            FaceDatabase.closeInstance();
            DatabaseHelper.resetInstance();
            if (previous.exists() && !previous.delete()) throw new IOException("Cannot prepare restore rollback");
            ImageCache.clear();
            if (dbFile.exists() && !dbFile.renameTo(previous)) throw new IOException("Cannot release original database");
            if (!replacement.renameTo(dbFile)) {
                previous.renameTo(dbFile);
                throw new IOException("Cannot commit restored database");
            }
            Map<File, File> avatarOriginals = new LinkedHashMap<>();
            try {
                FaceDatabase verified = FaceDatabase.getInstance(context);
                verified.studentDao().getAll();
                verified.faceEmbeddingDao().getCount();
                FaceDatabase.closeInstance();
                for (Map.Entry<File, File> avatar : stagedAvatars.entrySet()) {
                    File target = avatar.getValue();
                    File parent = target.getParentFile();
                    if (parent != null && !parent.exists() && !parent.mkdirs())
                        throw new IOException("Cannot prepare avatar directory");
                    File original = null;
                    if (target.exists()) {
                        original = File.createTempFile("old_avatar_", ".tmp", context.getCacheDir());
                        copyFile(target, original);
                    }
                    avatarOriginals.put(target, original);
                    copyFile(avatar.getKey(), target);
                }
                File avatarDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
                if (avatarDir != null) updatePhotoPathsAfterRestore(dbFile, avatarDir);
                try (DatabaseHelper restoredHelper = new DatabaseHelper(context)) {
                    try (SQLiteDatabase old = previous.isFile()
                            ? SQLiteDatabase.openDatabase(previous.getPath(), null, SQLiteDatabase.OPEN_READONLY) : null) {
                        AttendanceArchive.retainOnRestore(old, restoredHelper.getWritableDatabase());
                    }
                    if (prefs.isServerMode()) {
                        // A server snapshot is a cache. Never replay old rows over server tombstones.
                        restoredHelper.setLastSeq(0);
                        restoredHelper.getWritableDatabase().delete("sync_deferred", null, null);
                        prefs.setLastSeq(0); prefs.setLastSyncTime(0);
                    } else restoredHelper.resetSyncAfterRestore();
                }
            } catch (Exception invalid) {
                FaceDatabase.closeInstance();
                for (Map.Entry<File, File> avatar : avatarOriginals.entrySet()) {
                    if (avatar.getValue() == null) avatar.getKey().delete();
                    else {
                        try { copyFile(avatar.getValue(), avatar.getKey()); }
                        catch (IOException rollbackError) { Log.e(TAG, "Avatar rollback failed", rollbackError); }
                    }
                }
                dbFile.delete();
                previous.renameTo(dbFile);
                throw invalid;
            } finally {
                for (File original : avatarOriginals.values())
                    if (original != null) original.delete();
            }
            stagedDb.delete();
            previous.delete();

            // 7. Xóa file tạm
            tempFile.delete();
            this.dbHelper = DatabaseHelper.getInstance(context);
            
            Log.d(TAG, "Restore completed successfully");
            return true;
            
        } catch (Exception e) {
            Log.e(TAG, "Restore failed", e);
            return false;
        } finally {
            new File(context.getCacheDir(), "temp_restore.dat").delete();
            new File(context.getCacheDir(), "restore_attendance.db").delete();
            for (File staged : stagedAvatars.keySet()) staged.delete();
            ImageCache.clear();
            File tempFile = new File(context.getCacheDir(), "temp_restore.dat");
            if (tempFile.exists()) tempFile.delete();
            File stagedDb = new File(context.getCacheDir(), "restore_attendance.db");
            if (stagedDb.exists()) stagedDb.delete();
        }
    }
    
    /**
     * Quét và tìm file backup mới nhất trong thư mục
     * 
     * @return File backup mới nhất, hoặc null nếu không tìm thấy
     */
    public File findLatestBackup() {
        File backupFolder = getBackupFolder();
        
        Log.d(TAG, "findLatestBackup() - Scanning folder: " + backupFolder.getAbsolutePath());
        
        if (!backupFolder.exists() || !backupFolder.isDirectory()) {
            Log.w(TAG, "Backup folder does not exist or is not a directory");
            return null;
        }
        
        File[] backupFiles = backupFolder.listFiles((dir, name) ->
            name.startsWith(BACKUP_FILE_PREFIX) && name.endsWith(BACKUP_FILE_EXTENSION)
        );
        
        if (backupFiles == null || backupFiles.length == 0) {
            Log.w(TAG, "No backup files found in folder");
            // List tất cả files trong thư mục để debug
            File[] allFiles = backupFolder.listFiles();
            if (allFiles != null && allFiles.length > 0) {
                Log.d(TAG, "Found " + allFiles.length + " files in folder:");
                for (File file : allFiles) {
                    Log.d(TAG, "  - " + file.getName());
                }
            } else {
                Log.d(TAG, "Folder is empty or cannot list files");
            }
            return null;
        }
        
        Log.d(TAG, "Found " + backupFiles.length + " backup file(s)");
        
        // Tìm file mới nhất (theo thời gian sửa đổi)
        File latestBackup = backupFiles[0];
        for (File file : backupFiles) {
            Log.d(TAG, "  - " + file.getName() + " (" + file.lastModified() + ")");
            if (file.lastModified() > latestBackup.lastModified()) {
                latestBackup = file;
            }
        }
        
        Log.d(TAG, "Latest backup: " + latestBackup.getName());
        return latestBackup;
    }

    /**
     * Lấy toàn bộ danh sách file backup (sắp xếp mới nhất lên đầu)
     */
    public List<File> getAllBackups() {
        File backupFolder = getBackupFolder();
        if (!backupFolder.exists() || !backupFolder.isDirectory()) {
            return new ArrayList<>();
        }
        File[] backupFiles = backupFolder.listFiles((dir, name) ->
            name.startsWith(BACKUP_FILE_PREFIX) && name.endsWith(BACKUP_FILE_EXTENSION)
        );
        if (backupFiles == null || backupFiles.length == 0) {
            return new ArrayList<>();
        }
        List<File> list = new ArrayList<>(Arrays.asList(backupFiles));
        Collections.sort(list, (f1, f2) -> Long.compare(f2.lastModified(), f1.lastModified()));
        return list;
    }

    /**
     * Xóa tất cả file backup cũ
     * Dùng sau khi restore thành công hoặc khi user muốn xóa backup
     * 
     * @return Số file đã xóa
     */
    public int deleteAllBackups() {
        synchronized (DatabaseWriteLock.class) {
            int deletedCount = 0;
            try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
                requireDeletionAccess();
                LocalOperationAudit.Operation operation = audit.begin(LocalOperationAudit.Action.DATABASE_BACKUP_DELETE_ALL);
                boolean success = false;
                try {
                    File folder = getBackupFolder();
                    File[] files = folder.listFiles((dir, name) ->
                            name.startsWith(BACKUP_FILE_PREFIX) && name.endsWith(BACKUP_FILE_EXTENSION));
                    if (files == null) {
                        success = !folder.exists();
                        return 0;
                    }
                    boolean allDeleted = true;
                    for (File file : files) {
                        requireDeletionAccess();
                        if (isOwnedBackup(file) && file.delete()) deletedCount++;
                        else allDeleted = false;
                    }
                    success = allDeleted;
                    return deletedCount;
                } finally { audit.finish(operation, success); }
            } catch (RuntimeException deniedOrUnavailable) {
                Log.w(TAG, "Backup deletion denied or unavailable");
                return deletedCount;
            }
        }
    }
    
    /**
     * Xóa một file backup cụ thể
     */
    public boolean deleteBackup(File backupFile) {
        synchronized (DatabaseWriteLock.class) {
            try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
                requireDeletionAccess();
                if (!isOwnedBackup(backupFile)) return false;
                LocalOperationAudit.Operation operation = audit.begin(LocalOperationAudit.Action.DATABASE_BACKUP_DELETE);
                boolean success = false;
                try {
                    success = backupFile.delete();
                    return success;
                } finally { audit.finish(operation, success); }
            } catch (RuntimeException deniedOrUnavailable) {
                Log.w(TAG, "Backup deletion denied or unavailable");
                return false;
            }
        }
    }

    private void requireDeletionAccess() {
        if (!deletionIdentity.sameIdentity()
                || !AccessPolicy.can(DatabaseHelper.getInstance(context), AccessPolicy.Action.BACKUP, null))
            throw new SecurityException("Backup deletion requires the original Super Admin session");
    }

    /** Restrict deletion/export to regular backup files directly owned by the backup directory. */
    boolean isOwnedBackup(File file) {
        if (file == null || !file.isFile() || !file.getName().startsWith(BACKUP_FILE_PREFIX)
                || !file.getName().endsWith(BACKUP_FILE_EXTENSION)) return false;
        try {
            File canonical = file.getCanonicalFile();
            return canonical.equals(file.getAbsoluteFile())
                    && getBackupFolder().getCanonicalFile().equals(canonical.getParentFile());
        } catch (IOException unavailable) { return false; }
    }
    
    /**
     * Lấy thông tin về file backup
     */
    public BackupInfo getBackupInfo(File backupFile) {
        if (backupFile == null || !backupFile.exists()) {
            return null;
        }
        
        BackupInfo info = new BackupInfo();
        info.fileName = backupFile.getName();
        info.filePath = backupFile.getAbsolutePath();
        info.fileSize = backupFile.length();
        info.lastModified = backupFile.lastModified();
        
        // Parse timestamp từ tên file
        // Format: backup_YYYYMMDD_HHMMSS.enc
        String fileName = backupFile.getName();
        if (fileName.startsWith(BACKUP_FILE_PREFIX)) {
            String timestamp = fileName.substring(BACKUP_FILE_PREFIX.length(), fileName.length() - BACKUP_FILE_EXTENSION.length());
            info.timestamp = timestamp;
        }
        
        return info;
    }
    
    /**
     * Lấy thư mục backup (Documents/IrisSample)
     * Thư mục này không bị xóa khi uninstall app
     */
    private File getBackupFolder() {
        File documents = Build.VERSION.SDK_INT >= 29
                ? context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
                : Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS);
        if (documents == null) documents = context.getFilesDir();
        return new File(documents, BACKUP_FOLDER_NAME);
    }
    
    // ============ AVATAR BACKUP HELPER METHODS ============
    
    /**
     * Lấy danh sách file avatar từ DB (phải gọi TRƯỚC KHI đóng DB)
     */
    private Map<String, File> getAvatarFiles() {
        Map<String, File> files = new LinkedHashMap<>();
        SQLiteDatabase db = dbHelper.getReadableDatabase();
        for (String type : new String[]{"admins", "students"}) {
            String table = "admins".equals(type) ? "admin" : "students";
            try (Cursor cursor = db.rawQuery("SELECT photo_path FROM " + table + " WHERE photo_path IS NOT NULL", null)) {
                while (cursor.moveToNext()) {
                    File file = new File(cursor.getString(0));
                    if (file.isFile()) files.put(type + "/" + file.getName(), file);
                }
            }
        }
        return files;
    }
    
    /**
     * Tạo file ZIP chứa database + avatar images
     */
    private void createBackupZip(File dbFile, Map<String, File> avatarFiles, File outputZip, JsonObject identity) throws IOException {
        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(outputZip))) {
        
        // Add database file
        addFileToZip(zos, dbFile, DATABASE_NAME);
        zos.putNextEntry(new ZipEntry("backup_manifest.json"));
        zos.write(identity.toString().getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
        
        // Add avatar files
        for (Map.Entry<String, File> avatar : avatarFiles.entrySet()) {
            addFileToZip(zos, avatar.getValue(), ZIP_AVATAR_FOLDER + "/" + avatar.getKey());
        }
        
        zos.finish();
        Log.d(TAG, "Backup ZIP created: " + outputZip.length() + " bytes, " +
              (1 + avatarFiles.size()) + " files");
        }
    }
    
    /**
     * Thêm một file vào ZIP
     */
    private void addFileToZip(ZipOutputStream zos, File file, String entryName) throws IOException {
        ZipEntry entry = new ZipEntry(entryName);
        zos.putNextEntry(entry);
        
        try (FileInputStream fis = new FileInputStream(file)) {
        byte[] buffer = new byte[8192];
        int len;
        while ((len = fis.read(buffer)) > 0) {
            zos.write(buffer, 0, len);
        }
        }
        zos.closeEntry();
    }
    
    /**
     * Kiểm tra file có phải ZIP không (dựa vào magic bytes PK)
     */
    private boolean isZipFile(File file) {
        try {
            try (FileInputStream fis = new FileInputStream(file)) {
                byte[] magic = new byte[2];
                int read = fis.read(magic);
                return read == 2 && magic[0] == 0x50 && magic[1] == 0x4B;
            }
        } catch (Exception e) {
            return false;
        }
    }
    
    /**
     * Restore từ file ZIP chứa DB + avatars
     */
    private void restoreFromZip(File zipFile, File dbFile,
                                Map<File, File> stagedAvatars) throws IOException {
        boolean restoredDatabase = false;
        JsonObject manifest = null;
        File avatarDir = context.getExternalFilesDir(Environment.DIRECTORY_PICTURES);
        if (avatarDir != null && !avatarDir.exists()) {
            avatarDir.mkdirs();
        }
        
        try (ZipInputStream zis = new ZipInputStream(new FileInputStream(zipFile))) {
            ZipEntry entry;
            while ((entry = zis.getNextEntry()) != null) {
                String entryName = entry.getName();
                
                // Bảo mật: chống path traversal attack
                if (entryName.contains("..")) {
                    Log.w(TAG, "Skipping suspicious ZIP entry: " + entryName);
                    zis.closeEntry();
                    continue;
                }

                if (entryName.equals("backup_manifest.json")) {
                    if (manifest != null) throw new IOException("Duplicate backup identity");
                    ByteArrayOutputStream bytes = new ByteArrayOutputStream();
                    byte[] buffer = new byte[1024];
                    int read;
                    while ((read = zis.read(buffer)) != -1) {
                        if (bytes.size() + read > 8192) throw new IOException("Backup identity is too large");
                        bytes.write(buffer, 0, read);
                    }
                    try { manifest = new JsonParser().parse(new String(bytes.toByteArray(), StandardCharsets.UTF_8)).getAsJsonObject(); }
                    catch (RuntimeException invalid) { throw new IOException("Invalid backup identity", invalid); }
                } else if (entryName.equals(DATABASE_NAME)) {
                    if (restoredDatabase) throw new IOException("Duplicate database ZIP entry");
                    restoredDatabase = true;
                    // Restore database
                    if (dbFile.exists()) {
                        dbFile.delete();
                    }
                    writeStreamToFile(zis, dbFile);
                    Log.d(TAG, "Restored database file");

                } else if (entryName.startsWith(ZIP_AVATAR_FOLDER + "/") && !entry.isDirectory()) {
                    // Restore avatar image
                    String relative = entryName.substring((ZIP_AVATAR_FOLDER + "/").length());
                    String[] parts = relative.split("/");
                    File targetDir = avatarDir;
                    String fileName = relative;
                    if (parts.length == 2 && (parts[0].equals("admins") || parts[0].equals("students"))) {
                        targetDir = FacePhotoFiles.directory(context, parts[0]);
                        fileName = parts[1];
                    }
                    if (!fileName.isEmpty() && !fileName.contains("/") && !fileName.contains("\\") && targetDir != null) {
                        File target = new File(targetDir, fileName);
                        if (stagedAvatars.containsValue(target))
                            throw new IOException("Duplicate avatar ZIP entry");
                        File staged = File.createTempFile("restore_avatar_", ".tmp", context.getCacheDir());
                        stagedAvatars.put(staged, target);
                        writeStreamToFile(zis, staged);
                    }
                }
                zis.closeEntry();
            }
        }
        if (!restoredDatabase) throw new IOException("Backup ZIP is missing attendance.db");
        validateBackupIdentity(manifest);
        
    }

    private JsonObject backupIdentity() throws IOException {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        JsonObject identity = new JsonObject();
        identity.addProperty("version", 1);
        identity.addProperty("mode", prefs.isServerMode() ? "server" : "local");
        identity.addProperty("server", prefs.isServerMode() ? prefs.getServerUrl().trim().replaceAll("/+$", "") : "");
        String owner = prefs.isServerMode() ? prefs.getServerAccountId()
                : DatabaseHelper.getInstance(context).getAdminIdByEmail(AccessPolicy.email());
        if (owner == null || owner.isEmpty()) throw new IOException("Không xác định được tài khoản của bản sao lưu.");
        identity.addProperty("owner", owner);
        return identity;
    }

    private void validateBackupIdentity(JsonObject manifest) throws IOException {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        if (manifest == null) {
            if (prefs.isServerMode()) throw new IOException("Bản sao lưu thiếu thông tin máy chủ và tài khoản.");
            return; // Legacy local backups remain readable.
        }
        try {
            if (manifest.get("version").getAsInt() != 1) throw new IOException("Unsupported backup identity version");
            if ("server".equals(manifest.get("mode").getAsString()) || prefs.isServerMode()) {
                JsonObject expected = backupIdentity();
                if (!prefs.isServerMode() || prefs.getAuthToken().isEmpty() || !expected.equals(manifest))
                    throw new IOException("Bản sao lưu không thuộc máy chủ và tài khoản hiện tại.");
            } else if (DatabaseHelper.getInstance(context).isSuperAdminExists()
                    && !backupIdentity().equals(manifest)) {
                throw new IOException("Bản sao lưu không thuộc tài khoản hiện tại.");
            }
        } catch (RuntimeException invalid) { throw new IOException("Invalid backup identity", invalid); }
    }
    
    /**
     * Ghi dữ liệu từ ZipInputStream vào file
     */
    private void writeStreamToFile(ZipInputStream zis, File file) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(file)) {
        byte[] buffer = new byte[8192];
        int len;
        while ((len = zis.read(buffer)) > 0) {
            fos.write(buffer, 0, len);
        }
        }
    }
    
    /**
     * Cập nhật photo_path sau khi restore để phù hợp với thiết bị hiện tại
     * (trường hợp restore sang thiết bị khác hoặc đường dẫn thay đổi)
     */
    private void updatePhotoPathsAfterRestore(File dbFile, File avatarDir) {
        try (SQLiteDatabase db = SQLiteDatabase.openDatabase(dbFile.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            for (String type : new String[]{"admins", "students"}) {
                String table = "admins".equals(type) ? "admin" : "students";
                String idColumn = "admins".equals(type) ? "admin_id" : "student_id";
                try (Cursor cursor = db.rawQuery("SELECT " + idColumn + ",photo_path FROM " + table + " WHERE photo_path IS NOT NULL", null)) {
                    while (cursor.moveToNext()) {
                        String fileName = new File(cursor.getString(1)).getName();
                        File photo = new File(FacePhotoFiles.directory(context, type), fileName);
                        if (!photo.isFile()) photo = new File(avatarDir, fileName);
                        if (photo.isFile()) {
                            ContentValues values = new ContentValues();
                            values.put("photo_path", photo.getAbsolutePath());
                            db.update(table, values, idColumn + " = ?", new String[]{cursor.getString(0)});
                        }
                    }
                }
            }
        } catch (Exception e) { throw new IllegalStateException("Không thể khôi phục đường dẫn ảnh", e); }
    }
    
    /**
     * Copy file thủ công (fallback nếu renameTo() thất bại)
     */
    private void copyFile(File source, File dest) throws Exception {
        try (FileInputStream fis = new FileInputStream(source);
             FileOutputStream fos = new FileOutputStream(dest)) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = fis.read(buffer)) != -1) {
                fos.write(buffer, 0, bytesRead);
            }
        }
    }
    
    /**
     * Kiểm tra database hiện tại có dữ liệu không
     * Dùng để quyết định có nên hiện dialog restore không
     */
    public boolean isDatabaseEmpty() {
        return !dbHelper.isSuperAdminExists();
    }
    
    /**
     * Class chứa thông tin về file backup
     */
    public static class BackupInfo {
        public String fileName;
        public String filePath;
        public long fileSize;
        public long lastModified;
        public String timestamp;
        
        public String getFormattedSize() {
            if (fileSize < 1024) {
                return fileSize + " B";
            } else if (fileSize < 1024 * 1024) {
                return String.format(Locale.US, "%.2f KB", fileSize / 1024.0);
            } else {
                return String.format(Locale.US, "%.2f MB", fileSize / (1024.0 * 1024.0));
            }
        }
        
        public String getFormattedDate() {
            SimpleDateFormat sdf = new SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US);
            return sdf.format(new Date(lastModified));
        }
    }
}
