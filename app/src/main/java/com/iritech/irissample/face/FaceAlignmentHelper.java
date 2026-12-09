
package com.iritech.irissample.face;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PointF;

import com.google.mlkit.vision.face.Face;
import com.google.mlkit.vision.face.FaceLandmark;

import java.util.Arrays;
import java.util.List;

/**
 * Align khuôn mặt theo ArcFace 5-landmark template.
 *
 * Input:
 * - Bitmap ảnh gốc.
 * - 5 landmarks theo thứ tự:
 *   left eye, right eye, nose, left mouth, right mouth.
 *
 * Output:
 * - Bitmap RGB-compatible 112x112.
 */
public final class FaceAlignmentHelper {

    private static final int IMAGE_SIZE = 112;

    private static final float[][] TEMPLATE = {
            {38.2946f, 51.6963f},
            {73.5318f, 51.5014f},
            {56.0252f, 71.7366f},
            {41.5493f, 92.3655f},
            {70.7299f, 92.2041f}
    };

    private FaceAlignmentHelper() {
    }

    /**
     * Lay 5 landmark (mat trai, mat phai, mui, mieng trai, mieng phai) tu ML Kit.
     * Detector phai bat LANDMARK_MODE_ALL. Tra null neu thieu diem.
     */
    public static List<PointF> extractLandmarks(Face face) {
        if (face == null) return null;
        FaceLandmark[] lm = {
                face.getLandmark(FaceLandmark.LEFT_EYE),
                face.getLandmark(FaceLandmark.RIGHT_EYE),
                face.getLandmark(FaceLandmark.NOSE_BASE),
                face.getLandmark(FaceLandmark.MOUTH_LEFT),
                face.getLandmark(FaceLandmark.MOUTH_RIGHT)
        };
        PointF[] p = new PointF[5];
        for (int i = 0; i < 5; i++) {
            if (lm[i] == null || lm[i].getPosition() == null) return null;
            p[i] = new PointF(lm[i].getPosition().x, lm[i].getPosition().y);
        }
        return Arrays.asList(p);
    }

    public static Bitmap align(
            Bitmap source,
            List<PointF> landmarks
    ) {
        if (source == null) {
            throw new IllegalArgumentException("Source bitmap is null");
        }

        if (landmarks == null || landmarks.size() != 5) {
            throw new IllegalArgumentException(
                    "Exactly 5 landmarks are required"
            );
        }

        for (PointF point : landmarks) {
            if (point == null
                    || !Float.isFinite(point.x)
                    || !Float.isFinite(point.y)) {
                throw new IllegalArgumentException(
                        "Invalid landmark coordinate"
                );
            }
        }

        landmarks = orderLeftToRight(landmarks);

        float[] transform = calculateTransform(landmarks);

        Matrix matrix = new Matrix();
        matrix.setValues(transform);

        Bitmap output = Bitmap.createBitmap(
                IMAGE_SIZE,
                IMAGE_SIZE,
                Bitmap.Config.ARGB_8888
        );

        Canvas canvas = new Canvas(output);

        Paint paint = new Paint(
                Paint.ANTI_ALIAS_FLAG
                        | Paint.FILTER_BITMAP_FLAG
                        | Paint.DITHER_FLAG
        );

        canvas.drawBitmap(source, matrix, paint);

        return output;
    }

    /**
     * Template ArcFace giả định mắt/miệng "trái" nằm bên TRÁI ảnh (x nhỏ hơn).
     * ML Kit gọi LEFT_EYE theo góc nhìn của chủ thể nên có thể bị ngược;
     * nếu thứ tự bị đảo thì ảnh căn chỉnh lệch ~20px và vector bị sai.
     * Hàm này đổi chỗ mắt và hai khoé miệng khi cần, không thay đổi dữ liệu gốc.
     */
    private static List<PointF> orderLeftToRight(List<PointF> in) {
        List<PointF> out = new java.util.ArrayList<>(in);
        if (out.get(0).x > out.get(1).x) {
            java.util.Collections.swap(out, 0, 1);
        }
        if (out.get(3).x > out.get(4).x) {
            java.util.Collections.swap(out, 3, 4);
        }
        return out;
    }

    /**
     * Tính similarity transform từ 5 điểm nguồn
     * sang 5 điểm ArcFace template.
     *
     * x' = a*x - b*y + tx
     * y' = b*x + a*y + ty
     */
    private static float[] calculateTransform(
            List<PointF> landmarks
    ) {
        double sourceMeanX = 0;
        double sourceMeanY = 0;
        double targetMeanX = 0;
        double targetMeanY = 0;

        for (int i = 0; i < 5; i++) {
            PointF source = landmarks.get(i);

            sourceMeanX += source.x;
            sourceMeanY += source.y;

            targetMeanX += TEMPLATE[i][0];
            targetMeanY += TEMPLATE[i][1];
        }

        sourceMeanX /= 5.0;
        sourceMeanY /= 5.0;
        targetMeanX /= 5.0;
        targetMeanY /= 5.0;

        double numeratorA = 0;
        double numeratorB = 0;
        double denominator = 0;

        for (int i = 0; i < 5; i++) {
            PointF source = landmarks.get(i);

            double sx = source.x - sourceMeanX;
            double sy = source.y - sourceMeanY;

            double tx = TEMPLATE[i][0] - targetMeanX;
            double ty = TEMPLATE[i][1] - targetMeanY;

            numeratorA += sx * tx + sy * ty;
            numeratorB += sx * ty - sy * tx;

            denominator += sx * sx + sy * sy;
        }

        if (denominator < 1e-8) {
            throw new IllegalArgumentException(
                    "Landmarks are degenerate"
            );
        }

        double a = numeratorA / denominator;
        double b = numeratorB / denominator;

        double scaleSquared = a * a + b * b;

        if (!Double.isFinite(scaleSquared)
                || scaleSquared < 1e-12) {
            throw new IllegalArgumentException(
                    "Cannot calculate face alignment"
            );
        }

        double tx = targetMeanX
                - a * sourceMeanX
                + b * sourceMeanY;

        double ty = targetMeanY
                - b * sourceMeanX
                - a * sourceMeanY;

        return new float[]{
                (float) a,
                (float) -b,
                (float) tx,

                (float) b,
                (float) a,
                (float) ty,

                0f,
                0f,
                1f
        };
    }
}
