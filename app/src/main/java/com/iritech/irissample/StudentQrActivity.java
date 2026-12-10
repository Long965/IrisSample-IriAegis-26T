package com.iritech.irissample;

import android.content.Intent;
import android.os.Bundle;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.lifecycle.ViewModelProvider;

/** Online Student entry. No student identifier accepted from Intents or staff cache. */
public class StudentQrActivity extends AppCompatActivity {
    private StudentQrModel model;
    private TextView message;
    private Button scan,capture,retry,refresh,submitContext;private boolean visible;
    private static final int SCAN=91,FACE=92;
    private final android.os.Handler handler=new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable expiry=new Runnable(){public void run(){if(model!=null){model.sessionChanged();model.expire();}handler.postDelayed(this,1000);}};
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        if(StudentSession.current(this)==null){finish();return;}
        model=new ViewModelProvider(this).get(StudentQrModel.class);
        if(!model.active()){finish();return;}
        LinearLayout body=FeatureUi.screen(this,getString(R.string.qr_student_title));FeatureUi.text(body,getString(R.string.qr_notice));
        FeatureUi.text(body,getString(R.string.qr_context_notice));
        message=FeatureUi.text(body,"");FeatureUi.status(message);
        scan=FeatureUi.button(body,getString(R.string.qr_scan));FeatureUi.primary(scan);
        scan.setOnClickListener(v->{if(model.active()&&model.state.getValue()==StudentQrModel.Phase.READY)
            startActivityForResult(new Intent(this,QrScannerActivity.class),SCAN);});
        capture=FeatureUi.button(body,getString(R.string.qr_capture));capture.setOnClickListener(v->{
            if(model.exchange()!=null&&model.exchange().context_policy.mode!=AttendanceContextPolicy.Mode.OFF
                    &&checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{android.Manifest.permission.ACCESS_FINE_LOCATION,android.Manifest.permission.ACCESS_COARSE_LOCATION},96);return;}
            if(!model.capture())return;
            try{startActivityForResult(new Intent(this,FaceCaptureActivity.class)
                    .putExtra(FaceCaptureActivity.EXTRA_STUDENT_ID,model.session.studentId)
                    .putExtra(FaceCaptureActivity.EXTRA_MODE,FaceCaptureActivity.MODE_CHECKIN)
                    .putExtra(FaceCaptureActivity.EXTRA_FOLDER,FaceCaptureActivity.FOLDER_STUDENTS)
                    .putExtra(FaceCaptureActivity.EXTRA_PHOTO_ONLY,true),FACE);}
            catch(android.content.ActivityNotFoundException error){model.captureCancelled();}
        });
        submitContext=FeatureUi.button(body,getString(R.string.qr_context_submit));submitContext.setOnClickListener(v->model.submitWithContext());
        retry=FeatureUi.button(body,getString(R.string.qr_retry_submit));retry.setOnClickListener(v->model.retry());
        refresh=FeatureUi.button(body,getString(R.string.qr_refresh));refresh.setOnClickListener(v->model.checkCapabilities());
        FeatureUi.button(body,getString(R.string.qr_history)).setOnClickListener(v->{
            if(model.active())startActivity(new Intent(this,StudentSelfActivity.class).putExtra("initial_tab",4));});
        model.state.observe(this,this::render);
        if(model.state.getValue()==StudentQrModel.Phase.INITIAL)model.checkCapabilities();
    }
    private void render(StudentQrModel.Phase phase){
        if(phase==null)return;
        scan.setVisibility(phase==StudentQrModel.Phase.READY?android.view.View.VISIBLE:android.view.View.GONE);
        capture.setVisibility(phase==StudentQrModel.Phase.CAPTURE?android.view.View.VISIBLE:android.view.View.GONE);
        submitContext.setVisibility(phase==StudentQrModel.Phase.CONTEXT?android.view.View.VISIBLE:android.view.View.GONE);
        if(visible&&(phase==StudentQrModel.Phase.CAPTURE||phase==StudentQrModel.Phase.CONTEXT))model.resumeSignals();
        retry.setVisibility(phase==StudentQrModel.Phase.UNCERTAIN?android.view.View.VISIBLE:android.view.View.GONE);
        refresh.setEnabled(!(phase==StudentQrModel.Phase.CHECKING||phase==StudentQrModel.Phase.PREPARING
                ||phase==StudentQrModel.Phase.UPLOADING||phase==StudentQrModel.Phase.CAPTURING));
        int label;
        switch(phase){
            case INITIAL:case CHECKING:label=R.string.qr_loading;break;
            case UNAVAILABLE:label=R.string.qr_backend_pending;break;
            case READY:label=R.string.qr_ready;break;
            case PREPARING:label=R.string.qr_prepare;break;
            case CAPTURE:case CAPTURING:
                var e=model.exchange();if(e!=null){message.setText(getString(R.string.qr_capture_ready,e.session_id,e.subject_id)+"\n"+model.contextMessage());return;}
                label=R.string.qr_request_failed;break;
            case CONTEXT:message.setText(getString(R.string.qr_context_ready)+"\n"+model.contextMessage());return;
            case UPLOADING:label=R.string.qr_uploading;break;
            case UNCERTAIN:label=R.string.qr_uncertain;break;
            case SUCCESS:
                var r=model.receipt();message.setText(getString(R.string.qr_success,
                        getString("LATE".equals(r.status)?R.string.student_self_late:R.string.student_self_on_time),r.session_id,r.subject_id));return;
            case EXPIRED:label=R.string.qr_expired;break;
            case ENDED:label=R.string.qr_session_ended;scan.setEnabled(false);capture.setEnabled(false);retry.setEnabled(false);refresh.setEnabled(false);break;
            default:label=R.string.qr_request_failed;
        }
        message.setText(label);
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if(model==null)return;
        if(code==SCAN){if(result==RESULT_OK&&data!=null)model.prepare(data.getStringExtra("qr_payload"));}
        else if(code==FACE){
            if(result==RESULT_OK&&data!=null)model.captured(data.getStringExtra(FaceCaptureActivity.EXTRA_STUDENT_ID),data.getStringExtra(FaceCaptureActivity.RESULT_PHOTO_PATH));
            else model.captureCancelled();
        }
    }
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){super.onRequestPermissionsResult(code,permissions,grants);if(code==96&&model!=null&&visible)model.resumeSignals();}
    @Override protected void onResume(){super.onResume();visible=true;if(model!=null){model.sessionChanged();model.expire();model.resumeSignals();handler.post(expiry);}}
    @Override protected void onPause(){visible=false;handler.removeCallbacks(expiry);if(model!=null)model.pauseSignals();super.onPause();}
}
