package com.iritech.irissample;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;
import androidx.core.content.ContextCompat;

/** Vòng mống mắt: các vạch quanh con số, vạch sáng là phần đã đạt. */
public final class IrisRing extends View {
    /** Nhiều vạch hơn mức này thì dính vào nhau, nên vẽ theo tỉ lệ. */
    private static final int MOST = 60;
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private int ticks = 40, lit;
    private boolean onInk;
    private int toneInk, toneOff;
    private String big = "", small = "";

    public IrisRing(Context context, AttributeSet attrs) {
        super(context, attrs);
        TypedArray values = context.obtainStyledAttributes(attrs, R.styleable.IrisRing);
        onInk = values.getBoolean(R.styleable.IrisRing_onInk, false);
        values.recycle();
        tick.setStrokeCap(Paint.Cap.ROUND);
        text.setTextAlign(Paint.Align.CENTER);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setOnInk(boolean value) { onInk = value; toneInk = 0; invalidate(); }

    public void setTone(int ink, int off) {
        toneInk = ink;
        toneOff = off;
        invalidate();
    }

    /** total vạch, trong đó done vạch sáng; big và small là chữ ở giữa. */
    public void show(int total, int done, String big, String small) {
        ticks = total <= 0 ? 40 : Math.min(MOST, total);
        int within = Math.max(0, Math.min(total, done));
        lit = total <= 0 ? 0 : within * ticks / total;
        if (within > 0 && lit == 0) lit = 1;
        this.big = big;
        this.small = small;
        String spoken = (big + " " + small).trim();
        setContentDescription(spoken);
        setImportantForAccessibility(spoken.isEmpty() ? IMPORTANT_FOR_ACCESSIBILITY_NO : IMPORTANT_FOR_ACCESSIBILITY_YES);
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float size = Math.min(getWidth(), getHeight()), x = getWidth() / 2f, y = getHeight() / 2f;
        tick.setStrokeWidth(Math.min(size * 0.055f, (float) Math.PI * size * 0.4f / ticks));
        int on = toneInk != 0 ? toneInk : color(onInk ? R.color.iris_glow : R.color.home_accent);
        int off = toneInk != 0 ? toneOff : color(onInk ? R.color.iris_ink_off : R.color.iris_off);
        for (int i = 0; i < ticks; i++) {
            canvas.save();
            canvas.rotate(i * 360f / ticks, x, y);
            tick.setColor(i < lit ? on : off);
            canvas.drawLine(x, y - size * 0.46f, x, y - size * 0.355f, tick);
            canvas.restore();
        }
        if (big.isEmpty()) return;
        boolean two = !small.isEmpty();
        text.setColor(toneInk != 0 ? toneInk : color(onInk ? R.color.iris_on_ink : R.color.home_ink));
        text.setTypeface(Typeface.DEFAULT_BOLD);
        fit(big, size * (two ? 0.22f : 0.25f), size * 0.58f);
        canvas.drawText(big, x, two ? y + size * 0.03f : y - (text.ascent() + text.descent()) / 2, text);
        if (!two) return;
        text.setColor(toneInk != 0 ? toneInk : color(onInk ? R.color.iris_ink_soft : R.color.home_muted));
        text.setTypeface(Typeface.DEFAULT);
        fit(small, size * 0.093f, size * 0.54f);
        canvas.drawText(small, x, y + size * 0.155f, text);
    }

    private void fit(String value, float size, float width) {
        text.setTextSize(size);
        float needed = text.measureText(value);
        if (needed > width) text.setTextSize(size * width / needed);
    }

    private int color(int id) { return ContextCompat.getColor(getContext(), id); }

    /** Chữ đầu của họ và tên: "Trần Minh An" thành "TA". */
    static String initials(String name) {
        String clean = name == null ? "" : name.trim();
        if (clean.isEmpty()) return "";
        String[] words = clean.split("\\s+");
        String first = words[0].substring(0, words[0].offsetByCodePoints(0, 1));
        String last = words[words.length - 1];
        return (words.length == 1 ? first : first + last.substring(0, last.offsetByCodePoints(0, 1)))
                .toUpperCase(java.util.Locale.ROOT);
    }
}
