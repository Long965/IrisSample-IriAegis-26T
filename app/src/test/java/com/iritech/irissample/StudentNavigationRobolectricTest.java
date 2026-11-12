package com.iritech.irissample;

import android.app.Activity;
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
        assertTrue(picker.hasCategory(Intent.CATEGORY_OPENABLE));
        activity.onActivityResult(1, Activity.RESULT_CANCELED, null);
        assertTrue(button.isEnabled());
    }
}
