package com.douyin.extractor;

/**
 * Pure gesture / progress math for the 5.1 player. Kept free of Android
 * classes so the rules can be unit-tested on the JVM:
 *
 * <ul>
 *   <li>double tap: left/right thirds seek ±5s, middle toggles play/pause;</li>
 *   <li>horizontal drag: a full screen width maps to 90 seconds;</li>
 *   <li>vertical drag: full height changes brightness or volume by 100%.</li>
 * </ul>
 */
final class PlayerGestureMath {

    enum DoubleTapZone { LEFT, CENTER, RIGHT }

    static final int DOUBLE_TAP_SEEK_MS = 5000;
    static final int SWIPE_FULL_WIDTH_SEEK_MS = 90000;
    static final int PROGRESS_MAX = 1000;

    private PlayerGestureMath() {
    }

    static DoubleTapZone doubleTapZone(float x, float width) {
        if (width <= 0f) {
            return DoubleTapZone.CENTER;
        }
        float ratio = x / width;
        if (ratio < 0.35f) {
            return DoubleTapZone.LEFT;
        }
        if (ratio > 0.65f) {
            return DoubleTapZone.RIGHT;
        }
        return DoubleTapZone.CENTER;
    }

    static int doubleTapDelta(DoubleTapZone zone) {
        if (zone == DoubleTapZone.LEFT) {
            return -DOUBLE_TAP_SEEK_MS;
        }
        if (zone == DoubleTapZone.RIGHT) {
            return DOUBLE_TAP_SEEK_MS;
        }
        return 0;
    }

    static int seekTarget(int startMs, int durationMs, float dxPixels, float widthPixels) {
        if (durationMs <= 0) {
            return 0;
        }
        int start = PlayerTime.clampPosition(startMs, durationMs);
        if (widthPixels <= 0f || Float.isNaN(dxPixels)) {
            return start;
        }
        long delta = Math.round(dxPixels / widthPixels * (float) SWIPE_FULL_WIDTH_SEEK_MS);
        long target = start + delta;
        if (target < 0) {
            return 0;
        }
        if (target > durationMs) {
            return durationMs;
        }
        return (int) target;
    }

    static float brightnessForDrag(float startBrightness, float dy, float viewHeight) {
        float start = clamp(startBrightness, 0f, 1f);
        if (viewHeight <= 0f || Float.isNaN(dy)) {
            return start;
        }
        return clamp(start - dy / viewHeight, 0f, 1f);
    }

    static int volumeForDrag(int startVolume, int maxVolume, float dy, float viewHeight) {
        if (maxVolume <= 0) {
            return 0;
        }
        int start = clamp(startVolume, 0, maxVolume);
        if (viewHeight <= 0f || Float.isNaN(dy)) {
            return start;
        }
        double delta = -(dy / (double) viewHeight) * maxVolume;
        long target = Math.round(start + delta);
        if (target < 0) {
            return 0;
        }
        if (target > maxVolume) {
            return maxVolume;
        }
        return (int) target;
    }

    static int progressPermille(int positionMs, int durationMs) {
        if (durationMs <= 0) {
            return 0;
        }
        int clamped = PlayerTime.clampPosition(positionMs, durationMs);
        return clamp(Math.round(clamped * (float) PROGRESS_MAX / durationMs), 0, PROGRESS_MAX);
    }

    static int positionFromPermille(int permille, int durationMs) {
        if (durationMs <= 0) {
            return 0;
        }
        int clamped = clamp(permille, 0, PROGRESS_MAX);
        return Math.round(clamped * (float) durationMs / PROGRESS_MAX);
    }

    static int percent(int value, int max) {
        if (max <= 0) {
            return 0;
        }
        return clamp(Math.round(value * 100f / max), 0, 100);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }
}
