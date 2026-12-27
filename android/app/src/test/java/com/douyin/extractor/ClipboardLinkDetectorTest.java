package com.douyin.extractor;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** Pure-logic contract of the clipboard link detection. */
public class ClipboardLinkDetectorTest {

    private static final String SHORT = "https://v.douyin.com/iYabc123/";
    private static final String NOTE = "https://www.douyin.com/note/7710508486577620859";
    private static final String SHARE = "8.48 复制打开抖音，看看【L.的作品】场强叠加问题 " + SHORT + " 09/12";

    @Test
    public void fillsWhenInputIsEmpty() {
        ClipboardLinkDetector.Decision decision = ClipboardLinkDetector.decide(SHARE, "", null);
        assertEquals(ClipboardLinkDetector.Kind.FILL, decision.kind);
        assertEquals(SHARE, decision.text);
        assertEquals(SHORT, decision.link);
    }

    @Test
    public void appendsWhenInputHoldsAnotherLink() {
        ClipboardLinkDetector.Decision decision = ClipboardLinkDetector.decide(SHARE, NOTE, null);
        assertEquals(ClipboardLinkDetector.Kind.APPEND, decision.kind);
        assertEquals(SHARE, decision.text);
    }

    @Test
    public void ignoresLinkAlreadyPresent() {
        assertEquals(ClipboardLinkDetector.Kind.NONE,
                ClipboardLinkDetector.decide(SHARE, "另一段文案 " + SHORT, null).kind);
        assertEquals(ClipboardLinkDetector.Kind.NONE,
                ClipboardLinkDetector.decide(SHARE, SHARE, null).kind);
    }

    @Test
    public void ignoresNonDouyinText() {
        assertEquals(ClipboardLinkDetector.Kind.NONE,
                ClipboardLinkDetector.decide("https://example.com/video/1234567890123456789",
                        "", null).kind);
        assertFalse(ClipboardLinkDetector.containsDouyinLink("hello world"));
        assertNull(ClipboardLinkDetector.extractDouyinLink("https://example.com/note/1"));
    }

    @Test
    public void ignoresSameClipboardTextTwice() {
        assertEquals(ClipboardLinkDetector.Kind.NONE,
                ClipboardLinkDetector.decide(SHARE, "", SHARE).kind);
    }

    @Test
    public void ignoresBlankClipboard() {
        assertEquals(ClipboardLinkDetector.Kind.NONE,
                ClipboardLinkDetector.decide(null, "", null).kind);
        assertEquals(ClipboardLinkDetector.Kind.NONE,
                ClipboardLinkDetector.decide("   ", "", null).kind);
    }

    @Test
    public void acceptsAllDouyinHosts() {
        assertTrue(ClipboardLinkDetector.containsDouyinLink("https://v.douyin.com/abc/"));
        assertTrue(ClipboardLinkDetector.containsDouyinLink(
                "https://www.douyin.com/video/7710508486577620859"));
        assertTrue(ClipboardLinkDetector.containsDouyinLink(
                "https://www.iesdouyin.com/share/note/7710508486577620859/"));
        assertTrue(ClipboardLinkDetector.containsDouyinLink(
                "https://m.douyin.com/share/video/7710508486577620859"));
    }

    @Test
    public void rejectsLookalikeHosts() {
        assertFalse(ClipboardLinkDetector.containsDouyinLink(
                "https://douyin.com.evil.example/note/7710508486577620859"));
        assertFalse(ClipboardLinkDetector.containsDouyinLink(
                "https://notdouyin.com/note/7710508486577620859"));
        assertFalse(ClipboardLinkDetector.containsDouyinLink(
                "https://evil.example/?u=https://v.douyin.com/abc/"));
    }

    @Test
    public void extractsFirstDouyinLinkFromTextWithSeveralUrls() {
        String text = "先看 https://example.com/a 再看 " + SHORT + " 结束";
        assertEquals(SHORT, ClipboardLinkDetector.extractDouyinLink(text));
        assertEquals(ClipboardLinkDetector.Kind.FILL,
                ClipboardLinkDetector.decide(text, "", null).kind);
    }
}
