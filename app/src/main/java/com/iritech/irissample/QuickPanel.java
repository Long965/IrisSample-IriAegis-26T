package com.iritech.irissample;

import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;

/** Keep the Activity lifecycle and its existing permission/result callbacks. */
final class QuickPanel {
    private QuickPanel() {}

    static LinearLayout open(AppCompatActivity activity, int title, int icon) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundResource(R.drawable.quick_sheet);
        int gap = FeatureUi.dp(activity, 18);
        root.setPadding(gap, gap / 2, gap, gap);
        TextView header = new TextView(activity);
        header.setText(title);
        header.setTextAppearance(R.style.UiScreenTitle);
        header.setTextColor(activity.getColor(R.color.home_ink));
        header.setCompoundDrawablesRelativeWithIntrinsicBounds(icon, 0, 0, 0);
        header.setCompoundDrawablePadding(gap / 2);
        header.setGravity(Gravity.CENTER_VERTICAL);
        ViewCompat.setAccessibilityHeading(header, true);
        LinearLayout top = new LinearLayout(activity);
        top.addView(header, new LinearLayout.LayoutParams(0, -1, 1));
        android.widget.Button close = new androidx.appcompat.widget.AppCompatButton(activity, null, 0);
        close.setText(R.string.quick_close);
        close.setAllCaps(false);
        close.setGravity(Gravity.CENTER);
        close.setPadding(gap, 0, gap, 0);
        close.setTextColor(activity.getColor(R.color.home_accent));
        close.setBackgroundResource(R.drawable.me_action);
        close.setMinHeight(FeatureUi.dp(activity, 48));
        close.setOnClickListener(v -> activity.finish());
        top.addView(close);
        root.addView(top, new LinearLayout.LayoutParams(-1, -2));
        ScrollView scroll = new ScrollView(activity);
        LinearLayout body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, -2, 1));
        activity.setContentView(root);
        activity.getWindow().setGravity(Gravity.BOTTOM);
        activity.getWindow().setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        return body;
    }

    static TextView line(LinearLayout body, CharSequence value) {
        TextView text = new TextView(body.getContext());
        text.setTextAppearance(R.style.HomeLabel);
        text.setTextColor(body.getContext().getColor(R.color.home_muted));
        text.setTextSize(15);
        int pad = FeatureUi.dp(body.getContext(), 10);
        text.setPadding(0, pad, 0, pad);
        text.setText(value);
        body.addView(text, new LinearLayout.LayoutParams(-1, -2));
        return text;
    }
}
