package com.douyin.extractor;

import java.io.File;

/**
 * Rules for the one-tap cache cleaner in Settings: how much space the app's
 * cache directories use and how to empty them without touching anything
 * outside them.
 *
 * The directories themselves are never removed (only their contents), so the
 * paths the system handed out stay valid for the next run. Deliberately free
 * of Android dependencies so it is covered by plain JVM unit tests.
 */
final class CacheCleaner {

    private CacheCleaner() {
    }

    /** Total size of everything below the given directories. */
    static long totalBytes(File... dirs) {
        if (dirs == null) {
            return 0L;
        }
        long total = 0L;
        for (File dir : dirs) {
            total += sizeOf(dir);
        }
        return total;
    }

    /** Size of one file, or of everything below one directory. */
    static long sizeOf(File file) {
        if (file == null || !file.exists()) {
            return 0L;
        }
        if (file.isFile()) {
            return file.length();
        }
        long total = 0L;
        File[] children = file.listFiles();
        if (children != null) {
            for (File child : children) {
                total += sizeOf(child);
            }
        }
        return total;
    }

    /**
     * Empties the given directories (their contents are removed, the
     * directories themselves stay) and returns how many bytes were freed.
     */
    static long clear(File... dirs) {
        if (dirs == null) {
            return 0L;
        }
        long freed = 0L;
        for (File dir : dirs) {
            freed += clearDir(dir);
        }
        return freed;
    }

    private static long clearDir(File dir) {
        if (dir == null || !dir.isDirectory()) {
            return 0L;
        }
        long freed = 0L;
        File[] children = dir.listFiles();
        if (children == null) {
            return 0L;
        }
        for (File child : children) {
            freed += deleteRecursively(child);
        }
        return freed;
    }

    private static long deleteRecursively(File file) {
        if (file == null) {
            return 0L;
        }
        if (file.isDirectory()) {
            long freed = clearDir(file);
            // Only removes the now-empty directory; a failed delete is ignored.
            //noinspection ResultOfMethodCallIgnored
            file.delete();
            return freed;
        }
        long size = file.length();
        return file.delete() ? size : 0L;
    }
}