package com.douyin.extractor;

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
import java.util.Collections;
import java.util.List;

/** 1.063：评论区可见性修复、短链/Reddit/JSON-LD 抓取、分析增强与独立文字分析大模型契约。 */
public class V1063CommentAnalysisTest {

    private static CommentItem comment(String id, String author, String text, int likes) {
        CommentItem item = new CommentItem();
        item.id = id;
        item.author = author;
        item.text = text;
        item.likes = likes;
        item.timeSeconds = 1700000000L;
        return item;
    }

    private static String biliReply(long rpid, String author, String message, int like, int rcount, String nested) {
        return "{\"rpid\":" + rpid + ",\"like\":" + like + ",\"ctime\":1700000000,\"rcount\":" + rcount
                + ",\"member\":{\"uname\":\"" + author + "\"},\"content\":{\"message\":\"" + message + "\"}"
                + (nested == null ? "" : ",\"replies\":[" + nested + "]") + "}";
    }

    @Test
    public void commentUiMakesInputAndReportTextExplicitlyVisible() throws Exception {
        File source = new File("src/main/java/com/douyin/extractor/CommentAnalysisActivity.java");
        String code = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
        // 输入框与报告区都必须显式设置深色文字与可见提示色（修复输入链接后看不到文字）。
        assertTrue(code.contains("input.setTextColor(COLOR_INK)"));
        assertTrue(code.contains("input.setHintTextColor(COLOR_HINT)"));
        assertTrue(code.contains("reportView.setTextColor(COLOR_INK)"));
        assertTrue(code.contains("reportView.setHintTextColor(COLOR_HINT)"));
        assertTrue(code.contains("private static final int COLOR_INK = 0xFF0F172A"));
        // 抓取过程与失败结果都要在大报告区可见，并自动滚动到报告区、隐藏键盘。
        assertTrue(code.contains("buildFailureGuide"));
        assertTrue(code.contains("reportView.setText(buildFailureGuide(message))"));
        assertTrue(code.contains("hideKeyboard()"));
        assertTrue(code.contains("scrollToReport()"));
        assertTrue(code.contains("pasteFromClipboard()"));
        assertTrue(code.contains("copyReport()"));
        assertTrue(code.contains("exportAiData()"));
        assertTrue(code.contains("导出 AI 数据"));
        assertTrue(code.contains("TextAnalysisEngine.run(result, analysis"));
        assertTrue(code.contains("TextAnalysisEngine.engineDescription()"));
    }

