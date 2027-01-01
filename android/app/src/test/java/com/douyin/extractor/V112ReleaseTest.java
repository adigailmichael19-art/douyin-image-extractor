package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/** 1.12 发布基线：顶部切换流畅化、右下角工具整合为工具箱、实时预览文件、内置 Chromium WebView 浏览器。 */
public class V112ReleaseTest {

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void releaseVersionIs112() {
        assertEquals("1.12", BuildConfig.VERSION_NAME);
        assertEquals(36, BuildConfig.VERSION_CODE);
    }

    @Test
    public void topBarSmoothIndicatorAndLightweightBold() throws Exception {
        String bar = read("src/main/java/com/douyin/extractor/TopSectionBar.java");
        assertTrue("轻量加粗，不重建 Typeface", bar.contains("setFakeBoldText(selected)"));
        assertFalse("切换时不再 setTypeface 触发整栏重排", bar.contains("tab.setTypeface("));
        assertTrue("指示条滑动 220ms", bar.contains("INDICATOR_DURATION_MS = 220L"));
        assertTrue("选中缩放动画", bar.contains("ACTIVE_SCALE = 1.05f")
                && bar.contains("TAB_SCALE_DURATION_MS = 150L"));
        assertTrue("仅栏宽变化才硬重置，避免 onLayout 打断动画",
                bar.contains("width != lastTabsWidth") && bar.contains("lastTabsWidth = width"));
        assertTrue("已有宽度时点击立即开始滑动，不再等 post 延迟",
                bar.contains("if (animated && tabs.getWidth() > 0)"));
        assertTrue("仍保持三个页签、抖音配色、粉色短指示条和点击水波纹",
                TopSectionBar.SECTION_COUNT == 3
                        && bar.contains("COLOR_ACTIVE = 0xFFFFFFFF")
                        && bar.contains("COLOR_INACTIVE = 0xFF94A7A3")
                        && bar.contains("COLOR_INDICATOR = 0xFFFE2C55")
                        && bar.contains("RippleDrawable"));
        String strings = read("src/main/res/values/strings.xml");
        assertTrue(strings.contains("<string name=\"top_tab_extract\">提取器</string>"));
        assertTrue(strings.contains("<string name=\"top_tab_documents\">文档工具</string>"));
        assertTrue(strings.contains("<string name=\"top_tab_comments\">大模型评论区</string>"));
    }

    @Test
    public void topSwitchUsesFastDirectionalTransitionAndKeepsFlags() throws Exception {
        assertEquals(MainActivity.class, TopSectionNav.targetFor(TopSectionBar.SECTION_EXTRACT));
        assertEquals(DocumentToolsActivity.class, TopSectionNav.targetFor(TopSectionBar.SECTION_DOCUMENTS));
        assertEquals(CommentAnalysisActivity.class, TopSectionNav.targetFor(TopSectionBar.SECTION_COMMENTS));
        int extractFlags = TopSectionNav.flagsFor(TopSectionBar.SECTION_EXTRACT);
        assertTrue((extractFlags & Intent.FLAG_ACTIVITY_CLEAR_TOP) != 0);
        assertTrue((extractFlags & Intent.FLAG_ACTIVITY_SINGLE_TOP) != 0);
        assertEquals(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                TopSectionNav.flagsFor(TopSectionBar.SECTION_DOCUMENTS));
        assertEquals(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT,
                TopSectionNav.flagsFor(TopSectionBar.SECTION_COMMENTS));
        assertTrue(TopSectionNav.isForward(new MainActivity(), TopSectionBar.SECTION_DOCUMENTS));
        assertTrue(TopSectionNav.isForward(new DocumentToolsActivity(), TopSectionBar.SECTION_COMMENTS));
        assertFalse(TopSectionNav.isForward(new CommentAnalysisActivity(), TopSectionBar.SECTION_EXTRACT));

        String nav = read("src/main/java/com/douyin/extractor/TopSectionNav.java");
        assertTrue("170ms 方向性转场", nav.contains("TRANSITION_DURATION_MS = 170L")
                && nav.contains("R.anim.section_enter_forward")
                && nav.contains("R.anim.section_enter_backward")
                && nav.contains("overridePendingTransition("));
        assertFalse("不再使用 0 动画硬切", nav.contains("overridePendingTransition(0, 0)"));
        for (String name : new String[]{"section_enter_forward", "section_exit_forward",
                "section_enter_backward", "section_exit_backward"}) {
            String anim = read("src/main/res/anim/" + name + ".xml");
            assertTrue(name + " 应包含 alpha/translate",
                    anim.contains("<alpha") && anim.contains("<translate"));
        }
    }

