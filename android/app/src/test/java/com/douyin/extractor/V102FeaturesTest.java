package com.douyin.extractor;

import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static org.junit.Assert.*;

/** 1.02：轮盘平台识别、XGIF 适配器、GIF 编码、Office 文档内核、评论抓取/分析回归。 */
public class V102FeaturesTest {

    @Test
    public void platformCatalogDetectsDomesticAndOverseasLinks() {
        PlatformApp.clearCache();
        assertEquals("xgif", PlatformApp.detect("https://x.com/demo/status/1234567890"));
        assertEquals("xgif", PlatformApp.detect("https://twitter.com/demo/status/1234567890"));
        assertEquals("xgif", PlatformApp.detect("https://fxtwitter.com/demo/status/1234567890"));
        assertEquals("bilibili", PlatformApp.detect("https://www.bilibili.com/video/BV1xx411c7mD"));
        assertEquals("douyin", PlatformApp.detect("https://www.douyin.com/video/7123456789012345678"));
        assertEquals("xiaohongshu", PlatformApp.detect("https://www.xiaohongshu.com/explore/abc123"));
        assertEquals("weibo", PlatformApp.detect("https://m.weibo.cn/status/5000000000"));
        assertEquals("kuaishou", PlatformApp.detect("https://v.kuaishou.com/abc"));
        assertEquals("wechat", PlatformApp.detect("https://mp.weixin.qq.com/s/abcdef"));
        assertEquals("zhihu", PlatformApp.detect("https://zhuanlan.zhihu.com/p/123456"));
        assertEquals("toutiao", PlatformApp.detect("https://www.toutiao.com/article/1234567890/"));
        assertEquals("youtube", PlatformApp.detect("https://youtu.be/dQw4w9WgXcQ"));
        assertEquals("tiktok", PlatformApp.detect("https://www.tiktok.com/@demo/video/123456"));
        assertEquals("instagram", PlatformApp.detect("https://www.instagram.com/p/abc123/"));
        assertEquals("facebook", PlatformApp.detect("https://www.facebook.com/watch/?v=123456"));
        assertEquals("reddit", PlatformApp.detect("https://www.reddit.com/r/test/comments/abc/demo/"));
        assertEquals("pinterest", PlatformApp.detect("https://www.pinterest.com/pin/123456/"));
        assertEquals("vimeo", PlatformApp.detect("https://vimeo.com/123456789"));
        assertEquals(ContentItem.PLATFORM_GENERIC, PlatformApp.detect("https://example.com/article/1"));
        assertEquals("", PlatformApp.detect("plain text no link"));
        // 分享口令带前缀文字、多行链接时，应按第一条完整 URL 选平台。
        assertEquals("bilibili", PlatformApp.detect("【B站】 https://b23.tv/abc123 复制打开"));
        assertEquals("xgif", PlatformApp.detect("看看这个 https://x.com/demo/status/1?s=20"));
        assertEquals("generic", PlatformApp.detect("标题 https://example.com/a?b=1"));
        assertEquals("youtube", PlatformApp.detect(
                "第一行 https://youtu.be/dQw4w9WgXcQ\n第二行 https://www.bilibili.com/video/BV1xx411c7mD"));
        assertTrue(PlatformApp.wheelApps().size() >= 10);
        assertFalse(PlatformApp.wheelApps().isEmpty());
        // 轮盘平台 id 与 label/示例、颜色都完整，避免 UI 显示空项。
        for (PlatformApp app : PlatformApp.wheelApps()) {
            assertNotNull(app.label);
            assertFalse(app.label.isEmpty());
            assertFalse(app.hint.isEmpty());
            assertFalse(app.example.isEmpty());
            assertNotEquals(0, app.color);
            assertEquals(app, PlatformApp.forId(app.id));
        }
    }

