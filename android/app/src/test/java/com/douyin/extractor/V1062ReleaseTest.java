package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

/** 1.062 发布基线：版本号、WPS 级文档工作台、tessdata_best OCR、单字体与既有交互回归。 */
public class V1062ReleaseTest {

    @Test
    public void wheelPlatformsHaveThemeColorsAndIcons() {
        Set<Integer> colors = new HashSet<>();
        for (PlatformApp app : PlatformApp.wheelApps()) {
            assertNotEquals("缺少图标映射: " + app.id, 0, PlatformIcons.iconRes(app.id));
            assertEquals("主题色必须不透明: " + app.id, 0xFF, (app.color >>> 24) & 0xFF);
            assertFalse(app.glyph.isEmpty());
            colors.add(app.color);
        }
        assertTrue("平台主题色区分度不足: " + colors.size(), colors.size() >= 11);
        assertNotEquals(0, PlatformIcons.iconRes("facebook"));
        assertNotEquals(0, PlatformIcons.iconRes("pinterest"));
        assertNotEquals(0, PlatformIcons.iconRes("vimeo"));
        assertEquals(0, PlatformIcons.iconRes("unknown-platform"));
        assertEquals(0, PlatformIcons.iconRes(null));
    }

    @Test
    public void singleFontAndBestOcrDataAreBundled() {
        File font = new File("src/main/assets/fonts/NotoSansSC-Regular.otf");
        assertTrue("缺少唯一离线字体", font.isFile());
        assertTrue("字体资源异常", font.length() > 5_000_000L);
        assertTrue(new File("src/main/assets/fonts/OFL.txt").isFile());
        assertFalse(new File("src/main/assets/fonts/NotoSerifSC-Regular.otf").exists());
        assertFalse(new File("src/main/assets/fonts/MaShanZheng-Regular.ttf").exists());
        File fontsDir = new File("src/main/assets/fonts");
        File[] fonts = fontsDir.listFiles();
        assertNotNull(fonts);
        int fontCount = 0;
        for (File f : fonts) {
            if (f.getName().endsWith(".otf") || f.getName().endsWith(".ttf")) fontCount++;
        }
        assertEquals("只允许保留一套离线字体", 1, fontCount);

        File chi = new File("src/main/assets/tessdata/chi_sim.traineddata");
        File eng = new File("src/main/assets/tessdata/eng.traineddata");
        assertTrue("缺少中文 OCR 模型", chi.isFile());
        assertTrue("缺少英文 OCR 模型", eng.isFile());
        assertTrue("中文模型应升级为 tessdata_best（约 13MB）", chi.length() > 10_000_000L);
        assertTrue("英文模型应升级为 tessdata_best（约 15MB）", eng.length() > 12_000_000L);
        assertTrue(new File("src/main/assets/tessdata/LICENSE-tessdata.txt").isFile());
        assertEquals("tessdata_best_2027_01_v1", OcrEngine.DATA_REVISION);
        assertEquals("chi_sim+eng", OcrEngine.LANGUAGES);
    }

    @Test
    public void ocrImageExtensionsAreRecognized() {
        assertTrue(OcrEngine.isImageExtension("jpg"));
        assertTrue(OcrEngine.isImageExtension("JPEG"));
        assertTrue(OcrEngine.isImageExtension("png"));
        assertTrue(OcrEngine.isImageExtension("webp"));
        assertTrue(OcrEngine.isImageExtension("bmp"));
        assertTrue(OcrEngine.isImageExtension("tiff"));
        assertFalse(OcrEngine.isImageExtension("pdf"));
        assertFalse(OcrEngine.isImageExtension("docx"));
        assertFalse(OcrEngine.isImageExtension(""));
        assertFalse(OcrEngine.isImageExtension(null));
    }

    @Test
    public void commentHeaderBackButtonIsNotClipped() throws Exception {
        File source = new File("src/main/java/com/douyin/extractor/CommentAnalysisActivity.java");
        String code = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
        assertTrue(code.contains("private Button backButton()"));
        assertTrue(code.contains("Button back = backButton();"));
        assertTrue(code.contains("new LinearLayout.LayoutParams(dp(88), dp(44))"));
        assertTrue(code.contains("back.setPadding(dp(10), 0, dp(10), 0)"));
        assertTrue(code.contains("back.setMinHeight(dp(44))"));
        assertTrue(code.contains("back.setIncludeFontPadding(false)"));
        assertTrue(code.contains("back.setContentDescription(\"返回上一页\")"));
    }

