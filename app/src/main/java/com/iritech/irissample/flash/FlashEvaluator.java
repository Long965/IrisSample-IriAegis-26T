package com.iritech.irissample.flash;

import java.util.List;

/** Port of Team 3 evaluate_multicolor_flash_cycle plus its shape/static-frame guards. */
public final class FlashEvaluator {
    public static final class Result {
        public final boolean passed;
        public final double shift;
        public final String reason;
        private Result(boolean passed, double shift, String reason) {
            this.passed = passed; this.shift = shift; this.reason = reason;
        }
    }

    private FlashEvaluator() { }
    static Result fail(String reason) { return new Result(false, 0, reason); }

    public static Result evaluate(List<FlashPalette.Color> colors, FlashFrame baseline, List<FlashFrame> frames) {
        try {
            colors = FlashPalette.validate(colors);
            if (baseline == null || frames == null || frames.size() != colors.size()) {
                return fail("Thiếu dữ liệu khung hình Flash");
            }
            if (!straight(baseline)) return fail("Vui lòng giữ thẳng mặt");
            double[][] face = new double[frames.size()][], background = new double[frames.size()][];
            FlashFrame previous = baseline;
            for (int i = 0; i < frames.size(); i++) {
                FlashFrame frame = frames.get(i);
                String invalid = invalidFrame(baseline, previous, frame);
                if (invalid != null) return fail(invalid);
                // The Python server snapshots ONE normalized bbox for the entire cycle.
                face[i] = frame.faceRgb(baseline.face);
                background[i] = frame.backgroundRgb(baseline.face);
                previous = frame;
            }
            return evaluateRgb(colors, baseline.faceRgb(baseline.face), baseline.backgroundRgb(baseline.face),
                    face, background);
        } catch (IllegalArgumentException e) {
            return fail("Dữ liệu Flash không hợp lệ");
        }
    }

    static boolean straight(FlashFrame frame) {
        return Math.abs(frame.yaw) <= 12 && Math.abs(frame.pitch) <= 12;
    }

    static String invalidFrame(FlashFrame base, FlashFrame previous, FlashFrame frame) {
        if (frame == null) return "Thiếu dữ liệu khung hình Flash";
        if (!straight(frame)) return "Vui lòng giữ thẳng mặt";
        if (frame.width != base.width || frame.height != base.height || frame.rotation != base.rotation) {
            return "Kích thước hoặc hướng camera đã thay đổi";
        }
        if (base.trackingId != null && !base.trackingId.equals(frame.trackingId)) {
            return "Khuôn mặt trong phiên Flash đã thay đổi";
        }
        // Capture stability requirement, additional to the unchanged optical thresholds.
        if (base.face.overlap(frame.face) < .80) return "Khuôn mặt đã di chuyển trong phiên Flash";
        if (frame.sequence <= previous.sequence || frame.capturedAtMs <= previous.capturedAtMs) {
            return "Khung hình Flash cũ hoặc sai thứ tự";
        }
        if (base.difference(frame) < .5 || previous.difference(frame) < .35) {
            return "Phát hiện khung hình Flash tĩnh hoặc lặp";
        }
        return null;
    }

    /** Pure optical calculation; package visibility permits source-parity and invalid-number tests. */
    static Result evaluateRgb(List<FlashPalette.Color> colors, double[] baseFace, double[] baseBg,
                              double[][] faces, double[][] backgrounds) {
        try { colors = FlashPalette.validate(colors); }
        catch (IllegalArgumentException e) { return fail("Dữ liệu màu không hợp lệ"); }
        if (!validRgb(baseFace) || !validRgb(baseBg) || faces == null || backgrounds == null
                || faces.length != colors.size() || backgrounds.length != colors.size()) {
            return fail("Thiếu dữ liệu phản xạ Flash");
        }
        boolean allGlare = true;
        int aligned = 0, globalSpoof = 0;
        double totalShift = 0;
        for (int i = 0; i < colors.size(); i++) {
            double[] face = faces[i], bg = backgrounds[i];
            if (!validRgb(face) || !validRgb(bg)) return fail("Dữ liệu RGB không hợp lệ");
            if (.299 * face[0] + .587 * face[1] + .114 * face[2] <= 240) allGlare = false;
            double[] direction = centeredUnitRgb(colors.get(i));
            double faceProjection = 0, bgProjection = 0;
            for (int j = 0; j < 3; j++) {
                faceProjection += (face[j] - baseFace[j]) * direction[j];
                bgProjection += (bg[j] - baseBg[j]) * direction[j];
            }
            totalShift += faceProjection;
            if (bgProjection > 3 && bgProjection > Math.max(faceProjection, 0) * 1.6) globalSpoof++;
            if (faceProjection >= .30 && faceProjection - bgProjection >= -1.5) aligned++;
        }
        if (allGlare) return fail("Phát hiện độ chói đèn nền màn hình quá cao");
        double shift = totalShift / colors.size();
        int required = Math.max(2, colors.size() - 1);
        if (globalSpoof >= required) return new Result(false, shift, "Phát hiện biến thiên phông nền bất thường");
        boolean passed = aligned >= required && shift >= .35;
        return new Result(passed, shift, passed ? "Hợp lệ" : "Phản xạ Flash không đạt");
    }

    static double[] centeredUnitRgb(FlashPalette.Color color) {
        double mean = (color.red + color.green + color.blue) / 3.0;
        double[] result = {color.red - mean, color.green - mean, color.blue - mean};
        double norm = Math.sqrt(result[0] * result[0] + result[1] * result[1] + result[2] * result[2]);
        for (int i = 0; i < 3; i++) result[i] = norm > 1e-6 ? result[i] / norm : 0;
        return result;
    }

    private static boolean validRgb(double[] rgb) {
        if (rgb == null || rgb.length != 3) return false;
        for (double channel : rgb) if (!FlashFrame.finite(channel) || channel < 0 || channel > 255) return false;
        return true;
    }
}
