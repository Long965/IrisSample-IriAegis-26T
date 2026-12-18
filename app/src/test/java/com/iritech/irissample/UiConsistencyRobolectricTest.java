package com.iritech.irissample;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, application = android.app.Application.class)
public class UiConsistencyRobolectricTest {
    @Test public void defaultTextLayoutsInflateAndRowsAlign() throws Exception { check(1f); }
    @Test public void largeTextLayoutsInflateAndRowsAlign() throws Exception { check(1.4f); }

    private void check(float scale) throws Exception {
        Context app = RuntimeEnvironment.getApplication();
        Configuration config = new Configuration(app.getResources().getConfiguration());
        config.fontScale = scale;
        Context context = new ContextThemeWrapper(app.createConfigurationContext(config), R.style.AppTheme_StudentDetail);
        String[] names = {"activity_main", "item_subject", "item_student", "activity_add_student", "activity_add_subject", "activity_admin_detail",
                "activity_admin_list", "activity_attendance_management", "activity_backup_restore",
                "activity_face_capture", "activity_forgot_password", "activity_login", "activity_mock_checkin",
                "activity_profile", "activity_register_admin", "activity_server_settings",
                "activity_student_list", "activity_student_management", "best_image_dialog",
                "dialog_add_edit_student", "dialog_subject_detail", "activity_reset_password",
                "activity_student_detail", "activity_attendance_warning", "item_attendance_warning", "activity_subject_list",
                "dialog_student_attendance_stats", "item_admin", "item_student_mgmt",
                "item_email_recipient", "item_attendance_record", "item_instructor_dropdown",
                "item_instructor_selected", "item_audit_entry", "activity_test", "fragment_subjects",
                "home_loading", "home_schedule_action", "home_schedule_link", "view_bottom_nav"};
        int width = Math.round(320 * context.getResources().getDisplayMetrics().density);
        int height = Math.round(800 * context.getResources().getDisplayMetrics().density);
        for (String name : names) {
            int id = context.getResources().getIdentifier(name, "layout", context.getPackageName());
            View screen = LayoutInflater.from(context).inflate(id, null);
            if (name.equals("activity_main")) {
                for (int cardId : new int[]{R.id.cardMonHoc, R.id.cardSinhVien,
                        R.id.cardQuanLyAdmin, R.id.cardMockCheckin}) {
                    View card = screen.findViewById(cardId);
                    assertTrue(card instanceof androidx.cardview.widget.CardView);
                    card.setVisibility(View.VISIBLE);
                    assertTrue(card.isClickable());
                }
            }
            if (name.equals("activity_student_management")) {
                android.widget.Button importButton = screen.findViewById(R.id.btnImportCsv);
                assertEquals("secondary import label contrast",
                        androidx.core.content.ContextCompat.getColor(context, R.color.colorPrimaryDark),
                        importButton.getCurrentTextColor());
            }
            screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
            screen.layout(0, 0, width, height);
            rows(screen, name);
            if (!name.equals("activity_test")) {
                File folder = new File("../artifacts/phase1/whole-ui-20261209-renders/" + scale);
                assertTrue(folder.isDirectory() || folder.mkdirs());
                Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                screen.draw(new Canvas(bitmap));
                try (FileOutputStream stream = new FileOutputStream(new File(folder, name + ".png"))) {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
                }
                if (name.equals("activity_student_list")) {
                    int collapsedHeight = screen.findViewById(R.id.listViewStudents).getHeight();
                    screen.findViewById(R.id.layoutRosterFiles).setVisibility(View.VISIBLE);
                    ((android.widget.Button) screen.findViewById(R.id.btnRosterCsv))
                            .setCompoundDrawablesRelativeWithIntrinsicBounds(0, 0, R.drawable.ic_ui_expand_less, 0);
                    screen.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.EXACTLY));
                    screen.layout(0, 0, width, height);
                    rows(screen, name);
                    assertTrue(screen.findViewById(R.id.listViewStudents).getHeight() < collapsedHeight);
                    screen.draw(new Canvas(bitmap));
                    try (FileOutputStream stream = new FileOutputStream(new File(folder, name + "_csv.png"))) {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream));
                    }
                }
                bitmap.recycle();
            }
        }
    }

    private void rows(View view, String name) {
        if ((view instanceof android.widget.Button || view instanceof android.widget.EditText)
                && view.getVisibility() == View.VISIBLE && view.getHeight() > 0) {
            android.widget.TextView control = (android.widget.TextView) view;
            if (control.getLayout() != null && control.length() > 0) {
                String id = view.getId() == View.NO_ID ? view.getClass().getSimpleName()
                        : view.getResources().getResourceEntryName(view.getId());
                assertTrue(name + "/" + id + " text must fit vertically",
                        view.getHeight() >= control.getLayout().getHeight()
                                + control.getCompoundPaddingTop() + control.getCompoundPaddingBottom());
            }
        }
        if (view instanceof EqualHeightButtonRow && view.getVisibility() == View.VISIBLE) {
            ViewGroup group = (ViewGroup) view;
            int top = -1, bottom = -1;
            for (int i = 0; i < group.getChildCount(); i++) {
                View child = group.getChildAt(i);
                if (child.getVisibility() == View.GONE || child.getHeight() == 0) continue;
                if (top >= 0) {
                    assertEquals(name + " button tops", top, child.getTop());
                    assertEquals(name + " button bottoms", bottom, child.getBottom());
                }
                top = child.getTop(); bottom = child.getBottom();
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) rows(group.getChildAt(i), name);
        }
    }

    @Test public void sharedCardRadiusAndAccentColorsStayConsistentInBothThemes() {
        Context app = RuntimeEnvironment.getApplication();
        int cardRadius = app.getResources().getDimensionPixelSize(R.dimen.ui_card_radius);
        for (int nightMode : new int[]{Configuration.UI_MODE_NIGHT_NO, Configuration.UI_MODE_NIGHT_YES}) {
            Configuration config = new Configuration(app.getResources().getConfiguration());
            config.uiMode = (config.uiMode & ~Configuration.UI_MODE_NIGHT_MASK) | nightMode;
            Context context = new ContextThemeWrapper(
                    app.createConfigurationContext(config), R.style.AppTheme_StudentDetail);

            View subject = LayoutInflater.from(context).inflate(R.layout.item_subject, null, false);
            assertEquals(cardRadius,
                    Math.round(((com.google.android.material.card.MaterialCardView) subject).getRadius()));
            View student = LayoutInflater.from(context).inflate(R.layout.item_student_mgmt, null, false);
            assertEquals(cardRadius,
                    Math.round(((androidx.cardview.widget.CardView) student).getRadius()));

            int accentText = androidx.core.content.ContextCompat.getColor(context, R.color.colorPrimaryDark);
            int accentSurface = androidx.core.content.ContextCompat.getColor(context, R.color.cardAccentTeal);
            assertTrue("accent text remains readable on its surface in both themes",
                    androidx.core.graphics.ColorUtils.calculateContrast(accentText, accentSurface) >= 4.5);
            int badgeSurface = androidx.core.content.ContextCompat.getColor(context, R.color.colorPrimary);
            assertTrue("role badge keeps readable white text in both themes",
                    androidx.core.graphics.ColorUtils.calculateContrast(
                            android.graphics.Color.WHITE, badgeSurface) >= 4.5);
        }
    }
}
