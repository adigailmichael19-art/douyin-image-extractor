package com.douyin.extractor;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 1.061 提取质量回归：真实网页快照语料（6 篇，2027-01-02 抓取）对比 1.06 行为，
 * 覆盖元数据完整率、正文去噪、标题/署名/日期、srcset、TXT 结构化字段、错误页拦截、
 * 以及 YouTube microformat 兜底解析。
 */
public class ExtractionQualityV1061Test {

    private static final Map<String, String> CORPUS_PATHS = new LinkedHashMap<>();
    private static final Map<String, String> KEY_PHRASES = new LinkedHashMap<>();

    static {
        CORPUS_PATHS.put("/blog/2026/12/weekly-issue-425.html", "ruan_425.html");
        CORPUS_PATHS.put("/blog/2026/12/weekly-issue-424.html", "ruan_424.html");
        CORPUS_PATHS.put("/newsDetail_forward_34829481", "paper_34829481.html");
        CORPUS_PATHS.put("/newsDetail_forward_34833906", "paper_34833906.html");
        CORPUS_PATHS.put("/ai-and-ml/generative-ai/how-ai-code-generation-works/", "gh_ai_code.html");
        CORPUS_PATHS.put("/ai-and-ml/llms/unlocking-the-power-of-unstructured-data-with-rag/", "gh_rag.html");

        KEY_PHRASES.put("ruan_425.html", "Mathocalypse|黎曼猜想|《错过的乐趣》|Hacker News");
        KEY_PHRASES.put("ruan_424.html", "Awesome 仓库已经不重要了|AI 取代了查阅功能|个人的知识笔记|方舟子");
        KEY_PHRASES.put("paper_34833906.html", "朱瞻基|南京城墙博物馆|治平之外|萱草双犬图页");
        KEY_PHRASES.put("paper_34829481.html", "中信证券|中金公司|浙商证券|结构性机会");
        KEY_PHRASES.put("gh_rag.html", "retrieval-augmented generation|GitHub Copilot Enterprise|A RAG reading list|Pam Moriarty");
        KEY_PHRASES.put("gh_ai_code.html", "AI code generation|GitHub Copilot|Albert Ziegler|duplicate detection filter");
    }