    @Test
    public void taskQueueRoutesNewPlatformsAndDeduplicatesXgif() {
        assertEquals("xgif", TaskQueue.detectPlatform("https://x.com/demo/status/9911223344"));
        assertEquals("wechat", TaskQueue.detectPlatform("https://mp.weixin.qq.com/s/xyz"));
        assertEquals("generic", TaskQueue.detectPlatform("https://example.org/a/b"));
        assertEquals("xgif:9911223344", TaskQueue.canonicalKey(
                "https://twitter.com/demo/status/9911223344?s=20"));
        assertEquals("公众号", PlatformRegistry.displayName("wechat"));
        assertEquals("XGIF", PlatformRegistry.displayName("xgif"));
        assertEquals("未知平台", PlatformRegistry.displayName("nope"));

        TaskQueue queue = new TaskQueue();
        TaskQueue.Entry one = queue.addLink("https://x.com/demo/status/9911223344", "");
        assertNotNull(one);
        assertEquals("xgif", one.platform);
        assertEquals("9911223344", one.id);
        TaskQueue.Entry duplicate = queue.addLink("https://twitter.com/other/status/9911223344", "");
        assertNull(duplicate);
        TaskQueue.Entry article = queue.addLink("https://mp.weixin.qq.com/s/xyz", "");
        assertNotNull(article);
        assertEquals(ContentItem.KIND_TEXT, article.kind);
    }

    @Test
    public void xgifAdapterParsesAnimatedGifFromPublicSyndication() throws Exception {
        String payload = "{\"text\":\"hello XGIF 动图测试\",\"user\":{\"name\":\"Demo\",\"screen_name\":\"demo\"},"
                + "\"created_at\":\"2027-01-01T00:00:00Z\",\"mediaDetails\":[{\"type\":\"animated_gif\","
                + "\"media_url_https\":\"https://pbs.twimg.com/tweet_video_thumb/a.jpg\","
                + "\"video_info\":{\"duration_millis\":2400,\"variants\":["
                + "{\"content_type\":\"application/x-mpegURL\",\"url\":\"https://video.twimg.com/a.m3u8\"},"
                + "{\"content_type\":\"video/mp4\",\"bitrate\":832000,\"url\":\"https://video.twimg.com/a.mp4\"},"
                + "{\"content_type\":\"video/mp4\",\"bitrate\":256000,\"url\":\"https://video.twimg.com/low.mp4\"}]}}]}";
        MockHttpServer server = new MockHttpServer(req -> {
            if (!req.path.startsWith("/tweet-result")) return MockHttpServer.Response.of(404, "text/plain", "no");
            return MockHttpServer.Response.of(200, "application/json", payload);
        });
        try {
            XGifAdapter.Config cfg = new XGifAdapter.Config(server.baseUrl() + "/tweet-result", "zh-cn", 5000);
            ContentItem item = XGifAdapter.extract("看看这个 https://x.com/demo/status/1234567890?s=20",
                    cfg, msg -> { });
            assertEquals(ContentItem.PLATFORM_XGIF, item.platform);
            assertEquals(ContentItem.KIND_VIDEO, item.kind);
            assertEquals("1234567890", item.id);
            assertTrue(item.extra.optBoolean("xgif_animated_gif"));
            assertEquals(1, item.videoUrls.size());
            assertTrue(item.videoUrls.get(0).endsWith("a.mp4"));
            assertEquals("https://x.com/demo/status/1234567890", item.sourceUrl);
            assertTrue(item.author.contains("Demo"));
            assertEquals(2400, item.durationMs);
            assertEquals(1, server.requests().size());
            assertTrue(server.requests().get(0).query.contains("id=1234567890"));
        } finally {
            server.close();
        }
    }

