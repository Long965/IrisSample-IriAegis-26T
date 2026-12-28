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
        if(scope==null||!scope.equals(SmartScheduleReminders.scope(c)))return false;
        String kind=data.getString("kind");if(!"before".equals(kind)&&!"end".equals(kind))return false;
        long start=data.getLong("start",0),end=data.getLong("end",0);boolean before="before".equals(kind);
        if (!SmartScheduleReminders.enabled(c,scope)
                && (before || !AutoReport.enabled(c,data.getString("subject")))) return false;
        int lead=data.getInt("lead",SmartScheduleReminders.DEFAULT_LEAD);
        if(before&&lead!=SmartScheduleReminders.lead(c))return false; // planned with an older lead time
        long when=before?start-lead*SmartSchedulePlanner.MINUTE:end;
        if(now<when||now-when>10*SmartSchedulePlanner.MINUTE||before&&now>=start)return false;
        for(SmartSchedulePlanner.Occurrence row:SmartSchedulePlanner.upcoming(SmartScheduleRepository.courses(c,SmartScheduleReminders.email(c)),start-1,1))
            if(row.course.id.equals(data.getString("subject"))&&row.start==start&&row.end==end)return true;
        return false;
    }
    private static String courseName(Context c,String subject,long start){
        for(SmartSchedulePlanner.Occurrence row:SmartSchedulePlanner.upcoming(SmartScheduleRepository.courses(c,SmartScheduleReminders.email(c)),start-1,1))
            if(row.course.id.equals(subject)&&row.start==start)return row.course.name;
        return null;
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
            AutoReport.Outcome delivery = before ? new AutoReport.Outcome() : AutoReport.sendAfterClass(c, subject, start);
            if (delivery.retry && getRunAttemptCount() < 2 && scope.equals(SmartScheduleReminders.scope(c)))
                return Result.retry();
            String report = delivery.message;
            if (!SmartScheduleReminders.enabled(c,scope)) return Result.success();
            if(Build.VERSION.SDK_INT>=33 && ContextCompat.checkSelfPermission(c,Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) return Result.success();
            NotificationManager manager=(NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE);
            SmartScheduleReminders.channel(c);
            Intent intent=new Intent(c,SmartScheduleActivity.class).putExtra("reminder_scope",scope);
            int id=Objects.hash(scope,subject,start,before);
            PendingIntent tap=PendingIntent.getActivity(c,id,intent,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
            int lead=getInputData().getInt("lead",SmartScheduleReminders.DEFAULT_LEAD);
            String course=courseName(c,subject,start);
            java.text.SimpleDateFormat clock=new java.text.SimpleDateFormat("HH:mm",new Locale("vi","VN"));
            clock.setTimeZone(SmartSchedulePlanner.ZONE);
            String title=before?c.getString(R.string.schedule_before_lead,lead):c.getString(R.string.schedule_end);
            String body=c.getString(before?R.string.schedule_before_body:R.string.schedule_end_body,
                    course==null?c.getString(R.string.schedule_title):course,clock.format(new Date(before?start:getInputData().getLong("end",0))))+report;
            // The lock screen shows only the generic line; course details stay private.
            Notification hidden=new NotificationCompat.Builder(c,SmartScheduleReminders.CHANNEL).setSmallIcon(R.drawable.ic_modern_course)
                    .setContentTitle(title).setContentText(c.getString(R.string.schedule_notification_body)).build();
            Notification notification=new NotificationCompat.Builder(c,SmartScheduleReminders.CHANNEL).setSmallIcon(R.drawable.ic_modern_course)
                    .setColor(ContextCompat.getColor(c,R.color.colorPrimary))
                    .setContentTitle(title).setContentText(body)
                    .setStyle(new NotificationCompat.BigTextStyle().bigText(body+"\n"+c.getString(R.string.schedule_notification_body)))
                    .setCategory(NotificationCompat.CATEGORY_REMINDER).setPriority(NotificationCompat.PRIORITY_DEFAULT)
                    .setWhen(before?start:System.currentTimeMillis()).setShowWhen(true)
                    .setContentIntent(tap).setAutoCancel(true)
                    .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden).build();
            post(c,scope,manager,id,notification);
        } catch(SecurityException ignored) { return Result.success(); }
        catch(RuntimeException ignored) { return Result.retry(); }
        return Result.success();
    }
    /**
     * Gửi báo cáo có thể chờ vài phút, giảng viên có thể đã đăng xuất trong lúc đó nên phải kiểm tra lại phiên.
     * Dùng chung khóa với đăng xuất để thông báo không lọt ra ngay sau khi đăng xuất vừa xóa hết thông báo.
     */
    static void post(Context c,String scope,NotificationManager manager,int id,Notification notification){
        synchronized(com.iritech.irissample.sync.worker.SyncWorkScheduler.class){
            if(scope.equals(SmartScheduleReminders.scope(c)))manager.notify(id,notification);
        }
    }
}
