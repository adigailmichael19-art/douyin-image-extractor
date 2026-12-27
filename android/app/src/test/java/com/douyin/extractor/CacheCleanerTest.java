package com.douyin.extractor;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 一键清除缓存规则：统计缓存大小、清空目录内容但保留目录本身。 */
public class CacheCleanerTest {

    @Rule
    public TemporaryFolder folder = new TemporaryFolder();

    @Test
    public void totalBytesSumsNestedFilesAndIgnoresMissing() throws IOException {
        File cache = folder.newFolder("cache");
        write(new File(cache, "a.bin"), 100);
        File nested = new File(cache, "nested");
        assertTrue(nested.mkdirs());
        write(new File(nested, "b.bin"), 250);
        File empty = new File(cache, "empty");
        assertTrue(empty.mkdirs());

        assertEquals(350L, CacheCleaner.totalBytes(cache));
        assertEquals(350L, CacheCleaner.totalBytes(cache, new File(cache, "missing")));
        assertEquals(350L, CacheCleaner.totalBytes(cache, null));
        assertEquals(0L, CacheCleaner.totalBytes());
        assertEquals(0L, CacheCleaner.totalBytes((File[]) null));
        assertEquals(0L, CacheCleaner.totalBytes((File) null));
    }

    @Test
    public void clearRemovesContentsButKeepsTheCacheDirectories() throws IOException {
        File cache = folder.newFolder("cache");
        File nested = new File(cache, "nested");
        assertTrue(nested.mkdirs());
        write(new File(cache, "a.bin"), 100);
        write(new File(nested, "b.bin"), 250);
        File external = folder.newFolder("externalCache");
        write(new File(external, "c.bin"), 50);
        File keep = folder.newFolder("notCache");
        File keepFile = write(new File(keep, "work.jpg"), 400);

        long freed = CacheCleaner.clear(cache, external);

        assertEquals(400L, freed);
        assertEquals(0L, CacheCleaner.totalBytes(cache, external));
        assertTrue("缓存目录本身应保留", cache.isDirectory());
        assertTrue("外部缓存目录本身应保留", external.isDirectory());
        assertEquals(0, cache.listFiles().length);
        assertEquals(0, external.listFiles().length);
        assertTrue("不在缓存目录内的文件不受影响", keepFile.isFile());
        assertEquals(400L, keepFile.length());
    }

    @Test
    public void clearAndTotalHandleMissingOrNullDirectories() throws IOException {
        File missing = new File(folder.getRoot(), "missing");
        File plainFile = write(new File(folder.getRoot(), "plain.bin"), 64);

        assertEquals(0L, CacheCleaner.clear(missing));
        assertEquals(0L, CacheCleaner.clear((File) null));
        assertEquals(0L, CacheCleaner.clear(plainFile));
        assertTrue("传入普通文件时不应删除它", plainFile.isFile());
        assertFalse(missing.exists());
    }

    @Test
    public void clearOnEmptyDirectoryFreesNothing() throws IOException {
        File cache = folder.newFolder("cache");
        assertEquals(0L, CacheCleaner.clear(cache));
        assertTrue(cache.isDirectory());
    }

    private static File write(File file, int bytes) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) {
            assertTrue(parent.mkdirs());
        }
        try (FileOutputStream output = new FileOutputStream(file)) {
            output.write(new byte[bytes]);
        }
        return file;
    }
}