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

/** 1.10 发布基线：版本号、本地文字分析大模型（JNI/模型目录/下载管理/入口）、既有 WPS/OCR/单字体回归。 */
public class V110ReleaseTest {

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
    public void releaseVersionIs110() {
        assertEquals("1.10", BuildConfig.VERSION_NAME);
        assertEquals(34, BuildConfig.VERSION_CODE);
    }

    @Test
    public void bundledLlamaRuntimeIsArm64AndSmall() throws Exception {
        File so = new File("src/main/jniLibs/arm64-v8a/libomni_llm.so");
        assertTrue("缺少 arm64-v8a llama.cpp JNI", so.isFile());
        assertTrue("本地推理原生库应被 strip 到 10MB 内", so.length() > 5_000_000L && so.length() < 10_000_000L);
        byte[] head = new byte[20];
        try (java.io.FileInputStream in = new java.io.FileInputStream(so)) {
            assertEquals(20, in.read(head));
        }
        assertEquals(0x7F, head[0] & 0xFF);
        assertEquals('E', head[1]);
        assertEquals('L', head[2]);
        assertEquals('F', head[3]);
        // ELF e_machine 偏移 18，AArch64 = 0xB7 小端
        assertEquals(0xB7, head[18] & 0xFF);
        assertEquals(0x00, head[19] & 0xFF);
        assertFalse(new File("src/main/jniLibs/armeabi-v7a/libomni_llm.so").exists());
        String jni = new String(Files.readAllBytes(new File(
                "../llama-jni/llama_engine.cpp").toPath()), StandardCharsets.UTF_8);
        assertTrue(jni.contains("llama_sampler_init_grammar"));
        assertTrue(jni.contains("llama_model_load_from_file"));
        assertTrue(jni.contains("llama_batch_ext_add_token"));
        String jniBridge = new String(Files.readAllBytes(new File(
                "../llama-jni/omni_llm_jni.cpp").toPath()), StandardCharsets.UTF_8);
        assertTrue("JNI 需用标准 UTF-8 转换，避免 emoji 等增补字符乱码", jniBridge.contains("GetStringChars"));
        assertTrue(jniBridge.contains("env->NewString("));
    }

    @Test
    public void localModelCatalogAndUiAreWired() throws Exception {
        assertEquals("qwen3-1.7b-q3km", LocalModelCatalog.RECOMMENDED_ID);
        assertEquals(2, LocalModelCatalog.all().size());
        LocalModelCatalog.ModelSpec rec = LocalModelCatalog.recommended();
        assertNotNull(rec);
        assertEquals(939539008L, rec.sizeBytes);
        assertEquals("8070f21b9763ef653289e20252592d0aab6680948f36eb5b4362d403fef09170", rec.sha256);
        assertEquals(64, rec.sha256.length());
        assertTrue(rec.urls.get(0).contains("modelscope.cn"));
        assertTrue(rec.urls.get(1).contains("hf-mirror.com"));
        assertTrue(rec.urls.get(2).contains("huggingface.co"));
        assertTrue(rec.urls.get(0).endsWith("Qwen3-1.7B-Q3_K_M.gguf"));
        LocalModelCatalog.ModelSpec fast = LocalModelCatalog.byId(LocalModelCatalog.FAST_ID);
        assertNotNull(fast);
        assertEquals(396705472L, fast.sizeBytes);
        assertTrue(fast.urls.get(0).endsWith("Qwen3-0.6B-Q4_K_M.gguf"));

        String activity = new String(Files.readAllBytes(new File(
                "src/main/java/com/douyin/extractor/CommentAnalysisActivity.java").toPath()), StandardCharsets.UTF_8);
        assertTrue(activity.contains("LocalTextAnalysisBackend.install(getApplicationContext())"));
        assertTrue(activity.contains("LocalModelActivity.class"));
        assertTrue(activity.contains("本地模型管理"));
        assertTrue(activity.contains("TextAnalysisEngine.run(result, analysis"));
        assertTrue(activity.contains("TextAnalysisEngine.engineDescription()"));
        String modelUi = new String(Files.readAllBytes(new File(
                "src/main/java/com/douyin/extractor/LocalModelActivity.java").toPath()), StandardCharsets.UTF_8);
        for (String token : new String[]{"startDownload", "startImport", "cancelActiveTask", "ACTION_OPEN_DOCUMENT",
                "SHA-256", "设为当前模型", "删除", "继续下载", "Qwen3 1.7B"}) {
            assertTrue("本地模型管理页缺少: " + token, modelUi.contains(token));
        }
        String downloader = new String(Files.readAllBytes(new File(
                "src/main/java/com/douyin/extractor/LocalModelDownloader.java").toPath()), StandardCharsets.UTF_8);
        for (String token : new String[]{"Range", "SHA-256", "renameTo", "HTTP_PARTIAL", "重定向"}) {
            assertTrue("下载器缺少: " + token, downloader.contains(token));
        }
        String backend = new String(Files.readAllBytes(new File(
                "src/main/java/com/douyin/extractor/LocalTextAnalysisBackend.java").toPath()), StandardCharsets.UTF_8);
        assertTrue(backend.contains("implements TextAnalysisBackend"));
        assertTrue(backend.contains("LocalPromptBuilder.build"));
        assertTrue(backend.contains("LocalOutputPostProcessor.process"));
        assertTrue(new File("../llama-jni/build-android.sh").isFile());
        assertTrue(new File("../llama-jni/README.md").isFile());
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
