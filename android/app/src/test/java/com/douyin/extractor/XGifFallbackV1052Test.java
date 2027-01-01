package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/** 1.052：X 主接口 HTTP 403 时切换 FxTwitter 公开备用接口，以及下载端对 Referer 403 的安全回退。 */
public class XGifFallbackV1052Test {

    private static final String FX_GIF_PAYLOAD = "{\"code\":200,\"message\":\"OK\",\"tweet\":{"
            + "\"id\":\"1234567890\",\"text\":\"hello fx 动图\","
            + "\"author\":{\"name\":\"FX Demo\",\"screen_name\":\"fxdemo\"},"
            + "\"created_at\":\"2027-01-01T00:00:00Z\",\"media\":{\"all\":[{"
            + "\"type\":\"gif\",\"url\":\"https://video.twimg.com/tweet_video/demo.mp4\","
            + "\"thumbnail_url\":\"https://pbs.twimg.com/demo.jpg\",\"duration\":2.4,"
            + "\"formats\":["
            + "{\"url\":\"https://video.twimg.com/demo.m3u8\",\"container\":\"m3u8\"},"
            + "{\"url\":\"https://video.twimg.com/low.mp4\",\"container\":\"mp4\",\"bitrate\":256000},"
            + "{\"url\":\"https://video.twimg.com/high.mp4\",\"container\":\"mp4\",\"bitrate\":832000}"
            + "]}]}}}";

