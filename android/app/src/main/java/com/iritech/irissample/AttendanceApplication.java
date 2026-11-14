package com.iritech.irissample;

import android.app.Activity;
import android.app.Application;
import android.os.Bundle;
import androidx.multidex.MultiDexApplication;
import com.iritech.irissample.sync.worker.SyncWorkScheduler;

/** Refresh the PostgreSQL-backed cache whenever the app comes to the foreground. */
public class AttendanceApplication extends MultiDexApplication {
    @Override
    public void onCreate() {
        super.onCreate();
        registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override public void onActivityCreated(Activity activity, Bundle state) { }
            @Override public void onActivityStarted(Activity activity) { }
            @Override public void onActivityResumed(Activity activity) {
                if (activity instanceof LoginActivity || activity instanceof ServerSettingsActivity) return;
                SyncWorkScheduler.triggerForegroundSyncIfServerMode(activity);
            }
            @Override public void onActivityPaused(Activity activity) { }
            @Override public void onActivityStopped(Activity activity) { }
            @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }
            @Override public void onActivityDestroyed(Activity activity) { }
        });
    }
}
