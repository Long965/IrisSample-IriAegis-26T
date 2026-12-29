package com.iritech.irissample.flash;

import java.util.Arrays;
import java.util.List;

final class FlashFixtures {
    static final FlashFrame.Box BOX = new FlashFrame.Box(.25, .25, .5, .5);
    static final List<FlashPalette.Color> THREE = Arrays.asList(FlashPalette.byId("red"),
            FlashPalette.byId("green"), FlashPalette.byId("blue"));
    static final List<FlashPalette.Color> FOUR = Arrays.asList(FlashPalette.byId("red"),
            FlashPalette.byId("lime"), FlashPalette.byId("cyan"), FlashPalette.byId("indigo"));

    static FlashFrame frame(long sequence, long time, FlashPalette.Color color) {
        return frame(sequence, time, color, BOX, 7, 64, 64, 0, 0);
    }

    static FlashFrame frame(long sequence, long time, FlashPalette.Color color, FlashFrame.Box box,
                            Integer tracking, int width, int height, int rotation, float yaw) {
        int[] pixels = new int[width * height];
        Arrays.fill(pixels, 0x505050);
        int r = 100 + (color == null ? 0 : color.red * 30 / 255);
        int g = 100 + (color == null ? 0 : color.green * 30 / 255);
        int b = 100 + (color == null ? 0 : color.blue * 30 / 255);
        for (int y = height / 4; y < height * 3 / 4; y++) {
            for (int x = width / 4; x < width * 3 / 4; x++) pixels[y * width + x] = r << 16 | g << 8 | b;
        }
        return new FlashFrame(pixels, width, height, rotation, sequence, time, box, tracking, yaw, 0);
    }
}
