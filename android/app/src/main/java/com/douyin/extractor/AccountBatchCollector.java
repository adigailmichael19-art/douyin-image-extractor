package com.douyin.extractor;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 6.0 账号作品分页收集器：统一处理翻页、跨页去重、单页失败重试与停止检查。
 * 页面只依赖本类与 AccountPage，不直接操作平台 HTTP 细节。
 */
final class AccountBatchCollector {

    interface PageLoader {
        AccountPage load(String cursor) throws Exception;
    }

    interface StopCheck {
        boolean isStopped();
    }

    static final class CollectResult {
        final List<ContentItem> items = new ArrayList<>();
        int pagesLoaded = 0;
        int duplicates = 0;
        String error = "";
    }

    private AccountBatchCollector() {
    }

    static CollectResult collect(PageLoader loader, int maxPages, int retries,
                                 Extractor.Logger logger, StopCheck stopCheck)
            throws InterruptedException {
        CollectResult result = new CollectResult();
        Map<String, ContentItem> unique = new LinkedHashMap<>();
        String cursor = "";
        Set<String> visitedCursors = new HashSet<>();
        visitedCursors.add(cursor);
        int pages = Math.max(1, maxPages);
        int attempts = Math.max(1, retries + 1);
        while (result.pagesLoaded < pages) {
            if (stopCheck != null && stopCheck.isStopped()) {
                throw new InterruptedException("任务已停止");
            }
            AccountPage page = null;
            Exception lastError = null;
            for (int attempt = 1; attempt <= attempts; attempt++) {
                if (stopCheck != null && stopCheck.isStopped()) {
                    throw new InterruptedException("任务已停止");
                }
                try {
                    page = loader.load(cursor);
                    if (page == null) {
                        throw new IllegalStateException("分页返回为空");
                    }
                    lastError = null;
                    break;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    lastError = e;
                    boolean retryable = AccountFetchException.isRetryable(e);
                    if (attempt < attempts && retryable) {
                        if (logger != null) {
                            logger.log("分页加载失败，第 " + (attempt + 1) + " 次重试: "
                                    + reason(e));
                        }
                        // Exponential backoff capped at 1.5s; interruptible so
                        // "stop" never waits for the whole delay.
                        Thread.sleep(Math.min(1500L, 200L * (1L << Math.min(3, attempt - 1))));
                    } else {
                        if (attempt < attempts && logger != null) {
                            logger.log("分页错误不可重试，停止翻页: " + reason(e));
                        }
                        break;
                    }
                }
            }
            if (page == null) {
                result.error = lastError == null ? "分页加载失败" : reason(lastError);
                if (logger != null) {
                    logger.log("账号分页获取失败: " + result.error);
                }
                break;
            }
            result.pagesLoaded++;
            int added = 0;
            int skipped = 0;
            List<ContentItem> pageItems = page.items == null
                    ? new ArrayList<>() : page.items;
            for (ContentItem item : pageItems) {
                if (item == null) {
                    continue;
                }
                String key = item.dedupeKey();
                if (key.endsWith(":") && item.sourceUrl != null) {
                    key = item.platform + ":" + item.sourceUrl;
                }
                if (unique.containsKey(key)) {
                    skipped++;
                } else {
                    unique.put(key, item);
                    added++;
                }
            }
            result.duplicates += skipped;
            if (logger != null) {
                logger.log("账号第 " + result.pagesLoaded + " 页：新增 " + added
                        + " 条，去重 " + skipped + " 条");
            }
            if (!page.hasMore || page.nextCursor == null || page.nextCursor.isEmpty()
                    || page.nextCursor.equals(cursor)
                    || visitedCursors.contains(page.nextCursor)) {
                if (page.hasMore && page.nextCursor != null
                        && visitedCursors.contains(page.nextCursor)) {
                    if (logger != null) {
                        logger.log("账号分页游标重复，已停止翻页");
                    }
                }
                break;
            }
            visitedCursors.add(page.nextCursor);
            cursor = page.nextCursor;
        }
        result.items.addAll(unique.values());
        return result;
    }

    private static String reason(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
