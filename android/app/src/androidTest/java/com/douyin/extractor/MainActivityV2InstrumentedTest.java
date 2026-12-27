package com.douyin.extractor;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.ContentResolver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.pdf.PdfRenderer;
import android.os.Build;
import android.os.Environment;
import android.os.ParcelFileDescriptor;
import android.provider.MediaStore;
import android.view.View;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * On-device tests for the 2.0 features: bottom tabs, clipboard link detection
 * and the in-app gallery.
 */
public class MainActivityV2InstrumentedTest extends MainActivityTestBase {

    private static final String LINK_A = "https://v.douyin.com/aaa111/";
    private static final String LINK_B = "https://v.douyin.com/bbb222/";
    private static final String SHARE_A = "8.48 复制打开抖音，看看【L.的作品】" + LINK_A + " 09/12";
    private static final String SHARE_B = "4.23 复制打开抖音，看看【另一个作品】" + LINK_B + " 01/03";
    private static final String WORK_ID = "7710508486577620859";
    private static final String WORK_DIR = "作品_" + WORK_ID;

    private final List<MockHttpServer> servers = new ArrayList<>();

    @Override
    protected void setUp() throws Exception {
        super.setUp();
        MainActivity.extractorConfigOverride = null;
        wipeGalleryRoot();
        onMain(() -> activity.refreshGallery());
    }

    @Override
    protected void tearDown() throws Exception {
        MainActivity.extractorConfigOverride = null;
        for (MockHttpServer server : servers) {
            server.close();
        }
        servers.clear();
        super.tearDown();
    }

    // ------------------------------------------------------------------
    // 界面
    // ------------------------------------------------------------------

