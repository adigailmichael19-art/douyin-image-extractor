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

/** 1.061 发布基线：版本号、轮盘、单一字体与 OCR 数据、评论区返回按钮回归检查。 */
public class V1061ReleaseTest {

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
    public void singleFontAndOcrDataAreBundled() {
        File font = new File("src/main/assets/fonts/NotoSansSC-Regular.otf");
        assertTrue("缺少唯一离线字体", font.isFile());
        assertTrue("字体资源异常", font.length() > 5_000_000L);
        assertTrue(new File("src/main/assets/fonts/OFL.txt").isFile());
        assertFalse(new File("src/main/assets/fonts/NotoSerifSC-Regular.otf").exists());
        assertFalse(new File("src/main/assets/fonts/MaShanZheng-Regular.ttf").exists());

        File chi = new File("src/main/assets/tessdata/chi_sim.traineddata");
        File eng = new File("src/main/assets/tessdata/eng.traineddata");
        assertTrue("缺少中文 OCR 模型", chi.isFile());
        assertTrue("缺少英文 OCR 模型", eng.isFile());
        assertTrue(chi.length() > 1_500_000L);
        assertTrue(eng.length() > 3_000_000L);
        assertTrue(new File("src/main/assets/tessdata/LICENSE-tessdata.txt").isFile());
    }

    @Test
    public void ocrImageExtensionsAreRecognized() {
        assertTrue(OcrEngine.isImageExtension("jpg"));
        assertTrue(OcrEngine.isImageExtension("JPEG"));
        assertTrue(OcrEngine.isImageExtension("png"));
        assertTrue(OcrEngine.isImageExtension("webp"));
        assertTrue(OcrEngine.isImageExtension("bmp"));
        assertFalse(OcrEngine.isImageExtension("pdf"));
        assertFalse(OcrEngine.isImageExtension("docx"));
        assertFalse(OcrEngine.isImageExtension(""));
        assertFalse(OcrEngine.isImageExtension(null));
        assertEquals("chi_sim+eng", OcrEngine.LANGUAGES);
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
    public void releaseVersionIs1061() {
        assertEquals("1.061", BuildConfig.VERSION_NAME);
        assertEquals(31, BuildConfig.VERSION_CODE);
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
}
