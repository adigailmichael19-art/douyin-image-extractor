package com.douyin.extractor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 3.0 停止竞态修复：停止后不建作品目录，失败时清理本次新建的半成品目录。 */
public class ExtractorStopTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private final Extractor.Logger logger = message -> {
    };

    private static Extractor.Result emptyNote(String id, String desc) {
        Extractor.Result result = new Extractor.Result();
        result.awemeId = id;
        result.kind = "note";
        result.desc = desc;
        result.author = "作者";
        result.sourceUrl = "https://example.com/" + id;
        return result;
    }

    @Test
    public void stoppedExtractorCreatesNoWorkFolder() throws Exception {
        File root = folder.newFolder("gallery");
        Extractor extractor = new Extractor("", true);
        extractor.stop();
        try {
            extractor.saveResult(emptyNote("1001", "标题"), root, logger);
            fail("停止后不应继续保存");
        } catch (InterruptedException expected) {
            // expected
        }
        File[] children = root.listFiles();
        assertEquals("停止后不应留下空作品目录", 0, children == null ? 0 : children.length);
    }

    @Test
    public void failedNoteCleansUpTheFolderItCreated() throws Exception {
        File root = folder.newFolder("gallery");
        Extractor extractor = new Extractor("", true);
        try {
            extractor.saveResult(emptyNote("1002", "空图"), root, logger);
            fail("没有图片的图文作品应失败");
        } catch (Extractor.ExtractorException expected) {
            // expected: Image download failed
        }
        File[] children = root.listFiles();
        assertEquals("新建的失败作品目录应被清理", 0, children == null ? 0 : children.length);
    }

    @Test
    public void existingFolderIsKeptWhenSaveFails() throws Exception {
        File root = folder.newFolder("gallery");
        File existing = new File(root, "已有作品_1003");
        assertTrue(existing.mkdirs());
        File marker = new File(existing, "keep.txt");
        FileOutputStream out = new FileOutputStream(marker);
        try {
            out.write("keep".getBytes(StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
        Extractor extractor = new Extractor("", true);
        try {
            extractor.saveResult(emptyNote("1003", "已有作品"), root, logger);
            fail("没有图片的图文作品应失败");
        } catch (Extractor.ExtractorException expected) {
            // expected
        }
        assertTrue("已有作品目录不应被清理", existing.isDirectory());
        assertTrue("已有目录里的文件必须保留", marker.isFile());
    }

    @Test
    public void videoWithoutCandidatesFailsAndLeavesNothing() throws Exception {
        File root = folder.newFolder("gallery");
        Extractor extractor = new Extractor("", true);
        Extractor.Result result = new Extractor.Result();
        result.awemeId = "1004";
        result.kind = "video";
        result.desc = "视频";
        try {
            extractor.saveResult(result, root, logger);
            fail("无视频地址应失败");
        } catch (Extractor.ExtractorException expected) {
            // expected
        }
        File[] children = root.listFiles();
        assertEquals(0, children == null ? 0 : children.length);
    }
}
