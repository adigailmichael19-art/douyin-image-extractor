package com.douyin.extractor;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/** 3.0 提取历史：去重置顶、上限、持久化往返与相对时间。 */
public class ExtractHistoryTest {

    private static ExtractHistory.Record record(String link, String id, String title, long time, boolean ok) {
        return new ExtractHistory.Record(link, id, title, "作者", time, ok, ok ? "" : "boom");
    }

    @Test
    public void addPutsNewestFirstAndDedupesByWorkId() {
        ExtractHistory history = new ExtractHistory();
        history.add(record("https://a", "1001", "第一条", 100L, true));
        history.add(record("https://b", "1002", "第二条", 200L, true));
        history.add(record("https://a-again", "1001", "第一条-新", 300L, false));

        List<ExtractHistory.Record> list = history.list();
        assertEquals(2, list.size());
        assertEquals("第一条-新", list.get(0).title);
        assertFalse(list.get(0).ok);
        assertEquals("第二条", list.get(1).title);
    }

    @Test
    public void dedupesByLinkWhenWorkIdIsMissing() {
        ExtractHistory history = new ExtractHistory();
        history.add(record("https://short/1", "", "旧", 100L, false));
        history.add(record("https://short/1", "", "新", 200L, true));
        assertEquals(1, history.size());
        assertEquals("新", history.list().get(0).title);
        assertTrue(history.list().get(0).ok);
        assertEquals("link:https://short/1", history.list().get(0).key());
    }

    @Test
    public void capsAtFiftyEntriesAndKeepsTheNewest() {
        ExtractHistory history = new ExtractHistory();
        for (int i = 0; i < 60; i++) {
            history.add(record("https://x/" + i, "id" + i, "标题" + i, i, true));
        }
        assertEquals(ExtractHistory.MAX_ENTRIES, history.size());
        assertEquals("标题59", history.list().get(0).title);
        assertEquals("标题10", history.list().get(49).title);
        history.add(null);
        assertEquals(50, history.size());
    }

    @Test
    public void removeAndClear() {
        ExtractHistory history = new ExtractHistory();
        history.add(record("https://a", "1001", "A", 1L, true));
        history.add(record("https://b", "1002", "B", 2L, true));
        assertTrue(history.remove("id:1001"));
        assertFalse(history.remove("id:1001"));
        assertFalse(history.remove(null));
        assertEquals(1, history.size());
        assertEquals("id:1002", history.list().get(0).key());
        history.clear();
        assertEquals(0, history.size());
        assertTrue(history.list().isEmpty());
    }

    @Test
    public void jsonRoundTripPreservesEveryField() {
        ExtractHistory history = new ExtractHistory();
        history.add(new ExtractHistory.Record("https://a", "1001", "标题", "小海", 123456L, true, ""));
        history.add(new ExtractHistory.Record("https://b", "", "", "", 999L, false, "HTTP 500"));

        ExtractHistory restored = ExtractHistory.fromJson(history.toJson());
        assertEquals(2, restored.size());
        // add() puts the newest record first, so "b" (added last) comes first.
        ExtractHistory.Record first = restored.list().get(0);
        assertEquals("https://b", first.link);
        assertEquals("", first.awemeId);
        assertEquals("HTTP 500", first.message);
        assertFalse(first.ok);
        assertEquals("link:https://b", first.key());
        ExtractHistory.Record second = restored.list().get(1);
        assertEquals("https://a", second.link);
        assertEquals("1001", second.awemeId);
        assertEquals("标题", second.title);
        assertEquals("小海", second.author);
        assertEquals(123456L, second.timeMillis);
        assertTrue(second.ok);
    }

    @Test
    public void corruptOrPartialJsonNeverCrashes() {
        assertTrue(ExtractHistory.fromJson(null).list().isEmpty());
        assertTrue(ExtractHistory.fromJson("").list().isEmpty());
        assertTrue(ExtractHistory.fromJson("not json").list().isEmpty());
        assertTrue(ExtractHistory.fromJson("{\"a\":1}").list().isEmpty());
        assertTrue(ExtractHistory.fromJson("[null, 1, \"x\"]").list().isEmpty());

        ExtractHistory parsed = ExtractHistory.fromJson(
                "[{\"link\":\"https://a\",\"aweme_id\":\"1\",\"time\":5},"
                        + "{\"link\":\"https://a\",\"aweme_id\":\"1\",\"time\":6},"
                        + "{\"title\":\"no link\"}]");
        assertEquals(1, parsed.size());
        assertEquals(5L, parsed.list().get(0).timeMillis);
        assertNotNull(parsed.list().get(0).key());
    }

    @Test
    public void relativeTimeLabels() {
        long now = 10_000_000L;
        assertEquals("刚刚", ExtractHistory.relativeTime(now - 5_000L, now));
        assertEquals("刚刚", ExtractHistory.relativeTime(now + 5_000L, now));
        assertEquals("1 分钟前", ExtractHistory.relativeTime(now - 60_000L, now));
        assertEquals("59 分钟前", ExtractHistory.relativeTime(now - 59L * 60_000L, now));
        assertEquals("1 小时前", ExtractHistory.relativeTime(now - 3_600_000L, now));
        assertEquals("23 小时前", ExtractHistory.relativeTime(now - 23L * 3_600_000L, now));
        assertTrue(ExtractHistory.relativeTime(now - 25L * 3_600_000L, now).startsWith("昨天 "));
        String old = ExtractHistory.relativeTime(now - 5L * 24L * 3_600_000L, now);
        assertTrue(old, old.matches("\\d{2}-\\d{2} \\d{2}:\\d{2}"));
    }
}
