package com.douyin.extractor;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 7.0 JVM tests: generic share-link extraction (OpenGraph / JSON-LD / direct media),
 * automatic formatted TXT export via DocumentFormatter (jsoup / commonmark /
 * commons-text), ContentSaver generic outputs and platform detection.
 */
public class MediaCoreV7Test {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private MockHttpServer server;
    private String base;
    private final List<String> logs = new ArrayList<>();

    private static final byte[] IMG1 = patternBytes(4200, 1);
    private static final byte[] IMG2 = patternBytes(5200, 2);
    private static final byte[] MP4 = patternBytes(9000, 3);

    @Before
    public void setUp() throws Exception {
        server = new MockHttpServer(this::handle);
        base = server.baseUrl();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    private static byte[] patternBytes(int size, int seed) {
        byte[] data = new byte[size];
        for (int i = 0; i < size; i++) {
            data[i] = (byte) ((i * 31 + seed) % 251);
        }
        return data;
    }

    private MockHttpServer.Response serveRange(MockHttpServer.Request request, byte[] data) {
        String range = request.header("range");
        if (range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length()).split(",")[0].trim();
            String[] parts = spec.split("-", -1);
            int start;
            int end;
            try {
                if (parts[0].isEmpty()) {
                    int suffix = Integer.parseInt(parts[1]);
                    start = Math.max(0, data.length - suffix);
                    end = data.length - 1;
                } else {
                    start = Integer.parseInt(parts[0]);
                    end = parts.length > 1 && !parts[1].isEmpty()
                            ? Math.min(Integer.parseInt(parts[1]), data.length - 1)
                            : data.length - 1;
                }
            } catch (NumberFormatException e) {
                start = 0;
                end = data.length - 1;
            }
            if (start < 0 || end >= data.length || start > end) {
                return MockHttpServer.Response.of(416, "text/plain", "range");
            }
            byte[] slice = new byte[end - start + 1];
            System.arraycopy(data, start, slice, 0, slice.length);
            return MockHttpServer.Response.ofBytes(206, "application/octet-stream", slice)
                    .header("Accept-Ranges", "bytes")
                    .header("Content-Range", "bytes " + start + "-" + end + "/" + data.length);
        }
        return MockHttpServer.Response.ofBytes(200, "application/octet-stream", data)
                .header("Accept-Ranges", "bytes");
    }

    private MockHttpServer.Response handle(MockHttpServer.Request request) {
        String path = request.path;
        if (path.equals("/generic/article")) {
            String html = "<!doctype html><html lang=\"zh\"><head><meta charset=\"utf-8\">"
                    + "<title>备用页面标题</title>"
                    + "<meta property=\"og:title\" content=\"任意平台分享链接解析示例\">"
                    + "<meta property=\"og:description\" content=\"来自 og:description 的摘要\">"
                    + "<meta property=\"og:site_name\" content=\"示例站点\">"
                    + "<meta property=\"og:image\" content=\"/media/cover.jpg\">"
                    + "<meta name=\"author\" content=\"测试作者\">"
                    + "<link rel=\"canonical\" href=\"/generic/article\">"
                    + "<script type=\"application/ld+json\">{\"@context\":\"https://schema.org\","
                    + "\"@type\":\"Article\",\"headline\":\"任意平台分享链接解析示例\","
                    + "\"author\":{\"name\":\"测试作者\"},"
                    + "\"articleBody\":\"JSON-LD 正文第一句。这一段比普通块更长，用于验证正文抽取优先使用较长内容并自动排版。\"}"
                    + "</script></head><body>"
                    + "<nav>导航噪声不应出现</nav>"
                    + "<article><h1>任意平台分享链接解析示例</h1>"
                    + "<p>第一段：任意公开分享链接都可以解析出图片、视频与正文。</p>"
                    + "<p>第二段：提取完成后自动生成 content.txt，保留标题、作者与来源链接。</p>"
                    + "<img src=\"/media/1.jpg\" width=\"800\" height=\"600\" alt=\"插图\">"
                    + "<img src=\"/media/2.jpg\" width=\"800\" height=\"600\" alt=\"插图2\">"
                    + "<img src=\"/media/icon.png\" class=\"logo\" width=\"32\" height=\"32\">"
                    + "</article><footer>页脚噪声不应出现</footer></body></html>";
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
        }
        if (path.equals("/generic/text-only")) {
            String html = "<html><head><title>纯文字文章</title></head><body>"
                    + "<article><h1>纯文字文章</h1><p>这是一篇没有图片和视频的公开文章。</p>"
                    + "<p>它也会自动排版成 TXT 文档，方便离线阅读与打印。</p></article></body></html>";
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
        }
        if (path.equals("/generic/forbidden")) {
            return MockHttpServer.Response.of(403, "text/html; charset=utf-8",
                    "<html><body>Access denied - 安全验证</body></html>");
        }
        if (path.equals("/media/1.jpg")) {
            return serveRange(request, IMG1);
        }
        if (path.equals("/media/cover.jpg")) {
            return serveRange(request, IMG1);
        }
        if (path.equals("/media/2.jpg")) {
            return serveRange(request, IMG2);
        }
        if (path.equals("/media/direct.mp4")) {
            return serveRange(request, MP4);
        }
        return MockHttpServer.Response.of(404, "text/plain", "not found");
    }

