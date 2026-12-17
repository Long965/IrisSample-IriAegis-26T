package com.iritech.irissample;

import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.content.ContextCompat;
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
public class ButtonPresentationRobolectricTest {
    private static final int[] BUTTON_STYLES = {
            R.style.ButtonPrimary, R.style.ButtonSecondary, R.style.ButtonDanger,
            R.style.ButtonSuccess, R.style.ButtonWarning, R.style.ButtonIris
    };

    private static void applyStyle(Button button, int style) {
        FeatureUi.styleButton(button, style != R.style.ButtonSecondary);
        android.content.res.TypedArray attrs = button.getContext().obtainStyledAttributes(
                style, new int[]{android.R.attr.background});
        try {
            int background = attrs.getResourceId(0, 0);
            assertNotEquals(0, background);
            button.setBackgroundResource(background);
        } finally {
            attrs.recycle();
        }
    }

    @Test public void xmlAndRuntimeActionsMatchAndWrapAtNarrowWidth() throws Exception {
        for (int theme : new int[]{R.style.AppTheme, R.style.AppTheme_StudentDetail}) {
            for (float scale : new float[]{1f, 1.4f}) {
                Context app = RuntimeEnvironment.getApplication();
                Configuration config = new Configuration(app.getResources().getConfiguration());
                config.fontScale = scale;
                Context context = new ContextThemeWrapper(app.createConfigurationContext(config), theme);
                View form = LayoutInflater.from(context).inflate(R.layout.activity_admin_detail, null);
                LinearLayout samples = new LinearLayout(context);
                samples.setOrientation(LinearLayout.VERTICAL);
                samples.setBackgroundColor(ContextCompat.getColor(context, R.color.colorBackground));
                for (boolean primary : new boolean[]{true, false}) {
                    Button xml = form.findViewById(primary ? R.id.buttonSave : R.id.buttonCancel);
                    Button runtime = FeatureUi.button(samples, "");
                    FeatureUi.styleButton(runtime, primary);
                    // Same narrow width and long label must measure identically in both paths.
                    String label = "Xuất danh sách sinh viên trong môn học";
                    xml.setText(label); runtime.setText(label);
                    int width = FeatureUi.dp(context, 140);
                    for (boolean enabled : new boolean[]{true, false}) {
                        xml.setEnabled(enabled); runtime.setEnabled(enabled);
                        for (Button button : new Button[]{xml, runtime}) {
                            button.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                            button.layout(0, 0, width, button.getMeasuredHeight());
                            assertTrue(button.getLineCount() > 1);
                            assertTrue(button.getHeight() >= button.getLayout().getHeight()
                                    + button.getCompoundPaddingTop() + button.getCompoundPaddingBottom());
                        }
                        assertEquals(xml.getHeight(), runtime.getHeight());
                        assertEquals(xml.getCurrentTextColor(), runtime.getCurrentTextColor());
                        assertEquals(xml.getLetterSpacing(), runtime.getLetterSpacing(), 0);
                        assertEquals(xml.getPaddingTop(), runtime.getPaddingTop());
                        assertEquals(xml.getBackground().getCurrent().getClass(),
                                runtime.getBackground().getCurrent().getClass());
                    }
                    runtime.setEnabled(true);
                }
                for (int style : BUTTON_STYLES) {
                    Button sample = new AppCompatButton(context, null, 0);
                    applyStyle(sample, style);
                    sample.setText("Thao tác · " + context.getResources().getResourceEntryName(style));
                    samples.addView(sample, new LinearLayout.LayoutParams(-1, -2));
                    sample.setEnabled(false);
                    assertTrue("disabled " + style,
                            sample.getBackground().getCurrent() instanceof android.graphics.drawable.GradientDrawable);
                    assertEquals(ContextCompat.getColor(context, R.color.colorDivider),
                            ((android.graphics.drawable.GradientDrawable) sample.getBackground().getCurrent())
                                    .getColor().getDefaultColor());
                    assertEquals(ContextCompat.getColor(context, R.color.colorTextSecondary), sample.getCurrentTextColor());
                    sample.setEnabled(true);
                    assertTrue(sample.getBackground().getCurrent() instanceof android.graphics.drawable.RippleDrawable);
                    Button disabled = new AppCompatButton(context, null, 0);
                    applyStyle(disabled, style);
                    disabled.setText("Tạm khóa · " + context.getResources().getResourceEntryName(style));
                    disabled.setEnabled(false);
                    samples.addView(disabled, new LinearLayout.LayoutParams(-1, -2));
                }
                assertEquals("Sinh viên", context.getString(R.string.modern_students));
                int width = FeatureUi.dp(context, 320);
                samples.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                        View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                samples.layout(0, 0, width, samples.getMeasuredHeight());
                File folder = new File("../artifacts/phase1/button-consistency-20261209-renders");
                assertTrue(folder.isDirectory() || folder.mkdirs());
                Bitmap bitmap = Bitmap.createBitmap(width, samples.getHeight(), Bitmap.Config.ARGB_8888);
                samples.draw(new Canvas(bitmap));
                try (FileOutputStream output = new FileOutputStream(new File(folder,
                        "buttons-" + theme + "-" + scale + ".png"))) {
                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
                }
                bitmap.recycle();
            }
        }
    }

    @Test @Config(sdk = 23) @GraphicsMode(GraphicsMode.Mode.LEGACY)
    public void minimumApiResolvesSharedDisabledPresentation() {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
        for (int style : BUTTON_STYLES) {
            Button button = new AppCompatButton(context, null, 0);
            applyStyle(button, style);
            button.setEnabled(false);
            assertTrue(button.getBackground().getCurrent() instanceof android.graphics.drawable.GradientDrawable);
            assertEquals(ContextCompat.getColor(context, R.color.colorTextSecondary), button.getCurrentTextColor());
            button.setEnabled(true);
            assertTrue(button.getBackground().getCurrent() instanceof android.graphics.drawable.RippleDrawable);
        }
    }
}
