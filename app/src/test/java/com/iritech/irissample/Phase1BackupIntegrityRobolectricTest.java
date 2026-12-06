package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.*;
import java.util.zip.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class Phase1BackupIntegrityRobolectricTest {
    private Context context;
    private AndroidSyncPrefs prefs;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final String EMAIL = "backup@example.invalid";
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(EMAIL, "test-only-password", "Backup QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        helper.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Before')");
        prefs = new AndroidSyncPrefs(context);
    }
    @After public void cleanup() {
        worker.shutdownNow(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
    }
    private File fixture(String manifest) throws Exception {
        DatabaseHelper.resetInstance();
        File zip = File.createTempFile("qa-backup-", ".zip", context.getCacheDir());
        File encrypted = File.createTempFile("qa-backup-", ".enc", context.getCacheDir());
        try (ZipOutputStream out = new ZipOutputStream(new FileOutputStream(zip))) {
            out.putNextEntry(new ZipEntry("attendance.db"));
            Files.copy(context.getDatabasePath("attendance.db").toPath(), out); out.closeEntry();
            if (manifest != null) {
                out.putNextEntry(new ZipEntry("backup_manifest.json"));
                out.write(manifest.getBytes(StandardCharsets.UTF_8)); out.closeEntry();
            }
        }
        assertTrue(EncryptionHelper.encryptFile(zip, encrypted, "test-only-password")); zip.delete();
        DatabaseHelper.getInstance(context).applyRemote(() -> DatabaseHelper.getInstance(context).getWritableDatabase()
                .execSQL("UPDATE students SET full_name='After' WHERE student_id='S1'"));
        return encrypted;
    }
    private void serverMode() {
        prefs.setServerMode(true); prefs.setServerUrl("https://original.example.invalid");
        prefs.setServerAccountId(DatabaseHelper.getInstance(context).getAdminIdByEmail(EMAIL));
        prefs.setAuthToken("test-only-token");
        DatabaseHelper.getInstance(context).getWritableDatabase().delete("sync_outbox", null, null);
    }
    private void unchanged() {
        try (Cursor row = DatabaseHelper.getInstance(context).getReadableDatabase().rawQuery("SELECT full_name FROM students WHERE student_id='S1'", null)) {
            assertTrue(row.moveToFirst()); assertEquals("After", row.getString(0));
        }
    }
    @Test public void serverRestoreRejectsLegacyBackupWithoutIdentity() throws Exception {
        serverMode(); File file = fixture(null);
        try {
            assertFalse(worker.submit(() -> new BackupRestoreHelper(context).restoreDatabase(file, "test-only-password")).get(60, TimeUnit.SECONDS));
            unchanged();
        } finally { file.delete(); }
    }
    @Test public void serverRestoreRejectsOtherServerAndAccount() throws Exception {
        serverMode(); File file = fixture("{\"version\":1,\"mode\":\"server\",\"server\":\"https://other.example.invalid\",\"owner\":\"other-admin\"}");
        try {
            assertFalse(worker.submit(() -> new BackupRestoreHelper(context).restoreDatabase(file, "test-only-password")).get(60, TimeUnit.SECONDS));
            unchanged();
        } finally { file.delete(); }
    }
    @Test public void restoreWaitsForSyncToLeaveCriticalSection() throws Exception {
        BackupRestoreHelper helper = new BackupRestoreHelper(context);
        Future<Boolean> operation;
        CountDownLatch started = new CountDownLatch(1);
        synchronized (SyncWorkScheduler.class) {
            operation = worker.submit(() -> { started.countDown(); return helper.restoreDatabase(new File(context.getCacheDir(), "does-not-exist.enc"), "password"); });
            assertTrue(started.await(5, TimeUnit.SECONDS));
            try { operation.get(200, TimeUnit.MILLISECONDS); fail("Restore ran concurrently with sync"); }
            catch (TimeoutException expected) { }
        }
        assertFalse(operation.get(20, TimeUnit.SECONDS));
    }
    @Test public void backupCreatesEncryptedSnapshotWithoutInvokingRecognition() throws Exception {
        File backup = worker.submit(() -> new BackupRestoreHelper(context).backupDatabase("test-only-password")).get(60, TimeUnit.SECONDS);
        assertNotNull(backup);
        try {
            assertTrue(backup.length() > 0);
            try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
                java.util.List<LocalOperationAudit.Row> rows = audit.read(0, 100);
                assertEquals(2, rows.size());
                assertEquals("SUCCESS", rows.get(0).result);
                assertEquals("DATABASE_BACKUP", rows.get(0).action);
                assertEquals("STARTED", rows.get(1).result);
                assertEquals(rows.get(0).operationId, rows.get(1).operationId);
                assertEquals(DatabaseHelper.getInstance(context).getAdminIdByEmail(EMAIL), rows.get(0).actorId);
            }
            File plain = File.createTempFile("qa-inspect-", ".zip", context.getCacheDir());
            try {
                assertTrue(EncryptionHelper.decryptFile(backup, plain, "test-only-password"));
                try (ZipInputStream zip = new ZipInputStream(new FileInputStream(plain))) {
                    ZipEntry entry;
                    while ((entry = zip.getNextEntry()) != null)
                        assertFalse(entry.getName().contains("local-operation-audit"));
                }
            } finally { plain.delete(); }
        } finally { backup.delete(); }
    }

    @Test public void restoreAuditSurvivesDatabaseReplacementAndKeepsCapturedActor() throws Exception {
        File file = fixture(null);
        String actor = DatabaseHelper.getInstance(context).getAdminIdByEmail(EMAIL);
        try {
            ImageCache.put("synthetic-before-restore", android.graphics.Bitmap.createBitmap(
                    2, 2, android.graphics.Bitmap.Config.ARGB_8888));
            assertTrue(worker.submit(() -> new BackupRestoreHelper(context)
                    .restoreDatabase(file, "test-only-password")).get(60, TimeUnit.SECONDS));
            assertNull(ImageCache.get("synthetic-before-restore"));
            try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
                java.util.List<LocalOperationAudit.Row> rows = audit.read(0, 100);
                assertEquals(2, rows.size());
                assertEquals("SUCCESS", rows.get(0).result);
                assertEquals("DATABASE_RESTORE", rows.get(0).action);
                assertEquals(actor, rows.get(0).actorId);
                assertEquals(rows.get(0).operationId, rows.get(1).operationId);
                assertTrue(rows.get(0).timestamp > 0);
            }
        } finally { file.delete(); }
    }

    @Test public void failedRestoreRecordsFailureAndReadRequiresActiveSuperAdmin() {
        assertFalse(new BackupRestoreHelper(context).restoreDatabase(
                new File(context.getCacheDir(), "absent.enc"), "test-only-password"));
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            assertEquals("FAILURE", audit.read(0, 1).get(0).result);
            AccessPolicy.signOut();
            try { audit.read(0, 100); fail("Unsigned audit read"); }
            catch (SecurityException expected) { }
            assertNull(new BackupRestoreHelper(context).backupDatabase("test-only-password"));
            AccessPolicy.signIn(EMAIL);
            assertEquals(2, audit.read(0, 100).size());
        }
    }

    @Test public void serverAuditIsPartitionedByServerAndAccount() {
        serverMode();
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            LocalOperationAudit.Operation operation = audit.begin(LocalOperationAudit.Action.DATABASE_BACKUP);
            audit.finish(operation, false);
            assertEquals(2, audit.read(0, 100).size());
            prefs.setServerUrl("https://other.example.invalid");
            assertTrue(audit.read(0, 100).isEmpty());
            prefs.setServerUrl("https://original.example.invalid");
            prefs.setServerAccountId("other-account");
            assertTrue(audit.read(0, 100).isEmpty());
        }
    }

    @Test public void bootstrapRestoreIsExplicitlyDeviceSetupAndAuditIsAppendOnly() {
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        assertFalse(new BackupRestoreHelper(context).restoreDatabase(
                new File(context.getCacheDir(), "absent.enc"), "test-only-password"));
        DatabaseHelper helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            assertEquals("DEVICE_SETUP", audit.read(0, 100).get(0).actorId);
        }
        File file = new File(context.getNoBackupFilesDir(), "local-operation-audit.db");
        try (SQLiteDatabase audit = SQLiteDatabase.openDatabase(file.getPath(), null, SQLiteDatabase.OPEN_READWRITE)) {
            try { audit.delete("events", null, null); fail("Audit deletion permitted"); }
            catch (android.database.sqlite.SQLiteException expected) { }
            try { audit.execSQL("UPDATE events SET result='SUCCESS'"); fail("Audit mutation permitted"); }
            catch (android.database.sqlite.SQLiteException expected) { }
            try (Cursor columns = audit.rawQuery("PRAGMA table_info(events)", null)) {
                java.util.Set<String> names = new java.util.HashSet<>();
                while (columns.moveToNext()) names.add(columns.getString(1));
                assertEquals(new java.util.HashSet<>(java.util.Arrays.asList("sequence", "event_id",
                        "operation_id", "scope", "actor_id", "action", "result", "occurred_at",
                        "target_type", "target_id")), names);
            }
        }
    }
}
