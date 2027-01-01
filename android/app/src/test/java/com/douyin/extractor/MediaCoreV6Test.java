package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * 6.0 JVM tests: unified content model, task queue dedupe/account expansion,
 * pagination collector retry & de-dup, Range/stream resumable downloader,
 * Bilibili public adapter and unified ContentSaver.
 */
public class MediaCoreV6Test {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private MockHttpServer server;
    private String base;
    private volatile boolean rangeEnabled = true;
    private volatile boolean allowStream = true;
    private final AtomicInteger flakyRequests = new AtomicInteger();
    private final AtomicInteger slowRequests = new AtomicInteger();
    private final byte[] fileBytes = patternBytes(12000, 7);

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

    private MockHttpServer.Response handle(MockHttpServer.Request request) throws java.io.IOException {
        String path = request.path;
        if (path.equals("/range.bin") || path.equals("/no-range.bin")) {
            return serveBytes(request, fileBytes, path.equals("/range.bin") && rangeEnabled);
        }
        if (path.equals("/flaky.bin")) {
            if (flakyRequests.incrementAndGet() <= 1) {
                return MockHttpServer.Response.of(500, "text/plain", "retry");
            }
            return serveBytes(request, fileBytes, true);
        }
        if (path.equals("/paused.bin")) {
            slowRequests.incrementAndGet();
            return serveBytes(request, fileBytes, true);
        }
        if (path.equals("/x/web-interface/view")) {
            if (request.query.contains("BAD")) {
                return MockHttpServer.Response.of(200, "application/json",
                        "{\"code\":-404,\"message\":\"啥都木有\",\"data\":null}");
            }
            try {
                JSONObject data = new JSONObject();
                data.put("bvid", "BV1xx411c7mD");
                data.put("aid", 123456);
                data.put("title", "开源视频解析测试");
                data.put("desc", "bilibili demo");
                data.put("pic", "//i0.hdslb.com/cover.jpg");
                data.put("duration", 123);
                JSONObject owner = new JSONObject();
                owner.put("name", "测试UP主");
                owner.put("mid", 98765);
                data.put("owner", owner);
                JSONObject stat = new JSONObject();
                stat.put("view", 1000);
                stat.put("like", 88);
                data.put("stat", stat);
                JSONObject page = new JSONObject();
                page.put("cid", 9001);
                page.put("page", 1);
                page.put("part", "P1");
                page.put("duration", 123);
                data.put("pages", new JSONArray().put(page));
                JSONObject root = new JSONObject();
                root.put("code", 0);
                root.put("data", data);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        }
        if (path.equals("/x/player/playurl")) {
            if (!allowStream) {
                return MockHttpServer.Response.of(200, "application/json",
                        "{\"code\":-403,\"message\":\"no stream\"}");
            }
            try {
                JSONObject h264 = new JSONObject();
                h264.put("codecid", 7);
                h264.put("bandwidth", 1000);
                h264.put("baseUrl", base + "/media/video.m4s");
                JSONArray backup = new JSONArray().put(base + "/media/video-backup.m4s");
                h264.put("backupUrl", backup);
                JSONObject hevc = new JSONObject();
                hevc.put("codecid", 12);
                hevc.put("bandwidth", 5000);
                hevc.put("baseUrl", base + "/media/hevc.m4s");
                JSONArray video = new JSONArray().put(hevc).put(h264);
                JSONObject audioLow = new JSONObject();
                audioLow.put("bandwidth", 100);
                audioLow.put("baseUrl", base + "/media/audio-low.m4s");
                JSONObject audioHigh = new JSONObject();
                audioHigh.put("bandwidth", 500);
                audioHigh.put("baseUrl", base + "/media/audio.m4s");
                JSONArray audios = new JSONArray().put(audioLow).put(audioHigh);
                JSONObject dash = new JSONObject();
                dash.put("video", video);
                dash.put("audio", audios);
                JSONObject data = new JSONObject();
                data.put("dash", dash);
                JSONObject root = new JSONObject();
                root.put("code", 0);
                root.put("data", data);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        }
        if (path.equals("/media/video.m4s") || path.equals("/media/audio.m4s")) {
            return serveBytes(request, patternBytes(4096, path.contains("video") ? 1 : 2), true);
        }
        if (path.equals("/x/space/arc/search")) {
            try {
                boolean second = request.query.contains("pn=2");
                JSONArray vlist = new JSONArray();
                if (!second) {
                    vlist.put(videoRow("BV1xx411c7mD", "第一页 A", "12:30"));
                    vlist.put(videoRow("BV1yy411c7mD", "第一页 B", "00:45"));
                } else {
                    vlist.put(videoRow("BV1yy411c7mD", "第一页 B（重复）", "00:45"));
                    vlist.put(videoRow("BV1zz411c7mD", "第二页 C", "03:05"));
                }
                JSONObject page = new JSONObject();
                page.put("count", 3);
                JSONObject list = new JSONObject();
                list.put("vlist", vlist);
                JSONObject data = new JSONObject();
                data.put("list", list);
                data.put("page", page);
                JSONObject root = new JSONObject();
                root.put("code", 0);
                root.put("data", data);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            } catch (Exception e) {
                throw new java.io.IOException(e);
            }
        }
        return MockHttpServer.Response.of(404, "text/plain", "");
    }

    private JSONObject videoRow(String bvid, String title, String length) throws Exception {
        JSONObject row = new JSONObject();
        row.put("bvid", bvid);
        row.put("title", title);
        row.put("author", "测试UP主");
        row.put("mid", 98765);
        row.put("pic", "//i0.hdslb.com/" + bvid + ".jpg");
        row.put("length", length);
        row.put("play", 123);
        return row;
    }

    private MockHttpServer.Response serveBytes(MockHttpServer.Request request, byte[] data,
                                                boolean supportRange) {
        String range = request.header("range");
        if (supportRange && range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length());
            int dash = spec.indexOf('-');
            if (dash >= 0) {
                try {
                    int start = spec.substring(0, dash).isEmpty()
                            ? 0 : Integer.parseInt(spec.substring(0, dash).trim());
                    int end = spec.substring(dash + 1).isEmpty()
                            ? data.length - 1 : Integer.parseInt(spec.substring(dash + 1).trim());
                    if (start >= data.length) {
                        MockHttpServer.Response res = MockHttpServer.Response.ofBytes(
                                416, "application/octet-stream", new byte[0]);
                        res.header("Content-Range", "bytes */" + data.length);
                        return res;
                    }
                    end = Math.min(end, data.length - 1);
                    byte[] slice = Arrays.copyOfRange(data, start, end + 1);
                    MockHttpServer.Response res = MockHttpServer.Response.ofBytes(
                            206, "application/octet-stream", slice);
                    res.header("Content-Range", "bytes " + start + "-" + end + "/" + data.length);
                    res.header("Accept-Ranges", "bytes");
                    return res;
                } catch (NumberFormatException ignored) {
                    // fall through to full response
                }
            }
        }
        MockHttpServer.Response res = MockHttpServer.Response.ofBytes(
                200, "application/octet-stream", data);
        res.header("Accept-Ranges", supportRange ? "bytes" : "none");
        return res;
    }

    private static byte[] patternBytes(int size, int seed) {
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) {
            out[i] = (byte) ((i * 31 + seed) & 0xff);
        }
        return out;
    }

