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
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * On-device tests for the 2.0 features: bottom tabs, clipboard link detection,
 * the in-app gallery, the encrypted token store and the GitHub publisher.
 */
public class MainActivityV2InstrumentedTest extends MainActivityTestBase {

    private static final String LINK_A = "https://v.douyin.com/aaa111/";
    private static final String LINK_B = "https://v.douyin.com/bbb222/";
    private static final String SHARE_A = "8.48 复制打开抖音，看看【L.的作品】" + LINK_A + " 09/12";
    private static final String SHARE_B = "4.23 复制打开抖音，看看【另一个作品】" + LINK_B + " 01/03";
    private static final String WORK_ID = "7710508486577620859";
    private static final String WORK_DIR = "作品_" + WORK_ID;
    private static final String DEFAULT_API = "https://api.github.com";
    private static final String INITIAL_HEAD = "1111111111111111111111111111111111111111";

    private final List<MockHttpServer> servers = new ArrayList<>();
    private MockGitHubApi github;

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

    // ------------------------------------------------------------------
    // 令牌
    // ------------------------------------------------------------------

    public void testTokenIsStoredEncryptedAndCleared() throws Throwable {
        String token = "ghp_device_secret_token";
        TokenStore.save(activity, token);

        assertTrue(TokenStore.has(activity));
        assertEquals(token, TokenStore.load(activity));
        File prefs = new File(new File(activity.getApplicationInfo().dataDir, "shared_prefs"),
                TokenStore.PREFS + ".xml");
        assertTrue("令牌存储文件应存在", prefs.exists());
        assertFalse("令牌明文不应写入 SharedPreferences", readText(prefs).contains(token));

        TokenStore.clear(activity);
        assertFalse(TokenStore.has(activity));
        assertNull(TokenStore.load(activity));
    }

    public void testSettingsTokenButtonsPersistAndClear() throws Throwable {
        onMain(() -> {
            ((EditText) activity.findViewById(R.id.github_token)).setText("ghp_ui_token");
            ((EditText) activity.findViewById(R.id.github_repo)).setText("someone/else-repo");
            ((EditText) activity.findViewById(R.id.github_branch)).setText("exports");
            ((EditText) activity.findViewById(R.id.github_prefix)).setText("exports");
        });
        clickView(R.id.token_save);

        assertEquals("令牌已加密保存", text(R.id.github_status));
        assertEquals("ghp_ui_token", TokenStore.load(activity));
        assertEquals("someone/else-repo", activity.settings().githubRepo());
        assertEquals("保存后应清空输入框中的令牌", "", text(R.id.github_token));

        clickView(R.id.github_enabled);
        assertTrue("保存令牌后应能开启自动推送", activity.settings().githubEnabled());

        clickView(R.id.token_clear);
        assertEquals("令牌已清除", text(R.id.github_status));
        assertNull(TokenStore.load(activity));
        assertFalse("清除令牌后自动推送应关闭", activity.settings().githubEnabled());
        assertFalse("开关应回到关闭",
                ((CheckBox) activity.findViewById(R.id.github_enabled)).isChecked());
    }

    public void testAutoPushSwitchRequiresToken() throws Throwable {
        onMain(() -> {
            TokenStore.clear(activity);
            activity.settings().setGithubEnabled(false);
            ((CheckBox) activity.findViewById(R.id.github_enabled)).setChecked(false);
        });

        clickView(R.id.github_enabled);
        assertFalse("未配置令牌时不应开启自动推送", activity.settings().githubEnabled());
        assertFalse("开关应弹回关闭",
                ((CheckBox) activity.findViewById(R.id.github_enabled)).isChecked());
        assertEquals("请先保存令牌", text(R.id.github_status));

        TokenStore.save(activity, "ghp_switch_token");
        clickView(R.id.github_enabled);
        assertTrue("保存令牌后应能开启自动推送", activity.settings().githubEnabled());

        clickView(R.id.token_clear);
        assertFalse("清除令牌后应关闭自动推送", activity.settings().githubEnabled());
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
    // GitHub 推送
    // ------------------------------------------------------------------

    public void testGitHubPushUploadsWorkInOneCommit() throws Throwable {
        github = new MockGitHubApi();
        MockHttpServer server = startServer(github::handle);
        configureGithub("ghp_push_token");
        createWork(WORK_DIR, WORK_ID, 2);
        openWorkAndSelectAll();

        onMain(() -> activity.gallery().pushSelectedToGitHub());

        assertTrue("推送未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> github.patchCount == 1 && activity.gallery().lastMessage() != null,
                        60000));
        assertEquals("2 张图片 + info.json + caption.txt", 4, github.blobCount);
        assertEquals(1, github.treeCount);
        assertEquals(1, github.commitCount);
        assertEquals("不应新建分支", 0, github.refCreates);
        List<String> paths = treePaths(github.lastTreeBody);
        assertEquals("目录树条目数", 4, paths.size());
        assertTrue("目录树应包含 001.jpg: " + paths, paths.contains("exports/" + WORK_ID + "/001.jpg"));
        assertTrue("目录树应包含 002.jpg: " + paths, paths.contains("exports/" + WORK_ID + "/002.jpg"));
        assertTrue("目录树应包含 info.json: " + paths, paths.contains("exports/" + WORK_ID + "/info.json"));
        assertTrue("目录树应包含 caption.txt: " + paths, paths.contains("exports/" + WORK_ID + "/caption.txt"));
        assertTrue(github.lastCommitBody.contains("\"parents\":[\"" + INITIAL_HEAD + "\"]"));
        assertTrue(github.lastPatchBody.contains("commit-1"));
        assertTrue(activity.gallery().lastMessage().contains("已推送"));
        assertTrue("推送成功应给出提交链接: " + activity.gallery().lastMessage(),
                activity.gallery().lastMessage().contains(
                        "https://github.com/" + MockGitHubApi.FULL_NAME + "/commit/commit-1"));

        MockHttpServer.Request first = server.requests().get(0);
        assertEquals("Bearer ghp_push_token", first.header("authorization"));
        for (MockHttpServer.Request request : server.requests()) {
            assertFalse("令牌不应出现在请求体中", request.body.contains("ghp_push_token"));
            assertFalse("令牌不应出现在请求路径中", request.path.contains("ghp_push_token"));
        }
    }

