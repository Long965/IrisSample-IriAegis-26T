package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.widget.EditText;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.File;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AdminDeletionRobolectricTest {
    private static final String SUPER = "super-delete@example.invalid";
    private static final String TEACHER = "teacher-delete@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private String superId, teacherId;
    private File face, avatar;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Teacher QA", "", "", "", null, "", "QA-DELETE"));
        superId = db.getAdminIdByEmail(SUPER); teacherId = db.getAdminIdByEmail(TEACHER);
        db.createSubject("QA", "QA subject", null, superId, teacherId);
    }

    @After public void cleanup() {
        if (face != null) face.delete();
        if (avatar != null) avatar.delete();
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }

    @Test public void failedDetailDeletionKeepsPhotoFilesAndAssignment() throws Exception {
        AdminDetailActivity screen = Robolectric.buildActivity(AdminDetailActivity.class).get();
        DatabaseHelper failing = new DatabaseHelper(context) {
            @Override public boolean deleteAdmin(String id) { return false; }
        };
        try {
            field(screen, "dbHelper", failing);
            field(screen, "screenIdentity", ExistingStudentEnrollmentRepository.identity(context));
            field(screen, "currentSuperAdminEmail", SUPER); field(screen, "targetAdminEmail", TEACHER);
            EditText name = new EditText(screen); name.setText("Teacher QA"); field(screen, "editTextFullName", name);
            File dir = new File(screen.getExternalFilesDir(null), FaceCaptureActivity.FOLDER_ADMINS);
            assertTrue(dir.isDirectory() || dir.mkdirs());
            face = new File(dir, "face_" + teacherId + ".jpg");
            avatar = new File(dir, "avatar_" + teacherId + ".jpg");
            byte[] synthetic = {1, 2, 3}; // synthetic bytes; no face image or biometric data
            Files.write(face.toPath(), synthetic); Files.write(avatar.toPath(), synthetic);
            Method delete = AdminDetailActivity.class.getDeclaredMethod("performDelete");
            delete.setAccessible(true); delete.invoke(screen);
            assertArrayEquals(synthetic, Files.readAllBytes(face.toPath()));
            assertArrayEquals(synthetic, Files.readAllBytes(avatar.toPath()));
            assertEquals(teacherId, db.getAdminIdByEmail(TEACHER));
            assertEquals(teacherId, instructor()); assertFalse(screen.isFinishing());
        } finally { failing.close(); }
    }

    @Test public void lastSuperCannotBeDeletedAndItsAssignmentRemains() {
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=? WHERE subject_id='QA'", new Object[]{superId});
        assertFalse(db.deleteAdmin(superId));
        assertEquals(1, superCount()); assertEquals(superId, instructor());
        assertEquals(superId, db.getAdminIdByEmail(SUPER));
    }

    @Test public void concurrentSuperDeletionsLeaveExactlyOneSuper() throws Exception {
        String other = "other-super-delete@example.invalid";
        assertTrue(db.insertSuperAdmin(other, "test-only-password", "Other QA", "", "", "", null, ""));
        String otherId = db.getAdminIdByEmail(other);
        ExecutorService workers = Executors.newFixedThreadPool(2);
        CyclicBarrier start = new CyclicBarrier(2);
        try {
            Future<Boolean> a = workers.submit(() -> deleteAfter(start, superId));
            Future<Boolean> b = workers.submit(() -> deleteAfter(start, otherId));
            int successes = (a.get(20, TimeUnit.SECONDS) ? 1 : 0) + (b.get(20, TimeUnit.SECONDS) ? 1 : 0);
            assertEquals(1, successes); assertEquals(1, superCount());
        } finally { workers.shutdownNow(); }
    }

    @Test public void teacherCannotDeleteAccounts() {
        AccessPolicy.signIn(TEACHER);
        assertThrows(SecurityException.class, () -> db.deleteAdmin(superId));
        assertThrows(SecurityException.class, () -> db.deleteAdmin(teacherId));
        assertEquals(1, superCount()); assertEquals(teacherId, instructor());
    }

    @Test public void databaseFailureRollsBackAssignmentAndAccountDeletion() {
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_reject_delete BEFORE DELETE ON admin BEGIN SELECT RAISE(ABORT, 'synthetic refusal'); END");
        assertThrows(android.database.sqlite.SQLiteException.class, () -> db.deleteAdmin(teacherId));
        assertEquals(teacherId, db.getAdminIdByEmail(TEACHER));
        assertEquals(teacherId, instructor());
    }

    @Test public void successfulTeacherDeletionUnassignsCourse() {
        assertTrue(db.deleteAdmin(teacherId));
        assertNull(db.getAdminIdByEmail(TEACHER)); assertNull(instructor());
        assertEquals(1, superCount());
    }

    private boolean deleteAfter(CyclicBarrier start, String id) throws Exception {
        start.await(10, TimeUnit.SECONDS);
        try { return db.deleteAdmin(id); } catch (SecurityException deniedAfterActorDeleted) { return false; }
    }
    private int superCount() {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM admin WHERE role='SUPER_ADMIN'", null)) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }
    private String instructor() {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT instructor_id FROM subjects WHERE subject_id='QA'", null)) {
            assertTrue(c.moveToFirst()); return c.getString(0);
        }
    }
    private static void field(Object target, String name, Object value) throws Exception {
        Field f = AdminDetailActivity.class.getDeclaredField(name); f.setAccessible(true); f.set(target, value);
    }
}
