package com.iritech.irissample;

import android.database.Cursor;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceRepository;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class RepositoryAccessRobolectricTest {
    private DatabaseHelper db;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    @Before public void setup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin("super@example.invalid", "test-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("teacher@example.invalid", "test-password", "Teacher", "", "", "", null, "", "GV-QA"));
        String teacher = db.getAdminIdByEmail("teacher@example.invalid");
        db.createSubject("OWN", "Own", null, teacher, teacher);
        db.createSubject("OTHER", "Other", null, db.getAdminIdByEmail("super@example.invalid"), null);
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('S1','Original')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','OTHER')");
    }
    @After public void cleanup() {
        worker.shutdownNow(); AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }
    private StudentEntity input(String id) { return new StudentEntity(id, "Changed", "qa@example.invalid", "", null, "", null); }
    private void background(Runnable action) throws Exception { worker.submit(action).get(30, TimeUnit.SECONDS); }
    @Test public void signedOutCallsCannotWriteProfilesEnrollmentsOrCreateAccounts() throws Exception {
        AccessPolicy.signOut();
        assertThrows(SecurityException.class, () -> db.insertSuperAdmin("intruder@example.invalid", "password", "X", "", "", "", null, ""));
        assertThrows(SecurityException.class, () -> db.insertAdmin("new@example.invalid", "password", "X", "", "", "", null, "", "NEW"));
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(RuntimeEnvironment.getApplication());
            assertThrows(SecurityException.class, () -> repo.students().saveWithPassword(input("NEW"), null, false, false));
            assertThrows(SecurityException.class, () -> repo.students().enrollExisting("S1", "OWN"));
            assertThrows(SecurityException.class, () -> repo.updateAdmin("super@example.invalid", "changed@example.invalid", null,
                    "Changed", "", "", "", null, "", null));
            assertNull(repo.students().getById("NEW"));
        });
    }
    @Test public void roomWriterWaitsForMaintenanceThenRechecksSession() throws Exception {
        FaceRepository repo = worker.submit(() -> FaceRepository.getInstance(RuntimeEnvironment.getApplication())).get(20, TimeUnit.SECONDS);
        CountDownLatch entered = new CountDownLatch(1);
        Future<?> operation;
        synchronized (DatabaseWriteLock.class) {
            operation = worker.submit(() -> {
                entered.countDown();
                assertThrows(SecurityException.class, () -> repo.students().saveWithPassword(input("NEW"), null, false, false));
            });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> operation.get(150, TimeUnit.MILLISECONDS));
            AccessPolicy.signOut();
        }
        operation.get(20, TimeUnit.SECONDS);
        try (Cursor row = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM students WHERE student_id='NEW'", null)) {
            assertTrue(row.moveToFirst()); assertEquals(0, row.getInt(0));
        }
    }
    @Test public void capturedIdentityRejectsRenewedSessionAndMissingGeneration() {
        android.content.Context app = RuntimeEnvironment.getApplication();
        android.os.Bundle captured = ExistingStudentEnrollmentRepository.identity(app);
        ExistingStudentEnrollmentRepository repository = new ExistingStudentEnrollmentRepository(app, "OWN", captured);
        assertTrue(repository.sameIdentity());
        new com.iritech.irissample.sync.data.AndroidSyncPrefs(app).clearAuthSession();
        assertEquals(captured.getString("email"), AccessPolicy.email());
        assertFalse(repository.sameIdentity());
        android.os.Bundle fresh = ExistingStudentEnrollmentRepository.identity(app);
        assertTrue(new ExistingStudentEnrollmentRepository(app, "OWN", fresh).sameIdentity());
        fresh.remove("generation");
        assertFalse(new ExistingStudentEnrollmentRepository(app, "OWN", fresh).sameIdentity());
    }
    @Test public void databaseLookupDoesNotWaitForNetworkSyncMonitor() throws Exception {
        synchronized (com.iritech.irissample.sync.worker.SyncWorkScheduler.class) {
            assertSame(db, worker.submit(() -> DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()))
                    .get(500, TimeUnit.MILLISECONDS));
        }
    }
    @Test public void signOutWaitsForActiveDatabaseWrite() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        Future<?> transition;
        synchronized (DatabaseWriteLock.class) {
            transition = worker.submit(() -> { entered.countDown(); AccessPolicy.signOut(); });
            assertTrue(entered.await(5, TimeUnit.SECONDS));
            assertThrows(TimeoutException.class, () -> transition.get(150, TimeUnit.MILLISECONDS));
            assertEquals("super@example.invalid", AccessPolicy.email());
        }
        transition.get(20, TimeUnit.SECONDS);
        assertNull(AccessPolicy.email());
    }
    @Test public void irisPlaceholderDoesNotOfferAWriteToEnrollmentMetadata() throws Exception {
        ProfileActivity activity = Robolectric.buildActivity(ProfileActivity.class).get();
        // Initialize the original screen identity without starting unrelated camera/ML workers.
        String[] fields = {"dbHelper", "currentUserEmail", "screenIdentity"};
        Object[] values = {db, AccessPolicy.email(),
                ExistingStudentEnrollmentRepository.identity(RuntimeEnvironment.getApplication())};
        for (int i = 0; i < fields.length; i++) {
            java.lang.reflect.Field field = ProfileActivity.class.getDeclaredField(fields[i]);
            field.setAccessible(true);
            field.set(activity, values[i]);
        }
        java.lang.reflect.Method enroll = ProfileActivity.class.getDeclaredMethod("enrollIrisForCurrentUser");
        enroll.setAccessible(true); enroll.invoke(activity);
        android.app.AlertDialog dialog = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        assertNotNull(dialog);
        android.widget.Button secondary = dialog.getButton(android.app.AlertDialog.BUTTON_NEGATIVE);
        assertTrue(secondary == null || secondary.getVisibility() != android.view.View.VISIBLE);
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        assertFalse(db.hasAdminEnrolledIris("super@example.invalid"));
    }
    @Test public void teacherScopeIsEnforcedByRepositoriesAndDatabaseMethods() throws Exception {
        AccessPolicy.signIn("teacher@example.invalid");
        assertThrows(SecurityException.class, () -> db.updateAdmin("super@example.invalid", "replacement", "Changed", "", "", "", null, ""));
        assertThrows(SecurityException.class, () -> db.createSubject("STEAL", "Steal", null,
                db.getAdminIdByEmail("super@example.invalid"), db.getAdminIdByEmail("teacher@example.invalid")));
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(RuntimeEnvironment.getApplication());
            assertThrows(SecurityException.class, () -> repo.students().saveWithPassword(input("S1"), "OWN", true, false));
            assertThrows(SecurityException.class, () -> repo.students().enrollExisting("S1", "OTHER"));
            repo.students().enrollExisting("S1", "OWN");
            assertEquals("Original", repo.students().getById("S1").fullName);
            repo.students().saveWithPassword(input("NEW"), "OWN", false, false);
            assertNotNull(repo.students().getById("NEW"));
        });
    }
    @Test public void repositoryRechecksAssignmentAndBiometricOwner() throws Exception {
        AccessPolicy.signIn("teacher@example.invalid");
        background(() -> {
            FaceRepository repo = FaceRepository.getInstance(RuntimeEnvironment.getApplication());
            float[] vector = new float[192]; vector[0] = 1;
            assertThrows(SecurityException.class, () -> repo.saveFaceEmbedding("S1", "students", "X", null, vector));
            assertThrows(SecurityException.class, () -> repo.deleteFaceEmbedding(db.getAdminIdByEmail("super@example.invalid"), "admins"));
            db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=NULL WHERE subject_id='OWN'");
            assertThrows(SecurityException.class, () -> repo.students().saveWithPassword(input("NEW"), "OWN", false, false));
        });
    }
}
