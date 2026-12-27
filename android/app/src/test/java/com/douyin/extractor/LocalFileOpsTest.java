package com.douyin.extractor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 文件管理规则：PDF 识别与排序、类型顺序、大小格式。 */
public class LocalFileOpsTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void recognisesPdfNames() {
        assertTrue(LocalFileOps.isPdf("图文_测试.pdf"));
        assertTrue(LocalFileOps.isPdf("A.PDF"));
        assertFalse(LocalFileOps.isPdf("a.pdf.bak"));
        assertFalse(LocalFileOps.isPdf("a.pdfx"));
        assertFalse(LocalFileOps.isPdf("pdf"));
        assertFalse(LocalFileOps.isPdf("001.jpg"));
        assertFalse(LocalFileOps.isPdf(null));
    }

    @Test
    public void listPdfsKeepsOnlyPdfFilesNewestFirst() throws IOException {
        File dir = folder.newFolder("pdfs");
        File old = write(new File(dir, "old.pdf"), "o", 1000L);
        File newer = write(new File(dir, "new.pdf"), "n", 5000L);
        File sameA = write(new File(dir, "sameA.pdf"), "a", 3000L);
        File sameB = write(new File(dir, "sameB.pdf"), "b", 3000L);
        write(new File(dir, "note.txt"), "t", 9000L);
        write(new File(dir, "pic.jpg"), "p", 9000L);
        assertTrue(new File(dir, "folder.pdf").mkdir());

        List<File> pdfs = LocalFileOps.listPdfs(dir);

        assertEquals(4, pdfs.size());
        assertEquals(newer.getName(), pdfs.get(0).getName());
        assertEquals(sameA.getName(), pdfs.get(1).getName());
        assertEquals(sameB.getName(), pdfs.get(2).getName());
        assertEquals(old.getName(), pdfs.get(3).getName());
        assertTrue(LocalFileOps.listPdfs(new File(dir, "missing")).isEmpty());
        assertTrue(LocalFileOps.listPdfs(null).isEmpty());
    }

    @Test
    public void sortsPdfThenImagesThenVideosNewestFirst() {
        assertTrue(LocalFileOps.compare(LocalFileOps.TYPE_PDF, 1, "a",
                LocalFileOps.TYPE_IMAGE, 9, "b") < 0);
        assertTrue(LocalFileOps.compare(LocalFileOps.TYPE_IMAGE, 1, "a",
                LocalFileOps.TYPE_VIDEO, 9, "b") < 0);
        assertTrue(LocalFileOps.compare(LocalFileOps.TYPE_PDF, 1, "a",
                LocalFileOps.TYPE_VIDEO, 9, "b") < 0);

        // 同一类型：新的在前
        assertTrue(LocalFileOps.compare(LocalFileOps.TYPE_PDF, 5000, "old",
                LocalFileOps.TYPE_PDF, 1000, "new") < 0);
        // 时间相同按文件名
        assertTrue(LocalFileOps.compare(LocalFileOps.TYPE_IMAGE, 1000, "a.jpg",
                LocalFileOps.TYPE_IMAGE, 1000, "b.jpg") < 0);
        assertEquals(0, LocalFileOps.compare(LocalFileOps.TYPE_VIDEO, 1000, "same.mp4",
                LocalFileOps.TYPE_VIDEO, 1000, "same.mp4"));
    }

    @Test
    public void formatsSizes() {
        assertEquals("0 B", LocalFileOps.formatSize(0));
        assertEquals("0 B", LocalFileOps.formatSize(-5));
        assertEquals("1 B", LocalFileOps.formatSize(1));
        assertEquals("1023 B", LocalFileOps.formatSize(1023));
        assertEquals("1.0 KB", LocalFileOps.formatSize(1024));
        assertEquals("1.5 KB", LocalFileOps.formatSize(1536));
        assertEquals("1.0 MB", LocalFileOps.formatSize(1024L * 1024));
        assertEquals("1.5 MB", LocalFileOps.formatSize(1024L * 1024 * 3 / 2));
        assertEquals("1.00 GB", LocalFileOps.formatSize(1024L * 1024 * 1024));
        assertEquals("2.50 GB", LocalFileOps.formatSize(1024L * 1024 * 1024 * 5 / 2));
    }

    private static File write(File file, String text, long lastModified) throws IOException {
        FileOutputStream output = new FileOutputStream(file);
        try {
            output.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            output.close();
        }
        assertTrue(file.setLastModified(lastModified));
        return file;
    }
}