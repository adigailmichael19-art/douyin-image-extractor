package com.douyin.extractor;

/**
 * 6.0 平台适配层门面：统一平台识别、账号分页与 B 站提取入口，页面只与统一模型
 * ContentItem / AccountPage 交互。抖音单作品仍复用 Extractor 的访客 Cookie、
 * WebView 兜底与历史行为，B 站逻辑集中在 BilibiliAdapter。
 */
final class PlatformRegistry {

    static final String DOUYIN = ContentItem.PLATFORM_DOUYIN;
    static final String BILIBILI = ContentItem.PLATFORM_BILIBILI;
    static final String GENERIC = ContentItem.PLATFORM_GENERIC;

    private PlatformRegistry() {
    }

    static String detectPlatform(String text) {
        return TaskQueue.detectPlatform(text);
    }

    static boolean isAccountLink(String text) {
        return TaskQueue.isAccountLink(text);
    }

    static String displayName(String platform) {
        if (BILIBILI.equals(platform)) {
            return "哔哩哔哩";
        }
        if (DOUYIN.equals(platform)) {
            return "抖音";
        }
        if (GENERIC.equals(platform)) {
            return "通用平台";
        }
        return "未知平台";
    }

    static ContentItem extractGeneric(String rawText, Extractor.Logger logger) throws Exception {
        return GenericWebAdapter.extract(rawText, logger);
    }

    static ContentItem extractBilibili(String rawText, String cookie,
                                       BilibiliAdapter.Config config,
                                       Extractor.Logger logger) throws Exception {
        return BilibiliAdapter.extract(rawText, cookie,
                config == null ? new BilibiliAdapter.Config() : config, logger);
    }

    static AccountPage listAccount(String platform, String link, String cursor, int limit,
                                   String cookie, Extractor douyinExtractor,
                                   BilibiliAdapter.Config bilibiliConfig,
                                   Extractor.Logger logger) throws Exception {
        if (BILIBILI.equals(platform)) {
            return BilibiliAdapter.listAccount(link, cursor, limit, cookie,
                    bilibiliConfig == null ? new BilibiliAdapter.Config() : bilibiliConfig,
                    logger);
        }
        if (DOUYIN.equals(platform)) {
            if (douyinExtractor == null) {
                throw new Extractor.ExtractorException("抖音提取器尚未就绪");
            }
            return douyinExtractor.fetchAccountPage(link, cursor, limit, logger);
        }
        throw new Extractor.ExtractorException("暂不支持该平台");
    }
}
