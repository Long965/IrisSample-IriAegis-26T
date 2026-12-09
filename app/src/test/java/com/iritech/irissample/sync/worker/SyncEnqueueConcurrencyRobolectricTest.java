package com.iritech.irissample.sync.worker;

import android.app.Application;
import android.content.Context;
import com.iritech.irissample.sync.data.AndroidSyncPrefs;
import java.util.concurrent.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=29,application=Application.class)
public class SyncEnqueueConcurrencyRobolectricTest {
    @Test public void uiEnqueueDoesNotWaitForNetworkOrSessionMonitor() throws Exception {
        Context context=RuntimeEnvironment.getApplication();
        new AndroidSyncPrefs(context).setServerMode(false);
        ExecutorService threads=Executors.newFixedThreadPool(2);
        CountDownLatch held=new CountDownLatch(1),release=new CountDownLatch(1);
        Future<?> holder=threads.submit(()->{synchronized(SyncWorkScheduler.class){held.countDown();
            try{release.await();}catch(InterruptedException error){Thread.currentThread().interrupt();}}});
        try{
            assertTrue(held.await(3,TimeUnit.SECONDS));
            Future<?> enqueue=threads.submit(()->{
                SyncWorkScheduler.triggerForegroundSyncIfServerMode(context);
                SyncWorkScheduler.triggerSyncIfServerMode(context);
            });
            enqueue.get(3,TimeUnit.SECONDS);
            assertEquals("network monitor is still held",1,release.getCount());
        }finally{release.countDown();holder.get(3,TimeUnit.SECONDS);threads.shutdownNow();}
    }
}