    private BilibiliAdapter.Config biliConfig() {
        BilibiliAdapter.Config config = new BilibiliAdapter.Config();
        config.apiBase = base;
        config.webBase = base;
        config.spaceBase = base;
        config.timeoutMs = 5000;
        return config;
    }

    // ------------------------------------------------------------------
    // Unified model & task queue
    // ------------------------------------------------------------------

    @Test
    public void contentItemJsonRoundTripKeepsPlatformFields() throws Exception {
        ContentItem item = new ContentItem();
        item.id = "7710508486577620859";
        item.platform = ContentItem.PLATFORM_DOUYIN;
        item.kind = ContentItem.KIND_NOTE;
        item.title = "标题";
        item.author = "作者";
        item.authorId = "MS4w";
        item.sourceUrl = "https://www.douyin.com/note/7710508486577620859";
        item.imageCandidates.add(Arrays.asList("https://a/1.jpg", "https://b/1.jpg"));
        item.audioUrls.add("https://a/music.mp3");
        item.musicTitle = "原声";
        item.musicAuthor = "作者";
        item.durationMs = 15000L;
        item.extra.put("needs_extract", true);

        ContentItem restored = ContentItem.fromJson(new JSONObject(item.toJson().toString()));
        assertEquals(item.dedupeKey(), restored.dedupeKey());
        assertEquals(ContentItem.KIND_NOTE, restored.kind);
        assertEquals(2, restored.imageCandidates.get(0).size());
        assertEquals("原声", restored.musicTitle);
        assertEquals(15000L, restored.durationMs);
        assertTrue(restored.extra.optBoolean("needs_extract"));
    }

