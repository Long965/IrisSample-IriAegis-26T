package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.os.Looper;
import android.os.Bundle;
import android.widget.*;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceSimilarityCalculator;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Real SQLite/Room save with synthetic file/vector; only post-commit scheduling is mocked. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = ProfileSaveRobolectricTest.Scheduler.class)
public class ProfileSaveRobolectricTest {
    private static final String SUPER = "save-super@example.invalid", TEACHER = "save-teacher@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private ProfileActivity screen;
    private ExecutorService worker;
    private File staged;

    @Implements(SyncWorkScheduler.class) public static class Scheduler {
        static boolean fail;
        static int calls;
        @Implementation protected static void triggerSyncIfServerMode(Context context) {
            calls++;
            if (fail) throw new IllegalStateException("synthetic scheduler failure");
        }
    }
    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase(FaceDatabase.DATABASE_NAME); AccessPolicy.signOut();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        Scheduler.fail = false; Scheduler.calls = 0;
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Original QA", "", "", "", null, "", "SAVE-QA"));
        AccessPolicy.signIn(TEACHER);
        screen = Robolectric.buildActivity(ProfileActivity.class, new Intent(context, ProfileActivity.class)
                .putExtra("USER_EMAIL", TEACHER)).get();
        set("dbHelper", db); set("currentUserEmail", TEACHER); set("currentUserRole", "ADMIN");
        set("screenIdentity", ExistingStudentEnrollmentRepository.identity(context));
        for (String field : new String[]{"editTextEmail", "editTextPassword", "editTextConfirmPassword",
                "editTextFullName", "editTextDob", "editTextPhone", "editTextDescription"}) {
            EditText input = new EditText(screen);
            input.setText(field.equals("editTextEmail") ? TEACHER : field.equals("editTextFullName") ? "Updated QA" : "");
            set(field, input);
        }
        for (String field : new String[]{"buttonSave", "buttonCamera", "buttonGallery", "buttonCancel", "buttonEdit", "buttonEnrollIris"}) set(field, new Button(screen));
        for (String field : new String[]{"textViewRole", "textViewEmployeeCode", "textViewError", "textViewIrisStatus"}) set(field, new TextView(screen));
        for (String field : new String[]{"layoutActionButtons", "layoutPasswordSection", "layoutAvatarButtons"}) set(field, new LinearLayout(screen));
        set("imageViewAvatar", new ImageView(screen));
        Spinner gender = new Spinner(screen);
        gender.setAdapter(new ArrayAdapter<>(screen, android.R.layout.simple_spinner_item, new String[]{"Nam"}));
        set("spinnerGender", gender);
        staged = File.createTempFile("temp_avatar_", ".jpg", FacePhotoFiles.directory(context, "admins"));
        Files.write(staged.toPath(), new byte[]{1, 2, 3, 4});
        set("photoPath", staged.getAbsolutePath());
        float[] synthetic = new float[com.iritech.irissample.database.face.Mbf512SimilarityCalculator.VECTOR_DIMENSION]; synthetic[0] = 1;
        set("pendingFaceEmbedding", synthetic);
        worker = (ExecutorService) get("faceWorker");
    }

    @After public void cleanup() throws Exception {
        if (worker != null) { worker.shutdown(); assertTrue(worker.awaitTermination(30, TimeUnit.SECONDS)); }
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase(FaceDatabase.DATABASE_NAME);
        File[] files = FacePhotoFiles.directory(context, "admins").listFiles();
        if (files != null) for (File file : files) file.delete();
    }

    @Test public void schedulerFailureKeepsCommittedAvatarAndShowsSuccessfulSave() throws Exception {
        Scheduler.fail = true;
        save(); assertSaved(); assertEquals(1, Scheduler.calls);
    }

    @Test public void databaseFailureRemovesPreparedCopyButKeepsStagedPhotoForRetry() throws Exception {
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_save_failure BEFORE UPDATE ON admin BEGIN SELECT RAISE(ABORT,'synthetic save failure'); END");
        save();
        try (Cursor row = db.getAdminByEmail(TEACHER)) {
            assertTrue(row.moveToFirst());
            assertEquals("Original QA", row.getString(row.getColumnIndexOrThrow("full_name")));
            assertTrue(row.isNull(row.getColumnIndexOrThrow("photo_path")));
        }
        assertTrue(staged.isFile());
        assertEquals(1, FacePhotoFiles.directory(context, "admins").listFiles().length);
        assertEquals(0, Scheduler.calls);
        assertFalse((Boolean) get("faceBusy"));
        assertEquals(android.view.View.VISIBLE, ((TextView) get("textViewError")).getVisibility());
    }

    @Test public void sameEmailOnAnotherServerCannotSaveOldForm() throws Exception {
        new AndroidSyncPrefs(context).setServerUrl("https://other.example.invalid/api");
        save(); assertOriginal(); assertTrue(screen.isFinishing());
    }

    @Test public void firstLoginMarkerExceptionKeepsCommittedProfileAndReportsIncompleteSetup() throws Exception {
        firstLoginMarkerFailure("RAISE(ABORT,'synthetic marker failure')");
    }

    @Test public void firstLoginMarkerZeroRowsDoesNotClaimCompletedSetup() throws Exception {
        firstLoginMarkerFailure("RAISE(IGNORE)");
    }

    private void firstLoginMarkerFailure(String failure) throws Exception {
        set("isFirstLogin", true);
        set("validationHelper", new PasswordValidationHelper(db));
        ((EditText) get("editTextPassword")).setText("replacement-test-password");
        ((EditText) get("editTextConfirmPassword")).setText("replacement-test-password");
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_marker_failure BEFORE UPDATE ON admin "
                + "WHEN NEW.is_first_login=0 BEGIN SELECT " + failure + "; END");
        save();
        try (Cursor row = db.getAdminByEmail(TEACHER)) {
            assertTrue(row.moveToFirst());
            assertEquals("Updated QA", row.getString(row.getColumnIndexOrThrow("full_name")));
            assertTrue(new File(row.getString(row.getColumnIndexOrThrow("photo_path"))).isFile());
        }
        assertTrue(db.isFirstLogin(TEACHER));
        assertTrue((Boolean) get("isFirstLogin"));
        assertFalse((Boolean) get("faceBusy"));
        assertEquals(android.view.View.VISIBLE, ((TextView) get("textViewError")).getVisibility());
        assertTrue(((TextView) get("textViewError")).getText().toString().contains("thiết lập"));
    }

    @Test public void anotherPrincipalCannotUseOldAuthenticationCallback() throws Exception {
        AccessPolicy.signIn(SUPER);
        save(); assertOriginal(); assertTrue(screen.isFinishing());
    }

    @Test public void changedScopeCannotOpenGalleryOrRetainDisplayedProfile() throws Exception {
        new AndroidSyncPrefs(context).setScopeSignature("another-scope");
        invoke("openGallery");
        assertTrue(screen.isFinishing());
        assertNull(Shadows.shadowOf(screen).getNextStartedActivity());
        assertEquals("", ((EditText) get("editTextFullName")).getText().toString());
        assertNull(get("pendingFaceEmbedding")); assertFalse(staged.exists());
    }

    @Test public void deniedCameraResultCannotReplacePendingPhoto() throws Exception {
        AccessPolicy.signOut();
        screen.onActivityResult(200, android.app.Activity.RESULT_OK, new Intent()
                .putExtra(FaceCaptureActivity.RESULT_PHOTO_PATH, staged.getAbsolutePath())
                .putExtra(FaceCaptureActivity.RESULT_FACE_EMBEDDING, (float[]) get("pendingFaceEmbedding")));
        assertTrue(screen.isFinishing()); assertNull(get("pendingFaceEmbedding"));
        assertFalse(staged.exists());
    }

    @Test public void queuedSaveRechecksScopeBeforeWriting() throws Exception {
        CountDownLatch started = new CountDownLatch(1), release = new CountDownLatch(1);
        worker.execute(() -> {
            started.countDown();
            try { release.await(10, TimeUnit.SECONDS); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        });
        assertTrue(started.await(5, TimeUnit.SECONDS));
        try {
            invoke("attemptSave");
            new AndroidSyncPrefs(context).setServerAccountId("changed-account");
        } finally { release.countDown(); }
        drainWorker(); assertOriginal(); assertTrue(screen.isFinishing());
    }

    @Test public void postedResultCannotUpdateOldScreenAfterScopeChange() throws Exception {
        AtomicBoolean delivered = new AtomicBoolean();
        Thread background = new Thread(() -> {
            try {
                Method post = ProfileActivity.class.getDeclaredMethod("postFaceUi", Runnable.class);
                post.setAccessible(true); post.invoke(screen, (Runnable) () -> delivered.set(true));
            } catch (Exception e) { throw new AssertionError(e); }
        });
        background.start(); background.join(5000); assertFalse(background.isAlive());
        new AndroidSyncPrefs(context).setScopeInvalid(true);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertFalse(delivered.get()); assertTrue(screen.isFinishing());
    }

    @Test public void emailRenameCannotSignBackInOverAnotherPrincipal() throws Exception {
        String renamed = "renamed-teacher@example.invalid";
        ((EditText) get("editTextEmail")).setText(renamed);
        invoke("attemptSave");
        worker.shutdown(); assertTrue(worker.awaitTermination(30, TimeUnit.SECONDS));
        AccessPolicy.signIn(SUPER);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(SUPER, AccessPolicy.email()); assertTrue(screen.isFinishing());
        try (Cursor row = db.getAdminByEmail(renamed)) { assertTrue(row.moveToFirst()); }
    }

    @Test public void successfulRenameAdvancesSessionAndOriginalScopeTogether() throws Exception {
        Bundle previousIdentity = ExistingStudentEnrollmentRepository.identity(context);
        String renamed = "renamed-teacher@example.invalid";
        ((EditText) get("editTextEmail")).setText(renamed);
        save();
        assertEquals(renamed, AccessPolicy.email()); assertEquals(renamed, get("currentUserEmail"));
        assertTrue(new ExistingStudentEnrollmentRepository(context, null, (Bundle) get("screenIdentity")).sameIdentity());
        assertFalse(new ExistingStudentEnrollmentRepository(context, null, previousIdentity).sameIdentity());
        assertFalse(screen.isFinishing());
        assertEquals(renamed, context.getSharedPreferences("login_session", Context.MODE_PRIVATE).getString("email", null));
        Bundle renamedIdentity = new Bundle((Bundle) get("screenIdentity"));
        AccessPolicy.signOut();
        AccessPolicy.signIn(renamed);
        assertFalse(new ExistingStudentEnrollmentRepository(context, null, renamedIdentity).sameIdentity());
    }

    @Test public void recreatedScreenCannotAdoptAnotherServerOrMissingIdentity() throws Exception {
        Bundle original = ExistingStudentEnrollmentRepository.identity(context);
        new AndroidSyncPrefs(context).setServerUrl("https://changed.example.invalid/api");
        for (Bundle identity : new Bundle[]{original, null}) {
            Bundle state = new Bundle(); state.putBundle(ProfileActivity.IDENTITY, identity);
            state.putString("profile_email", TEACHER);
            org.robolectric.android.controller.ActivityController<ProfileActivity> controller = Robolectric.buildActivity(
                    ProfileActivity.class, new Intent(context, ProfileActivity.class).putExtra("USER_EMAIL", TEACHER));
            try {
                controller.create(state); assertTrue(controller.get().isFinishing());
            } finally {
                ExecutorService other = (ExecutorService) field(controller.get(), "faceWorker");
                other.shutdown(); assertTrue(other.awaitTermination(30, TimeUnit.SECONDS));
            }
        }
    }

    private void assertOriginal() {
        try (Cursor row = db.getAdminByEmail(TEACHER)) {
            assertTrue(row.moveToFirst());
            assertEquals("Original QA", row.getString(row.getColumnIndexOrThrow("full_name")));
            assertTrue(row.isNull(row.getColumnIndexOrThrow("photo_path")));
        }
        assertEquals(0, Scheduler.calls);
    }
    private void invoke(String name) throws Exception {
        Method method = ProfileActivity.class.getDeclaredMethod(name); method.setAccessible(true); method.invoke(screen);
    }
    private static Object field(Object target, String name) throws Exception {
        Field field = ProfileActivity.class.getDeclaredField(name); field.setAccessible(true); return field.get(target);
    }
    private void drainWorker() throws Exception {
        worker.shutdown(); assertTrue(worker.awaitTermination(30, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void save() throws Exception {
        Method save = ProfileActivity.class.getDeclaredMethod("attemptSave"); save.setAccessible(true); save.invoke(screen);
        worker.shutdown(); assertTrue(worker.awaitTermination(30, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }
    private void assertSaved() throws Exception {
        String path;
        try (Cursor row = db.getAdminByEmail(TEACHER)) {
            assertTrue(row.moveToFirst());
            assertEquals("Updated QA", row.getString(row.getColumnIndexOrThrow("full_name")));
            path = row.getString(row.getColumnIndexOrThrow("photo_path"));
        }
        assertNotNull(path); assertTrue(new File(path).isFile());
        assertArrayEquals(new byte[]{1, 2, 3, 4}, Files.readAllBytes(new File(path).toPath()));
        assertFalse(staged.exists()); assertEquals(path, get("photoPath"));
        assertNull(get("pendingFaceEmbedding")); assertFalse((Boolean) get("faceBusy"));
        assertFalse((Boolean) get("isEditMode")); assertFalse(screen.isFinishing());
        assertEquals(android.view.View.GONE, ((TextView) get("textViewError")).getVisibility());
    }
    private Object get(String name) throws Exception {
        Field field = ProfileActivity.class.getDeclaredField(name); field.setAccessible(true); return field.get(screen);
    }
    private void set(String name, Object value) throws Exception {
        Field field = ProfileActivity.class.getDeclaredField(name); field.setAccessible(true); field.set(screen, value);
    }
}
