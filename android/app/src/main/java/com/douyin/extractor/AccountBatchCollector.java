package com.douyin.extractor;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
        String previousCursor = null;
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
                    lastError = null;
                    break;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    lastError = e;
                    if (attempt < attempts) {
                        if (logger != null) {
                            logger.log("分页加载失败，第 " + (attempt + 1) + " 次重试: "
                                    + reason(e));
                        }
                        Thread.sleep(Math.min(600L, 150L * attempt));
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
            for (ContentItem item : page.items) {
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
                    || page.nextCursor.equals(previousCursor)
                    || page.nextCursor.equals(cursor)) {
                break;
            }
            previousCursor = cursor;
            cursor = page.nextCursor;
        }
        result.items.addAll(unique.values());
        return result;
    }

    private static String reason(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
