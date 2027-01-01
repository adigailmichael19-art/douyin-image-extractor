package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class BrowserUrlTest {

    @Test
    public void keepsHttpAndHttpsWithSecurityGuard() {
        assertEquals("https://example.com/a?b=1",
                BrowserUrl.normalizeInput("  https://example.com/a?b=1  "));
        assertEquals("http://localhost:8080/x", BrowserUrl.normalizeInput("http://localhost:8080/x"));
        assertTrue(BrowserUrl.isWebUrl("HTTPS://EXAMPLE.COM"));
        assertTrue(BrowserUrl.isHttpUrl("http://a.test"));
        assertFalse(BrowserUrl.isHttpUrl("about:blank"));
        assertFalse(BrowserUrl.isHttpUrl("javascript:alert(1)"));
    }

    @Test
    public void addsHttpsToBareDomain() {
        assertEquals("https://github.com/adigailmichael19-art", BrowserUrl.normalizeInput("github.com/adigailmichael19-art"));
        assertEquals("https://localhost", BrowserUrl.normalizeInput("localhost"));
        assertEquals("https://www.baidu.com", BrowserUrl.normalizeInput("www.baidu.com"));
    }

    @Test
    public void turnsWordsAndSentencesIntoSearch() {
        assertEquals("https://www.baidu.com/s?wd=%E4%B8%AD%E6%96%87%20%E6%90%9C%E7%B4%A2",
                BrowserUrl.normalizeInput("中文 搜索"));
        assertTrue(BrowserUrl.normalizeInput("omni browser").startsWith(BrowserUrl.SEARCH_BASE));
        assertTrue(BrowserUrl.normalizeInput("中文").startsWith(BrowserUrl.SEARCH_BASE));
    }

    @Test
    public void rejectsDangerousSchemesAndMapsEmptyToHome() {
        assertEquals("", BrowserUrl.normalizeInput(""));
        assertEquals("", BrowserUrl.normalizeInput("   "));
        assertEquals("", BrowserUrl.normalizeInput("omni://home"));
        assertEquals("about:blank", BrowserUrl.normalizeInput("about:blank"));
        assertNull(BrowserUrl.normalizeInput("javascript:alert(1)"));
        assertNull(BrowserUrl.normalizeInput("file:///etc/passwd"));
        assertNull(BrowserUrl.normalizeInput("data:text/html,<h1>x</h1>"));
        assertNull(BrowserUrl.normalizeInput("ftp://example.com/a"));
        assertEquals("", BrowserUrl.displayAddress("about:blank"));
        assertEquals("https://x.test/", BrowserUrl.displayAddress("https://x.test/"));
    }

    @Test
    public void homePageIsOfflineAndLinksToPublicSites() {
        String html = BrowserUrl.homePageHtml();
        assertTrue(html.contains("Omni 浏览器"));
        assertTrue(html.contains("Chromium WebView"));
        assertTrue(html.contains("https://github.com"));
        assertTrue(html.contains("viewport"));
        assertFalse(html.contains("<script"));
    }
}
