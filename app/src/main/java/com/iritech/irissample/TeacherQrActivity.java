package com.iritech.irissample;

import android.content.*;
import android.graphics.Bitmap;
import android.os.*;
import android.view.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import retrofit2.*;

/** Displays only server-issued tickets; backgrounding immediately clears the current QR. */
public class TeacherQrActivity extends AppCompatActivity {
    private AttendanceSessionRepository repository;
    private AttendanceSessionRepository.Session session;
    private AttendanceContextGuard.Monitor monitor;
    private TextView message;
    private ImageView image;
    private Bitmap bitmap;
    private Call<?> pending;
    private int generation;
    private long expires;
    private boolean foreground;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Runnable tick=new Runnable(){public void run(){
        if(!allowed()){clearQr();if(message!=null)message.setText(R.string.qr_session_ended);return;}
        long left=expires-SystemClock.elapsedRealtime();
        if(left<=0){clearQr();issue();return;}
        message.setText(getString(R.string.qr_remaining,(left+999)/1000));handler.postDelayed(this,250);
    }};
    static Intent intent(Context context,String subject,AttendanceSessionRepository.Session row){
        return new Intent(context,TeacherQrActivity.class).putExtra("identity",AttendanceSessionRepository.identity(context))
                .putExtra("subject_id",subject).putExtra("session_id",row.session_id).putExtra("session_version",row.version);
    }
    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        Bundle identity=getIntent().getBundleExtra("identity");String subject=getIntent().getStringExtra("subject_id");
        String id=getIntent().getStringExtra("session_id");int version=getIntent().getIntExtra("session_version",0);
        if(identity==null||subject==null||id==null||version<1){finish();return;}
        try{DynamicQrProtocol.id(id);repository=createRepository(subject,identity);}catch(IllegalArgumentException error){finish();return;}
        if(!repository.authorized()){finish();return;}
        session=new AttendanceSessionRepository.Session();session.subject_id=subject;session.session_id=id;session.version=version;session.state="OPEN";
        LinearLayout body=FeatureUi.screen(this,getString(R.string.qr_teacher_title));
        FeatureUi.text(body,subject+" · "+id);FeatureUi.text(body,getString(R.string.qr_teacher_notice));
        image=new ImageView(this);image.setContentDescription(getString(R.string.qr_teacher_title));
        image.setAdjustViewBounds(true);body.addView(image,new LinearLayout.LayoutParams(-1,FeatureUi.dp(this,320)));
        message=FeatureUi.text(body,"");FeatureUi.status(message);
        FeatureUi.button(body,getString(R.string.qr_refresh)).setOnClickListener(v->{if(allowed()){cancel();capabilities();}});
    }
    protected AttendanceSessionRepository createRepository(String subject,Bundle identity){return new AttendanceSessionRepository(this,subject,identity);}
    private boolean allowed(){return foreground&&!isFinishing()&&repository!=null&&repository.authorized();}
    private void capabilities(){
        if(!allowed())return;clearQr();message.setText(R.string.qr_loading);
        Call<DynamicQrProtocol.Capabilities> call=repository.qrCapabilities();pending=call;int request=++generation;
        call.enqueue(new Callback<DynamicQrProtocol.Capabilities>(){
            public void onResponse(Call<DynamicQrProtocol.Capabilities> c,Response<DynamicQrProtocol.Capabilities> r){
                if(r.errorBody()!=null)r.errorBody().close();if(!current(c,request))return;pending=null;
                if(r.isSuccessful()&&DynamicQrProtocol.supported(r.body()))issue();
                else message.setText(r.isSuccessful()||r.code()==404||r.code()==501?R.string.qr_backend_pending:R.string.qr_request_failed);
            }
            public void onFailure(Call<DynamicQrProtocol.Capabilities> c,Throwable t){if(current(c,request)){pending=null;message.setText(R.string.qr_request_failed);}}
        });
    }
    private void issue(){
        if(!allowed())return;clearQr();
        if(AttendanceContextGuard.check(this,session.subject_id)!=AttendanceContextPolicy.Verdict.PASS){message.setText(R.string.qr_context_required);return;}
        message.setText(R.string.qr_issuing);long sent=SystemClock.elapsedRealtime();
        Call<DynamicQrProtocol.Ticket> call;
        try{call=repository.qrTicket(session);}catch(RuntimeException error){message.setText(R.string.qr_request_failed);return;}
        pending=call;int request=++generation;call.enqueue(new Callback<DynamicQrProtocol.Ticket>(){
            public void onResponse(Call<DynamicQrProtocol.Ticket> c,Response<DynamicQrProtocol.Ticket> r){
                if(r.errorBody()!=null)r.errorBody().close();if(!current(c,request))return;pending=null;
                if(!r.isSuccessful()){message.setText(r.code()==404||r.code()==501?R.string.qr_backend_pending:R.string.qr_request_failed);return;}
                try{
                    long deadline=DynamicQrProtocol.validateTicket(r.body(),session.subject_id,session.session_id,session.version,sent,SystemClock.elapsedRealtime());
                    Bitmap code=AttendancePdfRenderer.qr(DynamicQrProtocol.PREFIX+r.body().ticket,640);
                    if(!allowed()||deadline<=SystemClock.elapsedRealtime()){code.recycle();message.setText(R.string.qr_expired);return;}
                    bitmap=code;image.setImageBitmap(bitmap);expires=deadline;getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);tick.run();
                }catch(IllegalArgumentException error){message.setText(R.string.qr_request_failed);}
            }
            public void onFailure(Call<DynamicQrProtocol.Ticket> c,Throwable t){if(current(c,request)){pending=null;message.setText(R.string.qr_request_failed);}}
        });
    }
    private boolean current(Call<?> call,int request){return allowed()&&pending==call&&request==generation;}
    private void clearQr(){handler.removeCallbacks(tick);expires=0;if(image!=null)image.setImageDrawable(null);if(bitmap!=null){bitmap.recycle();bitmap=null;}
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    private void cancel(){generation++;if(pending!=null)pending.cancel();pending=null;clearQr();}
    @Override protected void onResume(){super.onResume();foreground=true;
        if(repository==null)return;if(!repository.authorized()){finish();return;}
        monitor=new AttendanceContextGuard.Monitor(this,session.subject_id);capabilities();}
    @Override protected void onPause(){foreground=false;cancel();if(monitor!=null){monitor.close();monitor=null;}super.onPause();}
    @Override protected void onDestroy(){cancel();super.onDestroy();}
}
