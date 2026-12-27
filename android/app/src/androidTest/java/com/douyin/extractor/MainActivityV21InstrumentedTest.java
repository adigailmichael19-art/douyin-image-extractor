package com.douyin.extractor;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.UiAutomation;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.SystemClock;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ListView;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * On-device tests for the 2.1 gallery changes: MP4 files show up next to the
 * images, selected media (images and videos) can be deleted, and a whole work
 * folder can be deleted from the list row or from the detail panel.
 */
public class MainActivityV21InstrumentedTest extends MainActivityTestBase {

    private static final String WORK_ID = "7710508486577620860";
    private static final String WORK_DIR = "作品_" + WORK_ID;
    private static final String DEFAULT_API = "https://api.github.com";
    private static final String WORK_DELETE_LABEL = "删除作品";

    private File scratchPdf;

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        GitHubPublisher.apiBase = DEFAULT_API;
        wipeGalleryRoot();
        onMain(() -> activity.refreshGallery());
    }

    @Override
    protected void tearDown() throws Exception {
        MainActivity.extractorConfigOverride = null;
        GitHubPublisher.apiBase = DEFAULT_API;
        if (scratchPdf != null && scratchPdf.exists()) {
            //noinspection ResultOfMethodCallIgnored
            scratchPdf.delete();
        }
        scratchPdf = null;
        wipeGalleryRoot();
        super.tearDown();
    }

    // ------------------------------------------------------------------
    // 图库：视频与图片一起显示
    // ------------------------------------------------------------------

    public void testGalleryListsImagesAndVideos() throws Throwable {
        File work = createWork(WORK_DIR, WORK_ID, 2, 1);
        onMain(() -> activity.refreshGallery());

        assertEquals(1, activity.gallery().workCount());
        GalleryController.Work listed = activity.gallery().workAt(0);
        String meta = GalleryController.workMeta(activity, listed, "12-27 10:00");
        assertTrue("列表第二行应包含图片数: " + meta, meta.contains("2 张图片"));
        assertTrue("列表第二行应包含视频数: " + meta, meta.contains("1 个视频"));

        assertTrue(onMain(() -> activity.gallery().openWork(0)));
        assertEquals(2, activity.gallery().imageCount());
        assertEquals(1, activity.gallery().videoCount());
        assertEquals(3, activity.gallery().fileCount());
        assertEquals("网格顺序应为图片在前、视频在后",
                "video.mp4", activity.gallery().currentFiles().get(2).getName());
        assertTrue(new File(work, "video.mp4").isFile());
        assertEquals(View.VISIBLE, visibility(R.id.image_panel));
    }

    public void testGalleryListsFolderWithoutMedia() throws Throwable {
        File leftover = new File(activity.galleryRoot(), "残留文件夹");
        assertTrue(leftover.mkdirs());
        onMain(() -> activity.refreshGallery());

        assertEquals("没有媒体文件的文件夹也应出现在列表里", 1, activity.gallery().workCount());
        String meta = GalleryController.workMeta(activity, activity.gallery().workAt(0), "12-27 10:00");
        assertTrue("无媒体文件时应给出提示: " + meta, meta.contains("无媒体文件"));
    }

    // ------------------------------------------------------------------
    // 图库：删除选中的图片与视频
    // ------------------------------------------------------------------

    public void testGalleryDeleteRemovesSelectedImageAndVideo() throws Throwable {
        File work = createWork(WORK_DIR, WORK_ID, 2, 1);
        File outside = new File(activity.galleryRoot(), "keep.txt");
        writeText(outside, "keep");
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        onMain(() -> {
            activity.gallery().toggleSelection(0);   // 001.jpg
            activity.gallery().toggleSelection(2);   // video.mp4
        });
        assertEquals(2, activity.gallery().selectedCount());
        assertEquals("合成 PDF 只统计图片", 1, activity.gallery().selectedImages().size());

        onMain(() -> activity.gallery().deleteSelected());
        confirmDialogAfterMessage("确定删除选中的", "删除");

        assertTrue("删除未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().selectedCount() == 0
                        && activity.gallery().fileCount() == 1, 15000));
        assertFalse(new File(work, "001.jpg").exists());
        assertTrue(new File(work, "002.jpg").exists());
        assertFalse("选中的 MP4 应被删除", new File(work, "video.mp4").exists());
        assertTrue("作品文件夹应保留", work.isDirectory());
        assertTrue("应用目录之外的文件不应被删除", outside.exists());
    }

    public void testPdfNeedsImagesWhenOnlyVideoSelected() throws Throwable {
        createWork(WORK_DIR, WORK_ID, 1, 1);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        onMain(() -> activity.gallery().toggleSelection(1));   // video.mp4
        File dir = pdfDirectory();
        int before = countPdfs(dir);

        onMain(() -> activity.gallery().exportSelectedToPdf());

        assertNotNull("只选视频时应给出提示", activity.gallery().lastMessage());
        assertTrue("提示应说明需要图片: " + activity.gallery().lastMessage(),
                activity.gallery().lastMessage().contains("图片"));
        assertEquals("不应生成 PDF", before, countPdfs(dir));
        assertEquals("选择应保持不变", 1, activity.gallery().selectedCount());
    }

    // ------------------------------------------------------------------
    // 图库：删除整个作品（文件夹）
    // ------------------------------------------------------------------

    public void testGalleryDeleteWorkRemovesWholeFolder() throws Throwable {
        File work = createWork(WORK_DIR, WORK_ID, 2, 1);
        File pdf = new File(pdfDirectory(), "图文_测试_" + WORK_ID + ".pdf");
        assertTrue(pdf.getParentFile().exists() || pdf.getParentFile().mkdirs());
        writeText(pdf, "%PDF-1.4 scratch");
        scratchPdf = pdf;
        onMain(() -> activity.refreshGallery());

        onMain(() -> activity.gallery().deleteWork(0));
        confirmDialogAfterMessage("确定删除作品", WORK_DELETE_LABEL);

        assertTrue("作品删除未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().workCount() == 0, 15000));
        assertFalse("作品文件夹应被删除", work.exists());
        assertTrue("已生成的 PDF 不应被删除", pdf.isFile());
        assertEquals(View.VISIBLE, visibility(R.id.gallery_empty));
    }

    public void testWorkRowDeleteButtonRemovesFolder() throws Throwable {
        File work = createWork(WORK_DIR, WORK_ID, 1, 1);
        onMain(() -> activity.refreshGallery());
        assertEquals(1, activity.gallery().workCount());

        onMain(() -> {
            ListView list = activity.gallery().workListView();
            View row = list.getAdapter().getView(0, null, list);
            row.findViewById(R.id.work_delete).performClick();
        });
        confirmDialogAfterMessage("确定删除作品", WORK_DELETE_LABEL);

        assertTrue("作品删除未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().workCount() == 0, 15000));
        assertFalse(work.exists());
    }

    public void testGalleryDeleteCurrentWorkFromDetailPanel() throws Throwable {
        File work = createWork(WORK_DIR, WORK_ID, 1, 0);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        assertTrue(activity.gallery().isWorkOpen());

        onMain(() -> activity.gallery().deleteCurrentWork());
        confirmDialogAfterMessage("确定删除作品", WORK_DELETE_LABEL);

        assertTrue("作品删除未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().workCount() == 0
                        && !activity.gallery().isWorkOpen(), 15000));
        assertFalse(work.exists());
        assertEquals("详情页应关闭", View.GONE, visibility(R.id.image_panel));
    }

    public void testGalleryDeletesEmptyFolder() throws Throwable {
        File leftover = new File(activity.galleryRoot(), "残留文件夹");
        assertTrue(leftover.mkdirs());
        onMain(() -> activity.refreshGallery());
        assertEquals(1, activity.gallery().workCount());

        onMain(() -> activity.gallery().deleteWork(0));
        confirmDialogAfterMessage("确定删除作品", WORK_DELETE_LABEL);

        assertTrue("空文件夹删除未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().workCount() == 0, 15000));
        assertFalse("空文件夹应被删除", leftover.exists());
    }

    // ------------------------------------------------------------------
    // 图库：视频不进图片查看器
    // ------------------------------------------------------------------

    public void testVideoDoesNotOpenImageViewer() throws Throwable {
        createWork(WORK_DIR, WORK_ID, 1, 1);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));

        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor(
                ImageViewerActivity.class.getName(), null, false);
        getInstrumentation().addMonitor(monitor);
        onMain(() -> activity.gallery().openViewer(1));   // video.mp4
        Activity opened = getInstrumentation().waitForMonitorWithTimeout(monitor, 3000);
        getInstrumentation().removeMonitor(monitor);

        assertNull("视频不应打开图片查看器", opened);
        assertNotNull("应提示视频不支持预览", activity.gallery().lastMessage());
        assertTrue("提示应提到视频: " + activity.gallery().lastMessage(),
                activity.gallery().lastMessage().contains("视频"));
    }

    public void testViewerOpensAtImageWhenVideosPresent() throws Throwable {
        createWork(WORK_DIR, WORK_ID, 2, 1);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));

        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor(
                ImageViewerActivity.class.getName(), null, false);
        getInstrumentation().addMonitor(monitor);
        onMain(() -> activity.gallery().openViewer(1));   // 002.jpg
        Activity opened = getInstrumentation().waitForMonitorWithTimeout(monitor, 30000);
        getInstrumentation().removeMonitor(monitor);

        assertNotNull("图片查看器未打开", opened);
        try {
            ImageViewerActivity viewer = (ImageViewerActivity) opened;
            // 网格第 2 格是 002.jpg（视频排在图片之后），查看器只收图片，所以是第 2 / 2 张。
            assertEquals("查看器只应包含图片", "2 / 2", counterOf(viewer));
            int startIndex = onMain(viewer::currentIndex);
            assertEquals(1, startIndex);
        } finally {
            onMain(opened::finish);
        }
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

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

    /**
     * Waits until the confirmation dialog really is the active window, then
     * clicks its button. Without the wait a slow emulator can make the click
     * land on the work row's 「删除作品」 button instead of the dialog.
     */
    private void confirmDialogAfterMessage(String messageFragment, String label) {
        for (int attempt = 0; attempt < 50; attempt++) {
            if (activeWindowHasText(messageFragment)) {
                break;
            }
            SystemClock.sleep(200);
        }
        for (int attempt = 0; attempt < 30; attempt++) {
            if (clickDialogButton(label)) {
                getInstrumentation().waitForIdleSync();
                return;
            }
            SystemClock.sleep(200);
        }
        fail("未找到对话框按钮: " + label);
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
        CharSequence text = node.getText();
        if (text != null && text.toString().contains(fragment)) {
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

    private String counterOf(Activity viewer) {
        return ((TextView) viewer.findViewById(R.id.viewer_counter)).getText().toString();
    }

    private void wipeGalleryRoot() {
        deleteRecursive(activity.galleryRoot());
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

    private File createWork(String dirName, String awemeId, int images, int videos)
            throws Exception {
        File root = activity.galleryRoot();
        if (!root.exists() && !root.mkdirs()) {
            fail("无法创建图库根目录: " + root.getAbsolutePath());
        }
        File dir = new File(root, dirName);
        if (!dir.exists() && !dir.mkdirs()) {
            fail("无法创建作品目录: " + dir.getAbsolutePath());
        }
        for (int i = 1; i <= images; i++) {
            writeBytes(new File(dir, String.format(Locale.ROOT, "%03d.jpg", i)),
                    jpegBytes(i % 2 == 0 ? Color.RED : Color.BLUE));
        }
        for (int i = 1; i <= videos; i++) {
            String name = videos == 1 ? "video.mp4" : String.format(Locale.ROOT, "video_%02d.mp4", i);
            writeBytes(new File(dir, name), mp4Bytes());
        }
        JSONObject info = new JSONObject();
        info.put("aweme_id", awemeId);
        info.put("type", videos > 0 ? "video" : "note");
        info.put("desc", "测试作品 " + awemeId);
        info.put("author", "测试作者");
        info.put("source_url", "https://v.douyin.com/test/");
        info.put("image_count", images);
        info.put("video_url", videos > 0 ? "https://example.com/video.mp4" : "");
        writeText(new File(dir, "info.json"), info.toString(2));
        writeText(new File(dir, "caption.txt"),
                "作者: 测试作者\n文案: 测试作品 " + awemeId + "\n链接: https://v.douyin.com/test/\n");
        return dir;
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

    /** A stand-in MP4: the gallery only needs the extension for listing and deleting. */
    private static byte[] mp4Bytes() {
        byte[] data = new byte[4096];
        byte[] header = "ftypisom".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, data, 4, header.length);
        return data;
    }

    private static void writeBytes(File file, byte[] data) throws IOException {
        FileOutputStream output = new FileOutputStream(file);
        try {
            output.write(data);
        } finally {
            output.close();
        }
    }

    private static void writeText(File file, String text) throws IOException {
        writeBytes(file, text.getBytes(StandardCharsets.UTF_8));
    }

    private static int countPdfs(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".pdf"));
        return files == null ? 0 : files.length;
    }
}
