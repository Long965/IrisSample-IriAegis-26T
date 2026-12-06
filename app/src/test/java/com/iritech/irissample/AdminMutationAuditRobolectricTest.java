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
public class AdminMutationAuditRobolectricTest {
    private static final String OWNER = "owner@example.invalid";
    private static final String TEACHER = "teacher@example.invalid";
    private Context context;
    private DatabaseHelper helper;
    private SQLiteDatabase db;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        helper = DatabaseHelper.getInstance(context);
        assertTrue(helper.insertSuperAdmin(OWNER, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(OWNER);
        db = helper.getWritableDatabase();
    }

    @After public void cleanup() {
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
    }

    private boolean createTeacher() {
        return helper.insertAdmin(TEACHER, "test-only-password", "QA", "", "", "", null, "", "QA");
    }
    private int events(String action) {
        try (Cursor c = db.rawQuery("SELECT COUNT(*) FROM local_mutation_events WHERE action=?", new String[]{action})) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }
    private void denyAudit() {
        db.execSQL("CREATE TRIGGER qa_deny_event BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'QA audit unavailable'); END");
    }
    private void expectRollback(Runnable operation) {
        try { operation.run(); fail("Audit failure must abort the mutation"); }
        catch (android.database.SQLException expected) { }
    }

    @Test public void bootstrapDoesNotInventAnAuthenticatedActor() {
        assertEquals(0, events("ADMIN_CREATE"));
    }
    @Test public void creationRecordsActorAndTargetWithoutProfilePayload() {
        assertTrue(createTeacher());
        try (Cursor c = db.rawQuery("SELECT actor_id,target_id,result,scope FROM local_mutation_events WHERE action='ADMIN_CREATE'", null)) {
            assertTrue(c.moveToFirst());
            assertEquals(helper.getAdminIdByEmail(OWNER), c.getString(0));
            assertEquals(helper.getAdminIdByEmail(TEACHER), c.getString(1));
            assertEquals("SUCCESS", c.getString(2)); assertEquals("LOCAL_DEVICE", c.getString(3));
            assertFalse(c.moveToNext());
        }
    }
    @Test public void creationRollsBackWhenHistoryCannotBeWritten() {
        denyAudit(); expectRollback(() -> createTeacher());
        assertNull(helper.getAdminIdByEmail(TEACHER));
    }
    @Test public void profileUpdateRecordsAndRollsBackOnAuditFailure() {
        assertTrue(createTeacher());
        assertTrue(helper.updateAdmin(TEACHER, "", "Changed", "", "", "", null, ""));
        assertEquals(1, events("ADMIN_UPDATE"));
        denyAudit();
        expectRollback(() -> helper.updateAdmin(TEACHER, "", "Must rollback", "", "", "", null, ""));
        try (Cursor c = helper.getAdminByEmail(TEACHER)) {
            assertTrue(c.moveToFirst()); assertEquals("Changed", c.getString(c.getColumnIndexOrThrow("full_name")));
        }
    }
    @Test public void deletionRollsBackAccountAndSubjectAssignmentTogether() {
        assertTrue(createTeacher()); String id = helper.getAdminIdByEmail(TEACHER);
        db.execSQL("INSERT INTO subjects(subject_id,subject_name,instructor_id) VALUES('QA','QA',?)", new Object[]{id});
        denyAudit(); expectRollback(() -> helper.deleteAdmin(id));
        assertEquals(id, helper.getAdminIdByEmail(TEACHER));
        try (Cursor c = db.rawQuery("SELECT instructor_id FROM subjects WHERE subject_id='QA'", null)) {
            assertTrue(c.moveToFirst()); assertEquals(id, c.getString(0));
        }
    }
    @Test public void selfDeletionPreservesActorBeforeItsRowDisappears() {
        assertTrue(helper.insertSuperAdmin("second@example.invalid", "test-only-password", "QA", "", "", "", null, ""));
        String id = helper.getAdminIdByEmail(OWNER);
        assertTrue(helper.deleteAdmin(id));
        try (Cursor c = db.rawQuery("SELECT actor_id,target_id FROM local_mutation_events WHERE action='ADMIN_DELETE'", null)) {
            assertTrue(c.moveToFirst()); assertEquals(id, c.getString(0)); assertEquals(id, c.getString(1));
        }
    }
    @Test public void missingTargetsAndLastSuperDoNotInventSuccess() {
        assertFalse(helper.deleteAdmin("missing"));
        assertFalse(helper.deleteAdmin(helper.getAdminIdByEmail(OWNER)));
        assertFalse(helper.updateAdmin("missing@example.invalid", "", "QA", "", "", "", null, ""));
        assertEquals(0, events("ADMIN_DELETE")); assertEquals(0, events("ADMIN_UPDATE"));
    }
    @Test public void outerRollbackRemovesNestedAccountAndEvent() {
        db.beginTransaction();
        try { assertTrue(createTeacher()); assertEquals(1, events("ADMIN_CREATE")); }
        finally { db.endTransaction(); }
        assertNull(helper.getAdminIdByEmail(TEACHER)); assertEquals(0, events("ADMIN_CREATE"));
    }
    @Test public void teacherCannotCreateAccountsOrTheirHistory() {
        assertTrue(createTeacher()); AccessPolicy.signIn(TEACHER);
        try { helper.insertAdmin("denied@example.invalid", "test-only-password", "QA", "", "", "", null, "", "NO"); fail(); }
        catch (SecurityException expected) { }
        assertNull(helper.getAdminIdByEmail("denied@example.invalid"));
        assertEquals(1, events("ADMIN_CREATE"));
    }
}
