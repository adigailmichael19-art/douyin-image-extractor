package com.douyin.extractor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** JVM tests for the 5.2 share classification / MIME / summary rules. */
public class SharePlanTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    private File file(String name, int bytes) throws Exception {
        File file = new File(folder.getRoot(), name);
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(new byte[bytes]);
        }
        return file;
    }

    @Test
    public void mapsExtensionsToMimeAndKind() {
        assertEquals("image/jpeg", SharePlan.mimeForName("a.JPG"));
        assertEquals("image/jpeg", SharePlan.mimeForName("b.jpeg"));
        assertEquals("image/png", SharePlan.mimeForName("c.png"));
        assertEquals("image/webp", SharePlan.mimeForName("d.webp"));
        assertEquals("video/mp4", SharePlan.mimeForName("e.mp4"));
        assertEquals("video/quicktime", SharePlan.mimeForName("f.mov"));
        assertEquals("application/pdf", SharePlan.mimeForName("g.pdf"));
        assertEquals("application/octet-stream", SharePlan.mimeForName("h.xyz"));
        assertEquals("application/octet-stream", SharePlan.mimeForName("noext"));
        assertEquals(SharePlan.Kind.IMAGE, SharePlan.kindForName("x.jpg"));
        assertEquals(SharePlan.Kind.VIDEO, SharePlan.kindForName("x.mp4"));
        assertEquals(SharePlan.Kind.PDF, SharePlan.kindForName("x.pdf"));
        assertEquals(SharePlan.Kind.OTHER, SharePlan.kindForName("x.bin"));
    }

    @Test
    public void singleImageUsesConcreteMimeAndCounts() throws Exception {
        File a = file("a.jpg", 120);
        SharePlan plan = SharePlan.fromFiles(Collections.singletonList(a));
        assertFalse(plan.isEmpty());
        assertEquals(1, plan.count());
        assertEquals(120, plan.totalBytes());
        assertEquals("image/jpeg", plan.mimeType());
        assertArrayEquals(new String[]{"image/jpeg"}, plan.mimeTypes());
        assertTrue(plan.allImages());
        assertFalse(plan.allVideos());
        assertEquals(1, plan.imageCount());
        assertEquals(0, plan.videoCount());
    }

    @Test
    public void multipleImagesUseImageWildcardWithDistinctMimeTypes() throws Exception {
        SharePlan plan = SharePlan.fromFiles(Arrays.asList(
                file("1.jpg", 100), file("2.png", 250), file("3.jpeg", 50)));
        assertTrue(plan.allImages());
        assertEquals("image/*", plan.mimeType());
        assertArrayEquals(new String[]{"image/jpeg", "image/png"}, plan.mimeTypes());
        assertEquals(3, plan.imageCount());
        assertEquals(400, plan.totalBytes());
    }

    @Test
    public void multipleVideosUseVideoWildcard() throws Exception {
        SharePlan plan = SharePlan.fromFiles(Arrays.asList(
                file("1.mp4", 1000), file("2.mp4", 2000)));
        assertTrue(plan.allVideos());
        assertEquals("video/*", plan.mimeType());
        assertArrayEquals(new String[]{"video/mp4"}, plan.mimeTypes());
        assertEquals(2, plan.videoCount());
        assertEquals(3000, plan.totalBytes());
    }

    @Test
    public void mixedImagesAndVideosUseGenericMimeAndExtraTypes() throws Exception {
        SharePlan plan = SharePlan.fromFiles(Arrays.asList(
                file("p.jpg", 300), file("v.mp4", 700)));
        assertFalse(plan.allImages());
        assertFalse(plan.allVideos());
        assertEquals("*/*", plan.mimeType());
        assertArrayEquals(new String[]{"image/jpeg", "video/mp4"}, plan.mimeTypes());
        assertEquals(1, plan.imageCount());
        assertEquals(1, plan.videoCount());
        assertFalse(plan.hasPdf());
        assertFalse(plan.allPdfs());
        assertEquals(1000, plan.totalBytes());
    }

    @Test
    public void pdfAndUnknownFilesAreTrackedSeparately() throws Exception {
        SharePlan pdfPlan = SharePlan.fromFiles(Arrays.asList(
                file("a.pdf", 10), file("b.pdf", 20)));
        assertTrue(pdfPlan.allPdfs());
        assertTrue(pdfPlan.hasPdf());
        assertEquals("application/pdf", pdfPlan.mimeType());
        assertEquals(2, pdfPlan.pdfCount());

        SharePlan mixed = SharePlan.fromFiles(Arrays.asList(
                file("a.pdf", 10), file("photo.png", 20), file("note.txt", 5)));
        assertEquals("*/*", mixed.mimeType());
        assertArrayEquals(new String[]{"application/pdf", "image/png",
                "application/octet-stream"}, mixed.mimeTypes());
        assertEquals(1, mixed.pdfCount());
        assertEquals(1, mixed.imageCount());
        assertEquals(3, mixed.count());
    }

    @Test
    public void missingOrNullFilesAreIgnored() throws Exception {
        File real = file("real.jpg", 10);
        File missing = new File(folder.getRoot(), "missing.jpg");
        SharePlan plan = SharePlan.fromFiles(Arrays.asList(null, missing, real));
        assertEquals(1, plan.count());
        assertEquals("real.jpg", plan.items().get(0).name);
        assertNull(SharePlan.Item.fromFile(missing));
        assertNull(SharePlan.Item.fromFile(null));

        SharePlan empty = SharePlan.fromFiles(Collections.emptyList());
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.count());
        assertEquals("*/*", empty.mimeType());
        assertEquals(0, empty.totalBytes());
        assertFalse(empty.allImages());
    }

    @Test
    public void uriItemsAreSupportedForMediaStoreCopies() {
        SharePlan.Item uriItem = SharePlan.Item.fromUri("相册图.jpg", 2048,
                "content://media/external/images/media/9");
        assertNotNull(uriItem);
        assertNull(uriItem.file);
        assertEquals("content://media/external/images/media/9", uriItem.uriString);
        assertEquals("image/jpeg", uriItem.mime);
        assertEquals(SharePlan.Kind.IMAGE, uriItem.kind);
        assertEquals(2048, uriItem.size);

        SharePlan.Item video = SharePlan.Item.fromUri("clip.mp4", 4096,
                "content://media/external/video/media/3");
        SharePlan plan = SharePlan.of(Arrays.asList(uriItem, null, video));
        assertEquals(2, plan.count());
        assertEquals("*/*", plan.mimeType());
        assertArrayEquals(new String[]{"image/jpeg", "video/mp4"}, plan.mimeTypes());
        assertEquals(6144, plan.totalBytes());
        assertNull(SharePlan.Item.fromUri("x.jpg", 1, " "));
    }

    @Test
    public void mimeTypesArrayIsADefensiveCopy() throws Exception {
        SharePlan plan = SharePlan.fromFiles(Arrays.asList(
                file("1.jpg", 1), file("2.png", 1)));
        String[] types = plan.mimeTypes();
        types[0] = "hacked";
        assertEquals("image/jpeg", plan.mimeTypes()[0]);
    }
}