    @Test
    public void xgifAdapterFallsBackToFxTwitterOn403AndParsesGif() throws Exception {
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.startsWith("/tweet-result")) {
                return MockHttpServer.Response.of(403, "text/plain", "forbidden");
            }
            if (req.path.equals("/status/1234567890")) {
                return MockHttpServer.Response.of(200, "application/json", FX_GIF_PAYLOAD);
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            XGifAdapter.Config cfg = new XGifAdapter.Config(
                    server.baseUrl() + "/tweet-result", server.baseUrl() + "/status",
                    "zh-cn", 5000);
            StringBuilder logs = new StringBuilder();
            ContentItem item = XGifAdapter.extract(
                    "看看这个 https://x.com/demo/status/1234567890?s=20", cfg, logs::append);
            assertEquals(ContentItem.PLATFORM_XGIF, item.platform);
            assertEquals(ContentItem.KIND_VIDEO, item.kind);
            assertEquals("1234567890", item.id);
            assertTrue(item.extra.optBoolean("xgif_animated_gif"));
            assertEquals(1, item.videoUrls.size());
            assertTrue(item.videoUrls.get(0).endsWith("high.mp4"));
            assertEquals("https://pbs.twimg.com/demo.jpg", item.coverUrl);
            assertEquals(2400, item.durationMs);
            assertEquals("https://x.com/fxdemo/status/1234567890", item.sourceUrl);
            assertTrue(item.author.contains("FX Demo"));
            assertTrue(item.author.contains("@fxdemo"));
            assertTrue(logs.toString().contains("备用"));
            assertEquals(2, server.requests().size());
            assertTrue(server.requests().get(0).path.startsWith("/tweet-result"));
            assertEquals("/status/1234567890", server.requests().get(1).path);
        } finally {
            server.close();
        }
    }

    @Test
    public void xgifAdapterFxTwitterParsesPhotosAndMixedMedia() throws Exception {
        String payload = "{\"code\":200,\"tweet\":{\"text\":\"图文帖子\","
                + "\"author\":{\"name\":\"Photo Demo\",\"screen_name\":\"photodemo\"},"
                + "\"media\":{\"all\":["
                + "{\"type\":\"photo\",\"url\":\"https://pbs.twimg.com/media/a.jpg\"},"
                + "{\"type\":\"mosaic_photo\",\"formats\":{\"jpeg\":\"https://pbs.twimg.com/media/mosaic.jpg\",\"webp\":\"https://pbs.twimg.com/media/mosaic.webp\"}}"
                + "]}}}";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.startsWith("/tweet-result")) {
                return MockHttpServer.Response.of(503, "text/plain", "upstream timeout");
            }
            if (req.path.equals("/status/987654321")) {
                return MockHttpServer.Response.of(200, "application/json", payload);
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            XGifAdapter.Config cfg = new XGifAdapter.Config(
                    server.baseUrl() + "/tweet-result", server.baseUrl() + "/status",
                    "zh-cn", 5000);
            ContentItem item = XGifAdapter.extract("https://x.com/photodemo/status/987654321", cfg, null);
            assertEquals(ContentItem.KIND_NOTE, item.kind);
            assertEquals("图文帖子", item.title);
            assertEquals(2, item.imageUrls.size());
            assertTrue(item.imageUrls.get(0).endsWith("a.jpg"));
            assertTrue(item.imageUrls.get(1).endsWith("mosaic.jpg"));
            assertEquals(2, item.imageCandidates.size());
            assertEquals("https://pbs.twimg.com/media/a.jpg", item.coverUrl);
            assertTrue(item.author.contains("@photodemo"));
            assertTrue(!item.extra.has("download_referer"));
        } finally {
            server.close();
        }
    }

    @Test
    public void xgifAdapterFxTwitterTextOnlyPostFallsBackCorrectly() throws Exception {
        String payload = "{\"code\":200,\"tweet\":{\"text\":\"just setting up my twttr\","
                + "\"author\":{\"name\":\"jack\",\"screen_name\":\"jack\"}}}";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.startsWith("/tweet-result")) {
                return MockHttpServer.Response.of(403, "text/plain", "forbidden");
            }
            if (req.path.equals("/status/20")) {
                return MockHttpServer.Response.of(200, "application/json", payload);
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            XGifAdapter.Config cfg = new XGifAdapter.Config(
                    server.baseUrl() + "/tweet-result", server.baseUrl() + "/status",
                    "en", 5000);
            ContentItem item = XGifAdapter.extract("https://x.com/jack/status/20", cfg, null);
            assertEquals(ContentItem.KIND_TEXT, item.kind);
            assertEquals("just setting up my twttr", item.title);
            assertEquals("https://x.com/jack/status/20", item.sourceUrl);
            assertEquals("jack (@jack)", item.author);
        } finally {
            server.close();
        }
    }

    @Test
    public void xgifAdapterReportsRestrictionWhenBothEndpointsReturn403() throws Exception {
        MockHttpServer server = new MockHttpServer(req ->
                MockHttpServer.Response.of(403, "text/plain", "protected"));
        try {
            XGifAdapter.Config cfg = new XGifAdapter.Config(
                    server.baseUrl() + "/tweet-result", server.baseUrl() + "/status",
                    "zh-cn", 5000);
            try {
                XGifAdapter.extract("https://x.com/demo/status/42", cfg, null);
                fail("expected restriction error");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage().contains("403"));
                assertTrue(e.getMessage().contains("不绕过"));
            }
            assertEquals(2, server.requests().size());
        } finally {
            server.close();
        }
    }

    @Test
    public void downloaderRetriesWithoutRefererOn403() throws Exception {
        final byte[] body = "x-public-media-bytes-0123456789".getBytes(StandardCharsets.UTF_8);
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.header("referer") != null) {
                return MockHttpServer.Response.of(403, "text/plain", "hotlink forbidden");
            }
            return MockHttpServer.Response.ofBytes(200, "application/octet-stream", body);
        });
        File dir = Files.createTempDirectory("x403-download").toFile();
        File target = new File(dir, "video.mp4");
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("Referer", "https://x.com/");
            ResumableDownloader.Result result = ResumableDownloader.download(
                    java.util.Collections.singletonList(server.baseUrl() + "/media/video.mp4"),
                    target, headers, "Mozilla/5.0 test", null, null, 0, 0L, 4096L);
            assertTrue("应去掉 Referer 后下载成功: " + result.error, result.ok);
            assertEquals(body.length, target.length());
            String saved = new String(Files.readAllBytes(target.toPath()), StandardCharsets.UTF_8);
            assertEquals(new String(body, StandardCharsets.UTF_8), saved);
            assertNotNull(server.requests().get(0).header("referer"));
            MockHttpServer.Request last = server.requests().get(server.requests().size() - 1);
            assertNull("重试后不应再携带 Referer", last.header("referer"));
            assertTrue(server.requests().size() >= 3);
        } finally {
            server.close();
            new File(dir, "video.mp4").delete();
            dir.delete();
        }
    }
}
