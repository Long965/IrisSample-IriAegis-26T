package com.iritech.irissample;

import android.Manifest;
import android.app.Application;
import android.content.*;
import android.content.pm.*;
import android.os.*;
import android.speech.*;
import androidx.appcompat.app.*;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.*;
import static org.junit.Assert.*;

/** Fully shadowed speech service: no recording, network, device or external provider. */
@RunWith(RobolectricTestRunner.class) @Config(sdk=34,application=Application.class)
public class AssistantVoiceRobolectricTest {
    private ActivityController<AppCompatActivity> controller;
    private AssistantVoiceInput voice;
    private String result;
    private int state;
    private boolean active=true;
    @Before public void setup(){
        controller=Robolectric.buildActivity(AppCompatActivity.class);
        controller.get().setTheme(R.style.AppTheme);controller.setup();
        Shadows.shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(Manifest.permission.RECORD_AUDIO);
        ResolveInfo service=new ResolveInfo();service.serviceInfo=new ServiceInfo();service.serviceInfo.packageName="synthetic.speech";service.serviceInfo.name="SyntheticRecognition";
        Shadows.shadowOf(controller.get().getPackageManager()).addResolveInfoForIntent(new Intent(RecognitionService.SERVICE_INTERFACE),service);
        voice=new AssistantVoiceInput(controller.get(),new AssistantVoiceInput.Listener(){
            public boolean active(){return active;}
            public void state(int text){state=text;}
            public void result(String text){result=text;}
        });
    }
    @After public void cleanup(){voice.cancel();controller.pause().stop().destroy();}
    private Bundle words(String text){Bundle b=new Bundle();b.putStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION,new java.util.ArrayList<>(java.util.Collections.singletonList(text)));return b;}
    @Test public void onDeviceVietnameseInputReturnsEditableTextAndDestroysRecognizer(){
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true);voice.start();
        ShadowSpeechRecognizer shadow=Shadows.shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals("vi-VN",shadow.getLastRecognizerIntent().getStringExtra(RecognizerIntent.EXTRA_LANGUAGE));
        shadow.triggerOnResults(words("Xem chuyên cần môn Android tuần này"));
        assertEquals("Xem chuyên cần môn Android tuần này",result);assertTrue(shadow.isDestroyed());
    }
    @Test public void cancellationAndStaleSessionCannotDeliverTranscript(){
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(true);voice.start();
        ShadowSpeechRecognizer shadow=Shadows.shadowOf(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        Shadows.shadowOf(Looper.getMainLooper()).idle();active=false;voice.cancel();
        shadow.triggerOnResults(words("Mở hồ sơ"));assertNull(result);assertTrue(shadow.isDestroyed());
    }
    @Test public void networkCapableFallbackRequiresFreshConsentEachTime(){
        ShadowSpeechRecognizer.setIsOnDeviceRecognitionAvailable(false);voice.start();
        AlertDialog dialog=(AlertDialog)ShadowDialog.getLatestDialog();assertNotNull(dialog);assertTrue(dialog.isShowing());
        assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        dialog.getButton(android.content.DialogInterface.BUTTON_NEGATIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertEquals(R.string.voice_cancelled,state);assertNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer());
        voice.start();dialog=(AlertDialog)ShadowDialog.getLatestDialog();
        dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE).performClick();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNotNull(ShadowSpeechRecognizer.getLatestSpeechRecognizer());voice.cancel();
        voice.start();assertTrue(ShadowDialog.getLatestDialog().isShowing());
    }
}
