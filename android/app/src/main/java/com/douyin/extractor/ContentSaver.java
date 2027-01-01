package com.douyin.extractor;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 6.0 统一内容保存：B 站视频 / 音频与账号批量条目的统一保存路径。
 * 抖音单作品仍由 Extractor 保存以保持既有自动 PDF / 好友相册等行为；账号批量中的
 * 抖音图文条目走这里的统一模型（保留原图序号的选择性下载）。
 */
final class ContentSaver {

    private static final long MIN_MEDIA_BYTES = 1024L;

    static final class SaveResult {
        File saveDir;
        File textFile;
        final List<File> videoFiles = Collections.synchronizedList(new ArrayList<>());
        final List<File> audioFiles = Collections.synchronizedList(new ArrayList<>());
        final List<File> imageFiles = Collections.synchronizedList(new ArrayList<>());
        final List<File> gifFiles = Collections.synchronizedList(new ArrayList<>());
        int ok;
        int total;
        String error = "";

        SaveResult(File saveDir, int ok, int total) {
            this.saveDir = saveDir;
            this.ok = ok;
            this.total = total;
        }
    }

    private ContentSaver() {
    }

    static SaveResult save(ContentItem item, File root, Extractor.Logger logger,
                           boolean wantImages, boolean wantVideo, boolean wantAudio,
                           int[] selectedImageIndices, int concurrency,
                           ResumableDownloader.Gate gate) throws InterruptedException {
        SaveResult result = new SaveResult(null, 0, 0);
        String dirName = Extractor.safeName(
                item.title == null || item.title.isEmpty()
                        ? item.platform + "_" + item.id : item.title, 50)
                + "_" + item.id;
        File dir = new File(root, dirName);
        if (!dir.exists() && !dir.mkdirs()) {
            result.error = "无法创建保存目录";
            return result;
        }
        result.saveDir = dir;
        try {
            writeMetadata(dir, item);
        } catch (IOException e) {
            logger.log("[警告] 写入 info.json 失败: " + e.getMessage());
        }
        try {
            File txt = new File(dir, "content.txt");
            writeText(txt, DocumentFormatter.formatContent(item));
            result.textFile = txt;
        } catch (IOException e) {
            logger.log("[警告] 写入 content.txt 失败: " + e.getMessage());
        }
        // 除抖音移动页外，其余公开网页 / 平台统一使用桌面 UA 获取完整页面与媒体。
        boolean desktopUa = !ContentItem.PLATFORM_DOUYIN.equals(item.platform);
        String ua = desktopUa
                ? "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36"
                : "Mozilla/5.0 (iPhone; CPU iPhone OS 16_6 like Mac OS X) "
                + "AppleWebKit/605.1.15 Mobile/15E148 Safari/604.1";
        Map<String, String> headers = new LinkedHashMap<>();
        if (item.extra != null) {
            String referer = item.extra.optString("download_referer", "");
            if (!referer.isEmpty()) {
                headers.put("Referer", referer);
            }
        }
        List<Runnable> tasks = new ArrayList<>();
        if (ContentItem.KIND_NOTE.equals(item.kind) && wantImages
                && item.imageCandidates != null && !item.imageCandidates.isEmpty()) {
            int[] indices = Extractor.resolveSelectedIndices(
                    item.imageCandidates.size(), selectedImageIndices);
            for (int sourceIndex : indices) {
                if (sourceIndex < 0 || sourceIndex >= item.imageCandidates.size()) {
                    continue;
                }
                List<String> candidates = item.imageCandidates.get(sourceIndex);
                if (candidates == null || candidates.isEmpty()) {
                    continue;
                }
                result.total++;
                final int displayIndex = sourceIndex + 1;
                final String ext = extensionFor(candidates.get(0), ".jpg");
                final File target = new File(dir,
                        String.format(Locale.ROOT, "%03d%s", displayIndex, ext));
                tasks.add(() -> {
                    ResumableDownloader.Result res = ResumableDownloader.download(
                            candidates, target, headers, ua, null, gate, 1,
                            MIN_MEDIA_BYTES, 256L * 1024L, true);
                    if (res.ok) {
                        result.imageFiles.add(target);
                    } else if (!isStopped(gate)) {
                        logger.log("  图片 " + target.getName() + " 下载失败: " + res.error);
                    }
                });
            }
        }
        if (wantVideo && item.videoUrls != null && !item.videoUrls.isEmpty()) {
            result.total++;
            final File target = new File(dir, "video.mp4");
            tasks.add(() -> {
                ResumableDownloader.Result res = ResumableDownloader.download(
                        item.videoUrls, target, headers, ua, null, gate, 2,
                        MIN_MEDIA_BYTES, 512L * 1024L, true);
                if (res.ok) {
                    result.videoFiles.add(target);
                } else if (!isStopped(gate)) {
                    logger.log("  视频下载失败: " + res.error);
                }
            });
        }
        if (wantAudio && item.audioUrls != null && !item.audioUrls.isEmpty()) {
            result.total++;
            String ext = ".mp3";
            if (ContentItem.PLATFORM_BILIBILI.equals(item.platform)) {
                ext = ".m4a";
            } else {
                for (String url : item.audioUrls) {
                    if (url.toLowerCase(Locale.ROOT).contains(".m4a")) {
                        ext = ".m4a";
                        break;
                    }
                }
            }
            final File target = new File(dir, "music" + ext);
            tasks.add(() -> {
                ResumableDownloader.Result res = ResumableDownloader.download(
                        item.audioUrls, target, headers, ua, null, gate, 2,
                        MIN_MEDIA_BYTES, 512L * 1024L, true);
                if (res.ok) {
                    result.audioFiles.add(target);
                } else if (!isStopped(gate)) {
                    logger.log("  原声下载失败: " + res.error);
                }
            });
        }
        if (result.total == 0) {
            if (item.extra != null && !item.extra.optString("stream_error", "").isEmpty()) {
                result.error = "未获取到公开视频流: " + item.extra.optString("stream_error", "");
            } else if (ContentItem.KIND_TEXT.equals(item.kind)
                    || (result.textFile != null
                    && !ContentItem.PLATFORM_DOUYIN.equals(item.platform)
                    && !ContentItem.PLATFORM_BILIBILI.equals(item.platform))) {
                result.error = "";
            } else if (wantImages || wantVideo || wantAudio) {
                result.error = "没有可下载的媒体";
            }
            return result;
        }
        ExecutorService pool = Executors.newFixedThreadPool(
                Math.max(1, Math.min(concurrency, tasks.size())));
        try {
            List<Future<?>> futures = new ArrayList<>();
            for (Runnable task : tasks) {
                futures.add(pool.submit(task));
            }
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    pool.shutdownNow();
                    throw e;
                } catch (ExecutionException e) {
                    Throwable cause = e.getCause();
                    logger.log("  媒体下载异常: " + (cause == null
                            ? e.getClass().getSimpleName() : cause.toString()));
                }
            }
        } finally {
            pool.shutdownNow();
        }
        if (isStopped(gate)) {
            throw new InterruptedException("任务已停止");
        }
        // 1.02 XGIF：animated_gif 的原始 MP4 下载完成后抽帧生成 GIF89a。
        if (wantVideo && item.extra != null && item.extra.optBoolean("xgif_animated_gif", false)
                && !result.videoFiles.isEmpty() && !isStopped(gate)) {
            File gif = new File(dir, "animation.gif");
            VideoToGif.Result converted = VideoToGif.convert(
                    result.videoFiles.get(0), gif, 320, 80, 90);
            if (converted.ok) {
                result.gifFiles.add(converted.file);
                logger.log("  XGIF 动图已转换: animation.gif（" + converted.frames + " 帧）");
            } else {
                logger.log("  XGIF GIF 转换失败（已保留原始 MP4）: " + converted.error);
            }
        }
        result.ok = result.imageFiles.size() + result.videoFiles.size()
                + result.audioFiles.size() + result.gifFiles.size();
        if (result.ok == 0) {
            result.error = result.error.isEmpty() ? "全部媒体下载失败" : result.error;
        }
        return result;
    }

    private static boolean isStopped(ResumableDownloader.Gate gate) {
        return (gate != null && gate.isStopped()) || Thread.currentThread().isInterrupted();
    }

    private static String extensionFor(String url, String fallback) {
        String low = url == null ? "" : url.toLowerCase(Locale.ROOT);
        int query = low.indexOf('?');
        if (query >= 0) {
            low = low.substring(0, query);
        }
        for (String ext : new String[]{".jpg", ".jpeg", ".png", ".webp", ".gif", ".heic"}) {
            if (low.endsWith(ext)) {
                return ".jpeg".equals(ext) ? ".jpg" : ext;
            }
        }
        return fallback;
    }

    private static void writeMetadata(File dir, ContentItem item) throws IOException {
        JSONObject meta = item.toJson();
        try {
            meta.put("aweme_id", ContentItem.PLATFORM_DOUYIN.equals(item.platform)
                    ? item.id : "");
            meta.put("type", item.kind);
            meta.put("desc", item.title);
            meta.put("saved_at", System.currentTimeMillis());
        } catch (JSONException ignored) {
            // best-effort compatibility fields
        }
        writeText(new File(dir, "info.json"), meta.toString());
        String newline = String.valueOf((char) 10);
        writeText(new File(dir, "caption.txt"),
                "平台: " + item.platform + newline
                        + "作者: " + item.author + newline
                        + "标题: " + item.title + newline
                        + "链接: " + item.sourceUrl + newline);
    }

    private static void writeText(File file, String content) throws IOException {
        OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(file), StandardCharsets.UTF_8);
        try {
            writer.write(content);
        } finally {
            writer.close();
        }
    }
}
