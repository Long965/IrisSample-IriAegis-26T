package com.iritech.irissample;
import android.content.Context;
import androidx.annotation.NonNull;
import androidx.work.*;
public final class LocalAttendanceImportWorker extends Worker {
    public LocalAttendanceImportWorker(@NonNull Context c,@NonNull WorkerParameters p){super(c,p);}
    @NonNull @Override public Result doWork(){return LocalAttendanceBridge.drain(getApplicationContext())?Result.success():getRunAttemptCount()<5?Result.retry():Result.failure();}
}
