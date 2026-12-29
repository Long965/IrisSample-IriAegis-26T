package com.iritech.irissample.flash;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Team 3 main.py FLASH_COLORS_12 and FLASH_COLOR_CONFLICTS, in source order. */
public final class FlashPalette {
    public static final class Color {
        public final String id, name, hex;
        public final int red, green, blue;
        private final int index;

        private Color(int index, String id, String name, String hex) {
            this.index = index;
            this.id = id;
            this.name = name;
            this.hex = hex;
            int value = Integer.parseInt(hex.substring(1), 16);
            red = value >> 16 & 255;
            green = value >> 8 & 255;
            blue = value & 255;
        }

        public int argb() { return 0xff000000 | red << 16 | green << 8 | blue; }
    }

    private static final List<Color> COLORS = Collections.unmodifiableList(Arrays.asList(
            new Color(0, "red", "Đỏ", "#FF0000"),
            new Color(1, "orange", "Cam", "#FF6A00"),
            new Color(2, "yellow", "Vàng", "#FFD500"),
            new Color(3, "lime", "Xanh chanh", "#66FF00"),
            new Color(4, "green", "Xanh lá", "#00E640"),
            new Color(5, "teal", "Xanh ngọc", "#00C896"),
            new Color(6, "cyan", "Lục lam", "#00E5FF"),
            new Color(7, "sky", "Xanh da trời", "#0088FF"),
            new Color(8, "blue", "Xanh dương", "#0000FF"),
            new Color(9, "indigo", "Chàm", "#6A00FF"),
            new Color(10, "purple", "Tím", "#B400FF"),
            new Color(11, "magenta", "Hồng cánh sen", "#FF00AA")));
    private static final SecureRandom RANDOM = new SecureRandom();

    private FlashPalette() { }
    public static List<Color> colors() { return COLORS; }

    public static Color byId(String id) {
        for (Color c : COLORS) if (c.id.equals(id)) return c;
        throw new IllegalArgumentException("Unknown Flash color");
    }

    public static boolean conflicts(Color a, Color b) {
        if (a == null || b == null) throw new IllegalArgumentException("Missing color");
        int distance = Math.abs(a.index - b.index);
        return distance == 0 || distance == 1 || distance == 11;
    }

    public static List<Color> generate() { return generate(3 + RANDOM.nextInt(2)); }
    public static List<Color> generate(int count) {
        return generate(count, RANDOM);
    }

    // Injectable only inside this package for deterministic tests; production uses SecureRandom.
    static List<Color> generate(int count, java.util.Random random) {
        if ((count != 3 && count != 4) || random == null) {
            throw new IllegalArgumentException("Flash requires 3 or 4 colors");
        }
        List<Color> pool = new ArrayList<>(COLORS);
        Collections.shuffle(pool, random);
        List<Color> chosen = new ArrayList<>();
        // Exhaust the randomized search if a greedy path fails; never return a short/fixed fallback.
        if (!choose(pool, 0, count, chosen)) throw new IllegalStateException("No valid challenge");
        Collections.shuffle(chosen, random);
        return Collections.unmodifiableList(chosen);
    }

    private static boolean choose(List<Color> pool, int start, int count, List<Color> chosen) {
        if (chosen.size() == count) return true;
        for (int i = start; i < pool.size(); i++) {
            Color c = pool.get(i);
            boolean allowed = true;
            for (Color previous : chosen) if (conflicts(previous, c)) { allowed = false; break; }
            if (!allowed) continue;
            chosen.add(c);
            if (choose(pool, i + 1, count, chosen)) return true;
            chosen.remove(chosen.size() - 1);
        }
        return false;
    }

    public static List<Color> validate(List<Color> colors) {
        if (colors == null || (colors.size() != 3 && colors.size() != 4)) {
            throw new IllegalArgumentException("Flash requires 3 or 4 colors");
        }
        List<Color> copy = new ArrayList<>(colors);
        for (int i = 0; i < copy.size(); i++) {
            Color c = copy.get(i);
            if (c == null || byId(c.id) != c) throw new IllegalArgumentException("Noncanonical color");
            for (int j = 0; j < i; j++) {
                if (conflicts(c, copy.get(j))) throw new IllegalArgumentException("Conflicting colors");
            }
        }
        return Collections.unmodifiableList(copy);
    }
}
