package com.iritech.irissample;

import android.app.Activity;
import android.content.ContentValues;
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
public class StudentNavigationRobolectricTest {
    @After public void cleanup() { DatabaseHelper.resetInstance(); }

    @Test public void studentMenuOpensListOnSingleClick() {
        Intent start = new Intent().putExtra("USER_EMAIL", "qa@example.invalid").putExtra("USER_ROLE", "ADMIN");
        MainActivity activity = Robolectric.buildActivity(MainActivity.class, start).setup().get();
        assertTrue(activity.findViewById(R.id.cardSinhVien).performClick());
        Intent launched = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(StudentListActivity.class.getName(), launched.getComponent().getClassName());
    }

    @Test public void repeatedStudentMenuClicksOpenOnlyOneList() {
        Intent start = new Intent().putExtra("USER_EMAIL", "qa@example.invalid").putExtra("USER_ROLE", "ADMIN");
        MainActivity activity = Robolectric.buildActivity(MainActivity.class, start).setup().get();
        Intent initial;
        while ((initial = Shadows.shadowOf(activity).getNextStartedActivity()) != null) {
            assertEquals("android.content.pm.action.REQUEST_PERMISSIONS", initial.getAction());
        }
        for (int i = 0; i < 20; i++) {
            activity.findViewById(R.id.cardSinhVien).performClick();
        }
        Intent launched = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(StudentListActivity.class.getName(), launched.getComponent().getClassName());
        assertEquals("qa@example.invalid", launched.getStringExtra("USER_EMAIL"));
        assertEquals("ADMIN", launched.getStringExtra("USER_ROLE"));
        assertFalse(launched.hasExtra("subject_id"));
        assertNull(Shadows.shadowOf(activity).getNextStartedActivity());
    }

    @Test public void importButtonOpensCsvScreenWithSubject() {
        Intent start = new Intent().putExtra("subject_id", "SUBJECT_1");
        StudentListActivity activity = Robolectric.buildActivity(StudentListActivity.class, start).setup().get();
        assertTrue(activity.findViewById(R.id.btnImportCsv).performClick());
        Intent launched = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(ImportCsvActivity.class.getName(), launched.getComponent().getClassName());
        assertEquals("SUBJECT_1", launched.getStringExtra("subject_id"));
    }

    @Test public void csvPickerCancelLeavesButtonEnabled() {
        ImportCsvActivity activity = Robolectric.buildActivity(ImportCsvActivity.class).setup().get();
        View button = activity.findViewById(R.id.btnChooseCsv);
        assertTrue(button.performClick());
        Intent picker = Shadows.shadowOf(activity).getNextStartedActivity();
        assertEquals(Intent.ACTION_OPEN_DOCUMENT, picker.getAction());
        assertEquals("*/*", picker.getType());
        assertFalse(picker.hasExtra(Intent.EXTRA_MIME_TYPES));
        assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
        activity.onActivityResult(1, Activity.RESULT_CANCELED, null);
        assertTrue(button.isEnabled());
    }

    @Test public void successfulCsvImportReloadsStudentList() {
        StudentListActivity activity = Robolectric.buildActivity(StudentListActivity.class).setup().get();
        assertFalse(activity.studentIds.contains("QA_IMPORT_REFRESH"));

        ContentValues student = new ContentValues();
        student.put(DatabaseHelper.COL_STUDENT_ID, "QA_IMPORT_REFRESH");
        student.put(DatabaseHelper.COL_FULL_NAME, "QA Import Refresh");
        DatabaseHelper.getInstance(activity).getWritableDatabase()
                .insertOrThrow(DatabaseHelper.TABLE_STUDENTS, null, student);

        activity.onActivityResult(1001, Activity.RESULT_OK, null);
        assertTrue(activity.studentIds.contains("QA_IMPORT_REFRESH"));
    }
}
