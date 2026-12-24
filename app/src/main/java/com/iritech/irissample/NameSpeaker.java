package com.iritech.irissample;

import android.content.Context;
import android.media.AudioManager;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.speech.tts.UtteranceProgressListener;

import java.util.Locale;

/** Đọc tên sinh viên vừa điểm danh. Máy không có giọng tiếng Việt hoặc đang để im lặng thì thôi. */
final class NameSpeaker {
    private static final String PREFS = "checkin_voice";

    private NameSpeaker() { }

    static boolean enabled(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean("speak_name", true);
    }

    static void setEnabled(Context context, boolean enabled) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean("speak_name", enabled).apply();
    }

    static String sentence(String name) {
        return name == null || name.trim().isEmpty() ? "Đã điểm danh" : name.trim() + ", đã điểm danh";
    }

    static void speak(Context context, String name) {
        AudioManager audio = (AudioManager) context.getSystemService(Context.AUDIO_SERVICE);
        if (!enabled(context) || audio == null || audio.getRingerMode() != AudioManager.RINGER_MODE_NORMAL) return;
        TextToSpeech[] engine = new TextToSpeech[1];
        try {
            engine[0] = new TextToSpeech(context.getApplicationContext(), status -> {
                TextToSpeech voice = engine[0];
                if (voice == null) return;
                if (status != TextToSpeech.SUCCESS
                        || voice.setLanguage(new Locale("vi", "VN")) < TextToSpeech.LANG_AVAILABLE) {
                    voice.shutdown();
                    return;
                }
                voice.setOnUtteranceProgressListener(new UtteranceProgressListener() {
                    @Override public void onStart(String id) { }
                    @Override public void onDone(String id) { voice.shutdown(); }
                    @Override public void onError(String id) { voice.shutdown(); }
                });
                if (voice.speak(sentence(name), TextToSpeech.QUEUE_FLUSH, new Bundle(), "checkin")
                        != TextToSpeech.SUCCESS) voice.shutdown();
            });
        } catch (RuntimeException unavailable) {
            // Không đọc được tên thì vẫn còn âm báo, rung và thông báo trên màn hình.
        }
    }
}
