package com.iritech.irissample.flash;

import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;

public class FlashFrameTest {
    @Test public void inverseRotationUsesRawImageWithoutPreviewMirror() {
        // Same raw box [16,8,48,24] in a 64x32 image, rotated in four orientations.
        int[][] rotated = {{16,8,48,24}, {8,16,24,48}, {16,8,48,24}, {8,16,24,48}};
        int[] rotations = {0,90,180,270};
        for (int i = 0; i < 4; i++) {
            int[] r = rotated[i];
            FlashFrame.Box box = FlashFrame.rawBox(r[0],r[1],r[2],r[3],64,32,rotations[i]);
            assertEquals(.25, box.x, 0); assertEquals(.25, box.y, 0);
            assertEquals(.5, box.width, 0); assertEquals(.5, box.height, 0);
        }
        FlashFrame.Box asymmetric = FlashFrame.rawBox(4, 12, 20, 28, 64, 32, 270);
        assertEquals(36.0 / 64, asymmetric.x, 0); assertEquals(4.0 / 32, asymmetric.y, 0);
        FlashFrame.Box r90 = FlashFrame.rawBox(4, 12, 20, 28, 64, 32, 90);
        assertEquals(12.0 / 64, r90.x, 0); assertEquals(12.0 / 32, r90.y, 0);
    }

    @Test public void invalidRoiAndDimensionsFailInsteadOfInventingFace() {
        assertThrows(IllegalArgumentException.class, () -> new FlashFrame.Box(Double.NaN,0,.5,.5));
        assertThrows(IllegalArgumentException.class, () -> new FlashFrame.Box(0,0,Double.POSITIVE_INFINITY,.5));
        assertThrows(IllegalArgumentException.class, () -> new FlashFrame.Box(-.1,0,.5,.5));
        assertThrows(IllegalArgumentException.class, () -> new FlashFrame.Box(.9,0,.5,.5));
        assertThrows(IllegalArgumentException.class, () -> FlashFrame.rawBox(-1,0,8,8,64,32,0));
        assertThrows(IllegalArgumentException.class, () -> FlashFrame.rawBox(0,0,8,8,64,32,45));
        assertThrows(IllegalArgumentException.class, () -> new FlashFrame(new int[3],64,64,0,1,1,FlashFixtures.BOX,1,0,0));
        assertThrows(IllegalArgumentException.class, () -> FlashFixtures.frame(1,1,null,FlashFixtures.BOX,1,64,64,0,Float.NaN));
    }

    @Test public void nv21LimitedRangeUsesVuOrderAndClipsBlackAndWhite() {
        byte[] data = new byte[8*8*3/2];
        Arrays.fill(data, (byte)128);
        Arrays.fill(data, 0, 64, (byte)16);
        assertEquals(0, FlashFrame.decodeNv21(data,8,8)[0]);
        Arrays.fill(data,0,64,(byte)235);
        assertEquals(0xffffff,FlashFrame.decodeNv21(data,8,8)[0]);
        Arrays.fill(data,0,64,(byte)81);
        for (int i=64;i<data.length;i+=2) { data[i]=(byte)240; data[i+1]=(byte)90; }
        int red = FlashFrame.decodeNv21(data,8,8)[0];
        assertEquals(255,red >> 16); assertTrue((red >> 8 & 255) <= 1); assertTrue((red & 255) <= 1);
        assertThrows(IllegalArgumentException.class, () -> FlashFrame.decodeNv21(new byte[5],8,8));
        assertThrows(IllegalArgumentException.class, () -> FlashFrame.decodeNv21(data,9,8));
    }

    @Test public void exactCoreBackgroundAndReferenceFallbackMeans() {
        FlashFrame f = FlashFixtures.frame(1,1,FlashPalette.byId("red"));
        assertArrayEquals(new double[]{130,100,100}, f.faceRgb(FlashFixtures.BOX), 0);
        assertArrayEquals(new double[]{80,80,80}, f.backgroundRgb(FlashFixtures.BOX), 0);
        assertArrayEquals(new double[]{130,100,100}, f.faceRgb(new FlashFrame.Box(.01,.01,.02,.02)), 0);
        assertArrayEquals(new double[]{80,80,80}, f.backgroundRgb(new FlashFrame.Box(0,0,1,1)), 0);
    }

    @Test public void rawPixelsAreCopiedAndWholeImageDifferenceMatchesMeanAbsoluteRgb() {
        int[] pixels = new int[64]; Arrays.fill(pixels,0x010203);
        FlashFrame a = new FlashFrame(pixels,8,8,0,1,1,FlashFixtures.BOX,null,0,0);
        Arrays.fill(pixels,0x040608);
        FlashFrame b = new FlashFrame(pixels,8,8,0,2,2,FlashFixtures.BOX,null,0,0);
        assertEquals(4,a.difference(b),0);
        assertArrayEquals(new double[]{1,2,3},a.faceRgb(FlashFixtures.BOX),0);
    }
}
