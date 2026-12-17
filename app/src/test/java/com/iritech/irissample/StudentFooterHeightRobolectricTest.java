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
        Button importCsv = screen.findViewById(R.id.btnImportCsv);
        View actions = screen.findViewById(R.id.layoutRosterActions);
        Button csv = screen.findViewById(R.id.btnRosterCsv);
        csv.setTextSize(textSize);
        int width = Math.round(296 * context.getResources().getDisplayMetrics().density);
        assertEquals(View.GONE, screen.findViewById(R.id.layoutRosterFiles).getVisibility());
        for (int id : new int[]{R.id.btnAddStudent, R.id.btnIdentify}) {
            Button primary = screen.findViewById(id);
            primary.setVisibility(View.VISIBLE);
            primary.setTextSize(textSize);
            actions.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
            actions.layout(0, 0, width, actions.getMeasuredHeight());
            assertTrue(primary.getWidth() > 0 && primary.getRight() < csv.getLeft());
            assertEquals(1, csv.getLineCount());
            assertEquals(primary.getHeight(), csv.getHeight());
            assertTrue(csv.getRight() <= width);
            primary.setVisibility(View.GONE);
        }
        importCsv.setTextSize(textSize);
        export.setTextSize(textSize);
        template.setTextSize(textSize);
        View row = (View) export.getParent();
        row.setVisibility(View.VISIBLE);
        row.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        row.layout(0, 0, row.getMeasuredWidth(), row.getMeasuredHeight());
        if (textSize == 24) assertTrue(template.getLineCount() > 1);
        assertEquals(export.getTop(), template.getTop());
        assertEquals(export.getBottom(), template.getBottom());
        for (Button button : new Button[]{importCsv, export, template}) {
            assertTrue(Math.abs(button.getWidth() - export.getWidth()) <= 1);
            assertEquals(export.getHeight(), button.getHeight());
            assertTrue(button.getHeight() >= button.getLayout().getHeight()
                    + button.getCompoundPaddingTop() + button.getCompoundPaddingBottom());
        }
    }
}
