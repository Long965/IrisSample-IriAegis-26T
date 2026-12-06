package com.iritech.irissample;

import android.app.AlertDialog;
import android.content.Intent;
import android.database.Cursor;
import android.os.Looper;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.database.face.FaceRepository;
import java.io.BufferedReader;
import java.io.StringReader;
import java.lang.reflect.Method;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class Phase1DataIntegrityRobolectricTest {
    private static final String EMAIL = "phase1@example.invalid";
    private DatabaseHelper db;
    private org.robolectric.android.controller.ActivityController<MockCheckinActivity> controller;

    @Before public void setup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        RuntimeEnvironment.getApplication().deleteDatabase("demo_attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        db.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name,email) VALUES('S1','Original','original@example.invalid')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('S1','QA')");
        db.getWritableDatabase().execSQL("INSERT INTO checkin_history(student_id,subject_id,checkin_date,checkin_time) VALUES('S1','QA','27/11/2026','07:00')");
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        RuntimeEnvironment.getApplication().deleteDatabase("demo_attendance.db");
    }

    private int count(String table) {
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }

    @Test public void withdrawRetainsHistoricalCheckinsAndStudent() {
        assertTrue(db.unenrollStudentFromSubject("S1", "QA"));
        assertEquals(0, count("enrollments"));
        assertEquals(1, count("students"));
        assertEquals(1, count("checkin_history"));
    }

    @Test public void localDeletionCannotRemoveLastSuperAdmin() {
        assertTrue(db.insertSuperAdmin("second-super@example.invalid", "test-password", "Second QA",
                "", "", "", null, ""));
        assertTrue(db.deleteAdmin(db.getAdminIdByEmail("second-super@example.invalid")));
        assertFalse(db.deleteAdmin(db.getAdminIdByEmail(EMAIL)));
        assertEquals(1, count("admin"));
        assertEquals("SUPER_ADMIN", db.getAdminRole(EMAIL));
    }

    @Test public void directLocalMutationsRequireAuthorizedActor() {
        assertTrue(db.insertAdmin("teacher@example.invalid", "test-password", "Teacher",
                null, null, null, null, null, "QA-TEACHER"));
        AccessPolicy.signIn("teacher@example.invalid");
        assertThrows(SecurityException.class, () -> db.deleteAdmin(db.getAdminIdByEmail(EMAIL)));
        assertThrows(SecurityException.class, () -> db.unenrollStudentFromSubject("S1", "QA"));
        assertThrows(SecurityException.class, () -> db.assignInstructor("QA", db.getAdminIdByEmail("teacher@example.invalid")));
        assertThrows(SecurityException.class, () -> db.updateSubjectBySuperAdmin("QA", "Changed", null, null));
        assertFalse(db.updateSubjectByAdmin("QA", db.getAdminIdByEmail(EMAIL), "Changed", null));
        assertEquals(2, count("admin"));
        assertEquals(1, count("enrollments"));
    }

    @Test public void globalRemovalDisablesProfileAndRetainsHistoricalCheckins() throws Exception {
        assertTrue(db.deleteStudent("S1"));
        assertEquals(1, count("students"));
        assertEquals(1, count("checkin_history"));
        assertEquals(1, count("enrollments"));
        try (Cursor active = db.getAllStudents()) { assertEquals(0, active.getCount()); }
        try (Cursor row = db.getReadableDatabase().rawQuery("SELECT deleted_at FROM students WHERE student_id='S1'", null)) {
            assertTrue(row.moveToFirst()); assertFalse(row.isNull(0));
        }
        assertFalse(db.hasFaceEmbedding("S1", "students"));
        for (com.iritech.irissample.sync.model.SyncChange pending : new com.iritech.irissample.sync.data.SQLiteSyncRepository(
                RuntimeEnvironment.getApplication()).getPendingChanges(100)) {
            if ("students".equals(pending.getTableName())) {
                assertEquals("DELETE", pending.getOperation());
                assertFalse(pending.getPayload().has("face_embedding"));
                assertFalse(pending.getPayload().has("photo_base64"));
            }
        }
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try { assertNull(worker.submit(() -> db.verifyCheckinPassword("S1", "unused")).get(20, TimeUnit.SECONDS)); }
        finally { worker.shutdownNow(); }
    }

    @Test public void remoteStudentRemovalRetainsHistory() {
        String uuid;
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT uuid FROM students WHERE student_id='S1'", null)) {
            assertTrue(c.moveToFirst()); uuid = c.getString(0);
        }
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("student_id", "S1");
        com.iritech.irissample.sync.model.SyncChange change = new com.iritech.irissample.sync.model.SyncChange(
                "delete-student", uuid, "students", "DELETE", payload, System.currentTimeMillis() + 10000);
        change.setSeq(1L);
        db.getWritableDatabase().delete("sync_outbox", null, null);
        new com.iritech.irissample.sync.data.SQLiteSyncRepository(RuntimeEnvironment.getApplication())
                .applyPulledChanges(java.util.Collections.singletonList(change), 1);
        assertEquals(1, count("students"));
        assertEquals(1, count("checkin_history"));
        try (Cursor active = db.getAllStudents()) { assertEquals(0, active.getCount()); }
    }

    @Test public void pulledDailyCheckinReconcilesDifferentDeviceUuid() {
        db.getWritableDatabase().delete("sync_outbox", null, null);
        com.google.gson.JsonObject payload = new com.google.gson.JsonObject();
        payload.addProperty("student_id", "S1"); payload.addProperty("subject_id", "QA");
        payload.addProperty("checkin_date", "27/11/2026"); payload.addProperty("checkin_time", "07:00");
        com.iritech.irissample.sync.model.SyncChange change = new com.iritech.irissample.sync.model.SyncChange(
                "server-checkin", "server-checkin-uuid", "checkin_history", "INSERT", payload, System.currentTimeMillis() + 10000);
        change.setSeq(1L);
        new com.iritech.irissample.sync.data.SQLiteSyncRepository(RuntimeEnvironment.getApplication())
                .applyPulledChanges(java.util.Collections.singletonList(change), 1);
        assertEquals(1, count("checkin_history"));
        try (Cursor row = db.getReadableDatabase().rawQuery("SELECT uuid FROM checkin_history", null)) {
            assertTrue(row.moveToFirst()); assertEquals("server-checkin-uuid", row.getString(0));
        }
    }

    @Test public void cacheResetRemovesAdminFaceTemplates() {
        db.getWritableDatabase().execSQL("INSERT INTO face_embeddings(entity_id,user_type,embedding_blob,updated_at) VALUES('old-admin','admin',zeroblob(768),0)");
        db.clearServerCache();
        assertEquals(0, count("face_embeddings"));
    }

    @Test public void remoteAdminDeletionRemovesFaceTemplateEvenWithUuidOnly() {
        String uuid;
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT uuid FROM admin WHERE email=?", new String[]{EMAIL})) {
            assertTrue(c.moveToFirst()); uuid = c.getString(0);
        }
        db.getWritableDatabase().execSQL("INSERT INTO face_embeddings(entity_id,user_type,embedding_blob,updated_at) SELECT admin_id,'admins',zeroblob(768),0 FROM admin WHERE email=?", new Object[]{EMAIL});
        com.iritech.irissample.sync.model.SyncChange change = new com.iritech.irissample.sync.model.SyncChange(
                "delete-admin", uuid, "admin", "DELETE", new com.google.gson.JsonObject(), System.currentTimeMillis() + 10000);
        change.setSeq(1L);
        db.getWritableDatabase().delete("sync_outbox", null, null);
        new com.iritech.irissample.sync.data.SQLiteSyncRepository(RuntimeEnvironment.getApplication())
                .applyPulledChanges(java.util.Collections.singletonList(change), 1);
        assertEquals(0, count("admin"));
        assertEquals(0, count("face_embeddings"));
    }

    @Test public void oneImportPassEnrollsExistingStudentWithoutOverwritingProfile() throws Exception {
        assertTrue(db.unenrollStudentFromSubject("S1", "QA"));
        ExecutorService worker = Executors.newSingleThreadExecutor();
        try {
            worker.submit(() -> {
                try {
                    StudentCsvParser.Result parsed = StudentCsvParser.parse(new BufferedReader(new StringReader(
                            "student_id,full_name,email\nS1,Untrusted replacement,new@example.invalid\n")));
                    StudentImport.Result result = StudentImport.save(parsed,
                            FaceRepository.getInstance(RuntimeEnvironment.getApplication()), "QA", () -> true);
                    assertEquals(1, result.existing);
                    assertEquals(0, result.added);
                } catch (java.io.IOException error) { throw new RuntimeException(error); }
            }).get(60, TimeUnit.SECONDS);
        } finally { worker.shutdownNow(); }
        assertEquals(1, count("enrollments"));
        try (Cursor c = db.getReadableDatabase().rawQuery("SELECT full_name,email FROM students WHERE student_id='S1'", null)) {
            assertTrue(c.moveToFirst()); assertEquals("Original", c.getString(0));
            assertEquals("original@example.invalid", c.getString(1));
        }
    }

    @Test public void demoNeverWritesOfficialCheckinsOrOutbox() throws Exception {
        int beforeOutbox = count("sync_outbox");
        controller = Robolectric.buildActivity(MockCheckinActivity.class,
                new Intent().putExtra("USER_EMAIL", EMAIL)).setup();
        AlertDialog confirmation = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        confirmation.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        Method checkin = MockCheckinActivity.class.getDeclaredMethod("checkinStudent", String.class, String.class);
        checkin.setAccessible(true); checkin.invoke(controller.get(), "S1", "Original");
        assertEquals(1, count("checkin_history"));
        assertEquals(beforeOutbox, count("sync_outbox"));
    }
}
