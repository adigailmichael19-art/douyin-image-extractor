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
        String apiBase = "https://cdn.syndication.twimg.com/tweet-result";
        String lang = "zh-cn";
        int timeoutMs = 15000;

        Config() {
        }

        Config(String apiBase, String lang, int timeoutMs) {
            this.apiBase = apiBase;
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
                        "该 X 帖子不可公开访问（HTTP " + code + "），可能来自受保护账号；本工具不绕过限制");
            }
            if (code == 404) {
                throw new Extractor.ExtractorException("X 帖子不存在或已删除（HTTP 404）");
            }
            if (code == 429) {
                throw new Extractor.ExtractorException("X 公开接口触发频率限制（HTTP 429），请稍后重试");
            }
            throw new Extractor.ExtractorException("X 公开接口请求失败（HTTP " + code + "）");
        } catch (java.io.IOException e) {
            throw new Extractor.ExtractorException("X 公开接口网络失败: "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
        }
        if (body == null || body.trim().isEmpty()) {
            throw new Extractor.ExtractorException("X 公开接口返回为空（帖子可能不可见或被风控拦截）");
        }
        JSONObject root;
        try {
            root = new JSONObject(body);
        } catch (Exception e) {
            throw new Extractor.ExtractorException("X 公开接口返回非 JSON 数据");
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
        String canonical = authorScreen.isEmpty()
                ? "https://x.com/i/status/" + tweetId
                : "https://x.com/" + authorScreen + "/status/" + tweetId;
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
        String title = text.replaceAll("\\s+", " ").trim();
        if (title.isEmpty()) title = "X 帖子 " + tweetId;
        if (title.length() > 80) title = title.substring(0, 80);
        item.title = title;
        item.author = authorName.isEmpty() ? authorScreen
                : (authorScreen.isEmpty() ? authorName : authorName + " (@" + authorScreen + ")");
        item.sourceUrl = canonical;
        item.coverUrl = photos.isEmpty() ? "" : photos.get(0);
        item.durationMs = durationMs;
        try {
            item.extra.put("site_name", "X (Twitter) / XGIF");
            item.extra.put("host", "x.com");
            item.extra.put("description", text);
            item.extra.put("content_text", text.isEmpty() ? title : text);
            item.extra.put("page_title", title);
            item.extra.put("platform_name", "XGIF");
            item.extra.put("xgif", true);
            item.extra.put("xgif_animated_gif", animatedGif);
            item.extra.put("tweet_id", tweetId);
            item.extra.put("tweet_url", canonical);
            item.extra.put("published_at", createdAt);
            item.extra.put("download_referer", "https://x.com/");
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