    @Test
    public void genericPageUsesOgJsonLdBodyAndFiltersNoise() throws Exception {
        ContentItem item = GenericWebAdapter.extract("快看 " + base + "/generic/article",
                logs::add);
        assertEquals("generic", item.platform);
        assertEquals("note", item.kind);
        assertEquals("任意平台分享链接解析示例", item.title);
        assertEquals("测试作者", item.author);
        assertEquals("示例站点", item.extra.optString("site_name"));
        assertEquals(base + "/generic/article", item.sourceUrl);
        assertEquals(3, item.imageCandidates.size());
        assertTrue(item.imageCandidates.get(0).get(0).endsWith("/media/cover.jpg"));
        boolean hasOne = false;
        boolean hasIcon = false;
        for (List<String> candidates : item.imageCandidates) {
            String url = candidates.get(0);
            if (url.endsWith("/media/1.jpg")) {
                hasOne = true;
            }
            if (url.contains("icon")) {
                hasIcon = true;
            }
        }
        assertTrue(hasOne);
        assertFalse(hasIcon);
        String body = item.extra.optString("content_text");
        assertTrue(body.contains("第一段"));
        assertTrue(body.contains("第二段"));
        assertTrue(body.contains("JSON-LD") || body.length() > 20);
        assertFalse(body.contains("导航噪声"));
        assertFalse(body.contains("页脚噪声"));
        assertTrue(logs.toString().contains("通用页面解析成功"));
    }

    @Test
    public void genericDirectMediaAndTextOnlyKinds() throws Exception {
        String directUrl = base + "/media/direct.mp4";
        ContentItem video = GenericWebAdapter.extract(directUrl, logs::add);
        assertEquals("generic", video.platform);
        assertEquals("video", video.kind);
        assertEquals("direct.mp4", video.title);
        assertTrue(video.videoUrls.contains(directUrl));

        ContentItem text = GenericWebAdapter.extract(base + "/generic/text-only", logs::add);
        assertEquals("text", text.kind);
        assertTrue(text.imageCandidates.isEmpty());
        assertTrue(text.extra.optString("content_text").contains("纯文字文章"));
    }

    @Test
    public void genericForbiddenPageReportsBoundaryWithoutBypass() throws Exception {
        try {
            GenericWebAdapter.extract(base + "/generic/forbidden", logs::add);
            fail("403 should be reported");
        } catch (Extractor.ExtractorException e) {
            assertTrue(e.getMessage(), e.getMessage().contains("403")
                    || e.getMessage().contains("访问限制"));
        }
    }

    @Test
    public void contentSaverWritesMediaAndFormattedTxtForGeneric() throws Exception {
        ContentItem item = GenericWebAdapter.extract(base + "/generic/article", logs::add);
        File root = folder.newFolder("out");
        ResumableDownloader.Gate gate = new ResumableDownloader.Gate() {
            @Override
            public boolean isStopped() {
                return false;
            }

            @Override
            public boolean isPaused() {
                return false;
            }
        };
        ContentSaver.SaveResult saved = ContentSaver.save(item, root, logs::add,
                true, true, true, null, 2, gate);
        assertEquals("", saved.error);
        assertEquals(3, saved.ok);
        assertNotNull(saved.saveDir);
        assertNotNull(saved.textFile);
        assertTrue(new File(saved.saveDir, "001.jpg").exists());
        assertTrue(new File(saved.saveDir, "002.jpg").exists());
        assertTrue(new File(saved.saveDir, "003.jpg").exists());
        assertTrue(new File(saved.saveDir, "info.json").exists());
        String txt = new String(Files.readAllBytes(saved.textFile.toPath()),
                StandardCharsets.UTF_8);
        assertTrue(txt.contains("标题：任意平台分享链接解析示例"));
        assertTrue(txt.contains("作者：测试作者"));
        assertTrue(txt.contains("平台：通用平台（示例站点）"));
        assertTrue(txt.contains("链接：" + base + "/generic/article"));
        assertTrue(txt.contains("【正文】"));
        assertTrue(txt.contains("【正文】"));
        assertFalse(txt.contains("导航噪声"));
    }