    @Test
    public void taskQueueDetectsPlatformsDuplicatesAndExpandsAccount() {
        TaskQueue queue = new TaskQueue();
        assertNotNull(queue.addLink("https://www.douyin.com/video/7710508486577620859?a=1",
                "douyin"));
        assertNull("同一抖音作品不同参数应判重",
                queue.addLink("https://www.douyin.com/video/7710508486577620859?from=copy",
                        "douyin"));
        TaskQueue.Entry bili = queue.addLink(
                "https://www.bilibili.com/video/BV1xx411c7mD?spm=1", "bilibili");
        assertNotNull(bili);
        assertEquals("bilibili:BV1xx411c7mD", bili.key);
        TaskQueue.Entry account = queue.addLink(
                "https://space.bilibili.com/98765/video", "bilibili");
        assertNotNull(account);
        assertTrue(account.account);
        assertEquals("bilibili:space:98765", account.key);

        ContentItem duplicate = new ContentItem();
        duplicate.platform = "bilibili";
        duplicate.id = "BV1xx411c7mD";
        duplicate.kind = "video";
        duplicate.title = "重复";
        ContentItem fresh = new ContentItem();
        fresh.platform = "bilibili";
        fresh.id = "BV1yy411c7mD";
        fresh.kind = "video";
        fresh.title = "新作品";
        fresh.author = "UP";
        fresh.sourceUrl = "https://www.bilibili.com/video/BV1yy411c7mD";
        List<TaskQueue.Entry> added = queue.expandAccount(account.key,
                Arrays.asList(duplicate, fresh));
        assertEquals(1, added.size());
        assertEquals("bilibili:BV1yy411c7mD", added.get(0).key);
        assertEquals("新作品", added.get(0).title);
        assertNull("账号占位条目应被替换", queue.get(account.key));

        queue.update(added.get(0).key, TaskQueue.STATUS_RUNNING, 0.4, "下载", "");
        queue.update(bili.key, TaskQueue.STATUS_COMPLETED, 1.0, "完成", "");
        assertEquals(1, queue.countByStatus(TaskQueue.STATUS_RUNNING));
        assertEquals(1, queue.countByStatus(TaskQueue.STATUS_COMPLETED));
        TaskQueue.Entry paused = queue.get(added.get(0).key);
        assertEquals(0.4, paused.progress, 0.0001);
        queue.markAllInFlight(TaskQueue.STATUS_RUNNING, TaskQueue.STATUS_PAUSED, "已暂停");
        assertEquals(1, queue.countByStatus(TaskQueue.STATUS_PAUSED));
        assertEquals(1, queue.clearTerminal());
        assertEquals(2, queue.size());
        assertFalse(queue.allTerminal());
    }

    @Test
    public void taskQueueDetectsAccountLinksAndDouyinUserKeys() {
        assertTrue(TaskQueue.isAccountLink("https://www.douyin.com/user/MS4wLjABAAAA?from=share"));
        assertEquals("douyin:user:MS4wLjABAAAA",
                TaskQueue.canonicalKey("https://www.douyin.com/user/MS4wLjABAAAA?x=1"));
        assertFalse(TaskQueue.isAccountLink(
                "https://www.douyin.com/video/7710508486577620859"));
        assertTrue(TaskQueue.isAccountLink("https://space.bilibili.com/123/video"));
        assertEquals("bilibili:av12345",
                TaskQueue.canonicalKey("https://www.bilibili.com/video/av12345"));
        assertEquals("douyin", TaskQueue.detectPlatform("3.21 复制打开抖音 https://v.douyin.com/x/"));
        assertEquals("bilibili", TaskQueue.detectPlatform("https://b23.tv/abc"));
    }

