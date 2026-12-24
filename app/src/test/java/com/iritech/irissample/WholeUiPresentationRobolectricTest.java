package com.iritech.irissample;

import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import java.io.File;
import java.io.FileOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.GraphicsMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = 29, application = android.app.Application.class)
public class WholeUiPresentationRobolectricTest {
    @Test public void runtimeFormsMatchAndStatusRecoversAtLargeText() throws Exception {
        for (float scale : new float[]{1f, 1.4f}) {
            try (ActivityController<AppCompatActivity> controller = activity(R.style.AppTheme_StudentDetail, scale)) {
                AppCompatActivity activity = controller.get();
                LinearLayout content = FeatureUi.screen(activity, "Kiểm tra giao diện");
                FeatureUi.heading(FeatureUi.text(content, "Thông tin tài khoản"));
                FeatureUi.text(content, "Dữ liệu kiểm tra giao diện · không gọi dịch vụ");
                TextView label = new TextView(activity); label.setText("Địa chỉ liên hệ");
                FeatureUi.label(label); content.addView(label);
                EditText input = new EditText(activity); input.setHint("Nội dung nhập");
                FeatureUi.input(input); content.addView(input);
                // TextAppearance dimensions are resolved to integer pixels by Android.
                assertEquals(Math.round(16 * input.getResources().getDisplayMetrics().scaledDensity), input.getTextSize(), 0.1f);
                assertTrue(input.getMinimumHeight() >= FeatureUi.dp(activity, 56));
                Spinner spinner = new Spinner(activity); FeatureUi.spinner(spinner);
                spinner.setAdapter(new android.widget.ArrayAdapter<>(activity,
                        android.R.layout.simple_spinner_dropdown_item, new String[]{"Lựa chọn kiểm tra"}));
                content.addView(spinner, new LinearLayout.LayoutParams(-1, -2));
                TextView status = FeatureUi.text(content, ""); FeatureUi.status(status);
                assertEquals(View.GONE, status.getVisibility());
                status.setText("Đang tải dữ liệu…"); assertEquals(View.VISIBLE, status.getVisibility());
                status.setText("Không tải được. Vui lòng thử lại."); assertEquals(View.VISIBLE, status.getVisibility());
                status.setText(""); assertEquals(View.GONE, status.getVisibility());
                status.setText("Chưa có kết quả phù hợp với bộ lọc.");
                FeatureUi.primary(FeatureUi.button(content, "Lưu thông tin"));
                FeatureUi.button(content, "Thử lại");
                render(activity.findViewById(android.R.id.content), "runtime-form-" + scale, activity);
                // Native widget font leading may expand an input at large text sizes.
                assertTrue(input.getHeight() >= FeatureUi.dp(activity, 56));
                assertTrue(spinner.getHeight() >= FeatureUi.dp(activity, 56));
                assertTrue(input.getHeight() >= input.getLayout().getHeight()
                        + input.getCompoundPaddingTop() + input.getCompoundPaddingBottom());
            }
        }
    }

    @Test public void nativeAndAppCompatDialogsShareActionsAndRemainReadable() throws Exception {
        for (int theme : new int[]{R.style.AppTheme, R.style.AppTheme_StudentDetail}) {
            try (ActivityController<AppCompatActivity> controller = activity(theme, 1.4f)) {
                AppCompatActivity activity = controller.get();
                android.app.AlertDialog nativeDialog = new android.app.AlertDialog.Builder(activity)
                        .setTitle("Xác nhận thao tác").setMessage("Nội dung dài tự xuống dòng ở màn hình hẹp.")
                        .setPositiveButton("Xác nhận", null).setNegativeButton("Hủy", null).create();
                nativeDialog.show(); shadowOf(Looper.getMainLooper()).idle();
                checkAction(nativeDialog.getButton(-1), activity);
                render(nativeDialog.getWindow().getDecorView(), "native-dialog-" + theme, activity);
                nativeDialog.dismiss();
                androidx.appcompat.app.AlertDialog compatDialog = new androidx.appcompat.app.AlertDialog.Builder(activity)
                        .setTitle("Xác nhận thao tác").setMessage("Nội dung dài tự xuống dòng ở màn hình hẹp.")
                        .setPositiveButton("Xác nhận", null).setNegativeButton("Hủy", null).create();
                compatDialog.show(); shadowOf(Looper.getMainLooper()).idle();
                checkAction(compatDialog.getButton(-1), activity);
                render(compatDialog.getWindow().getDecorView(), "compat-dialog-" + theme, activity);
                compatDialog.dismiss();
            }
        }
    }