    @Test
    public void xgifAdapterReportsRestrictedPostWithoutBypassing() throws Exception {
        MockHttpServer server = new MockHttpServer(req -> MockHttpServer.Response.of(403, "text/plain", "protected"));
        try {
            XGifAdapter.Config cfg = new XGifAdapter.Config(server.baseUrl() + "/tweet-result", "zh-cn", 5000);
            try {
                XGifAdapter.extract("https://x.com/demo/status/42", cfg, msg -> { });
                fail("expected restriction error");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage().contains("403"));
                assertTrue(e.getMessage().contains("不绕过"));
            }
        } finally {
            server.close();
        }
        assertEquals("987654321", XGifAdapter.extractTweetId("https://twitter.com/a/status/987654321"));
        assertEquals("", XGifAdapter.extractTweetId("https://example.com/no-status"));
    }

    @Test
    public void gifEncoderProducesValidAnimatedGif() throws Exception {
        GifEncoder encoder = new GifEncoder(4, 4, 10);
        int[] red = new int[16];
        int[] blue = new int[16];
        Arrays.fill(red, 0xFFFF0000);
        Arrays.fill(blue, 0xFF0000FF);
        encoder.addFrame(red);
        encoder.addFrame(blue);
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        encoder.writeTo(out);
        byte[] gif = out.toByteArray();
        assertEquals(2, encoder.frameCount());
        assertTrue(gif.length > 100);
        assertEquals('G', gif[0]);
        assertEquals('I', gif[1]);
        assertEquals('F', gif[2]);
        assertEquals('8', gif[3]);
        assertEquals('9', gif[4]);
        assertEquals('a', gif[5]);
        // 测试基于 android.jar 编译，没有 javax.imageio；用纯 Java GIF 解析 + LZW 解码校验帧和像素。
        int[] decoded = decodeGifFrames(gif);
        assertEquals(2, decoded.length);
        assertEquals(0xFFFF0000, decoded[0]);
        assertEquals(0xFF0000FF, decoded[1]);
    }

    /** 解析 GIF89a 结构并逐帧解码 LZW，返回每帧左上角像素的 RGB 颜色。 */
    private static int[] decodeGifFrames(byte[] gif) {
        int pos = 6;
        int width = (gif[pos] & 0xFF) | ((gif[pos + 1] & 0xFF) << 8);
        int height = (gif[pos + 2] & 0xFF) | ((gif[pos + 3] & 0xFF) << 8);
        int packed = gif[pos + 4] & 0xFF;
        pos += 7;
        int[] palette = new int[256];
        int tableSize = 2 << (packed & 7);
        for (int i = 0; i < tableSize; i++) {
            int r = gif[pos++] & 0xFF;
            int g = gif[pos++] & 0xFF;
            int b = gif[pos++] & 0xFF;
            palette[i] = 0xFF000000 | (r << 16) | (g << 8) | b;
        }
        java.util.List<Integer> frames = new ArrayList<>();
        while (pos < gif.length) {
            int marker = gif[pos++] & 0xFF;
            if (marker == 0x3B) break;
            if (marker == 0x21) {
                pos++; // label
                while (true) {
                    int size = gif[pos++] & 0xFF;
                    if (size == 0) break;
                    pos += size;
                }
                continue;
            }
            if (marker == 0x2C) {
                int fw = (gif[pos + 4] & 0xFF) | ((gif[pos + 5] & 0xFF) << 8);
                int fh = (gif[pos + 6] & 0xFF) | ((gif[pos + 7] & 0xFF) << 8);
                int imgPacked = gif[pos + 8] & 0xFF;
                pos += 9;
                if ((imgPacked & 0x80) != 0) pos += 3 * (2 << (imgPacked & 7));
                int minCodeSize = gif[pos++] & 0xFF;
                java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                while (true) {
                    int size = gif[pos++] & 0xFF;
                    if (size == 0) break;
                    data.write(gif, pos, size);
                    pos += size;
                }
                byte[] pixels = lzwDecode(data.toByteArray(), minCodeSize, fw * fh);
                assertEquals(fw, width);
                assertEquals(fh, height);
                frames.add(palette[pixels[0] & 0xFF]);
                continue;
            }
            throw new AssertionError("Unexpected GIF block marker " + marker);
        }
        int[] result = new int[frames.size()];
        for (int i = 0; i < result.length; i++) result[i] = frames.get(i);
        return result;
    }

    private static byte[] lzwDecode(byte[] data, int minCodeSize, int expected) {
        int clear = 1 << minCodeSize;
        int end = clear + 1;
        int codeSize = minCodeSize + 1;
        int next = end + 1;
        byte[][] dict = new byte[4096][];
        for (int i = 0; i < clear; i++) dict[i] = new byte[]{(byte) i};
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] prev = null;
        int bitPos = 0;
        while (bitPos + codeSize <= data.length * 8) {
            int code = 0;
            for (int i = 0; i < codeSize; i++) {
                int bytePos = (bitPos + i) / 8;
                int bit = (data[bytePos] >> ((bitPos + i) % 8)) & 1;
                code |= bit << i;
            }
            bitPos += codeSize;
            if (code == clear) {
                codeSize = minCodeSize + 1;
                next = end + 1;
                prev = null;
                continue;
            }
            if (code == end) break;
            byte[] entry;
            if (code < next && dict[code] != null) {
                entry = dict[code];
            } else if (code == next && prev != null) {
                entry = new byte[prev.length + 1];
                System.arraycopy(prev, 0, entry, 0, prev.length);
                entry[prev.length] = prev[0];
            } else {
                throw new AssertionError("Bad LZW code " + code);
            }
            out.write(entry, 0, entry.length);
            if (prev != null && next < 4096) {
                byte[] added = new byte[prev.length + 1];
                System.arraycopy(prev, 0, added, 0, prev.length);
                added[prev.length] = entry[0];
                dict[next++] = added;
                if (next == (1 << codeSize) && codeSize < 12) codeSize++;
            }
            prev = entry;
        }
        assertEquals(expected, out.size());
        return out.toByteArray();
    }

    @Test
    public void officeToolkitRoundsTripDocxXlsxAndPreservesFormatOnReplace() throws Exception {
        File dir = Files.createTempDirectory("office_v102").toFile();
        File docx = new File(dir, "a.docx");
        OfficeDocumentToolkit.writeDocx(docx, "测试标题", "第一段腾讯文档\n\n第二段 便宜好用");
        String docText = OfficeDocumentToolkit.extractText(docx);
        assertTrue(docText.contains("测试标题"));
        assertTrue(docText.contains("第一段腾讯文档"));
        assertTrue(docText.contains("第二段 便宜好用"));

        File replaced = new File(dir, "b.docx");
        int count = OfficeDocumentToolkit.replaceTextInArchive(docx, replaced, "腾讯", "WPS");
        assertEquals(1, count);
        assertTrue(OfficeDocumentToolkit.extractText(replaced).contains("第一段WPS文档"));
        // 替换后仍保留 word/document.xml 结构，不是重建纯文本。
        java.util.zip.ZipFile zip = new java.util.zip.ZipFile(replaced);
        assertNotNull(zip.getEntry("word/document.xml"));
        assertNotNull(zip.getEntry("[Content_Types].xml"));
        zip.close();

        File xlsx = new File(dir, "a.xlsx");
        OfficeDocumentToolkit.writeXlsx(xlsx, "姓名\t分数\n张三\t95\n李四\t88");
        String xlsxText = OfficeDocumentToolkit.extractXlsx(xlsx);
        assertTrue(xlsxText.contains("张三"));
        assertTrue(xlsxText.contains("95"));
        assertTrue(xlsxText.contains("李四"));

        File txt = new File(dir, "a.txt");
        OfficeDocumentToolkit.writeText(txt, "纯文本");
        assertEquals("纯文本", OfficeDocumentToolkit.readUtf8(txt));
        OfficeDocumentToolkit.Stats stats = OfficeDocumentToolkit.stats("你好 world\nsecond line\n\n新段落");
        assertEquals(2, stats.paragraphs);
        assertEquals(4, stats.lines);
        assertTrue(stats.words >= 2);
        assertTrue(stats.chars > 5);
        assertEquals("docx", OfficeDocumentToolkit.extension(docx));
    }

    @Test
    public void commentFetcherBilibiliPaginationAndDedupWithMock() throws Exception {
        String view = "{\"code\":0,\"data\":{\"aid\":12345,\"title\":\"测试视频\",\"stat\":{\"reply\":5}}}";
        String page1 = "{\"code\":0,\"data\":{\"page\":{\"count\":5},\"replies\":["
                + "{\"rpid\":1,\"like\":10,\"ctime\":1700000000,\"rcount\":1,\"member\":{\"uname\":\"小明\"},"
                + "\"content\":{\"message\":\"讲得真好，非常实用\"},\"reply_control\":{\"location\":\"IP属地：福建\"},"
                + "\"replies\":[{\"rpid\":2,\"like\":1,\"ctime\":1700000001,\"member\":{\"uname\":\"小红\"},"
                + "\"content\":{\"message\":\"同意！\"}}]},"
                + "{\"rpid\":3,\"like\":0,\"ctime\":1700000002,\"member\":{\"uname\":\"路人\"},"
                + "\"content\":{\"message\":\"这个怎么用？\"}}]}}";
        String page2 = "{\"code\":0,\"data\":{\"page\":{\"count\":5},\"replies\":["
                + "{\"rpid\":1,\"like\":10,\"ctime\":1700000000,\"member\":{\"uname\":\"小明\"},"
                + "\"content\":{\"message\":\"重复评论不应重复计入\"}}]}}";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.startsWith("/view")) {
                return MockHttpServer.Response.of(200, "application/json", view);
            }
            if (req.path.startsWith("/reply")) {
                return MockHttpServer.Response.of(200, "application/json",
                        req.query.contains("pn=1") ? page1 : page2);
            }
            return MockHttpServer.Response.of(404, "text/plain", "not found");
        });
        try {
            CommentFetcher.Config cfg = new CommentFetcher.Config(
                    server.baseUrl() + "/view", server.baseUrl() + "/reply");
            cfg.pageSize = 2;
            CommentFetcher.Result result = CommentFetcher.fetch(
                    "https://www.bilibili.com/video/BV1xx411c7mD", "", 2, cfg, msg -> { });
            assertEquals("测试视频", result.sourceTitle);
            assertEquals(5, result.totalReported);
            assertEquals(3, result.comments.size());
            assertEquals("小明", result.comments.get(0).author);
            assertTrue(result.comments.get(0).location.contains("福建"));
            assertEquals("小红", result.comments.get(1).author);
            assertEquals("这个怎么用？", result.comments.get(2).text);
            assertEquals(2, server.count("GET", "/reply"));

            CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(result.comments, "测试视频", 0L);
            assertEquals(3, analysis.total);
            assertEquals(3, analysis.uniqueAuthors);
            assertEquals(11, analysis.totalLikes);
            assertEquals(1, analysis.questions);
            assertTrue(analysis.positive >= 1);
            assertTrue(analysis.report.contains("测试视频"));
            assertFalse(analysis.keywords.isEmpty());
        } finally {
            server.close();
        }
    }

    @Test
    public void commentFetcherRejectsSignatureProtectedPlatformsExplicitly() throws Exception {
        try {
            CommentFetcher.fetch("https://www.douyin.com/video/7123456789012345678", "", 1, msg -> { });
            fail("expected restriction");
        } catch (Extractor.ExtractorException e) {
            assertTrue(e.getMessage().contains("不绕过") || e.getMessage().contains("签名"));
        }
        try {
            CommentFetcher.fetch("https://x.com/demo/status/123", "", 1, msg -> { });
            fail("expected restriction");
        } catch (Extractor.ExtractorException e) {
            assertTrue(e.getMessage().contains("不绕过") || e.getMessage().contains("评论"));
        }
        CommentAnalyzer.Analysis empty = CommentAnalyzer.analyze(Collections.emptyList(), "空", 0L);
        assertEquals(0, empty.total);
        assertTrue(empty.report.contains("空"));
    }
}