    private static MockHttpServer corpusServer() throws Exception {
        return new MockHttpServer(req -> {
            String file = CORPUS_PATHS.get(req.path);
            if (file == null) {
                return MockHttpServer.Response.of(404, "text/plain", "not found");
            }
            File snapshot = new File("src/test/resources/quality1061/" + file);
            if (!snapshot.isFile()) {
                return MockHttpServer.Response.of(404, "text/plain", "missing snapshot");
            }
            return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                    new String(Files.readAllBytes(snapshot.toPath()), StandardCharsets.UTF_8));
        });
    }

    private static ContentItem extractCorpus(MockHttpServer server, String path) throws Exception {
        return GenericWebAdapter.extract(server.baseUrl() + path, null);
    }

    private static String normalizeKey(String value) {
        return value == null ? "" : value.replaceAll(
                "[\\s\\p{Punct}，。！？：；、“”‘’（）《》【】—…·|\\\\-]+", "")
                .toLowerCase(Locale.ROOT);
    }

    private static boolean isNoiseLine(String line, String title) {
        String t = line.trim();
        if (t.isEmpty()) {
            return false;
        }
        if (normalizeKey(t).equals(normalizeKey(title))) {
            return true;
        }
        if (t.matches("^(•|登录|• \\+1|\\+1|注册|分享|评论)$")) {
            return true;
        }
        if (t.matches("^(作者|日期|发布时间)\\s*[:：].*")) {
            return true;
        }
        return t.matches("^(文档信息|版权声明.*|• 版权声明.*|• 发表日期.*|往年回顾|往期回顾|相关阅读|"
                + "推荐阅读|（完）|报料热线.*|• 报料热线.*|• 报料邮箱.*|新闻报料|沪ICP备.*|"
                + "沪公网安备.*|互联网新闻信息服务许可证.*|增值电信业务经营许可证.*|©.*|"
                + "Register now.*|• 澎湃新闻.*|• 派生万物.*|• IP SHANGHAI|• SIXTH TONE|"
                + "iPad版|Android版|iPhone版|扫码下载.*|.*（#\\d{3}）)$");
    }

    private static int noiseLineCount(String body, String title) {
        int count = 0;
        for (String line : body.split("\n")) {
            if (isNoiseLine(line, title)) {
                count++;
            }
        }
        return count;
    }

    private static int txtFieldCount(String txt) {
        String header = txt.split("─")[0];
        Map<String, String> fields = new LinkedHashMap<>();
        for (String line : header.split("\n")) {
            int idx = line.indexOf('：');
            if (idx > 0) {
                fields.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
            }
        }
        int filled = 0;
        for (String field : new String[]{"标题", "作者", "平台", "站点", "链接", "发布时间", "字数", "生成时间"}) {
            String value = fields.get(field);
            if (value != null && !value.isEmpty() && !"未提供".equals(value)) {
                filled++;
            }
        }
        return filled;
    }

    @Test
    public void realCorpusMetadataCompletenessAndNoiseCleanup() throws Exception {
        MockHttpServer server = corpusServer();
        try {
            int metadataFilled = 0;
            int metadataTotal = 0;
            int txtFieldsFilled = 0;
            int txtFieldsTotal = 0;
            int totalNoise = 0;
            int keyPhraseHits = 0;
            int keyPhraseTotal = 0;
            int totalBodyChars = 0;
            for (Map.Entry<String, String> entry : CORPUS_PATHS.entrySet()) {
                String path = entry.getKey();
                String file = entry.getValue();
                ContentItem item = extractCorpus(server, path);

                // 元数据 6 项：标题 / 作者 / 发布时间 / 摘要 / 站点 / 封面
                String[] values = {item.title, item.author, item.extra.optString("published_at"),
                        item.extra.optString("description"), item.extra.optString("site_name"),
                        item.coverUrl};
                for (String value : values) {
                    metadataTotal++;
                    if (value != null && !value.trim().isEmpty()) {
                        metadataFilled++;
                    }
                }
                String body = item.extra.optString("content_text");
                assertTrue(file + " 正文过短: " + body.length(), body.length() > 800);
                totalBodyChars += body.length();
                int noise = noiseLineCount(body, item.title);
                totalNoise += noise;
                assertEquals(file + " 仍含模板噪声", 0, noise);
                assertFalse(file + " 正文首行重复标题: " + body.substring(0, Math.min(60, body.length())),
                        normalizeKey(body.split("\n")[0]).equals(normalizeKey(item.title)));

                for (String phrase : KEY_PHRASES.get(file).split("\\|")) {
                    keyPhraseTotal++;
                    if (body.contains(phrase)) {
                        keyPhraseHits++;
                    }
                }

                String txt = DocumentFormatter.formatContent(item, 1735700000000L);
                int txtFields = txtFieldCount(txt);
                txtFieldsFilled += txtFields;
                txtFieldsTotal += 8;
                assertEquals(file + " TXT 结构化字段不完整", 8, txtFields);
                assertTrue(file + " 缺少发布时间行", txt.contains("发布时间："));
                assertFalse(file + " 作者未填充", item.author.isEmpty());

                if ("ruan_425.html".equals(file)) {
                    assertEquals("科技爱好者周刊（第 425 期）：数学末日", item.title);
                    assertEquals("阮一峰", item.author);
                    assertTrue(item.extra.optString("published_at"), item.extra.optString("published_at").startsWith("2026-12-25"));
                    assertTrue(item.extra.optString("description").startsWith("这里记录每周值得分享的科技内容"));
                    assertTrue(txt.contains("发布时间：2026-12-25"));
                    assertFalse(body.contains("往年回顾"));
                    assertFalse(body.contains("文档信息"));
                    assertFalse(body.contains("作者："));
                    assertFalse(body.contains("日期："));
                }
                if ("paper_34833906.html".equals(file)) {
                    assertTrue(body.startsWith("2026年的年末"));
                    assertTrue(body.endsWith("（本文部分内容据南京城墙博物馆）"));
                    assertFalse(body.contains("登录"));
                    assertFalse(body.contains("扫码下载"));
                    assertFalse(body.contains("澎湃新闻微博"));
                    assertFalse(body.contains("沪ICP备"));
                }
                if ("gh_rag.html".equals(file)) {
                    assertTrue(body.endsWith("• How GitHub Copilot is getting better at understanding your code"));
                    assertTrue(item.coverUrl.startsWith("https://"));
                }
            }
            assertEquals("真实语料元数据完整率", 36, metadataFilled);
            assertEquals(36, metadataTotal);
            assertEquals("真实语料 TXT 结构化字段完整率", 48, txtFieldsFilled);
            assertEquals(48, txtFieldsTotal);
            assertEquals("真实语料模板噪声行应清零", 0, totalNoise);
            assertEquals("真实语料关键内容保留率", 24, keyPhraseHits);
            assertEquals(24, keyPhraseTotal);
            assertTrue("去噪后总正文长度应保持在原语料约 95% 以上: " + totalBodyChars,
                    totalBodyChars > 46000 && totalBodyChars < 49000);
        } finally {
            server.close();
        }
    }

    @Test
    public void imageSourcePrefersLargestSrcsetAndLazyOriginal() throws Exception {
        String html = "<!doctype html><html><head><title>图片选择测试</title>"
                + "<meta property=\"og:title\" content=\"图片选择测试\"><meta name=\"author\" content=\"测试者\">"
                + "</head><body><article><h1>图片选择测试</h1>"
                + "<p>第一段用于验证正文容器评分和图片选择逻辑是否稳定，包含足够多的中文正文文字，确保文章内容被视为实质性正文。</p>"
                + "<p>第二段继续补充正文，验证 srcset 多候选图片会优先选择最大宽度，而不是第一个最小图或占位图。</p>"
                + "<img src=\"/placeholder.jpg\" data-src=\"/lazy-big.jpg\" "
                + "srcset=\"/small.jpg 320w, /large.jpg 1280w\" width=\"800\" height=\"600\">"
                + "<img src=\"data:image/gif;base64,R0lGODlhAQABAIAAAAAAAP///yH5BAEAAAAALAAAAAABAAEAAAIBRAA7\" "
                + "data-src=\"/lazy-only.jpg\" width=\"800\" height=\"600\">"
                + "<img src=\"/logo.png\" class=\"logo\" width=\"32\" height=\"32\">"
                + "</article></body></html>";
        MockHttpServer server = new MockHttpServer(req ->
                MockHttpServer.Response.of(200, "text/html; charset=utf-8", html));
        try {
            ContentItem item = GenericWebAdapter.extract(server.baseUrl() + "/img-test", null);
            assertTrue(item.imageUrls.toString(), item.imageUrls.get(0).endsWith("/large.jpg"));
            assertTrue(item.imageUrls.toString().contains("/lazy-only.jpg"));
            assertEquals(item.imageUrls.get(0), item.coverUrl);
            assertEquals(2, item.imageCandidates.size());
            assertFalse(item.imageUrls.toString().contains("logo"));
            assertFalse(item.imageUrls.toString().contains("placeholder"));
        } finally {
            server.close();
        }
    }

    @Test
    public void documentFormatterWritesStructuredMetadata() throws Exception {
        ContentItem item = new ContentItem();
        item.platform = ContentItem.PLATFORM_YOUTUBE;
        item.kind = ContentItem.KIND_VIDEO;
        item.title = "结构化元数据测试";
        item.author = "测试频道";
        item.authorId = "UC_TEST_123";
        item.sourceUrl = "https://www.youtube.com/watch?v=test1234567";
        item.durationMs = 3_723_000L;
        item.extra.put("published_at", "2027-01-01T00:00:00-08:00");
        item.extra.put("quality_label", "1080p");
        item.extra.put("content_text", "这是视频简介，用于验证 TXT 头部结构化元数据输出。");
        item.stats.put("view_count", 1_234_567L);
        String txt = DocumentFormatter.formatContent(item, 1735700000000L);
        assertTrue(txt, txt.contains("作者ID：UC_TEST_123"));
        assertTrue(txt, txt.contains("发布时间：2027-01-01"));
        assertTrue(txt, txt.contains("时长：1:02:03"));
        assertTrue(txt, txt.contains("清晰度：1080p"));
        assertTrue(txt, txt.contains("播放量：1,234,567"));
        assertEquals("2026-12-25", DocumentFormatter.formatPublishedDate("2026年12月25日"));
        assertEquals("2024-06-13", DocumentFormatter.formatPublishedDate("2024-06-13T16:00:28.000Z"));
        item.durationMs = 75_000L;
        assertEquals("1:15", DocumentFormatter.formatDurationDisplay(item, item.extra));
        assertEquals("", DocumentFormatter.formatDurationDisplay(new ContentItem(), new JSONObject()));
    }

    @Test
    public void resumableDownloaderRejectsErrorPayloadsAndFallsBackToValidCandidate() throws Exception {
        File tempDir = Files.createTempDirectory("omni-quality-errorpage").toFile();
        try {
            assertTrue(ResumableDownloader.looksLikeErrorPayload(writeTemp(tempDir, "html.bin",
                    "<!DOCTYPE html><html><head><title>403 Forbidden</title></head><body>"
                            + "Access denied by edge security policy" + repeat('x', 1200) + "</body></html>")));
            assertTrue(ResumableDownloader.looksLikeErrorPayload(writeTemp(tempDir, "json.bin",
                    "{\"error\":{\"code\":403,\"message\":\"Forbidden\"}}")));
            assertTrue(ResumableDownloader.looksLikeErrorPayload(writeTemp(tempDir, "xml.bin",
                    "<?xml version=\"1.0\"?><Error><Code>AccessDenied</Code></Error>")));
            assertTrue(ResumableDownloader.looksLikeErrorPayload(writeTemp(tempDir, "text.bin",
                    "Access Denied: request blocked by WAF")));

            byte[] good = new byte[4096];
            for (int i = 0; i < good.length; i++) good[i] = (byte) ((i * 31 + 7) % 251);
            assertFalse(ResumableDownloader.looksLikeErrorPayload(writeTemp(tempDir, "good.bin", good)));
            String badHtml = "<!DOCTYPE html><html><head><title>403</title></head><body>"
                    + repeat('x', 2048) + "</body></html>";
            MockHttpServer server = new MockHttpServer(req -> {
                if (req.path.equals("/bad.mp4")) {
                    return MockHttpServer.Response.of(200, "text/html; charset=utf-8", badHtml);
                }
                if (req.path.equals("/good.mp4")) {
                    return MockHttpServer.Response.ofBytes(200, "video/mp4", good);
                }
                return MockHttpServer.Response.of(404, "text/plain", "no");
            });
            try {
                File target = new File(tempDir, "video.mp4");
                ResumableDownloader.Result result = ResumableDownloader.download(
                        Arrays.asList(server.baseUrl() + "/bad.mp4", server.baseUrl() + "/good.mp4"),
                        target, null, "UA", null, null, 0, 1024L, 256L * 1024L, true);
                assertTrue("错误页应被跳过并回退到有效候选: " + result.error, result.ok);
                assertEquals("", result.error);
                assertArrayEquals(good, Files.readAllBytes(target.toPath()));
                assertEquals(1, server.count("GET", "/bad.mp4") >= 1 ? 1 : 0);
                assertTrue(server.count("GET", "/good.mp4") >= 1);

                File badOnlyTarget = new File(tempDir, "bad-only.mp4");
                ResumableDownloader.Result badOnly = ResumableDownloader.download(
                        Arrays.asList(server.baseUrl() + "/bad.mp4"), badOnlyTarget,
                        null, "UA", null, null, 0, 1024L, 256L * 1024L, true);
                assertFalse(badOnly.ok);
                assertTrue(badOnly.error, badOnly.error.contains("不是有效媒体文件"));
                assertFalse(badOnlyTarget.exists());

                // 旧签名保持向后兼容（非媒体校验路径）。
                File legacyTarget = new File(tempDir, "legacy.mp4");
                ResumableDownloader.Result legacy = ResumableDownloader.download(
                        Arrays.asList(server.baseUrl() + "/bad.mp4"), legacyTarget,
                        null, "UA", null, null, 0, 1024L, 256L * 1024L);
                assertTrue(legacy.ok);
            } finally {
                server.close();
            }
        } finally {
            deleteTree(tempDir);
        }
    }

    @Test
    public void contentSaverRejectsErrorPageSavedAsVideo() throws Exception {
        String badHtml = "<!DOCTYPE html><html><head><title>Video Unavailable</title></head><body>"
                + repeat('x', 2048) + "</body></html>";
        MockHttpServer server = new MockHttpServer(req ->
                MockHttpServer.Response.of(200, "text/html; charset=utf-8", badHtml));
        File root = Files.createTempDirectory("omni-quality-saver").toFile();
        try {
            ContentItem item = new ContentItem();
            item.id = "errpage001";
            item.platform = ContentItem.PLATFORM_GENERIC;
            item.kind = ContentItem.KIND_VIDEO;
            item.title = "错误页保存拦截测试";
            item.author = "测试者";
            item.sourceUrl = server.baseUrl() + "/video.mp4";
            item.videoUrls.add(server.baseUrl() + "/video.mp4");
            item.extra.put("content_text", "视频简介占位文本，验证错误页不会被保存为 video.mp4。");
            List<String> logs = new ArrayList<>();
            ContentSaver.SaveResult saved = ContentSaver.save(item, root, logs::add,
                    false, true, false, null, 1, null);
            assertEquals(0, saved.ok);
            assertTrue(saved.videoFiles.isEmpty());
            assertEquals("全部媒体下载失败", saved.error);
            assertFalse(new File(saved.saveDir, "video.mp4").exists());
            assertTrue(logs.toString(), logs.toString().contains("不是有效媒体文件"));
        } finally {
            server.close();
            deleteTree(root);
        }
    }

    @Test
    public void youtubeMicroformatFallbackFeedsUnifiedTxtMetadata() throws Exception {
        String videoId = "dQw4w9WgXcQ";
        MockHttpServer server = new MockHttpServer(req -> {
            if (!"/watch".equals(req.path)) {
                return MockHttpServer.Response.of(404, "text/plain", "no");
            }
            String base = "http://" + req.header("host");
            try {
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                        buildMicroformatWatchHtml(base));
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        });
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch", 5000);
            ContentItem item = YouTubeAdapter.extract(
                    "https://www.youtube.com/watch?v=" + videoId, cfg, null);
            assertNotNull(item);
            assertEquals("微格式兜底视频", item.title);
            assertEquals("兜底频道", item.author);
            assertEquals("UC_FALLBACK", item.authorId);
            assertEquals(3_723_000L, item.durationMs);
            assertEquals(1_234_567L, item.stats.optLong("view_count"));
            assertEquals("2027-01-01T00:00:00-08:00", item.extra.optString("published_at"));
            assertEquals("microformat", item.extra.optString("metadata_source"));
            assertEquals("Education", item.extra.optString("category"));
            assertEquals("https://www.youtube.com/@fallback", item.extra.optString("channel_url"));
            assertTrue(item.extra.optString("content_text").contains("这是 microformat 简介"));
            assertTrue(item.coverUrl.contains("i.ytimg.com/vi/" + videoId + "/hqdefault.jpg"));
            assertEquals(1, item.videoUrls.size());
            assertTrue(item.videoUrls.get(0).endsWith("/videoplayback?itag=22"));

            String txt = DocumentFormatter.formatContent(item, 1735700000000L);
            assertTrue(txt, txt.contains("作者ID：UC_FALLBACK"));
            assertTrue(txt, txt.contains("发布时间：2027-01-01"));
            assertTrue(txt, txt.contains("时长：1:02:03"));
            assertTrue(txt, txt.contains("清晰度：720p"));
            assertTrue(txt, txt.contains("播放量：1,234,567"));
        } finally {
            server.close();
        }
    }

    @Test
    public void youtubeMicroformatLiveStreamIsStillRejected() throws Exception {
        String videoId = "dQw4w9WgXcQ";
        MockHttpServer server = new MockHttpServer(req -> {
            if (!"/watch".equals(req.path)) {
                return MockHttpServer.Response.of(404, "text/plain", "no");
            }
            try {
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                        buildLiveMicroformatWatchHtml());
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        });
        try {
            YouTubeAdapter.Config cfg = new YouTubeAdapter.Config(
                    server.baseUrl() + "/youtubei/v1/player", server.baseUrl() + "/watch", 5000);
            try {
                YouTubeAdapter.extract("https://www.youtube.com/watch?v=" + videoId, cfg, null);
                fail("进行中的直播应继续拒绝");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage(), e.getMessage().contains("直播"));
            }
        } finally {
            server.close();
        }
    }

    private static String buildMicroformatWatchHtml(String base) throws Exception {
        JSONObject root = new JSONObject();
        root.put("playabilityStatus", new JSONObject().put("status", "OK"));
        JSONObject playerMicro = new JSONObject();
        playerMicro.put("title", new JSONObject().put("simpleText", "微格式兜底视频"));
        playerMicro.put("description", new JSONObject().put("simpleText", "这是 microformat 简介。\n第二行。"));
        playerMicro.put("ownerChannelName", "兜底频道");
        playerMicro.put("externalChannelId", "UC_FALLBACK");
        playerMicro.put("lengthSeconds", "3723");
        playerMicro.put("viewCount", "1234567");
        playerMicro.put("uploadDate", "2027-01-01T00:00:00-08:00");
        playerMicro.put("category", "Education");
        playerMicro.put("ownerProfileUrl", "http://www.youtube.com/@fallback");
        root.put("microformat", new JSONObject().put("playerMicroformatRenderer", playerMicro));
        JSONObject format = new JSONObject();
        format.put("itag", 22);
        format.put("url", base + "/videoplayback?itag=22");
        format.put("mimeType", "video/mp4; codecs=\"avc1.64001F, mp4a.40.2\"");
        format.put("width", 1280);
        format.put("height", 720);
        format.put("qualityLabel", "720p");
        format.put("bitrate", 1500000);
        format.put("audioQuality", "AUDIO_QUALITY_MEDIUM");
        root.put("streamingData", new JSONObject().put("formats", new JSONArray().put(format)));
        return "<html><head><title>YouTube</title></head><body><script>"
                + "var ytInitialPlayerResponse = " + root + ";var ytInitialData = {};</script></body></html>";
    }

    private static String buildLiveMicroformatWatchHtml() throws Exception {
        JSONObject root = new JSONObject();
        root.put("playabilityStatus", new JSONObject().put("status", "OK"));
        JSONObject playerMicro = new JSONObject();
        playerMicro.put("title", new JSONObject().put("simpleText", "直播中"));
        playerMicro.put("ownerChannelName", "直播频道");
        playerMicro.put("liveBroadcastDetails", new JSONObject().put("isLiveNow", true));
        root.put("microformat", new JSONObject().put("playerMicroformatRenderer", playerMicro));
        return "<html><body><script>var ytInitialPlayerResponse = " + root
                + ";</script></body></html>";
    }

    private static File writeTemp(File dir, String name, String content) throws Exception {
        return writeTemp(dir, name, content.getBytes(StandardCharsets.UTF_8));
    }

    private static File writeTemp(File dir, String name, byte[] data) throws Exception {
        File file = new File(dir, name);
        Files.write(file.toPath(), data);
        return file;
    }

    private static String repeat(char c, int count) {
        char[] chars = new char[count];
        Arrays.fill(chars, c);
        return new String(chars);
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) return;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) deleteTree(child);
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }
}
