package com.iritech.irissample.flash;

/** One unmirrored raw camera frame and the face detected on that same frame. No Android dependencies. */
public final class FlashFrame {
    public static final class Box {
        public final double x, y, width, height;

        public Box(double x, double y, double width, double height) {
            if (!finite(x) || !finite(y) || !finite(width)
                    || !finite(height) || x < 0 || y < 0 || width <= 0 || height <= 0
                    || x + width > 1.0000001 || y + height > 1.0000001) {
                throw new IllegalArgumentException("Invalid face ROI");
            }
            this.x = x; this.y = y; this.width = width; this.height = height;
        }

        public double overlap(Box other) {
            double intersection = Math.max(0, Math.min(x + width, other.x + other.width) - Math.max(x, other.x))
                    * Math.max(0, Math.min(y + height, other.y + other.height) - Math.max(y, other.y));
            return intersection / (width * height + other.width * other.height - intersection);
        }
    }

    public final int width, height, rotation;
    public final long sequence, capturedAtMs;
    public final Box face;
    public final Integer trackingId;
    public final float yaw, pitch;
    private final int[] rgb;

    public FlashFrame(int[] rgb, int width, int height, int rotation, long sequence,
                      long capturedAtMs, Box face, Integer trackingId, float yaw, float pitch) {
        if (width < 8 || height < 8 || (long) width * height > Integer.MAX_VALUE
                || rgb == null || rgb.length != width * height || face == null
                || sequence < 0 || capturedAtMs < 0 || !finite(yaw) || !finite(pitch)
                || (rotation != 0 && rotation != 90 && rotation != 180 && rotation != 270)) {
            throw new IllegalArgumentException("Invalid Flash frame");
        }
        this.rgb = rgb.clone();
        this.width = width; this.height = height; this.rotation = rotation;
        this.sequence = sequence; this.capturedAtMs = capturedAtMs; this.face = face;
        this.trackingId = trackingId; this.yaw = yaw; this.pitch = pitch;
    }

    /** Inverse of InputImage's clockwise rotation. Preview mirroring is deliberately absent. */
    public static Box rawBox(int left, int top, int right, int bottom, int width, int height, int rotation) {
        int rotatedWidth = rotation == 90 || rotation == 270 ? height : width;
        int rotatedHeight = rotation == 90 || rotation == 270 ? width : height;
        if (width <= 0 || height <= 0 || left < 0 || top < 0 || right > rotatedWidth
                || bottom > rotatedHeight || right <= left || bottom <= top) {
            throw new IllegalArgumentException("Face outside image");
        }
        switch (rotation) {
            case 0: return normalized(left, top, right, bottom, width, height);
            case 90: return normalized(top, height - right, bottom, height - left, width, height);
            case 180: return normalized(width - right, height - bottom, width - left, height - top, width, height);
            case 270: return normalized(width - bottom, left, width - top, right, width, height);
            default: throw new IllegalArgumentException("Invalid camera rotation");
        }
    }

    private static Box normalized(int left, int top, int right, int bottom, int width, int height) {
        return new Box(left / (double) width, top / (double) height,
                (right - left) / (double) width, (bottom - top) / (double) height);
    }

    /** NV21 = limited-range BT.601 Y followed by interleaved V,U; result is packed RGB, not BGR. */
    public static int[] decodeNv21(byte[] nv21, int width, int height) {
        long pixels = (long) width * height;
        if (width < 8 || height < 8 || (width & 1) != 0 || (height & 1) != 0
                || pixels > Integer.MAX_VALUE || nv21 == null || nv21.length != pixels * 3 / 2) {
            throw new IllegalArgumentException("Invalid NV21 dimensions/buffer");
        }
        int[] rgb = new int[(int) pixels];
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int uv = (int) pixels + (y >> 1) * width + (x & ~1);
                int luminance = Math.max(0, (nv21[y * width + x] & 255) - 16) * 298;
                int v = (nv21[uv] & 255) - 128, u = (nv21[uv + 1] & 255) - 128;
                int red = clamp((luminance + 409 * v + 128) >> 8);
                int green = clamp((luminance - 100 * u - 208 * v + 128) >> 8);
                int blue = clamp((luminance + 516 * u + 128) >> 8);
                rgb[y * width + x] = red << 16 | green << 8 | blue;
            }
        }
        return rgb;
    }

    private static int clamp(int value) { return Math.max(0, Math.min(255, value)); }

    // Double.isFinite/Float.isFinite require API24; this app supports API23.
    static boolean finite(double value) { return !Double.isNaN(value) && !Double.isInfinite(value); }

    /** Team 3 extract_face_core_rgb, including the valid-small-box central fallback. */
    double[] faceRgb(Box roi) {
        int left = (int) Math.max(0, (roi.x + .22 * roi.width) * width);
        int top = (int) Math.max(0, (roi.y + .22 * roi.height) * height);
        int right = (int) Math.min(width, (roi.x + .78 * roi.width) * width);
        int bottom = (int) Math.min(height, (roi.y + .78 * roi.height) * height);
        if (right - left < 8 || bottom - top < 8) {
            left = (int) (width * .35); right = (int) (width * .65);
            top = (int) (height * .35); bottom = (int) (height * .65);
        }
        return mean(left, top, right, bottom, false);
    }

    /** Team 3 extract_background_rgb; exclude padded face, fall back to the two top corners. */
    double[] backgroundRgb(Box roi) {
        int left = (int) Math.max(0, (roi.x - .12 * roi.width) * width);
        int top = (int) Math.max(0, (roi.y - .12 * roi.height) * height);
        int right = (int) Math.min(width, (roi.x + 1.12 * roi.width) * width);
        int bottom = (int) Math.min(height, (roi.y + 1.12 * roi.height) * height);
        if ((right - left) * (long) (bottom - top) < (long) width * height) {
            return mean(left, top, right, bottom, true);
        }
        int cornerWidth = Math.max(4, width / 10), cornerHeight = Math.max(4, height / 10);
        double[] a = mean(0, 0, cornerWidth, cornerHeight, false);
        double[] b = mean(width - cornerWidth, 0, width, cornerHeight, false);
        return new double[]{(a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2};
    }

    private double[] mean(int left, int top, int right, int bottom, boolean outside) {
        long[] sum = new long[3];
        int count = 0;
        int x0 = outside ? 0 : left, x1 = outside ? width : right;
        int y0 = outside ? 0 : top, y1 = outside ? height : bottom;
        for (int y = y0; y < y1; y++) for (int x = x0; x < x1; x++) {
            if (outside && x >= left && x < right && y >= top && y < bottom) continue;
            int p = rgb[y * width + x];
            sum[0] += p >> 16 & 255; sum[1] += p >> 8 & 255; sum[2] += p & 255;
            count++;
        }
        if (count == 0) throw new IllegalArgumentException("Empty Flash ROI");
        return new double[]{sum[0] / (double) count, sum[1] / (double) count, sum[2] / (double) count};
    }

    double difference(FlashFrame other) {
        if (width != other.width || height != other.height || rotation != other.rotation) {
            throw new IllegalArgumentException("Flash frame dimensions changed");
        }
        long total = 0;
        for (int i = 0; i < rgb.length; i++) for (int shift = 0; shift <= 16; shift += 8) {
            total += Math.abs((rgb[i] >> shift & 255) - (other.rgb[i] >> shift & 255));
        }
        return total / (rgb.length * 3.0);
    }
}
