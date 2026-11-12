package com.iritech.irissample;

import android.content.Intent;
import android.view.View;
import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class NavigationStateRobolectricTest {
    @After public void cleanup() { DatabaseHelper.resetInstance(); }

    private MainActivity main(String role) {
        Intent start = new Intent().putExtra("USER_EMAIL", "qa@example.invalid").putExtra("USER_ROLE", role);
        return Robolectric.buildActivity(MainActivity.class, start).setup().get();
    }

    private Intent nextScreen(MainActivity activity, Class<?> screen) {
        Intent next;
        while ((next = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            if (next.getComponent() != null && screen.getName().equals(next.getComponent().getClassName())) return next;
        }
        return null;
    }

    @Test public void subjectMenuPassesSignedInEmail() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.cardMonHoc).performClick());
        Intent opened = nextScreen(activity, SubjectListActivity.class);
        assertNotNull(opened);
        assertEquals("qa@example.invalid", opened.getStringExtra("USER_EMAIL"));
    }

    @Test public void studentMenuPassesRoleAndEmail() {
        MainActivity activity = main("ADMIN");
        assertTrue(activity.findViewById(R.id.cardSinhVien).performClick());
        Intent opened = nextScreen(activity, StudentListActivity.class);
        assertNotNull(opened);
        assertEquals("qa@example.invalid", opened.getStringExtra("USER_EMAIL"));
        assertEquals("ADMIN", opened.getStringExtra("USER_ROLE"));
    }

    @Test public void adminMenuIsHiddenForRegularAdmin() {
        MainActivity activity = main("ADMIN");
        assertEquals(View.GONE, activity.findViewById(R.id.cardQuanLyAdmin).getVisibility());
    }

    @Test public void allStudentsImportDoesNotInventSubjectId() {
        StudentListActivity activity = Robolectric.buildActivity(StudentListActivity.class).setup().get();
        assertTrue(activity.findViewById(R.id.btnImportCsv).performClick());
        Intent opened = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ImportCsvActivity.class.getName(), opened.getComponent().getClassName());
        assertFalse(opened.hasExtra("subject_id"));
    }
}
