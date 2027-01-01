package com.douyin.extractor;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * On-device tests for 5.4: the extract page's tools card moved into the
 * bottom-right tool sheet (including a library entry), the access & download
 * section gained a persisted selective-download switch, and the multi-image
 * selection sheet only saves the chosen images.
 */
public class MainActivityV54InstrumentedTest extends MainActivityTestBase {

    private final List<MockHttpServer> servers = new ArrayList<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        grantStoragePermission();
        MainActivity.extractorConfigOverride = null;
        UpdateController.apiUrlOverride = null;
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        onMain(() -> {
            if (activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            View advanced = activity.findViewById(R.id.advanced_panel);
            if (advanced != null && advanced.getVisibility() == View.VISIBLE) {
                activity.findViewById(R.id.advanced_toggle).performClick();
            }
            CheckBox selective = activity.findViewById(R.id.selective_download);
            if (selective != null) {
                selective.setChecked(false);
            }
            activity.settings().setSelectiveDownload(false);
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        waitUntil(() -> activity.findViewById(R.id.panel_extract).getAlpha() == 1f, 5000);
    }

    @Override
    protected void tearDown() throws Exception {
        onMain(() -> {
            ImageSelectionSheet sheet = activity.imageSelectionSheet();
            if (sheet != null) {
                sheet.dismiss();
            }
            if (activity.tools() != null && activity.tools().isOpen()) {
                activity.tools().closeSheet(false);
            }
            CheckBox selective = activity.findViewById(R.id.selective_download);
            if (selective != null) {
                selective.setChecked(false);
            }
            activity.settings().setSelectiveDownload(false);
            activity.showTab(MainActivity.TAB_EXTRACT);
        });
        dismissDialogs();
        MainActivity.extractorConfigOverride = null;
        for (MockHttpServer server : servers) {
            server.close();
        }
        servers.clear();
        deleteTree(activity.galleryRoot());
        deleteTree(activity.pdfDirectory());
        deleteTree(activity.docDirectory());
        deleteTree(albumDirectory(Environment.DIRECTORY_PICTURES));
        deleteTree(albumDirectory(Environment.DIRECTORY_MOVIES));
        super.tearDown();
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

    private void openSheetAndWait() {
        onMain(() -> activity.tools().toolButton().performClick());
        assertTrue("底部工具面板应展开", waitUntil(() -> {
            View sheet = activity.tools().sheet();
            return activity.tools().isOpen()
                    && sheet.getVisibility() == View.VISIBLE
                    && sheet.getTranslationY() == 0f
                    && sheet.getAlpha() == 1f;
        }, 6000));
    }

    private MockHttpServer startServer(MockHttpServer.Handler handler) throws IOException {
        MockHttpServer server = new MockHttpServer(handler, InetAddress.getByName("0.0.0.0"));
        servers.add(server);
        return server;
    }

    private MockDouyin startDouyin() throws IOException {
        final MockDouyin[] holder = new MockDouyin[1];
        MockHttpServer server = startServer(request -> holder[0].handle(request));
        MockDouyin douyin = new MockDouyin(server.baseUrl(),
                jpegBytes(Color.BLUE), jpegBytes(Color.RED));
        holder[0] = douyin;
        return douyin;
    }

    private byte[] jpegBytes(int color) {
        // 纯色小图不足提取器的 1 KB 阈值，加条纹让测试图超过阈值。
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
        byte[] data = out.toByteArray();
        assertTrue("测试图片应大于 1 KB，实际 " + data.length + " 字节", data.length > 2048);
        return data;
    }

    private void setInput(String link) {
        onMain(() -> {
            ((EditText) activity.findViewById(R.id.links_input)).setText(link);
            ((EditText) activity.findViewById(R.id.cookie_input)).setText("");
        });
    }

    private void enableSelectiveDownload() {
        onMain(() -> {
            View advanced = activity.findViewById(R.id.advanced_panel);
            if (advanced.getVisibility() != View.VISIBLE) {
                activity.findViewById(R.id.advanced_toggle).performClick();
            }
            CheckBox selective = activity.findViewById(R.id.selective_download);
            selective.setChecked(true);
        });
        assertTrue(activity.settings().selectiveDownload());
    }

    private static int countImages(File dir) {
        int count = 0;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File file : files) {
                String name = file.getName().toLowerCase(java.util.Locale.ROOT);
                if (name.endsWith(".jpg") || name.endsWith(".jpeg")
                        || name.endsWith(".png") || name.endsWith(".webp")) {
                    count++;
                }
            }
        }
        return count;
    }

    private File[] workDirs() {
        File[] dirs = activity.galleryRoot().listFiles(File::isDirectory);
        return dirs == null ? new File[0] : dirs;
    }

    private File[] pdfs() {
        File[] files = activity.pdfDirectory()
                .listFiles((dir, name) -> name.endsWith(".pdf"));
        return files == null ? new File[0] : files;
    }

    // ------------------------------------------------------------------
    // 1. 提取页工具卡迁移到底部工具面板
    // ------------------------------------------------------------------

    public void testExtractionToolsCardMovedIntoBottomToolSheet() {
        assertEquals("提取页不应再保留旧的图片转 PDF 按钮", 0,
                activity.getResources().getIdentifier(
                        "pdf_button", "id", activity.getPackageName()));
        assertEquals("提取页不应再保留旧的打开图库按钮", 0,
                activity.getResources().getIdentifier(
                        "open_gallery_button", "id", activity.getPackageName()));
        assertEquals(10, activity.tools().toolItemCount());

        View libraryItem = activity.tools().toolItem(ToolCatalog.TOOL_LIBRARY);
        assertNotNull("底部工具面板应有资源库入口", libraryItem);
        assertEquals("库", ((TextView) libraryItem.findViewById(R.id.tool_glyph))
                .getText().toString());
        assertEquals("打开资源库", ((TextView) libraryItem.findViewById(R.id.tool_title))
                .getText().toString());
        assertTrue(String.valueOf(libraryItem.getContentDescription()).contains("图库 · 视频库 · 文件"));

        openSheetAndWait();
        onMain(() -> activity.tools().toolItem(ToolCatalog.TOOL_LIBRARY).performClick());
        assertTrue("点工具面板里的资源库入口应关闭面板并切换页签", waitUntil(() ->
                visibility(R.id.tool_sheet) == View.GONE
                        && activity.currentTab() == MainActivity.TAB_GALLERY, 5000));
        assertEquals(View.VISIBLE, visibility(R.id.panel_library));
        assertEquals(View.VISIBLE, visibility(R.id.panel_gallery));
    }

    // ------------------------------------------------------------------
    // 2. 访问与下载：选择性下载开关
    // ------------------------------------------------------------------

    public void testAdvancedPanelShowsPersistedSelectiveDownloadOption() {
        onMain(() -> activity.findViewById(R.id.advanced_toggle).performClick());
        assertEquals(View.VISIBLE, visibility(R.id.advanced_panel));
        final CheckBox selective = activity.findViewById(R.id.selective_download);
        assertNotNull(selective);
        assertEquals(View.VISIBLE, selective.getVisibility());
        assertEquals("选择性下载图文图片", selective.getText().toString());
        assertFalse("默认不应开启选择性下载", selective.isChecked());
        TextView help = activity.findViewById(R.id.selective_download_help);
        assertEquals(View.VISIBLE, help.getVisibility());
        assertTrue(help.getText().toString().contains("未选中的图片不会下载"));
        assertEquals(View.VISIBLE, visibility(R.id.download_video));

        onMain(selective::performClick);
        assertTrue(selective.isChecked());
        assertTrue("开关应写入设置", activity.settings().selectiveDownload());
        assertTrue("重新读取设置仍为开启", AppSettings.from(activity).selectiveDownload());

        onMain(selective::performClick);
        assertFalse(selective.isChecked());
        assertFalse(activity.settings().selectiveDownload());
    }

    // ------------------------------------------------------------------
    // 3. 选择性下载：只保存勾选的图片
    // ------------------------------------------------------------------

    public void testSelectiveDownloadSavesOnlyChosenImage() throws Exception {
        MockDouyin douyin = startDouyin();
        MainActivity.extractorConfigOverride = douyin.config();
        setInput(douyin.shareText());
        enableSelectiveDownload();

        click(R.id.extract_button);
        assertTrue("多图图文应先弹出图片选择面板",
                waitUntil(() -> activity.imageSelectionSheet() != null, 60000));
        final ImageSelectionSheet sheet = activity.imageSelectionSheet();
        assertTrue("选择面板应完成显示", waitUntil(
                () -> sheet.dialog() != null && sheet.isShowing(), 5000));
        assertEquals(2, sheet.selection().total());
        assertEquals(2, sheet.selection().selectedCount());
        assertEquals("下载所选 (2)", sheet.confirmButton().getText().toString());
        assertEquals("已选 2 / 2 张", sheet.countView().getText().toString());
        assertEquals("共 2 张 · 点按图片可切换选中",
                sheet.subtitleView().getText().toString());

        // 点第一张取消选中，只保留第二张。
        onMain(() -> sheet.gridView().performItemClick(null, 0, 0));
        assertFalse(sheet.selection().isSelected(0));
        assertTrue(sheet.selection().isSelected(1));
        assertEquals(1, sheet.selection().selectedCount());
        assertEquals("下载所选 (1)", sheet.confirmButton().getText().toString());
        assertEquals("已选 1 / 2 张", sheet.countView().getText().toString());

        onMain(() -> sheet.confirmButton().performClick());
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertTrue("状态应显示全部成功: " + text(R.id.status_view)
                        + "\n日志:\n" + text(R.id.log_view),
                text(R.id.status_view).startsWith("全部成功"));
        File[] works = workDirs();
        assertEquals("只生成一个作品目录", 1, works.length);
        File work = works[0];
        assertFalse("未选中的第一张不应下载", new File(work, "001.jpg").exists());
        assertTrue("选中的第二张应保存且保留原序号",
                new File(work, "002.jpg").exists());
        assertEquals(1, countImages(work));

        String info = new String(java.nio.file.Files.readAllBytes(
                new File(work, "info.json").toPath()), StandardCharsets.UTF_8);
        JSONObject meta = new JSONObject(info);
        assertEquals(1, meta.getInt("selected_image_count"));
        assertEquals(2, meta.getJSONArray("selected_indices").getInt(0));
        assertEquals(1, meta.getJSONArray("selected_indices").length());

        String log = text(R.id.log_view);
        assertTrue("日志应记录选择结果: " + log,
                log.contains("选择性下载：已选 1 / 2 张图片"));
        assertTrue("下载日志应按已选数量统计: " + log, log.contains("图片完成: 1/1"));

        File[] pdfs = pdfs();
        assertEquals("自动 PDF 应只包含选中的图片", 1, pdfs.length);
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                pdfs[0], ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(descriptor);
        try {
            assertEquals("1 张选中图片生成 1 页 PDF", 1, renderer.getPageCount());
        } finally {
            renderer.close();
            descriptor.close();
        }
        assertNull(activity.imageSelectionSheet());
    }

    // ------------------------------------------------------------------
    // 4. 选择过程中停止任务不会卡住或留下半成品
    // ------------------------------------------------------------------

    public void testStoppingWhileSelectingCancelsExtraction() throws Exception {
        MockDouyin douyin = startDouyin();
        MainActivity.extractorConfigOverride = douyin.config();
        setInput(douyin.shareText());
        enableSelectiveDownload();

        click(R.id.extract_button);
        assertTrue("应等待图片选择面板出现",
                waitUntil(() -> activity.imageSelectionSheet() != null, 60000));
        final ImageSelectionSheet sheet = activity.imageSelectionSheet();
        assertTrue("选择面板应完成显示", waitUntil(
                () -> sheet.dialog() != null && sheet.isShowing(), 5000));

        onMain(() -> sheet.stopButton().performClick());
        waitForExtractionFinished(60000);
        dismissDialogs();

        assertEquals("已停止", text(R.id.status_view));
        assertTrue("日志应包含 [停止]: " + text(R.id.log_view),
                text(R.id.log_view).contains("[停止]"));
        assertEquals("停止后不应保存作品目录", 0, workDirs().length);
        assertEquals("停止后不应生成 PDF", 0, pdfs().length);
        assertNull("选择面板应关闭并释放", activity.imageSelectionSheet());
        assertTrue("停止后开始提取按钮应恢复可用",
                activity.findViewById(R.id.extract_button).isEnabled());
        assertTrue("选择面板的窗口应已关闭",
                waitUntil(() -> !sheet.isShowing(), 3000));
    }
}
