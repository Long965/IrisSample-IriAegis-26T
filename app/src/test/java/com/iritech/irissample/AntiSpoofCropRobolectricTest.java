package com.iritech.irissample;

import static org.junit.Assert.assertEquals;

import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Rect;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.lang.reflect.Method;

/**
 * Vùng cắt cho chống giả mạo phải theo đúng cách MiniVision tiền xử lý: không cắt cụt ở mép ảnh
 * (ảnh sẽ bị bóp méo khi thu về 80x80) mà giảm tỉ lệ cho vừa khung rồi dời vùng cắt vào trong.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class AntiSpoofCropRobolectricTest {

    private static Bitmap crop(Bitmap src, Rect face) throws Exception {
        Method method = FaceCaptureActivity.class.getDeclaredMethod(
                "cropExpandedFace", Bitmap.class, Rect.class);
        method.setAccessible(true);
        return (Bitmap) method.invoke(null, src, face);
    }

    private static Bitmap frame() {
        return Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888);
    }

    @Test
    public void faceCloseToCameraLowersScaleInsteadOfDistorting() throws Exception {
        // 200px * 2.7 = 540 > 480: tỉ lệ phải giảm còn (480-1)/200.
        Bitmap out = crop(frame(), new Rect(140, 220, 340, 420));

        assertEquals(479, out.getWidth());
        assertEquals(479, out.getHeight());
    }

    @Test
    public void faceNearEdgeShiftsCropInsideFrameKeepingItsSize() throws Exception {
        Bitmap src = frame();
        src.setPixel(479, 320, Color.RED);

        Bitmap out = crop(src, new Rect(380, 270, 480, 370));

        assertEquals(270, out.getWidth());
        assertEquals(270, out.getHeight());
        // Vùng cắt chạm đúng mép phải của khung hình.
        assertEquals(Color.RED, out.getPixel(269, 135));
    }

    @Test
    public void nonSquareFaceBoxKeepsItsOwnAspectRatio() throws Exception {
        Bitmap out = crop(frame(), new Rect(190, 245, 290, 395)); // mặt 100x150

        assertEquals(270, out.getWidth());
        assertEquals(405, out.getHeight());
    }
}
