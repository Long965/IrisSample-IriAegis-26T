package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SubjectMutationAuditRobolectricTest {
    private static final String OWNER = "owner@example.invalid";
    private static final String TEACHER = "teacher@example.invalid";
    private Context context;
    private DatabaseHelper helper;
    private SQLiteDatabase db;
    private String ownerId, teacherId;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(OWNER, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(OWNER);
        assertTrue(helper.insertAdmin(TEACHER, "test-only-password", "QA", "", "", "", null, "", "QA"));
        ownerId = helper.getAdminIdByEmail(OWNER); teacherId = helper.getAdminIdByEmail(TEACHER);
        db = helper.getWritableDatabase();
    }
    @After public void cleanup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
    }
    private void create() { assertTrue(helper.createSubject("QA", "Original", "T2", ownerId, teacherId) > 0); }
    private int events(String action) {
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM local_mutation_events WHERE action=?", new String[]{action})) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }
    private String value(String column) {
        try (Cursor c = helper.getSubjectById("QA")) {
            assertTrue(c.moveToFirst()); return c.getString(c.getColumnIndexOrThrow(column));
        }
    }
    private void denyAudit() {
        db.execSQL("CREATE TRIGGER qa_deny_event BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'QA audit unavailable'); END");
    }
    private void expectRollback(Runnable operation) {
        try { operation.run(); fail("Audit failure must abort mutation"); }
        catch (android.database.SQLException expected) { }
    }
    @Test public void creationRecordsActorAndSubjectWithoutFieldPayload() {
        create();
        try (Cursor c = db.rawQuery("SELECT actor_id,target_id,subject_id,result FROM local_mutation_events WHERE action='SUBJECT_CREATE'", null)) {
            assertTrue(c.moveToFirst()); assertEquals(ownerId, c.getString(0));
            assertEquals("QA", c.getString(1)); assertEquals("QA", c.getString(2));
            assertEquals("SUCCESS", c.getString(3)); assertFalse(c.moveToNext());
        }
    }
    @Test public void createRollsBackOnAuditFailure() {
        denyAudit(); expectRollback(this::create);
        try (Cursor c = helper.getSubjectById("QA")) { assertFalse(c.moveToFirst()); }
    }
    @Test public void superEditRollsBackOnAuditFailure() {
        create(); denyAudit();
        expectRollback(() -> helper.updateSubjectBySuperAdmin("QA", "Changed", "T3", ownerId));
        assertEquals("Original", value("subject_name")); assertEquals(teacherId, value("instructor_id"));
    }
    @Test public void instructorAssignmentAndHistoryCommitTogether() {
        create(); assertTrue(helper.assignInstructor("QA", ownerId));
        assertEquals(1, events("SUBJECT_ASSIGN"));
        denyAudit(); expectRollback(() -> helper.assignInstructor("QA", null));
        assertEquals(ownerId, value("instructor_id")); assertEquals(1, events("SUBJECT_ASSIGN"));
    }
    @Test public void teacherEditRecordsTheTeacherAndRejectsOtherSubject() {
        create(); AccessPolicy.signIn(TEACHER);
        assertTrue(helper.updateSubjectByAdmin("QA", teacherId, "Changed", "T4"));
        try (Cursor c = db.rawQuery("SELECT actor_id FROM local_mutation_events WHERE action='SUBJECT_UPDATE'", null)) {
            assertTrue(c.moveToFirst()); assertEquals(teacherId, c.getString(0));
        }
        assertFalse(helper.updateSubjectByAdmin("QA", ownerId, "Denied", "T5"));
        assertEquals("Changed", value("subject_name")); assertEquals(1, events("SUBJECT_UPDATE"));
    }
    @Test public void teacherEditRollsBackOnAuditFailure() {
        create(); AccessPolicy.signIn(TEACHER); denyAudit();
        expectRollback(() -> helper.updateSubjectByAdmin("QA", teacherId, "Changed", "T4"));
        assertEquals("Original", value("subject_name"));
    }
    @Test public void missingTargetsDoNotInventHistory() {
        assertFalse(helper.assignInstructor("missing", ownerId));
        assertFalse(helper.updateSubjectBySuperAdmin("missing", "QA", "T3", ownerId));
        assertEquals(0, events("SUBJECT_ASSIGN")); assertEquals(0, events("SUBJECT_UPDATE"));
    }
    @Test public void outerRollbackRemovesSubjectAndEvent() {
        db.beginTransaction();
        try { create(); assertEquals(1, events("SUBJECT_CREATE")); }
        finally { db.endTransaction(); }
        try (Cursor c = helper.getSubjectById("QA")) { assertFalse(c.moveToFirst()); }
        assertEquals(0, events("SUBJECT_CREATE"));
    }
}
