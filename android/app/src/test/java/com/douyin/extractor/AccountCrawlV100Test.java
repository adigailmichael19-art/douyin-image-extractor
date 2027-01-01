package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

/**
 * 1.00 multi-round account crawling regression tests: Douyin/Bilibili pagination,
 * retries, dedupe, cursor cycle protection, malformed pages and link parsing.
 */
public class AccountCrawlV100Test {

    private MockHttpServer server;
    private String base;
    private final AtomicInteger douyinRequests = new AtomicInteger();
    private final AtomicInteger douyinFailRemaining = new AtomicInteger();
    private final AtomicInteger biliFailRemaining = new AtomicInteger();
    private final AtomicInteger biliPage1Requests = new AtomicInteger();
    private final AtomicInteger biliPage2Requests = new AtomicInteger();
    private final AtomicInteger douyin403Requests = new AtomicInteger();
    private final AtomicInteger douyin429Requests = new AtomicInteger();
    private final AtomicInteger douyinStatusRequests = new AtomicInteger();
    private final AtomicInteger douyinHtmlRequests = new AtomicInteger();
    private volatile String lastDouyinQuery = "";
    private volatile String lastDouyinReferer = "";
    private volatile String lastDouyinAccept = "";
    private volatile boolean biliRiskControl = false;

    @Before
    public void setUp() throws Exception {
        douyinRequests.set(0);
        douyinFailRemaining.set(0);
        biliFailRemaining.set(0);
        biliPage1Requests.set(0);
        biliPage2Requests.set(0);
        douyin403Requests.set(0);
        douyin429Requests.set(0);
        douyinStatusRequests.set(0);
        douyinHtmlRequests.set(0);
        lastDouyinQuery = "";
        lastDouyinReferer = "";
        lastDouyinAccept = "";
        biliRiskControl = false;
        server = new MockHttpServer(this::handle);
        base = server.baseUrl();
    }

    @After
    public void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    private MockHttpServer.Response handle(MockHttpServer.Request request) throws IOException {
        String path = request.path;
        if (path.equals("/web/api/v2/aweme/post/")) {
            return handleDouyin(request);
        }
        if (path.equals("/x/space/arc/search")) {
            return handleBilibili(request);
        }
        return MockHttpServer.Response.of(404, "text/plain", "not found");
    }

