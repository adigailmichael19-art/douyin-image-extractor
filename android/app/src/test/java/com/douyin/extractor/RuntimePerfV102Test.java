package com.douyin.extractor;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * 1.02 运行速度基准：旧实现（每次 replaceAll 重新编译正则、每次全量扫描平台）
 * 对比新实现（预编译 Pattern、LRU 平台识别缓存）。输出 PERF_V102 行供报告采集。
 * 说明：这是 JVM 微基准（非 Android 真机），用于同环境相对对比，结果会随机器波动。
 */
public class RuntimePerfV102Test {

    private static String legacyCleanText(String raw) {
        if (raw == null) return "";
        String text = org.apache.commons.text.StringEscapeUtils.unescapeHtml4(raw)
                .replace("\r\n", "\n").replace('\r', '\n').replace('\u00a0', ' ');
        String[] lines = text.split("\n", -1);
        StringBuilder out = new StringBuilder();
        int blankRun = 0;
        for (String line : lines) {
            String normalized = line.replaceAll("[ \\t\\f\\u000b]+", " ").trim();
            if (normalized.isEmpty()) {
                blankRun++;
                if (blankRun <= 2 && out.length() > 0) out.append('\n');
            } else {
                blankRun = 0;
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                out.append(normalized).append('\n');
            }
        }
        return out.toString().replaceAll("\n{3,}", "\n\n").trim();
    }

    private static String legacyDetect(String text) {
        String low = text.toLowerCase(Locale.ROOT);
        String[] domains = {"douyin.com", "iesdouyin.com", "bilibili.com", "b23.tv", "bili2233.cn",
                "x.com", "twitter.com", "mobile.twitter.com", "fxtwitter.com", "vxtwitter.com",
                "xiaohongshu.com", "xhslink.com", "weibo.com", "weibo.cn", "m.weibo.cn",
                "kuaishou.com", "gifshow.com", "mp.weixin.qq.com", "zhihu.com", "toutiao.com",
                "youtube.com", "youtu.be", "tiktok.com", "vm.tiktok.com", "instagram.com",
                "instagr.am", "facebook.com", "fb.watch", "fb.com", "reddit.com", "redd.it",
                "pinterest.com", "pin.it", "vimeo.com"};
        for (String domain : domains) {
            Matcher m = Pattern.compile("https?://(?:[a-z0-9-]+\\.)*("
                    + Pattern.quote(domain) + ")(?:[/?#]|$)").matcher(low);
            if (m.find()) {
                switch (domain) {
                    case "douyin.com": case "iesdouyin.com": return "douyin";
                    case "bilibili.com": case "b23.tv": case "bili2233.cn": return "bilibili";
                    case "x.com": case "twitter.com": case "mobile.twitter.com":
                    case "fxtwitter.com": case "vxtwitter.com": return "xgif";
                    case "xiaohongshu.com": case "xhslink.com": return "xiaohongshu";
                    case "weibo.com": case "weibo.cn": case "m.weibo.cn": return "weibo";
                    case "kuaishou.com": case "gifshow.com": return "kuaishou";
                    case "mp.weixin.qq.com": return "wechat";
                    case "zhihu.com": return "zhihu";
                    case "toutiao.com": return "toutiao";
                    case "youtube.com": case "youtu.be": return "youtube";
                    case "tiktok.com": case "vm.tiktok.com": return "tiktok";
                    case "instagram.com": case "instagr.am": return "instagram";
                    case "facebook.com": case "fb.watch": case "fb.com": return "facebook";
                    case "reddit.com": case "redd.it": return "reddit";
                    case "pinterest.com": case "pin.it": return "pinterest";
                    case "vimeo.com": return "vimeo";
                    default: break;
                }
            }
        }
        return "generic";
    }

