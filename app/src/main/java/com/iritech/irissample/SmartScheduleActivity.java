package com.iritech.irissample;

import android.Manifest;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.*;
import androidx.core.content.ContextCompat;

public class SmartScheduleActivity extends AppCompatActivity {
    private SmartScheduleRepository repository;
    private SchedulePanel panel;
    private Button reminders;
    private TextView status;
    static Intent intent(Context c){return new Intent(c,SmartScheduleActivity.class).putExtra("identity",ExistingStudentEnrollmentRepository.identity(c));}
    @Override protected void onCreate(Bundle state){
        super.onCreate(state);
        Bundle identity=getIntent().getBundleExtra("identity");
        String expected=getIntent().getStringExtra("reminder_scope");
        if(identity==null&&expected!=null&&expected.equals(SmartScheduleReminders.scope(this))&&AccessPolicy.email()==null){
            startActivity(new Intent(this,LoginActivity.class));finish();return;
        }
        if(identity==null&&expected!=null&&expected.equals(SmartScheduleReminders.scope(this))&&AccessPolicy.email()!=null)
            identity=ExistingStudentEnrollmentRepository.identity(this);
        if(identity==null){finish();return;}
        repository=new SmartScheduleRepository(this,identity);
        if(!repository.authorized()){finish();return;}
        LinearLayout content = QuickPanel.open(this, R.string.quick_schedule);
        QuickPanel.line(content, getString(R.string.quick_period));
        LinearLayout rows = new LinearLayout(this);
        rows.setOrientation(LinearLayout.VERTICAL);
        content.addView(rows);
        status = QuickPanel.line(content, "");
        reminders=FeatureUi.button(content,"");reminders.setOnClickListener(v->{
            if(!repository.authorized())return;
            if(SmartScheduleReminders.enabled(this,SmartScheduleReminders.scope(this))){SmartScheduleReminders.enable(this,false);showSetting();return;}
            if(Build.VERSION.SDK_INT>=33&&ContextCompat.checkSelfPermission(this,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED)
                ActivityCompat.requestPermissions(this,new String[]{Manifest.permission.POST_NOTIFICATIONS},71);
            else enable();
        });
        FeatureUi.primary(reminders);
        panel=new SchedulePanel(rows,true,this::startActivity);showSetting();
    }
    private void enable(){if(repository!=null&&repository.authorized()){SmartScheduleReminders.enable(this,true);showSetting();}}
    private void showSetting(){
        boolean enabled=SmartScheduleReminders.enabled(this,SmartScheduleReminders.scope(this));
        reminders.setText(enabled?R.string.schedule_disable:R.string.schedule_enable);
        int lead=SmartScheduleReminders.lead(this);
        status.setText(enabled?(SmartScheduleReminders.notificationsAllowed(this)?getString(R.string.schedule_enabled,lead):getString(R.string.schedule_blocked)):getString(R.string.schedule_disabled,lead));
    }
    @Override public void onRequestPermissionsResult(int request,String[] permissions,int[] results){super.onRequestPermissionsResult(request,permissions,results);
        if(request==71){if(results.length>0&&results[0]==PackageManager.PERMISSION_GRANTED)enable();else if(status!=null)status.setText(R.string.schedule_blocked);}}
    @Override protected void onResume(){super.onResume();if(repository==null||!repository.authorized()){finish();return;}showSetting();panel.start();SmartScheduleReminders.refresh(this);}
    @Override protected void onPause(){if(panel!=null)panel.stop();super.onPause();}
    @Override protected void onDestroy(){if(panel!=null)panel.close();super.onDestroy();}
}
