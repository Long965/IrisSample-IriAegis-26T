package com.iritech.irissample;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.AppCompatButton;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;

/** Shared presentation for the account, session and audit screens. */
final class FeatureUi {
    private FeatureUi() {}

    static int dp(Context context, int value) {
        return Math.round(value * context.getResources().getDisplayMetrics().density);
    }

    static LinearLayout screen(AppCompatActivity activity, CharSequence title) {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(ContextCompat.getColor(activity, R.color.colorBackground));
        toolbar(activity, root, title);
        ScrollView scroll = new ScrollView(activity);
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(activity);
        content.setOrientation(LinearLayout.VERTICAL);
        int padding = dp(activity, 16);
        content.setPadding(padding, padding, padding, padding);
        scroll.addView(content, new ScrollView.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        activity.setContentView(root);
        return content;
    }

    static void toolbar(AppCompatActivity activity, LinearLayout root, CharSequence title) {
        Toolbar toolbar = new Toolbar(activity);
        toolbar.setBackgroundColor(ContextCompat.getColor(activity, R.color.colorBackground));
        toolbar.setTitleTextColor(ContextCompat.getColor(activity, R.color.colorTextPrimary));
        toolbar.setTitleTextAppearance(activity, R.style.UiSectionTitle);
        toolbar.setTitle(title);
        toolbar.setTag("feature-toolbar");
        toolbar.setNavigationIcon(R.drawable.ic_modern_back_dark);
        toolbar.setNavigationContentDescription(R.string.feature_back);
        toolbar.setNavigationOnClickListener(v -> activity.getOnBackPressedDispatcher().onBackPressed());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dp(activity, 56)));
    }

    static TextView text(LinearLayout parent, CharSequence value) {
        TextView text = new TextView(parent.getContext());
        text.setText(value);
        body(text);
        text.setTextIsSelectable(true);
        card(text);
        parent.addView(text);
        return text;
    }

    static void card(View view) {
        Context context = view.getContext();
        view.setBackgroundResource(R.drawable.card_bordered);
        int padding = dp(context, 16);
        view.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(context, 12);
        view.setLayoutParams(params);
    }

    static void heading(TextView view) {
        view.setBackground(null);
        view.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dp(view.getContext(), 16);
        headingParams.bottomMargin = dp(view.getContext(), 12);
        view.setLayoutParams(headingParams);
        androidx.core.widget.TextViewCompat.setTextAppearance(view, R.style.UiSectionTitle);
        androidx.core.view.ViewCompat.setAccessibilityHeading(view, true);
    }

    static Button button(LinearLayout parent, CharSequence label) {
        Context context = parent.getContext();
        Button button = new AppCompatButton(context, null, 0);
        button.setText(label);
        styleButton(button, false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(context, 8);
        parent.addView(button, params);
        return button;
    }

    static LinearLayout pair(LinearLayout parent, Button first, Button second) {
        int position = parent.indexOfChild(first);
        parent.removeView(first);
        parent.removeView(second);
        LinearLayout row = new EqualHeightButtonRow(parent.getContext(), null);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.bottomMargin = dp(parent.getContext(), 8);
        parent.addView(row, position, rowParams);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -1, 1);
        left.setMarginEnd(dp(parent.getContext(), 6));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -1, 1);
        right.setMarginStart(dp(parent.getContext(), 6));
        row.addView(first, left);
        row.addView(second, right);
        return row;
    }

    static void styleButton(Button button, boolean primary) {
        Context context = button.getContext();
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(ContextCompat.getColorStateList(context,
                primary ? R.color.button_text_on_solid : R.color.button_text_secondary));
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        button.setIncludeFontPadding(true);
        button.setLetterSpacing(0);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(context, 48));
        button.setMinimumHeight(dp(context, 48));
        button.setElevation(0);
        button.setStateListAnimator(null);
        androidx.core.view.ViewCompat.setBackgroundTintList(button, null);
        TypedArray appearance = context.obtainStyledAttributes(
                primary ? R.style.ButtonPrimary : R.style.ButtonSecondary,
                new int[]{android.R.attr.background});
        try {
            button.setBackground(appearance.getDrawable(0));
        } finally {
            appearance.recycle();
        }
        int padding = dp(context, 14);
        button.setPadding(padding, padding, padding, padding);
    }

    static void primary(Button button) {
        styleButton(button, true);
    }

    static void title(AppCompatActivity activity, int title) {
        Toolbar toolbar = activity.getWindow().getDecorView().findViewWithTag("feature-toolbar");
        if (toolbar != null) toolbar.setTitle(title);
    }

    static void input(EditText input) {
        Context context = input.getContext();
        androidx.core.view.ViewCompat.setBackgroundTintList(input, null);
        input.setBackgroundResource(R.drawable.input_background);
        androidx.core.widget.TextViewCompat.setTextAppearance(input, R.style.UiInputText);
        input.setMinHeight(dp(context, 56));
        input.setMinimumHeight(dp(context, 56));
        int padding = dp(context, 14);
        input.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(context, 12);
        input.setLayoutParams(params);
    }

    static void body(TextView view) {
        androidx.core.widget.TextViewCompat.setTextAppearance(view, R.style.UiBody);
        view.setLineSpacing(dp(view.getContext(), 4), 1);
    }

    static void label(TextView view) {
        view.setBackground(null);
        view.setPadding(0, 0, 0, 0);
        androidx.core.widget.TextViewCompat.setTextAppearance(view, R.style.UiFormLabel);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(view.getContext(), 6);
        view.setLayoutParams(params);
    }

    static void spinner(Spinner view) {
        Context context = view.getContext();
        view.setBackgroundResource(R.drawable.spinner_background);
        view.setMinimumHeight(dp(context, 56));
        view.setPaddingRelative(dp(context, 14), 0, dp(context, 40), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dp(context, 12);
        view.setLayoutParams(params);
    }

    /** Collapse blank status placeholders; announce actual loading/error/result text. */
    static void status(TextView view) {
        body(view);
        view.setBackgroundResource(R.drawable.bg_modern_tint);
        int padding = dp(view.getContext(), 16);
        view.setPadding(padding, padding, padding, padding);
        view.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        view.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                view.setVisibility(s.length() == 0 ? View.GONE : View.VISIBLE);
            }
            @Override public void afterTextChanged(android.text.Editable s) {}
        });
        view.setVisibility(view.length() == 0 ? View.GONE : View.VISIBLE);
    }
}
