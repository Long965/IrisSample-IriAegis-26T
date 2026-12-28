package com.iritech.irissample;

import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;
import androidx.core.content.ContextCompat;

/** Cùng mã môn thì hai vai trò dùng cùng màu. */
public enum CourseTone {
    MINT(R.color.iris_ink, R.color.iris_on_ink),
    PEACH(R.color.iris_peach, R.color.iris_on_peach),
    LAVENDER(R.color.iris_lavender, R.color.iris_on_lavender),
    SKY(R.color.iris_sky, R.color.iris_on_sky);

    private static final CourseTone[] TONES = values();
    final int background, ink;

    CourseTone(int background, int ink) {
        this.background = background;
        this.ink = ink;
    }

    public static CourseTone forSubject(String subjectId) {
        return TONES[Math.floorMod(subjectId.hashCode(), TONES.length)];
    }

    public int paint(View head, IrisRing ring) {
        Drawable shape = ContextCompat.getDrawable(head.getContext(), R.drawable.iris_head).mutate();
        shape.setTint(head.getContext().getColor(background));
        head.setBackground(shape);
        int color = head.getContext().getColor(ink);
        ring.setTone(color, head.getContext().getColor(R.color.iris_course_off));
        return color;
    }

    void paintIcon(ImageView icon) {
        icon.getBackground().mutate().setTint(icon.getContext().getColor(background));
        icon.setColorFilter(icon.getContext().getColor(ink));
    }
}
