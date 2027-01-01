package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** 轮盘控件几何回归：选中、拖拽吸附与触摸扇区必须落到同一个索引。 */
public class WheelMathTest {

    @Test
    public void selectedIndexAlwaysMatchesPointerAndTouchCenter() {
        for (int count = 1; count <= 24; count++) {
            float sector = 360f / count;
            for (int index = 0; index < count; index++) {
                float rotation = WheelMath.rotationForIndex(index, count);
                assertEquals("pointer mapping count=" + count + " index=" + index,
                        index, WheelMath.indexAt(rotation, count));
                assertEquals("nearest mapping count=" + count + " index=" + index,
                        index, WheelMath.nearestIndex(rotation, count));
                // 屏幕角度：扇区中心位于顶部指针方向（rotation + (index + 0.5) * sector）。
                float touchCenter = WheelMath.normalize(rotation + (index + 0.5f) * sector);
                assertEquals("touch mapping count=" + count + " index=" + index,
                        index, WheelMath.indexForTouch(touchCenter, rotation, count));
                // 扇区两端内缩 1°，应仍命中同一扇区而非相邻扇区。
                float nearStart = WheelMath.normalize(rotation + index * sector + sector * 0.05f);
                float nearEnd = WheelMath.normalize(rotation + (index + 1) * sector - sector * 0.05f);
                assertEquals(index, WheelMath.indexForTouch(nearStart, rotation, count));
                assertEquals(index, WheelMath.indexForTouch(nearEnd, rotation, count));
            }
        }
    }

    @Test
    public void dragByOneSectorSnapsToNextPlatform() {
        int count = 14;
        float sector = 360f / count;
        float rotation = WheelMath.rotationForIndex(3, count);
        // rotation 减少一个扇区，下一个扇区转到顶部指针，吸附应选中 index + 1。
        float dragged = WheelMath.normalize(rotation - sector);
        assertEquals(4, WheelMath.nearestIndex(dragged, count));
        float small = WheelMath.normalize(rotation - sector * 0.35f);
        assertEquals(3, WheelMath.nearestIndex(small, count));
        float almostNext = WheelMath.normalize(rotation - sector * 0.65f);
        assertEquals(4, WheelMath.nearestIndex(almostNext, count));
    }

    @Test
    public void shortestDeltaHandlesWrapAround() {
        assertEquals(10f, WheelMath.shortestDelta(350f, 0f), 0.001f);
        assertEquals(-10f, WheelMath.shortestDelta(0f, 350f), 0.001f);
        assertEquals(180f, WheelMath.shortestDelta(0f, 180f), 0.001f);
        assertEquals(0f, WheelMath.shortestDelta(45f, 45f), 0.001f);
        for (float from = 0f; from < 360f; from += 17f) {
            for (float to = 0f; to < 360f; to += 23f) {
                float delta = WheelMath.shortestDelta(from, to);
                assertTrue(delta > -180f && delta <= 180f);
                assertEquals(WheelMath.normalize(to),
                        WheelMath.normalize(from + delta), 0.01f);
            }
        }
    }

    @Test
    public void edgeCasesAreStable() {
        assertEquals(0f, WheelMath.rotationForIndex(0, 0), 0.001f);
        assertEquals(0, WheelMath.indexAt(123f, 0));
        assertEquals(0, WheelMath.indexForTouch(77f, 33f, 0));
        assertEquals(270f, WheelMath.normalize(-90f), 0.001f);
        assertEquals(0f, WheelMath.normalize(360f), 0.001f);
        assertEquals(45f, WheelMath.normalize(765f), 0.001f);
        // 任意归一化旋转角度都应映射到合法索引。
        for (float rotation = -720f; rotation <= 720f; rotation += 13.7f) {
            int index = WheelMath.indexAt(rotation, 14);
            assertTrue(index >= 0 && index < 14);
        }
    }
}