    // ------------------------------------------------------------------
    // Account pagination collector
    // ------------------------------------------------------------------

    @Test
    public void collectorPaginatesDedupesAndRetriesFailedPage() throws Exception {
        final int[] attempts = {0};
        AccountBatchCollector.PageLoader loader = cursor -> {
            AccountPage page = new AccountPage();
            if (cursor.isEmpty()) {
                attempts[0]++;
                if (attempts[0] == 1) {
                    throw new java.io.IOException("temporary page failure");
                }
                page.items.add(item("platform", "1"));
                page.items.add(item("platform", "2"));
                page.nextCursor = "2";
                page.hasMore = true;
            } else {
                page.items.add(item("platform", "2"));
                page.items.add(item("platform", "3"));
                page.hasMore = false;
            }
            return page;
        };
        AccountBatchCollector.CollectResult result = AccountBatchCollector.collect(
                loader, 5, 1, message -> {
                }, () -> false);
        assertEquals(2, result.pagesLoaded);
        assertEquals(2, attempts[0]);
        assertEquals(3, result.items.size());
        assertEquals(1, result.duplicates);
        assertEquals("", result.error);
        assertEquals("3", result.items.get(2).id);
    }

    @Test
    public void collectorStopsOnStopCheckAndRespectsMaxPages() throws Exception {
        final int[] loaded = {0};
        AccountBatchCollector.PageLoader loader = cursor -> {
            loaded[0]++;
            AccountPage page = new AccountPage();
            page.items.add(item("platform", String.valueOf(loaded[0])));
            page.nextCursor = String.valueOf(loaded[0] + 1);
            page.hasMore = true;
            return page;
        };
        AccountBatchCollector.CollectResult limited = AccountBatchCollector.collect(
                loader, 1, 0, null, () -> false);
        assertEquals(1, limited.pagesLoaded);
        assertEquals(1, limited.items.size());

        try {
            AccountBatchCollector.collect(loader, 5, 0, null, () -> true);
            fail("停止检查应立即中断分页");
        } catch (InterruptedException expected) {
            assertTrue(expected.getMessage().contains("停止"));
        }
    }

    // ------------------------------------------------------------------
    // Range / stream resumable downloader
    // ------------------------------------------------------------------

    @Test
    public void downloaderResumesExistingPartWithRange() throws Exception {
        File target = new File(folder.getRoot(), "resume.bin");
        File part = new File(folder.getRoot(), "resume.bin.part");
        byte[] head = Arrays.copyOf(fileBytes, 500);
        Files.write(part.toPath(), head);
        ResumableDownloader.Result result = ResumableDownloader.download(
                Collections.singletonList(base + "/range.bin"), target,
                new HashMap<>(), "test-agent", null, null, 0, 0L, 4096L);
        assertTrue(result.error, result.ok);
        assertTrue(result.rangeSupported);
        assertEquals(500L, result.resumedFrom);
        assertArrayEquals(fileBytes, Files.readAllBytes(target.toPath()));
        boolean sawRangeFrom500 = false;
        for (MockHttpServer.Request request : server.requests()) {
            String range = request.header("range");
            if ("/range.bin".equals(request.path) && range != null
                    && range.startsWith("bytes=500-")) {
                sawRangeFrom500 = true;
            }
        }
        assertTrue("应从已有 .part 长度 500 处请求 Range 续传: "
                + "resumedFrom=" + result.resumedFrom, sawRangeFrom500);
    }

