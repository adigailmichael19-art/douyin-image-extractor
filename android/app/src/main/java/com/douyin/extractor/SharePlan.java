package com.douyin.extractor;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure-Java description of one share action: which local files / content URIs
 * are forwarded, their MIME types and summary counts. No Android classes so
 * the classification and MIME selection rules are covered by JVM unit tests.
 */
final class SharePlan {

    enum Kind { IMAGE, VIDEO, PDF, OTHER }

    static final class Item {
        final File file;
        final String uriString;
        final String name;
        final long size;
        final Kind kind;
        final String mime;

        private Item(File file, String uriString, String name, long size,
                     Kind kind, String mime) {
            this.file = file;
            this.uriString = uriString;
            this.name = name;
            this.size = Math.max(0L, size);
            this.kind = kind;
            this.mime = mime;
        }

        /** Returns null when the path does not point to a regular file. */
        static Item fromFile(File file) {
            if (file == null || !file.isFile()) {
                return null;
            }
            String name = file.getName();
            return new Item(file, null, name, file.length(), kindForName(name),
                    mimeForName(name));
        }

        /** For MediaStore / other content:// URIs that are already shareable. */
        static Item fromUri(String name, long size, String uriString) {
            if (uriString == null || uriString.trim().isEmpty()) {
                return null;
            }
            String safeName = name == null ? "" : name;
            return new Item(null, uriString, safeName, size, kindForName(safeName),
                    mimeForName(safeName));
        }
    }

    private final List<Item> items;
    private final String mimeType;
    private final String[] mimeTypes;

    private SharePlan(List<Item> items) {
        this.items = Collections.unmodifiableList(new ArrayList<>(items));
        this.mimeType = computeMimeType(this.items);
        Set<String> distinct = new LinkedHashSet<>();
        for (Item item : this.items) {
            distinct.add(item.mime);
        }
        this.mimeTypes = distinct.toArray(new String[0]);
    }

    static SharePlan fromFiles(List<File> files) {
        List<Item> out = new ArrayList<>();
        if (files != null) {
            for (File file : files) {
                Item item = Item.fromFile(file);
                if (item != null) {
                    out.add(item);
                }
            }
        }
        return new SharePlan(out);
    }

    static SharePlan of(List<Item> rawItems) {
        List<Item> out = new ArrayList<>();
        if (rawItems != null) {
            for (Item item : rawItems) {
                if (item != null) {
                    out.add(item);
                }
            }
        }
        return new SharePlan(out);
    }

    boolean isEmpty() {
        return items.isEmpty();
    }

    int count() {
        return items.size();
    }

    List<Item> items() {
        return items;
    }

    long totalBytes() {
        long total = 0;
        for (Item item : items) {
            total += item.size;
        }
        return total;
    }

    int imageCount() {
        return countKind(Kind.IMAGE);
    }

    int videoCount() {
        return countKind(Kind.VIDEO);
    }

    int pdfCount() {
        return countKind(Kind.PDF);
    }

    private int countKind(Kind kind) {
        int count = 0;
        for (Item item : items) {
            if (item.kind == kind) {
                count++;
            }
        }
        return count;
    }

    boolean allImages() {
        return !items.isEmpty() && imageCount() == items.size();
    }

    boolean allVideos() {
        return !items.isEmpty() && videoCount() == items.size();
    }

    boolean allPdfs() {
        return !items.isEmpty() && pdfCount() == items.size();
    }

    boolean hasPdf() {
        return pdfCount() > 0;
    }

    /** MIME type put on the share intent. */
    String mimeType() {
        return mimeType;
    }

    /** Distinct concrete MIME types for Intent.EXTRA_MIME_TYPES. */
    String[] mimeTypes() {
        return mimeTypes.clone();
    }

    private static String computeMimeType(List<Item> items) {
        if (items.isEmpty()) {
            return "*/*";
        }
        if (items.size() == 1) {
            return items.get(0).mime;
        }
        boolean allImages = true;
        boolean allVideos = true;
        boolean allPdf = true;
        for (Item item : items) {
            allImages &= item.kind == Kind.IMAGE;
            allVideos &= item.kind == Kind.VIDEO;
            allPdf &= item.kind == Kind.PDF;
        }
        if (allImages) {
            return "image/*";
        }
        if (allVideos) {
            return "video/*";
        }
        if (allPdf) {
            return "application/pdf";
        }
        return "*/*";
    }

    static Kind kindForName(String name) {
        String mime = mimeForName(name);
        if (mime.startsWith("image/")) {
            return Kind.IMAGE;
        }
        if (mime.startsWith("video/")) {
            return Kind.VIDEO;
        }
        if ("application/pdf".equals(mime)) {
            return Kind.PDF;
        }
        return Kind.OTHER;
    }

    static String mimeForName(String name) {
        String ext = extensionOf(name);
        switch (ext) {
            case "jpg":
            case "jpeg":
                return "image/jpeg";
            case "png":
                return "image/png";
            case "webp":
                return "image/webp";
            case "gif":
                return "image/gif";
            case "bmp":
                return "image/bmp";
            case "heic":
            case "heif":
                return "image/heic";
            case "mp4":
            case "m4v":
                return "video/mp4";
            case "mov":
                return "video/quicktime";
            case "mkv":
                return "video/x-matroska";
            case "webm":
                return "video/webm";
            case "3gp":
                return "video/3gpp";
            case "pdf":
                return "application/pdf";
            default:
                return "application/octet-stream";
        }
    }

    private static String extensionOf(String name) {
        if (name == null) {
            return "";
        }
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        String base = slash >= 0 ? name.substring(slash + 1) : name;
        int dot = base.lastIndexOf('.');
        if (dot < 0 || dot == base.length() - 1) {
            return "";
        }
        return base.substring(dot + 1).toLowerCase(Locale.ROOT);
    }
}
