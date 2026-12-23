package com.iritech.irissample;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;
import androidx.core.widget.NestedScrollView;
import androidx.lifecycle.DefaultLifecycleObserver;
import androidx.lifecycle.LifecycleOwner;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;

/**
 * Bảng lọc kéo từ dưới lên. Các ô lọc vẫn nằm trong layout của màn hình (đang ẩn);
 * khi mở thì mượn sang bảng, đóng thì trả về đúng chỗ, nên trạng thái và listener giữ nguyên.
 */
final class FilterSheet {
    private FilterSheet() { }

    static BottomSheetDialog open(Context context, LifecycleOwner owner, View panel, Runnable reset) {
        if (!(panel.getParent() instanceof ViewGroup)) return null;
        ViewGroup home = (ViewGroup) panel.getParent();
        int index = home.indexOfChild(panel);
        ViewGroup.LayoutParams homeParams = panel.getLayoutParams();

        int gutter = context.getResources().getDimensionPixelSize(R.dimen.ui_gutter);
        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(gutter, gutter, gutter, gutter);
        TextView title = new TextView(context);
        title.setText(R.string.filter_open);
        FeatureUi.heading(title);
        ((LinearLayout.LayoutParams) title.getLayoutParams()).topMargin = 0;
        body.addView(title);

        BottomSheetDialog sheet = new BottomSheetDialog(context);
        home.removeView(panel);
        panel.setVisibility(View.VISIBLE);
        body.addView(panel, new LinearLayout.LayoutParams(-1, -2));
        Button clear = FeatureUi.button(body, context.getString(R.string.filter_reset));
        Button done = FeatureUi.button(body, context.getString(R.string.filter_done));
        FeatureUi.primary(done);
        LinearLayout buttons = FeatureUi.pair(body, clear, done);
        ((LinearLayout.LayoutParams) buttons.getLayoutParams()).topMargin = gutter;
        clear.setOnClickListener(v -> reset.run());
        done.setOnClickListener(v -> sheet.dismiss());

        NestedScrollView scroll = new NestedScrollView(context);
        scroll.addView(body);
        sheet.setContentView(scroll);
        View frame = sheet.findViewById(com.google.android.material.R.id.design_bottom_sheet);
        if (frame != null) frame.setBackground(ContextCompat.getDrawable(context, R.drawable.quick_sheet));

        // Màn hình bị hủy (xoay máy) thì phải đóng bảng trước, tránh rò cửa sổ.
        DefaultLifecycleObserver closer = new DefaultLifecycleObserver() {
            @Override public void onDestroy(LifecycleOwner ignored) { sheet.dismiss(); }
        };
        owner.getLifecycle().addObserver(closer);
        sheet.setOnDismissListener(dialog -> {
            owner.getLifecycle().removeObserver(closer);
            body.removeView(panel);
            panel.setVisibility(View.GONE);
            home.addView(panel, Math.min(index, home.getChildCount()), homeParams);
        });
        sheet.show();
        sheet.getBehavior().setSkipCollapsed(true);
        sheet.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
        return sheet;
    }
}