    @Test public void scheduleTargetsRemainReadableAndReachableAtNarrowWidth() throws Exception {
        for (float scale : new float[]{1f, 1.4f}) {
            try (ActivityController<AppCompatActivity> controller = activity(R.style.AppTheme_StudentDetail, scale)) {
                AppCompatActivity activity = controller.get();
                View form = android.view.LayoutInflater.from(activity).inflate(R.layout.activity_add_subject, null);
                render(form, "course-schedule-" + scale, activity);
                for (int id : new int[]{R.id.layoutDaysOfWeek, R.id.layoutStartTimes}) {
                    LinearLayout group = form.findViewById(id);
                    java.util.List<TextView> chips = new java.util.ArrayList<>();
                    for (int r = 0; r < group.getChildCount(); r++) {
                        LinearLayout row = (LinearLayout) group.getChildAt(r);
                        for (int i = 0; i < row.getChildCount(); i++) {
                            View child = row.getChildAt(i);
                            if (!(child instanceof TextView)) continue;
                            assertTrue("visible without scrolling", child.getLeft() >= 0 && child.getRight() <= row.getWidth());
                            chips.add((TextView) child);
                        }
                    }
                    assertEquals(id == R.id.layoutDaysOfWeek ? 7 : 5, chips.size());
                    for (TextView chip : chips) {
                        assertTrue("touch width", chip.getWidth() >= FeatureUi.dp(activity, 48));
                        assertTrue("touch height", chip.getHeight() >= FeatureUi.dp(activity, 48));
                        assertTrue("label fits", chip.getHeight() >= chip.getLayout().getHeight()
                                + chip.getCompoundPaddingTop() + chip.getCompoundPaddingBottom());
                    }
                }
                for (int drawable : new int[]{R.drawable.bg_timeslot_chip_selected, R.drawable.bg_fab_secondary}) {
                    android.graphics.drawable.Drawable background = ContextCompat.getDrawable(activity, drawable);
                    Bitmap bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888);
                    background.setBounds(0, 0, 32, 32); background.draw(new Canvas(bitmap));
                    int fill = bitmap.getPixel(16, 16);
                    assertTrue("white content contrast", androidx.core.graphics.ColorUtils.calculateContrast(
                            android.graphics.Color.WHITE, fill) >= 4.5);
                    bitmap.recycle();
                }
            }
        }
    }

    private ActivityController<AppCompatActivity> activity(int theme, float scale) {
        ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
        AppCompatActivity activity = controller.get();
        activity.setTheme(theme);
        Configuration config = new Configuration(activity.getResources().getConfiguration());
        config.fontScale = scale;
        activity.getResources().updateConfiguration(config, activity.getResources().getDisplayMetrics());
        return controller.setup();
    }

    private void checkAction(Button button, AppCompatActivity activity) {
        assertEquals(15 * activity.getResources().getDisplayMetrics().scaledDensity, button.getTextSize(), 0.1f);
        assertEquals(ContextCompat.getColor(activity, R.color.colorPrimaryDark), button.getCurrentTextColor());
        button.setEnabled(false);
        assertEquals(ContextCompat.getColor(activity, R.color.colorTextSecondary), button.getCurrentTextColor());
        button.setEnabled(true);
    }

    private void render(View view, String name, AppCompatActivity activity) throws Exception {
        int width = FeatureUi.dp(activity, 320), height = FeatureUi.dp(activity, 800);
        view.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(height, View.MeasureSpec.AT_MOST));
        view.layout(0, 0, width, view.getMeasuredHeight());
        File folder = new File("../artifacts/phase1/whole-ui-20261209-renders/runtime");
        assertTrue(folder.isDirectory() || folder.mkdirs());
        Bitmap bitmap = Bitmap.createBitmap(width, view.getHeight(), Bitmap.Config.ARGB_8888);
        view.draw(new Canvas(bitmap));
        try (FileOutputStream output = new FileOutputStream(new File(folder, name + ".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        }
        bitmap.recycle();
    }
}
