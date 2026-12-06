package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import com.iritech.irissample.database.StudentEntity;
import com.iritech.irissample.database.StudentRepository;
import com.iritech.irissample.database.face.FaceDatabase;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.concurrent.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class TransactionalOperationAuditRobolectricTest {
    private static final String EMAIL = "mutation-qa@example.invalid";
    private Context context;
    private DatabaseHelper legacy;
    private FaceDatabase room;
    private StudentRepository students;
    private ExecutorService worker;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
        AccessPolicy.signOut();
        legacy = DatabaseHelper.getInstance(context);
        assertTrue(legacy.insertSuperAdmin(EMAIL, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        legacy.getWritableDatabase().execSQL("INSERT INTO subjects(subject_id,subject_name) VALUES('QA','QA')");
        room = FaceDatabase.getInstance(context);
        students = new StudentRepository(room);
        worker = Executors.newSingleThreadExecutor();
    }

    @After public void cleanup() {
        worker.shutdownNow();
        FaceDatabase.closeInstance(); DatabaseHelper.resetInstance(); AccessPolicy.signOut();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", Context.MODE_PRIVATE).edit().clear().commit();
    }

    private StudentEntity student(String id) {
        return new StudentEntity(id, "QA Student", "", "", null, "", null);
    }
    private void run(Runnable task) throws Exception {
        try { worker.submit(task).get(30, TimeUnit.SECONDS); }
        catch (ExecutionException failed) {
            if (failed.getCause() instanceof RuntimeException) throw (RuntimeException) failed.getCause();
            throw new AssertionError(failed.getCause());
        }
    }
    private int count(String table) {
        try (Cursor c = legacy.getReadableDatabase().rawQuery("SELECT COUNT(*) FROM " + table, null)) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }

    @Test public void creationAndMembershipCommitWithActorTargetAndTime() throws Exception {
        run(() -> students.save(student("S1"), "QA", false, false));
        assertEquals(2, count("local_mutation_events"));
        try (Cursor c = legacy.getReadableDatabase().rawQuery(
                "SELECT actor_id,action,target_id,subject_id,result,occurred_at,scope FROM local_mutation_events ORDER BY sequence", null)) {
            assertTrue(c.moveToFirst());
            assertEquals(legacy.getAdminIdByEmail(EMAIL), c.getString(0));
            assertEquals("STUDENT_CREATE", c.getString(1)); assertEquals("S1", c.getString(2));
            assertEquals("QA", c.getString(3)); assertEquals("SUCCESS", c.getString(4));
            assertTrue(c.getLong(5) > 0); assertEquals("LOCAL_DEVICE", c.getString(6));
            assertTrue(c.moveToNext()); assertEquals("STUDENT_ENROLL", c.getString(1));
        }
    }

    @Test public void repeatedOfflineEditsArePreservedSeparately() throws Exception {
        run(() -> {
            students.save(student("S1"), null, false, false);
            StudentEntity edit = student("S1"); edit.fullName = "QA Updated";
            students.save(edit, null, true, false);
            edit.fullName = "QA Again"; students.save(edit, null, true, false);
        });
        assertEquals(3, count("local_mutation_events"));
    }

    @Test public void duplicateEnrollmentDoesNotInventAnotherSuccess() throws Exception {
        run(() -> {
            students.save(student("S1"), "QA", false, false);
            assertFalse(students.enrollExisting("S1", "QA"));
        });
        assertEquals(2, count("local_mutation_events"));
    }

    @Test public void outerRollbackRemovesNestedStudentAndEvents() throws Exception {
        try {
            run(() -> room.runInTransaction(() -> {
                students.save(student("S1"), "QA", false, false);
                throw new IllegalStateException("Synthetic rollback");
            }));
            fail();
        } catch (IllegalStateException expected) { }
        assertEquals(0, count("students")); assertEquals(0, count("enrollments"));
        assertEquals(0, count("local_mutation_events"));
    }

    @Test public void batchEnrollmentRollbackRemovesEarlierNestedSuccess() throws Exception {
        run(() -> students.save(student("S1"), null, false, false));
        try {
            run(() -> new ExistingStudentEnrollmentRepository(context, "QA",
                    ExistingStudentEnrollmentRepository.identity(context)).save(java.util.Arrays.asList("S1", "MISSING")));
            fail();
        } catch (IllegalArgumentException expected) { }
        assertEquals(0, count("enrollments")); assertEquals(1, count("local_mutation_events"));
    }

    @Test public void auditWriteFailureRollsBackBusinessMutation() throws Exception {
        legacy.getWritableDatabase().execSQL("CREATE TRIGGER deny_audit BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'Synthetic unavailable'); END");
        try { run(() -> students.save(student("S1"), "QA", false, false)); fail(); }
        catch (android.database.sqlite.SQLiteException expected) { }
        assertEquals(0, count("students")); assertEquals(0, count("enrollments"));
        assertEquals(0, count("local_mutation_events"));
    }

    @Test public void signedOutCannotWriteStudentOrEvent() throws Exception {
        AccessPolicy.signOut();
        try { run(() -> students.save(student("S1"), null, false, false)); fail(); }
        catch (SecurityException expected) { }
        assertEquals(0, count("students")); assertEquals(0, count("local_mutation_events"));
    }

    @Test public void remoteSuppressionDoesNotAttributeReplayToLocalActor() throws Exception {
        run(() -> room.runInTransaction(() -> {
            room.getOpenHelper().getWritableDatabase().execSQL("UPDATE sync_state SET is_suppressed=1 WHERE id=1");
            students.save(student("S1"), null, false, false);
            room.getOpenHelper().getWritableDatabase().execSQL("UPDATE sync_state SET is_suppressed=0 WHERE id=1");
        }));
        assertEquals(1, count("students")); assertEquals(0, count("local_mutation_events"));
    }

    @Test public void serverNamespaceUsesAccountAndHashedServerIdentity() throws Exception {
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerUrl("https://audit-qa.invalid/"); prefs.setServerAccountId("server-qa");
        prefs.setAuthToken("synthetic-test-only"); prefs.setServerMode(true);
        run(() -> students.save(student("S1"), null, false, false));
        try (Cursor c = legacy.getReadableDatabase().rawQuery("SELECT scope,actor_id FROM local_mutation_events", null)) {
            assertTrue(c.moveToFirst()); assertTrue(c.getString(0).startsWith("SERVER:"));
            assertEquals(71, c.getString(0).length()); assertEquals("server-qa", c.getString(1));
        }
    }

    @Test public void historyRejectsUpdatesAndDeletes() throws Exception {
        run(() -> students.save(student("S1"), null, false, false));
        for (String sql : new String[]{"DELETE FROM local_mutation_events", "UPDATE local_mutation_events SET actor_id='changed'"}) {
            try { legacy.getWritableDatabase().execSQL(sql); fail(); }
            catch (android.database.sqlite.SQLiteException expected) { }
        }
        assertEquals(1, count("local_mutation_events"));
    }

    @Test public void appendOutsideTransactionIsRejected() throws Exception {
        try {
            run(() -> TransactionalOperationAudit.record(context, room.getOpenHelper().getWritableDatabase(),
                    TransactionalOperationAudit.Action.STUDENT_CREATE, "S1", null));
            fail();
        } catch (IllegalStateException expected) { }
        assertEquals(0, count("local_mutation_events"));
    }

    @Test public void sqliteUnenrollRecordsOnlyActualRemovalAndPreservesHistory() throws Exception {
        run(() -> {
            students.save(student("S1"), "QA", false, false);
            assertTrue(AttendanceRecorder.record(context, "S1", "QA"));
            assertTrue(legacy.unenrollStudentFromSubject("S1", "QA"));
            assertFalse(legacy.unenrollStudentFromSubject("S1", "QA"));
        });
        assertEquals(1, count("students")); assertEquals(0, count("enrollments"));
        assertEquals(1, count("checkin_history"));
        assertEquals(4, count("local_mutation_events"));
        assertAction("STUDENT_UNENROLL", "S1", "QA");
    }

    @Test public void sqliteDisableRecordsOnlyFirstChangeAndPreservesMembership() throws Exception {
        run(() -> {
            students.save(student("S1"), "QA", false, false);
            assertTrue(legacy.deleteStudent("S1"));
            assertFalse(legacy.deleteStudent("S1"));
        });
        assertEquals(1, count("students")); assertEquals(1, count("enrollments"));
        assertEquals(3, count("local_mutation_events"));
        assertAction("STUDENT_DISABLE", "S1", null);
    }

    @Test public void sqliteAttendanceDoesNotAuditDuplicateAndCapturesSubject() throws Exception {
        run(() -> {
            students.save(student("S1"), "QA", false, false);
            assertTrue(AttendanceRecorder.record(context, "S1", "QA"));
            assertFalse(AttendanceRecorder.record(context, "S1", "QA"));
        });
        assertEquals(1, count("checkin_history")); assertEquals(3, count("local_mutation_events"));
        assertAction("LEGACY_ATTENDANCE_RECORD", "S1", "QA");
    }

    @Test public void sqliteAuditFailureRollsBackUnenrollment() throws Exception {
        run(() -> students.save(student("S1"), "QA", false, false));
        denyAudit();
        try { run(() -> legacy.unenrollStudentFromSubject("S1", "QA")); fail(); }
        catch (android.database.sqlite.SQLiteException expected) { }
        assertEquals(1, count("enrollments")); assertEquals(2, count("local_mutation_events"));
    }

    @Test public void sqliteAuditFailureRollsBackDisable() throws Exception {
        run(() -> students.save(student("S1"), "QA", false, false));
        denyAudit();
        try { run(() -> legacy.deleteStudent("S1")); fail(); }
        catch (android.database.sqlite.SQLiteException expected) { }
        try (Cursor c = legacy.getReadableDatabase().rawQuery("SELECT deleted_at FROM students WHERE student_id='S1'", null)) {
            assertTrue(c.moveToFirst()); assertTrue(c.isNull(0));
        }
        assertEquals(2, count("local_mutation_events"));
    }

    @Test public void sqliteAuditFailureRollsBackAttendance() throws Exception {
        run(() -> students.save(student("S1"), "QA", false, false));
        denyAudit();
        try { run(() -> AttendanceRecorder.record(context, "S1", "QA")); fail(); }
        catch (android.database.sqlite.SQLiteException expected) { }
        assertEquals(0, count("checkin_history")); assertEquals(2, count("local_mutation_events"));
    }

    @Test public void outerSqliteRollbackRemovesNestedEventsAndMutations() throws Exception {
        run(() -> students.save(student("S1"), "QA", false, false));
        run(() -> {
            android.database.sqlite.SQLiteDatabase db = legacy.getWritableDatabase();
            db.beginTransaction();
            try {
                assertTrue(AttendanceRecorder.record(context, "S1", "QA"));
                assertTrue(legacy.unenrollStudentFromSubject("S1", "QA"));
                assertTrue(legacy.deleteStudent("S1"));
                // Deliberately leave the outer transaction unsuccessful.
            } finally { db.endTransaction(); }
        });
        assertEquals(0, count("checkin_history")); assertEquals(1, count("enrollments"));
        assertEquals(2, count("local_mutation_events"));
        try (Cursor c = legacy.getReadableDatabase().rawQuery("SELECT deleted_at FROM students WHERE student_id='S1'", null)) {
            assertTrue(c.moveToFirst()); assertTrue(c.isNull(0));
        }
    }

    private void denyAudit() {
        legacy.getWritableDatabase().execSQL("CREATE TRIGGER deny_audit BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'Synthetic unavailable'); END");
    }

    private void assertAction(String action, String target, String subject) {
        try (Cursor c = legacy.getReadableDatabase().rawQuery(
                "SELECT actor_id,target_id,subject_id,result FROM local_mutation_events WHERE action=?", new String[]{action})) {
            assertTrue(c.moveToFirst()); assertEquals(legacy.getAdminIdByEmail(EMAIL), c.getString(0));
            assertEquals(target, c.getString(1)); assertEquals(subject, c.getString(2));
            assertEquals("SUCCESS", c.getString(3)); assertFalse(c.moveToNext());
        }
    }
}
