package com.iritech.irissample.flash;

import org.junit.Test;
import java.util.*;
import static org.junit.Assert.*;

public class FlashPaletteTest {
    @Test public void exactPaletteAndAllConflictPairsMatchSource() {
        String[] ids = {"red", "orange", "yellow", "lime", "green", "teal", "cyan", "sky", "blue", "indigo", "purple", "magenta"};
        String[] hex = {"#FF0000", "#FF6A00", "#FFD500", "#66FF00", "#00E640", "#00C896", "#00E5FF", "#0088FF", "#0000FF", "#6A00FF", "#B400FF", "#FF00AA"};
        assertEquals(12, FlashPalette.colors().size());
        for (int i = 0; i < 12; i++) {
            FlashPalette.Color c = FlashPalette.colors().get(i);
            assertEquals(ids[i], c.id); assertEquals(hex[i], c.hex);
            int rgb = Integer.parseInt(hex[i].substring(1), 16);
            assertEquals(rgb >> 16, c.red); assertEquals(rgb >> 8 & 255, c.green); assertEquals(rgb & 255, c.blue);
            assertEquals(0xff000000 | rgb, c.argb());
            for (int j = 0; j < 12; j++) {
                boolean expected = i == j || j == (i + 1) % 12 || j == (i + 11) % 12;
                assertEquals(expected, FlashPalette.conflicts(c, FlashPalette.colors().get(j)));
            }
        }
    }

    @Test public void thousandsOfThreeAndFourChallengesHaveExactCountAndNoConflicts() {
        Random random = new Random(8713);
        Set<String> sequences = new HashSet<>();
        for (int run = 0; run < 10000; run++) {
            int count = 3 + run % 2;
            List<FlashPalette.Color> colors = FlashPalette.generate(count, random);
            assertEquals(count, colors.size());
            FlashPalette.validate(colors);
            StringBuilder key = new StringBuilder();
            for (FlashPalette.Color color : colors) key.append(color.id).append(',');
            sequences.add(key.toString());
        }
        assertTrue(sequences.size() > 100);
    }

    @Test public void adversarialShuffleStillReturnsFourRatherThanShortFallback() {
        Random noShuffle = new Random() { @Override public int nextInt(int bound) { return bound - 1; } };
        assertEquals(4, FlashPalette.generate(4, noShuffle).size());
        FlashPalette.validate(FlashPalette.generate(4, noShuffle));
    }

    @Test public void productionGenerationReturnsOnlyThreeOrFour() {
        for (int i = 0; i < 100; i++) FlashPalette.validate(FlashPalette.generate());
    }

    @Test public void invalidChallengeDataRejected() {
        for (int count : new int[]{-1, 0, 2, 5, 12}) {
            assertThrows(IllegalArgumentException.class, () -> FlashPalette.generate(count));
        }
        assertThrows(IllegalArgumentException.class, () -> FlashPalette.validate(null));
        assertThrows(IllegalArgumentException.class, () -> FlashPalette.byId("unknown"));
        assertThrows(IllegalArgumentException.class, () -> FlashPalette.validate(Arrays.asList(
                FlashPalette.byId("red"), FlashPalette.byId("red"), FlashPalette.byId("blue"))));
        assertThrows(IllegalArgumentException.class, () -> FlashPalette.validate(Arrays.asList(
                FlashPalette.byId("red"), FlashPalette.byId("orange"), FlashPalette.byId("blue"))));
    }

    @Test public void paletteAndGeneratedOrderAreImmutable() {
        assertThrows(UnsupportedOperationException.class, () -> FlashPalette.colors().clear());
        assertThrows(UnsupportedOperationException.class, () -> FlashPalette.generate(4).clear());
    }
}
