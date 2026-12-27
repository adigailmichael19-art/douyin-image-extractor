package com.douyin.extractor;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** 相册文件命名：作品 id 做前缀，避免不同作品的 001.jpg 互相覆盖。 */
public class GalleryExporterTest {

    @Test
    public void keepsPlainFileNameWithoutPrefix() {
        assertEquals("001.jpg", GalleryExporter.albumName("001.jpg", null));
        assertEquals("001.jpg", GalleryExporter.albumName("001.jpg", ""));
        assertEquals("001.jpg", GalleryExporter.albumName("001.jpg", "作品"));
    }

    @Test
    public void prefixesWorkId() {
        assertEquals("7710508486577620859_001.jpg",
                GalleryExporter.albumName("001.jpg", "7710508486577620859"));
        assertEquals("7710508486577620859_clip.mp4",
                GalleryExporter.albumName("clip.mp4", "7710508486577620859"));
    }

    @Test
    public void dropsUnsafeCharactersAndLeadingUnderscores() {
        assertEquals("7710508486577620859_001.jpg",
                GalleryExporter.albumName("001.jpg", "作品_7710508486577620859"));
        assertEquals("evil_001.jpg", GalleryExporter.albumName("001.jpg", "../evil"));
        assertEquals("a_b_001.jpg", GalleryExporter.albumName("001.jpg", "a/b"));
    }
}
