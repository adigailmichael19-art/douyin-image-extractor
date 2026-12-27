package com.douyin.extractor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 图库文件规则：哪些文件算媒体，以及删除永远不越出图库根目录。 */
public class GalleryFileOpsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void recognisesImagesAndVideos() {
        assertTrue(GalleryFileOps.isImage("001.jpg"));
        assertTrue(GalleryFileOps.isImage("001.JPEG"));
        assertTrue(GalleryFileOps.isImage("a.png"));
        assertTrue(GalleryFileOps.isImage("a.webp"));
        assertFalse(GalleryFileOps.isImage("video.mp4"));
        assertFalse(GalleryFileOps.isImage("info.json"));
        assertFalse(GalleryFileOps.isImage(null));

        assertTrue(GalleryFileOps.isVideo("video.mp4"));
        assertTrue(GalleryFileOps.isVideo("clip.MOV"));
        assertTrue(GalleryFileOps.isVideo("clip.m4v"));
        assertTrue(GalleryFileOps.isVideo("clip.webm"));
        assertFalse(GalleryFileOps.isVideo("001.jpg"));
        assertFalse(GalleryFileOps.isVideo(null));

        assertTrue(GalleryFileOps.isMedia("video.mp4"));
        assertTrue(GalleryFileOps.isMedia("001.jpg"));
        assertFalse(GalleryFileOps.isMedia("caption.txt"));
        assertFalse(GalleryFileOps.isMedia(null));
    }

    @Test
    public void listsImagesThenVideosSortedByName() throws IOException {
        File dir = folder.newFolder("work");
        write(new File(dir, "002.jpg"), "b");
        write(new File(dir, "001.jpg"), "a");
        write(new File(dir, "video.mp4"), "v");
        write(new File(dir, "info.json"), "{}");
        write(new File(dir, "caption.txt"), "c");
        assertTrue(new File(dir, "sub").mkdir());

        List<File> images = GalleryFileOps.listImages(dir);
        assertEquals(2, images.size());
        assertEquals("001.jpg", images.get(0).getName());
        assertEquals("002.jpg", images.get(1).getName());

        List<File> videos = GalleryFileOps.listVideos(dir);
        assertEquals(1, videos.size());
        assertEquals("video.mp4", videos.get(0).getName());

        List<File> media = GalleryFileOps.listMedia(dir);
        assertEquals(3, media.size());
        assertEquals("001.jpg", media.get(0).getName());
        assertEquals("002.jpg", media.get(1).getName());
        assertEquals("video.mp4", media.get(2).getName());

        assertTrue("子目录不算媒体", GalleryFileOps.listMedia(dir).size() == 3);
        assertTrue(GalleryFileOps.listImages(folder.getRoot()).isEmpty());
        assertTrue(GalleryFileOps.listVideos(folder.getRoot()).isEmpty());
        assertTrue(GalleryFileOps.listMedia(null).isEmpty());
    }

    @Test
    public void isInsideCoversRootAndChildrenAndRejectsSiblings() throws IOException {
        File root = folder.newFolder("gallery");
        File work = new File(root, "work");
        assertTrue(work.mkdirs());
        File file = new File(work, "001.jpg");
        write(file, "x");
        File sibling = new File(folder.getRoot(), "gallery-2");
        assertTrue(sibling.mkdirs());

        assertTrue(GalleryFileOps.isInside(root, root));
        assertTrue(GalleryFileOps.isInside(root, work));
        assertTrue(GalleryFileOps.isInside(root, file));
        assertFalse("同前缀的兄弟目录不算在内", GalleryFileOps.isInside(root, sibling));
        assertFalse(GalleryFileOps.isInside(root, folder.getRoot()));
        assertFalse(GalleryFileOps.isInside(null, file));
        assertFalse(GalleryFileOps.isInside(root, null));
    }

    @Test
    public void deleteFilesOnlyTouchesFilesInsideRoot() throws IOException {
        File root = folder.newFolder("gallery");
        File work = new File(root, "work");
        assertTrue(work.mkdirs());
        File image = new File(work, "001.jpg");
        write(image, "x");
        File video = new File(work, "video.mp4");
        write(video, "v");
        File outside = new File(folder.getRoot(), "outside.jpg");
        write(outside, "o");

        int deleted = GalleryFileOps.deleteFiles(root, Arrays.asList(image, video, outside, root));

        assertEquals(2, deleted);
        assertFalse(image.exists());
        assertFalse(video.exists());
        assertTrue("根目录外的文件不应被删除", outside.exists());
        assertTrue("根目录本身不应被删除", root.isDirectory());
        assertEquals(0, GalleryFileOps.deleteFiles(root, null));
        assertEquals("目录不是文件，不应被删除", 0,
                GalleryFileOps.deleteFiles(root, Collections.singletonList(work)));
        assertTrue(work.isDirectory());
    }

    @Test
    public void deleteTreeRemovesFolderButRefusesRootOutsideAndFiles() throws IOException {
        File root = folder.newFolder("gallery");
        File work = new File(root, "work");
        assertTrue(new File(work, "sub").mkdirs());
        write(new File(work, "001.jpg"), "x");
        write(new File(work, "video.mp4"), "v");
        write(new File(new File(work, "sub"), "nested.txt"), "n");
        File outside = new File(folder.getRoot(), "outside");
        assertTrue(outside.mkdirs());
        write(new File(outside, "keep.txt"), "k");
        File plain = new File(root, "note.txt");
        write(plain, "n");

        assertEquals("根目录本身应被拒绝", 0, GalleryFileOps.deleteTree(root, root));
        assertEquals("根目录外的目录应被拒绝", 0, GalleryFileOps.deleteTree(root, outside));
        assertEquals("普通文件应被拒绝", 0, GalleryFileOps.deleteTree(root, plain));
        assertEquals("不存在的目录返回 0", 0,
                GalleryFileOps.deleteTree(root, new File(root, "missing")));
        assertEquals(0, GalleryFileOps.deleteTree(root, null));

        int deleted = GalleryFileOps.deleteTree(root, work);

        assertEquals("001.jpg + video.mp4 + sub/nested.txt + sub + work", 5, deleted);
        assertFalse(work.exists());
        assertTrue(root.isDirectory());
        assertTrue(outside.isDirectory());
        assertTrue(new File(outside, "keep.txt").exists());
        assertTrue(plain.exists());
    }

    @Test
    public void sizeOfAddsUpFilesAndFolders() throws IOException {
        File root = folder.newFolder("gallery");
        write(new File(root, "a.bin"), "12345");
        File sub = new File(root, "sub");
        assertTrue(sub.mkdirs());
        write(new File(sub, "b.bin"), "123");

        assertEquals(5, GalleryFileOps.sizeOf(new File(root, "a.bin")));
        assertEquals(3, GalleryFileOps.sizeOf(sub));
        assertEquals(8, GalleryFileOps.sizeOf(root));
        assertEquals(0, GalleryFileOps.sizeOf(new File(root, "missing")));
        assertEquals(0, GalleryFileOps.sizeOf(null));
    }

    private static void write(File file, String text) throws IOException {
        FileOutputStream output = new FileOutputStream(file);
        try {
            output.write(text.getBytes(StandardCharsets.UTF_8));
        } finally {
            output.close();
        }
    }
}
