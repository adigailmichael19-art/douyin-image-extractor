package com.douyin.extractor;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** JVM tests for the 5.1 player time / gesture / speed helpers. */
public class PlayerControlsTest {

    @Test
    public void formatsTimeWithAndWithoutHours() {
        assertEquals("00:00", PlayerTime.format(0));
        assertEquals("00:00", PlayerTime.format(-500));
        assertEquals("00:59", PlayerTime.format(59_900));
        assertEquals("01:05", PlayerTime.format(65_000));
        assertEquals("59:59", PlayerTime.format(3_599_000));
        assertEquals("1:00:01", PlayerTime.format(3_601_000));
    }

    @Test
    public void formatsAndClampsPlaybackSpeed() {
        assertEquals("0.5x", PlayerTime.formatSpeed(0.5f));
        assertEquals("0.75x", PlayerTime.formatSpeed(0.75f));
        assertEquals("1.0x", PlayerTime.formatSpeed(1.0f));
        assertEquals("1.25x", PlayerTime.formatSpeed(1.25f));
        assertEquals("1.5x", PlayerTime.formatSpeed(1.5f));
        assertEquals("2.0x", PlayerTime.formatSpeed(2.0f));
        assertEquals(0.25f, PlayerTime.clampSpeed(0.1f), 0.0001f);
        assertEquals(3.0f, PlayerTime.clampSpeed(9f), 0.0001f);
        assertEquals(0.25f, PlayerTime.clampSpeed(Float.NaN), 0.0001f);
        assertEquals(2, PlayerTime.nearestSpeedIndex(1.0f));
        assertEquals(5, PlayerTime.nearestSpeedIndex(2.4f));
    }

    @Test
    public void doubleTapZonesFollowLeftMiddleRightThirds() {
        assertEquals(PlayerGestureMath.DoubleTapZone.LEFT,
                PlayerGestureMath.doubleTapZone(10f, 300f));
        assertEquals(PlayerGestureMath.DoubleTapZone.LEFT,
                PlayerGestureMath.doubleTapZone(104f, 300f));
        assertEquals(PlayerGestureMath.DoubleTapZone.CENTER,
                PlayerGestureMath.doubleTapZone(150f, 300f));
        assertEquals(PlayerGestureMath.DoubleTapZone.RIGHT,
                PlayerGestureMath.doubleTapZone(200f, 300f));
        assertEquals(PlayerGestureMath.DoubleTapZone.CENTER,
                PlayerGestureMath.doubleTapZone(10f, 0f));
        assertEquals(-5000, PlayerGestureMath.doubleTapDelta(PlayerGestureMath.DoubleTapZone.LEFT));
        assertEquals(5000, PlayerGestureMath.doubleTapDelta(PlayerGestureMath.DoubleTapZone.RIGHT));
        assertEquals(0, PlayerGestureMath.doubleTapDelta(PlayerGestureMath.DoubleTapZone.CENTER));
    }

    @Test
    public void horizontalSwipeMapsFullWidthToNinetySecondsAndClamps() {
        assertEquals(55_000, PlayerGestureMath.seekTarget(10_000, 120_000, 150f, 300f));
        assertEquals(30_000, PlayerGestureMath.seekTarget(60_000, 120_000, -100f, 300f));
        assertEquals(0, PlayerGestureMath.seekTarget(1_000, 120_000, -300f, 300f));
        assertEquals(120_000, PlayerGestureMath.seekTarget(119_000, 120_000, 300f, 300f));
        assertEquals(10_000, PlayerGestureMath.seekTarget(10_000, 120_000, 0f, 300f));
        assertEquals(10_000, PlayerGestureMath.seekTarget(10_000, 120_000, 60f, 0f));
        assertEquals(0, PlayerGestureMath.seekTarget(10_000, 0, 60f, 300f));
    }

    @Test
    public void brightnessDragUpIncreasesAndDownDecreasesWithinBounds() {
        assertEquals(0.75f, PlayerGestureMath.brightnessForDrag(0.5f, -250f, 1000f), 0.0001f);
        assertEquals(0.25f, PlayerGestureMath.brightnessForDrag(0.5f, 250f, 1000f), 0.0001f);
        assertEquals(1.0f, PlayerGestureMath.brightnessForDrag(0.9f, -900f, 1000f), 0.0001f);
        assertEquals(0.0f, PlayerGestureMath.brightnessForDrag(0.1f, 900f, 1000f), 0.0001f);
        assertEquals(0.4f, PlayerGestureMath.brightnessForDrag(0.4f, -200f, 0f), 0.0001f);
        assertEquals(1.0f, PlayerGestureMath.brightnessForDrag(1.5f, 0f, 1000f), 0.0001f);
    }

    @Test
    public void volumeDragFollowsStreamStepsAndClamps() {
        assertEquals(11, PlayerGestureMath.volumeForDrag(5, 15, -400f, 1000f));
        assertEquals(0, PlayerGestureMath.volumeForDrag(5, 15, 1000f, 1000f));
        assertEquals(15, PlayerGestureMath.volumeForDrag(5, 15, -2000f, 1000f));
        assertEquals(5, PlayerGestureMath.volumeForDrag(5, 15, -100f, 0f));
        assertEquals(0, PlayerGestureMath.volumeForDrag(5, 0, -100f, 1000f));
    }

    @Test
    public void progressPermilleAndPositionRoundTrip() {
        assertEquals(500, PlayerGestureMath.progressPermille(60_000, 120_000));
        assertEquals(1000, PlayerGestureMath.progressPermille(999_000, 120_000));
        assertEquals(0, PlayerGestureMath.progressPermille(1_000, 0));
        assertEquals(60_000, PlayerGestureMath.positionFromPermille(500, 120_000));
        assertEquals(120_000, PlayerGestureMath.positionFromPermille(5000, 120_000));
        assertEquals(0, PlayerGestureMath.positionFromPermille(-10, 120_000));
        assertEquals(0, PlayerGestureMath.positionFromPermille(500, 0));
        assertTrue(PlayerGestureMath.percent(3, 10) == 30);
        assertEquals(100, PlayerGestureMath.percent(12, 10));
        assertEquals(0, PlayerGestureMath.percent(3, 0));
    }
}
