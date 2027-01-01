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
        if (platform != null) {
            for (PlatformApp app : PlatformApp.ALL) {
                if (app.id.equals(platform)) {
                    return app.label;
                }
            }
        }
        return "未知平台";
    }

    /** 1.02 统一提取入口：XGIF 走专用适配器，其余非抖音/非 B 站平台走公开网页适配器。 */
    static ContentItem extractWebPlatform(String platform, String rawText,
                                          Extractor.Logger logger) throws Exception {
        if (ContentItem.PLATFORM_XGIF.equals(platform)) {
            return XGifAdapter.extract(rawText, null, logger);
        }
        if (ContentItem.PLATFORM_YOUTUBE.equals(platform)
                || (GENERIC.equals(platform) && YouTubeAdapter.matches(rawText))) {
            return YouTubeAdapter.extract(rawText, null, logger);
        }
        ContentItem item = GenericWebAdapter.extract(rawText, logger);
        if (item != null && platform != null && !platform.isEmpty()
                && !GENERIC.equals(platform)) {
            // 保留分应用平台标识，便于队列显示、TXT 平台字段与保存策略一致。
            item.platform = platform;
            try {
                item.extra.put("platform_name", PlatformApp.forId(platform).label);
            } catch (Exception ignored) {
                // extra is already initialized by the generic adapter
            }
        }
        return item;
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