    @Test
    public void fontCacheAndLazyEditorRemoveSwitchJank() throws Exception {
        String font = read("src/main/java/com/douyin/extractor/OmniFonts.java");
        assertTrue(font.contains("NotoSansSC-Regular.otf") && font.contains("volatile Typeface cached"));
        String main = read("src/main/java/com/douyin/extractor/MainActivity.java");
        assertTrue("主界面启动后后台预加载字体", main.contains("OmniFonts.preload(getApplicationContext())"));
        String docs = read("src/main/java/com/douyin/extractor/DocumentToolsActivity.java");
        assertTrue(docs.contains("private void ensureEditorView()"));
        assertTrue(docs.contains("OmniFonts.cached()") && docs.contains("OmniFonts.load(this"));
        int buildUi = docs.indexOf("private void buildUi()");
        int ensure = docs.indexOf("private void ensureEditorView()");
        String buildBody = docs.substring(buildUi, docs.indexOf("private void ensureEditorView()", buildUi));
        assertFalse("buildUi 里不再立即构建编辑器/WebView", buildBody.contains("buildEditorView()"));
        assertTrue("buildUi 只添加首页", buildBody.contains("homeView = buildHomeView()")
                && buildBody.contains("host.addView(homeView"));
        String comments = read("src/main/java/com/douyin/extractor/CommentAnalysisActivity.java");
        assertTrue(comments.contains("OmniFonts.cached()") && comments.contains("OmniFonts.load(this"));
    }

    @Test
    public void toolboxReplacesBottomRightToolDock() throws Exception {
        String xml = read("src/main/res/layout/activity_main.xml");
        assertFalse("布局中不再有旧浮钮 id", xml.contains("@+id/tool_dock_button"));
        assertFalse("布局中不再有旧遮罩 id", xml.contains("@+id/tool_scrim"));
        assertFalse("布局中不再有旧弹层 id", xml.contains("@+id/tool_sheet\""));
        assertTrue("底部新增工具箱页签", xml.contains("@+id/tab_toolbox")
                && xml.contains("@+id/panel_toolbox") && xml.contains("@+id/toolbox_grid"));
        assertTrue("tab_bar 不再为右下角浮钮预留 52dp", !xml.contains("android:layout_marginEnd=\"52dp\""));
        int extract = xml.indexOf("@+id/tab_extract\"");
        int library = xml.indexOf("@+id/tab_library\"");
        int settings = xml.indexOf("@+id/tab_settings\"");
        int toolboxIndex = xml.indexOf("@+id/tab_toolbox\"");
        assertTrue("四个主入口顺序：提取/资源库/设置/工具箱",
                extract > 0 && library > extract && settings > library && toolboxIndex > settings);
        assertTrue("保留底部导航坞", xml.contains("@+id/bottom_dock") && xml.contains("@+id/tab_indicator"));
        String main = read("src/main/java/com/douyin/extractor/MainActivity.java");
        assertTrue(main.contains("TAB_TOOLBOX = 6"));
        assertTrue(main.contains("new ToolboxController(this, panelToolbox)"));
        assertTrue(main.contains("tabToolbox.setOnClickListener(v -> showTab(TAB_TOOLBOX))"));
        assertFalse("主界面不再引用旧弹出控制器", main.contains("ToolSheetController"));
        assertFalse("旧控制器源码已移除", new File("src/main/java/com/douyin/extractor/ToolSheetController.java").exists());
        String toolboxSrc = read("src/main/java/com/douyin/extractor/ToolboxController.java");
        assertTrue(toolboxSrc.contains("class ToolboxController"));
        assertTrue(toolboxSrc.contains("TOOL_PREVIEW") && toolboxSrc.contains("FilePreviewActivity.openPicker(activity)"));
        assertTrue(toolboxSrc.contains("TOOL_BROWSER") && toolboxSrc.contains("BrowserActivity.open(activity, null)"));
        assertFalse("不再有弹出层动画/遮罩逻辑", toolboxSrc.contains("openSheet() {") && toolboxSrc.contains("scrim.animate()"));
        String strings = read("src/main/res/values/strings.xml");
        assertTrue(strings.contains("<string name=\"tab_toolbox\">工具箱</string>"));
        assertTrue(strings.contains("<string name=\"toolbox_title\">工具箱</string>"));
    }