    @Test
    public void downloaderFallsBackToStreamWhenRangeUnsupported() throws Exception {
        File target = new File(folder.getRoot(), "stream.bin");
        ResumableDownloader.Result result = ResumableDownloader.download(
                Collections.singletonList(base + "/no-range.bin"), target,
                new HashMap<>(), "test-agent", null, null, 0, 0L, 4096L);
        assertTrue(result.error, result.ok);
        assertFalse(result.rangeSupported);
        assertEquals(fileBytes.length, result.bytes);
        assertArrayEquals(fileBytes, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloaderRetriesTransientServerError() throws Exception {
        File target = new File(folder.getRoot(), "flaky.bin");
        ResumableDownloader.Result result = ResumableDownloader.download(
                Collections.singletonList(base + "/flaky.bin"), target,
                new HashMap<>(), "test-agent", null, null, 2, 0L, 4096L);
        assertTrue(result.error, result.ok);
        assertTrue("应发生至少一次重试请求", flakyRequests.get() >= 2);
        assertArrayEquals(fileBytes, Files.readAllBytes(target.toPath()));
    }

    @Test
    public void downloaderHonorsPauseGate() throws Exception {
        final AtomicBoolean paused = new AtomicBoolean(true);
        final AtomicBoolean stopped = new AtomicBoolean(false);
        ResumableDownloader.Gate gate = new ResumableDownloader.Gate() {
            @Override
            public boolean isStopped() {
                return stopped.get();
            }

            @Override
            public boolean isPaused() {
                return paused.get();
            }
        };
        File target = new File(folder.getRoot(), "paused.bin");
        final AtomicReference<ResumableDownloader.Result> holder = new AtomicReference<>();
        Thread worker = new Thread(() -> holder.set(ResumableDownloader.download(
                Collections.singletonList(base + "/paused.bin"), target,
                new HashMap<>(), "test-agent", null, gate, 0, 0L, 4096L)));
        worker.start();
        Thread.sleep(220L);
        assertNull("暂停期间不应完成下载", holder.get());
        paused.set(false);
        worker.join(4000L);
        assertFalse(worker.isAlive());
        assertNotNull(holder.get());
        assertTrue(holder.get().error, holder.get().ok);
        assertArrayEquals(fileBytes, Files.readAllBytes(target.toPath()));
    }

    // ------------------------------------------------------------------
    // Bilibili adapter
    // ------------------------------------------------------------------

    @Test
    public void bilibiliExtractParsesMetadataDashAndCanonicalUrl() throws Exception {
        ContentItem item = BilibiliAdapter.extract(
                "https://www.bilibili.com/video/BV1xx411c7mD?spm_id_from=333", "",
                biliConfig(), message -> {
                });
        assertEquals("bilibili", item.platform);
        assertEquals("video", item.kind);
        assertEquals("BV1xx411c7mD", item.id);
        assertEquals("开源视频解析测试", item.title);
        assertEquals("测试UP主", item.author);
        assertEquals("98765", item.authorId);
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD", item.sourceUrl);
        assertEquals("https://i0.hdslb.com/cover.jpg", item.coverUrl);
        assertEquals(123000L, item.durationMs);
        assertEquals(1000, item.stats.optInt("view"));
        assertEquals(base + "/media/video.m4s", item.videoUrls.get(0));
        assertEquals(base + "/media/video-backup.m4s", item.videoUrls.get(1));
        assertEquals(base + "/media/audio.m4s", item.audioUrls.get(0));
        assertEquals("9001", item.extra.optString("cid"));
        assertEquals(1, item.extra.optJSONArray("pages").length());
    }

    @Test
    public void bilibiliExtractReportsApiErrorWithoutBypass() throws Exception {
        try {
            BilibiliAdapter.extract("https://www.bilibili.com/video/BV1xx411cBAD", "",
                    biliConfig(), message -> {
                    });
            fail("API 返回 -404 时应抛出明确错误");
        } catch (Extractor.ExtractorException expected) {
            assertTrue(expected.getMessage(), expected.getMessage().contains("-404"));
        }
    }

    @Test
    public void bilibiliExtractKeepsMetadataWhenStreamUnavailable() throws Exception {
        allowStream = false;
        ContentItem item = BilibiliAdapter.extract(
                "https://www.bilibili.com/video/BV1xx411c7mD", "",
                biliConfig(), message -> {
                });
        assertEquals("开源视频解析测试", item.title);
        assertTrue(item.videoUrls.isEmpty());
        String streamError = item.extra.optString("stream_error", "");
        assertTrue("应保留失败原因: " + streamError, streamError.contains("403"));
    }

    @Test
    public void bilibiliAccountPaginationAndCollectorDedupe() throws Exception {
        AccountPage first = BilibiliAdapter.listAccount(
                "https://space.bilibili.com/98765/video", "", 2, "", biliConfig(),
                message -> {
                });
        assertTrue(first.hasMore);
        assertEquals("2", first.nextCursor);
        assertEquals(2, first.items.size());
        assertEquals("BV1xx411c7mD", first.items.get(0).id);
        assertTrue(first.items.get(0).extra.optBoolean("needs_extract"));
        assertEquals(750000L, first.items.get(0).durationMs);
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD",
                first.items.get(0).sourceUrl);

        AccountBatchCollector.CollectResult collected = AccountBatchCollector.collect(
                cursor -> BilibiliAdapter.listAccount(
                        "https://space.bilibili.com/98765/video", cursor, 2, "",
                        biliConfig(), message -> {
                        }), 3, 1, message -> {
                }, () -> false);
        assertEquals(2, collected.pagesLoaded);
        assertEquals(3, collected.items.size());
        assertEquals(1, collected.duplicates);
        assertEquals("", collected.error);
    }

    // ------------------------------------------------------------------
    // Unified ContentSaver
    // ------------------------------------------------------------------

    @Test
    public void contentSaverDownloadsBilibiliVideoAndAudioConcurrently() throws Exception {
        ContentItem item = BilibiliAdapter.extract(
                "https://www.bilibili.com/video/BV1xx411c7mD", "",
                biliConfig(), message -> {
                });
        File root = folder.newFolder("saved");
        ContentSaver.SaveResult saved = ContentSaver.save(item, root, message -> {
        }, true, true, true, null, 2, null);
        assertEquals(saved.error, 2, saved.ok);
        assertNotNull(saved.saveDir);
        assertEquals(1, saved.videoFiles.size());
        assertEquals("video.mp4", saved.videoFiles.get(0).getName());
        assertEquals(1, saved.audioFiles.size());
        assertEquals("music.m4a", saved.audioFiles.get(0).getName());
        assertEquals(4096L, saved.videoFiles.get(0).length());
        assertEquals(4096L, saved.audioFiles.get(0).length());
        JSONObject info = new JSONObject(new String(Files.readAllBytes(
                new File(saved.saveDir, "info.json").toPath()), StandardCharsets.UTF_8));
        assertEquals("bilibili", info.optString("platform"));
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD",
                info.optString("source_url"));
        assertTrue(info.optString("saved_at").length() > 0);
        String caption = new String(Files.readAllBytes(
                new File(saved.saveDir, "caption.txt").toPath()), StandardCharsets.UTF_8);
        assertTrue(caption.contains("平台: bilibili"));
        assertTrue(caption.contains("BV1xx411c7mD"));
    }

