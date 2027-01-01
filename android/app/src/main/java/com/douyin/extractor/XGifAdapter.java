package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;

import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.02 XGIF 提取适配器：解析 X / Twitter 公开帖子链接，通过公开 syndication 接口
 * 读取图片、视频与 animated_gif 的 MP4 变体；动图保存时再转换为 GIF89a。
 * 全程仅访问公开数据，不绕过登录、受保护账号或平台风控。
 */
final class XGifAdapter {
    static final class Config {
        static final String DEFAULT_API_BASE = "https://cdn.syndication.twimg.com/tweet-result";
        static final String DEFAULT_FALLBACK_BASE = "https://api.fxtwitter.com/status";
        String apiBase = DEFAULT_API_BASE;
        /** 公开备用接口：主接口被风控/返回 403 时使用；仅返回公开帖子，不绕过任何访问限制。 */
        String fallbackBase = DEFAULT_FALLBACK_BASE;
        String lang = "zh-cn";
        int timeoutMs = 15000;

        Config() {
        }

        Config(String apiBase, String lang, int timeoutMs) {
            this(apiBase, "", lang, timeoutMs);
        }

        Config(String apiBase, String fallbackBase, String lang, int timeoutMs) {
            this.apiBase = apiBase;
            this.fallbackBase = fallbackBase == null ? "" : fallbackBase;
            this.lang = lang;
            this.timeoutMs = timeoutMs;
        }
    }

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s，。；、“”‘’）)】]+");
    private static final Pattern STATUS_PATTERN = Pattern.compile(
            "(?i)https?://(?:www\\.|mobile\\.)?(?:x|twitter|fxtwitter|vxtwitter)\\.com/"
                    + "([A-Za-z0-9_]{1,20})/status(?:es)?/(\\d+)");
    private static final Pattern STATUS_I_PATTERN = Pattern.compile(
            "(?i)https?://(?:www\\.|mobile\\.)?(?:x|twitter)\\.com/i/web/status/(\\d+)");
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";

    private XGifAdapter() {
    }

    static boolean matches(String text) {
        if (text == null) return false;
        return STATUS_PATTERN.matcher(text).find() || STATUS_I_PATTERN.matcher(text).find();
    }

    static String extractTweetId(String rawText) {
        if (rawText == null) return "";
        Matcher normal = STATUS_PATTERN.matcher(rawText);
        if (normal.find()) return normal.group(2);
        Matcher iWeb = STATUS_I_PATTERN.matcher(rawText);
        if (iWeb.find()) return iWeb.group(1);
        return "";
    }

    static ContentItem extract(String rawText, Config config, Extractor.Logger logger)
            throws Exception {
        Config cfg = config == null ? new Config() : config;
        String url = extractFirstUrl(rawText);
        if (url.isEmpty()) {
            throw new Extractor.ExtractorException("内容中没有找到 X / Twitter 链接");
        }
        String tweetId = extractTweetId(url);
        if (tweetId.isEmpty()) {
            throw new Extractor.ExtractorException("这不是 X / Twitter 公开帖子链接");
        }
        String screenName = "";
        Matcher normal = STATUS_PATTERN.matcher(url);
        if (normal.find()) screenName = normal.group(1);
        if ("i".equalsIgnoreCase(screenName)) screenName = "";
        log(logger, "XGIF 解析: status/" + tweetId);
        JSONObject root;
        try {
            root = fetchSyndication(cfg, tweetId);
        } catch (Extractor.ExtractorException primaryError) {
            String fallback = cfg.fallbackBase == null ? "" : cfg.fallbackBase.trim();
            if (fallback.isEmpty()) throw primaryError;
            log(logger, "X 主接口失败（" + primaryError.getMessage() + "），尝试 FxTwitter 公开备用接口");
            try {
                return extractViaFxTwitter(tweetId, screenName, cfg, logger);
            } catch (Extractor.ExtractorException fallbackError) {
                throw new Extractor.ExtractorException(primaryError.getMessage()
                        + "；FxTwitter 备用接口同样失败（" + fallbackError.getMessage()
                        + "），本工具不绕过限制");
            }
        }
        String text = root.optString("text", "").trim();
        JSONObject user = root.optJSONObject("user");
        String authorName = user == null ? "" : user.optString("name", "").trim();
        String authorScreen = user == null ? "" : user.optString("screen_name", "").trim();
        if (authorScreen.isEmpty()) authorScreen = screenName;
        String createdAt = root.optString("created_at", "").trim();

        List<String> photos = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        List<Integer> bitrates = new ArrayList<>();
        boolean animatedGif = false;
        int durationMs = 0;

        Object mediaObject = root.opt("mediaDetails");
        if (!(mediaObject instanceof JSONArray)) mediaObject = root.opt("extended_entities");
        if (mediaObject instanceof JSONObject) {
            JSONObject ext = (JSONObject) mediaObject;
            if (ext.opt("media") instanceof JSONArray) mediaObject = ext.opt("media");
        }
        if (mediaObject instanceof JSONArray) {
            JSONArray media = (JSONArray) mediaObject;
            for (int i = 0; i < media.length(); i++) {
                JSONObject entry = media.optJSONObject(i);
                if (entry == null) continue;
                String type = entry.optString("type", "").toLowerCase(Locale.ROOT);
                String image = entry.optString("media_url_https", entry.optString("media_url", ""));
                if (!image.isEmpty()) photos.add(https(image));
                JSONObject videoInfo = entry.optJSONObject("video_info");
                if (videoInfo != null) {
                    int duration = videoInfo.optInt("duration_millis", 0);
                    if (duration > 0) durationMs = Math.max(durationMs, duration);
                    JSONArray variants = videoInfo.optJSONArray("variants");
                    String bestUrl = "";
                    int bestBitrate = -1;
                    if (variants != null) {
                        for (int v = 0; v < variants.length(); v++) {
                            JSONObject variant = variants.optJSONObject(v);
                            if (variant == null) continue;
                            String contentType = variant.optString("content_type", "");
                            String variantUrl = variant.optString("url", "");
                            if (variantUrl.isEmpty() || !contentType.contains("mp4")) continue;
                            int bitrate = variant.optInt("bitrate", 0);
                            if (bitrate > bestBitrate) {
                                bestBitrate = bitrate;
                                bestUrl = variantUrl;
                            }
                        }
                    }
                    if (!bestUrl.isEmpty()) {
                        videos.add(bestUrl);
                        bitrates.add(bestBitrate);
                    }
                    if ("animated_gif".equals(type) || "gif".equals(type)) {
                        animatedGif = true;
                    }
                }
            }
        }
        if (mediaObject instanceof JSONObject) {
            JSONObject entity = (JSONObject) mediaObject;
            JSONArray media = entity.optJSONArray("media");
            if (media != null) {
                for (int i = 0; i < media.length(); i++) {
                    JSONObject entry = media.optJSONObject(i);
                    if (entry == null) continue;
                    String type = entry.optString("type", "").toLowerCase(Locale.ROOT);
                    String image = entry.optString("media_url_https", "");
                    if (!image.isEmpty()) photos.add(https(image));
                    JSONObject videoInfo = entry.optJSONObject("video_info");
                    if (videoInfo != null) {
                        int duration = videoInfo.optInt("duration_millis", 0);
                        if (duration > 0) durationMs = Math.max(durationMs, duration);
                        JSONArray variants = videoInfo.optJSONArray("variants");
                        String bestUrl = "";
                        int bestBitrate = -1;
                        if (variants != null) {
                            for (int v = 0; v < variants.length(); v++) {
                                JSONObject variant = variants.optJSONObject(v);
                                if (variant == null) continue;
                                if (!variant.optString("content_type", "").contains("mp4")) continue;
                                int bitrate = variant.optInt("bitrate", 0);
                                String variantUrl = variant.optString("url", "");
                                if (!variantUrl.isEmpty() && bitrate > bestBitrate) {
                                    bestBitrate = bitrate;
                                    bestUrl = variantUrl;
                                }
                            }
                        }
                        if (!bestUrl.isEmpty()) {
                            videos.add(bestUrl);
                            bitrates.add(bestBitrate);
                        }
                        if ("animated_gif".equals(type) || "gif".equals(type)) animatedGif = true;
                    }
                }
            }
        }
        JSONArray legacyPhotos = root.optJSONArray("photos");
        if (legacyPhotos != null) {
            for (int i = 0; i < legacyPhotos.length(); i++) {
                JSONObject photo = legacyPhotos.optJSONObject(i);
                if (photo != null && !photo.optString("url", "").isEmpty()) {
                    photos.add(https(photo.optString("url")));
                }
            }
        }
        JSONObject legacyVideo = root.optJSONObject("video");
        if (legacyVideo != null) {
            JSONArray variants = legacyVideo.optJSONArray("variants");
            if (variants != null) {
                String bestUrl = "";
                int bestBitrate = -1;
                for (int v = 0; v < variants.length(); v++) {
                    JSONObject variant = variants.optJSONObject(v);
                    if (variant == null) continue;
                    if (!variant.optString("type", "").contains("mp4")
                            && !variant.optString("content_type", "").contains("mp4")) continue;
                    int bitrate = variant.optInt("bitrate", 0);
                    String variantUrl = variant.optString("src", variant.optString("url", ""));
                    if (!variantUrl.isEmpty() && bitrate > bestBitrate) {
                        bestBitrate = bitrate;
                        bestUrl = variantUrl;
                    }
                }
                if (!bestUrl.isEmpty()) {
                    videos.add(bestUrl);
                    bitrates.add(bestBitrate);
                }
            }
        }
        photos = dedupe(photos);
        videos = dedupe(videos);
        if (text.isEmpty() && photos.isEmpty() && videos.isEmpty()) {
            throw new Extractor.ExtractorException("该 X 帖子没有可提取的公开媒体或文字（可能不可见、受保护或已删除）");
        }
        return buildItem(text, authorName, authorScreen, createdAt, photos, videos, bitrates,
                animatedGif, durationMs, tweetId, screenName, logger);
    }

    /** 主接口：公开 syndication tweet-result。HTTP 403 等错误会抛出，由调用方决定是否尝试备用公开接口。 */
    private static JSONObject fetchSyndication(Config cfg, String tweetId)
            throws Extractor.ExtractorException {
        String body;
        try {
            Connection.Response response = Jsoup.connect(cfg.apiBase)
                    .data("id", tweetId)
                    .data("lang", cfg.lang == null || cfg.lang.isEmpty() ? "zh-cn" : cfg.lang)
                    .userAgent(UA)
                    .header("Accept", "application/json, text/plain, */*")
                    .header("Referer", "https://x.com/")
                    .timeout(cfg.timeoutMs)
                    .ignoreContentType(true)
                    .followRedirects(true)
                    .execute();
            body = response.body();
        } catch (HttpStatusException e) {
            int code = e.getStatusCode();
            if (code == 401 || code == 403) {
                throw new Extractor.ExtractorException(
                        "该 X 帖子不可公开访问（主接口 HTTP " + code + "），可能来自受保护账号；本工具不绕过限制");
            }
            if (code == 404) {
                throw new Extractor.ExtractorException("X 帖子不存在或已删除（主接口 HTTP 404）");
            }
            if (code == 429) {
                throw new Extractor.ExtractorException("X 公开接口触发频率限制（主接口 HTTP 429），请稍后重试");
            }
            throw new Extractor.ExtractorException("X 公开接口请求失败（主接口 HTTP " + code + "）");
        } catch (java.io.IOException e) {
            throw new Extractor.ExtractorException("X 公开接口网络失败: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        if (body == null || body.trim().isEmpty()) {
            throw new Extractor.ExtractorException("X 公开接口返回为空（帖子可能不可见或被风控拦截）");
        }
        try {
            return new JSONObject(body);
        } catch (Exception e) {
            throw new Extractor.ExtractorException("X 公开接口返回非 JSON 数据");
        }
    }

    /**
     * 备用公开接口：FxTwitter /status/:id（MIT 开源项目的公开只读 API，仅返回公开帖子）。
     * 用于主接口返回 HTTP 403 / 429 / 5xx 或网络失败时恢复解析；受保护/已删除帖子仍会报错，不绕过访问限制。
     */
    private static ContentItem extractViaFxTwitter(String tweetId, String screenName, Config cfg,
                                                   Extractor.Logger logger)
            throws Extractor.ExtractorException {
        String base = cfg.fallbackBase == null ? "" : cfg.fallbackBase.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        if (base.isEmpty()) {
            throw new Extractor.ExtractorException("未配置备用接口");
        }
        String url = base.contains("{id}") ? base.replace("{id}", tweetId) : base + "/" + tweetId;
        log(logger, "X FxTwitter 备用解析: status/" + tweetId);
        String body;
        try {
            Connection.Response response = Jsoup.connect(url)
                    .userAgent(UA)
                    .header("Accept", "application/json, text/plain, */*")
                    .timeout(cfg.timeoutMs)
                    .ignoreContentType(true)
                    .followRedirects(true)
                    .execute();
            body = response.body();
        } catch (HttpStatusException e) {
            throw fxHttpError(e.getStatusCode());
        } catch (java.io.IOException e) {
            throw new Extractor.ExtractorException("FxTwitter 备用接口网络失败: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        if (body == null || body.trim().isEmpty()) {
            throw new Extractor.ExtractorException("FxTwitter 备用接口返回为空");
        }
        JSONObject root;
        try {
            root = new JSONObject(body);
        } catch (Exception e) {
            throw new Extractor.ExtractorException("FxTwitter 备用接口返回非 JSON 数据");
        }
        int apiCode = root.optInt("code", 200);
        JSONObject tweet = root.optJSONObject("tweet");
        if (tweet == null) tweet = root.optJSONObject("status");
        if (tweet == null) {
            if (apiCode == 401 || apiCode == 403) throw fxHttpError(apiCode);
            if (apiCode == 404) throw fxHttpError(404);
            if (apiCode == 429) throw fxHttpError(429);
            throw new Extractor.ExtractorException("FxTwitter 备用接口未返回帖子数据（code=" + apiCode + "）");
        }
        String text = tweet.optString("text", "").trim();
        JSONObject author = tweet.optJSONObject("author");
        String authorName = author == null ? "" : author.optString("name", "").trim();
        String authorScreen = author == null ? "" : author.optString("screen_name", "").trim();
        if (authorScreen.isEmpty()) authorScreen = screenName;
        String createdAt = tweet.optString("created_at", "").trim();

        List<String> photos = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        List<Integer> bitrates = new ArrayList<>();
        FxMediaState state = new FxMediaState();
        JSONObject media = tweet.optJSONObject("media");
        if (media != null) {
            JSONArray all = media.optJSONArray("all");
            if (all != null) {
                for (int i = 0; i < all.length(); i++) {
                    addFxMediaEntry(all.optJSONObject(i), photos, videos, bitrates, state);
                }
            } else {
                JSONArray photoArr = media.optJSONArray("photos");
                if (photoArr != null) {
                    for (int i = 0; i < photoArr.length(); i++) {
                        addFxMediaEntry(photoArr.optJSONObject(i), photos, videos, bitrates, state);
                    }
                }
                JSONArray videoArr = media.optJSONArray("videos");
                if (videoArr != null) {
                    for (int i = 0; i < videoArr.length(); i++) {
                        addFxMediaEntry(videoArr.optJSONObject(i), photos, videos, bitrates, state);
                    }
                }
            }
        }
        photos = dedupe(photos);
        videos = dedupe(videos);
        if (text.isEmpty() && photos.isEmpty() && videos.isEmpty()) {
            throw new Extractor.ExtractorException("该 X 帖子没有可提取的公开媒体或文字（可能不可见、受保护或已删除）");
        }
        return buildItem(text, authorName, authorScreen, createdAt, photos, videos, bitrates,
                state.animatedGif, state.durationMs, tweetId, screenName, logger);
    }

    private static final class FxMediaState {
        boolean animatedGif;
        int durationMs;
    }

    private static void addFxMediaEntry(JSONObject entry, List<String> photos, List<String> videos,
                                        List<Integer> bitrates, FxMediaState state) {
        if (entry == null) return;
        String type = entry.optString("type", "").toLowerCase(Locale.ROOT);
        String thumb = https(entry.optString("thumbnail_url", ""));
        if (!thumb.isEmpty()) photos.add(thumb);
        String rawUrl = https(entry.optString("url", ""));
        String rawLower = rawUrl.toLowerCase(Locale.ROOT);
        JSONArray formats = entry.optJSONArray("formats");
        JSONArray variants = entry.optJSONArray("variants");
        boolean videoShape = formats != null || variants != null || entry.has("duration")
                || rawLower.contains(".mp4");
        if ("photo".equals(type) || "mosaic_photo".equals(type)
                || ("gif".equals(type) && !videoShape)) {
            String photo = rawUrl;
            if ("mosaic_photo".equals(type)) {
                JSONObject fm = entry.optJSONObject("formats");
                if (fm != null && !fm.optString("jpeg", "").isEmpty()) {
                    photo = https(fm.optString("jpeg", ""));
                }
            }
            if (!photo.isEmpty()) photos.add(photo);
            return;
        }
        boolean looksVideo = "video".equals(type) || "gif".equals(type) || videoShape;
        if (!looksVideo) {
            if (!rawUrl.isEmpty()) photos.add(rawUrl);
            return;
        }
        if ("gif".equals(type)) state.animatedGif = true;
        double seconds = entry.optDouble("duration", 0);
        if (!Double.isNaN(seconds) && seconds > 0) {
            state.durationMs = Math.max(state.durationMs, (int) Math.round(seconds * 1000));
        }
        String bestUrl = "";
        int bestBitrate = -1;
        if (variants != null) {
            for (int v = 0; v < variants.length(); v++) {
                JSONObject variant = variants.optJSONObject(v);
                if (variant == null) continue;
                String vUrl = variant.optString("url", "");
                String lower = vUrl.toLowerCase(Locale.ROOT);
                String ct = variant.optString("content_type", "").toLowerCase(Locale.ROOT);
                boolean mp4 = ct.contains("mp4") || lower.contains(".mp4");
                if (vUrl.isEmpty() || !mp4) continue;
                int bitrate = variant.optInt("bitrate", 0);
                if (bestUrl.isEmpty() || bitrate > bestBitrate) {
                    bestUrl = vUrl;
                    bestBitrate = bitrate;
                }
            }
        }
        if (bestUrl.isEmpty() && formats != null) {
            for (int f = 0; f < formats.length(); f++) {
                JSONObject format = formats.optJSONObject(f);
                if (format == null) continue;
                String fUrl = format.optString("url", "");
                String lower = fUrl.toLowerCase(Locale.ROOT);
                String container = format.optString("container", "").toLowerCase(Locale.ROOT);
                String ct = format.optString("content_type", "").toLowerCase(Locale.ROOT);
                boolean mp4 = lower.contains(".mp4") || container.contains("mp4") || ct.contains("mp4");
                if (fUrl.isEmpty() || !mp4) continue;
                int bitrate = format.optInt("bitrate", 0);
                if (bestUrl.isEmpty() || bitrate > bestBitrate) {
                    bestUrl = fUrl;
                    bestBitrate = bitrate;
                }
            }
        }
        if (bestUrl.isEmpty() && rawLower.contains(".mp4")) {
            bestUrl = rawUrl;
            bestBitrate = 0;
        }
        if (!bestUrl.isEmpty()) {
            videos.add(bestUrl);
            bitrates.add(Math.max(0, bestBitrate));
        }
    }

    private static Extractor.ExtractorException fxHttpError(int code) {
        if (code == 401 || code == 403) {
            return new Extractor.ExtractorException(
                    "FxTwitter 备用接口拒绝访问（HTTP " + code + "），帖子可能受保护或不可见；本工具不绕过限制");
        }
        if (code == 404) {
            return new Extractor.ExtractorException("FxTwitter 备用接口：X 帖子不存在或已删除（HTTP 404）");
        }
        if (code == 429) {
            return new Extractor.ExtractorException("FxTwitter 备用接口触发频率限制（HTTP 429），请稍后重试");
        }
        return new Extractor.ExtractorException("FxTwitter 备用接口请求失败（HTTP " + code + "）");
    }

    private static ContentItem buildItem(String text, String authorName, String authorScreen,
                                         String createdAt, List<String> photos, List<String> videos,
                                         List<Integer> bitrates, boolean animatedGif, int durationMs,
                                         String tweetId, String screenName, Extractor.Logger logger) {
        String handle = authorScreen == null ? "" : authorScreen.trim();
        if (handle.startsWith("@")) handle = handle.substring(1);
        if (handle.isEmpty() && screenName != null) handle = screenName.trim();
        String displayAuthor = authorName == null ? "" : authorName.trim();
        String canonical = handle.isEmpty()
                ? "https://x.com/i/status/" + tweetId
                : "https://x.com/" + handle + "/status/" + tweetId;
        ContentItem item = new ContentItem();
        item.id = tweetId;
        item.platform = ContentItem.PLATFORM_XGIF;
        if (!videos.isEmpty()) {
            item.kind = ContentItem.KIND_VIDEO;
            item.videoUrls = new ArrayList<>(videos);
        } else if (!photos.isEmpty()) {
            item.kind = ContentItem.KIND_NOTE;
            item.imageUrls = new ArrayList<>(photos);
            for (String photo : photos) {
                List<String> one = new ArrayList<>();
                one.add(photo);
                item.imageCandidates.add(one);
            }
        } else {
            item.kind = ContentItem.KIND_TEXT;
        }
        String title = text == null ? "" : text.replaceAll("\s+", " ").trim();
        if (title.isEmpty()) title = "X 帖子 " + tweetId;
        if (title.length() > 80) title = title.substring(0, 80);
        item.title = title;
        item.author = displayAuthor.isEmpty() ? handle
                : (handle.isEmpty() ? displayAuthor : displayAuthor + " (@" + handle + ")");
        item.sourceUrl = canonical;
        item.coverUrl = photos.isEmpty() ? "" : photos.get(0);
        item.durationMs = durationMs;
        try {
            item.extra.put("site_name", "X (Twitter) / XGIF");
            item.extra.put("host", "x.com");
            item.extra.put("description", text == null ? "" : text);
            item.extra.put("content_text", text == null || text.isEmpty() ? title : text);
            item.extra.put("page_title", title);
            item.extra.put("platform_name", "XGIF");
            item.extra.put("xgif", true);
            item.extra.put("xgif_animated_gif", animatedGif);
            item.extra.put("tweet_id", tweetId);
            item.extra.put("tweet_url", canonical);
            item.extra.put("published_at", createdAt == null ? "" : createdAt);
            // X 的 pbs.twimg.com / video.twimg.com 公开媒体 CDN 不需要 Referer；不写入 download_referer，
            // 下载端使用桌面 UA 直接请求，避免部分网络下带 x.com Referer 触发 403。
            item.extra.put("photo_count", photos.size());
            item.extra.put("video_count", videos.size());
            item.extra.put("media_bitrates", new JSONArray(bitrates));
        } catch (Exception ignored) {
            // JSONObject.put with non-null primitives/arrays does not fail in practice.
        }
        log(logger, "XGIF 解析成功：" + item.kind + "，图片 " + photos.size()
                + "，视频/动图 " + videos.size() + (animatedGif ? "（animated_gif → 将生成 GIF）" : ""));
        return item;
    }

    private static String extractFirstUrl(String text) {
        if (text == null) return "";
        Matcher matcher = URL_PATTERN.matcher(text.trim());
        return matcher.find() ? matcher.group() : "";
    }

    private static String https(String url) {
        if (url == null) return "";
        String value = url.trim();
        if (value.startsWith("//")) return "https:" + value;
        if (value.startsWith("http://")) return "https://" + value.substring(7);
        return value;
    }

    private static List<String> dedupe(List<String> values) {
        Set<String> set = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isEmpty() && value.startsWith("http")) set.add(value);
        }
        return new ArrayList<>(set);
    }

    private static void log(Extractor.Logger logger, String message) {
        if (logger != null) logger.log(message);
    }
}
