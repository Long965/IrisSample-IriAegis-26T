package com.iritech.irissample;

import android.content.Intent;
import android.os.Bundle;
import android.os.Looper;
import android.widget.EditText;
import android.widget.Spinner;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.RecyclerView;
import com.iritech.irissample.adapter.SubjectWithSchedulesAdapter;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29)
public class SubjectListFiltersRobolectricTest {
    private DatabaseHelper db;
    private ActivityController<? extends SubjectListActivity> controller;
    private SubjectListActivity activity;
    private String first, second;
    private static okhttp3.Interceptor transport;
    public static class RemoteActivity extends SubjectListActivity {
        @Override protected AdminStatusRepository createAssignmentRepository() {
            return new AdminStatusRepository(this, AttendanceSessionRepository.identity(this), transport);
        }
    }

    @Before public void setup() {
        transport = null;
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        com.iritech.irissample.sync.data.AndroidSyncPrefs prefs = prefs();
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(RuntimeEnvironment.getApplication());
        assertTrue(db.insertSuperAdmin("super@example.invalid", "test-password", "Super", "", "", "", null, ""));
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.insertAdmin("one@example.invalid", "test-password", "Same Name", "", "", "", null, "", "GV-FILTER-1"));
        assertTrue(db.insertAdmin("two@example.invalid", "test-password", "Same Name", "", "", "", null, "", "GV-FILTER-2"));
        first=db.getAdminIdByEmail("one@example.invalid");
        second=db.getAdminIdByEmail("two@example.invalid");
        assertTrue(db.createSubject("A", "Giải tích", null, first, first)>0);
        assertTrue(db.createSubject("B", "Giải tích", null, first, second)>0);
        assertTrue(db.createSubject("C", "Chưa giao", null, first, null)>0);
    }
    @After public void cleanup() {
        if (controller!=null) controller.destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }
    private void launch(String email, Bundle state) {
        if (!email.equals(AccessPolicy.email())) AccessPolicy.signIn(email);
        Intent intent=new Intent(RuntimeEnvironment.getApplication(), SubjectListActivity.class);
        intent.putExtra("USER_EMAIL", email);
        if (transport == null) controller=Robolectric.buildActivity(SubjectListActivity.class,intent).create(state);
        else {
            controller=Robolectric.buildActivity(RemoteActivity.class,intent);
            controller.get().setTheme(R.style.AppTheme_StudentDetail);
            controller.create(state);
        }
        activity=controller.get();
        idle();
        assertFalse(activity.isFinishing());
    }
    private void idle() { Shadows.shadowOf(Looper.getMainLooper()).idle(); }
    private com.iritech.irissample.sync.data.AndroidSyncPrefs prefs() {
        return new com.iritech.irissample.sync.data.AndroidSyncPrefs(RuntimeEnvironment.getApplication());
    }
    private Spinner instructor() { return activity.findViewById(R.id.filterSubjectInstructor); }
    private Spinner assignment() { return activity.findViewById(R.id.filterSubjectAssignment); }
    private EditText search() { return activity.findViewById(R.id.editSearchSubject); }
    private int count() {
        idle();
        return ((RecyclerView)activity.findViewById(R.id.recyclerSubjects)).getAdapter().getItemCount();
    }

    private void deleteFirstSubject() throws Exception {
        java.lang.reflect.Method method = SubjectListActivity.class.getDeclaredMethod("deleteSubject",
                com.iritech.irissample.model.SubjectWithSchedules.class);
        method.setAccessible(true);
        method.invoke(activity, new com.iritech.irissample.model.SubjectWithSchedules("A", "QA", first));
    }
    private int rows(String table, String where) {
        try (android.database.Cursor c = db.getReadableDatabase().rawQuery(
                "SELECT COUNT(*) FROM " + table + " WHERE " + where, null)) {
            assertTrue(c.moveToFirst()); return c.getInt(0);
        }
    }
    private void seedDeletionChildren() {
        db.getWritableDatabase().execSQL("INSERT INTO students(student_id,full_name) VALUES('QA-DELETE','QA')");
        db.getWritableDatabase().execSQL("INSERT INTO enrollments(student_id,subject_id) VALUES('QA-DELETE','A')");
        db.getWritableDatabase().execSQL("INSERT INTO checkin_history(student_id,subject_id) VALUES('QA-DELETE','A')");
    }
    @Test public void localCourseExplainsUnavailableOnlineSessions() {
        launch("super@example.invalid", null);
        RecyclerView list = activity.findViewById(R.id.recyclerSubjects);
        RecyclerView.Adapter adapter = list.getAdapter();
        RecyclerView.ViewHolder holder = adapter.createViewHolder(list, adapter.getItemViewType(0));
        adapter.bindViewHolder(holder, 0); holder.itemView.performClick(); idle();
        android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        assertNotNull(dialog);
        assertNoSessionControls(dialog);
        assertTrue(dialog.findViewById(R.id.subjectDetailLegacyReports).isEnabled());
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void deletionCommitsChildrenAndActorHistoryTogether() throws Exception {
        seedDeletionChildren(); launch("one@example.invalid",null); deleteFirstSubject();
        assertEquals(0,rows("subjects","subject_id='A'"));
        assertEquals(0,rows("enrollments","subject_id='A'"));
        assertEquals(0,rows("checkin_history","subject_id='A'"));
        try (android.database.Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT actor_id,target_id,subject_id FROM local_mutation_events WHERE action='SUBJECT_DELETE'",null)) {
            assertTrue(c.moveToFirst()); assertEquals(first,c.getString(0));
            assertEquals("A",c.getString(1)); assertEquals("A",c.getString(2)); assertFalse(c.moveToNext());
        }
    }
    @Test public void deletionAuditFailurePreservesSubjectAndChildren() throws Exception {
        seedDeletionChildren(); launch("super@example.invalid",null);
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_deny_delete_event BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'QA audit unavailable'); END");
        deleteFirstSubject();
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(1,rows("enrollments","subject_id='A'"));
        assertEquals(1,rows("checkin_history","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionRejectsSameEmailNewSession() throws Exception {
        launch("super@example.invalid",null);
        AccessPolicy.signOut(); AccessPolicy.signIn("super@example.invalid"); deleteFirstSubject();
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionRejectsDifferentAuthorizedPrincipal() throws Exception {
        launch("super@example.invalid",null); AccessPolicy.signIn("one@example.invalid"); deleteFirstSubject();
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionRejectsRevokedAssignment() throws Exception {
        launch("one@example.invalid",null);
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=? WHERE subject_id='A'",new Object[]{second});
        deleteFirstSubject();
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionMissingTargetDoesNotInventHistory() throws Exception {
        launch("super@example.invalid",null);
        db.getWritableDatabase().delete("subjects","subject_id=?",new String[]{"A"});
        deleteFirstSubject(); assertFalse(db.deleteSubject("A"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionRespectsOuterRollback() {
        seedDeletionChildren();
        android.database.sqlite.SQLiteDatabase connection=db.getWritableDatabase();
        connection.beginTransaction();
        try { assertTrue(db.deleteSubject("A")); }
        finally { connection.endTransaction(); }
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(1,rows("enrollments","subject_id='A'"));
        assertEquals(1,rows("checkin_history","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionParentFailurePreservesChildren() throws Exception {
        seedDeletionChildren(); launch("super@example.invalid",null);
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_deny_subject_delete BEFORE DELETE ON subjects BEGIN SELECT RAISE(ABORT,'QA delete unavailable'); END");
        deleteFirstSubject();
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(1,rows("enrollments","subject_id='A'"));
        assertEquals(1,rows("checkin_history","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void duplicateNamesStayDistinctAndFiltersIntersectAccentInsensitiveSearch() {
        launch("super@example.invalid",null);
        assertEquals(3,count());
        assertEquals(3,instructor().getCount());
        assertNotEquals(instructor().getItemAtPosition(1).toString(), instructor().getItemAtPosition(2).toString());
        search().setText("giai tich"); assertEquals(2,count());
        instructor().setSelection(1); assertEquals(1,count());
        assignment().setSelection(2); assertEquals(0,count());
        instructor().setSelection(0); search().setText(""); assertEquals(1,count());
        assignment().setSelection(1); assertEquals(2,count());
    }
    @Test public void recreationRestoresStableInstructorSearchAndAssignment() {
        launch("super@example.invalid",null);
        instructor().setSelection(2); assignment().setSelection(1); search().setText("giai");
        assertEquals(1,count());
        String label=instructor().getSelectedItem().toString();
        Bundle state=new Bundle(); controller.saveInstanceState(state).destroy(); controller=null;
        launch("super@example.invalid",state);
        assertEquals(label,instructor().getSelectedItem().toString());
        assertEquals(1,assignment().getSelectedItemPosition());
        assertEquals("giai",search().getText().toString()); assertEquals(1,count());
    }
    @Test public void adminFilterOptionsAndResultsContainOnlyAssignedCourses() {
        launch("one@example.invalid",null);
        assertEquals(1,count()); assertEquals(2,instructor().getCount());
        assertTrue(instructor().getItemAtPosition(1).toString().contains(first));
        assertFalse(instructor().getItemAtPosition(1).toString().contains(second));
        search().setText("B"); assertEquals(0,count());
        search().setText(""); assignment().setSelection(2); assertEquals(0,count());
    }
    @Test public void missingRestoredInstructorFallsBackToAllWithinScope() {
        Bundle state=new Bundle(); state.putString("subject_filter_instructor","removed-instructor");
        state.putInt("subject_filter_assignment",2);
        Bundle identity=ExistingStudentEnrollmentRepository.identity(RuntimeEnvironment.getApplication());
        identity.putString(SubjectCsvImportViewModel.ROLE,"SUPER_ADMIN");
        state.putBundle("subject_list_identity",identity);
        launch("super@example.invalid",state);
        assertEquals(0,instructor().getSelectedItemPosition()); assertEquals(1,count());
    }

    private AlertDialog openFirstDetail() {
        RecyclerView list=activity.findViewById(R.id.recyclerSubjects);
        SubjectWithSchedulesAdapter adapter=(SubjectWithSchedulesAdapter)list.getAdapter();
        SubjectWithSchedulesAdapter.ViewHolder holder=adapter.onCreateViewHolder(list,0);
        adapter.onBindViewHolder(holder,0);
        holder.itemView.performClick(); idle();
        return (AlertDialog)ShadowAlertDialog.getLatestDialog();
    }
    private AlertDialog openAssignment() {
        launch("super@example.invalid",null);
        instructor().setSelection(1); assertEquals(1,count());
        AlertDialog detail=openFirstDetail();
        detail.getButton(AlertDialog.BUTTON_NEUTRAL).performClick(); idle();
        return (AlertDialog)ShadowAlertDialog.getLatestDialog();
    }
    @Test public void assignmentDialogCannotWriteAfterPrincipalChanges() {
        AlertDialog dialog=openAssignment();
        assertTrue(db.insertSuperAdmin("other@example.invalid", "test-password", "Other", "", "", "", null, ""));
        AccessPolicy.signIn("other@example.invalid");
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
        try (android.database.Cursor row=db.getSubjectById("A")) {
            assertTrue(row.moveToFirst());
            assertEquals(first,row.getString(row.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID)));
        }
    }
    @Test public void assignmentDialogCannotWriteAfterCourseDeleted() {
        AlertDialog dialog=openAssignment();
        db.getWritableDatabase().delete("subjects","subject_id=?",new String[]{"A"});
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
        assertEquals(activity.getString(R.string.subject_access_changed),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
    }
    @Test public void localAssignmentReportsLocalSave() {
        AlertDialog dialog=openAssignment();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
        assertEquals(activity.getString(R.string.subject_assignment_saved),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
    }
    private void remoteDirectory(boolean malformed, boolean changeScope) {
        // Exercise enqueue and UI only; this fixture must never execute network work.
        androidx.work.impl.WorkManagerImpl.setDelegate(null);
        androidx.work.WorkManager.initialize(RuntimeEnvironment.getApplication(),
                new androidx.work.Configuration.Builder().setExecutor(command -> {})
                        .setTaskExecutor(command -> {}).build());
        prefs().setServerMode(true);
        prefs().setServerUrl("https://server.example.invalid/");
        prefs().setServerAccountId(db.getAdminIdByEmail("super@example.invalid"));
        prefs().setAuthToken(java.util.UUID.randomUUID().toString());
        transport = chain -> {
            int offset=Integer.parseInt(chain.request().url().queryParameter("offset"));
            String id=offset==0?first:second;
            String row="{\"admin_id\":\""+id+"\",\"full_name\":\"Same Name\",\"role\":\"ADMIN\",\"is_active\":"+(offset!=0)+"}";
            String json=malformed?"{}":"{\"items\":["+row+"],\"total\":2,\"limit\":100,\"offset\":"+offset+",\"count\":1}";
            if(changeScope) prefs().setScopeSignature("changed-during-request");
            return new okhttp3.Response.Builder().request(chain.request()).protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200).message("fixture").body(okhttp3.ResponseBody.create(okhttp3.MediaType.parse("application/json"),json)).build();
        };
    }
    private void until(java.util.function.BooleanSupplier done) throws Exception {
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        do { idle(); if(done.getAsBoolean()) return; Thread.sleep(10); } while(System.nanoTime()<deadline);
        fail("Assignment directory did not finish");
    }
    private Spinner dialogSpinner(android.view.View view) {
        if(view instanceof Spinner) return (Spinner)view;
        if(view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++) { Spinner found=dialogSpinner(group.getChildAt(i)); if(found!=null) return found; }
        }
        return null;
    }
    private AlertDialog remoteAssignment() throws Exception {
        openAssignment();
        until(() -> { android.app.Dialog latest=ShadowAlertDialog.getLatestDialog();
            return latest!=null && latest.isShowing() && dialogSpinner(latest.getWindow().getDecorView())!=null; });
        return (AlertDialog)ShadowAlertDialog.getLatestDialog();
    }
    @Test public void serverAssignmentReportsPendingConfirmation() throws Exception {
        remoteDirectory(false,false);
        AlertDialog dialog=remoteAssignment();
        Spinner choices=dialogSpinner(dialog.getWindow().getDecorView());
        assertEquals(3,choices.getCount()); // Unassign, active second-page teacher, unavailable current teacher.
        assertTrue(choices.getItemAtPosition(1).toString().contains(second));
        choices.setSelection(1);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
        assertEquals(activity.getString(R.string.subject_assignment_queued),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
        try(android.database.Cursor row=db.getSubjectById("A")) {
            assertTrue(row.moveToFirst()); assertEquals(second,row.getString(row.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID)));
        }
    }
    @Test public void disabledCurrentTeacherDoesNotSilentlyBecomeUnassigned() throws Exception {
        remoteDirectory(false,false);
        AlertDialog dialog=remoteAssignment();
        Spinner choices=dialogSpinner(dialog.getWindow().getDecorView());
        assertEquals(2,choices.getSelectedItemPosition());
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
        try(android.database.Cursor row=db.getSubjectById("A")) {
            assertTrue(row.moveToFirst()); assertEquals(first,row.getString(row.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID)));
        }
    }
    @Test public void malformedDirectoryDoesNotFallBackToCachedTeachers() throws Exception {
        remoteDirectory(true,false); openAssignment();
        until(() -> String.valueOf(org.robolectric.shadows.ShadowToast.getTextOfLatestToast()).contains("Không thể xác minh"));
        assertFalse(ShadowAlertDialog.getLatestDialog().isShowing());
    }
    @Test public void changedScopeDuringDirectoryLoadDoesNotOpenPicker() throws Exception {
        remoteDirectory(false,true); openAssignment();
        until(() -> String.valueOf(org.robolectric.shadows.ShadowToast.getTextOfLatestToast()).contains("Không thể xác minh"));
        assertFalse(ShadowAlertDialog.getLatestDialog().isShowing());
    }
    private void assertRoute(AlertDialog dialog, int button, Class<?> screen) {
        dialog.findViewById(button).performClick(); idle();
        Intent route=Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(route);
        assertEquals(screen.getName(),route.getComponent().getClassName());
        assertEquals("A",route.getStringExtra("subject_id"));
        assertEquals(AccessPolicy.email(),route.getStringExtra("USER_EMAIL"));
    }

    @Test public void subjectRowOpensHistoryWithoutASeparateDialog() {
        launch("one@example.invalid", null);
        RecyclerView list = activity.findViewById(R.id.recyclerSubjects);
        RecyclerView.Adapter adapter = list.getAdapter();
        RecyclerView.ViewHolder holder = adapter.createViewHolder(list, adapter.getItemViewType(0));
        adapter.bindViewHolder(holder, 0);
        android.view.View history = holder.itemView.findViewById(R.id.subjectDetailLegacyReports);
        assertEquals(android.view.View.VISIBLE, history.getVisibility());
        assertTrue(history.performClick());
        idle();
        Intent target = Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(target);
        assertEquals(AttendanceManagementActivity.class.getName(), target.getComponent().getClassName());
        assertEquals("A", target.getStringExtra("subject_id"));
    }

    private void assertNoSessionControls(android.app.Dialog dialog) {
        for (String name : new String[]{"subjectDetailSessions", "subjectDetailReports", "subjectDetailOnlineNotice"}) {
            int id = activity.getResources().getIdentifier(name, "id", activity.getPackageName());
            assertNotNull(dialog.findViewById(id));
            assertEquals(android.view.View.GONE, dialog.findViewById(id).getVisibility());
        }
    }
    @Test @Config(application=android.app.Application.class)
    public void detailReusesScopedRosterImportAndReportRoutes() {
        prefs().setServerMode(true); prefs().setAuthToken("synthetic-route-access");
        prefs().setServerUrl("https://server.example.invalid/");
        prefs().setServerAccountId(first);
        launch("one@example.invalid",null);
        AlertDialog dialog=openFirstDetail();
        assertTrue(dialog.isShowing());
        assertEquals(android.view.View.GONE, dialog.findViewById(R.id.subjectDetailImport).getVisibility());
        assertEquals(android.view.View.GONE, dialog.findViewById(R.id.subjectDetailTemplate).getVisibility());
        assertRoute(dialog,R.id.subjectDetailStudents,StudentListActivity.class);
        assertRoute(dialog,R.id.subjectDetailImport,ImportCsvActivity.class);
        assertRoute(dialog,R.id.subjectDetailTemplate,CsvTemplateActivity.class);
        assertNoSessionControls(dialog);
        assertRoute(dialog,R.id.subjectDetailLegacyReports,AttendanceManagementActivity.class);
        dialog.dismiss();
    }
    @Test public void openDetailCannotNavigateAfterAssignmentRevoked() {
        launch("one@example.invalid",null);
        AlertDialog dialog=openFirstDetail();
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(db.assignInstructor("A",second));
        AccessPolicy.signIn("one@example.invalid");
        dialog.findViewById(R.id.subjectDetailStudents).performClick();
        dialog.findViewById(R.id.subjectDetailImport).performClick();
        dialog.findViewById(R.id.subjectDetailTemplate).performClick();
        dialog.findViewById(R.id.subjectDetailLegacyReports).performClick(); idle();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        dialog.dismiss();
    }
    @Test public void openDetailCannotNavigateWithDifferentPrincipalEvenWhenAuthorized() {
        launch("one@example.invalid",null);
        AlertDialog dialog=openFirstDetail();
        AccessPolicy.signIn("super@example.invalid");
        dialog.findViewById(R.id.subjectDetailLegacyReports).performClick(); idle();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        AccessPolicy.signOut();
        dialog.findViewById(R.id.subjectDetailImport).performClick(); idle();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        dialog.dismiss();
    }
    @Test public void openDetailCannotNavigateToDeletedCourseEvenAsSuperAdmin() {
        launch("super@example.invalid",null);
        search().setText("A");
        // The search also matches the shared instructor name; select the assigned instructor.
        instructor().setSelection(1); assertEquals(1,count());
        AlertDialog dialog=openFirstDetail();
        db.getWritableDatabase().delete("subjects","subject_id=?",new String[]{"A"});
        dialog.findViewById(R.id.subjectDetailLegacyReports).performClick(); idle();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
        dialog.dismiss();
    }

    @Test public void importRouteCarriesOriginalIdentityAndRole() {
        launch("one@example.invalid",null);
        activity.findViewById(R.id.btnImportSubjectsCsv).performClick();
        Intent route=Shadows.shadowOf(activity).getNextStartedActivity();
        assertNotNull(route); assertEquals(SubjectCsvImportActivity.class.getName(),route.getComponent().getClassName());
        assertEquals("one@example.invalid",route.getStringExtra("USER_EMAIL"));
        Bundle identity=route.getBundleExtra(SubjectCsvImportActivity.IDENTITY);
        assertNotNull(identity); assertEquals("ADMIN",identity.getString(SubjectCsvImportViewModel.ROLE));
        assertTrue(new ExistingStudentEnrollmentRepository(activity,null,identity).sameIdentity());
    }

    @Test public void changedServerBlocksImportAndOpenDetailRoutes() {
        launch("one@example.invalid",null); AlertDialog dialog=openFirstDetail();
        prefs().setServerUrl("https://other.example.invalid");
        activity.findViewById(R.id.btnImportSubjectsCsv).performClick();
        dialog.findViewById(R.id.subjectDetailStudents).performClick(); idle();
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity()); dialog.dismiss();
        activity.onResume(); assertTrue(activity.isFinishing()); assertEquals(0,count());
    }

    @Test public void recreationCannotAdoptChangedServerOrPromotedRole() {
        for (int change=0;change<2;change++) {
            launch("one@example.invalid",null);
            Bundle saved=new Bundle(); controller.saveInstanceState(saved).destroy(); controller=null;
            if (change==0) prefs().setServerUrl("https://other.example.invalid");
            else db.getWritableDatabase().execSQL("UPDATE admin SET role='SUPER_ADMIN' WHERE email='one@example.invalid'");
            controller=Robolectric.buildActivity(SubjectListActivity.class,
                    new Intent().putExtra("USER_EMAIL","one@example.invalid")).create(saved);
            assertTrue(controller.get().isFinishing()); controller.destroy(); controller=null;
            prefs().setServerUrl("");
        }
    }

    @Test public void recreationRejectsSameEmailNewSession() {
        launch("super@example.invalid",null);
        Bundle saved=new Bundle(); controller.saveInstanceState(saved).destroy(); controller=null;
        AccessPolicy.signOut(); AccessPolicy.signIn("super@example.invalid");
        controller=Robolectric.buildActivity(SubjectListActivity.class,
                new Intent().putExtra("USER_EMAIL","super@example.invalid")).create(saved);
        assertTrue(controller.get().isFinishing());
    }
}
