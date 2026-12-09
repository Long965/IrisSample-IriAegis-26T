package com.iritech.irissample;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.widget.LinearLayout;

/** Measures wrapped labels at their final weighted width before equalizing heights. */
public class EqualHeightButtonRow extends LinearLayout {
    public EqualHeightButtonRow(Context context, AttributeSet attrs) {
        super(context, attrs);
        setOrientation(HORIZONTAL);
        setBaselineAligned(false);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
        if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.EXACTLY) return;
        int tallest = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View child = getChildAt(i);
            if (child.getVisibility() == GONE) continue;
            LayoutParams params = (LayoutParams) child.getLayoutParams();
            int verticalSpace = getPaddingTop() + getPaddingBottom()
                    + params.topMargin + params.bottomMargin;
            child.measure(MeasureSpec.makeMeasureSpec(child.getMeasuredWidth(), MeasureSpec.EXACTLY),
                    getChildMeasureSpec(heightMeasureSpec, verticalSpace, LayoutParams.WRAP_CONTENT));
            tallest = Math.max(tallest, child.getMeasuredHeight()
                    + params.topMargin + params.bottomMargin);
        }
        int desired = Math.max(getSuggestedMinimumHeight(),
                tallest + getPaddingTop() + getPaddingBottom());
        int height = resolveSize(desired, heightMeasureSpec);
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
    }
}
