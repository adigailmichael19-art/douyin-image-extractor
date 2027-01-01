package com.douyin.extractor;

/** 轮盘几何与吸附计算，纯 Java 便于 JVM 单测。 */
final class WheelMath {
    private WheelMath() {
    }

    /** 角度归一化到 [0, 360)。 */
    static float normalize(float degrees) {
        float value = degrees % 360f;
        return value < 0 ? value + 360f : value;
    }

    /** 让第 index 个扇区对准顶部指针（-90°）所需的轮盘旋转角度。 */
    static float rotationForIndex(int index, int count) {
        if (count <= 0) return 0f;
        float sector = 360f / count;
        return normalize(-90f - (index + 0.5f) * sector);
    }

    /** 当前旋转下顶部指针对应的扇区。 */
    static int indexAt(float rotationDeg, int count) {
        if (count <= 0) return 0;
        float sector = 360f / count;
        float pointer = normalize(-90f - rotationDeg);
        int index = (int) Math.floor((pointer + sector / 2f) / sector);
        return ((index % count) + count) % count;
    }

    /** 距离当前旋转最近的扇区索引（吸附用）。 */
    static int nearestIndex(float rotationDeg, int count) {
        return indexAt(rotationDeg, count);
    }

    /** 从 from 到 to 的最短角度差，范围 (-180, 180]。 */
    static float shortestDelta(float from, float to) {
        float delta = normalize(to - from);
        if (delta > 180f) delta -= 360f;
        return delta;
    }

    /** 手指在某扇区内按下时的索引；angleDeg 为屏幕坐标系（右 0°，下 90°），rotation 为轮盘旋转。 */
    static int indexForTouch(float touchAngleDeg, float rotationDeg, int count) {
        if (count <= 0) return 0;
        float sector = 360f / count;
        float local = normalize(touchAngleDeg - rotationDeg);
        int index = (int) Math.floor((local + sector / 2f) / sector);
        return ((index % count) + count) % count;
    }

}
