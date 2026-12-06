package com.iritech.irissample;

import android.content.Context;
import android.os.Environment;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.*;
import java.util.List;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class BackupDocumentTransferRobolectricTest {
    private Context context;
    private BackupDocumentTransfer transfer;
    private File backup;
    private org.robolectric.android.controller.ActivityController<BackupRestoreActivity> controller;
    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("transfer@example.invalid",
                "fixture-password", "Transfer QA", "", "", "", null, ""));
        AccessPolicy.signIn("transfer@example.invalid");
        transfer = new BackupDocumentTransfer(context, ExistingStudentEnrollmentRepository.identity(context));
        File folder = new File(context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS), "IrisSample");
        folder.mkdirs(); backup = new File(folder,"backup_transfer.enc");
        try (FileOutputStream out = new FileOutputStream(backup)) { out.write(new byte[]{1,2,3}); }
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        backup.delete(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
    }
    private List<LocalOperationAudit.Row> rows() {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) { return audit.read(0,100); }
    }
    private void outcome(String action, String result) {
        List<LocalOperationAudit.Row> rows = rows(); assertEquals(2, rows.size());
        assertEquals(action, rows.get(0).action); assertEquals(result, rows.get(0).result);
        assertEquals("STARTED", rows.get(1).result);
        assertEquals(rows.get(0).operationId, rows.get(1).operationId);
    }
    @Test public void exportCopiesBytesAndAuditsAfterClose() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream() {
            @Override public void close() throws IOException {
                assertEquals(1, rows().size()); assertEquals("STARTED", rows().get(0).result); super.close();
            }
        };
        transfer.copy(true,backup,()->new FileInputStream(backup),()->out);
        assertArrayEquals(new byte[]{1,2,3},out.toByteArray());
        outcome("DATABASE_BACKUP_EXPORT","SUCCESS");
    }
    @Test public void importIsTransferRatherThanRestore() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        transfer.copy(false,null,()->new ByteArrayInputStream(new byte[]{7,8}),()->out);
        assertArrayEquals(new byte[]{7,8},out.toByteArray()); outcome("DATABASE_BACKUP_IMPORT","SUCCESS");
    }
    @Test public void outputCloseFailureCannotClaimSuccess() throws Exception {
        try {
            transfer.copy(true,backup,()->new FileInputStream(backup),()->new ByteArrayOutputStream() {
                @Override public void close() throws IOException { throw new IOException("fixture close"); }
            }); fail();
        } catch (IOException expected) { }
        outcome("DATABASE_BACKUP_EXPORT","FAILURE");
    }
    @Test public void inputCloseFailureCannotClaimSuccess() throws Exception {
        try {
            transfer.copy(false,null,()->new ByteArrayInputStream(new byte[]{1}) {
                @Override public void close() throws IOException { throw new IOException("fixture close"); }
            },ByteArrayOutputStream::new); fail();
        } catch (IOException expected) { }
        outcome("DATABASE_BACKUP_IMPORT","FAILURE");
    }
    @Test public void nullProviderStreamFailsBeforeOutputOpen() throws Exception {
        try { transfer.copy(false,null,()->null,()->{ fail("output opened"); return null; }); fail(); }
        catch (IOException expected) { }
        outcome("DATABASE_BACKUP_IMPORT","FAILURE");
    }
    @Test public void staleIdentityRejectedBeforeOpeningStreams() throws Exception {
        context.getSharedPreferences("attendance_sync_preferences",Context.MODE_PRIVATE).edit()
                .putLong("session_generation",new AndroidSyncPrefs(context).getSessionGeneration()+1).commit();
        try { transfer.copy(true,backup,()->{ fail("input opened"); return null; },ByteArrayOutputStream::new); fail(); }
        catch (SecurityException expected) { }
        assertTrue(rows().isEmpty());
    }
    @Test public void changingSessionDuringReadPreventsWritingChunk() throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            transfer.copy(false,null,()->new ByteArrayInputStream(new byte[]{1,2,3}) {
                @Override public synchronized int read(byte[] bytes,int offset,int length) {
                    int n = super.read(bytes,offset,length); AccessPolicy.signOut(); return n;
                }
            },()->out); fail();
        } catch (SecurityException expected) { }
        assertEquals(0,out.size()); AccessPolicy.signIn("transfer@example.invalid");
        outcome("DATABASE_BACKUP_IMPORT","FAILURE");
    }
    @Test public void nonOwnedExportRejectedBeforeStreamsAndAudit() throws Exception {
        try { transfer.copy(true,new File(context.getCacheDir(),"backup_other.enc"),
                ()->{ fail("input opened"); return null; },ByteArrayOutputStream::new); fail(); }
        catch (SecurityException expected) { }
        assertTrue(rows().isEmpty());
    }
    private BackupRestoreActivity launch(android.os.Bundle saved) {
        controller = Robolectric.buildActivity(BackupRestoreActivity.class,
                new android.content.Intent(context,BackupRestoreActivity.class)
                        .putExtra("USER_EMAIL","transfer@example.invalid"));
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.create(saved).start().resume().visible(); return controller.get();
    }
    private androidx.appcompat.app.AlertDialog restorePrompt(BackupRestoreActivity activity, File file) throws Exception {
        java.lang.reflect.Method method = BackupRestoreActivity.class.getDeclaredMethod("showRestoreDialog",File.class);
        method.setAccessible(true); method.invoke(activity,file);
        java.lang.reflect.Field field = BackupRestoreActivity.class.getDeclaredField("restoreDialog");
        field.setAccessible(true); return (androidx.appcompat.app.AlertDialog) field.get(activity);
    }
    @Test public void cancelRestoreRemovesImportedCacheButPreservesOwnedBackup() throws Exception {
        BackupRestoreActivity activity = launch(null);
        File imported = File.createTempFile("import_backup_",".enc",context.getCacheDir());
        try {
            restorePrompt(activity,imported).cancel();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertFalse(imported.exists());
            restorePrompt(activity,backup).cancel();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(backup.exists());
        } finally { imported.delete(); }
    }
    @Test public void destroyingRestoreScreenRemovesPendingImportedCache() throws Exception {
        BackupRestoreActivity activity = launch(null);
        File imported = File.createTempFile("import_backup_",".enc",context.getCacheDir());
        try {
            restorePrompt(activity,imported);
            controller.pause().stop().destroy(); controller = null;
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertFalse(imported.exists());
        } finally { imported.delete(); }
    }
    @Test public void dismissDoesNotDeleteSimilarlyNamedFileOutsideCache() throws Exception {
        BackupRestoreActivity activity = launch(null);
        File outside = File.createTempFile("import_backup_",".enc",context.getFilesDir());
        try {
            restorePrompt(activity,outside).dismiss();
            Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertTrue(outside.exists());
        } finally { outside.delete(); }
    }
    @Test public void oldPickerCallbackFinishesWithoutImportAfterSignOut() {
        BackupRestoreActivity activity = launch(null); assertFalse(activity.isFinishing());
        AccessPolicy.signOut();
        activity.onActivityResult(202,android.app.Activity.RESULT_OK,
                new android.content.Intent().setData(android.net.Uri.parse("content://fixture/backup")));
        assertTrue(activity.isFinishing());
        assertEquals("",((android.widget.TextView)activity.findViewById(R.id.textViewBackupInfo)).getText().toString());
        AccessPolicy.signIn("transfer@example.invalid"); assertTrue(rows().isEmpty());
    }
    @Test public void savedBackupScreenRejectsSameAccountNewGeneration() {
        launch(null); android.os.Bundle saved = new android.os.Bundle();
        controller.saveInstanceState(saved).pause().stop().destroy(); controller = null;
        context.getSharedPreferences("attendance_sync_preferences",Context.MODE_PRIVATE).edit()
                .putLong("session_generation",new AndroidSyncPrefs(context).getSessionGeneration()+1).commit();
        assertTrue(launch(saved).isFinishing()); assertTrue(rows().isEmpty());
    }
}
