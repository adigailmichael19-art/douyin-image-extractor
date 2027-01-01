package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/** 1.06：YouTube 公开视频提取（InnerTube 公开客户端、带音轨渐进 MP4、限制拒绝与队列/保存集成）。 */
public class YouTubeAdapterV106Test {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private static final String VIDEO_ID = "dQw4w9WgXcQ";

    private static String muxedFormat(int itag, String url, int height, int bitrate, String label) {
        return "{\"itag\":" + itag + ",\"url\":\"" + url + "\","
                + "\"mimeType\":\"video/mp4; codecs=\\\"avc1.64001F, mp4a.40.2\\\"\","
                + "\"width\":" + (height * 16 / 9) + ",\"height\":" + height + ","
                + "\"bitrate\":" + bitrate + ",\"qualityLabel\":\"" + label + "\","
                + "\"audioQuality\":\"AUDIO_QUALITY_MEDIUM\"}";
    }

    private static String okPayload(String format18Url, String format22Url) {
        return "{\"playabilityStatus\":{\"status\":\"OK\"},"
                + "\"videoDetails\":{\"videoId\":\"" + VIDEO_ID + "\","
                + "\"title\":\"测试 YouTube 视频\",\"author\":\"Demo Channel\","
                + "\"channelId\":\"UC_DEMO_123\",\"lengthSeconds\":\"213\","
                + "\"viewCount\":\"123456\","
                + "\"shortDescription\":\"这是视频简介第一行。\\n第二行。\","
                + "\"thumbnail\":{\"thumbnails\":["
                + "{\"url\":\"https://i.ytimg.com/vi/" + VIDEO_ID + "/default.jpg\",\"width\":120,\"height\":90},"
                + "{\"url\":\"https://i.ytimg.com/vi/" + VIDEO_ID + "/maxresdefault.jpg\",\"width\":1280,\"height\":720}"
                + "]}},"
                + "\"microformat\":{\"playerMicroformatRenderer\":{\"uploadDate\":\"2027-01-01T00:00:00-08:00\"}},"
                + "\"streamingData\":{\"formats\":["
                + muxedFormat(18, format18Url, 360, 500000, "360p") + ","
                + muxedFormat(22, format22Url, 720, 1500000, "720p") + ","
                + "{\"itag\":137,\"url\":\"https://rr1.googlevideo.com/videoplayback?itag=137\","
                + "\"mimeType\":\"video/mp4; codecs=\\\"avc1.640028\\\"\","
                + "\"width\":1920,\"height\":1080,\"bitrate\":4000000,\"qualityLabel\":\"1080p\"}"
                + "],\"adaptiveFormats\":["
                + "{\"itag\":140,\"url\":\"https://rr1.googlevideo.com/videoplayback?itag=140\","
                + "\"mimeType\":\"audio/mp4; codecs=\\\"mp4a.40.2\\\"\",\"bitrate\":128000,"
                + "\"qualityLabel\":\"medium\"}"
                + "]}}";
    }

    private static final String LOGIN_REQUIRED =
            "{\"playabilityStatus\":{\"status\":\"LOGIN_REQUIRED\",\"reason\":\"Sign in to confirm you’re not a bot\"}}";

    @Test
    public void detectsSupportedYoutubeUrlShapes() {
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://www.youtube.com/watch?v=" + VIDEO_ID));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://www.youtube.com/watch?list=PL123&v=" + VIDEO_ID + "&t=10s"));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://youtu.be/" + VIDEO_ID + "?si=share"));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://m.youtube.com/shorts/" + VIDEO_ID));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://www.youtube.com/live/" + VIDEO_ID + "?feature=share"));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://www.youtube-nocookie.com/embed/" + VIDEO_ID));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "https://music.youtube.com/watch?v=" + VIDEO_ID));
        assertEquals(VIDEO_ID, YouTubeAdapter.extractVideoId(
                "分享一段视频 https://youtu.be/" + VIDEO_ID + " 快来看"));
        assertEquals("", YouTubeAdapter.extractVideoId("https://www.youtube.com/@demo"));
        assertEquals("", YouTubeAdapter.extractVideoId("https://example.com/watch?v=" + VIDEO_ID));
        assertEquals("", YouTubeAdapter.extractVideoId(null));
        assertTrue(YouTubeAdapter.matches("https://youtu.be/" + VIDEO_ID));
        assertFalse(YouTubeAdapter.matches("https://www.youtube.com/"));
    }

