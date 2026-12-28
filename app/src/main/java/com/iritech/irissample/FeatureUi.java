package com.iritech.irissample;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Typeface;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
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
import androidx.core.widget.TextViewCompat;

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
        int padding = dimension(activity, R.dimen.ui_gutter);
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
        toolbar.setContentInsetStartWithNavigation(dp(activity, 56));
        toolbar.setTag("feature-toolbar");
        toolbar.setNavigationIcon(R.drawable.ic_modern_back_dark);
        toolbar.setNavigationContentDescription(R.string.feature_back);
        toolbar.setNavigationOnClickListener(v -> activity.getOnBackPressedDispatcher().onBackPressed());
        root.addView(toolbar, new LinearLayout.LayoutParams(-1, dimension(activity, R.dimen.ui_toolbar_height)));
    }

    /** Long explanations show two lines; tapping opens and closes them. */
    static TextView explain(TextView view) {
        Context context = view.getContext();
        view.setTextIsSelectable(false);
        view.setEllipsize(android.text.TextUtils.TruncateAt.END);
        view.setMaxLines(2);
        android.graphics.drawable.Drawable info = ContextCompat.getDrawable(context, android.R.drawable.ic_menu_info_details);
        if (info != null) {
            info = info.mutate();
            info.setTint(ContextCompat.getColor(context, R.color.colorPrimaryDark));
            info.setBounds(0, 0, dp(context, 20), dp(context, 20));
            view.setCompoundDrawablesRelative(null, null, info, null);
            view.setCompoundDrawablePadding(dp(context, 8));
        }
        view.setMinimumHeight(dimension(context, R.dimen.ui_touch_target));
        view.setOnClickListener(v -> view.setMaxLines(view.getMaxLines() == 2 ? Integer.MAX_VALUE : 2));
        return view;
    }

    /** Adds a back arrow beside the title, laid out exactly like the toolbar of the other screens. */
    static void backArrow(AppCompatActivity activity) {
        TextView title = firstTitle(activity.findViewById(android.R.id.content));
        if (title == null || !(title.getParent() instanceof LinearLayout)) return;
        LinearLayout parent = (LinearLayout) title.getParent();
        int index = parent.indexOfChild(title);
        title.setTextSize(20);
        android.widget.ImageButton back = backButton(activity);
        ((LinearLayout.LayoutParams) back.getLayoutParams()).setMargins(-dp(activity, 12), 0, dp(activity, 8), 0);
        if (parent.getOrientation() == LinearLayout.HORIZONTAL) {
            parent.addView(back, index);
            return;
        }
        parent.setPadding(parent.getPaddingLeft(), dp(activity, 4), parent.getPaddingRight(), parent.getPaddingBottom());
        LinearLayout row = new LinearLayout(activity);
        row.setGravity(android.view.Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-1, -2);
        place.bottomMargin = ((LinearLayout.LayoutParams) title.getLayoutParams()).bottomMargin;
        parent.removeView(title);
        back.setColorFilter(title.getCurrentTextColor()); // mũi tên cùng màu tiêu đề, không chìm vào nền
        row.addView(back);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        parent.addView(row, index, place);
    }

    /** Adds a back arrow above screens that start with a picture instead of a title. */
    static void backArrowAbove(AppCompatActivity activity) {
        View page = ((ViewGroup) activity.findViewById(android.R.id.content)).getChildAt(0);
        if (!(page instanceof ViewGroup) || !(((ViewGroup) page).getChildAt(0) instanceof LinearLayout)) return;
        ((LinearLayout) ((ViewGroup) page).getChildAt(0)).addView(backButton(activity), 0);
    }

    private static TextView firstTitle(View view) {
        if (view instanceof TextView && !(view instanceof Button) && !(view instanceof EditText)) return (TextView) view;
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                TextView found = firstTitle(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }

    private static android.widget.ImageButton backButton(AppCompatActivity activity) {
        android.widget.ImageButton back = new android.widget.ImageButton(activity);
        back.setImageResource(R.drawable.ic_modern_back_dark);
        android.util.TypedValue ripple = new android.util.TypedValue();
        activity.getTheme().resolveAttribute(androidx.appcompat.R.attr.selectableItemBackgroundBorderless, ripple, true);
        back.setBackgroundResource(ripple.resourceId);
        back.setContentDescription(activity.getString(R.string.feature_back));
        back.setTag("screen-back");
        back.setOnClickListener(v -> activity.getOnBackPressedDispatcher().onBackPressed());
        int touchTarget = dimension(activity, R.dimen.ui_touch_target);
        back.setLayoutParams(new LinearLayout.LayoutParams(touchTarget, touchTarget));
        return back;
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
        int padding = dimension(context, R.dimen.ui_gutter);
        view.setPadding(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dimension(context, R.dimen.ui_spacing_md);
        view.setLayoutParams(params);
    }

    static void heading(TextView view) {
        view.setBackground(null);
        view.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams headingParams = new LinearLayout.LayoutParams(-1, -2);
        headingParams.topMargin = dimension(view.getContext(), R.dimen.ui_spacing_lg);
        headingParams.bottomMargin = dimension(view.getContext(), R.dimen.ui_spacing_md);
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
        params.bottomMargin = dimension(context, R.dimen.ui_spacing_sm);
        parent.addView(button, params);
        return button;
    }

    static LinearLayout pair(LinearLayout parent, Button first, Button second) {
        int position = parent.indexOfChild(first);
        parent.removeView(first);
        parent.removeView(second);
        LinearLayout row = new EqualHeightButtonRow(parent.getContext(), null);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.bottomMargin = dimension(parent.getContext(), R.dimen.ui_spacing_sm);
        parent.addView(row, position, rowParams);
        LinearLayout.LayoutParams left = new LinearLayout.LayoutParams(0, -1, 1);
        left.setMarginEnd(dimension(parent.getContext(), R.dimen.ui_spacing_xs));
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(0, -1, 1);
        right.setMarginStart(dimension(parent.getContext(), R.dimen.ui_spacing_xs));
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
        int touchTarget = dimension(context, R.dimen.ui_touch_target);
        button.setMinHeight(touchTarget);
        button.setMinimumHeight(touchTarget);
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
        int horizontalPadding = dimension(context, R.dimen.ui_control_padding_horizontal);
        int verticalPadding = dimension(context, R.dimen.ui_control_padding_vertical);
        button.setPaddingRelative(horizontalPadding, verticalPadding, horizontalPadding, verticalPadding);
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
        int inputHeight = dimension(context, R.dimen.ui_input_height);
        input.setMinHeight(inputHeight);
        input.setMinimumHeight(inputHeight);
        int padding = dimension(context, R.dimen.ui_input_padding);
        input.setPaddingRelative(padding, padding, padding, padding);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dimension(context, R.dimen.ui_spacing_md);
        input.setLayoutParams(params);
    }

    static void body(TextView view) {
        androidx.core.widget.TextViewCompat.setTextAppearance(view, R.style.UiBody);
        view.setLineSpacing(dimension(view.getContext(), R.dimen.ui_spacing_xs), 1);
    }

    private static int dimension(Context context, int resource) {
        return context.getResources().getDimensionPixelSize(resource);
    }

    static void label(TextView view) {
        view.setBackground(null);
        view.setPadding(0, 0, 0, 0);
        androidx.core.widget.TextViewCompat.setTextAppearance(view, R.style.UiFormLabel);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dimension(view.getContext(), R.dimen.ui_spacing_sm);
        view.setLayoutParams(params);
    }

    static void spinner(Spinner view) {
        Context context = view.getContext();
        view.setBackgroundResource(R.drawable.spinner_background);
        view.setMinimumHeight(dimension(context, R.dimen.ui_input_height));
        view.setPaddingRelative(dimension(context, R.dimen.ui_input_padding), 0,
                dimension(context, R.dimen.ui_spinner_end_padding), 0);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = dimension(context, R.dimen.ui_spacing_md);
        view.setLayoutParams(params);
    }

    /** Collapse blank status placeholders; announce actual loading/error/result text. */
    static void status(TextView view) {
        body(view);
        view.setBackgroundResource(R.drawable.bg_modern_tint);
        int padding = dimension(view.getContext(), R.dimen.ui_gutter);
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

    /** Highlight the current destination in the bottom navigation. */
    /** Thanh tiêu đề và thanh trạng thái cùng nền đậm với phần đầu trang, hoặc về nền sáng thường. */
    static void inkHeader(android.app.Activity activity, androidx.appcompat.widget.Toolbar toolbar, boolean ink) {
        int back = ContextCompat.getColor(activity, ink ? R.color.iris_ink : R.color.home_bg);
        toolbar.setBackgroundColor(back);
        toolbar.setTitleTextColor(ContextCompat.getColor(activity, ink ? R.color.iris_on_ink : R.color.home_ink));
        activity.getWindow().setStatusBarColor(back);
        new androidx.core.view.WindowInsetsControllerCompat(activity.getWindow(), activity.getWindow().getDecorView())
                .setAppearanceLightStatusBars(activity.getResources().getBoolean(R.bool.light_status_icons_background));
        // Android 15 trở lên vẽ tràn viền: vùng sau thanh trạng thái là nền của khung nội dung.
        android.graphics.drawable.LayerDrawable frame = new android.graphics.drawable.LayerDrawable(
                new android.graphics.drawable.Drawable[] {
                        new android.graphics.drawable.ColorDrawable(ContextCompat.getColor(activity, R.color.home_surface)),
                        new android.graphics.drawable.ColorDrawable(back)});
        frame.setLayerInset(1, 0, 0, 0, activity.getResources().getDisplayMetrics().heightPixels / 2);
        activity.findViewById(android.R.id.content).setBackground(frame);
    }

    static void markActiveNav(android.app.Activity activity, int activeId) {
        markActiveNav(activity, activeId, R.id.navHome, R.id.navCourses, R.id.navMe);
    }

    static void markActiveNav(android.app.Activity activity, int activeId, int... ids) {
        for (int id : ids) {
            android.widget.TextView item = activity.findViewById(id);
            if (item == null) continue;
            boolean active = id == activeId;
            int tint = ContextCompat.getColor(activity,
                    active ? R.color.home_accent : R.color.home_muted);
            item.setMaxLines(1);
            TextViewCompat.setAutoSizeTextTypeUniformWithConfiguration(item, 10,
                    Math.max(12, Math.round(12 * activity.getResources().getConfiguration().fontScale)),
                    1, android.util.TypedValue.COMPLEX_UNIT_DIP);
            item.setAlpha(1f);
            item.setTextColor(tint);
            item.setTypeface(null, active ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
            item.setSelected(active);
            TextViewCompat.setCompoundDrawableTintList(item,
                    android.content.res.ColorStateList.valueOf(tint));
        }
    }
}
