package com.douyin.extractor;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class StackBlurTest {

    @Test
    public void solidColorStaysIdentical() {
        int w = 16;
        int h = 12;
        int[] pixels = new int[w * h];
        Arrays.fill(pixels, 0xFF336699);
        StackBlur.blur(pixels, w, h, 3);
        for (int pixel : pixels) {
            assertEquals(0xFF336699, pixel);
        }
    }

    @Test
    public void radiusZeroLeavesPixelsUnchanged() {
        int[] pixels = checker(8, 8);
        int[] copy = pixels.clone();
        StackBlur.blur(pixels, 8, 8, 0);
        assertArrayEquals(copy, pixels);
    }

    @Test
    public void centerHighlightSpreadsToNeighbors() {
        int w = 21;
        int h = 21;
        int[] pixels = new int[w * h];
        Arrays.fill(pixels, 0xFF000000);
        pixels[10 * w + 10] = 0xFFFFFFFF;
        int[] original = pixels.clone();
        StackBlur.blur(pixels, w, h, 3);
        int center = pixels[10 * w + 10] & 0xFF;
        int neighbor = pixels[10 * w + 11] & 0xFF;
        int farCorner = pixels[0] & 0xFF;
        assertTrue("中心高光应被扩散变暗", center < (original[10 * w + 10] & 0xFF));
        assertTrue("相邻像素应变亮", neighbor > 0);
        assertEquals(0, farCorner);
        assertEquals("模糊后仍应为不透明", 0xFF, (pixels[10 * w + 11] >>> 24) & 0xFF);
    }

    @Test
    public void alphaChannelIsPreservedPerPixel() {
        int w = 7;
        int h = 5;
        int[] pixels = new int[w * h];
        for (int i = 0; i < pixels.length; i++) {
            pixels[i] = ((i * 9) << 24) | (i * 1234567 & 0xFFFFFF);
        }
        int[] alphaBefore = new int[pixels.length];
        for (int i = 0; i < pixels.length; i++) {
            alphaBefore[i] = pixels[i] >>> 24;
        }
        StackBlur.blur(pixels, w, h, 2);
        for (int i = 0; i < pixels.length; i++) {
            assertEquals("alpha 不应改变 #" + i, alphaBefore[i], pixels[i] >>> 24);
        }
    }

    @Test
    public void tinyImagesAreSafe() {
        int[] one = {0xFF112233};
        StackBlur.blur(one, 1, 1, 5);
        assertEquals(0xFF112233, one[0]);
        int[] row = {0xFF000000, 0xFFFFFFFF, 0xFF000000};
        StackBlur.blur(row, 3, 1, 2);
        assertEquals(0xFF000000, row[0] >>> 24 << 24);
        StackBlur.blur(null, 4, 4, 2);
        StackBlur.blur(new int[0], 0, 0, 2);
    }

    private static int[] checker(int w, int h) {
        int[] pixels = new int[w * h];
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                pixels[y * w + x] = ((x + y) % 2 == 0) ? 0xFF112233 : 0xFFEEDDCC;
            }
        }
        return pixels;
    }
}