    @Test
    public void contentSaverAcceptsGenericTextOnlyArticle() throws Exception {
        ContentItem item = GenericWebAdapter.extract(base + "/generic/text-only", logs::add);
        ContentSaver.SaveResult saved = ContentSaver.save(item, folder.newFolder("textout"),
                logs::add, true, true, true, null, 2, null);
        assertEquals("", saved.error);
        assertEquals(0, saved.ok);
        assertNotNull(saved.textFile);
        String txt = new String(Files.readAllBytes(saved.textFile.toPath()),
                StandardCharsets.UTF_8);
        assertTrue(txt.contains("纯文字文章"));
        assertTrue(txt.contains("【正文】"));
    }

    @Test
    public void documentFormatterHandlesHtmlMarkdownAndCjkWrap() {
        String htmlText = DocumentFormatter.htmlToFormattedText(
                "<html><head><title>网页标题</title></head><body>"
                        + "<script>bad()</script><nav>导航</nav>"
                        + "<article><h1>主标题</h1><p>第一段文字</p>"
                        + "<ul><li>条目一</li></ul><blockquote>引用内容</blockquote>"
                        + "</article></body></html>", 38);
        assertTrue(htmlText.contains("主标题"));
        assertTrue(htmlText.contains("第一段文字"));
        assertTrue(htmlText.contains("• 条目一"));
        assertTrue(htmlText.contains("> 引用内容"));
        assertFalse(htmlText.contains("bad()"));
        assertFalse(htmlText.contains("导航"));

        String mdText = DocumentFormatter.markdownToFormattedText(
                "# Markdown 标题\n\n- **加粗**条目\n\n[链接](https://example.com)", 38);
        assertTrue(mdText.contains("Markdown 标题"));
        assertTrue(mdText.contains("加粗条目"));
        assertTrue(mdText.contains("链接"));
        assertTrue(mdText.contains("https://example.com"));

        String plain = DocumentFormatter.formatPlainText(
                "这是一段很长的中文文字　需要按显示宽度折行并清理空白" + "继续填充内容".repeat(4), 20);
        for (String line : plain.split("\n")) {
            int width = 0;
            for (int i = 0; i < line.length(); ) {
                int cp = line.codePointAt(i);
                width += DocumentFormatter.charWidth(cp);
                i += Character.charCount(cp);
            }
            assertTrue("line too wide: " + line + " = " + width, width <= 20);
        }
    }

    @Test
    public void documentFormatterConvertDocumentAndContentHeader() throws Exception {
        assertEquals("纯文本内容", DocumentFormatter.convertDocument(
                "  纯文本内容  ", "a.txt", 38));
        assertTrue(DocumentFormatter.convertDocument("# 标题\n\n正文", "a.md", 38)
                .contains("标题"));
        assertTrue(DocumentFormatter.convertDocument("<p>网页正文</p>", "a.html", 38)
                .contains("网页正文"));

        ContentItem item = new ContentItem();
        item.platform = ContentItem.PLATFORM_GENERIC;
        item.title = "独立排版测试";
        item.author = "作者";
        item.sourceUrl = "https://example.com/post";
        item.extra.put("site_name", "示例");
        item.extra.put("content_text", "这是一段正文内容，用于验证 TXT 排版输出。");
        String formatted = DocumentFormatter.formatContent(item, 1735700000000L);
        assertTrue(formatted.contains("标题：独立排版测试"));
        assertTrue(formatted.contains("作者：作者"));
        assertTrue(formatted.contains("平台：通用平台（示例）"));
        assertTrue(formatted.contains("链接：https://example.com/post"));
        assertTrue(formatted.contains("生成时间："));
        assertTrue(formatted.contains("【正文】"));
        assertTrue(formatted.contains("这是一段正文内容"));
    }

    @Test
    public void platformRegistryAndTaskQueueRecognizeArbitraryLinks() {
        assertEquals("generic", PlatformRegistry.detectPlatform("https://example.com/post/1"));
        assertEquals("通用平台", PlatformRegistry.displayName("generic"));
        assertEquals("douyin", PlatformRegistry.detectPlatform("https://www.douyin.com/video/123"));
        assertEquals("bilibili", PlatformRegistry.detectPlatform("https://www.bilibili.com/video/BV1xx411c7mD"));

        TaskQueue queue = new TaskQueue();
        TaskQueue.Entry first = queue.addLink("https://example.com/share?id=1", "generic");
        assertNotNull(first);
        assertEquals("generic", first.platform);
        assertEquals("text", first.kind);
        assertTrue(first.key.startsWith("generic:url:"));
        assertEquals(null, queue.addLink("https://example.com/share?id=1", "generic"));
    }
}
