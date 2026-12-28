package com.iritech.irissample;

import android.content.*;
import androidx.work.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.TimeUnit;

final class SmartScheduleReminders {
    static final String PREFS="smart_schedule", TAG="smart-schedule-reminder", CHANNEL="class_schedule", LEAD="lead_minutes";
    /** Minutes before class a reminder may be shown; anything else stored is ignored. */
    static final int[] LEAD_CHOICES={5,10,15,30,60};
    static final int DEFAULT_LEAD=10;
    private SmartScheduleReminders() {}
    /** Durable principal binding, including login epoch; contains no credentials. */
    static String scope(Context context) {
        com.iritech.irissample.sync.data.AndroidSyncPrefs p=new com.iritech.irissample.sync.data.AndroidSyncPrefs(context);
        SharedPreferences login=context.getSharedPreferences("login_session",Context.MODE_PRIVATE);
        String email=AccessPolicy.email();
        String saved=login.getString("email",null);
        long at=login.getLong("signed_in_at",0),age=System.currentTimeMillis()-at;
        if(email==null) { if(saved==null||age<0||age>=12*60*60*1000L) return null; email=saved; }
        if(p.isAccountTransitionPending()||p.isScopeInvalid()||p.isServerMode()&&p.getAuthToken().isEmpty()) return null;
        try {
            String value=email+"\n"+at+"\n"+p.isServerMode()+"\n"+p.getServerUrl()+"\n"+p.getServerAccountId()+"\n"+p.getScopeSignature()+"\n"+p.getSessionGeneration();
            byte[] digest=MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder s=new StringBuilder(); for(byte b:digest)s.append(String.format(Locale.ROOT,"%02x",b&255)); return s.toString();
        }catch(java.security.NoSuchAlgorithmException impossible){throw new IllegalStateException(impossible);}
    }
    static String email(Context c) { return AccessPolicy.email()!=null?AccessPolicy.email():c.getSharedPreferences("login_session",Context.MODE_PRIVATE).getString("email",null); }
    // The preference survives sign-in. Queued work still belongs to one login epoch.
    private static String preference(Context c) {
        com.iritech.irissample.sync.data.AndroidSyncPrefs p =
                new com.iritech.irissample.sync.data.AndroidSyncPrefs(c);
        return "enabled:" + (p.isServerMode() ? p.getServerUrl() + "\n" + p.getServerAccountId() : "local")
                + "\n" + email(c);
    }
    static boolean enabled(Context c,String scope) {
        if (scope == null || !scope.equals(scope(c))) return false;
        SharedPreferences settings = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        return settings.getBoolean(preference(c), settings.getBoolean(scope, false));
    }
    static void channel(Context c) {
        if(android.os.Build.VERSION.SDK_INT>=26)((android.app.NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE))
                .createNotificationChannel(new android.app.NotificationChannel(CHANNEL,c.getString(R.string.schedule_title),android.app.NotificationManager.IMPORTANCE_DEFAULT));
    }
    static boolean notificationsAllowed(Context c) {
        if(!androidx.core.app.NotificationManagerCompat.from(c).areNotificationsEnabled())return false;
        if(android.os.Build.VERSION.SDK_INT>=26){android.app.NotificationChannel channel=((android.app.NotificationManager)c.getSystemService(Context.NOTIFICATION_SERVICE)).getNotificationChannel(CHANNEL);
            if(channel!=null&&channel.getImportance()==android.app.NotificationManager.IMPORTANCE_NONE)return false;}
        return true;
    }
    static int lead(Context c) {
        int value=c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).getInt(LEAD,DEFAULT_LEAD);
        for(int choice:LEAD_CHOICES) if(choice==value) return value;
        return DEFAULT_LEAD;
    }
    /** Changing the lead time drops reminders planned with the old one and plans them again. */
    static void setLead(Context c,int minutes) {
        boolean known=false; for(int choice:LEAD_CHOICES) known|=choice==minutes;
        if(!known) throw new IllegalArgumentException("Unsupported reminder lead");
        c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putInt(LEAD,minutes).apply();
        WorkManager.getInstance(c.getApplicationContext()).cancelAllWorkByTag(TAG);
        refresh(c);
    }
    static void remember(Context c,boolean enabled) {
        String scope=scope(c); if(scope==null) throw new SecurityException();
        c.getSharedPreferences(PREFS,Context.MODE_PRIVATE).edit().putBoolean(preference(c),enabled).remove(scope).apply();
    }
    static void enable(Context c,boolean enabled) {
        remember(c,enabled);
        if(enabled) { channel(c); refresh(c); } // Old scoped work rechecks preference and occurrence at execution.
    }
    static void refresh(Context c) {
        String scope=scope(c); if(scope==null || !enabled(c,scope) && !AutoReport.anyEnabled(c)) return;
        WorkManager wm=WorkManager.getInstance(c.getApplicationContext());
        wm.enqueueUniquePeriodicWork(TAG+"-planner",ExistingPeriodicWorkPolicy.KEEP,
                new PeriodicWorkRequest.Builder(SmartScheduleWorker.class,6,TimeUnit.HOURS).build());
        wm.enqueueUniqueWork(TAG+"-refresh",ExistingWorkPolicy.KEEP,new OneTimeWorkRequest.Builder(SmartScheduleWorker.class).build());
    }
    static void plan(Context c) {
        String scope=scope(c); if(scope==null || !enabled(c,scope) && !AutoReport.anyEnabled(c)) return;
        long now=System.currentTimeMillis();
        int lead=lead(c);
        List<SmartSchedulePlanner.Occurrence> rows=SmartSchedulePlanner.upcoming(SmartScheduleRepository.courses(c,email(c)),now,2);
        for(SmartSchedulePlanner.Occurrence row:rows) for(String kind:new String[]{"before","end"}) {
            if (!enabled(c,scope) && ("before".equals(kind) || !AutoReport.enabled(c,row.course.id))) continue;
            long when="before".equals(kind)?row.start-lead*SmartSchedulePlanner.MINUTE:row.end;
            if(when<=now) continue;
            Data data=new Data.Builder().putString("scope",scope).putString("subject",row.course.id).putLong("start",row.start).putLong("end",row.end).putString("kind",kind).putInt("lead",lead).build();
            String name=TAG+scope+row.key()+kind+("before".equals(kind)?lead:"");
            WorkManager.getInstance(c).enqueueUniqueWork(name,ExistingWorkPolicy.KEEP,new OneTimeWorkRequest.Builder(SmartScheduleWorker.class)
                    .setInputData(data).setInitialDelay(when-now,TimeUnit.MILLISECONDS).addTag(TAG).build());
        }
    }
}