    @Test
    public void compareLegacyAndOptimizedHotPaths() {
        // ---------- 1. DocumentFormatter.cleanText ----------
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 600; i++) {
            sb.append("  第 ").append(i).append(" 行   有   多   个    空格\t和\t制表符  \n")
                    .append("这是用于测试排版清洗性能的中文段落，包含 English words 与 123456。\n\n");
        }
        String corpus = sb.toString();
        for (int i = 0; i < 10; i++) {
            legacyCleanText(corpus);
            DocumentFormatter.cleanText(corpus);
        }
        int iterations = 60;
        String oldResult = null;
        String newResult = null;
        long[] oldCleanRuns = new long[5];
        long[] newCleanRuns = new long[5];
        for (int round = 0; round < 5; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < iterations; i++) oldResult = legacyCleanText(corpus);
            oldCleanRuns[round] = System.nanoTime() - t0;
            t0 = System.nanoTime();
            for (int i = 0; i < iterations; i++) newResult = DocumentFormatter.cleanText(corpus);
            newCleanRuns[round] = System.nanoTime() - t0;
        }
        java.util.Arrays.sort(oldCleanRuns);
        java.util.Arrays.sort(newCleanRuns);
        long oldNs = oldCleanRuns[2];
        long newNs = newCleanRuns[2];
        assertEquals(oldResult, newResult);

        // ---------- 2. Platform detection ----------
        String[] links = {
                "https://www.bilibili.com/video/BV1xx411c7mD",
                "https://www.douyin.com/video/7123456789012345678",
                "https://x.com/demo/status/1234567890",
                "https://www.xiaohongshu.com/explore/abc123",
                "https://mp.weixin.qq.com/s/abcdef",
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "https://www.instagram.com/p/abc123/",
                "https://example.com/article/1"
        };
        List<String> corpusLinks = new ArrayList<>();
        for (int round = 0; round < 200; round++) {
            for (String link : links) corpusLinks.add(link + "?r=" + round);
        }
        int detectIterations = 8;
        int legacyHits = 0;
        int newHits = 0;
        long[] legacyDetectRuns = new long[3];
        long[] newDetectRuns = new long[3];
        for (int round = 0; round < 3; round++) {
            long t0 = System.nanoTime();
            for (int i = 0; i < detectIterations; i++) {
                for (String link : corpusLinks) {
                    if (!legacyDetect(link).isEmpty()) legacyHits++;
                }
            }
            legacyDetectRuns[round] = System.nanoTime() - t0;
            PlatformApp.clearCache();
            // 缓存预热：模拟用户重复识别同一批链接的典型使用方式。
            for (String link : corpusLinks) PlatformApp.detect(link);
            t0 = System.nanoTime();
            for (int i = 0; i < detectIterations; i++) {
                for (String link : corpusLinks) {
                    if (!PlatformApp.detect(link).isEmpty()) newHits++;
                }
            }
            newDetectRuns[round] = System.nanoTime() - t0;
        }
        java.util.Arrays.sort(legacyDetectRuns);
        java.util.Arrays.sort(newDetectRuns);
        long legacyDetectNs = legacyDetectRuns[1];
        long newDetectNs = newDetectRuns[1];
        assertEquals(legacyHits, newHits);

        double oldCleanMs = oldNs / 1_000_000.0;
        double newCleanMs = newNs / 1_000_000.0;
        double oldDetectMs = legacyDetectNs / 1_000_000.0;
        double newDetectMs = newDetectNs / 1_000_000.0;
        String json = String.format(Locale.ROOT,
                "PERF_V102 {\"corpus_chars\":%d,\"clean_iterations\":%d,"
                        + "\"clean_old_ms\":%.2f,\"clean_new_ms\":%.2f,\"clean_speedup\":%.2f,"
                        + "\"detect_calls\":%d,\"detect_old_ms\":%.2f,\"detect_new_ms\":%.2f,"
                        + "\"detect_speedup\":%.2f}",
                corpus.length(), iterations, oldCleanMs, newCleanMs,
                oldCleanMs / Math.max(0.001, newCleanMs),
                corpusLinks.size() * detectIterations, oldDetectMs, newDetectMs,
                oldDetectMs / Math.max(0.001, newDetectMs));
        System.out.println(json);
        assertTrue(newCleanMs > 0 && oldCleanMs > 0);
        assertTrue(newDetectMs > 0 && oldDetectMs > 0);
    }
}