    @Test
    public void documentEditorHasLiveSplitPreviewAndRecentPreviewButton() throws Exception {
        String docs = read("src/main/java/com/douyin/extractor/DocumentToolsActivity.java");
        assertTrue("输入后 240ms 防抖实时刷新", docs.contains("livePreviewTask")
                && docs.contains("postDelayed(livePreviewTask, 240L)"));
        assertTrue("分屏与全屏实时预览", docs.contains("toggleFullPreview()")
                && docs.contains("applyPreviewLayout()")
                && docs.contains("fullPreview = !fullPreview")
                && docs.contains("previewHeader"));
        assertTrue("保留滚动位置", docs.contains("onPageFinished(WebView view, String url)")
                && docs.contains("previewScrollY"));
        assertTrue("预览 WebView 禁用 JS", docs.contains("setJavaScriptEnabled(false)"));
        assertTrue("最近文件列表提供直接预览按钮",
                docs.contains("previewBtn.setText(\"预览\")")
                        && docs.contains("FilePreviewActivity.openLocal(this, file)"));
        String layout = read("src/main/java/com/douyin/extractor/DocumentToolsActivity.java");
        assertTrue("实时预览与导出共用 RichTextMarkup 排版",
                layout.contains("RichTextMarkup.toStandaloneHtml(title, markup)"));
    }