    public void testGitHubPushReportsInvalidToken() throws Throwable {
        github = new MockGitHubApi();
        github.repoStatus = 401;
        startServer(github::handle);
        configureGithub("ghp_expired_token");
        createWork(WORK_DIR, WORK_ID, 2);
        openWorkAndSelectAll();

        onMain(() -> activity.gallery().pushSelectedToGitHub());

        assertTrue("应给出失败原因",
                waitUntil(() -> activity.gallery().lastMessage() != null, 60000));
        assertTrue("提示应指向令牌: " + activity.gallery().lastMessage(),
                activity.gallery().lastMessage().contains("令牌"));
        assertEquals("不应上传任何文件", 0, github.blobCount);
        assertEquals("不应更新分支", 0, github.patchCount);
    }

    public void testGitHubPushCreatesMissingBranch() throws Throwable {
        github = new MockGitHubApi();
        github.branchExists = false;
        startServer(github::handle);
        configureGithub("ghp_branch_token");
        createWork(WORK_DIR, WORK_ID, 1);
        openWorkAndSelectAll();

        onMain(() -> activity.gallery().pushSelectedToGitHub());

        assertTrue("推送未完成: " + activity.gallery().lastMessage(),
                waitUntil(() -> github.patchCount == 1
                        && activity.gallery().lastMessage() != null, 60000));
        assertEquals("分支不存在时应从默认分支创建", 1, github.refCreates);
        assertTrue(activity.gallery().lastMessage().contains("已推送"));
    }

    // ------------------------------------------------------------------
    // 提取流程
    // ------------------------------------------------------------------

    public void testStopRightAfterStartIsHonoured() throws Throwable {
        MockDouyin douyin = startDouyin(null);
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
        MockDouyin douyin = startDouyin(null);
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

    public void testAutoPushAfterExtraction() throws Throwable {
        github = new MockGitHubApi();
        MockDouyin douyin = startDouyin(github);
        MainActivity.extractorConfigOverride = douyin.config();
        configureGithub("ghp_auto_token");
        activity.settings().setGithubEnabled(true);
        setInput(douyin.shareText(), "");

        click(R.id.extract_button);
        waitForExtractionFinished(120000);
        dismissDialogs();

        assertTrue("提取完成后应自动推送（状态：" + text(R.id.status_view)
                        + "，应用日志：\n" + text(R.id.log_view) + "）",
                waitUntil(() -> github.patchCount == 1
                        && text(R.id.log_view).contains("GitHub"), 60000));
        assertEquals("2 张图片 + info.json + caption.txt + PDF", 5, github.blobCount);
        List<String> paths = treePaths(github.lastTreeBody);
        assertTrue("目录树应包含 info.json: " + paths,
                paths.contains("exports/" + MockDouyin.AWEME_ID + "/info.json"));
        boolean hasPdf = false;
        for (String path : paths) {
            hasPdf |= path.endsWith(".pdf");
        }
        assertTrue("应包含自动生成的 PDF: " + paths, hasPdf);
        assertTrue(text(R.id.log_view).contains("GitHub"));
        // 推送成功的日志行在 PATCH 之后才写入，等待它出现再断言，避免竞态。
        assertTrue("自动推送日志应给出提交链接: " + text(R.id.log_view),
                waitUntil(() -> text(R.id.log_view).contains(
                        "https://github.com/" + MockGitHubApi.FULL_NAME + "/commit/"), 30000));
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

    /** 目录树请求体里的全部路径（请求体是 JSON，斜杠会被转义，不能直接做字符串匹配）。 */
    private List<String> treePaths(String treeBody) throws JSONException {
        JSONArray entries = new JSONObject(treeBody).getJSONArray("tree");
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < entries.length(); i++) {
            paths.add(entries.getJSONObject(i).getString("path"));
        }
        return paths;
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
        // 推送必须落在 mock 上，否则请求会打到真实的 api.github.com。
        GitHubPublisher.apiBase = server.baseUrl();
        return server;
    }

    private MockDouyin startDouyin(MockGitHubApi githubApi) throws IOException {
        final MockDouyin[] holder = new MockDouyin[1];
        MockHttpServer server = startServer(request -> {
            if (githubApi != null && request.path.startsWith("/repos/")) {
                return githubApi.handle(request);
            }
            return holder[0].handle(request);
        });
        MockDouyin douyin = new MockDouyin(server.baseUrl(),
                jpegBytes(Color.BLUE), jpegBytes(Color.RED));
        holder[0] = douyin;
        GitHubPublisher.apiBase = server.baseUrl();
        return douyin;
    }

    private void configureGithub(String token) {
        activity.settings().setGithubRepo(MockGitHubApi.FULL_NAME);
        activity.settings().setGithubBranch("exports");
        activity.settings().setGithubPrefix("exports");
        TokenStore.save(activity, token);
    }

    private void openWorkAndSelectAll() {
        onMain(() -> activity.refreshGallery());
        onMain(() -> activity.gallery().openWork(0));
        onMain(() -> activity.gallery().selectAllImages());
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

    private static String readText(File file) throws IOException {
        InputStream input = new FileInputStream(file);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int read;
            while ((read = input.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } finally {
            input.close();
        }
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
