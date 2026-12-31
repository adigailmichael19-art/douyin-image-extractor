package com.douyin.extractor;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class PageRangeTest {

    @Test
    public void parsesSinglePageAndRange() {
        List<Integer> pages = PageRange.parse("1-3", 5);
        assertEquals(Arrays.asList(0, 1, 2), pages);
        assertEquals(Arrays.asList(4), PageRange.parse("5", 5));
    }

    @Test
    public void parsesMixedRangesAndKeepsOrder() {
        List<Integer> pages = PageRange.parse("3,1-2,5", 5);
        assertEquals(Arrays.asList(2, 0, 1, 4), pages);
    }

    @Test
    public void supportsChinesePunctuationAndSpaces() {
        assertEquals(Arrays.asList(0, 1, 4),
                PageRange.parse("1，2、5", 6));
        assertEquals(Arrays.asList(0, 1, 2),
                PageRange.parse(" 1 - 3 ", 5));
    }

    @Test
    public void removesDuplicatesKeepingFirstOccurrence() {
        assertEquals(Arrays.asList(0, 1), PageRange.parse("1,1-2,2", 4));
    }

    @Test
    public void rejectsInvalidExpressions() {
        assertNull(PageRange.parse("", 5));
        assertNull(PageRange.parse(null, 5));
        assertNull(PageRange.parse("0", 5));
        assertNull(PageRange.parse("6", 5));
        assertNull(PageRange.parse("4-2", 5));
        assertNull(PageRange.parse("1-6", 5));
        assertNull(PageRange.parse("a-b", 5));
        assertNull(PageRange.parse("1--3", 5));
        assertNull(PageRange.parse("2", 0));
    }

    @Test
    public void normalizesDisplayForm() {
        assertEquals("1-3,5", PageRange.normalize("1,2,3,5", 6));
        assertEquals("2", PageRange.normalize("2,2", 6));
        assertEquals("", PageRange.normalize("x", 6));
    }
}
