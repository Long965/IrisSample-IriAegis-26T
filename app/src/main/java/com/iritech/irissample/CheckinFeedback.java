package com.iritech.irissample;

import android.content.Context;
import android.media.AudioManager;
import android.media.ToneGenerator;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;

/** Âm báo và rung cho kết quả điểm danh, để không cần nhìn kỹ màn hình. */
final class CheckinFeedback {
    /** Cặp (nghỉ, rung) tính bằng mili giây. */
    static final long[] SUCCESS_PATTERN = {0, 120};
    static final long[] FAILURE_PATTERN = {0, 200, 120, 200};

    private CheckinFeedback() { }

    static void success(Context context) {
        play(context, SUCCESS_PATTERN, ToneGenerator.TONE_PROP_ACK);
    }

    static void failure(Context context) {
        play(context, FAILURE_PATTERN, ToneGenerator.TONE_PROP_NACK);
    }

    @SuppressWarnings("deprecation")
    private static void play(Context context, long[] pattern, int tone) {
        Vibrator vibrator = (Vibrator) context.getSystemService(Context.VIBRATOR_SERVICE);
        if (vibrator != null && vibrator.hasVibrator()) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createWaveform(pattern, -1));
            } else {
                vibrator.vibrate(pattern, -1);
            }
        }
        try {
            // Luồng thông báo: điện thoại để im lặng thì không kêu.
            ToneGenerator generator = new ToneGenerator(AudioManager.STREAM_NOTIFICATION, 80);
            generator.startTone(tone);
            new Handler(Looper.getMainLooper()).postDelayed(generator::release, 600);
        } catch (RuntimeException unavailable) {
            // Một số máy không cấp được bộ phát âm; vẫn còn rung và thông báo trên màn hình.
        }
    }
}
