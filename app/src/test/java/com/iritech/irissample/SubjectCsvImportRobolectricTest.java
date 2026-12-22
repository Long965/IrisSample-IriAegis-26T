package com.iritech.irissample;

import android.content.Context;
import android.database.Cursor;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.io.BufferedReader;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class SubjectCsvImportRobolectricTest {
    private Context context;
    private DatabaseHelper db;
    private String actor, teacher;
    private static final String SUPER = "subject-super@example.invalid";
    private static final String TEACHER = "subject-teacher@example.invalid";
    @Before public void setup() {
        context = RuntimeEnvironment.getApplication(); AccessPolicy.signOut();
        AndroidSyncPrefs prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "QA", null, null, null, null, null, "GV123456789"));
        actor = db.getAdminIdByEmail(SUPER); teacher = db.getAdminIdByEmail(TEACHER);
    }
    @After public void cleanup() {
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }
    private SubjectCsvImport.Plan prepare(String rows) throws Exception {
        return SubjectCsvImport.prepare(SubjectCsvParser.parse(new BufferedReader(new StringReader(
                "subject_id,subject_name,time_slot,instructor_id\n" + rows))), db, () -> true);
    }
    private String row(String id, String instructor) { return id + ",QA,," + instructor + "\n"; }
    private SubjectCsvImport.Result save(SubjectCsvImport.Plan plan) {
        return SubjectCsvImport.save(plan, db, () -> true, (done, total) -> {});
    }
    private void assertAssignment(String id, String expectedCreator, String expectedInstructor) {
        try (Cursor cursor = db.getSubjectById(id)) {
            assertTrue(cursor.moveToFirst());
            assertEquals(expectedCreator, cursor.getString(cursor.getColumnIndexOrThrow("created_by")));
            assertEquals(expectedInstructor, cursor.getString(cursor.getColumnIndexOrThrow("instructor_id")));
        }
    }
    private void absent(String id) {
        try (Cursor cursor = db.getSubjectById(id)) { assertFalse(cursor.moveToFirst()); }
    }
    @Test public void superPreviewResolvesIdEmailCodeAndMissingWithoutWriting() throws Exception {
        SubjectCsvImport.Plan plan = prepare(row("ID01", teacher) + row("ID02", TEACHER)
                + row("ID03", "GV123456789") + row("ID04", "private-unknown") + row("ID05", ""));
        assertEquals(5, plan.ready()); assertNull(plan.pendingChoice());
        assertEquals(1, plan.warnings.size()); assertFalse(plan.warnings.toString().contains("private-unknown"));
        for (int i = 1; i <= 5; i++) absent("ID0" + i);
        SubjectCsvImport.Result result = save(plan); assertEquals(5, result.added);
        for (int i = 1; i <= 3; i++) assertAssignment("ID0" + i, actor, teacher);
        assertAssignment("ID04", actor, null); assertAssignment("ID05", actor, actor);
    }
    @Test public void adminMustChooseSelfOrSkipBeforeAnyCommitIncludingOwnEmailAlias() throws Exception {
        AccessPolicy.signIn(TEACHER);
        SubjectCsvImport.Plan plan = prepare(row("ID01", actor) + row("ID02", TEACHER) + row("ID03", teacher));
        assertEquals(2, plan.pendingChoice().row.line);
        assertThrows(IllegalStateException.class, () -> save(plan)); absent("ID03");
        plan.choose(plan.pendingChoice(), true);
        assertEquals(3, plan.pendingChoice().row.line);
        plan.choose(plan.pendingChoice(), false);
        assertNull(plan.pendingChoice()); absent("ID01"); absent("ID02"); absent("ID03");
        SubjectCsvImport.Result result = save(plan);
        assertEquals(2, result.added); assertEquals(1, result.skipped); assertEquals(0, result.failed);
        assertAssignment("ID01", teacher, teacher); absent("ID02"); assertAssignment("ID03", teacher, teacher);
        assertThrows(IllegalStateException.class, () -> save(plan));
    }
    @Test public void existingAndConcurrentSubjectsAreNeverOverwritten() throws Exception {
        assertTrue(db.createSubject("ID01", "Original", null, actor, actor) != -1);
        SubjectCsvImport.Plan plan = prepare(row("ID01", teacher) + row("ID02", teacher));
        assertEquals(1, plan.existing); assertEquals(1, plan.ready()); absent("ID02");
        assertTrue(db.createSubject("ID02", "Concurrent", null, actor, actor) != -1);
        SubjectCsvImport.Result result = save(plan);
        assertEquals(0, result.added); assertEquals(2, result.existing); assertEquals(0, result.failed);
        assertAssignment("ID01", actor, actor); assertAssignment("ID02", actor, actor);
    }
    @Test public void deletedResolvedInstructorFailsInsteadOfChangingAssignment() throws Exception {
        SubjectCsvImport.Plan plan = prepare(row("ID01", TEACHER));
        db.getWritableDatabase().delete("admin", "email = ?", new String[]{TEACHER});
        SubjectCsvImport.Result result = save(plan);
        assertEquals(0, result.added); assertEquals(1, result.failed); absent("ID01");
        assertFalse(result.summary().contains(TEACHER));
    }
    @Test public void unknownAtPreviewStaysUnassignedWhenInstructorAppearsLater() throws Exception {
        SubjectCsvImport.Plan plan = prepare(row("ID01", "later@example.invalid"));
        assertTrue(db.insertAdmin("later@example.invalid", "test-only-password", "QA", null, null, null, null, null, null));
        assertEquals(1, save(plan).added); assertAssignment("ID01", actor, null);
    }
    @Test public void deniedPreviewOrChangedActorRoleCannotCommit() throws Exception {
        SubjectCsvParser.Result parsed = SubjectCsvParser.parse(new BufferedReader(new StringReader("subject_id,subject_name\nID01,QA\n")));
        assertThrows(IllegalStateException.class, () -> SubjectCsvImport.prepare(parsed, db, () -> false));
        SubjectCsvImport.Plan changedActor = prepare(row("ID01", ""));
        AccessPolicy.signIn(TEACHER);
        assertEquals(1, save(changedActor).failed); absent("ID01");
        SubjectCsvImport.Plan promoted = prepare(row("ID02", ""));
        db.getWritableDatabase().execSQL("UPDATE admin SET role='SUPER_ADMIN' WHERE email=?", new Object[]{TEACHER});
        assertEquals(1, save(promoted).failed); absent("ID02");
        AccessPolicy.signIn(SUPER);
        SubjectCsvImport.Plan demoted = prepare(row("ID03", ""));
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{SUPER});
        assertEquals(1, save(demoted).failed); absent("ID03");
    }
    @Test public void revocationReportsActualPartialProgressAndInvalidRows() throws Exception {
        SubjectCsvImport.Plan plan = prepare("bad id,private-name,,\n" + row("ID01", "") + row("ID02", ""));
        AtomicBoolean allowed = new AtomicBoolean(true); List<Integer> progress = new ArrayList<>();
        SubjectCsvImport.Result result = SubjectCsvImport.save(plan, db, allowed::get,
                (done, total) -> { assertEquals(2, total); progress.add(done); allowed.set(false); });
        assertEquals(1, result.added); assertEquals(2, result.failed);
        assertEquals(java.util.Arrays.asList(1), progress); absent("ID02");
        assertFalse(result.summary().contains("private-name"));
    }
    @Test public void allSkippedAndInvalidPlansDoNotWrite() throws Exception {
        AccessPolicy.signIn(TEACHER);
        SubjectCsvImport.Plan plan = prepare(row("ID01", actor) + "bad id,QA,,\n");
        SubjectCsvImport.Entry choice = plan.pendingChoice(); plan.choose(choice, false);
        assertThrows(IllegalStateException.class, () -> plan.choose(choice, true));
        SubjectCsvImport.Result result = save(plan);
        assertEquals(0, result.added); assertEquals(1, result.skipped); assertEquals(1, result.failed); absent("ID01");
    }
    @Test public void conflictingCsvRowsKeepValidRowsAndReportLine() throws Exception {
        SubjectCsvImport.Result result = save(prepare(
                "QA01,QA,Thứ 2 - 7:00 đến 9:00," + teacher + "\n"
                + "QA02,QA,Thứ 2 - 8:00 đến 10:00," + teacher + "\n"
                + "QA03,QA,Thứ 2 - 9:00 đến 11:00," + teacher + "\n"));
        assertEquals(2, result.added);
        assertEquals(1, result.failed);
        assertTrue(result.errors.toString().contains("Dòng 3"));
        assertTrue(result.errors.toString().contains("trùng"));
        absent("QA02");
        assertAssignment("QA01", actor, teacher);
        assertAssignment("QA03", actor, teacher);
    }}