    @Test
    public void filePreviewSupportsNativePdfImagesOfficeAndAutoRefresh() throws Exception {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("android:name=\".FilePreviewActivity\""));
        String preview = read("src/main/java/com/douyin/extractor/FilePreviewActivity.java");
        assertTrue("原生 PDF 页面渲染", preview.contains("PdfRenderer") && preview.contains("renderPdfPages"));
        assertTrue("最多预览 30 页", preview.contains("MAX_PDF_PAGES = 30"));
        assertTrue("图片预览", preview.contains("decodeImage") && preview.contains("ImageView"));
        assertTrue("Office 文本抽取", preview.contains("OfficeDocumentToolkit.extractText(file)"));
        assertTrue("内容 URI 选择器", preview.contains("ACTION_OPEN_DOCUMENT") && preview.contains("takePersistableUriPermission"));
        assertTrue("本地文件 1 秒轮询自动刷新", preview.contains("postDelayed(pollTask, 1000L)")
                && preview.contains("lastModified()") && preview.contains("length()"));
        assertTrue("预览 WebView 禁用 JS/file 访问", preview.contains("ws.setJavaScriptEnabled(false)")
                && preview.contains("ws.setAllowFileAccess(false)"));
        assertTrue("支持手动刷新和实时刷新开关",
                preview.contains("refreshToggle") && preview.contains("toggleAutoRefresh()"));
    }

    @Test
    public void browserKernelAndActivityAreEmbedded() throws Exception {
        String manifest = read("src/main/AndroidManifest.xml");
        assertTrue(manifest.contains("android:name=\".BrowserActivity\""));
        String engine = read("src/main/java/com/douyin/extractor/BrowserEngine.java");
        assertTrue("Chromium WebView 配置", engine.contains("KERNEL_NAME = \"Chromium WebView\"")
                && engine.contains("setJavaScriptEnabled(true)")
                && engine.contains("setDomStorageEnabled(true)"));
        assertTrue("安全配置：禁混合内容/安全浏览/禁 file 访问",
                engine.contains("MIXED_CONTENT_NEVER_ALLOW")
                        && engine.contains("setSafeBrowsingEnabled(true)")
                        && engine.contains("setAllowFileAccess(false)")
                        && engine.contains("setAllowContentAccess(false)"));
        assertTrue("Cookie 支持", engine.contains("setAcceptCookie(true)")
                && engine.contains("setAcceptThirdPartyCookies(web, true)"));
        assertTrue("显示当前内核版本", engine.contains("getCurrentWebViewPackage()"));
        String browser = read("src/main/java/com/douyin/extractor/BrowserActivity.java");
        assertTrue("WebViewClient", browser.contains("new WebViewClient()")
                && browser.contains("shouldOverrideUrlLoading"));
        assertTrue("WebChromeClient", browser.contains("new WebChromeClient()")
                && browser.contains("onProgressChanged")
                && browser.contains("onPermissionRequest"));
        assertTrue("下载支持", browser.contains("DownloadListener") && browser.contains("DownloadManager"));
        assertTrue("错误页与起始页", browser.contains("showErrorPage") && browser.contains("BrowserUrl.homePageHtml()"));
        assertTrue("返回键先网页后退", browser.contains("webView.canGoBack()") && browser.contains("webView.goBack()"));
        assertFalse("不忽略 SSL 错误", browser.contains("onReceivedSslError"));
        assertFalse("不启用多窗口", browser.contains("setSupportMultipleWindows(true)"));
        String main = read("src/main/java/com/douyin/extractor/MainActivity.java");
        assertTrue("仓库链接改用内置浏览器", main.contains("BrowserActivity.open(this, REPO_URL)"));
        String update = read("src/main/java/com/douyin/extractor/UpdateController.java");
        assertTrue("更新弹窗改用内置浏览器", update.contains("BrowserActivity.open(activity, url)"));
        assertFalse("更新弹窗不再跳出外部浏览器", update.contains("Intent.ACTION_VIEW"));
    }

    @Test
    public void textEditorAlsoHasLivePreview() throws Exception {
        String layout = read("src/main/res/layout/activity_text_editor.xml");
        assertTrue(layout.contains("@+id/text_editor_preview_toggle")
                && layout.contains("<WebView") && layout.contains("@+id/text_editor_preview"));
        String editor = read("src/main/java/com/douyin/extractor/TextEditorActivity.java");
        assertTrue(editor.contains("postDelayed(livePreviewTask, 240L)")
                && editor.contains("setJavaScriptEnabled(false)")
                && editor.contains("togglePreview()") && editor.contains("renderPreview()"));
        assertTrue(editor.contains("RichTextMarkup.toStandaloneHtml")
                && editor.contains("FilePreviewRenderer.buildHtml"));
    }

    @Test
    public void existingCapabilitiesAndAssetBudgetsRemain() throws Exception {
        assertEquals(11, ToolCatalog.ALL.length);
        assertEquals(3, TopSectionBar.SECTION_COUNT);
        String docs = read("src/main/java/com/douyin/extractor/DocumentToolsActivity.java");
        assertTrue("保留 WPS 风格功能", docs.contains("WPS") || docs.contains("样式")
                || docs.contains("导出"));
        assertTrue("保留 OCR 入口", docs.contains("OcrEngine"));
        String comments = read("src/main/java/com/douyin/extractor/CommentAnalysisActivity.java");
        assertTrue("保留本地模型接线", comments.contains("LocalTextAnalysisBackend.install"));
        assertTrue("保留 1.051 固定返回按钮", comments.contains("backButton()"));

        File assets = new File("src/main/assets");
        int fontCount = 0;
        File[] fonts = new File(assets, "fonts").listFiles();
        assertNotNull(fonts);
        for (File f : fonts) {
            if (f.getName().endsWith(".otf") || f.getName().endsWith(".ttf")) fontCount++;
        }
        assertEquals("只允许保留一套离线字体", 1, fontCount);
        assertTrue(new File("src/main/assets/tessdata/chi_sim.traineddata").length() > 10_000_000L);
        assertTrue(new File("src/main/assets/tessdata/eng.traineddata").length() > 12_000_000L);
        File so = new File("src/main/jniLibs/arm64-v8a/libomni_llm.so");
        assertTrue("缺少 arm64-v8a llama.cpp JNI", so.isFile());
        assertEquals("qwen3-1.7b-q3km", LocalModelCatalog.RECOMMENDED_ID);
    }

    @Test
    public void noHardcodedApiKeys() throws Exception {
        File[] files = new File("src/main/java/com/douyin/extractor").listFiles();
        assertNotNull(files);
        for (File file : files) {
            if (!file.getName().endsWith(".java")) continue;
            String code = read("src/main/java/com/douyin/extractor/" + file.getName());
            assertFalse("源码中不应出现硬编码 Google API Key: " + file.getName(),
                    code.contains("AIzaSy"));
        }
    }
}
