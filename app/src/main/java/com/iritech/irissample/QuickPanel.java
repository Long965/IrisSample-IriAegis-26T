package com.iritech.irissample;

import android.widget.LinearLayout;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;

/** Keep the Activity lifecycle and its existing permission/result callbacks. */
final class QuickPanel {
    private QuickPanel() {}

    /** Same header and back arrow as every other screen. */
    static LinearLayout open(AppCompatActivity activity, int title) {
        return FeatureUi.screen(activity, activity.getString(title));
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
