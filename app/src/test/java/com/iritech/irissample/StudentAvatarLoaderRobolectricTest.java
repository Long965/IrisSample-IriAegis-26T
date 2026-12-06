package com.iritech.irissample;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.Shadows;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 23)
@LooperMode(LooperMode.Mode.PAUSED)
public class StudentAvatarLoaderRobolectricTest {
    private StudentAvatarLoader loader;
    private ImageView image;
    private TextView initials;
    private final Bitmap first = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888);
    private final Bitmap second = Bitmap.createBitmap(3, 3, Bitmap.Config.ARGB_8888);

    @Before public void setup() {
        image = new ImageView(RuntimeEnvironment.getApplication());
        initials = new TextView(RuntimeEnvironment.getApplication());
        initials.setText("AB");
    }

    @After public void cleanup() {
        if (loader != null) loader.close();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
    }

    private void drainWorker() throws Exception {
        Field field = StudentAvatarLoader.class.getDeclaredField("worker");
        field.setAccessible(true);
        ((ThreadPoolExecutor) field.get(loader)).submit(() -> {}).get(10, TimeUnit.SECONDS);
    }

    private Bitmap displayed() { return ((BitmapDrawable) image.getDrawable()).getBitmap(); }

    @Test public void decodeRunsOffMainAndPublishesOnlyOnMain() throws Exception {
        AtomicBoolean decodedOnMain = new AtomicBoolean(true);
        loader = new StudentAvatarLoader(path -> {
            decodedOnMain.set(Thread.currentThread() == Looper.getMainLooper().getThread());
            return first;
        });
        loader.bind(image, initials, "first");
        drainWorker();
        assertFalse(decodedOnMain.get());
        assertNull(image.getDrawable());
        assertEquals(View.VISIBLE, initials.getVisibility());
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(first, displayed());
        assertEquals(View.VISIBLE, image.getVisibility());
        assertEquals(View.INVISIBLE, initials.getVisibility());
    }

    @Test public void recycledRowRejectsAlreadyPostedOldImage() throws Exception {
        loader = new StudentAvatarLoader(path -> "first".equals(path) ? first : second);
        loader.bind(image, initials, "first");
        drainWorker(); // First result is waiting on main when this row changes identity.
        loader.bind(image, initials, "second");
        drainWorker();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(second, displayed());
    }

    @Test public void bindingMissingPhotoClearsPreviousBitmapAndRejectsPendingResult() throws Exception {
        loader = new StudentAvatarLoader(path -> first);
        loader.bind(image, initials, "first");
        drainWorker();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertSame(first, displayed());
        loader.bind(image, initials, "first");
        drainWorker();
        loader.bind(image, initials, null);
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(image.getDrawable());
        assertEquals(View.GONE, image.getVisibility());
        assertEquals(View.VISIBLE, initials.getVisibility());
    }

    @Test public void closingWithPendingResultNeverUpdatesViewOrStartsAnotherDecode() throws Exception {
        AtomicInteger decodes = new AtomicInteger();
        loader = new StudentAvatarLoader(path -> { decodes.incrementAndGet(); return first; });
        loader.bind(image, initials, "first");
        drainWorker();
        loader.close();
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        loader.bind(image, initials, "second");
        assertNull(image.getDrawable());
        assertEquals(1, decodes.get());
        assertEquals(View.VISIBLE, initials.getVisibility());
    }

    @Test public void closingDuringUninterruptibleDecodeRejectsItsLateResult() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch finished = new CountDownLatch(1);
        loader = new StudentAvatarLoader(path -> {
            started.countDown();
            try {
                boolean released = false;
                while (!released) {
                    try { released = release.await(10, TimeUnit.SECONDS); }
                    catch (InterruptedException ignored) { /* Model a decoder that cannot cancel. */ }
                }
                return first;
            } finally { finished.countDown(); }
        });
        loader.bind(image, initials, "first");
        try {
            assertTrue(started.await(10, TimeUnit.SECONDS));
            loader.close();
        } finally { release.countDown(); }
        assertTrue(finished.await(10, TimeUnit.SECONDS));
        Shadows.shadowOf(Looper.getMainLooper()).idle();
        assertNull(image.getDrawable());
        assertEquals(View.VISIBLE, initials.getVisibility());
    }
}
