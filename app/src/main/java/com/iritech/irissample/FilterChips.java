package com.iritech.irissample;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;

/** Hàng nhãn lọc nhanh kèm số lượng, cuộn ngang khi không đủ chỗ. */
public final class FilterChips extends HorizontalScrollView {
    public interface OnPick { void onPick(int index); }

    private final LinearLayout row;

    public FilterChips(Context context, AttributeSet attrs) {
        super(context, attrs);
        setHorizontalScrollBarEnabled(false);
        setClipToPadding(false);
        row = new LinearLayout(context);
        addView(row, new LayoutParams(-2, -2));
    }

    /** Cập nhật tại chỗ để không mất vị trí cuộn khi số lượng thay đổi. */
    void show(String[] labels, int selected, OnPick listener) {
        while (row.getChildCount() > labels.length) row.removeViewAt(row.getChildCount() - 1);
        for (int i = 0; i < labels.length; i++) {
            if (i == row.getChildCount()) row.addView(chip());
            Button chip = (Button) row.getChildAt(i);
            int index = i;
            chip.setText(labels[i]);
            chip.setSelected(i == selected);
            chip.setOnClickListener(v -> listener.onPick(index));
        }
    }

    Button chipAt(int index) { return (Button) row.getChildAt(index); }

    private Button chip() {
        Button chip = new Button(getContext(), null, 0, R.style.UiChip);
        chip.setFocusable(true);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginEnd(FeatureUi.dp(getContext(), 8));
        chip.setLayoutParams(params);
        return chip;
    }
}
