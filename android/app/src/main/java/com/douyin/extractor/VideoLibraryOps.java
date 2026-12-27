package com.douyin.extractor;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Rules of the in-app video library (视频库): which downloaded files count as
 * videos, how they are ordered, where titles come from and how durations are
 * shown.
 *
 * Deliberately free of Android dependencies so the rules are covered by plain
 * JVM unit tests; the controller only wires them to the UI and to playback.
 */
final class VideoLibraryOps {

    private VideoLibraryOps() {
    }

    /** Only MP4 files belong to the video library. */
    static boolean isMp4(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).endsWith(".mp4");
    }

    /** MP4 files directly inside one folder, sorted by file name. */
    static List<File> listMp4(File dir) {
        List<File> out = new ArrayList<>();
        File[] children = dir == null ? null : dir.listFiles();
        if (children == null) {
            return out;
        }
        for (File child : children) {
            if (child.isFile() && isMp4(child.getName())) {
                out.add(child);
            }
        }
        Collections.sort(out, (a, b) -> safe(a.getName()).compareTo(safe(b.getName())));
        return out;
    }

    /**
     * Every MP4 the app downloaded into its gallery folder: one entry per file
     * inside a work folder (plain files at the root are not part of any work).
     * Newest first, then by name.
     */
    static List<File> scanDownloaded(File galleryRoot) {
        List<File> out = new ArrayList<>();
        File[] works = galleryRoot == null ? null : galleryRoot.listFiles();
        if (works == null) {
            return out;
        }
        for (File work : works) {
            if (work.isDirectory()) {
                out.addAll(listMp4(work));
            }
        }
        Collections.sort(out, (a, b) -> compare(a.lastModified(), a.getName(),
                b.lastModified(), b.getName()));
        return out;
    }

    /** Newer first; files saved in the same second fall back to their name. */
    static int compare(long modifiedA, String nameA, long modifiedB, String nameB) {
        if (modifiedA != modifiedB) {
            return Long.compare(modifiedB, modifiedA);
        }
        return safe(nameA).compareTo(safe(nameB));
    }

    /** "0:15", "1:02:03"; empty when the duration is unknown (negative). */
    static String formatDuration(long millis) {
        if (millis < 0) {
            return "";
        }
        long totalSeconds = millis / 1000L;
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    /** Work title: desc from info.json, falling back to the folder name. */
    static String workTitle(File workDir) {
        String desc = infoField(workDir, "desc");
        if (!desc.isEmpty()) {
            return desc;
        }
        return workDir == null ? "" : workDir.getName();
    }

    /** Author from info.json, or an empty string when it is missing. */
    static String workAuthor(File workDir) {
        return infoField(workDir, "author");
    }

    private static String infoField(File workDir, String key) {
        if (workDir == null) {
            return "";
        }
        File info = new File(workDir, "info.json");
        if (!info.isFile()) {
            return "";
        }
        try (InputStream input = new FileInputStream(info)) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int read;
            while ((read = input.read(chunk)) != -1) {
                buffer.write(chunk, 0, read);
            }
            JSONObject json = new JSONObject(new String(buffer.toByteArray(), StandardCharsets.UTF_8));
            return json.optString(key, "").trim();
        } catch (Exception e) {
            return "";
        }
    }

    private static String safe(String name) {
        return name == null ? "" : name;
    }
}