    @Test
    public void releaseVersionIs1062() {
        assertEquals("1.062", BuildConfig.VERSION_NAME);
        assertEquals(32, BuildConfig.VERSION_CODE);
    }

    @Test
    public void youtubePlatformIsRegisteredForWheelAndRouting() {
        PlatformApp app = PlatformApp.forId("youtube");
        assertNotNull(app);
        assertEquals("YouTube", app.label);
        assertTrue(app.inWheel);
        assertTrue(YouTubeAdapter.matches("https://www.youtube.com/watch?v=dQw4w9WgXcQ"));
        assertTrue(YouTubeAdapter.matches("https://youtu.be/dQw4w9WgXcQ?si=abc"));
        assertEquals("youtube", TaskQueue.detectPlatform("https://www.youtube.com/watch?v=dQw4w9WgXcQ"));
        assertEquals("youtube:dQw4w9WgXcQ",
                TaskQueue.canonicalKey("https://youtu.be/dQw4w9WgXcQ?si=abc"));
    }

    @Test
    public void wpsStyleDocumentWorkbenchSourceIsComplete() throws Exception {
        String ui = new String(Files.readAllBytes(new File(
                "src/main/java/com/douyin/extractor/DocumentToolsActivity.java").toPath()), StandardCharsets.UTF_8);
        for (String tab : new String[]{"开始", "插入", "排版", "视图", "导出"}) {
            assertTrue("缺少功能区标签: " + tab, ui.contains("\"" + tab + "\""));
        }
        assertTrue(ui.contains("图片 OCR"));
        assertTrue(ui.contains("扫描件 PDF OCR"));
        assertTrue(ui.contains("最近文档"));
        assertTrue(ui.contains("继续编辑草稿"));
        assertTrue(ui.contains("实时预览"));
        assertTrue(ui.contains("WebView"));
        assertTrue(ui.contains("RichTextMarkup.toStandaloneHtml"));
        assertTrue(ui.contains("DocumentPdfWriter.writePdf"));
        assertTrue(ui.contains("OcrEngine.recognizePdf"));
        assertTrue(ui.contains("OcrEngine.recognizeDetailed"));
        assertTrue(ui.contains("exportDocx()"));
        assertTrue(ui.contains("exportXlsx()"));
        assertTrue(ui.contains("exportPdf()"));
        assertTrue(ui.contains("exportHtml()"));
        assertTrue(ui.contains("exportTxt()"));
        assertTrue(ui.contains("exportCsv()"));
        assertTrue(ui.contains("openImagesOcr"));
        assertTrue(ui.contains("style=\"") == false);
        assertTrue(ui.contains("EXTRA_ALLOW_MULTIPLE"));
        assertTrue(ui.contains("撤销"));
        assertTrue(ui.contains("重做"));
        assertTrue(ui.contains("一键排版"));
        assertTrue(ui.contains("标题 1"));

        String ocr = new String(Files.readAllBytes(new File(
                "src/main/java/com/douyin/extractor/OcrEngine.java").toPath()), StandardCharsets.UTF_8);
        assertTrue(ocr.contains("recognizeDetailed"));
        assertTrue(ocr.contains("recognizePdf"));
        assertTrue(ocr.contains("meanConfidence()"));
        assertTrue(ocr.contains("user_defined_dpi"));
        assertTrue(ocr.contains("OcrPreprocessor"));
        assertTrue(ocr.contains("tessdata_best"));

        String strings = new String(Files.readAllBytes(new File(
                "src/main/res/values/strings.xml").toPath()), StandardCharsets.UTF_8);
        assertTrue(strings.contains("文档工作台"));
        assertTrue(strings.contains("OCR / Office / PDF 编辑导出"));
    }

    @Test
    public void noHardcodedApiKeysOrExtraFonts() throws Exception {
        File javaDir = new File("src/main/java/com/douyin/extractor");
        File[] files = javaDir.listFiles();
        assertNotNull(files);
        for (File file : files) {
            if (!file.getName().endsWith(".java")) continue;
            String code = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            assertFalse("源码中不应出现硬编码 Google API Key: " + file.getName(),
                    code.contains("AIzaSy"));
        }
    }
}
