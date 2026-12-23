package com.iritech.irissample;

import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.core.content.ContextCompat;

import java.util.List;

/** Thẻ chuyên cần của một môn: mỗi buổi một ô màu, cũ trước, xuống dòng khi hết chỗ. */
final class SessionStrip {
    private static final int PER_ROW = 12;

    private SessionStrip() { }

    static void add(LinearLayout parent, String title, AttendanceSummary.Row row, List<String> days,
                    View.OnClickListener onClick) {
        android.content.Context context = parent.getContext();
        LinearLayout card = new LinearLayout(context);
        card.setId(R.id.sessionStrip);
        card.setOrientation(LinearLayout.VERTICAL);
        FeatureUi.card(card);
        TextView name = new TextView(context);
        name.setText(title);
        FeatureUi.body(name);
        name.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(name);
        TextView summary = new TextView(context);
        summary.setText("Có mặt " + row.attended + "/" + row.total + " buổi • " + row.absenceText());
        summary.setTextSize(13);
        summary.setTextColor(ContextCompat.getColor(context, R.color.colorTextSecondary));
        card.addView(summary);

        LinearLayout line = null;
        for (int i = 0; i < days.size(); i++) {
            if (i % PER_ROW == 0) {
                line = new LinearLayout(context);
                line.setWeightSum(PER_ROW);
                LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(-1, -2);
                lineParams.topMargin = FeatureUi.dp(context, i == 0 ? 10 : 4);
                card.addView(line, lineParams);
            }
            String day = days.get(i);
            View box = new View(context);
            GradientDrawable shape = new GradientDrawable();
            shape.setCornerRadius(FeatureUi.dp(context, 4));
            shape.setColor(ContextCompat.getColor(context, row.absentDays.contains(day) ? R.color.colorError
                    : row.excusedDays.containsKey(day) ? R.color.colorExcused : R.color.colorSuccess));
            box.setBackground(shape);
            box.setContentDescription(day + (row.absentDays.contains(day) ? ": vắng"
                    : row.excusedDays.containsKey(day) ? ": có phép" : ": có mặt"));
            LinearLayout.LayoutParams boxParams = new LinearLayout.LayoutParams(0, FeatureUi.dp(context, 22), 1);
            boxParams.setMarginEnd(FeatureUi.dp(context, 4));
            line.addView(box, boxParams);
        }

        LinearLayout legend = new LinearLayout(context);
        LinearLayout.LayoutParams legendParams = new LinearLayout.LayoutParams(-1, -2);
        legendParams.topMargin = FeatureUi.dp(context, 10);
        card.addView(legend, legendParams);
        legend(legend, "Có mặt", R.color.colorSuccess);
        legend(legend, "Vắng", R.color.colorError);
        legend(legend, "Có phép", R.color.colorExcused);
        card.setOnClickListener(onClick);
        parent.addView(card);
    }

    private static void legend(LinearLayout parent, String label, int color) {
        TextView view = new TextView(parent.getContext());
        android.text.SpannableString text = new android.text.SpannableString("■ " + label);
        text.setSpan(new android.text.style.ForegroundColorSpan(
                ContextCompat.getColor(parent.getContext(), color)), 0, 1, 0);
        view.setText(text);
        view.setTextSize(12);
        view.setTextColor(ContextCompat.getColor(parent.getContext(), R.color.colorTextSecondary));
        view.setPadding(0, 0, FeatureUi.dp(parent.getContext(), 14), 0);
        parent.addView(view);
    }
}
