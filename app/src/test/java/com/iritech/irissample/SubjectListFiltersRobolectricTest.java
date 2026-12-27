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
    private ActivityController<MainActivity> controller;
    private MainActivity activity;
    private String first, second;
    

    @Before public void setup() {
        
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
        RuntimeEnvironment.getApplication().getSharedPreferences("demo_data", android.content.Context.MODE_PRIVATE)
                .edit().putBoolean("seeded", true).commit(); // không tự tạo môn mẫu
        Intent intent=new Intent(RuntimeEnvironment.getApplication(), MainActivity.class);
        intent.putExtra("USER_EMAIL", email);
        controller=Robolectric.buildActivity(MainActivity.class,intent);
        if (state==null) controller.setup(); else controller.setup(state);
        activity=controller.get();
        activity.findViewById(R.id.btnMonHoc).performClick();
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

    private void pick(Spinner spinner, int position) {
        spinner.setSelection(position);
        spinner.getOnItemSelectedListener().onItemSelected(spinner, null, position, position);
        idle();
    }
    private android.view.View row(int position) {
        RecyclerView list = activity.findViewById(R.id.recyclerSubjects);
        RecyclerView.Adapter adapter = list.getAdapter();
        RecyclerView.ViewHolder holder = adapter.createViewHolder(list, adapter.getItemViewType(position));
        adapter.bindViewHolder(holder, position);
        return holder.itemView;
    }
    private android.view.View rowA() {
        pick(instructor(), 1); assertEquals(1, count());
        return row(0);
    }
    private void discardStarted() {
        while (Shadows.shadowOf(activity).getNextStartedActivity() != null) { }
    }
    /** Chọn một mục trong menu ⋮ của môn A rồi trả về hộp thoại vừa mở. */
    private AlertDialog menu(int item) {
        rowA().findViewById(R.id.btnMoreOptions).performClick();
        android.widget.PopupMenu popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu();
        Shadows.shadowOf(popup).getOnMenuItemClickListener().onMenuItemClick(popup.getMenu().findItem(item));
        idle();
        return (AlertDialog) ShadowAlertDialog.getLatestDialog();
    }
    private void press(AlertDialog dialog) {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick(); idle();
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
    @Test public void deletionCommitsChildrenAndActorHistoryTogether() {
        seedDeletionChildren(); launch("one@example.invalid",null); press(menu(R.id.action_delete_subject));
        assertEquals(0,rows("subjects","subject_id='A'"));
        assertEquals(0,rows("enrollments","subject_id='A'"));
        assertEquals(0,rows("checkin_history","subject_id='A'"));
        try (android.database.Cursor c=db.getReadableDatabase().rawQuery(
                "SELECT actor_id,target_id,subject_id FROM local_mutation_events WHERE action='SUBJECT_DELETE'",null)) {
            assertTrue(c.moveToFirst()); assertEquals(first,c.getString(0));
            assertEquals("A",c.getString(1)); assertEquals("A",c.getString(2)); assertFalse(c.moveToNext());
        }
    }
    private void assertNothingDeleted() {
        assertEquals(1,rows("subjects","subject_id='A'"));
        assertEquals(1,rows("enrollments","subject_id='A'"));
        assertEquals(1,rows("checkin_history","subject_id='A'"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionAuditFailurePreservesSubjectAndChildren() {
        seedDeletionChildren(); launch("super@example.invalid",null);
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_deny_delete_event BEFORE INSERT ON local_mutation_events BEGIN SELECT RAISE(ABORT,'QA audit unavailable'); END");
        press(menu(R.id.action_delete_subject)); assertNothingDeleted();
    }
    @Test public void deletionParentFailurePreservesChildren() {
        seedDeletionChildren(); launch("super@example.invalid",null);
        db.getWritableDatabase().execSQL("CREATE TRIGGER qa_deny_subject_delete BEFORE DELETE ON subjects BEGIN SELECT RAISE(ABORT,'QA delete unavailable'); END");
        press(menu(R.id.action_delete_subject)); assertNothingDeleted();
    }
    @Test public void openDeleteDialogRejectsSameEmailNewSession() {
        seedDeletionChildren(); launch("super@example.invalid",null);
        AlertDialog dialog=menu(R.id.action_delete_subject);
        AccessPolicy.signOut(); AccessPolicy.signIn("super@example.invalid");
        press(dialog); assertNothingDeleted();
    }
    @Test public void openDeleteDialogRejectsDifferentAuthorizedPrincipal() {
        seedDeletionChildren(); launch("super@example.invalid",null);
        AlertDialog dialog=menu(R.id.action_delete_subject);
        AccessPolicy.signIn("one@example.invalid");
        press(dialog); assertNothingDeleted();
    }
    @Test public void openDeleteDialogRejectsRevokedAssignment() {
        seedDeletionChildren(); launch("one@example.invalid",null);
        AlertDialog dialog=menu(R.id.action_delete_subject);
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=? WHERE subject_id='A'",new Object[]{second});
        press(dialog); assertNothingDeleted();
    }
    @Test public void deletionMissingTargetDoesNotInventHistory() {
        launch("super@example.invalid",null);
        AlertDialog dialog=menu(R.id.action_delete_subject);
        db.getWritableDatabase().delete("subjects","subject_id=?",new String[]{"A"});
        press(dialog); assertFalse(db.deleteSubject("A"));
        assertEquals(0,rows("local_mutation_events","action='SUBJECT_DELETE'"));
    }
    @Test public void deletionRespectsOuterRollback() {
        seedDeletionChildren();
        android.database.sqlite.SQLiteDatabase connection=db.getWritableDatabase();
        connection.beginTransaction();
        try { assertTrue(db.deleteSubject("A")); }
        finally { connection.endTransaction(); }
        assertNothingDeleted();
    }
    @Test public void duplicateNamesStayDistinctAndFiltersIntersectAccentInsensitiveSearch() {
        launch("super@example.invalid",null);
        assertEquals(3,count());
        assertEquals(3,instructor().getCount());
        assertNotEquals(instructor().getItemAtPosition(1).toString(), instructor().getItemAtPosition(2).toString());
        search().setText("giai tich"); assertEquals(2,count());
        pick(instructor(), 1); assertEquals(1,count());
        pick(assignment(), 2); assertEquals(0,count());
        pick(instructor(), 0); search().setText(""); assertEquals(1,count());
        pick(assignment(), 1); assertEquals(2,count());
    }
    @Test public void recreationRestoresStableInstructorSearchAndAssignment() {
        launch("super@example.invalid",null);
        pick(instructor(), 2); pick(assignment(), 1); search().setText("giai");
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
        search().setText(""); pick(assignment(), 2); assertEquals(0,count());
    }
    @Test public void missingRestoredInstructorFallsBackToAllWithinScope() {
        launch("super@example.invalid",null);
        pick(instructor(), 2); pick(assignment(), 1); assertEquals(1,count());
        Bundle state=new Bundle(); controller.saveInstanceState(state).destroy(); controller=null;
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=NULL WHERE subject_id='B'");
        launch("super@example.invalid",state);
        assertEquals(0,instructor().getSelectedItemPosition()); assertEquals(1,count());
    }

    private String instructorOfA() {
        try (android.database.Cursor row=db.getSubjectById("A")) {
            assertTrue(row.moveToFirst());
            return row.getString(row.getColumnIndexOrThrow(DatabaseHelper.COL_SUBJECT_INSTRUCTOR_ID));
        }
    }
    @Test public void assignmentDialogCannotWriteAfterPrincipalChanges() {
        launch("super@example.invalid",null);
        AlertDialog dialog=menu(R.id.action_assign_instructor);
        assertTrue(db.insertSuperAdmin("other@example.invalid", "test-password", "Other", "", "", "", null, ""));
        AccessPolicy.signIn("other@example.invalid");
        press(dialog); assertEquals(first,instructorOfA());
        assertEquals(activity.getString(R.string.subject_access_changed),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
    }
    @Test public void assignmentDialogCannotWriteAfterCourseDeleted() {
        launch("super@example.invalid",null);
        AlertDialog dialog=menu(R.id.action_assign_instructor);
        db.getWritableDatabase().delete("subjects","subject_id=?",new String[]{"A"});
        press(dialog);
        assertEquals(activity.getString(R.string.subject_access_changed),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
    }
    @Test public void localAssignmentReportsLocalSave() {
        launch("super@example.invalid",null);
        press(menu(R.id.action_assign_instructor));
        assertEquals(activity.getString(R.string.subject_assignment_saved),
                org.robolectric.shadows.ShadowToast.getTextOfLatestToast());
    }

    @Test public void termMenusForServerSuperAdmin() {
        termMenus(true, true);
    }

    @Test public void termMenusForAssignedLecturer() {
        termMenus(true, false);
    }

    @Test public void termMenusHiddenForLocalSuperAdmin() {
        termMenus(false, true);
    }

    private void termMenus(boolean server, boolean admin) {
        prefs().setServerUrl("http://127.0.0.1:1/");
        prefs().setServerMode(server);
        prefs().setAuthToken("fixture");
        String email = admin ? "super@example.invalid" : "one@example.invalid";
        launch(email, null);
        rowA().findViewById(R.id.btnMoreOptions).performClick();
        android.widget.PopupMenu popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu();
        assertEquals(server && admin, popup.getMenu().findItem(R.id.action_class_accounts).isVisible());
        popup.dismiss();
        Intent intent = new Intent(activity, StudentListActivity.class)
                .putExtra("USER_EMAIL", email).putExtra("subject_id", "A");
        ActivityController<StudentListActivity> list = Robolectric.buildActivity(StudentListActivity.class, intent).setup();
        StudentListTestAwait.loaded(list.get());
        list.get().findViewById(R.id.btnCourseMore).performClick();
        AlertDialog dialog = (AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        android.widget.ListAdapter labels = dialog.getListView().getAdapter();
        boolean accounts = false, review = false;
        for (int i = 0; i < labels.getCount(); i++) {
            String label = labels.getItem(i).toString();
            accounts |= label.equals("Tạo tài khoản cho lớp");
            review |= label.startsWith("Duyệt khuôn mặt");
        }
        assertEquals(server && admin, accounts);
        assertEquals(server, review);
        dialog.dismiss();
        list.pause().stop().destroy();
        if (server && !admin) {
            assertFalse(TermApi.allowed(activity, "B", false));
            assertFalse(TermApi.allowed(activity, "A", true));
            assertTrue(Robolectric.buildActivity(ClassAccountsActivity.class,
                    TermApi.intent(activity, "A", true)).create().get().isFinishing());
            assertTrue(Robolectric.buildActivity(FaceReviewActivity.class,
                    TermApi.intent(activity, "B", false)).create().get().isFinishing());
        }
        Intent stale = TermApi.intent(activity, "A", false);
        AccessPolicy.signOut();
        assertFalse(TermApi.allowed(activity, "A", false));
        assertFalse(TermApi.allowed(activity, "A", true));
        assertTrue(Robolectric.buildActivity(FaceReviewActivity.class, stale).create().get().isFinishing());
    }

    @Test public void qrEntriesAreHiddenInLocalMode() {
        assertQrEntries(false);
    }

    @Test public void qrEntriesAreAvailableForAssignedServerLecturerOnly() {
        prefs().setServerUrl("http://127.0.0.1:1/");
        prefs().setServerMode(true);
        prefs().setAuthToken("fixture");
        assertQrEntries(true);
        assertFalse(QrAttendanceActivity.available(activity, "B"));
        assertTrue(Robolectric.buildActivity(QrAttendanceActivity.class,
                QrAttendanceActivity.intent(activity, "B")).create().get().isFinishing());
        Intent stale = QrAttendanceActivity.intent(activity, "A");
        AccessPolicy.signIn("super@example.invalid");
        assertTrue(QrAttendanceActivity.available(activity, "B"));
        assertTrue(Robolectric.buildActivity(QrAttendanceActivity.class, stale).create().get().isFinishing());
    }

    private void assertQrEntries(boolean server) {
        launch("one@example.invalid", null);
        rowA().findViewById(R.id.btnMoreOptions).performClick();
        android.widget.PopupMenu popup = org.robolectric.shadows.ShadowPopupMenu.getLatestPopupMenu();
        assertEquals(server, popup.getMenu().findItem(R.id.action_qr_attendance).isVisible());
        assertEquals(!server, popup.getMenu().findItem(R.id.qr_local_hint).isVisible());
        popup.dismiss();

        Intent intent = new Intent(activity, StudentListActivity.class)
                .putExtra("USER_EMAIL", "one@example.invalid").putExtra("subject_id", "A");
        ActivityController<StudentListActivity> list = Robolectric.buildActivity(StudentListActivity.class, intent).setup();
        StudentListTestAwait.loaded(list.get());
        assertEquals(server ? android.view.View.VISIBLE : android.view.View.GONE,
                list.get().findViewById(R.id.btnQrAttendance).getVisibility());
        list.pause().stop().destroy();
    }

    private static final int[] ROUTES={R.id.btnViewStudents,R.id.subjectDetailLegacyReports,R.id.btnImportStudents};
    @Test public void rowButtonsOpenTheScreensOfThatSubject() {
        launch("one@example.invalid",null);
        Class<?>[] screens={StudentListActivity.class,AttendanceManagementActivity.class,ImportCsvActivity.class};
        android.view.View row=rowA(); discardStarted();
        for (int i=0;i<ROUTES.length;i++) {
            row.findViewById(ROUTES[i]).performClick(); idle();
            Intent route=Shadows.shadowOf(activity).getNextStartedActivity();
            assertNotNull(route); assertEquals(screens[i].getName(),route.getComponent().getClassName());
            assertEquals("A",route.getStringExtra("subject_id"));
            assertEquals("one@example.invalid",route.getStringExtra("USER_EMAIL"));
        }
    }
    private void assertRoutesBlocked(android.view.View row) {
        discardStarted();
        for (int route:ROUTES) row.findViewById(route).performClick();
        idle(); assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }
    @Test public void rowButtonsAreBlockedAfterAssignmentRevoked() {
        launch("one@example.invalid",null); android.view.View row=rowA();
        db.getWritableDatabase().execSQL("UPDATE subjects SET instructor_id=? WHERE subject_id='A'",new Object[]{second});
        assertRoutesBlocked(row);
    }
    @Test public void rowButtonsAreBlockedForAnotherPrincipal() {
        launch("one@example.invalid",null); android.view.View row=rowA();
        AccessPolicy.signIn("super@example.invalid"); assertRoutesBlocked(row);
    }
    @Test public void rowButtonsAreBlockedForDeletedCourse() {
        launch("super@example.invalid",null); android.view.View row=rowA();
        db.getWritableDatabase().delete("subjects","subject_id=?",new String[]{"A"}); assertRoutesBlocked(row);
    }
    @Test public void rowButtonsAreBlockedAfterServerChanged() {
        launch("one@example.invalid",null); android.view.View row=rowA();
        prefs().setServerUrl("https://other.example.invalid"); assertRoutesBlocked(row);
    }
}
