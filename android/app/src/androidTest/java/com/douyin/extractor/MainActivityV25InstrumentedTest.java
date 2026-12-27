package com.douyin.extractor;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.content.Intent;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.function.Supplier;

/**
 * On-device tests for the 2.5 update: the 「视频库」 tab (lists the MP4 files
 * the app downloaded, plays them in-app and deletes the selected local files),
 * the one-tap cache cleaner in Settings and the smooth tab-switch animation.
 */
public class MainActivityV25InstrumentedTest extends MainActivityTestBase {

    private static final String CONFIRM_DELETE = "直接删除";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        wipeAll();
        onMain(() -> activity.showTab(MainActivity.TAB_EXTRACT));
        assertTrue("提取页应完全显示", waitUntil(() -> {
            View panel = activity.findViewById(R.id.panel_extract);
            return panel.getAlpha() == 1f && panel.getTranslationY() == 0f;
        }, 5000));
    }

    @Override
    protected void tearDown() throws Exception {
        MainActivity.extractorConfigOverride = null;
        wipeAll();
        super.tearDown();
    }

    // ------------------------------------------------------------------
    // 五栏页签
    // ------------------------------------------------------------------

    public void testBottomBarHasFiveTabsWithVideoLibraryThird() {
        assertEquals(View.VISIBLE, visibility(R.id.tab_extract));
        assertEquals(View.VISIBLE, visibility(R.id.tab_gallery));
        assertEquals(View.VISIBLE, visibility(R.id.tab_videos));
        assertEquals(View.VISIBLE, visibility(R.id.tab_files));
        assertEquals(View.VISIBLE, visibility(R.id.tab_settings));
        ViewGroup bar = activity.findViewById(R.id.tab_bar);
        assertEquals(5, bar.getChildCount());
        assertEquals(R.id.tab_extract, bar.getChildAt(0).getId());
        assertEquals(R.id.tab_gallery, bar.getChildAt(1).getId());
        assertEquals(R.id.tab_videos, bar.getChildAt(2).getId());
        assertEquals(R.id.tab_files, bar.getChildAt(3).getId());
        assertEquals(R.id.tab_settings, bar.getChildAt(4).getId());
        assertEquals("视频库", text(R.id.tab_videos_label));

        clickView(R.id.tab_videos);
        assertEquals(MainActivity.TAB_VIDEOS, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_videos));
        assertEquals(View.GONE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_files));
        assertEquals(View.GONE, visibility(R.id.panel_settings));
        assertEquals("视频库", text(R.id.videos_title));

        clickView(R.id.tab_files);
        assertEquals(MainActivity.TAB_FILES, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_files));
        assertEquals(View.GONE, visibility(R.id.panel_videos));

        clickView(R.id.tab_gallery);
        assertEquals(MainActivity.TAB_GALLERY, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_videos));

        clickView(R.id.tab_extract);
        assertEquals(MainActivity.TAB_EXTRACT, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_videos));
    }

    // ------------------------------------------------------------------
    // 视频库 · 列表
    // ------------------------------------------------------------------

    public void testVideoLibraryShowsEmptyStateWhenNoDownloadedMp4() {
        clickView(R.id.tab_videos);

        assertEquals(0, activity.videos().entryCount());
        assertEquals(View.VISIBLE, visibility(R.id.videos_empty));
        assertEquals(View.GONE, visibility(R.id.videos_list));
        assertEquals("还没有下载的 MP4 视频", text(R.id.videos_summary));
        assertFalse("没有选中视频时删除按钮应禁用", activity.videos().deleteButton().isEnabled());
        assertTrue("空列表时全选按钮仍可点", activity.videos().selectAllButton().isEnabled());
    }

    public void testVideoLibraryListsDownloadedMp4WithTitleAuthorAndSummary() throws Exception {
        File newer = writeWorkVideo("海边日落_1001", "海边日落", "小海", "video.mp4", 120, 2_000L);
        writeFile(new File(newer.getParentFile(), "001.jpg"), "image", 9_000L);
        File older = writeWorkVideo("旧作品_1000", "旧作品", "", "video.mp4", 300, 1_000L);
        writeFile(new File(older.getParentFile(), "video.MOV"), "mov", 9_000L);
        // 不在作品目录里的散落文件、非 MP4 文件都不属于视频库
        writeFile(new File(activity.galleryRoot(), "stray.mp4"), "stray", 9_000L);

        clickView(R.id.tab_videos);

        assertEquals("只列出作品目录里的 MP4", 2, activity.videos().entryCount());
        VideoLibraryController.Entry first = activity.videos().entryAt(0);
        VideoLibraryController.Entry second = activity.videos().entryAt(1);
        assertEquals(newer.getAbsolutePath(), first.file.getAbsolutePath());
        assertEquals(older.getAbsolutePath(), second.file.getAbsolutePath());
        assertEquals("海边日落", first.title);
        assertEquals("小海", first.author);
        assertEquals("旧作品", second.title);
        assertEquals("", second.author);
        assertEquals(120L, first.size);
        assertEquals(300L, second.size);
        assertEquals(-1L, first.durationMs);

        long total = newer.length() + older.length();
        assertEquals("2 个视频 · 共 " + LocalFileOps.formatSize(total), text(R.id.videos_summary));
        assertEquals(View.GONE, visibility(R.id.videos_empty));
        assertEquals(View.VISIBLE, visibility(R.id.videos_list));

        ListView list = activity.videos().listView();
        View row0 = list.getAdapter().getView(0, null, list);
        assertEquals("海边日落",
                ((TextView) row0.findViewById(R.id.video_item_title)).getText().toString());
        String meta0 = ((TextView) row0.findViewById(R.id.video_item_meta)).getText().toString();
        assertTrue("第一行第二行应含作者、大小与时长未知: " + meta0,
                meta0.startsWith("小海 · " + LocalFileOps.formatSize(120) + " · 时长未知 · "));
        View row1 = list.getAdapter().getView(1, null, list);
        TextView meta1View = row1.findViewById(R.id.video_item_meta);
        String meta1 = meta1View.getText().toString();
        assertTrue("无作者时不显示作者: " + meta1,
                meta1.startsWith(LocalFileOps.formatSize(300) + " · 时长未知 · "));
    }

    public void testRefreshPicksUpNewDownloadedVideo() throws Exception {
        clickView(R.id.tab_videos);
        assertEquals(0, activity.videos().entryCount());

        writeWorkVideo("新作品_2001", "新作品", "作者", "video.mp4", 64, 1_000L);
        click(R.id.videos_refresh);

        assertEquals(1, activity.videos().entryCount());
        assertEquals("新作品", activity.videos().entryAt(0).title);
        assertEquals(View.VISIBLE, visibility(R.id.videos_list));
        assertEquals(View.GONE, visibility(R.id.videos_empty));
    }

    // ------------------------------------------------------------------
    // 视频库 · 选择与直接删除
    // ------------------------------------------------------------------

    public void testSelectAllAndToggleSelection() throws Exception {
        writeWorkVideo("作品一_3001", "作品一", "甲", "video.mp4", 80, 3_000L);
        writeWorkVideo("作品二_3002", "作品二", "乙", "video.mp4", 60, 2_000L);
        clickView(R.id.tab_videos);
        assertEquals(2, activity.videos().entryCount());

        onMain(() -> activity.videos().toggleSelection(0));
        assertEquals(1, activity.videos().selectedCount());
        assertTrue("有选中视频时删除按钮应可用", activity.videos().deleteButton().isEnabled());

        onMain(() -> activity.videos().selectAllVideos());
        assertTrue(activity.videos().allSelected());
        assertEquals(2, activity.videos().selectedCount());
        assertEquals("取消选择", activity.videos().selectAllButton().getText().toString());

        clickView(R.id.videos_select_all);
        assertEquals("再点一次应取消全选", 0, activity.videos().selectedCount());
        assertEquals("全选", activity.videos().selectAllButton().getText().toString());
        assertFalse(activity.videos().deleteButton().isEnabled());

        onMain(() -> {
            activity.videos().toggleSelection(1);
            activity.videos().toggleSelection(1);
        });
        assertEquals("再次点击同一项应取消选择", 0, activity.videos().selectedCount());
    }

    public void testDeleteSelectedWithoutSelectionPrompts() {
        clickView(R.id.tab_videos);
        onMain(() -> activity.videos().deleteSelected());
        assertEquals("请先选择文件", activity.videos().lastMessage());
    }

    public void testDeleteSelectedVideoRemovesOnlyThatLocalMp4() throws Exception {
        File target = writeWorkVideo("要删的作品_4001", "要删的作品", "甲", "video.mp4", 200, 5_000L);
        File keepVideo = writeWorkVideo("保留的作品_4002", "保留的作品", "乙", "video.mp4", 400, 4_000L);
        File workDir = target.getParentFile();
        File image = writeFile(new File(workDir, "001.jpg"), "image", 1_000L);
        File info = new File(workDir, "info.json");
        long targetSize = target.length();

        clickView(R.id.tab_videos);
        assertEquals(2, activity.videos().entryCount());
        assertEquals(target.getAbsolutePath(),
                activity.videos().entryAt(0).file.getAbsolutePath());
        onMain(() -> activity.videos().toggleSelection(0));

        onMain(() -> activity.videos().deleteSelected());
        confirmDialogAfterMessage("将从本机存储直接删除", CONFIRM_DELETE);

        assertTrue("删除未完成: " + activity.videos().lastMessage(),
                waitUntil(() -> activity.videos().lastMessage() != null, 15000));
        assertFalse("选中的 MP4 应从本机存储删除", target.exists());
        assertTrue("同一作品的图片应保留", image.isFile());
        assertTrue("同一作品的 info.json 应保留", info.isFile());
        assertTrue("未选中的视频应保留", keepVideo.isFile());
        assertEquals(1, activity.videos().entryCount());
        assertEquals(keepVideo.getAbsolutePath(),
                activity.videos().entryAt(0).file.getAbsolutePath());
        assertEquals(0, activity.videos().selectedCount());
        assertEquals("已删除 1 个本地视频，释放 " + LocalFileOps.formatSize(targetSize),
                activity.videos().lastMessage());

        // 列表刷新后不再出现已删除的视频
        onMain(() -> activity.videos().refresh());
        assertEquals(1, activity.videos().entryCount());
        assertEquals("1 个视频 · 共 " + LocalFileOps.formatSize(keepVideo.length()),
                text(R.id.videos_summary));
    }

    public void testCancelDeleteKeepsVideo() throws Exception {
        File video = writeWorkVideo("保留的作品_5001", "保留的作品", "甲", "video.mp4", 128, 1_000L);
        clickView(R.id.tab_videos);
        onMain(() -> activity.videos().toggleSelection(0));

        onMain(() -> activity.videos().deleteSelected());
        waitForActiveWindowText("删除本地视频");
        assertNotNull("应弹出删除确认框", activity.videos().dialog());
        onMain(() -> activity.videos().dialog().cancel());
        getInstrumentation().waitForIdleSync();
        SystemClock.sleep(300);

        assertTrue("取消后视频应保留", video.isFile());
        assertEquals(1, activity.videos().entryCount());
        assertEquals("取消后选择保持不变", 1, activity.videos().selectedCount());
        assertNull("取消不应产生删除结果消息", activity.videos().lastMessage());
    }

    public void testDeleteAllVideosLeavesEmptyState() throws Exception {
        writeWorkVideo("作品一_6001", "作品一", "甲", "video.mp4", 100, 2_000L);
        writeWorkVideo("作品二_6002", "作品二", "乙", "video.mp4", 150, 1_000L);
        clickView(R.id.tab_videos);

        clickView(R.id.videos_select_all);
        assertEquals(2, activity.videos().selectedCount());
        onMain(() -> activity.videos().deleteSelected());
        confirmDialogAfterMessage("将从本机存储直接删除", CONFIRM_DELETE);

        assertTrue("删除未完成: " + activity.videos().lastMessage(),
                waitUntil(() -> activity.videos().lastMessage() != null, 15000));
        assertEquals(0, activity.videos().entryCount());
        assertEquals(View.VISIBLE, visibility(R.id.videos_empty));
        assertEquals(View.GONE, visibility(R.id.videos_list));
        assertEquals("还没有下载的 MP4 视频", text(R.id.videos_summary));
        assertEquals("已删除 2 个本地视频", activity.videos().lastMessage().split("，")[0]);
    }

    // ------------------------------------------------------------------
    // 视频库 · 播放
    // ------------------------------------------------------------------

    public void testTappingVideoOpensInAppPlayer() throws Exception {
        File video = writeWorkVideo("可播放_7001", "可播放的视频", "甲", "video.mp4", 256, 1_000L);
        clickView(R.id.tab_videos);
        assertEquals(1, activity.videos().entryCount());
        Instrumentation instrumentation = getInstrumentation();
        Instrumentation.ActivityMonitor monitor =
                instrumentation.addMonitor(VideoPlayerActivity.class.getName(), null, false);
        Activity player = null;
        try {
            onMain(() -> {
                ListView list = activity.videos().listView();
                list.performItemClick(null, 0, list.getAdapter().getItemId(0));
            });
            player = instrumentation.waitForMonitorWithTimeout(monitor, 5000);
            assertNotNull("点击视频应打开应用内播放器", player);
            Intent intent = player.getIntent();
            assertEquals(video.getAbsolutePath(),
                    intent.getStringExtra(VideoPlayerActivity.EXTRA_PATH));
            assertEquals("可播放的视频",
                    intent.getStringExtra(VideoPlayerActivity.EXTRA_TITLE));
            assertEquals(View.VISIBLE, player.findViewById(R.id.video_player_view).getVisibility());
            assertEquals("可播放的视频",
                    ((TextView) player.findViewById(R.id.video_player_title)).getText().toString());
        } finally {
            if (player != null) {
                final Activity toFinish = player;
                onMain(toFinish::finish);
            }
            instrumentation.removeMonitor(monitor);
        }
    }

    // ------------------------------------------------------------------
    // 设置 · 一键清除缓存
    // ------------------------------------------------------------------

    public void testSettingsShowsCacheSizeAndOneTapClearRemovesCacheFiles() throws Exception {
        File cacheDir = activity.getCacheDir();
        File externalCache = activity.getExternalCacheDir();
        File a = writeFile(new File(cacheDir, "a.bin"), 1_000);
        File b = writeFile(new File(cacheDir, "nested/b.bin"), 2_000);
        File c = null;
        if (externalCache != null) {
            c = writeFile(new File(externalCache, "c.bin"), 3_000);
        }
        long before = CacheCleaner.totalBytes(cacheDir, externalCache);
        assertTrue("缓存目录里应有刚写入的文件", before >= 6_000L);

        clickView(R.id.tab_settings);
        assertTrue("进入设置页应显示当前缓存大小，实际: " + text(R.id.cache_size),
                waitUntil(() -> text(R.id.cache_size)
                        .equals("当前缓存 " + LocalFileOps.formatSize(before)), 5000));
        assertEquals(View.VISIBLE, visibility(R.id.clear_cache_button));
        assertEquals("一键清除缓存", ((TextView) activity.findViewById(
                R.id.clear_cache_button)).getText().toString());

        click(R.id.clear_cache_button);
        assertTrue("清除缓存未完成", waitUntil(() -> activity.cache().lastMessage() != null, 15000));
        final long after = CacheCleaner.totalBytes(cacheDir, externalCache);
        assertTrue("清缓存结果未回到界面", waitUntil(() ->
                activity.cache().button().isEnabled() && !activity.cache().isBusy()
                        && text(R.id.cache_size)
                        .equals("当前缓存 " + LocalFileOps.formatSize(after)), 5000));

        assertFalse("内部缓存文件应被清除", a.exists());
        assertFalse("缓存子目录里的文件应被清除", b.exists());
        if (c != null) {
            assertFalse("外部缓存文件应被清除", c.exists());
        }
        assertTrue("缓存目录本身应保留", cacheDir.isDirectory());
        if (externalCache != null) {
            assertTrue("外部缓存目录本身应保留", externalCache.isDirectory());
        }
        assertEquals("已清除缓存 " + LocalFileOps.formatSize(before - after),
                activity.cache().lastMessage());
        assertEquals("当前缓存 " + LocalFileOps.formatSize(after), text(R.id.cache_size));
        assertTrue("清除完成后按钮应恢复可用", activity.cache().button().isEnabled());
        assertFalse(activity.cache().isBusy());
        assertEquals(after, activity.cache().cacheBytes());
        assertTrue("缓存应已清空: " + after, after < 6_000L);
    }

    public void testClearCacheWhenAlreadyEmptySaysSo() throws Exception {
        CacheCleaner.clear(activity.getCacheDir(), activity.getExternalCacheDir());
        clickView(R.id.tab_settings);
        onMain(() -> activity.cache().measureNow());
        assertEquals("当前缓存 0 B", text(R.id.cache_size));

        click(R.id.clear_cache_button);
        assertTrue("清除缓存未完成", waitUntil(() -> activity.cache().lastMessage() != null, 15000));
        assertTrue("清缓存结果未回到界面", waitUntil(() -> activity.cache().button().isEnabled()
                && !activity.cache().isBusy(), 5000));
        assertEquals("缓存已经是空的，无需清理", activity.cache().lastMessage());
        assertEquals("当前缓存 0 B", text(R.id.cache_size));
        assertTrue(activity.cache().button().isEnabled());
    }

    // ------------------------------------------------------------------
    // 底部栏切换动画
    // ------------------------------------------------------------------

    public void testTabSwitchAnimatesIncomingPanelAndIconThenSettles() {
        final float[] startAlpha = new float[1];
        final float[] startScale = new float[1];
        getInstrumentation().runOnMainSync(() -> {
            activity.showTab(MainActivity.TAB_GALLERY);
            startAlpha[0] = activity.findViewById(R.id.panel_gallery).getAlpha();
            startScale[0] = activity.findViewById(R.id.tab_gallery_icon).getScaleX();
        });
        assertTrue("切入的页应可见", visibility(R.id.panel_gallery) == View.VISIBLE);
        assertEquals("切走的页应立即隐藏", View.GONE, visibility(R.id.panel_extract));
        assertTrue("切入面板应从淡入开始: alpha=" + startAlpha[0], startAlpha[0] < 1f);
        assertTrue("选中的页签图标应带回弹起始缩放: " + startScale[0], startScale[0] < 1f);

        assertTrue("切入面板动画应收回到完全不透明、无位移", waitUntil(() -> {
            View panel = activity.findViewById(R.id.panel_gallery);
            View icon = activity.findViewById(R.id.tab_gallery_icon);
            return panel.getAlpha() == 1f && panel.getTranslationY() == 0f
                    && icon.getScaleX() == 1f && icon.getScaleY() == 1f;
        }, 3000));
        View extract = activity.findViewById(R.id.panel_extract);
        assertEquals("切走的面板应复位", 1f, extract.getAlpha());
        assertEquals("切走的面板不应有位移", 0f, extract.getTranslationY());

        // 快速连续切换：前一个面板立即隐藏并复位，最终只有最后一个页签可见
        final float[] filesAlphaAfterSwitch = new float[1];
        final float[] filesAlpha = new float[1];
        getInstrumentation().runOnMainSync(() -> {
            activity.showTab(MainActivity.TAB_FILES);
            activity.showTab(MainActivity.TAB_SETTINGS);
            filesAlpha[0] = activity.findViewById(R.id.panel_files).getAlpha();
            filesAlphaAfterSwitch[0] = filesAlpha[0];
        });
        assertEquals(View.GONE, visibility(R.id.panel_files));
        assertEquals("被打断的面板应复位 alpha", 1f, filesAlphaAfterSwitch[0]);
        assertEquals(View.GONE, visibility(R.id.panel_gallery));
        assertEquals(View.VISIBLE, visibility(R.id.panel_settings));
        assertTrue(waitUntil(() -> {
            View panel = activity.findViewById(R.id.panel_settings);
            View icon = activity.findViewById(R.id.tab_settings_icon);
            return panel.getAlpha() == 1f && panel.getTranslationY() == 0f
                    && icon.getScaleX() == 1f && icon.getScaleY() == 1f;
        }, 3000));

        // 点击当前页签不重复播放动画
        onMain(() -> activity.showTab(MainActivity.TAB_SETTINGS));
        assertEquals("停留当前页时不应重新淡入", 1f,
                ((View) activity.findViewById(R.id.panel_settings)).getAlpha());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private File workDir(String name) {
        return new File(activity.galleryRoot(), name);
    }

    /** Writes info.json plus an MP4 of the given size into a work folder. */
    private File writeWorkVideo(String workName, String desc, String author,
                                String videoName, int size, long lastModified) throws IOException {
        File dir = workDir(workName);
        assertTrue(dir.exists() || dir.mkdirs());
        writeFile(new File(dir, "info.json"),
                "{\"desc\":\"" + desc + "\",\"author\":\"" + author + "\",\"aweme_id\":\""
                        + workName.substring(workName.lastIndexOf('_') + 1) + "\"}", 1_000L);
        File video = new File(dir, videoName);
        try (FileOutputStream output = new FileOutputStream(video)) {
            output.write(new byte[size]);
        }
        assertTrue(video.setLastModified(lastModified));
        return video;
    }

    private static File writeFile(File file, int bytes) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[bytes]);
        }
        return file;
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

    private void wipeAll() {
        deleteChildren(activity.galleryRoot());
        deleteChildren(activity.pdfDirectory());
        deleteChildren(new File(android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_PICTURES), "DouyinExtractor"));
        deleteChildren(new File(android.os.Environment.getExternalStoragePublicDirectory(
                android.os.Environment.DIRECTORY_MOVIES), "DouyinExtractor"));
        CacheCleaner.clear(activity.getCacheDir(), activity.getExternalCacheDir());
    }

    private static void deleteChildren(File dir) {
        File[] children = dir.listFiles();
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

    private void confirmDialogAfterMessage(String messageFragment, String label) {
        waitForActiveWindowText(messageFragment);
        for (int attempt = 0; attempt < 30; attempt++) {
            if (clickDialogButton(label)) {
                getInstrumentation().waitForIdleSync();
                return;
            }
            SystemClock.sleep(200);
        }
        fail("未找到对话框按钮: " + label);
    }

    private void waitForActiveWindowText(String fragment) {
        for (int attempt = 0; attempt < 50; attempt++) {
            if (activeWindowHasText(fragment)) {
                return;
            }
            SystemClock.sleep(200);
        }
        fail("未等到对话框: " + fragment);
    }

    private boolean activeWindowHasText(String fragment) {
        UiAutomation automation;
        try {
            automation = getInstrumentation().getUiAutomation();
        } catch (RuntimeException e) {
            return false;
        }
        if (automation == null) {
            return false;
        }
        AccessibilityNodeInfo root = automation.getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        try {
            return findText(root, fragment) != null;
        } finally {
            root.recycle();
        }
    }

    private AccessibilityNodeInfo findText(AccessibilityNodeInfo node, String fragment) {
        if (node == null) {
            return null;
        }
        CharSequence nodeText = node.getText();
        if (nodeText != null && nodeText.toString().contains(fragment)) {
            return node;
        }
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo child = node.getChild(i);
            if (child == null) {
                continue;
            }
            AccessibilityNodeInfo found = findText(child, fragment);
            if (found == null) {
                child.recycle();
            } else {
                return found;
            }
        }
        return null;
    }
}