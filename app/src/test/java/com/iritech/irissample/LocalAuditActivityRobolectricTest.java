package com.iritech.irissample;

import android.content.Context;
import android.os.Bundle;
import android.os.Looper;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.ListView;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29, application=android.app.Application.class)
public class LocalAuditActivityRobolectricTest {
    private Context context;
    private ActivityController<LocalAuditActivity> controller;
    private LocalAuditActivity activity;
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
        assertTrue(DatabaseHelper.getInstance(context).insertSuperAdmin("audit@example.invalid",
                "fixture-password", "Audit QA", "", "", "", null, ""));
        AccessPolicy.signIn("audit@example.invalid");
    }
    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        new File(context.getNoBackupFilesDir(), "local-operation-audit.db").delete();
    }
    private void seed(int operations) {
        try (LocalOperationAudit audit = new LocalOperationAudit(context)) {
            for (int i=0; i<operations; i++)
                audit.finish(audit.begin(LocalOperationAudit.Action.DATABASE_BACKUP), true);
        }
    }
    private void launch(Bundle saved) {
        controller = Robolectric.buildActivity(LocalAuditActivity.class);
        controller.get().setTheme(R.style.AppTheme_StudentDetail);
        controller.create(saved).start().resume().visible(); activity = controller.get();
    }
    private ListView rows() { return activity.findViewById(R.id.localAuditRows); }
    private Button button(int id) { return activity.findViewById(id); }
    private void until(BooleanSupplier ready) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(8);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (ready.getAsBoolean()) return;
            Thread.sleep(10);
        } while (System.nanoTime() < deadline);
        fail("Local audit request did not finish");
    }
    @Test public void paginatesRestoresPageAndClearsInBackground() throws Exception {
        seed(26); launch(null); until(() -> rows().getCount() == 50);
        assertFalse(button(R.id.localAuditPrevious).isEnabled());
        assertTrue(button(R.id.localAuditNext).isEnabled());
        assertTrue(rows().getAdapter().getItem(0).toString().contains("Thành công"));
        assertEquals("phải quay, chụp được màn hình", 0, activity.getWindow().getAttributes().flags & WindowManager.LayoutParams.FLAG_SECURE);
        button(R.id.localAuditNext).performClick(); until(() -> rows().getCount() == 2);
        assertFalse(button(R.id.localAuditNext).isEnabled());
        Bundle saved = new Bundle(); controller.saveInstanceState(saved).pause().stop();
        assertEquals(0, rows().getCount()); controller.destroy(); controller = null;
        launch(saved); until(() -> rows().getCount() == 2);
        button(R.id.localAuditPrevious).performClick(); until(() -> rows().getCount() == 50);
    }
    @Test public void generationChangeRejectsSavedScreenEvenForSameAccount() throws Exception {
        seed(1); launch(null); until(() -> rows().getCount() == 2);
        Bundle saved = new Bundle(); controller.saveInstanceState(saved).pause().stop().destroy(); controller = null;
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit()
                .putLong("session_generation", new AndroidSyncPrefs(context).getSessionGeneration()+1).commit();
        launch(saved); assertTrue(activity.isFinishing());
    }
    @Test public void revokedSessionCannotResumeOrSeeOldRows() throws Exception {
        seed(1); launch(null); until(() -> rows().getCount() == 2);
        controller.pause().stop(); AccessPolicy.signOut(); controller.start().resume();
        assertTrue(activity.isFinishing()); assertEquals(0, rows().getCount());
    }
    @Test public void signedOutEntryIsDenied() {
        AccessPolicy.signOut(); launch(null); assertTrue(activity.isFinishing());
    }

    private void mutations(int count) {
        android.database.sqlite.SQLiteDatabase db = DatabaseHelper.getInstance(context).getWritableDatabase();
        db.beginTransaction();
        try {
            for (int i = 0; i < count; i++)
                TransactionalOperationAudit.record(context, db,
                        TransactionalOperationAudit.Action.SUBJECT_UPDATE, "QA-" + i, "QA");
            db.setTransactionSuccessful();
        } finally { db.endTransaction(); }
    }
    private void showMutations() {
        Button mode = activity.getWindow().getDecorView().findViewWithTag("mutationAuditMode");
        assertNotNull("Committed mutation history needs a selectable view", mode);
        mode.performClick();
    }
    @Test public void mutationHistoryPaginatesRestoresAndSwitchesToTransfers() throws Exception {
        mutations(52); seed(1); launch(null); until(() -> rows().getCount() == 2);
        showMutations(); until(() -> rows().getCount() == 50);
        String newest = rows().getAdapter().getItem(0).toString();
        assertTrue(newest.contains("Sửa môn học")); assertTrue(newest.contains("QA-51"));
        assertTrue(newest.contains("Thành công"));
        button(R.id.localAuditNext).performClick(); until(() -> rows().getCount() == 2);
        assertTrue(rows().getAdapter().getItem(0).toString().contains("QA-1"));
        Bundle saved = new Bundle(); controller.saveInstanceState(saved).pause().stop();
        assertEquals(0, rows().getCount()); controller.destroy(); controller = null;
        launch(saved); until(() -> rows().getCount() == 2);
        assertTrue(rows().getAdapter().getItem(0).toString().contains("Sửa môn học"));
        Button transfer = activity.getWindow().getDecorView().findViewWithTag("transferAuditMode");
        assertNotNull(transfer); transfer.performClick();
        until(() -> rows().getCount() == 2 && rows().getAdapter().getItem(0).toString().contains("Sao lưu dữ liệu"));
        assertFalse(button(R.id.localAuditPrevious).isEnabled());
    }
    @Test public void mutationHistoryIsScopedToServerAndAccount() throws Exception {
        mutations(1);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerUrl("https://one.example.invalid/"); prefs.setServerAccountId("ACCOUNT-A");
        prefs.setAuthToken("synthetic-test-token"); prefs.setServerMode(true);
        mutations(3);
        prefs.setServerAccountId("ACCOUNT-B"); mutations(2);
        prefs.setServerUrl("https://two.example.invalid"); mutations(4);
        prefs.setServerUrl("https://one.example.invalid"); prefs.setServerAccountId("ACCOUNT-A");
        launch(null); showMutations(); until(() -> rows().getCount() == 3);
        assertFalse(button(R.id.localAuditNext).isEnabled());
        assertTrue(rows().getAdapter().getItem(0).toString().contains("ACCOUNT-A"));
    }
    @Test public void mutationHistoryClearsAndRejectsSameEmailNewLogin() throws Exception {
        mutations(1); launch(null); showMutations(); until(() -> rows().getCount() == 1);
        controller.pause().stop(); assertEquals(0, rows().getCount());
        AccessPolicy.signIn("audit@example.invalid"); controller.start().resume();
        assertTrue(activity.isFinishing()); assertEquals(0, rows().getCount());
    }
    @Test public void mutationReaderRejectsUnboundedQueries() {
        assertThrows(IllegalArgumentException.class, () -> TransactionalOperationAudit.read(context, -1, 50));
        assertThrows(IllegalArgumentException.class, () -> TransactionalOperationAudit.read(context, 0, 0));
        assertThrows(IllegalArgumentException.class, () -> TransactionalOperationAudit.read(context, 0, 101));
        mutations(3);
        assertEquals(1, TransactionalOperationAudit.read(context, 2, 1).size());
        assertTrue(TransactionalOperationAudit.read(context, 3, 100).isEmpty());
    }
    @Test public void mutationReaderRejectsRevokedRoleAndSignedOutActor() {
        mutations(1);
        DatabaseHelper.getInstance(context).getWritableDatabase().execSQL(
                "UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{"audit@example.invalid"});
        assertThrows(SecurityException.class, () -> TransactionalOperationAudit.read(context, 0, 50));
        AccessPolicy.signOut();
        assertThrows(SecurityException.class, () -> TransactionalOperationAudit.read(context, 0, 50));
    }
    @Test public void mutationReaderRejectsInvalidOrTransitioningScope() {
        mutations(1);
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setScopeInvalid(true);
        assertThrows(SecurityException.class, () -> TransactionalOperationAudit.read(context, 0, 50));
        prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(true);
        assertThrows(SecurityException.class, () -> TransactionalOperationAudit.read(context, 0, 50));
        prefs.setAccountTransitionPending(false);
        prefs.setServerMode(true); prefs.setAuthToken("synthetic-test-token");
        prefs.setServerUrl("https://one.example.invalid");
        assertThrows(SecurityException.class, () -> TransactionalOperationAudit.read(context, 0, 50));
        prefs.setServerAccountId("ACCOUNT-A"); prefs.setAuthToken("");
        assertThrows(SecurityException.class, () -> TransactionalOperationAudit.read(context, 0, 50));
    }
}
