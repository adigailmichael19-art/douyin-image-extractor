package com.douyin.extractor;

import android.app.UiAutomation;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.View;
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
 * On-device tests for the 2.3 file manager: the 「文件」 tab lists the local
 * files the app wrote (generated PDFs and the copies exported to the phone
 * album) and deletes the selected ones straight from local storage.
 */
public class MainActivityV23InstrumentedTest extends MainActivityTestBase {

    private static final String ALBUM = "DouyinExtractor";
    private static final String CONFIRM_DELETE = "直接删除";

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        grantStoragePermission();
        wipeAll();
        onMain(() -> activity.showTab(MainActivity.TAB_EXTRACT));
    }

    @Override
    protected void tearDown() throws Exception {
        MainActivity.extractorConfigOverride = null;
        wipeAll();
        super.tearDown();
    }

    // ------------------------------------------------------------------
    // 页签与列表
    // ------------------------------------------------------------------

    public void testFilesTabShowsPanelAmongFourTabs() {
        assertEquals(View.VISIBLE, visibility(R.id.tab_files));
        clickView(R.id.tab_files);
        assertEquals(MainActivity.TAB_FILES, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_files));
        assertEquals(View.GONE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_settings));
        assertEquals("文件管理", text(R.id.files_title));

        clickView(R.id.tab_gallery);
        assertEquals(MainActivity.TAB_GALLERY, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_files));
        clickView(R.id.tab_settings);
        assertEquals(MainActivity.TAB_SETTINGS, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_settings));
        assertEquals(View.GONE, visibility(R.id.panel_files));
        clickView(R.id.tab_extract);
        assertEquals(MainActivity.TAB_EXTRACT, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_files));
    }

    public void testFilesTabShowsEmptyStateWhenNothingExists() {
        clickView(R.id.tab_files);

        assertEquals(0, activity.files().entryCount());
        assertEquals(View.VISIBLE, visibility(R.id.files_empty));
        assertEquals(View.GONE, visibility(R.id.files_list));
        assertEquals("还没有可管理的本地文件", text(R.id.files_summary));
        assertFalse("没有选中文件时删除按钮应禁用", activity.files().deleteButton().isEnabled());
    }

    public void testFilesTabListsPdfsAndAlbumCopiesInOrder() throws Exception {
        File pdfOld = writePdf("图文_旧作品_111.pdf", "old-pdf", 1_000L);
        File pdfNew = writePdf("图库_20261227.pdf", "newer-pdf", 3_000L);
        File imgOld = writeAlbumImage("7710_001.jpg", 2_000L);
        File imgNew = writeAlbumImage("7710_002.jpg", 4_000L);
        File video = writeAlbumVideo("7710_video.mp4", 1_500L);
        // 其它目录的同名文件不归文件管理管
        writeFile(new File(activity.galleryRoot(), "7710_003.jpg"), "gallery-only");
        writeFile(new File(activity.getFilesDir(), "内部笔记.pdf"), "private");

        clickView(R.id.tab_files);

        assertEquals("只列出 PDF 与相册副本", 5, activity.files().entryCount());
        assertEquals(pdfNew.getName(), activity.files().entryAt(0).name);
        assertEquals(pdfOld.getName(), activity.files().entryAt(1).name);
        assertEquals(imgNew.getName(), activity.files().entryAt(2).name);
        assertEquals(imgOld.getName(), activity.files().entryAt(3).name);
        assertEquals(video.getName(), activity.files().entryAt(4).name);
        assertEquals(LocalFileOps.TYPE_PDF, activity.files().entryAt(0).type);
        assertEquals(LocalFileOps.TYPE_IMAGE, activity.files().entryAt(2).type);
        assertEquals(LocalFileOps.TYPE_VIDEO, activity.files().entryAt(4).type);
        assertEquals("Documents/douyin_pdfs", activity.files().entryAt(0).location);
        assertEquals("Pictures/DouyinExtractor", activity.files().entryAt(2).location);
        assertEquals("Movies/DouyinExtractor", activity.files().entryAt(4).location);
        assertEquals(pdfNew.length(), activity.files().entryAt(0).size);

        long total = pdfOld.length() + pdfNew.length() + imgOld.length() + imgNew.length()
                + video.length();
        String expectedSummary = "PDF 2 个 · 相册图片 2 张 · 相册视频 1 个 · 共 "
                + LocalFileOps.formatSize(total);
        assertEquals(expectedSummary, text(R.id.files_summary));
        assertEquals(View.GONE, visibility(R.id.files_empty));
        assertEquals(View.VISIBLE, visibility(R.id.files_list));

        ListView list = activity.files().listView();
        View pdfRow = list.getAdapter().getView(0, null, list);
        assertEquals(pdfNew.getName(),
                ((TextView) pdfRow.findViewById(R.id.file_item_name)).getText().toString());
        assertEquals("PDF",
                ((TextView) pdfRow.findViewById(R.id.file_type_badge)).getText().toString());
        View imageRow = list.getAdapter().getView(2, null, list);
        assertEquals("图片",
                ((TextView) imageRow.findViewById(R.id.file_type_badge)).getText().toString());
        View videoRow = list.getAdapter().getView(4, null, list);
        assertEquals("视频",
                ((TextView) videoRow.findViewById(R.id.file_type_badge)).getText().toString());
        String videoMeta = ((TextView) videoRow.findViewById(R.id.file_item_meta)).getText().toString();
        assertTrue("第二行应包含大小、时间与位置: " + videoMeta,
                videoMeta.contains(LocalFileOps.formatSize(video.length()))
                        && videoMeta.contains("Movies/DouyinExtractor"));
    }

    public void testRefreshPicksUpNewLocalFiles() throws Exception {
        clickView(R.id.tab_files);
        assertEquals(0, activity.files().entryCount());

        writePdf("图文_刷新测试.pdf", "fresh", 1_000L);
        click(R.id.files_refresh);

        assertEquals(1, activity.files().entryCount());
        assertEquals("图文_刷新测试.pdf", activity.files().entryAt(0).name);
        assertEquals(View.VISIBLE, visibility(R.id.files_list));
    }

    // ------------------------------------------------------------------
    // 选择
    // ------------------------------------------------------------------

    public void testSelectAllAndToggleSelection() throws Exception {
        writePdf("图文_一.pdf", "a", 1_000L);
        writeAlbumImage("7710_001.jpg", 2_000L);
        clickView(R.id.tab_files);
        assertEquals(2, activity.files().entryCount());

        onMain(() -> activity.files().toggleSelection(0));
        assertEquals(1, activity.files().selectedCount());
        assertTrue("有选中文件时删除按钮应可用", activity.files().deleteButton().isEnabled());

        onMain(() -> activity.files().selectAllFiles());
        assertTrue(activity.files().allSelected());
        assertEquals(2, activity.files().selectedCount());
        assertEquals("取消选择", activity.files().selectAllButton().getText().toString());

        clickView(R.id.files_select_all);
        assertEquals("再点一次应取消全选", 0, activity.files().selectedCount());
        assertEquals("全选", activity.files().selectAllButton().getText().toString());
        assertFalse(activity.files().deleteButton().isEnabled());

        onMain(() -> {
            activity.files().toggleSelection(1);
            activity.files().toggleSelection(1);
        });
        assertEquals("再次点击同一项应取消选择", 0, activity.files().selectedCount());
    }

    public void testDeleteSelectedWithoutSelectionPrompts() {
        clickView(R.id.tab_files);
        onMain(() -> activity.files().deleteSelected());
        assertEquals("请先选择文件", activity.files().lastMessage());
    }

    // ------------------------------------------------------------------
    // 直接删除本地文件
    // ------------------------------------------------------------------

    public void testDeleteSelectedPdfDirectlyRemovesLocalFile() throws Exception {
        File pdfA = writePdf("图文_要删除.pdf", "delete-me", 1_000L);
        long sizeA = pdfA.length();
        File pdfB = writePdf("图库_保留.pdf", "keep-me", 2_000L);
        clickView(R.id.tab_files);
        int index = activity.files().entryIndexByName(pdfA.getName());
        assertTrue(index >= 0);
        onMain(() -> activity.files().toggleSelection(index));

        onMain(() -> activity.files().deleteSelected());
        confirmDialogAfterMessage("将从本机存储直接删除", CONFIRM_DELETE);

        assertTrue("删除未完成: " + activity.files().lastMessage(),
                waitUntil(() -> activity.files().lastMessage() != null, 15000));
        assertFalse("PDF 文件应从本地存储删除", pdfA.exists());
        assertTrue("未选中的 PDF 应保留", pdfB.exists());
        assertEquals(1, activity.files().entryCount());
        assertEquals(pdfB.getName(), activity.files().entryAt(0).name);
        assertEquals(0, activity.files().selectedCount());
        assertEquals("已删除 1 个本地文件，释放 " + LocalFileOps.formatSize(sizeA),
                activity.files().lastMessage());

        // 列表刷新后不再出现已删除的 PDF
        onMain(() -> activity.files().refresh());
        assertEquals(1, activity.files().entryCount());
        assertEquals(pdfB.getName(), activity.files().entryAt(0).name);
    }

    public void testDeleteSelectedAlbumImageAndVideoDirectlyRemovesLocalFiles() throws Exception {
        File image = writeAlbumImage("7710_001.jpg", 2_000L);
        File video = writeAlbumVideo("7710_video.mp4", 3_000L);
        long deletedBytes = image.length() + video.length();
        File keepImage = writeAlbumImage("7710_002.jpg", 1_500L);
        File keepPdf = writePdf("图文_保留.pdf", "pdf", 1_000L);
        File outside = writeFile(new File(activity.galleryRoot(), "作品目录.jpg"), "keep");

        clickView(R.id.tab_files);
        assertEquals(4, activity.files().entryCount());
        final int imageIndex = activity.files().entryIndexByName(image.getName());
        final int videoIndex = activity.files().entryIndexByName(video.getName());
        assertTrue(imageIndex >= 0 && videoIndex >= 0);
        onMain(() -> {
            activity.files().toggleSelection(imageIndex);
            activity.files().toggleSelection(videoIndex);
        });
        assertEquals(2, activity.files().selectedCount());

        onMain(() -> activity.files().deleteSelected());
        confirmDialogAfterMessage("将从本机存储直接删除", CONFIRM_DELETE);

        assertTrue("删除未完成: " + activity.files().lastMessage(),
                waitUntil(() -> activity.files().lastMessage() != null, 15000));
        assertFalse("相册图片副本应从本地存储删除", image.exists());
        assertFalse("相册视频副本应从本地存储删除", video.exists());
        assertTrue("未选中的相册图片应保留", keepImage.exists());
        assertTrue("未选中的 PDF 应保留", keepPdf.exists());
        assertTrue("图库目录里的文件不受文件管理影响", outside.exists());
        assertEquals(2, activity.files().entryCount());
        assertEquals(0, activity.files().selectedCount());
        String expected = "已删除 2 个本地文件，释放 "
                + LocalFileOps.formatSize(deletedBytes);
        assertEquals(expected, activity.files().lastMessage());
    }

    public void testDeleteAllFilesLeavesEmptyState() throws Exception {
        writePdf("图文_一.pdf", "a", 1_000L);
        writeAlbumImage("7710_001.jpg", 2_000L);
        writeAlbumVideo("7710_video.mp4", 3_000L);
        clickView(R.id.tab_files);

        clickView(R.id.files_select_all);
        assertEquals(3, activity.files().selectedCount());
        onMain(() -> activity.files().deleteSelected());
        confirmDialogAfterMessage("将从本机存储直接删除", CONFIRM_DELETE);

        assertTrue("删除未完成: " + activity.files().lastMessage(),
                waitUntil(() -> activity.files().lastMessage() != null, 15000));
        assertEquals(0, activity.files().entryCount());
        assertEquals(View.VISIBLE, visibility(R.id.files_empty));
        assertEquals(View.GONE, visibility(R.id.files_list));
        assertEquals("还没有可管理的本地文件", text(R.id.files_summary));
        assertEquals("已删除 3 个本地文件", activity.files().lastMessage().split("，")[0]);
    }

    public void testCancelDeleteKeepsFiles() throws Exception {
        File pdf = writePdf("图文_保留.pdf", "keep", 1_000L);
        clickView(R.id.tab_files);
        onMain(() -> activity.files().toggleSelection(0));

        onMain(() -> activity.files().deleteSelected());
        waitForActiveWindowText("删除本地文件");
        assertNotNull("应弹出删除确认框", activity.files().dialog());
        onMain(() -> activity.files().dialog().cancel());
        getInstrumentation().waitForIdleSync();
        SystemClock.sleep(300);

        assertTrue("取消后文件应保留", pdf.exists());
        assertEquals(1, activity.files().entryCount());
        assertEquals("取消后选择保持不变", 1, activity.files().selectedCount());
        assertNull("取消不应产生删除结果消息", activity.files().lastMessage());
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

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
            // 安装时带 -g 已经授予，这里只是兜底
        }
        SystemClock.sleep(200);
    }

    private File picturesAlbum() {
        return new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_PICTURES), ALBUM);
    }

    private File moviesAlbum() {
        return new File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_MOVIES), ALBUM);
    }

    private void wipeAll() {
        deleteChildren(picturesAlbum());
        deleteChildren(moviesAlbum());
        deleteChildren(activity.pdfDirectory());
        deleteChildren(activity.galleryRoot());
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

    private File writePdf(String name, String text, long lastModified) throws IOException {
        File dir = activity.pdfDirectory();
        assertTrue(dir.exists() || dir.mkdirs());
        return writeFile(new File(dir, name), text, lastModified);
    }

    private File writeAlbumImage(String name, long lastModified) throws IOException {
        File dir = picturesAlbum();
        assertTrue(dir.exists() || dir.mkdirs());
        return writeFile(new File(dir, name), "jpeg-" + name, lastModified);
    }

    private File writeAlbumVideo(String name, long lastModified) throws IOException {
        File dir = moviesAlbum();
        assertTrue(dir.exists() || dir.mkdirs());
        return writeFile(new File(dir, name), "mp4-" + name, lastModified);
    }

    private File writeFile(File file, String text) throws IOException {
        return writeFile(file, text, 1_000L);
    }

    private static File writeFile(File file, String text, long lastModified) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        FileOutputStream output = new FileOutputStream(file);
        try {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        } finally {
            output.close();
        }
        assertTrue(file.setLastModified(lastModified));
        return file;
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
}