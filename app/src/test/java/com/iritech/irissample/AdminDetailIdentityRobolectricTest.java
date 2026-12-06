package com.iritech.irissample;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.os.Bundle;
import android.os.Looper;
import android.widget.*;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic profiles only. Guards are exercised before any face/model operation. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AdminDetailIdentityRobolectricTest {
    private static final String SUPER = "detail-super@example.invalid";
    private static final String OTHER = "detail-other@example.invalid";
    private static final String TEACHER = "detail-teacher@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;
    private final List<AdminDetailActivity> fixtures = new ArrayList<>();

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertSuperAdmin(OTHER, "test-only-password", "Other QA", "", "", "", null, ""));
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Original QA", "", "", "", null, "", "QA-DETAIL"));
    }

    @After public void cleanup() throws Exception {
        for (AdminDetailActivity screen : fixtures) {
            ExecutorService worker = (ExecutorService) get(screen, "faceWorker");
            worker.shutdown(); assertTrue(worker.awaitTermination(20, TimeUnit.SECONDS));
        }
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }

    private Intent intent() {
        return new Intent(context, AdminDetailActivity.class).putExtra("SUPER_ADMIN_EMAIL", SUPER)
                .putExtra("TARGET_ADMIN_EMAIL", TEACHER);
    }
    private AdminDetailActivity fixture() throws Exception {
        AdminDetailActivity screen = Robolectric.buildActivity(AdminDetailActivity.class, intent()).get();
        fixtures.add(screen);
        set(screen, "dbHelper", db); set(screen, "currentSuperAdminEmail", SUPER);
        set(screen, "targetAdminEmail", TEACHER);
        set(screen, "screenIdentity", ExistingStudentEnrollmentRepository.identity(context));
        return screen;
    }
    private void restored(Bundle state, Intent route) throws Exception {
        ActivityController<AdminDetailActivity> controller = Robolectric.buildActivity(AdminDetailActivity.class, route);
        fixtures.add(controller.get());
        controller.create(state);
        assertTrue(controller.get().isFinishing());
        controller.destroy();
    }
    private Bundle state(Bundle identity) {
        Bundle result = new Bundle();
        result.putBundle(AdminDetailActivity.IDENTITY, identity);
        result.putString("admin_detail_target", TEACHER);
        return result;
    }
    private String name() {
        try (Cursor row = db.getAdminByEmail(TEACHER)) {
            assertTrue(row.moveToFirst()); return row.getString(row.getColumnIndexOrThrow("full_name"));
        }
    }

    @Test public void unchangedIdentityAllowsGuardWithoutChangingProfile() throws Exception {
        AdminDetailActivity screen = fixture();
        assertEquals(true, invoke(screen, "hasScreenAccess"));
        assertEquals("Original QA", name()); assertFalse(screen.isFinishing());
    }

    @Test public void anotherSuperCannotUseOldSaveOrDeleteCallbacks() throws Exception {
        AdminDetailActivity save = fixture(), delete = fixture();
        AccessPolicy.signIn(OTHER);
        assertTrue(AccessPolicy.can(db, AccessPolicy.Action.ADMIN_MANAGE, null));
        invoke(save, "attemptSave"); invoke(delete, "performDelete");
        assertTrue(save.isFinishing()); assertTrue(delete.isFinishing());
        assertEquals("Original QA", name());
    }

    @Test public void changedIdentityDeniesAllSensitiveEntryPoints() throws Exception {
        for (String action : new String[]{"openGallery", "openFaceCapture", "setEditMode",
                "showBiometricAuthentication", "showBiometricAuthForDelete", "loadAdminData"}) {
            prefs.setScopeSignature(null);
            AdminDetailActivity screen = fixture();
            prefs.setScopeSignature("different-scope");
            invoke(screen, action);
            assertTrue(action, screen.isFinishing());
            assertNull(Shadows.shadowOf(screen).getNextStartedActivity());
        }
        assertEquals("Original QA", name());
    }

    @Test public void accountServerScopeModeAndPendingTransitionsDeny() throws Exception {
        for (int change = 0; change < 8; change++) {
            prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
            prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
            AccessPolicy.signIn(SUPER);
            AdminDetailActivity screen = fixture();
            switch (change) {
                case 0: prefs.setServerUrl("https://other.example.invalid/api"); break;
                case 1: prefs.setServerAccountId("another-account"); break;
                case 2: prefs.setScopeSignature("another-scope"); break;
                case 3: prefs.setServerMode(true); break;
                case 4: prefs.setScopeInvalid(true); break;
                case 5: prefs.setAccountTransitionPending(true); break;
                case 6: AccessPolicy.signOut(); break;
                case 7: AccessPolicy.signIn(TEACHER); break;
            }
            invoke(screen, "performDelete");
            assertTrue("change=" + change, screen.isFinishing());
        }
    }

    @Test public void demotedSuperCannotSaveOrDelete() throws Exception {
        AdminDetailActivity save = fixture(), delete = fixture();
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{SUPER});
        invoke(save, "attemptSave"); invoke(delete, "performDelete");
        assertTrue(save.isFinishing()); assertTrue(delete.isFinishing()); assertEquals("Original QA", name());
    }

    @Test public void restoredScreenCannotAdoptCurrentServer() throws Exception {
        Bundle original = ExistingStudentEnrollmentRepository.identity(context);
        prefs.setServerUrl("https://other.example.invalid/api");
        restored(state(original), intent());
    }

    @Test public void restoredScreenMissingIdentityFailsClosed() throws Exception {
        restored(state(null), intent());
    }

    @Test public void staleRouteCannotAdoptCurrentAccountScope() throws Exception {
        Bundle original = ExistingStudentEnrollmentRepository.identity(context);
        prefs.setScopeSignature("changed-before-create");
        restored(null, intent().putExtra(AdminDetailActivity.IDENTITY, original));
    }

    @Test public void deniedGalleryResultCannotLoadOrReplacePhoto() throws Exception {
        AdminDetailActivity screen = fixture();
        prefs.setServerAccountId("changed-account");
        screen.onActivityResult(103, Activity.RESULT_OK, new Intent().setData(android.net.Uri.parse("content://synthetic/image")));
        assertTrue(screen.isFinishing()); assertNull(get(screen, "photoPath"));
        assertEquals("Original QA", name());
    }

    @Test public void deniedScreenClearsDisplayedProfileAndStagedEmbedding() throws Exception {
        AdminDetailActivity screen = fixture();
        EditText displayed = new EditText(screen); displayed.setText("Synthetic QA profile");
        set(screen, "editTextFullName", displayed);
        AccessPolicy.signOut(); invoke(screen, "performDelete");
        assertEquals("", displayed.getText().toString()); assertTrue(screen.isFinishing());
    }

    @Test public void alreadyPostedWorkerResultRechecksOriginalIdentity() throws Exception {
        AdminDetailActivity screen = fixture();
        AtomicBoolean delivered = new AtomicBoolean();
        Thread worker = new Thread(() -> {
            try {
                Method post = AdminDetailActivity.class.getDeclaredMethod("postFaceUi", Runnable.class);
                post.setAccessible(true); post.invoke(screen, (Runnable) () -> delivered.set(true));
            } catch (Exception failure) { throw new AssertionError(failure); }
        });
        worker.start(); worker.join(5000); assertFalse(worker.isAlive());
        prefs.setScopeSignature("changed-before-ui-delivery");
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(delivered.get()); assertTrue(screen.isFinishing());
    }

    @Test public void queuedSaveRechecksIdentityBeforeRepositoryOrPhotoWrites() throws Exception {
        AdminDetailActivity screen = fixture();
        for (String field : new String[]{"editTextEmail", "editTextPassword", "editTextConfirmPassword",
                "editTextFullName", "editTextDob", "editTextPhone", "editTextDescription"}) {
            EditText input = new EditText(screen);
            input.setText(field.equals("editTextEmail") ? TEACHER : field.equals("editTextFullName") ? "Changed QA" : "");
            set(screen, field, input);
        }
        Spinner gender = new Spinner(screen);
        gender.setAdapter(new ArrayAdapter<>(screen, android.R.layout.simple_spinner_item, new String[]{"Nam"}));
        set(screen, "spinnerGender", gender); set(screen, "textViewError", new TextView(screen));
        for (String field : new String[]{"buttonSave", "buttonCamera", "buttonGallery", "buttonCancel"}) {
            set(screen, field, new Button(screen));
        }
        ExecutorService worker = (ExecutorService) get(screen, "faceWorker");
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        worker.execute(() -> {
            started.countDown();
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException failure) { Thread.currentThread().interrupt(); }
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        try {
            invoke(screen, "attemptSave");
            prefs.setServerUrl("https://changed-before-write.example.invalid/api");
        } finally { release.countDown(); }
        worker.shutdown(); assertTrue(worker.awaitTermination(20, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("Original QA", name()); assertTrue(screen.isFinishing());
    }

    private static Object invoke(Object target, String name) throws Exception {
        Method method = AdminDetailActivity.class.getDeclaredMethod(name);
        method.setAccessible(true); return method.invoke(target);
    }
    private static Object get(Object target, String name) throws Exception {
        Field field = AdminDetailActivity.class.getDeclaredField(name);
        field.setAccessible(true); return field.get(target);
    }
    private static void set(Object target, String name, Object value) throws Exception {
        Field field = AdminDetailActivity.class.getDeclaredField(name);
        field.setAccessible(true); field.set(target, value);
    }
}
