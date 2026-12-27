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
}
