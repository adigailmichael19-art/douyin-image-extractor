package com.douyin.extractor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 6.0 Android 下载队列模型（纯 Java，便于 JVM 单测）：重复链接检测、平台识别、
 * 顺序队列、账号分页展开后替换占位条目、状态与进度汇总。线程安全。
 */
final class TaskQueue {

    static final String STATUS_QUEUED = "queued";
    static final String STATUS_RUNNING = "running";
    static final String STATUS_PAUSED = "paused";
    static final String STATUS_COMPLETED = "completed";
    static final String STATUS_FAILED = "failed";
    static final String STATUS_CANCELLED = "cancelled";
    static final String STATUS_SKIPPED = "skipped";

    private static final Pattern DOUYIN_ID = Pattern.compile(
            "(?:/note/|/video/|/slides/|modal_id=|aweme_id=)([0-9]{10,})");
    private static final Pattern DOUYIN_USER = Pattern.compile(
            "(?:douyin\\.com/user/|iesdouyin\\.com/share/user/|sec_uid=)([^/?#&\\s]+)");
    private static final Pattern BILI_BV = Pattern.compile("(BV[0-9A-Za-z]{10})");
    private static final Pattern BILI_AV = Pattern.compile(
            "(?:/video/av|\\bav)(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern BILI_SPACE = Pattern.compile("space\\.bilibili\\.com/(\\d+)");

    static final class Entry {
        final String key;
        final String sourceLink;
        final String platform;
        final boolean account;
        String id = "";
        String kind = "";
        String title = "";
        String author = "";
        String status = STATUS_QUEUED;
        double progress = 0.0;
        String message = "";
        String error = "";

        Entry(String key, String sourceLink, String platform, boolean account) {
            this.key = key;
            this.sourceLink = sourceLink;
            this.platform = platform;
            this.account = account;
        }

        boolean terminal() {
            return STATUS_COMPLETED.equals(status) || STATUS_FAILED.equals(status)
                    || STATUS_CANCELLED.equals(status) || STATUS_SKIPPED.equals(status);
        }
    }

    private final Map<String, Entry> entries = new LinkedHashMap<>();

    static String detectPlatform(String text) {
        if (text == null) {
            return "";
        }
        String raw = text.trim();
        if (raw.isEmpty()) {
            return "";
        }
        String low = raw.toLowerCase(Locale.ROOT);
        if (low.startsWith("http://") || low.startsWith("https://")) {
            String detected = PlatformApp.detect(raw);
            return detected == null || detected.isEmpty() ? ContentItem.PLATFORM_GENERIC : detected;
        }
        String detected = PlatformApp.detect(raw);
        if (detected != null && !detected.isEmpty()) {
            return detected;
        }
        if (BilibiliAdapter.matches(low)) {
            return ContentItem.PLATFORM_BILIBILI;
        }
        if (low.contains("douyin.com") || low.contains("iesdouyin.com")) {
            return ContentItem.PLATFORM_DOUYIN;
        }
        return "";
    }

    static boolean isAccountLink(String text) {
        if (text == null) {
            return false;
        }
        String platform = detectPlatform(text);
        if (ContentItem.PLATFORM_BILIBILI.equals(platform)) {
            return BILI_SPACE.matcher(text).find();
        }
        if (ContentItem.PLATFORM_DOUYIN.equals(platform)) {
            // A content link may carry ?sec_uid=... as a tracking parameter; it
            // is a video/note link, never an account homepage.
            if (DOUYIN_ID.matcher(text).find() || text.contains("/note/")
                    || text.contains("/video/") || text.contains("/slides/")
                    || text.contains("modal_id=") || text.contains("aweme_id=")) {
                return false;
            }
            return DOUYIN_USER.matcher(text).find();
        }
        return false;
    }

    /** 规范化去重键：平台:id（账号为 platform:account:xxx），无法解析时退回平台+链接。 */
    static String canonicalKey(String link) {
        String raw = link == null ? "" : link.trim();
        String platform = detectPlatform(raw);
        if (ContentItem.PLATFORM_BILIBILI.equals(platform)) {
            Matcher space = BILI_SPACE.matcher(raw);
            if (space.find()) {
                return "bilibili:space:" + space.group(1);
            }
            Matcher bv = BILI_BV.matcher(raw);
            if (bv.find()) {
                return "bilibili:" + bv.group(1);
            }
            Matcher av = BILI_AV.matcher(raw);
            if (av.find()) {
                return "bilibili:av" + av.group(1);
            }
        }
        if (ContentItem.PLATFORM_XGIF.equals(platform)) {
            String tweetId = XGifAdapter.extractTweetId(raw);
            if (tweetId != null && !tweetId.isEmpty()) {
                return "xgif:" + tweetId;
            }
        }
        if (ContentItem.PLATFORM_YOUTUBE.equals(platform)) {
            String videoId = YouTubeAdapter.extractVideoId(raw);
            if (!videoId.isEmpty()) {
                return "youtube:" + videoId;
            }
        }
        if (ContentItem.PLATFORM_DOUYIN.equals(platform)) {
            Matcher user = DOUYIN_USER.matcher(raw);
            if (user.find() && !raw.contains("/note/") && !raw.contains("/video/")) {
                return "douyin:user:" + user.group(1);
            }
            Matcher id = DOUYIN_ID.matcher(raw);
            if (id.find()) {
                return "douyin:" + id.group(1);
            }
            if (user.find()) {
                return "douyin:user:" + user.group(1);
            }
        }
        return (platform.isEmpty() ? "unknown" : platform) + ":url:" + raw;
    }

    static String detectKindFromLink(String link) {
        if (link != null && (link.contains("/note/") || link.contains("/slides/"))) {
            return ContentItem.KIND_NOTE;
        }
        String platform = detectPlatform(link);
        if (ContentItem.PLATFORM_GENERIC.equals(platform)
                || "wechat".equals(platform) || "zhihu".equals(platform)
                || "toutiao".equals(platform)) {
            return ContentItem.KIND_TEXT;
        }
        return ContentItem.KIND_VIDEO;
    }

    synchronized void reset() {
        entries.clear();
    }

    synchronized Entry addLink(String rawLink, String platform) {
        String raw = rawLink == null ? "" : rawLink.trim();
        String key = canonicalKey(raw);
        if (entries.containsKey(key)) {
            return null;
        }
        String actualPlatform = platform == null || platform.isEmpty()
                ? detectPlatform(raw) : platform;
        Entry entry = new Entry(key, raw, actualPlatform, isAccountLink(raw));
        entry.id = key.startsWith("douyin:") || key.startsWith("bilibili:")
                || key.startsWith("xgif:") || key.startsWith("youtube:")
                ? key.substring(key.indexOf(':') + 1) : "";
        entry.kind = detectKindFromLink(raw);
        entry.title = raw;
        entries.put(key, entry);
        return entry;
    }

    /**
     * 把一个账号占位条目替换为分页收集到的作品条目；已存在的重复作品会跳过。
     * 返回新增的条目列表。
     */
    synchronized List<Entry> expandAccount(String accountKey, List<ContentItem> items) {
        List<Entry> added = new ArrayList<>();
        Entry account = entries.remove(accountKey);
        if (account == null) {
            return added;
        }
        for (ContentItem item : items) {
            if (item == null) {
                continue;
            }
            String key = item.dedupeKey();
            if (key.endsWith(":") && item.sourceUrl != null && !item.sourceUrl.isEmpty()) {
                key = item.platform + ":url:" + item.sourceUrl;
            }
            if (entries.containsKey(key)) {
                continue;
            }
            Entry entry = new Entry(key, item.sourceUrl, item.platform, false);
            entry.id = item.id;
            entry.kind = item.kind;
            entry.title = item.title;
            entry.author = item.author;
            entry.message = "等待下载";
            entries.put(key, entry);
            added.add(entry);
        }
        return added;
    }

    synchronized Entry get(String key) {
        return entries.get(key);
    }

    synchronized void update(String key, String status, double progress,
                             String message, String error) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return;
        }
        entry.status = status;
        entry.progress = Math.max(0.0, Math.min(1.0, progress));
        entry.message = message == null ? "" : message;
        entry.error = error == null ? "" : error;
    }

    synchronized void updateMeta(String key, String title, String author, String kind) {
        Entry entry = entries.get(key);
        if (entry == null) {
            return;
        }
        if (title != null && !title.isEmpty()) {
            entry.title = title;
        }
        if (author != null && !author.isEmpty()) {
            entry.author = author;
        }
        if (kind != null && !kind.isEmpty()) {
            entry.kind = kind;
        }
    }

    synchronized int clearTerminal() {
        int removed = 0;
        java.util.Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
        while (iterator.hasNext()) {
            Entry entry = iterator.next().getValue();
            if (entry.terminal()) {
                iterator.remove();
                removed++;
            }
        }
        return removed;
    }

    synchronized void markAllInFlight(String fromStatus, String toStatus, String message) {
        for (Entry entry : entries.values()) {
            if (entry.status.equals(fromStatus)) {
                entry.status = toStatus;
                entry.message = message;
            }
        }
    }

    synchronized List<Entry> snapshot() {
        List<Entry> copy = new ArrayList<>();
        for (Entry entry : entries.values()) {
            Entry clone = new Entry(entry.key, entry.sourceLink, entry.platform, entry.account);
            clone.id = entry.id;
            clone.kind = entry.kind;
            clone.title = entry.title;
            clone.author = entry.author;
            clone.status = entry.status;
            clone.progress = entry.progress;
            clone.message = entry.message;
            clone.error = entry.error;
            copy.add(clone);
        }
        return copy;
    }

    synchronized int size() {
        return entries.size();
    }

    synchronized int countByStatus(String status) {
        int count = 0;
        for (Entry entry : entries.values()) {
            if (entry.status.equals(status)) {
                count++;
            }
        }
        return count;
    }

    synchronized boolean allTerminal() {
        for (Entry entry : entries.values()) {
            if (!entry.terminal()) {
                return false;
            }
        }
        return true;
    }
}