    @Test
    public void contentSaverSelectiveImagesKeepOriginalOrder() throws Exception {
        ContentItem item = new ContentItem();
        item.id = "note-1";
        item.platform = ContentItem.PLATFORM_DOUYIN;
        item.kind = ContentItem.KIND_NOTE;
        item.title = "选择性下载";
        item.imageCandidates.add(Collections.singletonList(base + "/range.bin"));
        item.imageCandidates.add(Collections.singletonList(base + "/range.bin"));
        item.imageCandidates.add(Collections.singletonList(base + "/range.bin"));
        File root = folder.newFolder("selective");
        ContentSaver.SaveResult saved = ContentSaver.save(item, root, message -> {
        }, true, false, false, new int[]{0, 2}, 2, null);
        assertEquals(saved.error, 2, saved.ok);
        assertEquals(2, saved.imageFiles.size());
        List<String> names = new ArrayList<>();
        for (File file : saved.imageFiles) {
            names.add(file.getName());
        }
        Collections.sort(names);
        assertEquals(Arrays.asList("001.jpg", "003.jpg"), names);
    }

    private static ContentItem item(String platform, String id) {
        ContentItem item = new ContentItem();
        item.platform = platform;
        item.id = id;
        item.kind = ContentItem.KIND_VIDEO;
        item.title = "t" + id;
        item.sourceUrl = "https://example.test/" + platform + "/" + id;
        return item;
    }
}
