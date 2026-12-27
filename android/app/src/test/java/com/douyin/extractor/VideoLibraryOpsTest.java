package com.douyin.extractor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 视频库规则：MP4 识别、下载目录扫描与排序、时长格式、作品标题读取。 */
public class VideoLibraryOpsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void recognisesMp4Names() {
        assertTrue(VideoLibraryOps.isMp4("video.mp4"));
        assertTrue(VideoLibraryOps.isMp4("CLIP.MP4"));
        assertFalse(VideoLibraryOps.isMp4("video.mp4.part"));
        assertFalse(VideoLibraryOps.isMp4("video.mov"));
        assertFalse(VideoLibraryOps.isMp4("mp4"));
        assertFalse(VideoLibraryOps.isMp4("001.jpg"));
        assertFalse(VideoLibraryOps.isMp4(null));
    }

    @Test
    public void scanDownloadedKeepsOnlyWorkMp4FilesNewestFirst() throws IOException {
        File root = folder.newFolder("douyin_extractor");
        File workA = folder.newFolder("douyin_extractor", "作品A_1001");
        File workB = folder.newFolder("douyin_extractor", "作品B_1002");
        File oldVideo = write(new File(workA, "video.mp4"), "old", 1000L);
        File newVideo = write(new File(workA, "part2.mp4"), "new", 5000L);
        File sameA = write(new File(workB, "a.mp4"), "a", 3000L);
        File sameB = write(new File(workB, "b.mp4"), "b", 3000L);
        write(new File(workB, "001.jpg"), "image", 9000L);
        write(new File(workB, "video.MOV"), "mov", 9000L);
        write(new File(root, "root_stray.mp4"), "stray", 9000L);
        assertTrue(new File(workB, "folder.mp4").mkdir());

        List<File> found = VideoLibraryOps.scanDownloaded(root);

        assertEquals(4, found.size());
        assertEquals(newVideo.getName(), found.get(0).getName());
        assertEquals(sameA.getName(), found.get(1).getName());
        assertEquals(sameB.getName(), found.get(2).getName());
        assertEquals(oldVideo.getName(), found.get(3).getName());
        assertTrue(VideoLibraryOps.scanDownloaded(new File(root, "missing")).isEmpty());
        assertTrue(VideoLibraryOps.scanDownloaded(null).isEmpty());
    }

    @Test
    public void listMp4OfOneFolderIsSortedByName() throws IOException {
        File dir = folder.newFolder("work");
        write(new File(dir, "b.mp4"), "b", 100L);
        write(new File(dir, "a.mp4"), "a", 500L);
        write(new File(dir, "c.jpg"), "c", 200L);

        List<File> files = VideoLibraryOps.listMp4(dir);

        assertEquals(2, files.size());
        assertEquals("a.mp4", files.get(0).getName());
        assertEquals("b.mp4", files.get(1).getName());
        assertTrue(VideoLibraryOps.listMp4(null).isEmpty());
    }

    @Test
    public void comparePutsNewerFirstAndBreaksTiesByName() {
        assertTrue(VideoLibraryOps.compare(5000L, "old.mp4", 1000L, "new.mp4") < 0);
        assertTrue(VideoLibraryOps.compare(1000L, "a.mp4", 1000L, "b.mp4") < 0);
        assertEquals(0, VideoLibraryOps.compare(1000L, "same.mp4", 1000L, "same.mp4"));
    }

    @Test
    public void formatsDurations() {
        assertEquals("", VideoLibraryOps.formatDuration(-1L));
        assertEquals("0:00", VideoLibraryOps.formatDuration(0L));
        assertEquals("0:00", VideoLibraryOps.formatDuration(999L));
        assertEquals("0:15", VideoLibraryOps.formatDuration(15_000L));
        assertEquals("1:01", VideoLibraryOps.formatDuration(61_000L));
        assertEquals("59:59", VideoLibraryOps.formatDuration(3599_000L));
        assertEquals("1:00:00", VideoLibraryOps.formatDuration(3600_000L));
        assertEquals("1:01:01", VideoLibraryOps.formatDuration(3661_000L));
        assertEquals("12:05:09", VideoLibraryOps.formatDuration(43509_000L));
    }

    @Test
    public void workTitleAndAuthorComeFromInfoJson() throws IOException {
        File work = folder.newFolder("workWithInfo");
        write(new File(work, "info.json"),
                "{\"desc\":\"  海边日落  \",\"author\":\"小海\",\"aweme_id\":\"1001\"}", 1000L);

        assertEquals("海边日落", VideoLibraryOps.workTitle(work));
        assertEquals("小海", VideoLibraryOps.workAuthor(work));
    }

    @Test
    public void workTitleFallsBackToFolderNameAndAuthorToEmpty() throws IOException {
        File noInfo = folder.newFolder("没有 info 的作品_1002");
        assertEquals("没有 info 的作品_1002", VideoLibraryOps.workTitle(noInfo));
        assertEquals("", VideoLibraryOps.workAuthor(noInfo));

        File broken = folder.newFolder("坏掉的作品_1003");
        write(new File(broken, "info.json"), "{not json", 1000L);
        assertEquals("坏掉的作品_1003", VideoLibraryOps.workTitle(broken));
        assertEquals("", VideoLibraryOps.workAuthor(broken));

        File blankDesc = folder.newFolder("空描述_1004");
        write(new File(blankDesc, "info.json"), "{\"desc\":\"   \",\"author\":\"\"}", 1000L);
        assertEquals("空描述_1004", VideoLibraryOps.workTitle(blankDesc));
        assertEquals("", VideoLibraryOps.workAuthor(blankDesc));

        assertEquals("", VideoLibraryOps.workTitle(null));
        assertEquals("", VideoLibraryOps.workAuthor(null));
    }

    private static File write(File file, String text, long lastModified) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(file.setLastModified(lastModified));
        return file;
    }
}