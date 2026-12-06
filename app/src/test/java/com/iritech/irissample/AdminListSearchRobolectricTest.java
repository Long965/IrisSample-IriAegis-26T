package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.view.View;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AdminListSearchRobolectricTest {
    private static final String SUPER = "super-list@example.invalid";
    private static final String OTHER = "other-super-list@example.invalid";
    private static final String TEACHER = "dat-list@example.invalid";
    private Context context;
    private DatabaseHelper db;
    private AndroidSyncPrefs prefs;
    private ActivityController<AdminListActivity> controller;

    @Before public void setup() {
        context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut();
        prefs = new AndroidSyncPrefs(context);
        prefs.setServerMode(false); prefs.setServerUrl(""); prefs.setServerAccountId(null);
        prefs.setScopeSignature(null); prefs.setScopeInvalid(false); prefs.setAccountTransitionPending(false);
        DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(SUPER, "test-only-password", "Super QA", "", "", "", null, ""));
        AccessPolicy.signIn(SUPER);
        assertTrue(db.insertSuperAdmin(OTHER, "test-only-password", "Other Super QA", "", "", "", null, ""));
        assertTrue(db.insertAdmin(TEACHER, "test-only-password", "Nguyễn Văn Đạt", "", "", "", null, "", "GV123456789"));
        assertTrue(db.insertAdmin("mai-list@example.invalid", "test-only-password", "Trần Mai", "", "", "", null, "", null));
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); DatabaseHelper.resetInstance(); context.deleteDatabase("attendance.db");
    }

    private AdminListActivity open() {
        controller = Robolectric.buildActivity(AdminListActivity.class,
                new Intent().putExtra("USER_EMAIL", SUPER)).setup();
        return controller.get();
    }
    private ListView list(AdminListActivity screen) { return screen.findViewById(R.id.listViewAdmins); }
    private void query(AdminListActivity screen, String text) {
        ((EditText) screen.findViewById(R.id.editSearchAdmin)).setText(text);
    }
    private String count(AdminListActivity screen) {
        return ((TextView) screen.findViewById(R.id.textAdminCount)).getText().toString();
    }

    @Test public void searchesNameWithoutAccentsCodeAndEmailAndClears() {
        AdminListActivity screen = open();
        assertEquals(2, list(screen).getCount());
        query(screen, " NGUYEN VAN DAT "); assertEquals(1, list(screen).getCount());
        assertEquals("Giảng viên: 1 / 2", count(screen));
        query(screen, "gv123456789"); assertEquals(1, list(screen).getCount());
        query(screen, "MAI-LIST@"); assertEquals(1, list(screen).getCount());
        query(screen, "  "); assertEquals(2, list(screen).getCount());
        query(screen, "super-list@"); assertEquals(0, list(screen).getCount());
    }

    @Test public void noMatchAndNoAccountsHaveDistinctEmptyStates() {
        AdminListActivity screen = open();
        query(screen, "no-match");
        assertEquals(View.GONE, list(screen).getVisibility());
        TextView empty = screen.findViewById(R.id.textViewEmpty);
        assertEquals(context.getString(R.string.admin_search_empty), empty.getText().toString());
        db.getWritableDatabase().execSQL("DELETE FROM admin WHERE role='ADMIN'");
        controller.pause().resume();
        assertEquals(context.getString(R.string.admin_list_empty), empty.getText().toString());
        assertEquals("Giảng viên: 0 / 0", count(screen));
    }

    @Test public void querySurvivesRecreationAndReloadKeepsFilter() {
        AdminListActivity screen = open(); query(screen, "dat-list");
        controller.recreate(); screen = controller.get();
        assertEquals("dat-list", ((EditText) screen.findViewById(R.id.editSearchAdmin)).getText().toString());
        assertEquals(1, list(screen).getCount());
        assertTrue(db.insertAdmin("dat-list-new@example.invalid", "test-only-password", "New QA", "", "", "", null, "", "GV987654321"));
        controller.pause().resume();
        assertEquals(2, list(screen).getCount()); assertEquals("Giảng viên: 2 / 3", count(screen));
    }

    @Test public void filteredRowOpensItsActualTeacherAndAddAndImportRoutesRemain() {
        AdminListActivity screen = open(); query(screen, "gv123456789");
        View row = list(screen).getAdapter().getView(0, null, list(screen)); row.performClick();
        Intent detail = Shadows.shadowOf(screen).getNextStartedActivity();
        assertEquals(AdminDetailActivity.class.getName(), detail.getComponent().getClassName());
        assertEquals(TEACHER, detail.getStringExtra("TARGET_ADMIN_EMAIL"));
        assertEquals(SUPER, detail.getStringExtra("SUPER_ADMIN_EMAIL"));
        assertEquals(SUPER, detail.getBundleExtra(AdminDetailActivity.IDENTITY).getString("email"));
        screen.findViewById(R.id.buttonAddAdmin).performClick();
        Intent add = Shadows.shadowOf(screen).getNextStartedActivity();
        assertEquals(RegisterAdminActivity.class.getName(), add.getComponent().getClassName());
        assertEquals("CREATE_ADMIN", add.getStringExtra("MODE"));
        screen.findViewById(R.id.buttonImportAdminCsv).performClick();
        Intent picker = Shadows.shadowOf(screen).getNextStartedActivity();
        assertEquals(TeacherCsvImportActivity.class.getName(), picker.getComponent().getClassName());
        assertEquals(SUPER, picker.getStringExtra("USER_EMAIL"));
        assertEquals(SUPER, picker.getBundleExtra(TeacherCsvImportActivity.IDENTITY).getString("email"));
    }

    @Test public void anotherSuperCannotUseOldScreenOrPreviouslyBoundRow() {
        AdminListActivity screen = open();
        View row = list(screen).getAdapter().getView(0, null, list(screen));
        AccessPolicy.signIn(OTHER);
        assertTrue(AccessPolicy.can(db, AccessPolicy.Action.ADMIN_MANAGE, null));
        row.performClick();
        screen.findViewById(R.id.buttonAddAdmin).performClick();
        screen.findViewById(R.id.buttonImportAdminCsv).performClick();
        assertNull(Shadows.shadowOf(screen).getNextStartedActivity());
        assertTrue(screen.isFinishing()); assertEquals(0, list(screen).getCount());
    }

    @Test public void changedScopeClearsScreenOnSearch() {
        AdminListActivity screen = open();
        prefs.setScopeSignature("changed-scope"); query(screen, "dat");
        assertTrue(screen.isFinishing()); assertEquals(0, list(screen).getCount());
    }

    @Test public void recreationRetainsOriginalServerIdentity() {
        AdminListActivity screen = open();
        prefs.setServerUrl("https://other.example.invalid/api");
        controller.recreate(); screen = controller.get();
        assertTrue(screen.isFinishing());
    }

    @Test public void logoutDeniesResume() {
        AdminListActivity screen = open(); AccessPolicy.signOut();
        controller.pause().resume(); assertTrue(screen.isFinishing());
        assertEquals(0, list(screen).getCount());
    }

    @Test public void roleRevocationDeniesResume() {
        AdminListActivity screen = open();
        db.getWritableDatabase().execSQL("UPDATE admin SET role='ADMIN' WHERE email=?", new Object[]{SUPER});
        controller.pause().resume(); assertTrue(screen.isFinishing());
        assertEquals(0, list(screen).getCount());
    }

    @Test public void repositoryProjectionExcludesPasswordsAndRejectsTeacher() {
        try (Cursor rows = db.getAllAdmins()) {
            assertEquals(6, rows.getColumnCount()); assertEquals(2, rows.getCount());
            assertEquals(-1, rows.getColumnIndex(DatabaseHelper.COL_ADMIN_PASSWORD));
        }
        AccessPolicy.signIn(TEACHER);
        try (Cursor ignored = db.getAllAdmins()) { fail("Teacher cannot read admin directory"); }
        catch (SecurityException expected) { }
        controller = Robolectric.buildActivity(AdminListActivity.class,
                new Intent().putExtra("USER_EMAIL", TEACHER)).setup();
        assertTrue(controller.get().isFinishing());
    }
}
