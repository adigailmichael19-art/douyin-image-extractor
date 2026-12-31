package com.douyin.extractor;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 3.0 搜索与排序规则（图库 / 视频库 / 文件页共用）。 */
public class ListQueryTest {

    private static final class Item {
        final String name;
        final long time;
        final long size;

        Item(String name, long time, long size) {
            this.name = name;
            this.time = time;
            this.size = size;
        }
    }

    private static List<Item> sample() {
        return new ArrayList<>(Arrays.asList(
                new Item("海边日落", 1000L, 300L),
                new Item("城市夜景", 3000L, 100L),
                new Item("海边日落", 2000L, 500L),
                new Item("Alpha", 2000L, 500L)));
    }

    @Test
    public void normalizesCaseAndWhitespace() {
        assertEquals("", ListQuery.normalize(null));
        assertEquals("", ListQuery.normalize("   "));
        assertEquals("hello world", ListQuery.normalize("  Hello   WORLD  "));
        assertTrue(ListQuery.isBlank(null));
        assertTrue(ListQuery.isBlank(" \t "));
        assertFalse(ListQuery.isBlank("a"));
    }

    @Test
    public void matchesEveryKeywordAcrossFieldsCaseInsensitively() {
        assertTrue(ListQuery.matches("", "anything"));
        assertTrue(ListQuery.matches("  ", "anything"));
        assertTrue(ListQuery.matches("海边", "海边日落", "小海"));
        assertTrue(ListQuery.matches("海边 小海", "海边日落", "小海"));
        assertTrue(ListQuery.matches("HELLO world", "Hello", "World"));
        assertFalse(ListQuery.matches("海边 夜景", "海边日落", "小海"));
        assertFalse(ListQuery.matches("missing", "海边日落", null));
        assertTrue(ListQuery.matches("a", null, "A"));
    }

    @Test
    public void filterKeepsOrderAndBlankQueryCopiesTheList() {
        List<Item> source = sample();
        List<Item> all = ListQuery.filter(source, "  ", item -> nameOrTime(item));
        assertEquals(4, all.size());
        all.clear();
        assertEquals("不应改动源列表", 4, source.size());

        List<Item> sea = ListQuery.filter(source, "海边", item -> item.name);
        assertEquals(2, sea.size());
        assertEquals(1000L, sea.get(0).time);
        assertEquals(2000L, sea.get(1).time);

        assertTrue(ListQuery.filter(source, "不存在", item -> item.name).isEmpty());
        assertTrue(ListQuery.<Item>filter(null, "x", item -> item.name).isEmpty());
    }

    private static String nameOrTime(Item item) {
        return item.name + " " + item.time;
    }

    @Test
    public void sortModesCycleAndCarryChineseLabels() {
        assertEquals(ListQuery.SortMode.DEFAULT, ListQuery.SortMode.fromName(null));
        assertEquals(ListQuery.SortMode.DEFAULT, ListQuery.SortMode.fromName("nope"));
        assertEquals(ListQuery.SortMode.SIZE, ListQuery.SortMode.fromName("SIZE"));
        assertEquals("默认", ListQuery.SortMode.DEFAULT.label());
        assertEquals(ListQuery.SortMode.RECENT, ListQuery.SortMode.DEFAULT.next());
        assertEquals(ListQuery.SortMode.NAME, ListQuery.SortMode.RECENT.next());
        assertEquals(ListQuery.SortMode.SIZE, ListQuery.SortMode.NAME.next());
        assertEquals(ListQuery.SortMode.DEFAULT, ListQuery.SortMode.SIZE.next());
    }

    @Test
    public void defaultModeKeepsOriginalOrder() {
        List<Item> items = sample();
        ListQuery.sort(items, ListQuery.SortMode.DEFAULT, item -> item.name,
                item -> item.time, item -> item.size);
        assertEquals(1000L, items.get(0).time);
        assertEquals(3000L, items.get(1).time);
        assertEquals(2000L, items.get(2).time);
        assertEquals("Alpha", items.get(3).name);
    }

    @Test
    public void recentSortPutsNewestFirstAndBreaksTiesByName() {
        List<Item> items = sample();
        ListQuery.sort(items, ListQuery.SortMode.RECENT, item -> item.name,
                item -> item.time, item -> item.size);
        assertEquals(3000L, items.get(0).time);
        // 2000L tie: "Alpha" before "海边日落"
        assertEquals("Alpha", items.get(1).name);
        assertEquals("海边日落", items.get(2).name);
        assertEquals(1000L, items.get(3).time);
    }

    @Test
    public void nameSortIsCaseInsensitiveAndTieBreaksByNewest() {
        List<Item> items = sample();
        ListQuery.sort(items, ListQuery.SortMode.NAME, item -> item.name,
                item -> item.time, item -> item.size);
        assertEquals("Alpha", items.get(0).name);
        assertEquals("城市夜景", items.get(1).name);
        // identical names: newer one first
        assertEquals("海边日落", items.get(2).name);
        assertEquals(2000L, items.get(2).time);
        assertEquals("海边日落", items.get(3).name);
        assertEquals(1000L, items.get(3).time);
    }

    @Test
    public void sizeSortPutsLargestFirstAndBreaksTiesByName() {
        List<Item> items = sample();
        ListQuery.sort(items, ListQuery.SortMode.SIZE, item -> item.name,
                item -> item.time, item -> item.size);
        assertEquals(500L, items.get(0).size);
        assertEquals("Alpha", items.get(0).name);
        assertEquals(500L, items.get(1).size);
        assertEquals(300L, items.get(2).size);
        assertEquals(100L, items.get(3).size);
    }

    @Test
    public void compareNamesIsCaseInsensitiveAndDeterministic() {
        assertEquals(0, ListQuery.compareNames(null, ""));
        assertTrue(ListQuery.compareNames("alpha", "Beta") < 0);
        assertTrue(ListQuery.compareNames("ALPHA", "alpha") < 0);
        assertTrue(ListQuery.compareNames("alpha", "ALPHA") > 0);
    }
}
