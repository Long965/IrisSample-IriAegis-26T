package com.iritech.irissample;

import android.content.Context;
import android.content.Intent;
import android.graphics.Rect;
import android.os.Looper;
import android.view.View;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.widget.ListPopupWindow;
import com.iritech.irissample.database.face.FaceDatabase;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import org.robolectric.util.ReflectionHelpers;
import static org.junit.Assert.*;

/** Popup bounds at narrow width, without a device or real accounts. */
@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, qualifiers = "w320dp-h640dp", application = android.app.Application.class)
public class SubjectFormDropdownRobolectricTest {
    private static final String EMAIL = "subject-ui@example.invalid";
    private static final String LONG_NAME = "Lecturer with a deliberately long display name for narrow screens and large fonts";
    private ActivityController<AddSubjectActivity> controller;
    private DatabaseHelper db;
    private String teacherId;

    @Before public void setup() {
        Context context = RuntimeEnvironment.getApplication();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        context.deleteDatabase("attendance.db");
        context.getSharedPreferences("attendance_sync_preferences", 0).edit().clear().commit();
        db = DatabaseHelper.getInstance(context);
        assertTrue(db.insertSuperAdmin(EMAIL, "fixture-only", "Subject QA", "", "", "", null, ""));
        AccessPolicy.signIn(EMAIL);
        assertTrue(db.insertAdmin("long-teacher@example.invalid", "fixture-only", LONG_NAME,
                "", "", "", null, "", "QA-LONG"));
        teacherId = db.getAdminIdByEmail("long-teacher@example.invalid");
    }

    @After public void cleanup() {
        if (controller != null) controller.pause().stop().destroy();
        AccessPolicy.signOut(); FaceDatabase.closeInstance(); DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    private AddSubjectActivity launch(boolean edit) {
        if (edit) assertTrue(db.createSubject("UI-COURSE", "Course QA", null,
                db.getAdminIdByEmail(EMAIL), teacherId) > 0);
        Intent intent = new Intent().putExtra("USER_EMAIL", EMAIL).putExtra("MODE", edit ? "EDIT" : "ADD");
        if (edit) intent.putExtra("SUBJECT_ID", "UI-COURSE");
        controller = Robolectric.buildActivity(AddSubjectActivity.class, intent).setup().visible();
        AddSubjectActivity activity = controller.get();
        int width = Math.round(320 * activity.getResources().getDisplayMetrics().density);
        int height = Math.round(640 * activity.getResources().getDisplayMetrics().density);
        View decor = activity.getWindow().getDecorView();
        decor.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, width, height);
        return activity;
    }

    @Test public void longInstructorPopupFitsNarrowWindowAndWrapsNames() {
        AddSubjectActivity activity = launch(false);
        Spinner spinner = activity.findViewById(R.id.spinnerInstructor);
        assertTrue(spinner.getWidth() > 0);
        spinner.requestRectangleOnScreen(new Rect(0, 0, spinner.getWidth(), spinner.getHeight()), true);
        assertTrue(spinner.performClick());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        ListPopupWindow popup = ReflectionHelpers.getField(spinner, "mPopup");
        assertTrue(popup.isShowing());
        int available = activity.getWindow().getDecorView().getWidth();
        assertTrue("Popup must fit the window", popup.getWidth() <= available);
        assertTrue("Popup must follow the field rather than long text", popup.getWidth() <= spinner.getWidth() + 32);
        int index = 0;
        while (!spinner.getItemAtPosition(index).toString().contains(LONG_NAME)) index++;
        TextView row = (TextView) spinner.getAdapter().getDropDownView(index, null, popup.getListView());
        row.measure(View.MeasureSpec.makeMeasureSpec(spinner.getWidth(), View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        assertTrue(row.getLineCount() > 1);
        assertTrue(row.getText().toString().contains("QA-LONG"));
        popup.dismiss();
    }

    @Test public void editFormKeepsAssignedInstructorAndShowsEditTitle() {
        AddSubjectActivity activity = launch(true);
        Spinner spinner = activity.findViewById(R.id.spinnerInstructor);
        assertTrue(spinner.getSelectedItem().toString().contains(LONG_NAME));
        assertEquals(activity.getString(R.string.subject_form_edit_title),
                ((TextView) activity.findViewById(R.id.subjectFormTitle)).getText().toString());
        assertFalse(activity.findViewById(R.id.edtSubjectId).isEnabled());
    }
}
