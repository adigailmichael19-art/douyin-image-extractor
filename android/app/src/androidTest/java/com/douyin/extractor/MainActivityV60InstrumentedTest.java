package com.douyin.extractor;

import android.content.Intent;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * On-device tests for 6.0: platform capability hint, task queue card, Bilibili
 * extraction/account batch, duplicate detection, pause/resume and settings.
 */
public class MainActivityV60InstrumentedTest extends MainActivityTestBase {

    private final List<MockHttpServer> servers = new ArrayList<>();
    private MockHttpServer biliServer;
    private String biliBase;
    private volatile boolean failView = false;
    private volatile long mediaDelayMs = 0L;
    private final AtomicInteger pauseRequests = new AtomicInteger();
    private volatile int videoDropCount = 0;
    private final AtomicInteger spacePageRequests = new AtomicInteger();
    private final byte[] mediaBytes = patternBytes(4096, 3);

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        grantStoragePermission();
        MainActivity.extractorConfigOverride = null;
        MainActivity.bilibiliConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        failView = false;
        mediaDelayMs = 0L;
        videoDropCount = 0;
        onMain(() -> {
            settingsResetForTest();
            activity.history().clearAll();
            activity.history().history().clear();
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            activity.taskQueue().reset();
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        waitUntil(() -> activity.findViewById(R.id.panel_extract).getAlpha() == 1f, 5000);
    }

    @Override
    protected void tearDown() throws Exception {
        dismissDialogs();
        onMain(() -> {
            activity.settings().setConcurrencyCap(4);
            activity.settings().setAccountMaxPages(3);
            activity.settings().setDownloadMusic(true);
            activity.settings().setSelectiveDownload(false);
            activity.history().clearAll();
            activity.history().history().clear();
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        MainActivity.extractorConfigOverride = null;
        MainActivity.bilibiliConfigOverride = null;
        for (MockHttpServer server : servers) {
            server.close();
        }
        servers.clear();
        biliServer = null;
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        super.tearDown();
    }

    private void settingsResetForTest() {
        activity.settings().setConcurrencyCap(4);
        activity.settings().setAccountMaxPages(3);
        activity.settings().setDownloadMusic(true);
        activity.settings().setSelectiveDownload(false);
    }

    private void grantStoragePermission() {
        try {
            ParcelFileDescriptor descriptor = getInstrumentation().getUiAutomation()
                    .executeShellCommand("pm grant com.douyin.extractor "
                            + "android.permission.WRITE_EXTERNAL_STORAGE");
            try (InputStream input = new ParcelFileDescriptor.AutoCloseInputStream(descriptor)) {
                byte[] buffer = new byte[256];
                while (input.read(buffer) != -1) {
                    // drain
                }
            }
        } catch (IOException | RuntimeException ignored) {
            // Already granted during install.
        }
        SystemClock.sleep(200);
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
        getInstrumentation().waitForIdleSync();
    }

    private static void deleteTree(File file) {
        if (file == null || !file.exists()) {
            return;
        }
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteTree(child);
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private File albumDirectory(String type) {
        return new File(Environment.getExternalStoragePublicDirectory(type),
                "DouyinExtractor");
    }

    private void setInput(String text) {
        onMain(() -> {
            EditText input = activity.findViewById(R.id.links_input);
            input.setText(text);
            input.setSelection(input.getText().length());
        });
    }

    private void expandAdvanced() {
        onMain(() -> {
            View panel = activity.findViewById(R.id.advanced_panel);
            if (panel.getVisibility() != View.VISIBLE) {
                activity.findViewById(R.id.advanced_toggle).performClick();
            }
        });
    }

    private static byte[] patternBytes(int size, int seed) {
        byte[] out = new byte[size];
        for (int i = 0; i < size; i++) {
            out[i] = (byte) ((i * 31 + seed) & 0xff);
        }
        return out;
    }

    private void installBilibiliServer() throws Exception {
        biliServer = new MockHttpServer(this::handleBili);
        servers.add(biliServer);
        biliBase = biliServer.baseUrl();
        BilibiliAdapter.Config config = new BilibiliAdapter.Config();
        config.apiBase = biliBase;
        config.webBase = biliBase;
        config.spaceBase = biliBase;
        config.timeoutMs = 8000;
        MainActivity.bilibiliConfigOverride = config;
    }

    private MockHttpServer.Response handleBili(MockHttpServer.Request request)
            throws IOException {
        String path = request.path;
        if (path.equals("/x/web-interface/view")) {
            if (failView) {
                return MockHttpServer.Response.of(200, "application/json",
                        "{\"code\":-404,\"message\":\"啥都木有\",\"data\":null}");
            }
            String bvid = queryParam(request.query, "bvid");
            if (bvid.isEmpty()) {
                bvid = "BV1xx411c7mD";
            }
            try {
                JSONObject data = new JSONObject();
                data.put("bvid", bvid);
                data.put("aid", 123456);
                data.put("title", "6.0 测试视频 " + bvid);
                data.put("desc", "bilibili test");
                data.put("pic", "//i0.hdslb.com/cover.jpg");
                data.put("duration", 62);
                JSONObject owner = new JSONObject();
                owner.put("name", "测试UP主");
                owner.put("mid", 98765);
                data.put("owner", owner);
                JSONObject stat = new JSONObject();
                stat.put("view", 1234);
                stat.put("like", 99);
                data.put("stat", stat);
                JSONObject page = new JSONObject();
                page.put("cid", 9001);
                page.put("page", 1);
                page.put("part", "P1");
                page.put("duration", 62);
                data.put("pages", new JSONArray().put(page));
                JSONObject root = new JSONObject();
                root.put("code", 0);
                root.put("data", data);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
        if (path.equals("/x/player/playurl")) {
            try {
                JSONObject video = new JSONObject();
                video.put("codecid", 7);
                video.put("bandwidth", 1000);
                video.put("baseUrl", biliBase + "/media/video.m4s");
                JSONObject audio = new JSONObject();
                audio.put("bandwidth", 500);
                audio.put("baseUrl", biliBase + "/media/audio.m4s");
                JSONObject dash = new JSONObject();
                dash.put("video", new JSONArray().put(video));
                dash.put("audio", new JSONArray().put(audio));
                JSONObject data = new JSONObject();
                data.put("dash", dash);
                JSONObject root = new JSONObject();
                root.put("code", 0);
                root.put("data", data);
                return MockHttpServer.Response.of(200, "application/json", root.toString());
            } catch (Exception e) {
                throw new IOException(e);
            }
        }
        if (path.equals("/media/video.m4s") || path.equals("/media/audio.m4s")) {
            if (path.endsWith("video.m4s") && pauseRequests.get() > 0) {
                pauseRequests.decrementAndGet();
            }
            if (path.endsWith("video.m4s") && videoDropCount > 0) {
                videoDropCount--;
                throw new IOException("simulated network drop");
            }
            if (mediaDelayMs > 0) {
                try {
                    Thread.sleep(mediaDelayMs);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
            return serveBytes(request, mediaBytes, path.contains("video"));
        }
        if (path.equals("/x/space/arc/search")) {
            try {
                spacePageRequests.incrementAndGet();
                boolean second = request.query.contains("pn=2");
                JSONArray vlist = new JSONArray();
                if (!second) {
                    vlist.put(videoRow("BV1aa411c7mD", "第一页 A"));
                    vlist.put(videoRow("BV1bb411c7mD", "第一页 B"));
                } else {
                    vlist.put(videoRow("BV1bb411c7mD", "重复 B"));
                    vlist.put(videoRow("BV1cc411c7mD", "第二页 C"));
                }
                JSONObject page = new JSONObject();
                page.put("count", 22);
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
                throw new IOException(e);
            }
        }
        return MockHttpServer.Response.of(404, "text/plain", "");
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

    private static String queryParam(String query, String name) {
        if (query == null) {
            return "";
        }
        for (String part : query.split("&")) {
            int eq = part.indexOf('=');
            if (eq > 0 && part.substring(0, eq).equals(name)) {
                return part.substring(eq + 1);
            }
        }
        return "";
    }

    private MockHttpServer.Response serveBytes(MockHttpServer.Request request, byte[] data) {
        return serveBytes(request, data, true);
    }

    private MockHttpServer.Response serveBytes(MockHttpServer.Request request, byte[] data,
                                                boolean allowRange) {
        String range = request.header("range");
        if (allowRange && range != null && range.startsWith("bytes=")) {
            String spec = range.substring("bytes=".length());
            int dash = spec.indexOf('-');
            if (dash >= 0) {
                int start;
                int end;
                try {
                    start = spec.substring(0, dash).isEmpty()
                            ? 0 : Integer.parseInt(spec.substring(0, dash).trim());
                    end = spec.substring(dash + 1).isEmpty()
                            ? data.length - 1
                            : Integer.parseInt(spec.substring(dash + 1).trim());
                } catch (NumberFormatException e) {
                    start = 0;
                    end = data.length - 1;
                }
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
            }
        }
        MockHttpServer.Response res = MockHttpServer.Response.ofBytes(
                200, "application/octet-stream", data);
        res.header("Accept-Ranges", "bytes");
        return res;
    }

    private List<File> workDirs() {
        File[] files = activity.galleryRoot().listFiles(File::isDirectory);
        List<File> out = new ArrayList<>();
        if (files != null) {
            out.addAll(Arrays.asList(files));
        }
        return out;
    }

    private List<TaskQueue.Entry> queueSnapshot() {
        return activity.taskQueue().snapshot();
    }

    // ------------------------------------------------------------------
    // 1. 6.0 控件与设置持久化
    // ------------------------------------------------------------------

    public void testUpgradedControlsAndSettingsPersist() {
        assertEquals(View.VISIBLE, visibility(R.id.platform_capability_hint));
        assertTrue(text(R.id.platform_capability_hint).contains("B站"));
        assertTrue(text(R.id.platform_capability_hint).contains("原声"));
        assertEquals(View.VISIBLE, visibility(R.id.queue_card));
        assertEquals("暂无任务", text(R.id.queue_summary));
        assertEquals(View.GONE, visibility(R.id.pause_button));

        expandAdvanced();
        assertEquals(View.VISIBLE, visibility(R.id.download_music));
        CheckBox music = activity.findViewById(R.id.download_music);
        assertTrue(music.isChecked());
        onMain(() -> activity.findViewById(R.id.download_music).performClick());
        assertFalse(activity.settings().downloadMusic());
        assertFalse(AppSettings.from(activity).downloadMusic());
        onMain(() -> activity.findViewById(R.id.download_music).performClick());
        assertTrue(activity.settings().downloadMusic());

        onMain(() -> {
            activity.showTab(MainActivity.TAB_SETTINGS);
            activity.findViewById(R.id.concurrency_cap_button).performClick();
        });
        assertEquals(6, activity.settings().concurrencyCap());
        assertTrue(text(R.id.concurrency_cap_button).contains("6"));
        onMain(() -> activity.findViewById(R.id.concurrency_cap_button).performClick());
        assertEquals(2, activity.settings().concurrencyCap());
        onMain(() -> activity.findViewById(R.id.concurrency_cap_button).performClick());
        assertEquals(4, activity.settings().concurrencyCap());
        assertEquals(4, AppSettings.from(activity).concurrencyCap());

        onMain(() -> activity.findViewById(R.id.account_pages_button).performClick());
        assertEquals(5, activity.settings().accountMaxPages());
        assertTrue(text(R.id.account_pages_button).contains("5"));
        onMain(() -> activity.findViewById(R.id.account_pages_button).performClick());
        assertEquals(1, activity.settings().accountMaxPages());
        onMain(() -> activity.findViewById(R.id.account_pages_button).performClick());
        assertEquals(3, activity.settings().accountMaxPages());
        assertEquals(3, AppSettings.from(activity).accountMaxPages());
    }

    // ------------------------------------------------------------------
    // 2. B 站单视频提取 + 音乐原声
    // ------------------------------------------------------------------

    public void testBilibiliVideoExtractionWithOriginalAudio() throws Exception {
        installBilibiliServer();
        setInput("https://www.bilibili.com/video/BV1xx411c7mD?spm_id_from=333");
        click(R.id.extract_button);
        assertTrue("应显示暂停按钮", waitUntil(
                () -> activity.findViewById(R.id.pause_button).getVisibility() == View.VISIBLE,
                30000));
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertTrue("状态应全部成功: " + text(R.id.status_view) + "\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        List<File> works = workDirs();
        assertEquals("应生成一个作品目录", 1, works.size());
        File work = works.get(0);
        assertTrue("应保存 video.mp4", new File(work, "video.mp4").length() == 4096L);
        assertTrue("应保存原声 music.m4a", new File(work, "music.m4a").length() == 4096L);
        JSONObject info = new JSONObject(new String(Files.readAllBytes(
                new File(work, "info.json").toPath()), StandardCharsets.UTF_8));
        assertEquals("bilibili", info.optString("platform"));
        assertEquals("https://www.bilibili.com/video/BV1xx411c7mD",
                info.optString("source_url"));
        assertEquals("6.0 测试视频 BV1xx411c7mD", info.optString("title"));

        List<TaskQueue.Entry> queue = queueSnapshot();
        assertEquals(1, queue.size());
        assertEquals(TaskQueue.STATUS_COMPLETED, queue.get(0).status);
        assertTrue(text(R.id.queue_summary).contains("共 1 条"));
        assertTrue(text(R.id.queue_summary).contains("完成 1"));
        assertEquals(1, activity.history().history().size());
        assertTrue(activity.history().history().list().get(0).durationMs > 0);
        assertEquals(View.VISIBLE, visibility(R.id.extract_button));
        assertEquals(View.GONE, visibility(R.id.pause_button));
    }

    // ------------------------------------------------------------------
    // 3. 同一账号分页批量提取 + 去重
    // ------------------------------------------------------------------

    public void testBilibiliAccountBatchPaginatesAndDeduplicates() throws Exception {
        installBilibiliServer();
        spacePageRequests.set(0);
        setInput("https://space.bilibili.com/98765/video");
        click(R.id.extract_button);
        waitForExtractionFinished(180000);
        dismissDialogs();

        assertTrue("状态应全部成功: " + text(R.id.status_view) + "\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        assertEquals("账号分页应读取两页", 2, spacePageRequests.get());
        List<TaskQueue.Entry> queue = queueSnapshot();
        assertEquals("跨页去重后应有 3 个作品", 3, queue.size());
        for (TaskQueue.Entry entry : queue) {
            assertEquals(TaskQueue.STATUS_COMPLETED, entry.status);
        }
        assertEquals(3, workDirs().size());
        for (File dir : workDirs()) {
            assertEquals(4096L, new File(dir, "video.mp4").length());
            assertTrue(new File(dir, "music.m4a").exists());
        }
        assertEquals(3, activity.history().history().size());
        assertTrue(text(R.id.queue_summary).contains("共 3 条"));
        assertTrue(text(R.id.queue_summary).contains("完成 3"));
        assertTrue(text(R.id.log_view).contains("去重"));
        // Queue clear button should be visible for finished tasks.
        assertEquals(View.VISIBLE, visibility(R.id.queue_clear_button));
    }

    // ------------------------------------------------------------------
    // 4. 重复链接检测
    // ------------------------------------------------------------------

    public void testDuplicateLinksAreSkippedBeforeDownload() throws Exception {
        installBilibiliServer();
        setInput("https://www.bilibili.com/video/BV1xx411c7mD\n"
                + "https://www.bilibili.com/video/BV1xx411c7mD?from=duplicate");
        click(R.id.extract_button);
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertEquals("重复链接应只保留一个任务", 1, queueSnapshot().size());
        assertEquals(1, workDirs().size());
        assertTrue("日志应提示跳过重复链接: " + text(R.id.log_view),
                text(R.id.log_view).contains("跳过重复链接"));
        int viewRequests = 0;
        for (MockHttpServer.Request request : biliServer.requests()) {
            if (request.path.equals("/x/web-interface/view")) {
                viewRequests++;
            }
        }
        assertEquals("重复链接不应重复请求接口", 1, viewRequests);
    }

    // ------------------------------------------------------------------
    // 5. 暂停 / 继续
    // ------------------------------------------------------------------

    public void testPauseAndResumeDownload() throws Exception {
        installBilibiliServer();
        mediaDelayMs = 900L;
        pauseRequests.set(2);
        setInput("https://www.bilibili.com/video/BV1xx411c7mD");
        click(R.id.extract_button);
        assertTrue("应进入运行中并显示暂停按钮", waitUntil(() -> {
            if (activity.findViewById(R.id.pause_button).getVisibility() != View.VISIBLE) {
                return false;
            }
            List<TaskQueue.Entry> snapshot = queueSnapshot();
            return !snapshot.isEmpty()
                    && TaskQueue.STATUS_RUNNING.equals(snapshot.get(0).status);
        }, 30000));
        click(R.id.pause_button);
        assertTrue("暂停后应变为继续按钮",
                waitUntil(() -> text(R.id.pause_button).equals("继续"), 5000));
        assertTrue("应记录暂停状态", activity.isPauseRequested());
        assertEquals("已暂停", text(R.id.status_view));
        assertTrue("暂停期间任务仍在进行中",
                activity.findViewById(R.id.extract_button).getVisibility() == View.GONE);
        assertTrue("队列条目应显示已暂停", waitUntil(() -> {
            List<TaskQueue.Entry> snapshot = queueSnapshot();
            return !snapshot.isEmpty()
                    && TaskQueue.STATUS_PAUSED.equals(snapshot.get(0).status);
        }, 5000));

        SystemClock.sleep(300);
        click(R.id.pause_button);
        assertTrue("继续后按钮应恢复为暂停",
                waitUntil(() -> text(R.id.pause_button).equals("暂停"), 5000));
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertTrue("状态应全部成功: " + text(R.id.status_view) + "\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        assertEquals(1, workDirs().size());
        assertEquals(4096L, new File(workDirs().get(0), "video.mp4").length());
        assertEquals(TaskQueue.STATUS_COMPLETED, queueSnapshot().get(0).status);
        assertTrue(text(R.id.log_view).contains("已暂停"));
        assertTrue(text(R.id.log_view).contains("继续任务"));
    }

    // ------------------------------------------------------------------
    // 6. 异常断网：媒体连接中断后自动重试并完成
    // ------------------------------------------------------------------

    public void testTransientNetworkDropRetriesVideoDownload() throws Exception {
        installBilibiliServer();
        videoDropCount = 2;
        setInput("https://www.bilibili.com/video/BV1xx411c7mD");
        click(R.id.extract_button);
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertTrue("断网重试后应全部成功: " + text(R.id.status_view) + "\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        assertEquals("两次模拟断连应已被重试消化", 0, videoDropCount);
        assertEquals(1, workDirs().size());
        assertEquals(4096L, new File(workDirs().get(0), "video.mp4").length());
        assertEquals(TaskQueue.STATUS_COMPLETED, queueSnapshot().get(0).status);
    }

    // ------------------------------------------------------------------
    // 7. 退出重进：历史与设置保留，队列恢复为空闲且不崩溃
    // ------------------------------------------------------------------

    public void testExitAndReenterKeepsSettingsHistoryAndFreshQueue() throws Exception {
        installBilibiliServer();
        setInput("https://www.bilibili.com/video/BV1xx411c7mD");
        click(R.id.extract_button);
        waitForExtractionFinished(120000);
        dismissDialogs();
        assertEquals(1, activity.history().history().size());

        onMain(() -> {
            activity.settings().setConcurrencyCap(6);
            activity.settings().setAccountMaxPages(5);
            activity.showTab(MainActivity.TAB_SETTINGS);
            activity.finish();
        });
        Intent intent = new Intent(getInstrumentation().getTargetContext(), MainActivity.class);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        MainActivity reopened = (MainActivity) getInstrumentation().startActivitySync(intent);
        try {
            getInstrumentation().waitForIdleSync();
            assertEquals(6, AppSettings.from(reopened).concurrencyCap());
            assertEquals(5, AppSettings.from(reopened).accountMaxPages());
            assertEquals("历史记录应持久化", 1, reopened.history().history().size());
            assertTrue("新会话任务队列应为空", reopened.taskQueue().snapshot().isEmpty());
            TextView summary = reopened.findViewById(R.id.queue_summary);
            assertEquals("暂无任务", summary.getText().toString());
            assertEquals(View.VISIBLE, reopened.findViewById(R.id.extract_button).getVisibility());
            assertTrue(reopened.findViewById(R.id.extract_button).isEnabled());
        } finally {
            getInstrumentation().runOnMainSync(reopened::finish);
            getInstrumentation().waitForIdleSync();
        }
    }

    // ------------------------------------------------------------------
    // 8. 平台失败提示不绕过风控
    // ------------------------------------------------------------------

    public void testBilibiliApiErrorMarksQueueFailed() throws Exception {
        installBilibiliServer();
        failView = true;
        setInput("https://www.bilibili.com/video/BV1xx411c7mD");
        click(R.id.extract_button);
        waitForExtractionFinished(60000);
        dismissDialogs();

        assertTrue("状态应显示失败: " + text(R.id.status_view),
                text(R.id.status_view).contains("失败"));
        List<TaskQueue.Entry> queue = queueSnapshot();
        assertEquals(1, queue.size());
        assertEquals(TaskQueue.STATUS_FAILED, queue.get(0).status);
        assertTrue("队列应展示失败原因: " + queue.get(0).error,
                queue.get(0).error.contains("-404"));
        assertTrue(text(R.id.queue_summary).contains("失败 1"));
        assertEquals("失败任务不应保存作品", 0, workDirs().size());
        assertEquals(View.VISIBLE, visibility(R.id.extract_button));
    }
}
