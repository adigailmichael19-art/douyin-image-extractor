package com.douyin.extractor;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * File rules of the in-app gallery: which files count as media, and how
 * deletion stays inside the gallery root.
 *
 * Deliberately free of Android dependencies so the rules are covered by plain
 * JVM unit tests; the controller only wires them to the UI.
 */
final class GalleryFileOps {

    private GalleryFileOps() {
    }

    static boolean isImage(String name) {
        String lower = lower(name);
        return lower.endsWith(".jpg") || lower.endsWith(".jpeg")
                || lower.endsWith(".png") || lower.endsWith(".webp");
    }

    static boolean isVideo(String name) {
        String lower = lower(name);
        return lower.endsWith(".mp4") || lower.endsWith(".mov")
                || lower.endsWith(".m4v") || lower.endsWith(".webm");
    }

    static boolean isMedia(String name) {
        return isImage(name) || isVideo(name);
    }

    /** Images of one work directory, sorted by file name. */
    static List<File> listImages(File dir) {
        return list(dir, true, false);
    }

    /** Videos of one work directory, sorted by file name. */
    static List<File> listVideos(File dir) {
        return list(dir, false, true);
    }

    /** Every media file of one work directory: images first, then videos. */
    static List<File> listMedia(File dir) {
        List<File> media = new ArrayList<>(listImages(dir));
        media.addAll(listVideos(dir));
        return media;
    }

    private static List<File> list(File dir, boolean images, boolean videos) {
        List<File> files = new ArrayList<>();
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) {
            return files;
        }
        for (File child : children) {
            if (!child.isFile()) {
                continue;
            }
            String name = child.getName();
            if ((images && isImage(name)) || (videos && isVideo(name))) {
                files.add(child);
            }
        }
        Collections.sort(files, (a, b) -> a.getName().compareTo(b.getName()));
        return files;
    }

    /** True when {@code candidate} is {@code root} itself or lives under it. */
    static boolean isInside(File root, File candidate) {
        if (root == null || candidate == null) {
            return false;
        }
        try {
            String rootPath = root.getCanonicalPath();
            String candidatePath = candidate.getCanonicalPath();
            return candidatePath.equals(rootPath)
                    || candidatePath.startsWith(rootPath + File.separator);
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * Deletes the given files that live inside {@code root}; files outside it
     * and the root itself are left untouched. Returns the number of deleted
     * files.
     */
    static int deleteFiles(File root, List<File> files) {
        if (files == null) {
            return 0;
        }
        int deleted = 0;
        for (File file : files) {
            if (file == null || !file.isFile() || !isInside(root, file) || isRoot(root, file)) {
                continue;
            }
            if (file.delete()) {
                deleted++;
            }
        }
        return deleted;
    }

    /**
     * Recursively deletes one directory that lives inside {@code root}. The
     * root itself, paths outside it and plain files are refused. Returns the
     * number of deleted entries (files plus directories).
     */
    static int deleteTree(File root, File dir) {
        if (dir == null || !dir.isDirectory() || !isInside(root, dir) || isRoot(root, dir)) {
            return 0;
        }
        int deleted = 0;
        File[] children = dir.listFiles();
        if (children != null) {
            for (File child : children) {
                if (child.isDirectory()) {
                    deleted += deleteTree(root, child);
                } else if (child.delete()) {
                    deleted++;
                }
            }
        }
        if (dir.delete()) {
            deleted++;
        }
        return deleted;
    }

    /** Total size in bytes of a file, or of everything below a directory. */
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

    private static boolean isRoot(File root, File candidate) {
        try {
            return root != null && candidate != null
                    && root.getCanonicalPath().equals(candidate.getCanonicalPath());
        } catch (IOException e) {
            return false;
        }
    }

    private static String lower(String name) {
        return name == null ? "" : name.toLowerCase(Locale.ROOT);
    }
}