    public void testBottomTabsSwitchPanels() {
        clickView(R.id.tab_gallery);
        assertEquals(MainActivity.TAB_GALLERY, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_gallery));
        assertEquals(View.GONE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_settings));

        clickView(R.id.tab_settings);
        assertEquals(MainActivity.TAB_SETTINGS, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_settings));
        assertEquals(View.GONE, visibility(R.id.panel_gallery));

        clickView(R.id.tab_extract);
        assertEquals(MainActivity.TAB_EXTRACT, activity.currentTab());
        assertEquals(View.VISIBLE, visibility(R.id.panel_extract));
        assertEquals(View.GONE, visibility(R.id.panel_settings));
    }

    // ------------------------------------------------------------------
    // 剪贴板
    // ------------------------------------------------------------------

    public void testClipboardLinkFillsEmptyInput() {
        setInput("", "");
        setClipboard(SHARE_A);
        applyClipboard();

        assertEquals(SHARE_A, text(R.id.links_input));
        assertEquals(View.VISIBLE, visibility(R.id.clipboard_hint));
    }

    public void testClipboardLinkAppendsToExistingInput() {
        setInput(LINK_B, "");
        setClipboard(SHARE_A);
        applyClipboard();

        assertEquals(LINK_B + "\n" + SHARE_A, text(R.id.links_input));
        assertEquals(View.VISIBLE, visibility(R.id.clipboard_hint));
    }

    public void testClipboardIgnoresDuplicatesAndNonDouyinText() {
        setInput("之前粘贴的 " + LINK_A, "");
        setClipboard(SHARE_A);
        applyClipboard();
        assertEquals("输入框里已有该链接时不应改动", "之前粘贴的 " + LINK_A, text(R.id.links_input));
        assertEquals(View.GONE, visibility(R.id.clipboard_hint));

        setInput("", "");
        setClipboard("https://example.com/video/1234567890123456789");
        applyClipboard();
        assertEquals("非抖音链接不应填入", "", text(R.id.links_input));

        setClipboard(SHARE_B);
        applyClipboard();
        assertEquals(SHARE_B, text(R.id.links_input));

        // The user cleared the box; the same clipboard text must not come back.
        setInput("", "");
        applyClipboard();
        assertEquals("同一条剪贴板内容只处理一次", "", text(R.id.links_input));
    }

    public void testClipboardAutoFillCanBeDisabled() {
        clickView(R.id.clipboard_switch);
        assertFalse(activity.settings().clipboardAutoFill());

        setInput("", "");
        setClipboard(SHARE_A);
        applyClipboard();
        assertEquals("关闭开关后不应填入", "", text(R.id.links_input));

        clickView(R.id.clipboard_switch);
        assertTrue(activity.settings().clipboardAutoFill());
        applyClipboard();
        assertEquals(SHARE_A, text(R.id.links_input));
    }

    // ------------------------------------------------------------------
    // 图库
    // ------------------------------------------------------------------

    public void testGalleryListsWorkAndImages() throws Throwable {
        createWork(WORK_DIR, WORK_ID, 3);
        onMain(() -> activity.refreshGallery());

        assertEquals(1, activity.gallery().workCount());
        assertEquals(View.VISIBLE, visibility(R.id.work_list));
        assertEquals(View.GONE, visibility(R.id.gallery_empty));

        GalleryController.Work work = activity.gallery().workAt(0);
        assertEquals("测试作者", work.author);
        String meta = GalleryController.workMeta(activity, work, "12-27 10:00");
        assertTrue("列表第二行应以作者开头: " + meta, meta.startsWith("测试作者 · "));
        assertTrue("列表第二行应包含图片数: " + meta, meta.contains("3 张图片"));

        assertTrue(onMain(() -> activity.gallery().openWork(0)));
        assertEquals(3, activity.gallery().imageCount());
        assertEquals(View.VISIBLE, visibility(R.id.image_panel));
        assertEquals(View.GONE, visibility(R.id.work_list));
        assertEquals("测试作品 " + WORK_ID, text(R.id.work_title));

        onMain(() -> activity.gallery().closeWork());
        assertEquals(View.VISIBLE, visibility(R.id.work_list));
        assertEquals(View.GONE, visibility(R.id.image_panel));
    }

    public void testGalleryDeleteRemovesOnlySelectedImages() throws Throwable {
        File work = createWork(WORK_DIR, WORK_ID, 3);
        File outside = new File(activity.galleryRoot(), "keep.txt");
        writeText(outside, "keep");
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        onMain(() -> {
            activity.gallery().toggleSelection(0);
            activity.gallery().toggleSelection(2);
        });
        assertEquals(2, activity.gallery().selectedCount());

        onMain(() -> activity.gallery().deleteSelected());
        confirmDialog("删除");

        assertTrue("删除未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().selectedCount() == 0
                        && activity.gallery().imageCount() == 1, 15000));
        assertFalse(new File(work, "001.jpg").exists());
        assertTrue(new File(work, "002.jpg").exists());
        assertFalse(new File(work, "003.jpg").exists());
        assertTrue("应用目录之外的文件不应被删除", outside.exists());
    }

    public void testGalleryExportSelectedToPdf() throws Throwable {
        createWork(WORK_DIR, WORK_ID, 3);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        onMain(() -> {
            activity.gallery().toggleSelection(0);
            activity.gallery().toggleSelection(1);
        });
        File dir = pdfDirectory();
        int before = countPdfs(dir);

        onMain(() -> activity.gallery().exportSelectedToPdf());

        assertTrue("PDF 未生成: " + activity.gallery().lastMessage(),
                waitUntil(() -> countPdfs(dir) == before + 1
                        && activity.gallery().lastMessage() != null, 60000));
        assertEquals(2, pageCount(newestPdf(dir)));
        assertTrue(activity.gallery().lastMessage().contains("PDF"));
        assertEquals("PDF 生成后应清空选择", 0, activity.gallery().selectedCount());
    }

    public void testGallerySaveSelectedToAlbum() throws Throwable {
        // 每轮用新的作品 id：相册文件名带作品 id，固定 id 会覆盖上一轮留下的同名文件。
        String workId = String.valueOf(System.currentTimeMillis());
        File work = createWork("作品_" + workId, workId, 1);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        onMain(() -> activity.gallery().toggleSelection(0));
        File source = new File(work, "001.jpg");

        onMain(() -> activity.gallery().saveSelectedToGallery());

        assertTrue("保存未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> activity.gallery().lastMessage() != null, 30000));
        String albumName = workId + "_001.jpg";
        assertTrue("相册中应出现 " + albumName,
                waitUntil(() -> albumFileSize(albumName) == source.length(), 30000));
        assertTrue(activity.gallery().lastMessage().contains("相册"));
    }

    public void testViewerOpensAtSelectedImage() throws Throwable {
        createWork(WORK_DIR, WORK_ID, 3);
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));

        Instrumentation.ActivityMonitor monitor = new Instrumentation.ActivityMonitor(
                ImageViewerActivity.class.getName(), null, false);
        getInstrumentation().addMonitor(monitor);
        onMain(() -> activity.gallery().openViewer(1));
        Activity opened = getInstrumentation().waitForMonitorWithTimeout(monitor, 30000);
        getInstrumentation().removeMonitor(monitor);
        assertNotNull("图片查看器未打开", opened);
        try {
            ImageViewerActivity viewer = (ImageViewerActivity) opened;
            assertEquals("2 / 3", counterOf(viewer));
            int startIndex = onMain(viewer::currentIndex);
            assertEquals(1, startIndex);

            onMain(viewer::showNext);
            assertEquals("3 / 3", counterOf(viewer));
            onMain(viewer::showPrevious);
            onMain(viewer::showPrevious);
            assertEquals("1 / 3", counterOf(viewer));
        } finally {
            onMain(opened::finish);
        }
    }

    public void testSettingsAboutShowsRepoLink() throws Throwable {
        clickView(R.id.tab_settings);
        assertEquals(View.VISIBLE, visibility(R.id.about_repo));
        assertTrue("关于卡片应包含仓库链接: " + text(R.id.about_repo),
                text(R.id.about_repo).contains("adigailmichael19-art/douyin-image-extractor"));
        assertEquals("版本 " + BuildConfig.VERSION_NAME + "（" + BuildConfig.VERSION_CODE + "）",
                text(R.id.about_version));
    }

    // ------------------------------------------------------------------
    // 提取流程
    // ------------------------------------------------------------------

    public void testStopRightAfterStartIsHonoured() throws Throwable {
        MockDouyin douyin = startDouyin();
        MainActivity.extractorConfigOverride = douyin.config();
        setInput(douyin.shareText(), "");

        click(R.id.extract_button);
        click(R.id.stop_button);
        waitForExtractionFinished(60000);
        dismissDialogs();

        assertEquals("已停止", text(R.id.status_view));
        assertTrue("日志应包含 [停止]: " + text(R.id.log_view), text(R.id.log_view).contains("[停止]"));
        File[] works = activity.galleryRoot().listFiles(File::isDirectory);
        assertTrue("停止后不应保存作品目录", works == null || works.length == 0);
    }

    public void testExtractionEndToEndWithMockServer() throws Throwable {
        MockDouyin douyin = startDouyin();
        MainActivity.extractorConfigOverride = douyin.config();
        setInput(douyin.shareText(), "");
        File pdfDir = pdfDirectory();
        int pdfsBefore = countPdfs(pdfDir);

        click(R.id.extract_button);
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertEquals("全部成功, 1 个 PDF（应用日志：\n" + text(R.id.log_view) + "）",
                "全部成功, 1 个 PDF", text(R.id.status_view));
        File[] works = activity.galleryRoot().listFiles(File::isDirectory);
        assertNotNull(works);
        assertEquals(1, works.length);
        File work = works[0];
        assertTrue(new File(work, "info.json").exists());
        assertTrue(new File(work, "caption.txt").exists());
        assertEquals(2, countImages(work));
        assertEquals("提取完成后图库应自动刷新", 1, activity.gallery().workCount());
        assertEquals(pdfsBefore + 1, countPdfs(pdfDir));
        assertTrue(text(R.id.log_view).contains("图片完成: 2/2"));
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private void onMain(Runnable action) {
        getInstrumentation().runOnMainSync(action);
        getInstrumentation().waitForIdleSync();
    }

    private <T> T onMain(Supplier<T> action) {
        final Object[] result = new Object[1];
        getInstrumentation().runOnMainSync(() -> result[0] = action.get());
        getInstrumentation().waitForIdleSync();
        @SuppressWarnings("unchecked")
        T typed = (T) result[0];
        return typed;
    }

    private void setInput(String link, String cookie) {
        onMain(() -> {
            ((EditText) activity.findViewById(R.id.links_input)).setText(link);
            ((EditText) activity.findViewById(R.id.cookie_input)).setText(cookie);
        });
    }

    private void applyClipboard() {
        onMain(() -> activity.applyClipboardIfNeeded());
    }

    private String counterOf(Activity viewer) {
        return ((TextView) viewer.findViewById(R.id.viewer_counter)).getText().toString();
    }

    private void confirmDialog(String label) {
        // 无 KVM 的模拟器上，弹窗成为活动窗口可能要好几秒。
        for (int attempt = 0; attempt < 30; attempt++) {
            if (clickDialogButton(label)) {
                getInstrumentation().waitForIdleSync();
                return;
            }
            android.os.SystemClock.sleep(200);
        }
        fail("未找到对话框按钮: " + label);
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

    private File createWork(String dirName, String awemeId, int images) throws Exception {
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
        JSONObject info = new JSONObject();
        info.put("aweme_id", awemeId);
        info.put("type", "note");
        info.put("desc", "测试作品 " + awemeId);
        info.put("author", "测试作者");
        info.put("source_url", "https://v.douyin.com/test/");
        info.put("image_count", images);
        info.put("video_url", "");
        writeText(new File(dir, "info.json"), info.toString(2));
        writeText(new File(dir, "caption.txt"),
                "作者: 测试作者\n文案: 测试作品 " + awemeId + "\n链接: https://v.douyin.com/test/\n");
        return dir;
    }

    private byte[] jpegBytes(int color) {
        // 纯色小图只有几百字节，会被提取器当成"被风控拦截"丢弃；
        // 这里画上条纹，让测试图和真实作品图片一样明显超过 1 KB。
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
        assertTrue("测试图必须超过提取器的 1 KB 阈值，实际 " + data.length + " 字节", data.length > 2048);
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

    private static File newestPdf(File dir) {
        File[] files = dir.listFiles((d, name) -> name.endsWith(".pdf"));
        assertNotNull("PDF 目录为空", files);
        File newest = files[0];
        for (File candidate : files) {
            if (candidate.lastModified() > newest.lastModified()) {
                newest = candidate;
            }
        }
        return newest;
    }

    private static int pageCount(File pdf) throws IOException {
        ParcelFileDescriptor descriptor = ParcelFileDescriptor.open(
                pdf, ParcelFileDescriptor.MODE_READ_ONLY);
        PdfRenderer renderer = new PdfRenderer(descriptor);
        try {
            return renderer.getPageCount();
        } finally {
            renderer.close();
            descriptor.close();
        }
    }

    private static int countImages(File dir) {
        File[] files = dir.listFiles((d, name) -> {
            String lower = name.toLowerCase(Locale.ROOT);
            return lower.endsWith(".jpg") || lower.endsWith(".png") || lower.endsWith(".webp");
        });
        return files == null ? 0 : files.length;
    }

    /** Size of a file in the DouyinExtractor album, or -1 when it is not there (yet). */
    private long albumFileSize(String fileName) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            File file = new File(new File(Environment.getExternalStoragePublicDirectory(
                    Environment.DIRECTORY_PICTURES), "DouyinExtractor"), fileName);
            return file.isFile() ? file.length() : -1;
        }
        ContentResolver resolver = activity.getContentResolver();
        Cursor cursor = resolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                new String[]{MediaStore.Images.Media.SIZE},
                MediaStore.Images.Media.RELATIVE_PATH + " LIKE ? AND "
                        + MediaStore.Images.Media.DISPLAY_NAME + " = ?",
                new String[]{"%DouyinExtractor%", fileName}, null);
        if (cursor == null) {
            return -1;
        }
        try {
            return cursor.moveToFirst() ? cursor.getLong(0) : -1;
        } finally {
            cursor.close();
        }
    }
}