    @Test
    public void urlExtractionAndShortLinkResolution() throws Exception {
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD",
                CommentFetcher.extractFirstUrl("分享视频 https://www.bilibili.com/video/BV1xx411c7mD，快看"));
        assertEquals("https://b23.tv/abc", CommentFetcher.extractFirstUrl("复制打开 https://b23.tv/abc."));
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.equals("/b23")) {
                return MockHttpServer.Response.of(302, "text/plain", "")
                        .header("Location", "/video/BV1xx411c7mD");
            }
            return MockHttpServer.Response.of(404, "text/plain", "not found");
        });
        try {
            CommentFetcher.Config cfg = new CommentFetcher.Config();
            String resolved = CommentFetcher.resolveRedirects(server.baseUrl() + "/b23", cfg);
            assertEquals(server.baseUrl() + "/video/BV1xx411c7mD", resolved);
            assertEquals(1, server.count("GET", "/b23"));
        } finally {
            server.close();
        }
    }

    @Test
    public void bilibiliFetcherReadsTopNestedAndSubReplies() throws Exception {
        String view = "{\"code\":0,\"data\":{\"aid\":12345,\"title\":\"分页测试视频\",\"stat\":{\"reply\":5}}}";
        String page = "{\"code\":0,\"data\":{\"page\":{\"count\":5},\"top\":"
                + biliReply(99, "置顶用户", "置顶评论文字", 50, 0, null) + ",\"replies\":["
                + biliReply(10, "主评论用户", "这是一条主评论", 8, 4,
                biliReply(11, "楼中楼用户", "内联楼中楼", 1, 0, null)) + "]}}";
        String sub = "{\"code\":0,\"data\":{\"replies\":["
                + biliReply(12, "楼中楼用户", "接口展开的楼中楼一", 2, 0, null) + ","
                + biliReply(13, "楼中楼用户", "接口展开的楼中楼二", 3, 0, null) + "]}}";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.startsWith("/view")) return MockHttpServer.Response.of(200, "application/json", view);
            if (req.path.startsWith("/reply/reply")) return MockHttpServer.Response.of(200, "application/json", sub);
            if (req.path.startsWith("/reply")) return MockHttpServer.Response.of(200, "application/json", page);
            return MockHttpServer.Response.of(404, "text/plain", "not found");
        });
        try {
            CommentFetcher.Config cfg = new CommentFetcher.Config(server.baseUrl() + "/view", server.baseUrl() + "/reply");
            cfg.replySubApi = server.baseUrl() + "/reply/reply";
            cfg.pageSize = 20;
            cfg.expandReplies = true;
            cfg.maxThreads = 2;
            CommentFetcher.Result result = CommentFetcher.fetch(
                    "https://www.bilibili.com/video/BV1xx411c7mD", "", 1, cfg, msg -> { });
            assertEquals("分页测试视频", result.sourceTitle);
            assertEquals(5, result.totalReported);
            assertEquals(5, result.comments.size());
            assertEquals("置顶评论文字", result.comments.get(0).text);
            CommentItem root = null;
            CommentItem subItem = null;
            for (CommentItem c : result.comments) {
                if ("10".equals(c.id)) root = c;
                if ("12".equals(c.id)) subItem = c;
            }
            assertNotNull(root);
            assertEquals("这是一条主评论", root.text);
            assertEquals(4, root.replyCount);
            assertNotNull(subItem);
            assertEquals("10", subItem.parentId);
            assertTrue(subItem.isReply());
            assertEquals(ContentItem.PLATFORM_BILIBILI, subItem.platform);
            assertEquals(1, server.count("GET", "/reply/reply"));
            assertTrue(result.strategy.contains("B站公开评论接口"));
        } finally {
            server.close();
        }
    }

    @Test
    public void bilibiliFallsBackToPublicPageWhenViewApiBlocked() throws Exception {
        String pageHtml = "<!doctype html><html><head><title>回退标题_哔哩哔哩_bilibili</title></head>"
                + "<body><script>window.__INITIAL_STATE__={\"aid\":12345};</script></body></html>";
        String reply = "{\"code\":0,\"data\":{\"page\":{\"count\":1},\"replies\":["
                + biliReply(5, "回退用户", "来自公开页面回退后的评论", 2, 0, null) + "]}}";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.startsWith("/view")) return MockHttpServer.Response.of(412, "text/plain", "risk control");
            if (req.path.startsWith("/video/")) return MockHttpServer.Response.of(200, "text/html", pageHtml);
            if (req.path.startsWith("/reply")) return MockHttpServer.Response.of(200, "application/json", reply);
            return MockHttpServer.Response.of(404, "text/plain", "not found");
        });
        try {
            CommentFetcher.Config cfg = new CommentFetcher.Config(server.baseUrl() + "/view", server.baseUrl() + "/reply");
            cfg.webBase = server.baseUrl() + "/video/";
            CommentFetcher.Result result = CommentFetcher.fetch(
                    "https://www.bilibili.com/video/BV1xx411c7mD", "", 1, cfg, msg -> { });
            assertEquals("回退标题", result.sourceTitle);
            assertEquals(1, result.comments.size());
            assertEquals("来自公开页面回退后的评论", result.comments.get(0).text);
            boolean sawAid = false;
            for (MockHttpServer.Request req : server.requests()) {
                if (req.path.startsWith("/reply") && req.query.contains("oid=12345")) sawAid = true;
            }
            assertTrue("应使用公开页面解析出的 aid 请求评论", sawAid);
        } finally {
            server.close();
        }
    }

    @Test
    public void redditFetcherParsesNestedCommentsWithMock() throws Exception {
        String post = "{\"kind\":\"Listing\",\"data\":{\"children\":[{\"kind\":\"t3\",\"data\":"
                + "{\"title\":\"Reddit测试帖\",\"num_comments\":3}}]}}";
        String comments = "{\"kind\":\"Listing\",\"data\":{\"children\":["
                + "{\"kind\":\"t1\",\"data\":{\"id\":\"c1\",\"author\":\"alice\",\"score\":12,"
                + "\"created_utc\":1700000000,\"body\":\"Reddit 顶层评论\",\"replies\":{\"kind\":\"Listing\","
                + "\"data\":{\"children\":[{\"kind\":\"t1\",\"data\":{\"id\":\"c2\",\"author\":\"bob\","
                + "\"score\":3,\"created_utc\":1700000100,\"body\":\"Reddit 回复\",\"replies\":\"\"}}]}}}},"
                + "{\"kind\":\"more\",\"data\":{\"count\":0}},"
                + "{\"kind\":\"t1\",\"data\":{\"id\":\"c3\",\"author\":\"[deleted]\",\"score\":1,\"body\":\"[deleted]\"}}"
                + "]}}";
        String body = "[" + post + "," + comments + "]";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.endsWith(".json")) return MockHttpServer.Response.of(200, "application/json", body);
            return MockHttpServer.Response.of(404, "text/plain", "not found");
        });
        try {
            CommentFetcher.Config cfg = new CommentFetcher.Config();
            cfg.redditBase = server.baseUrl();
            CommentFetcher.Result result = CommentFetcher.fetch(
                    "https://www.reddit.com/r/test/comments/abc123/demo_post/?utm_source=share",
                    "", 1, cfg, msg -> { });
            assertEquals(ContentItem.PLATFORM_REDDIT, result.platform);
            assertEquals("Reddit测试帖", result.sourceTitle);
            assertEquals(3, result.totalReported);
            assertEquals(2, result.comments.size());
            assertEquals("alice", result.comments.get(0).author);
            assertEquals(12, result.comments.get(0).likes);
            assertEquals("", result.comments.get(0).parentId);
            assertEquals("bob", result.comments.get(1).author);
            assertEquals("c1", result.comments.get(1).parentId);
            assertEquals(ContentItem.PLATFORM_REDDIT, result.comments.get(1).platform);
            assertEquals(1, server.count("GET", "/r/test/comments/abc123/demo_post.json"));
        } finally {
            server.close();
        }
    }

    @Test
    public void redditNonJsonResponseIsRejectedClearly() throws Exception {
        MockHttpServer server = new MockHttpServer(req -> MockHttpServer.Response.of(200, "text/html",
                "<html><body>blocked by login wall</body></html>"));
        try {
            CommentFetcher.Config cfg = new CommentFetcher.Config();
            cfg.redditBase = server.baseUrl();
            try {
                CommentFetcher.fetch("https://www.reddit.com/r/test/comments/abc123/demo/", "", 1, cfg, msg -> { });
                fail("expected non-json rejection");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage().contains("非 JSON"));
                assertTrue(e.getMessage().contains("不绕过"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void genericHtmlReadsJsonLdAndVisibleDomComments() throws Exception {
        String html = "<!doctype html><html><head><title>公开评论测试文章</title>"
                + "<script type=\"application/ld+json\">{\"@context\":\"https://schema.org\","
                + "\"@type\":\"BlogPosting\",\"comment\":["
                + "{\"@type\":\"Comment\",\"text\":\"这是 JSON-LD 里的评论文字\","
                + "\"author\":{\"@type\":\"Person\",\"name\":\"甲\"},\"upvoteCount\":7,"
                + "\"datePublished\":\"2026-01-02T03:04:05Z\"},"
                + "{\"@type\":\"Comment\",\"text\":\"第二条 JSON-LD 评论\",\"author\":\"乙\"}]}"
                + "</script></head><body><div class=\"comment-list\">"
                + "<div class=\"comment-item\" data-likes=\"1.2万\"><span class=\"author\">用户A</span>"
                + "<div class=\"comment-content\">这段文字是网页 DOM 评论，应该被读取出来。</div>"
                + "<time datetime=\"2026-01-01T10:00:00Z\"></time></div>"
                + "<div class=\"comment-item\"><span class=\"username\">用户B</span>"
                + "<div class=\"comment-content\">第二条 DOM 评论也很重要。</div></div>"
                + "<div class=\"comment-item\"><div class=\"comment-content\">登录后查看</div></div>"
                + "</div></body></html>";
        MockHttpServer server = new MockHttpServer(req -> {
            if (req.path.equals("/article")) return MockHttpServer.Response.of(200, "text/html; charset=utf-8", html);
            return MockHttpServer.Response.of(404, "text/plain", "not found");
        });
        try {
            CommentFetcher.Result result = CommentFetcher.fetch(server.baseUrl() + "/article",
                    "", 1, new CommentFetcher.Config(), msg -> { });
            assertEquals("公开评论测试文章", result.sourceTitle);
            assertEquals(ContentItem.PLATFORM_GENERIC, result.platform);
            assertEquals(4, result.comments.size());
            boolean sawJsonLd = false, sawDom = false, sawNoise = false;
            for (CommentItem c : result.comments) {
                if (c.text.contains("JSON-LD 里的评论文字")) {
                    sawJsonLd = true;
                    assertEquals("甲", c.author);
                    assertEquals(7, c.likes);
                    assertTrue(c.timeSeconds > 0);
                }
                if (c.text.contains("网页 DOM 评论")) {
                    sawDom = true;
                    assertEquals("用户A", c.author);
                    assertEquals(12000, c.likes);
                    assertTrue(c.timeSeconds > 0);
                }
                if (c.text.contains("登录后查看")) sawNoise = true;
            }
            assertTrue(sawJsonLd);
            assertTrue(sawDom);
            assertFalse(sawNoise);
            assertEquals(12000, CommentFetcher.parseCount("1.2万"));
            assertEquals(1500, CommentFetcher.parseCount("1.5k"));
            assertEquals(1767323045L, CommentFetcher.parseTimestamp("2026-01-02T03:04:05Z"));
        } finally {
            server.close();
        }
    }

    @Test
    public void genericHtmlWithoutStaticCommentsGivesActionableMessage() throws Exception {
        MockHttpServer server = new MockHttpServer(req -> MockHttpServer.Response.of(200, "text/html",
                "<html><head><title>动态页面</title></head><body><div id=\"app\">loading...</div></body></html>"));
        try {
            try {
                CommentFetcher.fetch(server.baseUrl() + "/dynamic", "", 1, new CommentFetcher.Config(), msg -> { });
                fail("expected no static comment error");
            } catch (Extractor.ExtractorException e) {
                assertTrue(e.getMessage().contains("未在公开页面找到可读的静态评论文字"));
                assertTrue(e.getMessage().contains("B 站"));
                assertTrue(e.getMessage().contains("Reddit"));
            }
        } finally {
            server.close();
        }
    }

    @Test
    public void analyzerImprovesSentimentTopicsQuestionsAndShowsFullText() {
        assertTrue(CommentAnalyzer.sentimentScore("这个视频不好看") < 0);
        assertTrue(CommentAnalyzer.sentimentScore("不推荐，完全不喜欢") < 0);
        assertTrue(CommentAnalyzer.sentimentScore("还不错，值得推荐") > 0);
        assertTrue(CommentAnalyzer.sentimentScore("这个差不多") == 0);

        List<CommentItem> list = new ArrayList<>(Arrays.asList(
                comment("1", "甲", "讲得真好，非常实用，推荐！", 20),
                comment("2", "乙", "不好，完全不喜欢，垃圾", 5),
                comment("3", "丙", "还不错，挺好，值得收藏", 8),
                comment("4", "丁", "这个怎么用？有没有教程？", 3),
                comment("5", "甲", "推荐给朋友，实用干货很多", 4)));
        CommentItem reply = comment("6", "戊", "同意，非常实用", 1);
        reply.parentId = "1";
        list.add(reply);
        CommentAnalyzer.Analysis a = CommentAnalyzer.analyze(list, "测试视频 · https://example.com/v", 1700000000000L);
        assertEquals(6, a.total);
        assertEquals(5, a.uniqueAuthors);
        assertEquals(41, a.totalLikes);
        assertEquals(1, a.replies);
        assertTrue("应识别正面评论", a.positive >= 3);
        assertTrue("应识别否定前缀后的负面评论", a.negative >= 1);
        assertTrue("应保留中性评论", a.neutral >= 1);
        assertTrue("应识别提问", a.questions >= 1);
        assertFalse(a.questionList.isEmpty());
        assertTrue(a.questionList.get(0).text.contains("怎么用"));
        assertTrue("应形成讨论主题", !a.topics.isEmpty());
        boolean sawTopic = false;
        for (CommentAnalyzer.Topic t : a.topics) {
            if (t.label.equals("推荐") || t.label.equals("实用")) sawTopic = true;
        }
        assertTrue("推荐/实用应成为讨论主题", sawTopic);
        assertTrue(a.report.contains("【讨论主题"));
        assertTrue(a.report.contains("【高频提问"));
        assertTrue(a.report.contains("【评论摘录"));
        assertTrue("报告应显示完整评论文字", a.report.contains("这个怎么用？有没有教程？"));
        assertTrue("报告应显示热评文字", a.report.contains("讲得真好，非常实用，推荐！"));
        assertTrue("报告应说明回复数", a.report.contains("回复/楼中楼：1 条"));
        assertTrue("报告应提及独立文字分析大模型接口", a.report.contains("独立文字分析大模型"));
        assertTrue("报告应提示导出 AI 数据", a.report.contains("导出 AI 数据"));
    }

    @Test
    public void analysisOverloadIncludesPlatformAndStrategyMetadata() {
        CommentFetcher.Result result = new CommentFetcher.Result();
        result.sourceTitle = "元数据测试";
        result.sourceUrl = "https://example.com/v";
        result.platform = ContentItem.PLATFORM_REDDIT;
        result.strategy = "Reddit 公开帖子 JSON 接口";
        result.totalReported = 99;
        result.comments.add(comment("1", "作者", "很实用的评论", 4));
        CommentAnalyzer.Analysis a = CommentAnalyzer.analyze(result, 1700000000000L);
        assertEquals(ContentItem.PLATFORM_REDDIT, a.platform);
        assertTrue(a.report.contains("平台：Reddit"));
        assertTrue(a.report.contains("抓取方式：Reddit 公开帖子 JSON 接口"));
        assertTrue(a.report.contains("页面显示共 99 条"));
        assertEquals(99, a.totalReported);
    }

    @Test
    public void textAnalysisContractBuildsStructuredModelRequest() throws Exception {
        CommentFetcher.Result result = new CommentFetcher.Result();
        result.sourceTitle = "模型输入测试";
        result.sourceUrl = "https://example.com/post";
        result.platform = ContentItem.PLATFORM_BILIBILI;
        result.strategy = "B站公开评论接口";
        result.comments.add(comment("1", "甲", "非常实用，推荐！", 10));
        result.comments.add(comment("2", "乙", "请问有教程吗？", 2));
        CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(result, 1700000000000L);
        TextAnalysisContract.Request request = TextAnalysisEngine.buildRequest(result, analysis, 1700000000000L);
        String json = request.toJson();
        JSONObject root = new JSONObject(json);
        assertEquals("1.0", root.getString("schema_version"));
        assertEquals("omni-text-analysis-v1", root.getString("prompt_version"));
        assertEquals("模型输入测试", root.getJSONObject("source").getString("title"));
        assertEquals("bilibili", root.getJSONObject("source").getString("platform"));
        assertEquals(2, root.getJSONArray("comments").length());
        assertEquals("非常实用，推荐！", root.getJSONArray("comments").getJSONObject(0).getString("text"));
        assertEquals(2, root.getJSONObject("stats").getInt("total_comments"));
        assertEquals(2, root.getJSONObject("sampling").getInt("selected_comments"));
        assertFalse(root.getJSONObject("sampling").getBoolean("truncated"));
        String system = root.getJSONObject("prompt").getString("system");
        String user = root.getJSONObject("prompt").getString("user");
        assertTrue(system.contains("JSON"));
        assertTrue(user.contains("非常实用，推荐！"));
        assertTrue(user.contains("请问有教程吗？"));
        JSONArray required = root.getJSONObject("prompt").getJSONObject("output_schema").getJSONArray("required");
        List<String> requiredFields = new ArrayList<>();
        for (int i = 0; i < required.length(); i++) requiredFields.add(required.getString(i));
        assertTrue(requiredFields.containsAll(Arrays.asList("summary", "sentiment", "topics", "highlights",
                "questions", "suggestions", "risk_flags")));
        assertTrue(analysis.report.contains("TextAnalysisContract v1.0"));
    }

    @Test
    public void textAnalysisContractSamplesByLikesAndTruncatesLongText() throws Exception {
        CommentFetcher.Result result = new CommentFetcher.Result();
        result.sourceTitle = "抽样";
        result.sourceUrl = "https://example.com/sample";
        List<CommentItem> comments = new ArrayList<>();
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 800; i++) longText.append('测');
        for (int i = 0; i < 100; i++) {
            comments.add(comment(String.valueOf(i), "u" + i, i == 0 ? longText.toString() : "评论内容 " + i,
                    i == 0 ? 1000 : i));
        }
        result.comments.addAll(comments);
        CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(result, 1700000000000L);
        TextAnalysisContract.Request request = TextAnalysisEngine.buildRequest(result, analysis, 1700000000000L);
        assertTrue("最多抽取 80 条", request.comments.size() <= 80);
        assertTrue("长评应截断并标记", request.truncated);
        assertEquals("0", request.comments.get(0).id);
        assertTrue(request.comments.get(0).text.length() <= TextAnalysisContract.MAX_COMMENT_CHARS + 1);
        assertTrue(request.comments.get(0).text.endsWith("…"));
        JSONObject root = new JSONObject(request.toJson());
        assertTrue(root.getJSONObject("sampling").getBoolean("truncated"));
    }

    @Test
    public void textAnalysisResultParserAndReportSection() throws Exception {
        String raw = "```json\n{\"summary\":\"评论主要肯定内容实用性\","
                + "\"sentiment\":{\"overall\":\"positive\",\"positive\":0.8,\"negative\":0.2},"
                + "\"topics\":[{\"label\":\"实用性\",\"summary\":\"多数认为实用\",\"keywords\":[\"实用\",\"干货\"]}],"
                + "\"highlights\":[{\"text\":\"推荐！\"}],\"questions\":[\"有教程吗？\"],"
                + "\"suggestions\":[\"补充教程\"],\"risk_flags\":[\"无明显风险\"],"
                + "\"model_id\":\"fake-local-model\",\"latency_ms\":123}\n```";
        TextAnalysisResult result = TextAnalysisResult.fromJson(raw);
        assertEquals("评论主要肯定内容实用性", result.summary);
        assertEquals("positive", result.overallSentiment);
        assertEquals(123L, result.latencyMs);
        assertEquals(1, result.topics.size());
        assertTrue(result.topics.get(0).contains("实用性"));
        assertTrue(result.topics.get(0).contains("实用、干货"));
        assertEquals("推荐！", result.highlights.get(0));
        assertEquals("有教程吗？", result.questions.get(0));
        String section = result.toReportSection();
        assertTrue(section.contains("【文字分析大模型】"));
        assertTrue(section.contains("模型：fake-local-model"));
        assertTrue(section.contains("摘要：评论主要肯定内容实用性"));
        assertTrue(section.contains("整体情感：positive"));
        assertTrue(section.contains("风险提示"));
        JSONObject round = new JSONObject(result.toJson());
        assertEquals("评论主要肯定内容实用性", round.getString("summary"));
        // 容错：非 JSON 输出返回空结果，不抛出异常。
        assertTrue(TextAnalysisResult.fromJson("not-json").toReportSection().isEmpty());
    }

    @Test
    public void textAnalysisEngineUsesRegisteredModelAndFallsBackWhenUnavailable() throws Exception {
        CommentFetcher.Result result = new CommentFetcher.Result();
        result.sourceTitle = "引擎测试";
        result.sourceUrl = "https://example.com/engine";
        result.comments.add(comment("1", "甲", "非常实用，推荐", 9));
        CommentAnalyzer.Analysis analysis = CommentAnalyzer.analyze(result, 1700000000000L);
        TextAnalysisEngine.clearModelBackendForTests();
        try {
            assertFalse(TextAnalysisEngine.isModelAvailable());
            assertTrue(TextAnalysisEngine.engineDescription().contains("接口已预留"));
            TextAnalysisEngine.Output fallback = TextAnalysisEngine.run(result, analysis, 1700000000000L);
            assertFalse(fallback.usedModel);
            assertEquals(analysis.report, fallback.report);
            assertTrue(fallback.requestJson.contains("\"schema_version\""));

            TextAnalysisBackend unavailable = new TextAnalysisBackend() {
                @Override public String id() { return "unavailable"; }
                @Override public String modelName() { return "未安装模型"; }
                @Override public boolean isAvailable() { return false; }
                @Override public TextAnalysisResult analyze(TextAnalysisContract.Request request) {
                    throw new AssertionError("不可用模型不应被调用");
                }
            };
            TextAnalysisEngine.registerModelBackend(unavailable);
            assertFalse(TextAnalysisEngine.isModelAvailable());
            assertFalse(TextAnalysisEngine.run(result, analysis, 1700000000000L).usedModel);

            final TextAnalysisContract.Request[] captured = new TextAnalysisContract.Request[1];
            TextAnalysisBackend fake = new TextAnalysisBackend() {
                @Override public String id() { return "fake-llm"; }
                @Override public String modelName() { return "FakeLocalTextModel 1B"; }
                @Override public boolean isAvailable() { return true; }
                @Override public TextAnalysisResult analyze(TextAnalysisContract.Request request) {
                    captured[0] = request;
                    return TextAnalysisResult.fromJson("{\"summary\":\"模型摘要\",\"sentiment\":{\"overall\":\"positive\"}}");
                }
            };
            TextAnalysisEngine.registerModelBackend(fake);
            assertTrue(TextAnalysisEngine.isModelAvailable());
            assertTrue(TextAnalysisEngine.engineDescription().contains("FakeLocalTextModel 1B"));
            TextAnalysisEngine.Output output = TextAnalysisEngine.run(result, analysis, 1700000000000L);
            assertTrue(output.usedModel);
            assertEquals("FakeLocalTextModel 1B", output.modelName);
            assertNotNull(captured[0]);
            assertEquals(1, captured[0].comments.size());
            assertTrue(output.report.startsWith(analysis.report));
            assertTrue(output.report.contains("【文字分析大模型】"));
            assertTrue(output.report.contains("摘要：模型摘要"));

            TextAnalysisBackend broken = new TextAnalysisBackend() {
                @Override public String id() { return "broken"; }
                @Override public String modelName() { return "BrokenModel"; }
                @Override public boolean isAvailable() { return true; }
                @Override public TextAnalysisResult analyze(TextAnalysisContract.Request request) {
                    throw new IllegalStateException("模型文件损坏");
                }
            };
            TextAnalysisEngine.registerModelBackend(broken);
            TextAnalysisEngine.Output broke = TextAnalysisEngine.run(result, analysis, 1700000000000L);
            assertFalse(broke.usedModel);
            assertTrue(broke.report.contains("已回退离线规则"));
            assertTrue(broke.report.contains("模型文件损坏"));
        } finally {
            TextAnalysisEngine.clearModelBackendForTests();
        }
    }
}
