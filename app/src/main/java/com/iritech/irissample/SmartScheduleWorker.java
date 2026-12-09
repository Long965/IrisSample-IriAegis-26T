package com.iritech.irissample;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.Build;
import androidx.annotation.NonNull;
import androidx.core.app.*;
import androidx.core.content.ContextCompat;
import androidx.work.*;
import java.util.*;

public class SmartScheduleWorker extends Worker {
    public SmartScheduleWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    static boolean eligible(Context c,Data data,long now){
        String scope=data.getString("scope");
        if(scope==null||!scope.equals(SmartScheduleReminders.scope(c))||!SmartScheduleReminders.enabled(c,scope))return false;
        String kind=data.getString("kind");if(!"before".equals(kind)&&!"end".equals(kind))return false;
        long start=data.getLong("start",0),end=data.getLong("end",0);boolean before="before".equals(kind);
        long when=before?start-10*SmartSchedulePlanner.MINUTE:end;
        if(now<when||now-when>10*SmartSchedulePlanner.MINUTE||before&&now>=start)return false;
        for(SmartSchedulePlanner.Occurrence row:SmartSchedulePlanner.upcoming(SmartScheduleRepository.courses(c,SmartScheduleReminders.email(c)),start-1,1))
            if(row.course.id.equals(data.getString("subject"))&&row.start==start&&row.end==end)return true;
        return false;
    }
    @NonNull @Override public Result doWork() {
        Context c=getApplicationContext();
        try {
            String scope=getInputData().getString("scope");
            if(scope==null) { SmartScheduleReminders.plan(c); return Result.success(); }
            long now=System.currentTimeMillis(),start=getInputData().getLong("start",0);
            boolean before="before".equals(getInputData().getString("kind"));
            // Doze may delay work. Never emit an obsolete or excessively late reminder.
            if(!eligible(c,getInputData(),now)||!scope.equals(SmartScheduleReminders.scope(c)))return Result.success();
            String subject=getInputData().getString("subject");
            if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) return Result.success();
            NotificationManager manager=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
            SmartScheduleReminders.channel(c);
            Intent intent=new Intent(c,SmartScheduleActivity.class).putExtra("reminder_scope",scope);
            int id=Objects.hash(scope,subject,start,before);
            PendingIntent tap=PendingIntent.getActivity(c,id,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            Notification notification=new NotificationCompat.Builder(c,SmartScheduleReminders.CHANNEL).setSmallIcon(R.drawable.ic_modern_course)
                    .setContentTitle(c.getString(before?R.string.schedule_before:R.string.schedule_end))
                    .setContentText(c.getString(R.string.schedule_notification_body)).setContentIntent(tap).setAutoCancel(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).build();
            manager.notify(id,notification);
        } catch(SecurityException ignored) { return Result.success(); }
        catch(RuntimeException ignored) { return Result.retry(); }
        return Result.success();
    }
}
