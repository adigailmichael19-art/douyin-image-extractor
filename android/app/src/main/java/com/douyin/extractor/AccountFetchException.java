package com.douyin.extractor;

/**
 * 1.01 账号分页错误分类：网络波动、5xx、429 可重试；403/412 风控、参数错误、
 * 验证页等不可重试，避免无意义的请求放大与触发平台限流。
 */
final class AccountFetchException extends Extractor.ExtractorException {
    final boolean retryable;

    AccountFetchException(String message, boolean retryable) {
        super(message);
        this.retryable = retryable;
    }

    AccountFetchException(String message, boolean retryable, Throwable cause) {
        super(message, cause);
        this.retryable = retryable;
    }

    static boolean isRetryable(Throwable error) {
        if (error instanceof AccountFetchException) {
            return ((AccountFetchException) error).retryable;
        }
        if (error instanceof InterruptedException) {
            return false;
        }
        return true;
    }
}
