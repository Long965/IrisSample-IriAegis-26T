package com.iritech.irissample;

import android.graphics.Bitmap;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Main-thread bindings with bounded background decoding and no retained Activity. */
final class StudentAvatarLoader implements AutoCloseable {
    interface Decoder { Bitmap decode(String path); }

    private final ThreadPoolExecutor worker;
    private final Decoder decoder;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Map<ImageView, Request> requests = new WeakHashMap<>();
    private volatile boolean closed;

    StudentAvatarLoader() {
        this(path -> ImageCache.loadThumbnail(path, 4));
    }

    StudentAvatarLoader(Decoder decoder) {
        this.decoder = decoder;
        worker = new ThreadPoolExecutor(1, 1, 15, TimeUnit.SECONDS,
                new ArrayBlockingQueue<>(32), runnable -> {
                    Thread thread = new Thread(runnable, "student-avatar");
                    thread.setDaemon(true);
                    return thread;
                });
        worker.allowCoreThreadTimeOut(true);
    }

    void bind(ImageView image, TextView initials, String path) {
        Request previous = requests.remove(image);
        if (previous != null && previous.future != null) previous.future.cancel(true);
        worker.purge();
        image.setImageDrawable(null);
        image.setVisibility(View.GONE);
        initials.setVisibility(View.VISIBLE);
        if (closed || path == null || path.isEmpty()) return;

        Request request = new Request(image, initials);
        requests.put(image, request);
        try {
            request.future = worker.submit(() -> {
                Bitmap bitmap = decoder.decode(path);
                if (!closed && !Thread.currentThread().isInterrupted()) {
                    main.post(() -> deliver(request, bitmap));
                }
            });
        } catch (RejectedExecutionException busyOrClosed) {
            // Keep initials if rapid scrolling fills the bounded decode queue.
            requests.remove(image);
        }
    }

    private void deliver(Request request, Bitmap bitmap) {
        ImageView image = request.image.get();
        TextView initials = request.initials.get();
        if (closed || image == null || initials == null || requests.get(image) != request) return;
        requests.remove(image);
        if (bitmap == null || bitmap.isRecycled()) return;
        image.setImageBitmap(bitmap);
        image.setVisibility(View.VISIBLE);
        initials.setVisibility(View.INVISIBLE);
    }

    @Override public void close() {
        closed = true;
        for (Request request : requests.values()) {
            if (request.future != null) request.future.cancel(true);
        }
        requests.clear();
        worker.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private static final class Request {
        final WeakReference<ImageView> image;
        final WeakReference<TextView> initials;
        Future<?> future;

        Request(ImageView image, TextView initials) {
            this.image = new WeakReference<>(image);
            this.initials = new WeakReference<>(initials);
        }
    }
}
