package com.douyin.extractor;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.List;
import java.util.Locale;

/**
 * 1.10：GGUF 模型下载器（纯 Java，可 JVM 单测）。
 * 支持 HTTPS 重定向、Range 断点续传、多下载源自动回退、取消、SHA-256 校验与临时文件原子替换。
 */
final class LocalModelDownloader {
    interface Listener {
        void onProgress(String phase, long downloaded, long total, long speedBps, int sourceIndex);
    }

    static final class Outcome {
        final boolean ok;
        final boolean cancelled;
        final String error;
        final String sourceUrl;
        final long bytes;

        Outcome(boolean ok, boolean cancelled, String error, String sourceUrl, long bytes) {
            this.ok = ok;
            this.cancelled = cancelled;
            this.error = error == null ? "" : error;
            this.sourceUrl = sourceUrl == null ? "" : sourceUrl;
            this.bytes = bytes;
        }
    }

    private volatile boolean cancelled;

    void cancel() {
        cancelled = true;
    }

    boolean isCancelled() {
        return cancelled;
    }

    Outcome download(List<String> urls, File partFile, File targetFile, long expectedSize,
                     String expectedSha256, Listener listener) {
        if (urls == null || urls.isEmpty()) {
            return new Outcome(false, false, "没有可用的下载源", "", 0);
        }
        File parent = targetFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory()) {
            return new Outcome(false, false, "无法创建模型目录", "", 0);
        }
        String lastError = "下载失败";
        for (int i = 0; i < urls.size(); i++) {
            if (cancelled) return new Outcome(false, true, "已取消下载", "", 0);
            String url = urls.get(i);
            for (int attempt = 0; attempt < 2; attempt++) {
                if (cancelled) return new Outcome(false, true, "已取消下载", "", 0);
                try {
                    Outcome outcome = downloadFrom(url, partFile, targetFile, expectedSize,
                            expectedSha256, listener, i);
                    if (outcome != null) return outcome;
                } catch (IOException e) {
                    lastError = e.getMessage() == null || e.getMessage().isEmpty()
                            ? e.getClass().getSimpleName() : e.getMessage();
                    if (cancelled) return new Outcome(false, true, "已取消下载", url, 0);
                    // 如果 HTTP 416 或 Range 异常，downloadFrom 已清理不完整分片，可带 Range=0 重试。
                    if (attempt == 0 && shouldRetry(e)) continue;
                    break;
                }
            }
        }
        return new Outcome(false, false, "下载失败：" + lastError, "", partFile.length());
    }

    private static boolean shouldRetry(IOException e) {
        String m = e.getMessage();
        return m != null && (m.contains("416") || m.contains("Range") || m.contains("范围"));
    }

    /** 成功/取消返回 Outcome；可恢复的 IO 错误抛出 IOException 由外层切换下载源。 */
    private Outcome downloadFrom(String url, File partFile, File targetFile, long expectedSize,
                                 String expectedSha256, Listener listener, int sourceIndex)
            throws IOException {
        if (expectedSize > 0 && partFile.isFile() && partFile.length() > expectedSize) {
            //noinspection ResultOfMethodCallIgnored
            partFile.delete();
        }
        long existing = partFile.isFile() ? partFile.length() : 0L;
        if (expectedSize > 0 && existing == expectedSize) {
            return verifyAndFinish(partFile, targetFile, expectedSize, expectedSha256, listener, sourceIndex, url);
        }
        HttpURLConnection conn = null;
        try {
            conn = openFollowingRedirects(url, existing);
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND || code == HttpURLConnection.HTTP_FORBIDDEN
                    || code == HttpURLConnection.HTTP_BAD_GATEWAY || code == HttpURLConnection.HTTP_UNAVAILABLE) {
                throw new IOException("HTTP " + code);
            }
            if (code == 416) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                throw new IOException("HTTP 416：Range 无效");
            }
            boolean append;
            if (code == HttpURLConnection.HTTP_PARTIAL) {
                append = existing > 0;
                long rangeStart = parseContentRangeStart(conn.getHeaderField("Content-Range"));
                if (existing > 0 && rangeStart >= 0 && rangeStart != existing) {
                    throw new IOException("Range 起始位置不一致");
                }
                if (existing == 0) append = false;
            } else if (code == HttpURLConnection.HTTP_OK) {
                append = false;
                existing = 0;
            } else {
                throw new IOException("HTTP " + code);
            }
            long contentLength = conn.getContentLengthLong();
            long total = expectedSize > 0 ? expectedSize : (
                    contentLength > 0 ? existing + contentLength : -1);
            if (expectedSize > 0 && code == HttpURLConnection.HTTP_OK
                    && contentLength > 0 && contentLength != expectedSize) {
                throw new IOException("服务器返回文件大小异常：" + contentLength);
            }
            File parent = partFile.getParentFile();
            if (parent != null && !parent.exists()) {
                //noinspection ResultOfMethodCallIgnored
                parent.mkdirs();
            }
            long written = existing;
            long lastReportBytes = existing;
            long lastTime = System.currentTimeMillis();
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(partFile, append)) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                while ((n = in.read(buffer)) >= 0) {
                    if (cancelled) return new Outcome(false, true, "已取消下载", url, written);
                    if (n == 0) continue;
                    out.write(buffer, 0, n);
                    written += n;
                    long now = System.currentTimeMillis();
                    if (listener != null && now - lastTime >= 250) {
                        long elapsed = Math.max(1L, now - lastTime);
                        long speed = (written - lastReportBytes) * 1000L / elapsed;
                        listener.onProgress("download", written, total, Math.max(0L, speed), sourceIndex);
                        lastReportBytes = written;
                        lastTime = now;
                    }
                }
                out.flush();
            }
            if (listener != null) listener.onProgress("download", written, total, 0L, sourceIndex);
            if (expectedSize > 0 && written < expectedSize) {
                throw new IOException("连接提前结束（" + written + "/" + expectedSize + "）");
            }
            if (expectedSize > 0 && written > expectedSize) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                throw new IOException("下载大小超过预期");
            }
            return verifyAndFinish(partFile, targetFile, expectedSize, expectedSha256,
                    listener, sourceIndex, url);
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private Outcome verifyAndFinish(File partFile, File targetFile, long expectedSize,
                                    String expectedSha256, Listener listener, int sourceIndex,
                                    String sourceUrl) throws IOException {
        long len = partFile.length();
        if (listener != null) listener.onProgress("verify", len, expectedSize, 0L, sourceIndex);
        if (expectedSha256 != null && !expectedSha256.trim().isEmpty()) {
            String actual = LocalModelStore.sha256(partFile);
            if (!expectedSha256.equalsIgnoreCase(actual)) {
                //noinspection ResultOfMethodCallIgnored
                partFile.delete();
                throw new IOException("SHA-256 校验失败");
            }
        }
        if (targetFile.exists() && !targetFile.delete()) {
            throw new IOException("无法替换旧模型文件");
        }
        if (!partFile.renameTo(targetFile)) {
            throw new IOException("无法保存模型文件");
        }
        return new Outcome(true, false, "", sourceUrl, targetFile.length());
    }

    private static HttpURLConnection openFollowingRedirects(String url, long offset) throws IOException {
        String current = url;
        for (int redirects = 0; redirects < 6; redirects++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept-Encoding", "identity");
            conn.setRequestProperty("User-Agent", "OmniLocalModel/1.10 (Android)");
            if (offset > 0) conn.setRequestProperty("Range", "bytes=" + offset + "-");
            int code = conn.getResponseCode();
            if (isRedirect(code)) {
                String location = conn.getHeaderField("Location");
                conn.disconnect();
                if (location == null || location.trim().isEmpty()) {
                    throw new IOException("HTTP " + code + " 缺少重定向地址");
                }
                current = new URL(new URL(current), location).toString();
                continue;
            }
            return conn;
        }
        throw new IOException("重定向次数过多");
    }

    private static boolean isRedirect(int code) {
        return code == 301 || code == 302 || code == 303 || code == 307 || code == 308;
    }

    private static long parseContentRangeStart(String header) {
        if (header == null) return -1;
        String h = header.trim().toLowerCase(Locale.ROOT);
        if (!h.startsWith("bytes ")) return -1;
        String rest = h.substring(6).trim();
        int dash = rest.indexOf('-');
        if (dash <= 0) return -1;
        try {
            return Long.parseLong(rest.substring(0, dash).trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
