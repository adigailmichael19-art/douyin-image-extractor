package com.douyin.extractor;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class ImageSelectionTest {

    @Test
    public void defaultsToAllImagesSelected() {
        ImageSelection selection = new ImageSelection(4);
        assertEquals(4, selection.total());
        assertEquals(4, selection.selectedCount());
        assertTrue(selection.allSelected());
        assertFalse(selection.noneSelected());
        assertArrayEquals(new int[]{0, 1, 2, 3}, selection.selectedIndices());
    }

    @Test
    public void toggleAndSetUpdateCountsAndKeepSourceOrder() {
        ImageSelection selection = new ImageSelection(4);
        assertFalse(selection.toggle(1));
        assertFalse(selection.toggle(3));
        assertEquals(2, selection.selectedCount());
        assertArrayEquals(new int[]{0, 2}, selection.selectedIndices());
        assertTrue(selection.toggle(3));
        assertArrayEquals(new int[]{0, 2, 3}, selection.selectedIndices());
        selection.setSelected(0, false);
        assertArrayEquals(new int[]{2, 3}, selection.selectedIndices());
        assertFalse(selection.allSelected());
    }

    @Test
    public void clearInvertAndSelectAll() {
        ImageSelection selection = new ImageSelection(3);
        selection.clear();
        assertEquals(0, selection.selectedCount());
        assertTrue(selection.noneSelected());
        assertFalse(selection.allSelected());

        selection.setSelected(2, true);
        selection.invert();
        assertArrayEquals(new int[]{0, 1}, selection.selectedIndices());

        selection.invert();
        assertArrayEquals(new int[]{2}, selection.selectedIndices());

        selection.selectAll();
        assertTrue(selection.allSelected());
        assertEquals(3, selection.selectedCount());
    }

    @Test
    public void invalidIndexesAreIgnored() {
        ImageSelection selection = new ImageSelection(2);
        assertFalse(selection.isSelected(-1));
        assertFalse(selection.isSelected(2));
        assertFalse(selection.toggle(5));
        selection.setSelected(-3, false);
        selection.setSelected(9, false);
        assertTrue(selection.allSelected());
        assertEquals(2, selection.selectedCount());

        ImageSelection empty = new ImageSelection(0);
        assertEquals(0, empty.total());
        assertTrue(empty.noneSelected());
        assertTrue(empty.allSelected());
        assertArrayEquals(new int[0], empty.selectedIndices());

        try {
            new ImageSelection(-1);
            fail("负数数量应抛异常");
        } catch (IllegalArgumentException expected) {
            assertEquals("total must be >= 0", expected.getMessage());
        }
    }
}
