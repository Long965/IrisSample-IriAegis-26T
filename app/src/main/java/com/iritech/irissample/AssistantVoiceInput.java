package com.iritech.irissample;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.*;
import android.speech.*;
import androidx.appcompat.app.AlertDialog;
import androidx.core.content.ContextCompat;
import java.util.ArrayList;

/** One explicit utterance; no audio file, transcript log or background listening. */
final class AssistantVoiceInput {
    interface Listener { boolean active(); void state(int text); void result(String text); }
    private final Activity activity;
    private final Listener listener;
    private SpeechRecognizer recognizer;
    private AlertDialog consent;
    private int epoch;
    AssistantVoiceInput(Activity activity,Listener listener){this.activity=activity;this.listener=listener;}
    void start(){
        cancel();
        if(!listener.active()||ContextCompat.checkSelfPermission(activity,Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED)return;
        if(Build.VERSION.SDK_INT>=31&&SpeechRecognizer.isOnDeviceRecognitionAvailable(activity))listen(true);
        else offerSystem();
    }
    private void offerSystem(){
        if(!listener.active())return;
        if(!SpeechRecognizer.isRecognitionAvailable(activity)){listener.state(R.string.voice_unavailable);return;}
        final int request=epoch;
        consent=new AlertDialog.Builder(activity).setTitle(R.string.voice_system_title)
                .setMessage(R.string.voice_system_notice).setNegativeButton(android.R.string.cancel,(d,w)->listener.state(R.string.voice_cancelled))
                .setPositiveButton(R.string.voice_continue,(d,w)->{if(request==epoch&&listener.active())listen(false);}).create();
        consent.show();
    }
    private void listen(boolean onDevice){
        if(!listener.active())return;
        int request=++epoch;
        try{
            recognizer=onDevice&&Build.VERSION.SDK_INT>=31?SpeechRecognizer.createOnDeviceSpeechRecognizer(activity)
                    :SpeechRecognizer.createSpeechRecognizer(activity);
            recognizer.setRecognitionListener(new RecognitionListener(){
                private boolean valid(){return request==epoch&&listener.active();}
                public void onReadyForSpeech(Bundle p){if(valid())listener.state(R.string.voice_listening);}
                public void onBeginningOfSpeech(){} public void onRmsChanged(float v){}
                public void onBufferReceived(byte[] b){} public void onEndOfSpeech(){}
                public void onError(int error){
                    if(!valid())return;
                    cancel();
                    if(onDevice&&(error==SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED||error==SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE))offerSystem();
                    else listener.state(error==SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS?R.string.voice_permission:R.string.voice_error);
                }
                public void onResults(Bundle values){
                    if(!valid())return;
                    ArrayList<String> texts=values==null?null:values.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION);
                    String text=texts==null||texts.isEmpty()?null:texts.get(0);
                    cancel();
                    if(text==null||text.trim().isEmpty()||text.length()>200)listener.state(R.string.voice_error);
                    else listener.result(text.trim());
                }
                public void onPartialResults(Bundle p){} public void onEvent(int t,Bundle p){}
            });
            Intent requestIntent=new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE,"vi-VN")
                    .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS,false)
                    .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS,1);
            listener.state(R.string.voice_listening);recognizer.startListening(requestIntent);
        }catch(RuntimeException error){cancel();listener.state(R.string.voice_unavailable);}
    }
    void cancel(){
        epoch++;
        if(consent!=null){consent.dismiss();consent=null;}
        if(recognizer!=null){SpeechRecognizer old=recognizer;recognizer=null;try{old.cancel();}catch(RuntimeException ignored){}old.destroy();}
    }
}
