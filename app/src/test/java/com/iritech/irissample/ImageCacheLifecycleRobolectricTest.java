package com.iritech.irissample;

import android.graphics.Bitmap;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;
import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 29)
public class ImageCacheLifecycleRobolectricTest {
    private Bitmap image;

    @Before public void setup() {
        ImageCache.clear();
        AccessPolicy.signIn("cache@example.invalid");
        image = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
        ImageCache.put("synthetic-avatar", image);
        assertSame(image, ImageCache.get("synthetic-avatar"));
    }

    @After public void cleanup() {
        AccessPolicy.signOut();
        ImageCache.clear();
        DatabaseHelper.resetInstance();
        RuntimeEnvironment.getApplication().deleteDatabase("attendance.db");
    }

    @Test public void logoutInvalidatesImagesWithoutRecyclingDisplayedBitmap() {
        AccessPolicy.signOut();
        assertNull(ImageCache.get("synthetic-avatar"));
        assertFalse(image.isRecycled());
    }

    @Test public void newLoginEvenWithSameEmailInvalidatesPreviousImages() {
        AccessPolicy.signIn("cache@example.invalid");
        assertNull(ImageCache.get("synthetic-avatar"));
    }

    @Test public void replacingServerCacheInvalidatesImages() {
        DatabaseHelper.getInstance(RuntimeEnvironment.getApplication()).clearServerCache();
        assertNull(ImageCache.get("synthetic-avatar"));
    }

    @Test public void decodeThatFinishesAfterInvalidationCannotReturnOrRepopulateOldImage() throws Exception {
        java.util.concurrent.ExecutorService worker = java.util.concurrent.Executors.newSingleThreadExecutor();
        java.util.concurrent.CountDownLatch decoding = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        try {
            java.util.concurrent.Future<Bitmap> pending = worker.submit(() -> ImageCache.loadCached("in-flight", () -> {
                decoding.countDown();
                try { assertTrue(release.await(5, java.util.concurrent.TimeUnit.SECONDS)); }
                catch (InterruptedException e) { throw new AssertionError(e); }
                return image;
            }));
            assertTrue(decoding.await(5, java.util.concurrent.TimeUnit.SECONDS));
            AccessPolicy.signOut();
            release.countDown();
            assertNull(pending.get(5, java.util.concurrent.TimeUnit.SECONDS));
            assertNull(ImageCache.get("in-flight"));
            assertFalse(image.isRecycled());
        } finally { release.countDown(); worker.shutdownNow(); }
    }

    @Test public void currentDecodeCanBeReusedUntilCacheIsCleared() {
        assertSame(image, ImageCache.loadCached("current", () -> image));
        assertSame(image, ImageCache.loadCached("current", () -> { throw new AssertionError("Unexpected decode"); }));
        ImageCache.clear();
        assertNull(ImageCache.get("current"));
    }
}
