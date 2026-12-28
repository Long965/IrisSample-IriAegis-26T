package com.iritech.irissample;

import android.app.Activity;
import android.app.AlertDialog;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowAlertDialog;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RoleGuideRobolectricTest {
    private static void read(View v, StringBuilder labels) {
        if (v instanceof TextView) labels.append(((TextView) v).getText()).append(' ');
        if (v instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) v;
            for (int i = 0; i < group.getChildCount(); i++) read(group.getChildAt(i), labels);
        }
    }

    private static String guide(Activity owner, String role) {
        RoleGuide.show(owner, role);
        AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
        assertTrue(dialog.isShowing());
        StringBuilder labels = new StringBuilder();
        read(dialog.getWindow().getDecorView(), labels);
        dialog.dismiss();
        return labels.toString();
    }

    private void checkOverview() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity owner = controller.get();
            RoleGuide.showOverview(owner);
            AlertDialog dialog = ShadowAlertDialog.getLatestAlertDialog();
            View root = dialog.getWindow().getDecorView();
            java.util.ArrayList<View> matches = new java.util.ArrayList<>();
            root.findViewsWithText(matches, "Tiếp", View.FIND_VIEWS_WITH_TEXT);
            TextView next = (TextView) matches.get(0);
            assertTrue(androidx.core.graphics.ColorUtils.calculateContrast(
                    next.getCurrentTextColor(), owner.getColor(R.color.colorPrimary)) >= 4.5);
            next.performClick();
            next.performClick();
            assertEquals("Xong", next.getText().toString());
            next.performClick();
            assertFalse(dialog.isShowing());
        }
    }

    @Test @Config(qualifiers = "notnight") public void overviewDay() { checkOverview(); }
    @Test @Config(qualifiers = "night") public void overviewNight() { checkOverview(); }

    @Test public void eachRoleGetsOnlyRelevantSteps() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity owner = controller.get();
            String student = guide(owner, "STUDENT");
            assertTrue(student.contains(QrScanActivity.TITLE));
            assertTrue(student.contains("Xác minh khuôn mặt"));
            assertFalse(student.contains("Duyệt khuôn mặt"));
            assertFalse(student.contains(ClassAccountsActivity.TITLE));
            String teacher = guide(owner, "ADMIN");
            assertTrue(teacher.contains("Duyệt khuôn mặt"));
            assertTrue(teacher.contains("Thời gian nhắc"));
            assertFalse(teacher.contains(ClassAccountsActivity.TITLE));
            String manager = guide(owner, "SUPER_ADMIN");
            assertTrue(manager.contains(ClassAccountsActivity.TITLE));
            assertTrue(manager.contains("Quản lý giảng viên"));
        }
    }

    private static View button(android.app.Dialog dialog, String text) {
        java.util.ArrayList<View> matches = new java.util.ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(matches, text, View.FIND_VIEWS_WITH_TEXT);
        assertFalse(text, matches.isEmpty());
        for (View match : matches) if (match instanceof TextView && text.contentEquals(((TextView) match).getText())) return match;
        return matches.get(0);
    }

    @Test public void navigationTourIsScopedAndReplayable() {
        try (ActivityController<Activity> controller = Robolectric.buildActivity(Activity.class).setup()) {
            Activity a = controller.get();
            android.widget.LinearLayout bar = new android.widget.LinearLayout(a);
            a.setContentView(bar);
            for (int id : new int[]{R.id.navHome, R.id.navCourses, R.id.navMe,
                    R.id.studentNavHome, R.id.studentNavCourses, R.id.studentNavMe}) {
                View v = new View(a);
                v.setId(id);
                bar.addView(v, 80, 60);
                v.layout(0, 0, 80, 60);
            }
            RoleGuide.Tour tour = new RoleGuide.Tour();
            for (String role : new String[]{"STUDENT", "ADMIN", "SUPER_ADMIN"}) {
                tour.offer(a, role, "school", "one", false);
                android.app.Dialog dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertTrue(dialog.isShowing());
                button(dialog, role.equals("STUDENT") ? "Quét mã" :
                        role.equals("ADMIN") ? "buổi dạy" : "toàn hệ thống");
                button(dialog, "Tiếp").performClick();
                android.os.Bundle state = new android.os.Bundle();
                tour.save(state);
                tour.destroy();
                tour = new RoleGuide.Tour();
                tour.restore(state);
                tour.offer(a, role, "school", "one", false);
                dialog = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                button(dialog, "Môn học");
                button(dialog, "Trước").performClick();
                button(dialog, "Tiếp").performClick();
                button(dialog, "Tiếp").performClick();
                button(dialog, "Xong").performClick();
                android.os.Looper main = android.os.Looper.getMainLooper();
                org.robolectric.Shadows.shadowOf(main).idle();
                tour.offer(a, role, "school", "one", false);
                assertFalse(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
                tour.offer(a, role, "school", "one", true);
                android.app.Dialog replay = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertTrue(replay.isShowing());
                button(replay, "×").performClick();
                org.robolectric.Shadows.shadowOf(main).idle();
                tour.offer(a, role, "school", "two", false);
                android.app.Dialog other = org.robolectric.shadows.ShadowDialog.getLatestDialog();
                assertTrue(other.isShowing());
                other.cancel();
                org.robolectric.Shadows.shadowOf(main).idle();
                tour.offer(a, role, "school", "two", false);
                assertFalse(org.robolectric.shadows.ShadowDialog.getLatestDialog().isShowing());
            }
        }
    }
}
