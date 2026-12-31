package com.douyin.extractor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Environment;
import android.os.SystemClock;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * On-device tests for the 3.0 upgrade: bottom-tab pill state, search and sort
 * on 图库 / 视频库 / 文件, the 「最近提取」 history card, Settings 「检查更新」,
 * the video player's fullscreen toggle and the image viewer's double-tap zoom
 * and pan bounds, plus the night-mode palette.
 */
public class MainActivityV30InstrumentedTest extends MainActivityTestBase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        resetState();
        wipeFiles();
        onMain(this::clearHistory);
        onMain(() -> activity.showTab(MainActivity.TAB_EXTRACT));
        assertTrue("提取页应完全显示", waitUntil(() -> {
            View panel = activity.findViewById(R.id.panel_extract);
            return panel.getAlpha() == 1f && panel.getTranslationY() == 0f;
        }, 5000));
    }

    @Override
    protected void tearDown() throws Exception {
        MainActivity.extractorConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        resetState();
        wipeFiles();
        onMain(this::clearHistory);
        super.tearDown();
    }

    private void resetState() {
        onMain(() -> {
            activity.gallery().searchView().setText("");
            activity.videos().searchView().setText("");
            activity.files().searchView().setText("");
            activity.gallery().setSortMode(ListQuery.SortMode.DEFAULT);
            activity.videos().setSortMode(ListQuery.SortMode.DEFAULT);
            activity.files().setSortMode(ListQuery.SortMode.DEFAULT);
            activity.history().clearAll();
        });
    }

    private void clearHistory() {
        activity.history().clearAll();
        activity.history().history().clear();
    }

    private void wipeFiles() {
        deleteChildren(activity.galleryRoot());
        deleteChildren(activity.pdfDirectory());
        deleteChildren(new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), "DouyinExtractor"));
        deleteChildren(new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MOVIES), "DouyinExtractor"));
    }

    // ------------------------------------------------------------------
    // 1. 底部导航选中胶囊
    // ------------------------------------------------------------------

    public void testSelectedTabCarriesPillState() {
        assertTrue("初始应选中提取页签", onMain(() -> activity.findViewById(R.id.tab_extract).isSelected()));
        assertFalse(onMain(() -> activity.findViewById(R.id.tab_gallery).isSelected()));

        clickView(R.id.tab_videos);
        assertTrue(onMain(() -> activity.findViewById(R.id.tab_videos).isSelected()));
        assertFalse(onMain(() -> activity.findViewById(R.id.tab_extract).isSelected()));

        clickView(R.id.tab_settings);
        assertTrue(onMain(() -> activity.findViewById(R.id.tab_settings).isSelected()));
        assertFalse(onMain(() -> activity.findViewById(R.id.tab_videos).isSelected()));

        clickView(R.id.tab_extract);
        assertTrue(onMain(() -> activity.findViewById(R.id.tab_extract).isSelected()));
        assertFalse(onMain(() -> activity.findViewById(R.id.tab_settings).isSelected()));
    }

    // ------------------------------------------------------------------
    // 2-3. 图库搜索与排序
    // ------------------------------------------------------------------

    private File writeWork(String dirName, String desc, String author, int mediaBytes,
                           String extension, long modified) throws IOException {
        File dir = new File(activity.galleryRoot(), dirName);
        assertTrue(dir.exists() || dir.mkdirs());
        String id = dirName.substring(dirName.lastIndexOf('_') + 1);
        writeFile(new File(dir, "info.json"),
                "{\"desc\":\"" + desc + "\",\"author\":\"" + author + "\",\"aweme_id\":\""
                        + id + "\"}", modified);
        File media = new File(dir, "001" + extension);
        try (FileOutputStream output = new FileOutputStream(media)) {
            output.write(new byte[mediaBytes]);
        }
        assertTrue(media.setLastModified(modified));
        assertTrue(dir.setLastModified(modified));
        return dir;
    }

    private void createGalleryWorks() throws IOException {
        // newest -> oldest: Zulu (small), Mike (middle), Alpha (large, author 小海)
        writeWork("旧作品_1001", "Alpha", "小海", 5000, ".jpg", 1000L);
        writeWork("新作品_1002", "Zulu", "作者乙", 100, ".jpg", 3000L);
        writeWork("中作品_1003", "Mike", "作者丙", 2500, ".jpg", 2000L);
    }

    public void testGallerySearchFiltersByTitleAuthorAndFolderName() throws Exception {
        createGalleryWorks();
        clickView(R.id.tab_gallery);
        assertEquals(3, activity.gallery().workCount());

        onMain(() -> activity.gallery().searchView().setText("zulu"));
        assertEquals("按标题搜索（忽略大小写）", 1, activity.gallery().workCount());
        assertEquals("Zulu", activity.gallery().workAt(0).title);

        onMain(() -> activity.gallery().searchView().setText("小海"));
        assertEquals("按作者搜索", 1, activity.gallery().workCount());
        assertEquals("Alpha", activity.gallery().workAt(0).title);

        onMain(() -> activity.gallery().searchView().setText("中作品"));
        assertEquals("按文件夹名搜索", 1, activity.gallery().workCount());
        assertEquals("Mike", activity.gallery().workAt(0).title);

        onMain(() -> activity.gallery().searchView().setText("完全不存在的关键词"));
        assertEquals(0, activity.gallery().workCount());
        assertEquals("没有匹配的结果", text(R.id.gallery_empty));
        assertEquals(View.VISIBLE, visibility(R.id.gallery_empty));
        assertEquals("汇总仍按全部作品统计", 3, activity.gallery().totalWorkCount());
        assertTrue(text(R.id.gallery_summary).startsWith("3 个作品"));

        onMain(() -> activity.gallery().searchView().setText(""));
        assertEquals(3, activity.gallery().workCount());
        assertEquals(View.VISIBLE, visibility(R.id.work_list));
    }

    public void testGallerySortChipCyclesAndReorders() throws Exception {
        createGalleryWorks();
        clickView(R.id.tab_gallery);
        // 默认：最新在前 -> Zulu, Mike, Alpha
        assertEquals("Zulu", activity.gallery().workAt(0).title);
        assertEquals("排序：默认", activity.gallery().sortButton().getText().toString());

        clickView(R.id.gallery_sort);
        assertEquals(ListQuery.SortMode.RECENT, activity.gallery().sortMode());
        assertEquals("排序：最新", activity.gallery().sortButton().getText().toString());
        assertEquals("Zulu", activity.gallery().workAt(0).title);
        assertEquals(ListQuery.SortMode.RECENT, activity.settings().gallerySort());

        clickView(R.id.gallery_sort);
        assertEquals(ListQuery.SortMode.NAME, activity.gallery().sortMode());
        assertEquals("排序：名称", activity.gallery().sortButton().getText().toString());
        assertEquals("Alpha", activity.gallery().workAt(0).title);
        assertEquals("Mike", activity.gallery().workAt(1).title);
        assertEquals("Zulu", activity.gallery().workAt(2).title);

        clickView(R.id.gallery_sort);
        assertEquals(ListQuery.SortMode.SIZE, activity.gallery().sortMode());
        assertEquals("Alpha", activity.gallery().workAt(0).title);
        assertEquals("Mike", activity.gallery().workAt(1).title);
        assertEquals("Zulu", activity.gallery().workAt(2).title);

        clickView(R.id.gallery_sort);
        assertEquals(ListQuery.SortMode.DEFAULT, activity.gallery().sortMode());
        assertEquals("排序：默认", activity.gallery().sortButton().getText().toString());
        assertEquals("Zulu", activity.gallery().workAt(0).title);
    }

    // ------------------------------------------------------------------
    // 4. 视频库搜索与排序
    // ------------------------------------------------------------------

    private void createVideos() throws IOException {
        writeWork("作品视频_7101", "Zulu Video", "小海", 1000, ".mp4", 3000L);
        writeWork("作品视频_7102", "Alpha Video", "阿城", 4000, ".mp4", 1000L);
    }

    public void testVideoLibrarySearchAndSort() throws Exception {
        createVideos();
        clickView(R.id.tab_videos);
        assertEquals(2, activity.videos().entryCount());
        assertEquals("默认最新在前", "Zulu Video", activity.videos().entryAt(0).title);
        assertEquals("排序：默认", activity.videos().sortButton().getText().toString());

        onMain(() -> activity.videos().searchView().setText("小海"));
        assertEquals("按作者过滤", 1, activity.videos().entryCount());
        assertEquals("Zulu Video", activity.videos().entryAt(0).title);

        onMain(() -> activity.videos().searchView().setText("不存在"));
        assertEquals(0, activity.videos().entryCount());
        assertEquals("没有匹配的结果", text(R.id.videos_empty));
        assertEquals(View.VISIBLE, visibility(R.id.videos_empty));
        assertEquals(2, activity.videos().totalEntryCount());

        onMain(() -> activity.videos().searchView().setText(""));
        assertEquals(2, activity.videos().entryCount());

        clickView(R.id.videos_sort);
        assertEquals(ListQuery.SortMode.RECENT, activity.videos().sortMode());
        assertEquals("排序：最新", activity.videos().sortButton().getText().toString());

        clickView(R.id.videos_sort);
        assertEquals(ListQuery.SortMode.NAME, activity.videos().sortMode());
        assertEquals("排序：名称", activity.videos().sortButton().getText().toString());
        assertEquals("Alpha Video", activity.videos().entryAt(0).title);
        assertEquals("Zulu Video", activity.videos().entryAt(1).title);

        clickView(R.id.videos_sort);
        assertEquals(ListQuery.SortMode.SIZE, activity.videos().sortMode());
        assertEquals("Alpha Video", activity.videos().entryAt(0).title);

        clickView(R.id.videos_sort);
        assertEquals(ListQuery.SortMode.DEFAULT, activity.videos().sortMode());
        assertEquals("排序：默认", activity.videos().sortButton().getText().toString());
        assertEquals("Zulu Video", activity.videos().entryAt(0).title);
    }

    // ------------------------------------------------------------------
    // 5. 文件页搜索与排序
    // ------------------------------------------------------------------

    private void createPdfs() throws IOException {
        File dir = activity.pdfDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        writeFile(new File(dir, "a.pdf"), new byte[3000], 1000L);
        writeFile(new File(dir, "z.pdf"), new byte[1000], 3000L);
    }

    public void testFileManagerSearchAndSort() throws Exception {
        createPdfs();
        clickView(R.id.tab_files);
        assertEquals(2, activity.files().entryCount());
        assertEquals("默认顺序：较新的 z.pdf 在前", "z.pdf", activity.files().entryAt(0).name);
        assertEquals("排序：默认", activity.files().sortButton().getText().toString());

        onMain(() -> activity.files().searchView().setText("a.pdf"));
        assertEquals(1, activity.files().entryCount());
        assertEquals("a.pdf", activity.files().entryAt(0).name);

        onMain(() -> activity.files().searchView().setText("找不到"));
        assertEquals(0, activity.files().entryCount());
        assertEquals("没有匹配的结果", text(R.id.files_empty));
        assertEquals(View.VISIBLE, visibility(R.id.files_empty));

        onMain(() -> activity.files().searchView().setText(""));
        assertEquals(2, activity.files().entryCount());

        clickView(R.id.files_sort);
        assertEquals(ListQuery.SortMode.RECENT, activity.files().sortMode());
        assertEquals("排序：最新", activity.files().sortButton().getText().toString());
        assertEquals("z.pdf", activity.files().entryAt(0).name);

        clickView(R.id.files_sort);
        assertEquals(ListQuery.SortMode.NAME, activity.files().sortMode());
        assertEquals("排序：名称", activity.files().sortButton().getText().toString());
        assertEquals("a.pdf", activity.files().entryAt(0).name);
        assertEquals("z.pdf", activity.files().entryAt(1).name);

        clickView(R.id.files_sort);
        assertEquals(ListQuery.SortMode.SIZE, activity.files().sortMode());
        assertEquals("a.pdf", activity.files().entryAt(0).name);

        clickView(R.id.files_sort);
        assertEquals(ListQuery.SortMode.DEFAULT, activity.files().sortMode());
        assertEquals("z.pdf", activity.files().entryAt(0).name);
    }

    // ------------------------------------------------------------------
    // 6-8. 提取历史
    // ------------------------------------------------------------------

    public void testHistoryCardCollapsesToFiveAndExpands() {
        assertEquals(View.GONE, visibility(R.id.history_card));
        onMain(() -> {
            for (int i = 1; i <= 6; i++) {
                activity.history().record("https://example.com/" + i, "900" + i,
                        "作品标题 " + i, "作者" + i, true, "");
            }
        });
        assertEquals(View.VISIBLE, visibility(R.id.history_card));
        LinearLayout rows = activity.history().rows();
        assertEquals(5, rows.getChildCount());
        assertEquals(View.VISIBLE, activity.history().expandButton().getVisibility());
        assertEquals("展开全部", activity.history().expandButton().getText().toString());
        assertEquals("作品标题 6",
                ((TextView) rows.getChildAt(0).findViewById(R.id.history_item_title)).getText().toString());
        String meta = ((TextView) rows.getChildAt(0).findViewById(R.id.history_item_meta))
                .getText().toString();
        assertTrue(meta, meta.contains("作者6") && meta.contains("成功"));

        clickView(R.id.history_expand);
        assertTrue(activity.history().isExpanded());
        assertEquals(6, rows.getChildCount());
        assertEquals("收起", activity.history().expandButton().getText().toString());

        clickView(R.id.history_expand);
        assertFalse(activity.history().isExpanded());
        assertEquals(5, rows.getChildCount());
    }

    public void testHistoryTapFillsLinkDeleteAndClearConfirm() {
        onMain(() -> {
            activity.history().record("https://example.com/first", "9101", "第一条", "甲", true, "");
            activity.history().record("https://example.com/second", "9102", "第二条", "", false, "boom");
        });
        LinearLayout rows = activity.history().rows();
        assertEquals(2, rows.getChildCount());

        onMain(() -> rows.getChildAt(0).performClick());
        assertEquals("https://example.com/second", text(R.id.links_input));
        assertEquals(View.VISIBLE, visibility(R.id.clipboard_hint));
        assertEquals("已填入链接", text(R.id.clipboard_hint));

        onMain(() -> rows.getChildAt(0).findViewById(R.id.history_item_delete).performClick());
        assertEquals(1, activity.history().history().size());
        assertEquals(1, rows.getChildCount());
        assertEquals("第一条",
                ((TextView) rows.getChildAt(0).findViewById(R.id.history_item_title)).getText().toString());

        clickView(R.id.history_clear);
        assertNotNull("应弹出清空确认框", activity.history().dialog());
        assertTrue("未点击确认清空", clickDialogButtonEventually("清空"));
        waitUntil(() -> activity.history().history().size() == 0, 5000);
        assertEquals(0, activity.history().history().size());
        assertEquals(View.GONE, visibility(R.id.history_card));
    }

    public void testExtractionWritesHistoryRecord() throws Exception {
        final MockHttpServer[] serverHolder = new MockHttpServer[1];
        final MockDouyin[] douyinHolder = new MockDouyin[1];
        MockHttpServer server = new MockHttpServer(request -> douyinHolder[0].handle(request),
                InetAddress.getByName("0.0.0.0"));
        serverHolder[0] = server;
        MockDouyin douyin = new MockDouyin(server.baseUrl(), jpegBytes(Color.BLUE), jpegBytes(Color.RED));
        douyinHolder[0] = douyin;
        try {
            MainActivity.extractorConfigOverride = douyin.config();
            onMain(() -> ((EditText) activity.findViewById(R.id.links_input)).setText(douyin.shareText()));
            click(R.id.extract_button);
            waitForExtractionFinished(120000);
            dismissDialogs();

            assertTrue("提取后应写入一条历史", waitUntil(() -> activity.history().history().size() == 1, 5000));
            ExtractHistory.Record record = activity.history().history().list().get(0);
            assertEquals(MockDouyin.AWEME_ID, record.awemeId);
            assertEquals(MockDouyin.DESC, record.title);
            assertEquals("L.", record.author);
            assertTrue(record.ok);
            assertTrue(record.link.contains(MockDouyin.AWEME_ID));
            assertEquals(View.VISIBLE, visibility(R.id.history_card));
            assertEquals(1, activity.history().rows().getChildCount());
            onMain(() -> activity.history().rows().getChildAt(0).performClick());
            assertEquals(record.link, text(R.id.links_input));
        } finally {
            MainActivity.extractorConfigOverride = null;
            server.close();
        }
    }

    // ------------------------------------------------------------------
    // 9-10. 设置 · 检查更新
    // ------------------------------------------------------------------

    public void testCheckUpdateFindsNewVersionAndShowsDialog() throws Exception {
        MockHttpServer server = new MockHttpServer(request ->
                MockHttpServer.Response.of(200, "application/json",
                        "{\"tag_name\":\"v9.9.0\",\"html_url\":\"https://example.com/dl\"}"));
        try {
            UpdateController.apiUrlOverride = server.baseUrl() + "/latest";
            clickView(R.id.tab_settings);
            clickView(R.id.check_update_button);
            assertTrue("检查更新未在超时前完成", waitUntil(
                    () -> !activity.update().isChecking() && activity.update().lastResult() != null, 10000));
            UpdateChecker.Result result = activity.update().lastResult();
            assertTrue(result.ok);
            assertTrue(result.hasUpdate);
            assertEquals("9.9.0", result.latestVersion);
            assertTrue(activity.update().button().isEnabled());
            assertEquals("检查更新", activity.update().button().getText().toString());
            String status = activity.update().statusView().getText().toString();
            assertTrue(status, status.contains("9.9.0") && status.contains(BuildConfig.VERSION_NAME));
            AlertDialog dialog = activity.update().dialog();
            assertNotNull("发现新版本应弹出对话框", dialog);
            assertTrue(dialog.isShowing());
            onMain(dialog::dismiss);
        } finally {
            UpdateController.apiUrlOverride = null;
            server.close();
        }
    }

    public void testCheckUpdateAlreadyLatestThenFailure() throws Exception {
        final AtomicInteger calls = new AtomicInteger();
        MockHttpServer server = new MockHttpServer(request -> {
            if (calls.getAndIncrement() == 0) {
                return MockHttpServer.Response.of(200, "application/json",
                        "{\"tag_name\":\"v" + BuildConfig.VERSION_NAME
                                + "\",\"html_url\":\"https://example.com/v3\"}");
            }
            return MockHttpServer.Response.of(404, "application/json", "{}");
        });
        try {
            UpdateController.apiUrlOverride = server.baseUrl() + "/latest";
            clickView(R.id.tab_settings);
            clickView(R.id.check_update_button);
            assertTrue(waitUntil(() -> !activity.update().isChecking()
                    && activity.update().lastResult() != null, 10000));
            assertTrue(activity.update().lastResult().ok);
            assertFalse(activity.update().lastResult().hasUpdate);
            assertEquals("已是最新版本 " + BuildConfig.VERSION_NAME,
                    activity.update().statusView().getText().toString());
            assertNull(activity.update().dialog());

            clickView(R.id.check_update_button);
            assertTrue(waitUntil(() -> !activity.update().isChecking()
                    && activity.update().lastResult() != null
                    && !activity.update().lastResult().ok, 10000));
            assertEquals("检查更新失败，请检查网络",
                    activity.update().statusView().getText().toString());
            assertTrue(activity.update().button().isEnabled());
        } finally {
            UpdateController.apiUrlOverride = null;
            server.close();
        }
    }

    // ------------------------------------------------------------------
    // 11. 视频播放器全屏
    // ------------------------------------------------------------------

    public void testVideoPlayerTogglesFullscreenAndKeepsScreenOn() throws Exception {
        File video = new File(activity.getFilesDir(), "player-fullscreen-test.mp4");
        writeFile(video, new byte[2048], 1000L);
        Instrumentation instrumentation = getInstrumentation();
        Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(VideoPlayerActivity.class.getName(), null, false);
        VideoPlayerActivity player = null;
        try {
            onMain(() -> activity.startActivity(
                    VideoPlayerActivity.intentFor(activity, video.getAbsolutePath(), "全屏测试")));
            Activity opened = instrumentation.waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("视频播放器未打开", opened);
            player = (VideoPlayerActivity) opened;
            waitForIdle();

            assertFalse(player.isLandscape());
            assertEquals(View.VISIBLE, player.findViewById(R.id.video_player_title_bar).getVisibility());
            assertEquals(View.GONE, player.findViewById(R.id.video_player_exit_fullscreen).getVisibility());
            assertTrue("播放时应保持亮屏", player.keepScreenOn());

            final VideoPlayerActivity target = player;
            onMain(target::toggleFullscreen);
            assertTrue(target.isLandscape());
            assertEquals(View.GONE, target.findViewById(R.id.video_player_title_bar).getVisibility());
            assertEquals(View.VISIBLE, target.findViewById(R.id.video_player_exit_fullscreen).getVisibility());

            clickViewIn(target, R.id.video_player_exit_fullscreen);
            assertFalse(target.isLandscape());
            assertEquals(View.VISIBLE, target.findViewById(R.id.video_player_title_bar).getVisibility());
            assertEquals(View.GONE, target.findViewById(R.id.video_player_exit_fullscreen).getVisibility());
        } finally {
            if (player != null) {
                final VideoPlayerActivity target = player;
                onMain(target::finish);
            }
            instrumentation.removeMonitor(monitor);
            //noinspection ResultOfMethodCallIgnored
            video.delete();
        }
    }

    // ------------------------------------------------------------------
    // 12. 图片查看器双击缩放与拖动边界
    // ------------------------------------------------------------------

    public void testImageViewerDoubleTapZoomAndPanBounds() throws Exception {
        File imageFile = createImage("viewer-zoom-3.0.png", false, false);
        Instrumentation instrumentation = getInstrumentation();
        Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(ImageViewerActivity.class.getName(), null, false);
        ImageViewerActivity viewer = null;
        try {
            final File file = imageFile;
            onMain(() -> activity.startActivity(ImageViewerActivity.intentFor(
                    activity, java.util.Collections.singletonList(file.getAbsolutePath()), 0)));
            Activity opened = instrumentation.waitForMonitorWithTimeout(monitor, 10000);
            assertNotNull("图片查看器未打开", opened);
            viewer = (ImageViewerActivity) opened;
            waitForIdle();
            final ImageViewerActivity target = viewer;
            assertTrue("查看器尚未完成布局", waitUntil(
                    () -> ((View) target.findViewById(R.id.viewer_image)).getWidth() > 0
                            && target.baseScale() > 0f, 5000));

            int width = ((View) target.findViewById(R.id.viewer_image)).getWidth();
            int height = ((View) target.findViewById(R.id.viewer_image)).getHeight();
            float base = target.baseScale();
            assertFalse(target.isZoomed());
            assertEquals(base, target.currentScale(), base * 0.001f);

            final float cx = width / 2f;
            final float cy = height / 2f;
            onMain(() -> target.handleDoubleTap(cx, cy));
            assertTrue(target.isZoomed());
            float expected = Math.min(6f, base * 2.5f);
            assertEquals("双击应放大到 2.5 倍（上限 6 倍）", expected, target.currentScale(),
                    expected * 0.05f);

            float zoomed = target.currentScale();
            float scaledW = 120f * zoomed;
            float scaledH = 60f * zoomed;
            onMain(() -> target.panBy(100000f, 100000f));
            float tx = target.translationX();
            float ty = target.translationY();
            if (scaledW > width) {
                assertTrue("向右拖动应夹在右边界: " + tx, tx <= 0.5f);
                assertTrue("向右拖动应夹在右边界: " + tx, tx >= width - scaledW - 0.5f);
            }
            if (scaledH > height) {
                assertTrue("向下拖动应夹在边界: " + ty, ty <= 0.5f);
                assertTrue("向下拖动应夹在边界: " + ty, ty >= height - scaledH - 0.5f);
            } else {
                assertEquals("高度小于视口时应垂直居中", (height - scaledH) / 2f, ty, 0.5f);
            }

            onMain(() -> target.panBy(-100000f, -100000f));
            float tx2 = target.translationX();
            if (scaledW > width) {
                assertEquals("向左拖到头应贴在左边界", width - scaledW, tx2, 1.0f);
            }

            onMain(() -> target.handleDoubleTap(cx, cy));
            assertFalse("再次双击应还原", target.isZoomed());
            assertEquals(base, target.currentScale(), base * 0.02f);
        } finally {
            if (viewer != null) {
                final ImageViewerActivity target = viewer;
                onMain(target::finish);
            }
            instrumentation.removeMonitor(monitor);
            //noinspection ResultOfMethodCallIgnored
            imageFile.delete();
        }
    }

    // ------------------------------------------------------------------
    // 13. 夜间模式调色板
    // ------------------------------------------------------------------

    public void testNightModePaletteIsDarkAndDistinctFromDay() {
        Configuration dayConfig = new Configuration(activity.getResources().getConfiguration());
        dayConfig.uiMode = (dayConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_NO;
        Context day = activity.createConfigurationContext(dayConfig);

        Configuration nightConfig = new Configuration(activity.getResources().getConfiguration());
        nightConfig.uiMode = (nightConfig.uiMode & ~Configuration.UI_MODE_NIGHT_MASK)
                | Configuration.UI_MODE_NIGHT_YES;
        Context night = activity.createConfigurationContext(nightConfig);

        int dayCanvas = day.getColor(R.color.canvas);
        int nightCanvas = night.getColor(R.color.canvas);
        int dayInk = day.getColor(R.color.ink);
        int nightInk = night.getColor(R.color.ink);
        int dayAccent = day.getColor(R.color.accent);
        int nightAccent = night.getColor(R.color.accent);

        assertFalse("夜间画布颜色应与浅色不同", dayCanvas == nightCanvas);
        assertFalse("夜间文字颜色应与浅色不同", dayInk == nightInk);
        assertTrue("夜间画布应为深色: " + Integer.toHexString(nightCanvas),
                luminance(nightCanvas) < 0.2);
        assertTrue("日间画布应为浅色: " + Integer.toHexString(dayCanvas),
                luminance(dayCanvas) > 0.6);
        assertTrue("夜间强调色应比浅色更亮以便在深色背景上可读",
                luminance(nightAccent) > luminance(dayAccent));
    }

    private static double luminance(int color) {
        return (0.2126 * Color.red(color) + 0.7152 * Color.green(color)
                + 0.0722 * Color.blue(color)) / 255.0;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void waitForIdle() {
        getInstrumentation().waitForIdleSync();
        SystemClock.sleep(200);
        getInstrumentation().waitForIdleSync();
    }

    private void clickViewIn(final Activity target, final int id) {
        getInstrumentation().runOnMainSync(() -> target.findViewById(id).performClick());
        getInstrumentation().waitForIdleSync();
    }

    private boolean clickDialogButtonEventually(String label) {
        for (int attempt = 0; attempt < 40; attempt++) {
            if (clickDialogButton(label)) {
                getInstrumentation().waitForIdleSync();
                return true;
            }
            SystemClock.sleep(200);
        }
        return false;
    }

    private static File writeFile(File file, String text, long lastModified) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(file.setLastModified(lastModified));
        return file;
    }

    private static File writeFile(File file, byte[] bytes, long lastModified) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(bytes);
        }
        assertTrue(file.setLastModified(lastModified));
        return file;
    }

    private static void deleteChildren(File dir) {
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) {
            return;
        }
        for (File child : children) {
            deleteRecursive(child);
        }
    }

    private static void deleteRecursive(File file) {
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                deleteRecursive(child);
            }
        }
        if (file.exists()) {
            //noinspection ResultOfMethodCallIgnored
            file.delete();
        }
    }

    private byte[] jpegBytes(int color) {
        Bitmap bitmap = Bitmap.createBitmap(480, 640, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(color);
        Paint paint = new Paint();
        for (int y = 0; y < 640; y += 16) {
            paint.setColor(Color.WHITE);
            canvas.drawRect(0, y, 480, y + 6, paint);
        }
        for (int x = 0; x < 480; x += 16) {
            paint.setColor(Color.BLACK);
            canvas.drawRect(x, 0, x + 4, 640, paint);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out);
        bitmap.recycle();
        return out.toByteArray();
    }

    private <T> T onMain(Supplier<T> action) {
        final Object[] result = new Object[1];
        getInstrumentation().runOnMainSync(() -> result[0] = action.get());
        getInstrumentation().waitForIdleSync();
        @SuppressWarnings("unchecked")
        T typed = (T) result[0];
        return typed;
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
        getInstrumentation().waitForIdleSync();
    }
}
