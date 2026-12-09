package com.iritech.irissample;

import android.content.Context;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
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
public class StudentFooterHeightRobolectricTest {
    @Test public void wrappedExportAndTemplateHaveEqualBounds() { check(15); }
    @Test public void largerLabelsRetainEqualBoundsWithoutClipping() { check(24); }

    private void check(int textSize) {
        Context context = new ContextThemeWrapper(RuntimeEnvironment.getApplication(), R.style.AppTheme);
        View screen = LayoutInflater.from(context).inflate(R.layout.activity_student_list, null);
        Button export = screen.findViewById(R.id.btnExportRoster);
        Button template = screen.findViewById(R.id.btnCsvTemplate);
        FeatureUi.styleButton(export, false);
        FeatureUi.styleButton(template, false);
        export.setText(context.getString(R.string.student_roster_export, 472));
        export.setTextSize(textSize);
        template.setTextSize(textSize);
        View row = (View) export.getParent();
        int width = Math.round(296 * context.getResources().getDisplayMetrics().density);
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        assertTrue(export.getLineCount() > 1);
        assertEquals(export.getWidth(), template.getWidth());
        assertEquals(export.getTop(), template.getTop());
        assertEquals(export.getBottom(), template.getBottom());
        for (Button button : new Button[]{export, template}) {
            assertTrue(button.getHeight() >= button.getLayout().getHeight()
                    + button.getCompoundPaddingTop() + button.getCompoundPaddingBottom());
        }
    }
}
