package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceEmbeddingConverter;
import com.iritech.irissample.database.face.FaceRepository;
import java.util.Arrays;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

/** Synthetic Room/SQLite transactions; no camera, inference or device. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FaceMutationAuditRobolectricTest {
    private static final String EMAIL = "face-audit@example.invalid";
    private Context context;
    private DatabaseHelper legacy;
    private FaceDatabase room;
    private FaceRepository faces;
    private ExecutorService worker;
    private String adminId;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        legacy = DatabaseHelper.getInstance(context);
        assertTrue(legacy.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        adminId = legacy.getAdminIdByEmail(EMAIL);
        legacy.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('QA_FACE','QA')");
        room = FaceDatabase.getInstance(context);
        faces = FaceRepository.getInstance(context);
        worker = Executors.newSingleThreadExecutor();
    }

    @After public void cleanup() {
        worker.shutdownNow(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private void run(Runnable task) throws Exception {
        try { worker.submit(task).get(30, TimeUnit.SECONDS); }
        catch (ExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException) throw (RuntimeException) failed.getCause();
            if (failed.getCause() instanceof Error) throw (Error) failed.getCause();
            throw new AssertionError(failed.getCause());
        }
    }
    private float[] vector() {
        float[] value = new float[FaceEmbeddingConverter.EXPECTED_EMBEDDING_SIZE];
        Arrays.fill(value, .1f); value[0] = .5f; return value;
    }
    private String id(String type) { return "students".equals(type) ? "QA_FACE" : adminId; }
    private void save(String type) { assertTrue(faces.saveFaceEmbedding(id(type), type, "QA", null, vector())); }
    private int events(String action) {
        try (Cursor c = legacy.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM local_mutation_events WHERE action=?", new String[]{action})) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }
    private String action(String type, String verb) {
        return ("students".equals(type) ? "STUDENT" : "ADMIN") + "_FACE_" + verb;
    }
    private void deny(String action) {
        legacy.getWritableDatabase().execSQL("CREATE TRIGGER deny_face_audit BEFORE INSERT ON local_mutation_events "
                + "WHEN NEW.action='" + action + "' BEGIN SELECT RAISE(ABORT,'Synthetic unavailable'); END");
    }
    private void allow() { legacy.getWritableDatabase().execSQL("DROP TRIGGER deny_face_audit"); }
    private void expectFailure(Runnable task) throws Exception {
        try { run(task); fail("Expected transaction failure"); }
        catch (android.database.sqlite.SQLiteException expected) { }
    }

    @Test public void faceSaveRecordsActorOwnerTypeTimeAndScope() throws Exception {
        for (String type : new String[]{"students", "admins"}) {
            run(() -> save(type));
            try (Cursor c = legacy.getReadableDatabase().rawQuery(
                    "SELECT actor_id,target_id,occurred_at,scope,result,subject_id FROM local_mutation_events WHERE action=?",
                    new String[]{action(type, "SAVE")})) {
                assertTrue(c.moveToFirst()); assertEquals(adminId, c.getString(0));
                assertEquals(id(type), c.getString(1)); assertTrue(c.getLong(2) > 0);
                assertEquals("LOCAL_DEVICE", c.getString(3)); assertEquals("SUCCESS", c.getString(4));
                assertTrue(c.isNull(5)); assertFalse(c.moveToNext());
            }
        }
    }

    @Test public void saveAuditFailureRollsBackBothOwnerTypes() throws Exception {
        for (String type : new String[]{"students", "admins"}) {
            deny(action(type, "SAVE")); expectFailure(() -> save(type)); allow();
            run(() -> assertNull(faces.getEmbedding(id(type), type)));
            assertEquals(0, events(action(type, "SAVE")));
        }
    }

    @Test public void deletionRecordsExactlyOnceAndAbsentFaceIsNoOp() throws Exception {
        for (String type : new String[]{"students", "admins"}) {
            run(() -> { save(type); faces.deleteFaceEmbedding(id(type), type); faces.deleteFaceEmbedding(id(type), type); });
            assertEquals(1, events(action(type, "DELETE")));
            run(() -> assertNull(faces.getEmbedding(id(type), type)));
        }
    }

    @Test public void deleteAuditFailurePreservesBothOwnerTypes() throws Exception {
        for (String type : new String[]{"students", "admins"}) {
            run(() -> save(type)); deny(action(type, "DELETE"));
            expectFailure(() -> faces.deleteFaceEmbedding(id(type), type)); allow();
            run(() -> assertArrayEquals(vector(), faces.getEmbedding(id(type), type), 0f));
            assertEquals(0, events(action(type, "DELETE")));
        }
    }

    @Test public void studentFormRegistrationRecordsFaceAlongsideProfileAndEnrollment() throws Exception {
        legacy.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        run(() -> assertFalse(faces.saveStudent(new StudentEntity("QA_NEW", "QA New", "", "", null, "", vector()),
                "QA", false, true).isDuplicate()));
        assertEquals(1, events("STUDENT_FACE_SAVE")); assertEquals(1, events("STUDENT_CREATE"));
        assertEquals(1, events("STUDENT_ENROLL"));
    }

    @Test public void studentFormAuditFailureRollsBackProfileAndEnrollment() throws Exception {
        legacy.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        deny("STUDENT_FACE_SAVE");
        expectFailure(() -> faces.saveStudent(new StudentEntity("QA_NEW", "QA New", "", "", null, "", vector()),
                "QA", false, true));
        run(() -> assertNull(faces.students().getById("QA_NEW")));
        assertEquals(0, events("STUDENT_CREATE")); assertEquals(0, events("STUDENT_ENROLL"));
    }

    @Test public void profileRenameAndFaceKeepOriginalActor() throws Exception {
        run(() -> assertFalse(faces.updateAdmin(EMAIL, "renamed@example.invalid", "", "QA Renamed",
                "", "", "", null, "", vector()).isDuplicate()));
        assertEquals(adminId, legacy.getAdminIdByEmail("renamed@example.invalid"));
        assertEquals(1, events("ADMIN_UPDATE")); assertEquals(1, events("ADMIN_FACE_SAVE"));
        try (Cursor c = legacy.getReadableDatabase().rawQuery("SELECT DISTINCT actor_id FROM local_mutation_events", null)) {
            assertTrue(c.moveToFirst()); assertEquals(adminId, c.getString(0)); assertFalse(c.moveToNext());
        }
    }

    @Test public void profileAuditFailureRollsBackRenameAndFace() throws Exception {
        deny("ADMIN_UPDATE");
        expectFailure(() -> faces.updateAdmin(EMAIL, "renamed@example.invalid", "", "QA Renamed",
                "", "", "", null, "", vector()));
        assertEquals(adminId, legacy.getAdminIdByEmail(EMAIL));
        run(() -> assertNull(faces.getEmbedding(adminId, "admins")));
        assertEquals(0, events("ADMIN_FACE_SAVE"));
    }

    @Test public void faceAuditFailureRollsBackProfileRenameToo() throws Exception {
        deny("ADMIN_FACE_SAVE");
        expectFailure(() -> faces.updateAdmin(EMAIL, "renamed@example.invalid", "", "QA Renamed",
                "", "", "", null, "", vector()));
        assertEquals(adminId, legacy.getAdminIdByEmail(EMAIL)); assertEquals(0, events("ADMIN_UPDATE"));
    }
}
