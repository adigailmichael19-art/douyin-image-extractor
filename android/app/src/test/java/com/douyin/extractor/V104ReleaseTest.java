package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

/** 1.04 发布基线：版本号、轮盘图标与主题色、约 25MB APK 所需的离线字体资源。 */
public class V104ReleaseTest {

    @Test
    public void wheelPlatformsHaveThemeColorsAndIcons() {
        Set<Integer> colors = new HashSet<>();
        for (PlatformApp app : PlatformApp.wheelApps()) {
            assertNotEquals("缺少图标映射: " + app.id, 0, PlatformIcons.iconRes(app.id));
            assertEquals("主题色必须不透明: " + app.id, 0xFF, (app.color >>> 24) & 0xFF);
            assertFalse(app.glyph.isEmpty());
            colors.add(app.color);
        }
        // 14 个轮盘平台中除 XGIF 与 TikTok 同属黑色系外，其余品牌主题色应彼此可区分。
        assertTrue("平台主题色区分度不足: " + colors.size(), colors.size() >= 11);
        // 非轮盘平台也提供图标，供平台目录/提示等复用。
        assertNotEquals(0, PlatformIcons.iconRes("facebook"));
        assertNotEquals(0, PlatformIcons.iconRes("pinterest"));
        assertNotEquals(0, PlatformIcons.iconRes("vimeo"));
        assertEquals(0, PlatformIcons.iconRes("unknown-platform"));
        assertEquals(0, PlatformIcons.iconRes(null));
    }

    @Test
    public void bundledOfflineFontsAndLicensesExist() {
        String[] fonts = {
                "src/main/assets/fonts/NotoSansSC-Regular.otf",
                "src/main/assets/fonts/NotoSerifSC-Regular.otf",
                "src/main/assets/fonts/MaShanZheng-Regular.ttf"
        };
        for (String path : fonts) {
            File font = new File(path);
            assertTrue("缺少离线字体: " + path, font.isFile());
            assertTrue("字体资源异常: " + path, font.length() > 5_000_000L);
        }
        String[] licenses = {
                "src/main/assets/fonts/OFL.txt",
                "src/main/assets/fonts/OFL-NotoSerifSC.txt",
                "src/main/assets/fonts/OFL-MaShanZheng.txt"
        };
        for (String path : licenses) {
            assertTrue("缺少字体许可证: " + path, new File(path).isFile());
        }
    }

    @Test
    public void releaseVersionIs104() {
        assertEquals("1.04", BuildConfig.VERSION_NAME);
        assertEquals(26, BuildConfig.VERSION_CODE);
    }
}
