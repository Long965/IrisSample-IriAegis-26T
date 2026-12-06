package com.iritech.irissample;

import android.os.Looper;
import org.robolectric.Shadows;
import static org.junit.Assert.*;

/** Drain both worker completion and main-thread delivery before observing list data. */
final class StudentListTestAwait {
    static void loaded(StudentListActivity activity) {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(15);
        do {
            Shadows.shadowOf(Looper.getMainLooper()).idle();
            if (activity.listModel == null || !activity.listModel.loading()) return;
            try { Thread.sleep(10); }
            catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new AssertionError(error);
            }
        } while (System.nanoTime() < deadline);
        fail("Student list background reload did not finish");
    }
}
