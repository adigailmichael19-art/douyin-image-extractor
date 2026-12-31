package com.douyin.extractor;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Environment;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;

/**
 * On-device tests for the 5.0 upgrade: the gallery / video library / files
 * panels merged into a single resource centre with a frosted segment control,
 * a three-entry glass dock, live resource summary, smoother transitions and
 * fast extraction backed by the local SpeedTuner learning loop.
 */
public class MainActivityV50InstrumentedTest extends MainActivityTestBase {

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        onMain(() -> {
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            activity.history().clearAll();
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        waitUntil(() -> activity.findViewById(R.id.panel_extract).getAlpha() == 1f, 5000);
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(activity.galleryRoot());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
    }

    @Override
    protected void tearDown() throws Exception {
        onMain(() -> {
            if (activity.tools() != null && activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            if (activity.currentTab() == MainActivity.TAB_GALLERY
                    && activity.gallery().isWorkOpen()) {
                activity.gallery().closeWork();
            }
        });
        dismissDialogs();
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(activity.galleryRoot());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        MainActivity.extractorConfigOverride = null;
        super.tearDown();
    }

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
    }

    private static void deleteTree(File file) {
        if (file == null) {
            return;
        }
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    deleteTree(child);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        file.delete();
    }

    private File albumDirectory(String type) {
        return new File(Environment.getExternalStoragePublicDirectory(type), "DouyinExtractor");
    }

    private File writePdf(String name, int bytes) throws IOException {
        File dir = activity.pdfDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        File file = new File(dir, name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            byte[] data = new byte[bytes];
            for (int i = 0; i < data.length; i++) {
                data[i] = (byte) (i * 31);
            }
            out.write(data);
        }
        return file;
    }

    private float dp(float value) {
        return value * activity.getResources().getDisplayMetrics().density;
    }

    // ------------------------------------------------------------------
    // 1. 底部三主入口 + 资源中心分段
    // ------------------------------------------------------------------

    public void testDockHasThreePrimaryTabsAndLibrarySegments() {
        ViewGroup bar = activity.findViewById(R.id.tab_bar);
        assertEquals(3, bar.getChildCount());
        assertEquals(R.id.tab_extract, bar.getChildAt(0).getId());
        assertEquals(R.id.tab_library, bar.getChildAt(1).getId());
        assertEquals(R.id.tab_settings, bar.getChildAt(2).getId());
        assertEquals("提取", text(R.id.tab_extract_label));
        assertEquals("资源库", text(R.id.tab_library_label));
        assertEquals("设置", text(R.id.tab_settings_label));
        assertEquals(View.VISIBLE, visibility(R.id.tool_dock_button));
        assertEquals("工具", text(R.id.tool_dock_label));
        ViewGroup segments = activity.findViewById(R.id.library_segment_items);
        assertEquals(3, segments.getChildCount());
        assertEquals(R.id.tab_gallery, segments.getChildAt(0).getId());
        assertEquals(R.id.tab_videos, segments.getChildAt(1).getId());
        assertEquals(R.id.tab_files, segments.getChildAt(2).getId());
        assertEquals("图库", text(R.id.tab_gallery_label));
        assertEquals("视频库", text(R.id.tab_videos_label));
        assertEquals("文件", text(R.id.tab_files_label));
        assertEquals(View.VISIBLE, visibility(R.id.library_segment));
        assertEquals(View.VISIBLE, visibility(R.id.library_refresh));
        assertEquals("资源中心", text(R.id.library_title));
        assertEquals(View.GONE, visibility(R.id.panel_library));
        assertEquals(View.VISIBLE, visibility(R.id.panel_extract));
    }

    // ------------------------------------------------------------------
    // 2. 资源分段切换、面板显隐与记住上次子页
    // ------------------------------------------------------------------

    public void testLibrarySegmentSwitchesSubPanelsAndRemembersLastSubTab() {
        clickView(R.id.tab_library);
        assertEquals(MainActivity.TAB_GALLERY, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_library));
        assertEquals(View.VISIBLE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_videos));
        assertEquals(View.GONE, visibility(R.id.panel_files));
        assertEquals(View.GONE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_settings));
        assertTrue(activity.findViewById(R.id.tab_gallery).isSelected());
        assertTrue(activity.findViewById(R.id.tab_library).isSelected());
        assertFalse(activity.findViewById(R.id.tab_extract).isSelected());

        clickView(R.id.tab_videos);
        assertEquals(MainActivity.TAB_VIDEOS, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_videos));
        assertEquals(View.GONE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_files));
        assertTrue(activity.findViewById(R.id.tab_videos).isSelected());
        assertFalse(activity.findViewById(R.id.tab_gallery).isSelected());
        assertEquals("视频库", text(R.id.videos_title));

        clickView(R.id.tab_files);
        assertEquals(MainActivity.TAB_FILES, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_files));
        assertEquals(View.GONE, visibility(R.id.panel_videos));
        assertTrue(activity.findViewById(R.id.tab_files).isSelected());
        assertEquals("文件管理", text(R.id.files_title));

        // 离开资源库再回来，应恢复上次停留的子页（文件）。
        clickView(R.id.tab_extract);
        assertEquals(MainActivity.TAB_EXTRACT, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_library));
        assertFalse(activity.findViewById(R.id.tab_library).isSelected());

        clickView(R.id.tab_library);
        assertEquals(MainActivity.TAB_FILES, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_library));
        assertEquals(View.VISIBLE, visibility(R.id.panel_files));
        assertEquals(View.GONE, visibility(R.id.panel_extract));
    }

    // ------------------------------------------------------------------
    // 3. 统一资源汇总随数据更新
    // ------------------------------------------------------------------

    public void testLibrarySummaryAggregatesFilesAndRefresh() throws Exception {
        clickView(R.id.tab_library);
        assertEquals("暂无作品、视频或文件", text(R.id.library_summary));

        writePdf("资源汇总样例.pdf", 2048);
        clickView(R.id.library_refresh);
        assertTrue("刷新后汇总应包含文件数: " + text(R.id.library_summary),
                waitUntil(() -> {
                    String s = text(R.id.library_summary);
                    return s.startsWith("作品 0 · 视频 0 · 文件 1 · 共 ");
                }, 5000));
        String summary = text(R.id.library_summary);
        assertFalse("汇总应展示总大小: " + summary, summary.endsWith("共 0 B"));

        deleteTree(activity.pdfDirectory());
        clickView(R.id.library_refresh);
        assertTrue("清空后汇总应回到空态: " + text(R.id.library_summary),
                waitUntil(() -> text(R.id.library_summary).equals("暂无作品、视频或文件"), 5000));
    }

    // ------------------------------------------------------------------
    // 4. 进入资源库动画与分段指示器滑动
    // ------------------------------------------------------------------

    public void testLibraryEnterAnimatesPanelAndSegmentIndicatorSettles() {
        final float[] startAlpha = new float[1];
        final float[] startIconScale = new float[1];
        final float[] startSegmentIconScale = new float[1];
        getInstrumentation().runOnMainSync(() -> {
            activity.showTab(MainActivity.TAB_LIBRARY);
            startAlpha[0] = activity.findViewById(R.id.panel_library).getAlpha();
            startIconScale[0] = activity.findViewById(R.id.tab_library_icon).getScaleX();
            startSegmentIconScale[0] = activity.findViewById(R.id.tab_gallery_icon).getScaleX();
        });
        assertTrue("资源库整体应从淡入开始: " + startAlpha[0], startAlpha[0] < 1f);
        assertTrue("底部资源库图标应回弹: " + startIconScale[0], startIconScale[0] < 1f);
        assertTrue("分段图标应回弹: " + startSegmentIconScale[0], startSegmentIconScale[0] < 1f);
        assertTrue("资源库动画应收敛", waitUntil(() -> {
            View library = activity.findViewById(R.id.panel_library);
            View gallery = activity.findViewById(R.id.panel_gallery);
            View icon = activity.findViewById(R.id.tab_library_icon);
            View segmentIcon = activity.findViewById(R.id.tab_gallery_icon);
            View indicator = activity.findViewById(R.id.library_segment_indicator);
            return library.getAlpha() == 1f && library.getTranslationY() == 0f
                    && gallery.getAlpha() == 1f && gallery.getTranslationY() == 0f
                    && icon.getScaleX() == 1f && icon.getScaleY() == 1f
                    && segmentIcon.getScaleX() == 1f && segmentIcon.getScaleY() == 1f
                    && indicator.getWidth() > 0 && indicator.getScaleX() == 1f;
        }, 5000));

        final float[] positions = new float[2];
        assertTrue(waitUntil(() -> {
            View indicator = activity.findViewById(R.id.library_segment_indicator);
            View gallery = activity.findViewById(R.id.tab_gallery);
            View items = activity.findViewById(R.id.library_segment_items);
            float expected = items.getLeft() + gallery.getLeft()
                    + (gallery.getWidth() - indicator.getWidth()) / 2f;
            positions[0] = indicator.getTranslationX();
            return indicator.getWidth() > 0 && Math.abs(positions[0] - expected) < 2f;
        }, 3000));
        onMain(() -> activity.showTab(MainActivity.TAB_VIDEOS));
        assertTrue("切到视频库后分段指示器应滑动到中间", waitUntil(() -> {
            View indicator = activity.findViewById(R.id.library_segment_indicator);
            View videos = activity.findViewById(R.id.tab_videos);
            View items = activity.findViewById(R.id.library_segment_items);
            float expected = items.getLeft() + videos.getLeft()
                    + (videos.getWidth() - indicator.getWidth()) / 2f;
            positions[1] = indicator.getTranslationX();
            return indicator.getWidth() > 0 && Math.abs(positions[1] - expected) < 2f
                    && indicator.getScaleX() == 1f
                    && activity.findViewById(R.id.panel_videos).getAlpha() == 1f;
        }, 5000));
        assertTrue("分段指示器应向右移动: " + positions[0] + " -> " + positions[1],
                positions[1] > positions[0] + dp(10));
    }

    // ------------------------------------------------------------------
    // 5. 底部主指示器：资源库子页共享「资源库」主入口
    // ------------------------------------------------------------------

    public void testBottomIndicatorStaysOnLibraryForAllSubTabs() {
        clickView(R.id.tab_library);
        final float[] expectedLibrary = new float[1];
        assertTrue("底部指示器应滑到资源库主入口", waitUntil(() -> {
            View indicator = activity.findViewById(R.id.tab_indicator);
            View tabBar = activity.findViewById(R.id.tab_bar);
            View library = activity.findViewById(R.id.tab_library);
            expectedLibrary[0] = tabBar.getLeft() + library.getLeft() + Math.round(dp(6));
            return indicator.getWidth() > 0
                    && Math.abs(indicator.getTranslationX() - expectedLibrary[0]) < 1f
                    && indicator.getScaleX() == 1f;
        }, 5000));
        onMain(() -> activity.showTab(MainActivity.TAB_FILES));
        getInstrumentation().waitForIdleSync();
        View indicator = activity.findViewById(R.id.tab_indicator);
        assertEquals("资源库内切换子页时底部主指示器不应乱跑",
                expectedLibrary[0], indicator.getTranslationX(), 1f);
    }

    // ------------------------------------------------------------------
    // 6. 返回键：资源库 -> 提取页
    // ------------------------------------------------------------------

    public void testBackFromLibraryReturnsToExtract() {
        clickView(R.id.tab_library);
        assertEquals(MainActivity.TAB_GALLERY, activity.currentTab());
        onMain(() -> activity.onBackPressed());
        getInstrumentation().waitForIdleSync();
        assertEquals(MainActivity.TAB_EXTRACT, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_library));
        assertTrue(activity.findViewById(R.id.tab_extract).isSelected());
    }

    // ------------------------------------------------------------------
    // 7. 设置页「提取加速」状态
    // ------------------------------------------------------------------

    public void testSettingsShowsSpeedLearningStatus() {
        clickView(R.id.tab_settings);
        assertEquals(View.VISIBLE, visibility(R.id.speed_status));
        String status = text(R.id.speed_status);
        assertFalse("提取加速状态不应为空", status.trim().isEmpty());
        if (activity.speedTuner().totalTrials() == 0) {
            assertEquals("暂无提速数据，完成一次提取后开始本地学习", status);
        } else {
            assertTrue("已有学习数据时应显示并发与样本: " + status,
                    status.startsWith("当前并发 ") && status.contains("已学习 "));
        }
    }

    // ------------------------------------------------------------------
    // 8. 5 秒内完成 Mock 提取 + 本地迭代学习 + 历史耗时
    // ------------------------------------------------------------------

    public void testExtractionFastUnderFiveSecondsLearnsSpeedAndWritesDuration() throws Exception {
        final MockHttpServer[] serverHolder = new MockHttpServer[1];
        final MockDouyin[] douyinHolder = new MockDouyin[1];
        MockHttpServer server = new MockHttpServer(request -> douyinHolder[0].handle(request),
                InetAddress.getByName("0.0.0.0"));
        serverHolder[0] = server;
        MockDouyin douyin = new MockDouyin(server.baseUrl(), jpegBytes(Color.BLUE),
                jpegBytes(Color.RED));
        douyinHolder[0] = douyin;
        try {
            MainActivity.extractorConfigOverride = douyin.config();
            onMain(() -> ((EditText) activity.findViewById(R.id.links_input))
                    .setText(douyin.shareText()));
            final int beforeTrials = activity.speedTuner().totalTrials();
            long start = SystemClock.elapsedRealtime();
            click(R.id.extract_button);
            waitForExtractionFinished(120000);
            long elapsed = SystemClock.elapsedRealtime() - start;
            dismissDialogs();
            assertTrue("提取后应写入历史", waitUntil(() -> activity.history().history().size() == 1, 5000));
            ExtractHistory.Record record = activity.history().history().list().get(0);
            assertTrue("历史记录应保存整条链路耗时: " + record.durationMs, record.durationMs > 0);
            assertTrue("提取链路耗时应控制在 5 秒内，实际 " + record.durationMs
                    + " ms（点击到结束含弹框共 " + elapsed + " ms）", record.durationMs < 5000);
            assertTrue("耗时记录不应超过测试总耗时", record.durationMs <= elapsed + 3000);
            assertTrue("本次提取耗时应喂给本地 SpeedTuner 迭代学习",
                    activity.speedTuner().totalTrials() > beforeTrials);

            clickView(R.id.tab_settings);
            String status = text(R.id.speed_status);
            assertTrue("设置页应展示最新学习状态: " + status,
                    status.contains("已学习 ") && status.contains("平均每张"));
        } finally {
            MainActivity.extractorConfigOverride = null;
            server.close();
        }
    }

    private byte[] jpegBytes(int color) {
        Bitmap bitmap = Bitmap.createBitmap(160, 160, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor(color);
        Paint paint = new Paint();
        paint.setColor(Color.WHITE);
        canvas.drawRect(20, 20, 140, 60, paint);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out);
        bitmap.recycle();
        return out.toByteArray();
    }
}
