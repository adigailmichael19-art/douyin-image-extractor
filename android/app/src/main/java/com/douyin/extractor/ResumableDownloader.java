package com.douyin.extractor;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 6.0 可恢复下载器：探测 Range 支持 → 分段或流式下载；.part 临时文件；
 * 暂停时保留断点并在继续后按 Range 续传；失败重试、候选切换与大小校验。
 */
final class ResumableDownloader {

    interface Listener {
        void onProgress(long downloaded, long total);
    }

    interface Gate {
        boolean isStopped();

        boolean isPaused();
    }

    static final class Result {
        boolean ok;
        long bytes;
        boolean rangeSupported;
        long resumedFrom;
        int requestCount;
        String error = "";
    }

    private static final class RangeInfo {
        final boolean supported;
        final long total;
        final int status;
        final boolean retryable;

        RangeInfo(boolean supported, long total, int status, boolean retryable) {
            this.supported = supported;
            this.total = total;
            this.status = status;
            this.retryable = retryable;
        }
    }

    private ResumableDownloader() {
    }

    static Result download(List<String> candidates, File target, Map<String, String> headers,
                           String userAgent, Listener listener, Gate gate,
                           int retries, long minSize, long chunkSize) {
        return download(candidates, target, headers, userAgent, listener, gate, retries,
                minSize, chunkSize, false);
    }

    /**
     * 1.061：expectMedia=true 时在落盘前校验响应 payload，拒绝被当作图片/视频/音频保存的
     * HTML/XML/JSON 错误页或纯文本风控页；旧签名保持 false 以兼容已有核心调用。
     */
    static Result download(List<String> candidates, File target, Map<String, String> headers,
                           String userAgent, Listener listener, Gate gate,
                           int retries, long minSize, long chunkSize, boolean expectMedia) {
        Result result = new Result();
        if (candidates == null || candidates.isEmpty()) {
            result.error = "没有可用地址";
            return result;
        }
        File part = new File(target.getParentFile(), target.getName() + ".part");
        if (target.getParentFile() != null) {
            target.getParentFile().mkdirs();
        }
        int attempts = Math.max(1, retries + 1);
        String lastError = "下载失败";
        for (String url : candidates) {
            if (isStopped(gate)) {
                result.error = "任务已停止";
                return result;
            }
            String candidateError = lastError;
            Map<String, String> activeHeaders = headers;
            for (int attempt = 1; attempt <= attempts; attempt++) {
                if (!waitWhilePausedSafe(gate)) {
                    result.error = "任务已停止";
                    return result;
                }
                try {
                    RangeInfo info = probe(url, activeHeaders, userAgent);
                    result.requestCount++;
                    // 部分公开 CDN（如 X 的 pbs.twimg.com / video.twimg.com）带错 Referer 会返回 403；
                    // 仅在首次探测 403 且请求带 Referer 时，去掉 Referer 再探测一次，不绕过任何鉴权或访问控制。
                    if (!info.supported && info.status == HttpURLConnection.HTTP_FORBIDDEN
                            && activeHeaders != null && activeHeaders.containsKey("Referer")) {
                        Map<String, String> withoutReferer = new LinkedHashMap<>(activeHeaders);
                        withoutReferer.remove("Referer");
                        RangeInfo retry = probe(url, withoutReferer, userAgent);
                        result.requestCount++;
                        if (retry.supported || retry.status == HttpURLConnection.HTTP_OK) {
                            info = retry;
                            activeHeaders = withoutReferer;
                        }
                    }
                    if (!info.supported && info.status >= 400 && info.status != 416) {
                        candidateError = "HTTP " + info.status;
                        if (!info.retryable) {
                            break;
                        }
                        sleepBackoff(attempt, gate);
                        continue;
                    }
                    long total = info.total;
                    long resumedFrom = part.exists() ? part.length() : 0L;
                    if (info.supported && total > 0 && resumedFrom > total) {
                        // 旧断点比目标还大，丢弃重下。
                        //noinspection ResultOfMethodCallIgnored
                        part.delete();
                        resumedFrom = 0L;
                    }
                    if (info.supported && total > 0) {
                        boolean ok = downloadRanged(url, part, activeHeaders, userAgent,
                                listener, gate, total, chunkSize);
                        result.requestCount++;
                        if (!ok) {
                            candidateError = isStopped(gate) ? "任务已停止" : "分段下载失败";
                            if (isStopped(gate)) {
                                result.error = candidateError;
                                return result;
                            }
                            sleepBackoff(attempt, gate);
                            continue;
                        }
                        if (!finish(part, target, minSize, result, expectMedia)) {
                            candidateError = result.error;
                            break;
                        }
                        result.ok = true;
                        result.bytes = target.length();
                        result.rangeSupported = true;
                        result.resumedFrom = resumedFrom;
                        result.error = "";
                        if (listener != null) {
                            listener.onProgress(result.bytes, Math.max(total, result.bytes));
                        }
                        return result;
                    }
                    // 不支持 Range：流式下载（暂停 / 中断后只能重新开始）。
                    boolean ok = downloadStream(url, part, activeHeaders, userAgent,
                            listener, gate, total);
                    result.requestCount++;
                    if (!ok) {
                        candidateError = isStopped(gate) ? "任务已停止" : "流式下载失败";
                        if (isStopped(gate)) {
                            result.error = candidateError;
                            return result;
                        }
                        sleepBackoff(attempt, gate);
                        continue;
                    }
                    if (!finish(part, target, minSize, result, expectMedia)) {
                        candidateError = result.error;
                        break;
                    }
                    result.ok = true;
                    result.bytes = target.length();
                    result.rangeSupported = false;
                    result.resumedFrom = 0L;
                    result.error = "";
                    if (listener != null) {
                        listener.onProgress(result.bytes, Math.max(total, result.bytes));
                    }
                    return result;
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    result.error = "任务已停止";
                    return result;
                } catch (IOException | RuntimeException e) {
                    candidateError = e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage();
                    if (isStopped(gate)) {
                        result.error = "任务已停止";
                        return result;
                    }
                    if (!part.exists()) {
                        // 非续传路径失败后不保留损坏片段。
                    }
                    sleepBackoff(attempt, gate);
                }
            }
            lastError = candidateError;
            if (isStopped(gate)) {
                result.error = "任务已停止";
                return result;
            }
            // 当前候选无法完成，尝试下一个候选（保留已有 .part，若新候选支持 Range 可续传）。
            if (!waitWhilePausedSafe(gate)) {
                result.error = "任务已停止";
                return result;
            }
        }
        result.error = lastError;
        return result;
    }

