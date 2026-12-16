package com.iritech.irissample;

import android.content.Context;
import android.os.Vibrator;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;

import static org.junit.Assert.*;

/** Rung khi điểm danh: một nhịp ngắn là thành công, hai nhịp là thất bại. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class CheckinFeedbackRobolectricTest {
    private final Context context = RuntimeEnvironment.getApplication();

    @Test public void successBuzzesOnce() {
        CheckinFeedback.success(context);

        assertArrayEquals(CheckinFeedback.SUCCESS_PATTERN, pattern());
    }

    @Test public void failureBuzzesTwice() {
        CheckinFeedback.failure(context);

        assertArrayEquals(CheckinFeedback.FAILURE_PATTERN, pattern());
        assertEquals(4, CheckinFeedback.FAILURE_PATTERN.length);
    }

    @SuppressWarnings("deprecation")
    private long[] pattern() {
        return Shadows.shadowOf((Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE)).getPattern();
    }
}
