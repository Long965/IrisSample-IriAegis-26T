package com.iritech.irissample;

import android.content.Context;
import android.os.Environment;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class BackupDeletionRobolectricTest {
    private Context context;
    private BackupRestoreHelper helper;
    private File folder, outside;
    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("deletion@example.invalid",
                "fixture-password", "Deletion QA", "", "", "", null, ""));
        AccessPolicy.signIn("deletion@example.invalid");
        folder = new File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "IrisSample");
        folder.mkdirs();
        helper = new BackupRestoreHelper(context);
    }
    @After public void cleanup() {
        File[] fixtures = folder.listFiles();
        if (fixtures != null) for (File file : fixtures) file.delete();
        if (outside != null) outside.delete();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
    }
    private File file(String name) throws Exception {
        File file = new File(folder, name);
        try (FileOutputStream out = new FileOutputStream(file)) { out.write(42); }
        return file;
    }
    private List<LocalOperationAudit.Row> rows() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) { return audit.read(0,100); }
    }
    @Test public void singleDeletionIsAuditedAndLeavesOtherFiles() throws Exception {
        File backup = file("backup_single.enc"), unrelated = file("notes.txt");
        assertTrue(helper.deleteBackup(backup)); assertFalse(backup.exists()); assertTrue(unrelated.exists());
        List<LocalOperationAudit.Row> rows = rows(); assertEquals(2, rows.size());
        assertEquals("DATABASE_BACKUP_DELETE", rows.get(0).action);
        assertEquals("SUCCESS", rows.get(0).result); assertEquals("STARTED", rows.get(1).result);
        assertEquals(rows.get(0).operationId, rows.get(1).operationId);
    }
    @Test public void arbitraryPathsDirectoriesAndNonBackupsAreRejected() throws Exception {
        outside = new File(folder.getParentFile(), "backup_outside.enc");
        try (FileOutputStream out = new FileOutputStream(outside)) { out.write(42); }
        File directory = new File(folder,"backup_directory.enc"); assertTrue(directory.mkdir());
        File unrelated = file("notes.txt");
        assertFalse(helper.deleteBackup(outside));
        assertFalse(helper.deleteBackup(new File(folder,"../backup_outside.enc")));
        assertFalse(helper.deleteBackup(directory)); assertFalse(helper.deleteBackup(unrelated));
        assertFalse(helper.deleteBackup(null));
        assertTrue(outside.exists()); assertTrue(directory.exists()); assertTrue(unrelated.exists());
        assertTrue(rows().isEmpty());
    }
    @Test public void signedOutHelperCannotDeleteSingleOrBatch() throws Exception {
        File backup = file("backup_denied.enc"); AccessPolicy.signOut();
        assertFalse(helper.deleteBackup(backup)); assertEquals(0, helper.deleteAllBackups());
        assertTrue(backup.exists()); AccessPolicy.signIn("deletion@example.invalid"); assertTrue(rows().isEmpty());
    }
    @Test public void sameAccountNewGenerationCannotReuseOldHelper() throws Exception {
        File backup = file("backup_generation.enc");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit()
                .putLong("session_generation",new AndroidSyncPrefs(context).getSessionGeneration()+1).commit();
        assertFalse(helper.deleteBackup(backup)); assertEquals(0, helper.deleteAllBackups());
        assertTrue(backup.exists()); assertTrue(rows().isEmpty());
        assertTrue(new BackupRestoreHelper(context).deleteBackup(backup));
    }
    @Test public void batchDeletesOnlyBackupsAndRecordsSingleOperation() throws Exception {
        File one = file("backup_one.enc"), two = file("backup_two.enc"), other = file("notes.txt");
        assertEquals(2, helper.deleteAllBackups()); assertFalse(one.exists()); assertFalse(two.exists());
        assertTrue(other.exists()); List<LocalOperationAudit.Row> rows = rows(); assertEquals(2,rows.size());
        assertEquals("DATABASE_BACKUP_DELETE_ALL",rows.get(0).action); assertEquals("SUCCESS",rows.get(0).result);
    }
    @Test public void partialBatchNeverRecordsSuccess() throws Exception {
        File backup = file("backup_partial.enc"), directory = new File(folder,"backup_directory.enc");
        assertTrue(directory.mkdir()); assertEquals(1,helper.deleteAllBackups());
        assertFalse(backup.exists()); assertTrue(directory.exists());
        assertEquals("FAILURE",rows().get(0).result);
    }
}