    private static boolean finish(File part, File target, long minSize, Result result,
                                  boolean expectMedia) {
        long size = part.length();
        if (minSize > 0 && size < minSize) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            result.error = "内容过小 (" + size + " 字节), 可能被风控拦截";
            return false;
        }
        if (expectMedia && looksLikeErrorPayload(part)) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            result.error = "返回内容疑似网页或错误页，不是有效媒体文件";
            return false;
        }
        if (target.exists() && !target.delete()) {
            // Try rename overwrite anyway; Android/Linux rename replaces atomically.
        }
        if (!part.renameTo(target)) {
            try {
                FileOutputStream out = new FileOutputStream(target);
                java.io.FileInputStream in = new java.io.FileInputStream(part);
                try {
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                } finally {
                    in.close();
                    out.close();
                }
                //noinspection ResultOfMethodCallIgnored
                part.delete();
            } catch (IOException e) {
                result.error = "写入目标文件失败";
                return false;
            }
        }
        return true;
    }

    static boolean looksLikeErrorPayload(File file) {
        if (file == null || !file.isFile() || file.length() <= 0) {
            return false;
        }
        byte[] head = new byte[512];
        int read;
        try (FileInputStream in = new FileInputStream(file)) {
            read = in.read(head);
        } catch (IOException e) {
            return false;
        }
        if (read <= 0) {
            return false;
        }
        int offset = 0;
        if (read >= 3 && (head[0] & 0xff) == 0xEF && (head[1] & 0xff) == 0xBB
                && (head[2] & 0xff) == 0xBF) {
            offset = 3;
        }
        while (offset < read && (head[offset] == ' ' || head[offset] == '\n'
                || head[offset] == '\r' || head[offset] == '\t')) {
            offset++;
        }
        String headText = new String(head, offset, read - offset, StandardCharsets.ISO_8859_1)
                .toLowerCase(Locale.ROOT);
        if (headText.startsWith("<!doctype html") || headText.startsWith("<html")
                || headText.startsWith("<head") || headText.startsWith("<body")
                || headText.startsWith("<?xml") || headText.startsWith("<error")) {
            return true;
        }
        if ((headText.startsWith("{") || headText.startsWith("["))
                && (headText.contains("\"error\"") || headText.contains("\"errors\"")
                || headText.contains("\"message\"") || headText.contains("access denied")
                || headText.contains("forbidden"))) {
            return true;
        }
        if ((headText.contains("<title") || headText.contains("<script"))
                && headText.contains("</")) {
            return true;
        }
        return headText.startsWith("access denied") || headText.startsWith("forbidden")
                || headText.startsWith("error") || headText.startsWith("not found")
                || headText.startsWith("invalid request");
    }

    private static RangeInfo probe(String url, Map<String, String> headers,
                                   String userAgent) throws IOException {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            applyHeaders(connection, headers, userAgent);
            connection.setRequestProperty("Range", "bytes=0-0");
            connection.setInstanceFollowRedirects(true);
            int code = connection.getResponseCode();
            long total = 0L;
            boolean supported = false;
            if (code == HttpURLConnection.HTTP_PARTIAL) {
                supported = true;
                String contentRange = connection.getHeaderField("Content-Range");
                total = parseTotal(contentRange);
                if (total <= 0) {
                    total = numericHeader(connection.getHeaderField("Content-Length"));
                }
            } else if (code == HttpURLConnection.HTTP_OK) {
                total = numericHeader(connection.getHeaderField("Content-Length"));
            }
            boolean retryable = code >= 500 || code == 408 || code == 429;
            return new RangeInfo(supported, total, code, retryable);
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static boolean downloadRanged(String url, File part, Map<String, String> headers,
                                          String userAgent, Listener listener, Gate gate,
                                          long total, long chunkSize) throws IOException,
            InterruptedException {
        long step = Math.max(4096L, chunkSize);
        for (int failures = 0; failures < 4; ) {
            long offset = part.exists() ? part.length() : 0L;
            if (offset >= total) {
                return true;
            }
            if (!waitWhilePaused(gate)) {
                return false;
            }
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                applyHeaders(connection, headers, userAgent);
                long end = Math.min(total - 1, offset + step - 1);
                connection.setRequestProperty("Range", "bytes=" + offset + "-" + end);
                connection.setInstanceFollowRedirects(true);
                int code = connection.getResponseCode();
                if (code == 416) {
                    if (offset == total) {
                        return true;
                    }
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    return true;
                }
                if (code == HttpURLConnection.HTTP_OK) {
                    // 服务器忽略 Range：转为全量流式覆盖写入。
                    boolean ok = copyAll(connection.getInputStream(), part, total,
                            listener, gate);
                    return ok;
                }
                if (code != HttpURLConnection.HTTP_PARTIAL) {
                    failures++;
                    if (failures >= 4) {
                        return false;
                    }
                    sleepQuietly(150L * failures);
                    continue;
                }
                long start = parseStart(connection.getHeaderField("Content-Range"));
                if (start >= 0 && start != offset) {
                    failures++;
                    if (failures >= 4) {
                        return false;
                    }
                    sleepQuietly(150L * failures);
                    continue;
                }
                long expected = end - offset + 1;
                long got = 0;
                InputStream input = connection.getInputStream();
                FileOutputStream output = new FileOutputStream(part, true);
                boolean paused = false;
                try {
                    byte[] buffer = new byte[65536];
                    int read;
                    while (got < expected && (read = input.read(buffer)) != -1) {
                        int toWrite = (int) Math.min(read, expected - got);
                        output.write(buffer, 0, toWrite);
                        got += toWrite;
                        offset += toWrite;
                        if (listener != null) {
                            listener.onProgress(offset, total);
                        }
                        if (isStopped(gate) || isThreadInterrupted()) {
                            return false;
                        }
                        if (isPaused(gate)) {
                            paused = true;
                            break;
                        }
                    }
                } finally {
                    try {
                        output.close();
                    } finally {
                        input.close();
                    }
                }
                if (paused) {
                    if (!waitWhilePaused(gate)) {
                        return false;
                    }
                    continue;
                }
                if (got < expected) {
                    failures++;
                    if (failures >= 4) {
                        return false;
                    }
                    sleepQuietly(150L * failures);
                }
            } catch (IOException e) {
                if (isStopped(gate)) {
                    return false;
                }
                failures++;
                if (failures >= 4) {
                    return false;
                }
                sleepQuietly(150L * failures);
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        return false;
    }

    private static boolean downloadStream(String url, File part, Map<String, String> headers,
                                          String userAgent, Listener listener, Gate gate,
                                          long totalHint) throws IOException, InterruptedException {
        for (int failures = 0; failures < 4; ) {
            if (!waitWhilePaused(gate)) {
                return false;
            }
            HttpURLConnection connection = null;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                applyHeaders(connection, headers, userAgent);
                connection.setInstanceFollowRedirects(true);
                int code = connection.getResponseCode();
                if (code >= 400) {
                    failures++;
                    if (failures >= 4 || (code < 500 && code != 408 && code != 429)) {
                        return false;
                    }
                    sleepQuietly(150L * failures);
                    continue;
                }
                long total = numericHeader(connection.getHeaderField("Content-Length"));
                if (total <= 0) {
                    total = totalHint;
                }
                boolean ok = copyAll(connection.getInputStream(), part, total, listener, gate);
                if (!ok) {
                    if (isStopped(gate)) {
                        return false;
                    }
                    if (isPaused(gate)) {
                        if (!waitWhilePaused(gate)) {
                            return false;
                        }
                    }
                    //noinspection ResultOfMethodCallIgnored
                    part.delete();
                    failures++;
                    if (failures >= 4) {
                        return false;
                    }
                    sleepQuietly(150L * failures);
                    continue;
                }
                return true;
            } catch (IOException e) {
                if (isStopped(gate)) {
                    return false;
                }
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                failures++;
                if (failures >= 4) {
                    return false;
                }
                sleepQuietly(150L * failures);
            } finally {
                if (connection != null) {
                    connection.disconnect();
                }
            }
        }
        return false;
    }

    private static boolean copyAll(InputStream input, File part, long total,
                                   Listener listener, Gate gate) throws IOException,
            InterruptedException {
        long written = 0L;
        FileOutputStream output = new FileOutputStream(part, false);
        try {
            byte[] buffer = new byte[65536];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                written += read;
                if (listener != null) {
                    listener.onProgress(written, Math.max(total, written));
                }
                if (isStopped(gate)) {
                    return false;
                }
                if (isPaused(gate)) {
                    return false;
                }
            }
        } finally {
            try {
                output.close();
            } finally {
                input.close();
            }
        }
        if (total > 0 && written != total) {
            return false;
        }
        return true;
    }

    private static void applyHeaders(HttpURLConnection connection, Map<String, String> headers,
                                     String userAgent) {
        connection.setConnectTimeout(20000);
        connection.setReadTimeout(30000);
        connection.setRequestProperty("User-Agent", userAgent == null
                ? "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/122.0.0.0 Mobile Safari/537.36"
                : userAgent);
        connection.setRequestProperty("Accept", "*/*");
        connection.setRequestProperty("Accept-Encoding", "identity");
        connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    connection.setRequestProperty(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    private static long parseTotal(String contentRange) {
        if (contentRange == null) {
            return 0L;
        }
        int slash = contentRange.lastIndexOf('/');
        if (slash < 0 || slash + 1 >= contentRange.length()) {
            return 0L;
        }
        try {
            return Long.parseLong(contentRange.substring(slash + 1).trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static long parseStart(String contentRange) {
        if (contentRange == null) {
            return -1L;
        }
        int space = contentRange.indexOf(' ');
        int dash = contentRange.indexOf('-', Math.max(0, space));
        if (dash < 0) {
            return -1L;
        }
        try {
            return Long.parseLong(contentRange.substring(space + 1, dash).trim());
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    private static long numericHeader(String value) {
        if (value == null) {
            return 0L;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static boolean isStopped(Gate gate) {
        return (gate != null && gate.isStopped()) || Thread.currentThread().isInterrupted()
                || isThreadInterrupted();
    }

    private static boolean isThreadInterrupted() {
        return Thread.currentThread().isInterrupted();
    }

    private static boolean isPaused(Gate gate) {
        return gate != null && gate.isPaused();
    }

    private static boolean waitWhilePausedSafe(Gate gate) {
        try {
            return waitWhilePaused(gate);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    private static boolean waitWhilePaused(Gate gate) throws InterruptedException {
        if (gate == null) {
            return true;
        }
        while (gate.isPaused() && !gate.isStopped()) {
            Thread.sleep(50L);
        }
        return !gate.isStopped() && !Thread.currentThread().isInterrupted();
    }

    private static void sleepBackoff(int attempt, Gate gate) {
        long sleep = Math.min(1200L, 200L * attempt);
        long deadline = System.currentTimeMillis() + sleep;
        while (System.currentTimeMillis() < deadline) {
            if (gate != null && gate.isStopped()) {
                return;
            }
            if (gate != null && gate.isPaused()) {
                return;
            }
            try {
                Thread.sleep(40L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private static void sleepQuietly(long millis) {
        long deadline = System.currentTimeMillis() + millis;
        while (System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(30L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
