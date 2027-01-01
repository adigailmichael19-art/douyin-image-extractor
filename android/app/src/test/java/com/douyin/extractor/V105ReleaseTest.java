package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** 1.05 发布基线：版本号、轮盘图标/主题色、单一离线字体与 Tesseract OCR 语言数据。 */
public class V105ReleaseTest {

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
        // 1.05 起不再打包第二、第三套字体，APK 体积改由 OCR 原生代码与语言数据构成。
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
    public void releaseVersionIs105() {
        assertEquals("1.05", BuildConfig.VERSION_NAME);
        assertEquals(27, BuildConfig.VERSION_CODE);
    }
}
