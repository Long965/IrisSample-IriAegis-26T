package com.iritech.irissample;

import android.app.Activity;
import android.graphics.ImageFormat;
import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.hardware.Camera;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.TextureView;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;

import com.google.zxing.BinaryBitmap;
import com.google.zxing.PlanarYUVLuminanceSource;
import com.google.zxing.ReaderException;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeReader;
import java.io.IOException;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Camera sau. Chỉ lấy một khung mỗi lần, giải mã vùng vuông ở giữa ngoài luồng giao diện. */
@SuppressWarnings("deprecation")
final class QrCamera implements TextureView.SurfaceTextureListener {
    interface Listener { void read(String code); }

    private final Activity host;
    private final TextureView preview;
    private final Listener listener;
    private final Runnable error;
    private final Button torch;
    private final ExecutorService decoder = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private Camera camera;
    private int width, height;

    QrCamera(Activity host, LinearLayout body, Listener listener, Runnable error) {
        this.host = host;
        this.listener = listener;
        // TextureView có thể báo lỗi khi đang vẽ, thay màn hình ở lượt kế tiếp.
        this.error = () -> main.post(() -> { if (!decoder.isShutdown()) error.run(); });
        FrameLayout frame = new FrameLayout(host) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int side = Math.min(MeasureSpec.getSize(widthSpec), FeatureUi.dp(host, 400));
                int exact = MeasureSpec.makeMeasureSpec(side, MeasureSpec.EXACTLY);
                super.onMeasure(exact, exact);
            }
        };
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.gravity = Gravity.CENTER_HORIZONTAL;
        params.bottomMargin = FeatureUi.dp(host, 16);
        body.addView(frame, params);
        preview = new TextureView(host);
        frame.addView(preview, -1, -1);
        GradientDrawable border = new GradientDrawable();
        border.setStroke(FeatureUi.dp(host, 4), host.getColor(R.color.iris_glow));
        frame.setForeground(border);
        torch = FeatureUi.button(body, "Bật đèn pin");
        torch.setVisibility(View.GONE);
        torch.setOnClickListener(v -> toggleTorch());
        preview.setSurfaceTextureListener(this);
    }

    @Override public void onSurfaceTextureAvailable(SurfaceTexture surface, int w, int h) {
        if (decoder.isShutdown()) return;
        try {
            Camera.CameraInfo info = new Camera.CameraInfo();
            int id = 0;
            for (; id < Camera.getNumberOfCameras(); id++) {
                Camera.getCameraInfo(id, info);
                if (info.facing == Camera.CameraInfo.CAMERA_FACING_BACK) break;
            }
            if (id == Camera.getNumberOfCameras()) { error.run(); return; }
            camera = Camera.open(id);
            camera.setErrorCallback((reason, source) -> { if (source == camera) error.run(); });
            int rotation = host.getWindowManager().getDefaultDisplay().getRotation() * 90;
            int degrees = (info.orientation - rotation + 360) % 360;
            camera.setDisplayOrientation(degrees);
            Camera.Parameters config = camera.getParameters();
            Camera.Size best = config.getPreviewSize();
            List<Camera.Size> sizes = config.getSupportedPreviewSizes();
            if (sizes != null) {
                for (Camera.Size size : sizes) {
                    if (best == null || Math.abs(size.width - 1280) < Math.abs(best.width - 1280)) best = size;
                }
            }
            width = best.width;
            height = best.height;
            config.setPreviewSize(width, height);
            config.setPreviewFormat(ImageFormat.NV21);
            List<String> modes = config.getSupportedFocusModes();
            if (modes != null && modes.contains(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE)) {
                config.setFocusMode(Camera.Parameters.FOCUS_MODE_CONTINUOUS_PICTURE);
            }
            camera.setParameters(config);
            List<String> flash = config.getSupportedFlashModes();
            if (flash != null && flash.contains(Camera.Parameters.FLASH_MODE_TORCH)
                    && flash.contains(Camera.Parameters.FLASH_MODE_OFF)) torch.setVisibility(View.VISIBLE);
            Matrix crop = new Matrix();
            float side = Math.min(width, height);
            boolean swap = degrees % 180 != 0;
            crop.setScale((swap ? height : width) / side, (swap ? width : height) / side, w / 2f, h / 2f);
            preview.setTransform(crop);
            camera.setPreviewTexture(surface);
            camera.startPreview();
            next();
        } catch (IOException | RuntimeException unavailable) {
            release();
            error.run();
        }
    }

    private void toggleTorch() {
        if (camera == null) return;
        try {
            Camera.Parameters config = camera.getParameters();
            boolean enable = !Camera.Parameters.FLASH_MODE_TORCH.equals(config.getFlashMode());
            config.setFlashMode(enable ? Camera.Parameters.FLASH_MODE_TORCH : Camera.Parameters.FLASH_MODE_OFF);
            camera.setParameters(config);
            torch.setText(enable ? "Tắt đèn pin" : "Bật đèn pin");
        } catch (RuntimeException unsupported) {
            torch.setVisibility(View.GONE);
        }
    }

    private void next() {
        if (camera == null) return;
        try {
            camera.setOneShotPreviewCallback((data, source) -> {
                if (source != camera || decoder.isShutdown()) return;
                int w = width, h = height;
                try {
                    decoder.execute(() -> {
                        String code = decode(data, w, h);
                        main.post(() -> {
                            if (source != camera) return;
                            if (code == null) next(); else listener.read(code);
                        });
                    });
                } catch (java.util.concurrent.RejectedExecutionException ignored) { }
            });
        } catch (RuntimeException unavailable) {
            error.run();
        }
    }

    private static String decode(byte[] data, int width, int height) {
        if (data == null || data.length < width * height) return null;
        int side = Math.min(width, height);
        PlanarYUVLuminanceSource square = new PlanarYUVLuminanceSource(data, width, height,
                (width - side) / 2, (height - side) / 2, side, side, false);
        try {
            String code = new QRCodeReader().decode(new BinaryBitmap(new HybridBinarizer(square))).getText();
            return code != null && code.startsWith("IRIQR1.") ? code : null;
        } catch (ReaderException | RuntimeException unreadable) {
            return null;
        }
    }

    void close() {
        decoder.shutdownNow();
        release();
    }

    private void release() {
        Camera old = camera;
        camera = null;
        if (old != null) {
            try { old.stopPreview(); } catch (RuntimeException ignored) { }
            old.release();
        }
    }

    @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture surface) { release(); return true; }
    @Override public void onSurfaceTextureSizeChanged(SurfaceTexture surface, int w, int h) { }
    @Override public void onSurfaceTextureUpdated(SurfaceTexture surface) { }
}