    @Test
    public void parsesProgressiveMuxedMp4AndMetadata() throws Exception {
        List<MockHttpServer.Request> seen = new ArrayList<>();
        MockHttpServer server = new MockHttpServer(req -> {
            seen.add(req);
            if (req.path.startsWith("/youtubei/v1/player")) {
                return MockHttpServer.Response.of(200, "application/json",
                        okPayload("https://rr1.googlevideo.com/videoplayback?itag=18",
                                "https://rr1.googlevideo.com/videoplayback?itag=22"));
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch",
                    "test-android-key", "test-ios-key", 5000);
            List<String> logs = new ArrayList<>();
            ContentItem item = YouTubeAdapter.extract(
                    "https://youtu.be/" + VIDEO_ID + "?si=test", cfg, logs::add);
            assertEquals(ContentItem.PLATFORM_YOUTUBE, item.platform);
            assertEquals(ContentItem.KIND_VIDEO, item.kind);
            assertEquals(VIDEO_ID, item.id);
            assertEquals("测试 YouTube 视频", item.title);
            assertEquals("Demo Channel", item.author);
            assertEquals("UC_DEMO_123", item.authorId);
            assertEquals("https://www.youtube.com/watch?v=" + VIDEO_ID, item.sourceUrl);
            assertEquals("https://i.ytimg.com/vi/" + VIDEO_ID + "/maxresdefault.jpg", item.coverUrl);
            assertEquals(213_000L, item.durationMs);
            assertEquals(123456L, item.stats.optLong("view_count"));
            // 只选带音轨的 MP4：720p 优先于 360p，跳过无音轨的 1080p 视频流。
            assertEquals(2, item.videoUrls.size());
            assertTrue(item.videoUrls.get(0).endsWith("itag=22"));
            assertTrue(item.videoUrls.get(1).endsWith("itag=18"));
            assertEquals("720p", item.extra.optString("quality_label"));
            assertEquals(22, item.extra.optInt("format_itag"));
            assertEquals("YouTube", item.extra.optString("platform_name"));
            assertEquals("YouTube", item.extra.optString("site_name"));
            assertEquals("2027-01-01T00:00:00-08:00", item.extra.optString("published_at"));
            assertEquals(VIDEO_ID, item.extra.optString("video_id"));
            assertTrue(item.extra.optBoolean("youtube"));
            assertTrue(item.extra.optJSONArray("available_formats").length() >= 4);
            assertTrue(item.extra.optString("content_text").contains("视频简介第一行"));
            assertFalse("googlevideo 直链不应写 Referer", item.extra.has("download_referer"));
            assertEquals(1, seen.size());
            MockHttpServer.Request req = seen.get(0);
            assertEquals("POST", req.method);
            assertTrue(req.query.contains("key="));
            assertTrue(req.body.contains("\"videoId\":\"" + VIDEO_ID + "\""));
            assertTrue(req.body.contains("\"clientName\":\"ANDROID\""));
            assertEquals("3", req.header("x-youtube-client-name"));
            assertTrue(logs.toString().contains("YouTube 解析成功"));
        } finally {
            server.close();
        }
    }

    @Test
    public void fallsBackToIosClientWhenAndroidRequiresLogin() throws Exception {
        List<MockHttpServer.Request> seen = new ArrayList<>();
        MockHttpServer server = new MockHttpServer(req -> {
            seen.add(req);
            if (req.body.contains("\"clientName\":\"ANDROID\"")) {
                return MockHttpServer.Response.of(200, "application/json", LOGIN_REQUIRED);
            }
            if (req.body.contains("\"clientName\":\"IOS\"")) {
                return MockHttpServer.Response.of(200, "application/json",
                        okPayload("https://rr1.googlevideo.com/videoplayback?itag=18",
                                "https://rr1.googlevideo.com/videoplayback?itag=22"));
            }
            return MockHttpServer.Response.of(400, "text/plain", "bad");
        });
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch",
                    "test-android-key", "test-ios-key", 5000);
            ContentItem item = YouTubeAdapter.extract(
                    "https://www.youtube.com/watch?v=" + VIDEO_ID, cfg, null);
            assertEquals("测试 YouTube 视频", item.title);
            assertEquals(2, seen.size());
            assertTrue(seen.get(0).body.contains("\"clientName\":\"ANDROID\""));
            assertTrue(seen.get(1).body.contains("\"clientName\":\"IOS\""));
            assertEquals("5", seen.get(1).header("x-youtube-client-name"));
        } finally {
            server.close();
        }
    }

    @Test
    public void rejectsLoginRequiredWithoutBypassing() throws Exception {
        MockHttpServer server = new MockHttpServer(req ->
                MockHttpServer.Response.of(200, "application/json", LOGIN_REQUIRED));
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch",
                    "test-android-key", "test-ios-key", 5000);
            try {
                YouTubeAdapter.extract("https://youtu.be/" + VIDEO_ID, cfg, null);
                fail("登录限制视频应直接报错");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("登录"));
                assertTrue(e.getMessage(), e.getMessage().contains("不绕过"));
                assertTrue(e.getMessage(), e.getMessage().contains("版权"));
            }
            assertEquals("两个公开客户端失败后仍尝试公开页面并如实报错", 3, server.requests().size());
            assertEquals("/watch", server.requests().get(2).path);
        } finally {
            server.close();
        }
    }

    @Test
    public void rejectsDrmProtectedStream() throws Exception {
        String drmPayload = "{\"playabilityStatus\":{\"status\":\"OK\"},"
                + "\"videoDetails\":{\"videoId\":\"" + VIDEO_ID + "\",\"title\":\"DRM 视频\","
                + "\"author\":\"Studio\",\"lengthSeconds\":\"60\"},"
                + "\"streamingData\":{\"formats\":[{\"itag\":22,"
                + "\"url\":\"https://rr1.googlevideo.com/videoplayback?itag=22\","
                + "\"mimeType\":\"video/mp4; codecs=\\\"avc1.64001F, mp4a.40.2\\\"\","
                + "\"height\":720,\"qualityLabel\":\"720p\",\"audioQuality\":\"AUDIO_QUALITY_MEDIUM\","
                + "\"drmInfos\":[{\"drmSystem\":\"Widevine\",\"robustness\":\"SW_SECURE_CRYPTO\"}]}]}}";
        MockHttpServer server = new MockHttpServer(req ->
                MockHttpServer.Response.of(200, "application/json", drmPayload));
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch",
                    "test-android-key", "test-ios-key", 5000);
            try {
                YouTubeAdapter.extract("https://youtu.be/" + VIDEO_ID, cfg, null);
                fail("DRM 视频应拒绝");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("DRM"));
                assertTrue(e.getMessage(), e.getMessage().contains("不绕过"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void rejectsSignatureCipherOnlyStreams() throws Exception {
        String cipherPayload = "{\"playabilityStatus\":{\"status\":\"OK\"},"
                + "\"videoDetails\":{\"videoId\":\"" + VIDEO_ID + "\",\"title\":\"签名流\","
                + "\"author\":\"Creator\",\"lengthSeconds\":\"60\"},"
                + "\"streamingData\":{\"formats\":[{\"itag\":22,"
                + "\"signatureCipher\":\"s=abc&sp=sig&url=https%3A%2F%2Frr1.googlevideo.com%2Fvideoplayback\","
                + "\"mimeType\":\"video/mp4; codecs=\\\"avc1.64001F, mp4a.40.2\\\"\","
                + "\"height\":720,\"qualityLabel\":\"720p\",\"audioQuality\":\"AUDIO_QUALITY_MEDIUM\"}]}}";
        MockHttpServer server = new MockHttpServer(req ->
                MockHttpServer.Response.of(200, "application/json", cipherPayload));
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch",
                    "test-android-key", "test-ios-key", 5000);
            try {
                YouTubeAdapter.extract("https://youtu.be/" + VIDEO_ID, cfg, null);
                fail("仅签名流应报错而不是伪造可用性");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("签名"));
                assertTrue(e.getMessage(), e.getMessage().contains("不绕过"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void queueDeduplicatesSameYoutubeVideoAcrossUrlForms() {
        TaskQueue queue = new TaskQueue();
        TaskQueue.Entry first = queue.addLink(
                "https://www.youtube.com/watch?v=" + VIDEO_ID + "&t=5s", "youtube");
        assertNotNull(first);
        assertEquals("youtube:" + VIDEO_ID, first.key);
        assertEquals(VIDEO_ID, first.id);
        assertEquals(ContentItem.KIND_VIDEO, first.kind);
        assertNull("同一视频的 youtu.be 短链应判重",
                queue.addLink("https://youtu.be/" + VIDEO_ID + "?si=dup", "youtube"));
        TaskQueue.Entry second = queue.addLink(
                "https://www.youtube.com/shorts/abcdefghijk", "youtube");
        assertNotNull(second);
        assertEquals("youtube:abcdefghijk", second.key);
        assertEquals(2, queue.snapshot().size());
    }

    @Test
    public void contentSaverWritesYoutubeVideoAndFormattedTxt() throws Exception {
        byte[] media = new byte[4096];
        for (int i = 0; i < media.length; i++) media[i] = (byte) (i % 251);
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.equals("/watch")) {
                String host = req.header("host");
                String base = "http://" + host;
                String html = "<html><head><title>YouTube</title></head><body><script>"
                        + "var ytInitialPlayerResponse = "
                        + okPayload(base + "/videoplayback?itag=18", base + "/videoplayback?itag=22")
                        + ";var ytInitialData = {};</script></body></html>";
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
            }
            if (req.path.equals("/videoplayback")) {
                MockHttpServer.Response resp = MockHttpServer.Response.ofBytes(
                        200, "video/mp4", media);
                resp.header("Accept-Ranges", "bytes");
                return resp;
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch", 5000);
            ContentItem item = YouTubeAdapter.extract(
                    "https://www.youtube.com/watch?v=" + VIDEO_ID, cfg, null);
            assertEquals("默认配置不携带 API Key，直接解析公开 watch 页面",
                    0, server.count("POST", "/youtubei/v1/player"));
            File root = folder.newFolder("youtube-out");
            List<String> logs = new ArrayList<>();
            ContentSaver.SaveResult saved = ContentSaver.save(item, root, logs::add,
                    true, true, false, null, 2, null);
            assertEquals("", saved.error);
            assertEquals(1, saved.ok);
            assertNotNull(saved.saveDir);
            File video = new File(saved.saveDir, "video.mp4");
            assertTrue(video.isFile());
            assertEquals(media.length, video.length());
            assertNotNull(saved.textFile);
            String txt = new String(Files.readAllBytes(saved.textFile.toPath()),
                    StandardCharsets.UTF_8);
            assertTrue(txt, txt.contains("标题：测试 YouTube 视频"));
            assertTrue(txt, txt.contains("作者：Demo Channel"));
            assertTrue(txt, txt.contains("平台：YouTube"));
            assertTrue(txt, txt.contains("链接：https://www.youtube.com/watch?v=" + VIDEO_ID));
            assertTrue(txt, txt.contains("【正文】"));
            assertTrue(txt, txt.contains("这是视频简介第一行。"));
            String info = new String(Files.readAllBytes(
                    new File(saved.saveDir, "info.json").toPath()), StandardCharsets.UTF_8);
            assertTrue(info.contains("\"platform\":\"youtube\""));
            assertTrue(info.contains("\"youtube\":true"));
            assertTrue(info.contains("\"video_id\":\"" + VIDEO_ID + "\""));
        } finally {
            server.close();
        }
    }

    @Test
    public void parsesPublicWatchPageByDefaultWithoutAnyApiKeyInSource() throws Exception {
        List<MockHttpServer.Request> seen = new ArrayList<>();
        MockHttpServer server = new MockHttpServer(req -> {
            seen.add(req);
            if (req.path.equals("/watch")) {
                String html = "<html><body><script nonce=\"x\">"
                        + "var ytInitialPlayerResponse = "
                        + okPayload("https://rr1.googlevideo.com/videoplayback?itag=18",
                                "https://rr1.googlevideo.com/videoplayback?itag=22")
                        + ";\nvar meta = {\"name\":\"};\"};</script></body></html>";
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            YouTubeAdapter.Config defaults = new YouTubeAdapter.Config();
            assertTrue("项目不得硬编码 API Key", defaults.androidApiKey.isEmpty());
            assertTrue("项目不得硬编码 API Key", defaults.iosApiKey.isEmpty());
            File source = new File("src/main/java/com/douyin/extractor/YouTubeAdapter.java");
            String code = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
            assertFalse("源码不应包含 Google API Key 字面量", code.contains("AIzaSy"));

            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch", 5000);
            List<String> logs = new ArrayList<>();
            ContentItem item = YouTubeAdapter.extract(
                    "https://www.youtube.com/watch?v=" + VIDEO_ID, cfg, logs::add);
            assertEquals("测试 YouTube 视频", item.title);
            assertEquals(2, item.videoUrls.size());
            assertTrue(item.videoUrls.get(0).endsWith("itag=22"));
            assertEquals(1, seen.size());
            assertEquals("GET", seen.get(0).method);
            assertEquals("/watch", seen.get(0).path);
            assertTrue(seen.get(0).query.contains("v=" + VIDEO_ID));
            assertTrue(logs.toString().contains("不携带 API Key"));
        } finally {
            server.close();
        }
    }

    @Test
    public void rejectsPublicWatchPageWithoutEmbeddedVideoData() throws Exception {
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.equals("/watch")) {
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                        "<html><body><h1>Before you continue to YouTube</h1>"
                                + "<p>登录或同意条款后才可播放</p></body></html>");
            }
            return MockHttpServer.Response.of(404, "text/plain", "no");
        });
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch", 5000);
            try {
                YouTubeAdapter.extract("https://youtu.be/" + VIDEO_ID, cfg, null);
                fail("无视频数据的页面应报错");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("未在公开页面中找到视频数据"));
                assertTrue(e.getMessage(), e.getMessage().contains("不绕过"));
            }
            assertEquals(1, server.requests().size());
        } finally {
            server.close();
        }
    }
}
