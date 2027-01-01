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

/** 1.11 发布基线：顶部三段切换栏（提取器 / 文档工具 / 大模型评论区）、抖音风格、导航与既有能力回归。 */
public class V111ReleaseTest {

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(new File(path).toPath()), StandardCharsets.UTF_8);
    }

    @Test
    public void releaseVersionIs111() {
        assertEquals("1.11", BuildConfig.VERSION_NAME);
        assertEquals(35, BuildConfig.VERSION_CODE);
    }

    @Test
    public void topBarHasThreeSectionsWithDouyinStyle() throws Exception {
        assertEquals(3, TopSectionBar.SECTION_COUNT);
        assertEquals(0, TopSectionBar.SECTION_EXTRACT);
        assertEquals(1, TopSectionBar.SECTION_DOCUMENTS);
        assertEquals(2, TopSectionBar.SECTION_COMMENTS);
        assertEquals(TopSectionBar.BAR_HEIGHT_DP, TopSectionBar.BAR_HEIGHT_DP);
        assertTrue(TopSectionBar.BAR_HEIGHT_DP >= 48 && TopSectionBar.BAR_HEIGHT_DP <= 56);
        for (int i = 0; i < TopSectionBar.SECTION_COUNT; i++) {
            assertTrue("缺少页签标题资源: " + i, TopSectionBar.labelResFor(i) != 0);
        }
        String strings = read("src/main/res/values/strings.xml");
        assertTrue(strings.contains("<string name=\"top_tab_extract\">提取器</string>"));
        assertTrue(strings.contains("<string name=\"top_tab_documents\">文档工具</string>"));
        assertTrue(strings.contains("<string name=\"top_tab_comments\">大模型评论区</string>"));

        String bar = read("src/main/java/com/douyin/extractor/TopSectionBar.java");
        assertTrue("选中项白色加粗", bar.contains("COLOR_ACTIVE = 0xFFFFFFFF") && bar.contains("Typeface.BOLD"));
        assertTrue("未选中项弱化", bar.contains("COLOR_INACTIVE = 0xFF94A7A3"));
        assertTrue("抖音风格底部短指示条", bar.contains("COLOR_INDICATOR = 0xFFFE2C55")
                && bar.contains("dp(20), dp(3)"));
        assertTrue("指示条滑动过渡", bar.contains("translationX(targetX)")
                && bar.contains("setDuration(240L)"));
        assertTrue("点击水波纹", bar.contains("RippleDrawable"));
        assertTrue("点击页签始终通知宿主（提取器页签在资源库/设置页也可切回提取页）",
                bar.contains("if (listener != null) listener.onSectionClick(section);")
                        && !bar.contains("if (activeSection == section) return;"));
        assertTrue("无障碍选中状态", bar.contains("已选中"));
        assertTrue("深色顶栏随主题取色，与状态栏 @color/world 无缝衔接",
                bar.contains("getResources().getColor(R.color.world, getContext().getTheme())")
                        && bar.contains("getResources().getColor(R.color.world_2, getContext().getTheme())"));
        assertEquals(0xFF0F2322, TopSectionBar.blendColors(0xFF0F2322, 0xFF1E4B47, 0f));
        assertEquals(0xFF1E4B47, TopSectionBar.blendColors(0xFF0F2322, 0xFF1E4B47, 1f));
        int mid = TopSectionBar.blendColors(0xFF000000, 0xFFFFFFFF, 0.5f);
        assertEquals(0xFF808080, mid);
    }

    @Test
    public void topNavMapsSectionsToActivitiesAndKeepsState() throws Exception {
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
        String nav = readSource("src/main/java/com/douyin/extractor/TopSectionNav.java");
        assertTrue(nav.contains("overridePendingTransition(0, 0)"));
    }

    private static String readSource(String path) throws Exception {
        return read(path);
    }

    @Test
    public void mainLayoutPutsTopBarAboveContentAndKeepsBottomDock() throws Exception {
        String xml = read("src/main/res/layout/activity_main.xml");
        int shell = xml.indexOf("android:id=\"@+id/main_shell\"");
        int bar = xml.indexOf("android:id=\"@+id/top_section_bar\"");
        int content = xml.indexOf("android:id=\"@+id/content_root\"");
        int dock = xml.indexOf("android:id=\"@+id/bottom_dock\"");
        int sheet = xml.indexOf("android:id=\"@+id/tool_sheet\"");
        assertTrue("main_shell 必须先于顶栏", shell > 0 && bar > shell);
        assertTrue("顶栏必须在 content_root 上方", content > bar);
        assertTrue("底部导航坞必须仍位于 content_root 之后", dock > content);
        assertTrue("工具面板必须在底部导航坞之后保留", sheet > dock);
        assertTrue("content_root 进入竖向 shell 后按剩余高度布局",
                xml.contains("android:id=\"@+id/content_root\""));
        int contentStart = xml.indexOf("android:id=\"@+id/content_root\"");
        int contentEnd = xml.indexOf("android:id=\"@+id/panel_extract\"", contentStart);
        String contentLp = xml.substring(contentStart, contentEnd);
        assertTrue("content_root 应使用 weight 填满剩余高度", contentLp.contains("android:layout_weight=\"1\"")
                && contentLp.contains("android:layout_height=\"0dp\""));
        assertTrue("顶栏高度应与 TopSectionBar 一致", xml.contains("android:layout_height=\"52dp\"")
                && xml.contains("com.douyin.extractor.TopSectionBar"));
    }

    @Test
    public void legacyCardEntriesAreMovedToTopBar() throws Exception {
        String xml = read("src/main/res/layout/activity_main.xml");
        assertFalse("提取卡片旧入口应移到顶栏", xml.contains("android:id=\"@+id/open_document_tools\""));
        assertFalse("提取卡片旧入口应移到顶栏", xml.contains("android:id=\"@+id/open_comment_analysis\""));
        String main = readSource("src/main/java/com/douyin/extractor/MainActivity.java");
        assertFalse(main.contains("R.id.open_document_tools"));
        assertFalse(main.contains("R.id.open_comment_analysis"));
        assertFalse("旧入口跳转不应残留", main.contains("new Intent(MainActivity.this, DocumentToolsActivity.class)"));
        assertFalse("旧入口跳转不应残留", main.contains("new Intent(MainActivity.this, CommentAnalysisActivity.class)"));
    }

    @Test
    public void mainActivityWiresTopBarAndKeepsToolSheetWorking() throws Exception {
        String main = readSource("src/main/java/com/douyin/extractor/MainActivity.java");
        assertTrue(main.contains("TopSectionBar topBar = findViewById(R.id.top_section_bar)"));
        assertTrue(main.contains("topBar.setActiveSection(TopSectionBar.SECTION_EXTRACT)"));
        assertTrue(main.contains("TopSectionNav.open(this, section)"));
        assertTrue("在提取器页签再次点击应回到提取底部页", main.contains("showTab(TAB_EXTRACT)"));
        assertTrue("从二级页返回主界面应回到提取页", main.contains("1.11：从文档工具 / 大模型评论区顶部切回「提取器」时回到提取首页"));
        assertTrue("工具面板根容器不能依赖 contentRoot.getParent()",
                main.contains("findViewById(android.R.id.content)"));
        assertTrue(main.contains("new ToolSheetController(this, sheetRoot"));
    }

    @Test
    public void documentToolsActivityIntegratesTopBarAndHandlesBack() throws Exception {
        String docs = readSource("src/main/java/com/douyin/extractor/DocumentToolsActivity.java");
        assertTrue(docs.contains("new TopSectionBar(this)"));
        assertTrue(docs.contains("TopSectionNav.attach(this, topBar, TopSectionBar.SECTION_DOCUMENTS)"));
        assertTrue(docs.contains("rootView = shell"));
        assertTrue(docs.contains("setContentView(shell)"));
        assertTrue(docs.contains("TopSectionNav.open(this, TopSectionBar.SECTION_EXTRACT)"));
        // 既有 WPS 文档工作台核心能力回归
        for (String tab : new String[]{"开始", "插入", "排版", "视图", "导出"}) {
            assertTrue("缺少功能区标签: " + tab, docs.contains("\"" + tab + "\""));
        }
        for (String token : new String[]{"图片 OCR", "扫描件 PDF OCR", "最近文档", "继续编辑草稿",
                "实时预览", "WebView", "RichTextMarkup.toStandaloneHtml", "DocumentPdfWriter.writePdf",
                "OcrEngine.recognizePdf", "OcrEngine.recognizeDetailed", "exportDocx()", "exportXlsx()",
                "exportPdf()", "exportHtml()", "exportTxt()", "exportCsv()", "openImagesOcr",
                "EXTRA_ALLOW_MULTIPLE", "撤销", "重做", "一键排版", "标题 1"}) {
            assertTrue("文档工作台缺少: " + token, docs.contains(token));
        }
        assertFalse(docs.contains("style=\""));
    }

    @Test
    public void commentAnalysisIntegratesTopBarAndKeepsModelWiring() throws Exception {
        String activity = readSource("src/main/java/com/douyin/extractor/CommentAnalysisActivity.java");
        assertTrue(activity.contains("new TopSectionBar(this)"));
        assertTrue(activity.contains("TopSectionNav.attach(this, topBar, TopSectionBar.SECTION_COMMENTS)"));
        assertTrue(activity.contains("TopSectionNav.open(this, TopSectionBar.SECTION_EXTRACT)"));
        assertTrue(activity.contains("LocalTextAnalysisBackend.install(getApplicationContext())"));
        assertTrue(activity.contains("LocalModelActivity.class"));
        assertTrue(activity.contains("本地模型管理"));
        assertTrue(activity.contains("TextAnalysisEngine.run(result, analysis"));
        assertTrue(activity.contains("TextAnalysisEngine.engineDescription()"));
        // 1.051 返回按钮修复不可回退
        assertTrue(activity.contains("private Button backButton()"));
        assertTrue(activity.contains("Button back = backButton();"));
        assertTrue(activity.contains("new LinearLayout.LayoutParams(dp(88), dp(44))"));
        assertTrue(activity.contains("back.setPadding(dp(10), 0, dp(10), 0)"));
        assertTrue(activity.contains("back.setMinHeight(dp(44))"));
        assertTrue(activity.contains("back.setIncludeFontPadding(false)"));
        assertTrue(activity.contains("back.setContentDescription(\"返回上一页\")"));
    }

    @Test
    public void singleFontBestOcrAndLlamaRuntimeRegression() throws Exception {
        File font = new File("src/main/assets/fonts/NotoSansSC-Regular.otf");
        assertTrue("缺少唯一离线字体", font.isFile());
        assertTrue("字体资源异常", font.length() > 5_000_000L);
        assertFalse(new File("src/main/assets/fonts/NotoSerifSC-Regular.otf").exists());
        assertFalse(new File("src/main/assets/fonts/MaShanZheng-Regular.ttf").exists());
        File[] fonts = new File("src/main/assets/fonts").listFiles();
        assertNotNull(fonts);
        int fontCount = 0;
        for (File f : fonts) {
            if (f.getName().endsWith(".otf") || f.getName().endsWith(".ttf")) fontCount++;
        }
        assertEquals("只允许保留一套离线字体", 1, fontCount);
        assertTrue(new File("src/main/assets/tessdata/chi_sim.traineddata").length() > 10_000_000L);
        assertTrue(new File("src/main/assets/tessdata/eng.traineddata").length() > 12_000_000L);
        assertEquals("tessdata_best_2027_01_v1", OcrEngine.DATA_REVISION);
        assertEquals("chi_sim+eng", OcrEngine.LANGUAGES);

        File so = new File("src/main/jniLibs/arm64-v8a/libomni_llm.so");
        assertTrue("缺少 arm64-v8a llama.cpp JNI", so.isFile());
        assertTrue("本地推理原生库应被 strip 到 10MB 内",
                so.length() > 5_000_000L && so.length() < 10_000_000L);
        assertFalse(new File("src/main/jniLibs/armeabi-v7a/libomni_llm.so").exists());
        assertEquals("qwen3-1.7b-q3km", LocalModelCatalog.RECOMMENDED_ID);
        assertEquals(2, LocalModelCatalog.all().size());
        assertEquals(939539008L, LocalModelCatalog.recommended().sizeBytes);
    }

    @Test
    public void noHardcodedApiKeys() throws Exception {
        File[] files = new File("src/main/java/com/douyin/extractor").listFiles();
        assertNotNull(files);
        for (File file : files) {
            if (!file.getName().endsWith(".java")) continue;
            String code = readSource("src/main/java/com/douyin/extractor/" + file.getName());
            assertFalse("源码中不应出现硬编码 Google API Key: " + file.getName(),
                    code.contains("AIzaSy"));
        }
    }
}
