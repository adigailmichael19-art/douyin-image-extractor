package com.douyin.extractor;

import java.util.Locale;

/** Pure formatting/clamping helpers shared by the 5.1 Bilibili-style video player. */
final class PlayerTime {

    static final float[] SPEEDS = {0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f};

    private PlayerTime() {
    }

    static String format(int ms) {
        int totalSeconds = Math.max(0, ms) / 1000;
        int hours = totalSeconds / 3600;
        int minutes = (totalSeconds % 3600) / 60;
        int seconds = totalSeconds % 60;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%02d:%02d", minutes, seconds);
    }

    static String formatSpeed(float speed) {
        float clamped = clampSpeed(speed);
        String text = String.format(Locale.ROOT, "%.2f", clamped);
        if (text.endsWith("0")) {
            text = text.substring(0, text.length() - 1);
        }
        return text + "x";
    }

    static float clampSpeed(float speed) {
        if (Float.isNaN(speed) || speed < 0.25f) {
            return 0.25f;
        }
        return Math.min(3.0f, speed);
    }

    static int clampPosition(int positionMs, int durationMs) {
        if (durationMs <= 0) {
            return Math.max(0, positionMs);
        }
        return Math.max(0, Math.min(durationMs, positionMs));
    }

    static int nearestSpeedIndex(float speed) {
        int best = 2;
        float bestDelta = Float.MAX_VALUE;
        for (int i = 0; i < SPEEDS.length; i++) {
            float delta = Math.abs(SPEEDS[i] - speed);
            if (delta < bestDelta) {
                bestDelta = delta;
                best = i;
            }
        }
        return best;
    }
}
