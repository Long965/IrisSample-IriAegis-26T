package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.os.Looper;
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
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.*;
import static org.junit.Assert.*;

/** Real SQLite/Room save with synthetic file/vector; only post-commit services are mocked. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34, shadows = {AdminDetailSaveRobolectricTest.Scheduler.class,
        AdminDetailSaveRobolectricTest.Mail.class})
public class AdminDetailSaveRobolectricTest {
    private static final String SUPER = "save-super@example.invalid", TEACHER = "save-teacher@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private AdminDetailActivity screen;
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
    @Implements(EmailService.class) public static class Mail {
        static boolean fail;
        static int calls;
        @Implementation protected static void sendAccountNotification(Context context, String event,
                String recipient, String name, String details) {
            calls++;
            if (fail) throw new IllegalStateException("synthetic notification failure");
        }
    }

    @Before public void setup() throws Exception {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase(FaceDatabase.DATABASE_NAME); AccessPolicy.signOut();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        Scheduler.fail = false; Scheduler.calls = 0; Mail.fail = false; Mail.calls = 0;
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Original QA", "", "", "", null, "", "SAVE-QA"));
        screen = Robolectric.buildActivity(AdminDetailActivity.class, new Intent(context, AdminDetailActivity.class)
                .putExtra("SUPER_ADMIN_EMAIL", SUPER).putExtra("TARGET_ADMIN_EMAIL", TEACHER)).get();
        set("dbHelper", db); set("currentSuperAdminEmail", SUPER); set("targetAdminEmail", TEACHER);
        set("screenIdentity", ExistingStudentEnrollmentRepository.identity(context));
        for (String field : new String[]{"editTextEmail", "editTextPassword", "editTextConfirmPassword",
                "editTextFullName", "editTextDob", "editTextPhone", "editTextDescription"}) {
            EditText input = new EditText(screen);
            input.setText(field.equals("editTextEmail") ? TEACHER : field.equals("editTextFullName") ? "Updated QA" : "");
            set(field, input);
        }
        for (String field : new String[]{"buttonSave", "buttonCamera", "buttonGallery", "buttonCancel"}) set(field, new Button(screen));
        for (String field : new String[]{"textViewRole", "textViewEmployeeCode", "textViewError"}) set(field, new TextView(screen));
        for (String field : new String[]{"layoutViewButtons", "layoutActionButtons", "layoutPasswordSection", "layoutAvatarButtons"}) set(field, new LinearLayout(screen));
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
        save(); assertSaved(); assertEquals(1, Scheduler.calls); assertEquals(1, Mail.calls);
    }

    @Test public void notificationFailureStillCompletesCommittedSave() throws Exception {
        Mail.fail = true;
        save(); assertSaved(); assertEquals(1, Mail.calls);
    }

    @Test public void schedulerFailureStillCompletesCommittedDeletion() throws Exception {
        Scheduler.fail = true;
        deleteAndAssertCompleted();
        assertEquals(1, Scheduler.calls); assertEquals(1, Mail.calls);
    }

    @Test public void notificationFailureStillCompletesCommittedDeletion() throws Exception {
        Mail.fail = true;
        deleteAndAssertCompleted();
        assertEquals(1, Scheduler.calls); assertEquals(1, Mail.calls);
    }

    private void deleteAndAssertCompleted() throws Exception {
        Method delete = AdminDetailActivity.class.getDeclaredMethod("performDelete");
        delete.setAccessible(true); delete.invoke(screen);
        assertNull(db.getAdminIdByEmail(TEACHER));
        assertNotNull(db.getAdminIdByEmail(SUPER));
        assertTrue(screen.isFinishing());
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
        assertEquals(0, Scheduler.calls); assertEquals(0, Mail.calls);
        assertFalse((Boolean) get("faceBusy"));
        assertEquals(android.view.View.VISIBLE, ((TextView) get("textViewError")).getVisibility());
    }

    private void save() throws Exception {
        Method save = AdminDetailActivity.class.getDeclaredMethod("attemptSave"); save.setAccessible(true); save.invoke(screen);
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
        Field field = AdminDetailActivity.class.getDeclaredField(name); field.setAccessible(true); return field.get(screen);
    }
    private void set(String name, Object value) throws Exception {
        Field field = AdminDetailActivity.class.getDeclaredField(name); field.setAccessible(true); field.set(screen, value);
    }
}