    private MockHttpServer.Response handleDouyin(MockHttpServer.Request request) throws IOException {
        int call = douyinRequests.incrementAndGet();
        if (douyinFailRemaining.getAndDecrement() > 0) {
            return MockHttpServer.Response.of(503, "text/plain", "temporary");
        }
        String secUid = query(request.query, "sec_uid");
        String cursor = query(request.query, "max_cursor");
        lastDouyinQuery = request.query;
        lastDouyinReferer = request.header("referer");
        lastDouyinAccept = request.header("accept");
        try {
            if ("SEC_403".equals(secUid)) {
                douyin403Requests.incrementAndGet();
                return MockHttpServer.Response.of(403, "application/json",
                        "{\"status_code\":403,\"status_msg\":\"forbidden\"}");
            }
            if ("SEC_429".equals(secUid)) {
                if (douyin429Requests.incrementAndGet() == 1) {
                    return MockHttpServer.Response.of(429, "text/plain", "too many requests");
                }
                JSONObject root = new JSONObject();
                root.put("status_code", 0);
                root.put("aweme_list", new JSONArray().put(noteAweme("7800000000000000401", 1)));
                root.put("has_more", 0);
                root.put("max_cursor", 0);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            }
            if ("SEC_STATUS".equals(secUid)) {
                douyinStatusRequests.incrementAndGet();
                JSONObject root = new JSONObject();
                root.put("status_code", 8);
                root.put("status_msg", "账号作品需要验证");
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            }
            if ("SEC_HTML".equals(secUid)) {
                douyinHtmlRequests.incrementAndGet();
                return MockHttpServer.Response.of(200, "text/html; charset=utf-8",
                        "<html><body>captcha verify</body></html>");
            }
            if ("SEC_PARAMS".equals(secUid)) {
                JSONObject root = new JSONObject();
                root.put("status_code", 0);
                root.put("aweme_list", new JSONArray());
                root.put("has_more", 0);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            }
            JSONObject root = new JSONObject();
            root.put("status_code", 0);
            JSONArray list = new JSONArray();
            if ("SEC_STR".equals(secUid)) {
                // has_more as string "0" must be treated as false even when a
                // next cursor value is present.
                list.put(noteAweme("7800000000000000101", 1));
                root.put("aweme_list", list);
                root.put("has_more", "0");
                root.put("max_cursor", 999);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            }
            if ("SEC_TEST".equals(secUid)) {
                if (cursor.isEmpty() || "0".equals(cursor)) {
                    list.put(noteAweme("7800000000000000031", 2));
                    list.put(videoAweme("7800000000000000032"));
                    list.put(noteAweme("7800000000000000031", 2));
                    root.put("aweme_list", list);
                    root.put("has_more", 1);
                    root.put("max_cursor", "100");
                } else if ("100".equals(cursor)) {
                    list.put(videoAweme("7800000000000000032"));
                    list.put(noteAweme("7800000000000000033", 1));
                    root.put("aweme_list", list);
                    // String "1" should still mean there is another page.
                    root.put("has_more", "1");
                    root.put("max_cursor", 200);
                } else if ("200".equals(cursor)) {
                    list.put(noteAweme("7800000000000000034", 3));
                    root.put("aweme_list", list);
                    root.put("has_more", 0);
                    root.put("max_cursor", 0);
                } else {
                    root.put("aweme_list", list);
                    root.put("has_more", 0);
                }
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            }
            root.put("aweme_list", list);
            root.put("has_more", 0);
            return MockHttpServer.Response.of(200, "application/json", root.toString());
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private MockHttpServer.Response handleBilibili(MockHttpServer.Request request)
            throws IOException {
        String pn = query(request.query, "pn");
        try {
            if ("1".equals(pn)) {
                biliPage1Requests.incrementAndGet();
                if (biliFailRemaining.getAndDecrement() > 0) {
                    return MockHttpServer.Response.of(503, "text/plain", "temporary upstream");
                }
            }
            if ("2".equals(pn)) {
                biliPage2Requests.incrementAndGet();
                if (biliRiskControl) {
                    JSONObject root = new JSONObject();
                    root.put("code", -412);
                    root.put("message", "请求被拦截");
                    return MockHttpServer.Response.of(200, "application/json", root.toString());
                }
            }
            JSONObject root = new JSONObject();
            root.put("code", 0);
            JSONObject data = new JSONObject();
            JSONArray vlist = new JSONArray();
            if ("1".equals(pn)) {
                vlist.put(videoRow("BV1aa411c7mD", "第一轮 A"));
                vlist.put(videoRow("BV1bb411c7mD", "第一轮 B"));
            } else if ("2".equals(pn)) {
                vlist.put(videoRow("BV1bb411c7mD", "重复 B"));
                vlist.put(videoRow("BV1cc411c7mD", "第二轮 C"));
            }
            JSONObject list = new JSONObject();
            list.put("vlist", vlist);
            JSONObject page = new JSONObject();
            page.put("count", 5);
            data.put("list", list);
            data.put("page", page);
            root.put("data", data);
            return MockHttpServer.Response.of(200, "application/json", root.toString());
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    private JSONObject noteAweme(String id, int images) throws Exception {
        JSONObject aweme = new JSONObject();
        aweme.put("aweme_id", id);
        aweme.put("desc", "图文 " + id);
        JSONObject author = new JSONObject();
        author.put("nickname", "账号作者");
        author.put("sec_uid", "SEC_TEST");
        aweme.put("author", author);
        JSONArray list = new JSONArray();
        for (int i = 0; i < images; i++) {
            JSONObject image = new JSONObject();
            JSONArray urls = new JSONArray();
            urls.put(base + "/media/" + id + "/" + (i + 1) + ".jpg");
            image.put("url_list", urls);
            list.put(image);
        }
        aweme.put("images", list);
        JSONObject music = new JSONObject();
        music.put("title", "示例原声");
        music.put("author", "账号作者");
        JSONObject play = new JSONObject();
        play.put("url_list", new JSONArray().put(base + "/media/" + id + "/music.mp3"));
        music.put("play_url", play);
        aweme.put("music", music);
        return aweme;
    }

    private JSONObject videoAweme(String id) throws Exception {
        JSONObject aweme = new JSONObject();
        aweme.put("aweme_id", id);
        aweme.put("desc", "视频 " + id);
        JSONObject author = new JSONObject();
        author.put("nickname", "账号作者");
        author.put("sec_uid", "SEC_TEST");
        aweme.put("author", author);
        JSONObject video = new JSONObject();
        video.put("duration", 5000);
        JSONObject addr = new JSONObject();
        addr.put("url_list", new JSONArray().put(base + "/media/" + id + "/video.mp4"));
        video.put("play_addr", addr);
        aweme.put("video", video);
        return aweme;
    }

    private JSONObject videoRow(String bvid, String title) throws Exception {
        JSONObject row = new JSONObject();
        row.put("bvid", bvid);
        row.put("title", title);
        row.put("author", "测试UP主");
        row.put("mid", 98765);
        row.put("length", "01:02");
        return row;
    }

    private static String query(String raw, String name) {
        if (raw == null) {
            return "";
        }
        for (String part : raw.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(name)) {
                try {
                    return URLDecoder.decode(part.substring(eq + 1), StandardCharsets.UTF_8.name());
                } catch (Exception e) {
                    return part.substring(eq + 1);
                }
            }
        }
        return "";
    }

    private BilibiliAdapter.Config biliConfig() {
        BilibiliAdapter.Config config = new BilibiliAdapter.Config();
        config.apiBase = base;
        config.webBase = base;
        config.spaceBase = base;
        config.timeoutMs = 4000;
        return config;
    }

    private Extractor douyinExtractor() {
        Extractor.Config config = new Extractor.Config();
        config.accountApi = base + "/web/api/v2/aweme/post/";
        config.timeoutMs = 4000;
        return new Extractor("ttwid=test", false, config);
    }

    @Test
    public void douyinAccountPaginatesThreePagesWithRetryDedupeAndMixedKinds() throws Exception {
        douyinFailRemaining.set(1);
        List<String> logs = new ArrayList<>();
        Extractor extractor = douyinExtractor();
        AccountBatchCollector.CollectResult result = AccountBatchCollector.collect(
                cursor -> extractor.fetchAccountPage(
                        "https://www.douyin.com/user/SEC_TEST?from=share", cursor, 2,
                        message -> logs.add(message)),
                5, 2, message -> logs.add(message), () -> false);

        assertEquals("应成功翻完三页", 3, result.pagesLoaded);
        assertEquals("", result.error);
        assertEquals("跨页去重后应有四件作品", 4, result.items.size());
        assertEquals("页内重复已由适配器去重，跨页重复 1 条", 1, result.duplicates);
        Map<String, ContentItem> byId = new LinkedHashMap<>();
        for (ContentItem item : result.items) {
            byId.put(item.id, item);
        }
        assertEquals("note", byId.get("7800000000000000031").kind);
        assertEquals("video", byId.get("7800000000000000032").kind);
        assertEquals("note", byId.get("7800000000000000033").kind);
        assertEquals("note", byId.get("7800000000000000034").kind);
        assertEquals("https://www.douyin.com/note/7800000000000000031",
                byId.get("7800000000000000031").sourceUrl);
        assertEquals("https://www.douyin.com/video/7800000000000000032",
                byId.get("7800000000000000032").sourceUrl);
        assertEquals("账号作者", byId.get("7800000000000000031").author);
        assertEquals(2, byId.get("7800000000000000031").imageCandidates.size());
        assertTrue("第一页 503 应由分页收集器重试: " + logs, logs.toString().contains("第 2 次重试"));
        assertEquals("1 次 503 + 3 页成功 = 4 次请求", 4, douyinRequests.get());
    }

    @Test
    public void douyinStringHasMoreZeroStopsAfterFirstPage() throws Exception {
        List<String> logs = new ArrayList<>();
        Extractor extractor = douyinExtractor();
        AccountBatchCollector.CollectResult result = AccountBatchCollector.collect(
                cursor -> extractor.fetchAccountPage(
                        "https://www.douyin.com/user/SEC_STR", cursor, 20,
                        message -> logs.add(message)),
                5, 1, message -> logs.add(message), () -> false);
        assertEquals("has_more 为字符串 0 时不应继续翻页", 1, result.pagesLoaded);
        assertEquals(1, result.items.size());
        assertEquals("", result.error);
        assertEquals(1, douyinRequests.get());
    }

    @Test
    public void douyinVideoLinkWithSecUidParamIsNotAccountLink() {
        String videoWithSecUid = "https://www.douyin.com/video/7710508486577620859"
                + "?sec_uid=MS4wLjABAAAA&from=copy";
        assertFalse(TaskQueue.isAccountLink(videoWithSecUid));
        assertEquals("douyin:7710508486577620859", TaskQueue.canonicalKey(videoWithSecUid));
        assertEquals("", Extractor.parseSecUid(videoWithSecUid));
        TaskQueue queue = new TaskQueue();
        TaskQueue.Entry entry = queue.addLink(videoWithSecUid, "douyin");
        assertNotNull(entry);
        assertFalse("带 sec_uid 追踪参数的视频链接不应作为账号占位", entry.account);
        assertEquals("video", entry.kind);

        String userLink = "https://www.douyin.com/user/MS4wLjABAAAA?from=share";
        assertTrue(TaskQueue.isAccountLink(userLink));
        assertEquals("MS4wLjABAAAA", Extractor.parseSecUid(userLink));
        assertEquals("douyin:user:MS4wLjABAAAA", TaskQueue.canonicalKey(userLink));

        String bareSecUid = "https://www.iesdouyin.com/share/user/MS4wLjABBBBB";
        assertTrue(TaskQueue.isAccountLink(bareSecUid));
        assertEquals("MS4wLjABBBBB", Extractor.parseSecUid(bareSecUid));

        String noteWithSecUid = "https://www.douyin.com/note/7710508486577620859"
                + "?sec_uid=MS4wLjABAAAA";
        assertFalse(TaskQueue.isAccountLink(noteWithSecUid));
        assertEquals("", Extractor.parseSecUid(noteWithSecUid));
    }

    @Test
    public void collectorStopsThreePageCursorCycleAndHandlesNullPage() throws Exception {
        final int[] calls = {0};
        List<String> logs = new ArrayList<>();
        AccountBatchCollector.PageLoader cycleLoader = cursor -> {
            calls[0]++;
            AccountPage page = new AccountPage();
            ContentItem item = new ContentItem();
            item.platform = "douyin";
            item.id = "item" + calls[0];
            item.kind = "note";
            item.sourceUrl = "https://www.douyin.com/note/" + item.id;
            page.items.add(item);
            page.hasMore = true;
            if ("".equals(cursor)) {
                page.nextCursor = "A";
            } else if ("A".equals(cursor)) {
                page.nextCursor = "B";
            } else if ("B".equals(cursor)) {
                page.nextCursor = "";
            } else {
                page.nextCursor = "A";
            }
            return page;
        };
        AccountBatchCollector.CollectResult result = AccountBatchCollector.collect(
                cycleLoader, 10, 0, message -> logs.add(message), () -> false);
        // The loop sees "" -> A -> B -> ""; it must stop after loading B once
        // instead of loading the initial page again or spinning to maxPages.
        assertEquals("三个不同游标后应停止，不重复加载 A", 3, result.pagesLoaded);
        assertEquals(3, result.items.size());
        assertEquals(3, calls[0]);
        assertEquals("", result.error);
        assertTrue("应记录游标重复日志: " + logs, logs.toString().contains("游标重复"));

        final int[] nullAttempts = {0};
        AccountBatchCollector.CollectResult nullResult = AccountBatchCollector.collect(
                cursor -> {
                    nullAttempts[0]++;
                    return null;
                }, 3, 1, null, () -> false);
        assertEquals("null 分页按失败重试一次", 2, nullAttempts[0]);
        assertEquals(0, nullResult.pagesLoaded);
        assertTrue("应返回明确错误: " + nullResult.error,
                nullResult.error.contains("分页返回为空"));
    }

    @Test
    public void bilibiliAccountMultiRoundRetryDedupeAndRiskControl() throws Exception {
        biliFailRemaining.set(2);
        BilibiliAdapter.Config config = biliConfig();
        List<String> logs = new ArrayList<>();
        AccountBatchCollector.CollectResult result = AccountBatchCollector.collect(
                cursor -> BilibiliAdapter.listAccount(
                        "https://space.bilibili.com/98765/video?spm=1", cursor, 2,
                        "", config, message -> logs.add(message)),
                2, 2, message -> logs.add(message), () -> false);
        assertEquals(2, result.pagesLoaded);
        assertEquals("", result.error);
        assertEquals(3, result.items.size());
        assertEquals(1, result.duplicates);
        assertEquals(3, biliPage1Requests.get());
        assertEquals(1, biliPage2Requests.get());
        assertEquals("BV1aa411c7mD", result.items.get(0).id);
        assertEquals("BV1bb411c7mD", result.items.get(1).id);
        assertEquals("BV1cc411c7mD", result.items.get(2).id);
        assertTrue(result.items.get(0).extra.optBoolean("needs_extract"));
        assertEquals(62000L, result.items.get(0).durationMs);
        assertTrue("分页失败应重试: " + logs, logs.toString().contains("重试"));

        // Risk control (-412) must be surfaced as an error, not bypassed.
        biliRiskControl = true;
        List<String> riskLogs = new ArrayList<>();
        AccountBatchCollector.CollectResult risk = AccountBatchCollector.collect(
                cursor -> BilibiliAdapter.listAccount(
                        "https://space.bilibili.com/98765/video", cursor, 2,
                        "", config, message -> riskLogs.add(message)),
                3, 2, message -> riskLogs.add(message), () -> false);
        assertEquals("第一页成功、第二页风控后停止", 1, risk.pagesLoaded);
        assertEquals(2, risk.items.size());
        assertTrue("应带出 -412 错误: " + risk.error, risk.error.contains("-412"));
        assertTrue(riskLogs.toString().contains("账号分页获取失败"));
        assertTrue("风控错误不可重试: " + riskLogs, riskLogs.toString().contains("不可重试"));
        assertEquals("第二页 -412 只请求 1 次（含前一轮共 2 次）", 2, biliPage2Requests.get());

        assertEquals("98765", BilibiliAdapter.parseMid("https://space.bilibili.com/98765/video"));
        assertTrue(TaskQueue.isAccountLink("https://space.bilibili.com/98765/video"));
        assertEquals("bilibili:space:98765",
                TaskQueue.canonicalKey("https://space.bilibili.com/98765?x=1"));
    }

    @Test
    public void accountExpansionAgainstExistingDirectLinkDedupesAndPreservesItems() {
        TaskQueue queue = new TaskQueue();
        TaskQueue.Entry direct = queue.addLink(
                "https://www.douyin.com/note/7800000000000000031", "douyin");
        TaskQueue.Entry account = queue.addLink(
                "https://www.douyin.com/user/SEC_TEST", "douyin");
        assertNotNull(direct);
        assertNotNull(account);
        assertTrue(account.account);

        ContentItem first = new ContentItem();
        first.platform = "douyin";
        first.id = "7800000000000000031";
        first.kind = "note";
        first.title = "重复图文";
        first.sourceUrl = "https://www.douyin.com/note/7800000000000000031";
        ContentItem second = new ContentItem();
        second.platform = "douyin";
        second.id = "7800000000000000032";
        second.kind = "video";
        second.title = "新增视频";
        second.author = "账号作者";
        second.sourceUrl = "https://www.douyin.com/video/7800000000000000032";

        List<TaskQueue.Entry> added = queue.expandAccount(account.key,
                new ArrayList<>(java.util.Arrays.asList(first, second, second)));
        assertEquals(1, added.size());
        assertEquals("账号占位应替换为新增作品，已存在直链跳过",
                2, queue.size());
        assertEquals("7800000000000000032", added.get(0).id);
        assertEquals("video", added.get(0).kind);
        assertEquals("账号作者", added.get(0).author);
    }
    @Test
    public void douyinAccountRequestUsesStandardParamsAndHeaders() throws Exception {
        Extractor extractor = douyinExtractor();
        AccountPage page = extractor.fetchAccountPage(
                "https://www.douyin.com/user/SEC_PARAMS", "123", 25, message -> {
                });
        assertEquals(0, page.items.size());
        assertTrue(lastDouyinQuery, lastDouyinQuery.contains("sec_uid=SEC_PARAMS"));
        assertTrue(lastDouyinQuery, lastDouyinQuery.contains("count=25"));
        assertTrue(lastDouyinQuery, lastDouyinQuery.contains("max_cursor=123"));
        assertTrue(lastDouyinQuery, lastDouyinQuery.contains("aid=1128"));
        assertEquals("https://www.douyin.com/user/SEC_PARAMS", lastDouyinReferer);
        assertTrue(lastDouyinAccept.contains("application/json"));
    }

    @Test
    public void douyinAccountRetryClassificationAvoidsRequestAmplification() throws Exception {
        Extractor extractor = douyinExtractor();
        // 403 is non-retryable: only one request even with retries=2.
        List<String> logs403 = new ArrayList<>();
        AccountBatchCollector.CollectResult forbidden = AccountBatchCollector.collect(
                cursor -> extractor.fetchAccountPage(
                        "https://www.douyin.com/user/SEC_403", cursor, 20,
                        message -> logs403.add(message)),
                3, 2, message -> logs403.add(message), () -> false);
        assertEquals(1, douyin403Requests.get());
        assertTrue(forbidden.error.contains("HTTP 403"));
        assertEquals(0, forbidden.items.size());
        assertTrue("403 不应重试: " + logs403, logs403.toString().contains("不可重试"));

        // 429 is retryable once and then succeeds.
        List<String> logs429 = new ArrayList<>();
        AccountBatchCollector.CollectResult limited = AccountBatchCollector.collect(
                cursor -> extractor.fetchAccountPage(
                        "https://www.douyin.com/user/SEC_429", cursor, 20,
                        message -> logs429.add(message)),
                3, 2, message -> logs429.add(message), () -> false);
        assertEquals(2, douyin429Requests.get());
        assertEquals("", limited.error);
        assertEquals(1, limited.items.size());
        assertEquals("7800000000000000401", limited.items.get(0).id);
        assertTrue(logs429.toString().contains("第 2 次重试"));

        // Business status_code != 0 is non-retryable.
        AccountBatchCollector.CollectResult status = AccountBatchCollector.collect(
                cursor -> extractor.fetchAccountPage(
                        "https://www.douyin.com/user/SEC_STATUS", cursor, 20, message -> {
                        }),
                3, 2, null, () -> false);
        assertEquals(1, douyinStatusRequests.get());
        assertTrue(status.error.contains("status_code=8"));

        // HTML verification page is reported clearly and not retried or bypassed.
        AccountBatchCollector.CollectResult html = AccountBatchCollector.collect(
                cursor -> extractor.fetchAccountPage(
                        "https://www.douyin.com/user/SEC_HTML", cursor, 20, message -> {
                        }),
                3, 2, null, () -> false);
        assertEquals(1, douyinHtmlRequests.get());
        assertTrue(html.error.contains("验证内容"));
    }
}
