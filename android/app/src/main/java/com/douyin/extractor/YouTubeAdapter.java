package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;

import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.06 YouTube 视频提取适配器（独立平台适配层，页面只消费 ContentItem）。
 *
 * 默认只请求公开 watch 页面并解析其中内嵌的 ytInitialPlayerResponse（不登录、不写 Cookie、
 * 不提交任何 API Key）；也可由调用方在 Config 中本地配置公开 InnerTube 客户端 key 作为备用，
 * 项目源码与仓库默认不包含任何密钥。
 *
 * 仅读取公开可播放视频的元数据与带音轨渐进式 MP4（常见 360p / 720p）：
 * - 不绕过年龄/会员/地区/版权限制，不处理登录墙或验证码；
 * - 不破解 signatureCipher / 签名参数 / PO Token，不下载 DRM（Widevine 等）受保护流；
 * - 不下载无音轨的分离视频流，也无法合并分离音视频；受限时明确报错并提示遵守平台规则与版权要求。
 */
final class YouTubeAdapter {
    static final String PLATFORM = ContentItem.PLATFORM_YOUTUBE;
    static final String DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/124.0 Safari/537.36";

    static final class Config {
        String playerApiBase = "https://www.youtube.com/youtubei/v1/player";
        String watchBase = "https://www.youtube.com/watch";
        /** 默认留空：项目不提交任何 API Key；需要时由调用方本地配置公开客户端 key。 */
        String androidApiKey = "";
        String iosApiKey = "";
        String hl = "zh-CN";
        String gl = "US";
        int timeoutMs = 20000;

        Config() {
        }

        Config(String playerApiBase, String watchBase, int timeoutMs) {
            this.playerApiBase = playerApiBase;
            this.watchBase = watchBase;
            this.timeoutMs = timeoutMs;
        }

        Config(String playerApiBase, String watchBase, String androidApiKey,
               String iosApiKey, int timeoutMs) {
            this.playerApiBase = playerApiBase;
            this.watchBase = watchBase;
            this.androidApiKey = androidApiKey;
            this.iosApiKey = iosApiKey;
            this.timeoutMs = timeoutMs;
        }
    }

    private static final class ClientProfile {
        final String clientName;
        final String clientVersion;
        final String clientId;
        final String userAgent;
        final String apiKey;
        final boolean android;
        final boolean ios;

        ClientProfile(String clientName, String clientVersion, String clientId,
                      String userAgent, String apiKey, boolean android, boolean ios) {
            this.clientName = clientName;
            this.clientVersion = clientVersion;
            this.clientId = clientId;
            this.userAgent = userAgent;
            this.apiKey = apiKey;
            this.android = android;
            this.ios = ios;
        }
    }

    private static final class FormatInfo {
        int itag;
        String url;
        String mimeType;
        String qualityLabel;
        int width;
        int height;
        int bitrate;
        long contentLength;
        boolean hasAudio;
    }

    private static final Pattern YOUTU_BE = Pattern.compile(
            "(?i)youtu\\.be/([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])");
    private static final Pattern YOUTUBE_ID = Pattern.compile(
            "(?i)youtube(?:-nocookie)?\\.com/(?:watch/?\\?(?:[^\\s#]*&)?v=|shorts/|embed/|live/|v/)"
                    + "([A-Za-z0-9_-]{11})(?![A-Za-z0-9_-])");

    private YouTubeAdapter() {
    }

    static boolean matches(String text) {
        return !extractVideoId(text).isEmpty();
    }

    /** 从 watch?v=ID / youtu.be/ID / shorts/ID / embed/ID / live/ID / music.youtube.com 提取 11 位视频 ID。 */
    static String extractVideoId(String rawText) {
        if (rawText == null || rawText.isEmpty()) return "";
        Matcher be = YOUTU_BE.matcher(rawText);
        if (be.find()) return be.group(1);
        Matcher watch = YOUTUBE_ID.matcher(rawText);
        if (watch.find()) return watch.group(1);
        return "";
    }

    static ContentItem extract(String rawText, Config config, Extractor.Logger logger)
            throws Exception {
        Config cfg = config == null ? new Config() : config;
        String videoId = extractVideoId(rawText);
        if (videoId.isEmpty()) {
            throw new Extractor.ExtractorException("这不是 YouTube 视频链接（支持 watch?v= / youtu.be / shorts / live / embed）");
        }
        log(logger, "YouTube 解析: videoId=" + videoId);
        List<String> errors = new ArrayList<>();

        // 1) 可选：仅当调用方本地配置了公开客户端 key 时，尝试 InnerTube 公开 player 端点。
        List<ClientProfile> profiles = clientProfiles(cfg);
        boolean hasInnerTube = false;
        for (ClientProfile profile : profiles) {
            if (profile.apiKey == null || profile.apiKey.trim().isEmpty()) continue;
            hasInnerTube = true;
            log(logger, "  尝试公开客户端: " + profile.clientName);
            try {
                PlayerResponse parsed = requestPlayer(cfg, profile, videoId);
                if (!parsed.playabilityOk) {
                    errors.add(parsed.error);
                    log(logger, "  " + profile.clientName + " 不可用: " + parsed.error);
                    continue;
                }
                ContentItem item = buildItem(videoId, parsed, logger);
                if (item != null) return item;
                errors.add(parsed.error);
                log(logger, "  " + profile.clientName + " 无可用带音轨 MP4: " + parsed.error);
            } catch (HttpStatusException e) {
                String msg = "YouTube 公开接口请求失败（HTTP " + e.getStatusCode() + "）"
                        + (e.getStatusCode() == 401 || e.getStatusCode() == 403
                        ? "，可能受地区/风控限制；本工具不绕过限制" : "");
                errors.add(msg);
                log(logger, "  " + profile.clientName + ": " + msg);
            } catch (IOException e) {
                String msg = "YouTube 公开接口网络失败: " + safeMessage(e);
                errors.add(msg);
                log(logger, "  " + profile.clientName + ": " + msg);
            } catch (Extractor.ExtractorException e) {
                errors.add(e.getMessage());
                log(logger, "  " + profile.clientName + ": " + e.getMessage());
            } catch (Exception e) {
                String msg = "YouTube 公开接口返回异常数据: " + safeMessage(e);
                errors.add(msg);
                log(logger, "  " + profile.clientName + ": " + msg);
            }
        }
        if (!hasInnerTube) {
            log(logger, "  使用公开 watch 页面解析（默认不携带 API Key）");
        }

        // 2) 默认/回退：公开 watch 页面内嵌的 ytInitialPlayerResponse，无需任何 API Key。
        try {
            PlayerResponse parsed = requestWatchPage(cfg, videoId);
            if (!parsed.playabilityOk) {
                errors.add(parsed.error);
                log(logger, "  公开页面不可用: " + parsed.error);
            } else {
                ContentItem item = buildItem(videoId, parsed, logger);
                if (item != null) return item;
                errors.add(parsed.error);
                log(logger, "  公开页面无可用带音轨 MP4: " + parsed.error);
            }
        } catch (HttpStatusException e) {
            String msg = "YouTube 公开页面请求失败（HTTP " + e.getStatusCode() + "）"
                    + (e.getStatusCode() == 401 || e.getStatusCode() == 403
                    ? "，可能受地区/风控限制；本工具不绕过限制" : "");
            errors.add(msg);
            log(logger, "  公开页面: " + msg);
        } catch (IOException e) {
            String msg = "YouTube 公开页面网络失败: " + safeMessage(e);
            errors.add(msg);
            log(logger, "  公开页面: " + msg);
        } catch (Extractor.ExtractorException e) {
            errors.add(e.getMessage());
            log(logger, "  公开页面: " + e.getMessage());
        } catch (Exception e) {
            String msg = "YouTube 公开页面返回异常数据: " + safeMessage(e);
            errors.add(msg);
            log(logger, "  公开页面: " + msg);
        }
        throw new Extractor.ExtractorException(summarizeErrors(errors)
                + "。仅支持公开可访问且带音轨的渐进式 MP4 视频，请遵守平台规则与版权要求；本工具不绕过登录、付费、DRM 或风控限制");
    }

    private static String safeMessage(Exception e) {
        String msg = e.getMessage();
        return msg == null || msg.trim().isEmpty() ? e.getClass().getSimpleName() : msg;
    }

    private static String summarizeErrors(List<String> errors) {
        if (errors.isEmpty()) return "YouTube 公开内容解析失败";
        for (String error : errors) {
            if (isSpecificRestriction(error)) return error;
        }
        return errors.get(errors.size() - 1);
    }

    private static boolean isSpecificRestriction(String error) {
        if (error == null) return false;
        return error.contains("登录") || error.contains("年龄") || error.contains("DRM")
                || error.contains("签名") || error.contains("不可用") || error.contains("直播")
                || error.contains("未找到") || error.contains("未获取到") || error.contains("未在公开页面");
    }

    private static List<ClientProfile> clientProfiles(Config cfg) {
        List<ClientProfile> out = new ArrayList<>();
        out.add(new ClientProfile("ANDROID", "19.35.36", "3",
                "com.google.android.youtube/19.35.36 (Linux; U; Android 11) gzip",
                cfg.androidApiKey, true, false));
        out.add(new ClientProfile("IOS", "19.29.1", "5",
                "com.google.ios.youtube/19.29.1 (iPhone16,2; U; CPU iOS 17_5_1 like Mac OS X;)",
                cfg.iosApiKey, false, true));
        return out;
    }

    private static final class PlayerResponse {
        boolean playabilityOk;
        String error = "";
        JSONObject root;
    }

    private static PlayerResponse parsePlayerJson(String text) throws Exception {
        if (text == null || text.trim().isEmpty()) {
            throw new Extractor.ExtractorException("YouTube 公开接口返回为空");
        }
        JSONObject root;
        try {
            root = new JSONObject(text);
        } catch (Exception e) {
            throw new Extractor.ExtractorException("YouTube 公开接口返回非 JSON 数据");
        }
        PlayerResponse result = new PlayerResponse();
        result.root = root;
        JSONObject playability = root.optJSONObject("playabilityStatus");
        String status = playability == null ? "" : playability.optString("status", "");
        String reason = playability == null ? "" : playability.optString("reason", "");
        if ("OK".equalsIgnoreCase(status)) {
            result.playabilityOk = true;
            return result;
        }
        result.playabilityOk = false;
        result.error = playabilityError(status, reason);
        return result;
    }

    private static PlayerResponse requestPlayer(Config cfg, ClientProfile profile, String videoId)
            throws Exception {
        JSONObject client = new JSONObject();
        client.put("clientName", profile.clientName);
        client.put("clientVersion", profile.clientVersion);
        client.put("hl", cfg.hl == null || cfg.hl.isEmpty() ? "zh-CN" : cfg.hl);
        client.put("gl", cfg.gl == null || cfg.gl.isEmpty() ? "US" : cfg.gl);
        if (profile.android) {
            client.put("androidSdkVersion", 30);
            client.put("osName", "Android");
            client.put("osVersion", "11");
        }
        if (profile.ios) {
            client.put("deviceMake", "Apple");
            client.put("deviceModel", "iPhone16,2");
            client.put("osName", "iPhone");
            client.put("osVersion", "17.5.1.21F90");
        }
        JSONObject context = new JSONObject().put("client", client);
        JSONObject body = new JSONObject()
                .put("context", context)
                .put("videoId", videoId);
        String base = cfg.playerApiBase;
        String key = URLEncoder.encode(profile.apiKey.trim(), StandardCharsets.UTF_8.name());
        String url = base + (base.contains("?") ? "&" : "?") + "key=" + key + "&prettyPrint=false";
        Connection.Response response = Jsoup.connect(url)
                .userAgent(profile.userAgent)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("X-YouTube-Client-Name", profile.clientId)
                .header("X-YouTube-Client-Version", profile.clientVersion)
                .header("Origin", "https://www.youtube.com")
                .header("Referer", "https://www.youtube.com/")
                .requestBody(body.toString())
                .method(Connection.Method.POST)
                .timeout(cfg.timeoutMs)
                .ignoreContentType(true)
                .followRedirects(true)
                .execute();
        return parsePlayerJson(response.body());
    }

    private static PlayerResponse requestWatchPage(Config cfg, String videoId) throws Exception {
        String base = cfg.watchBase == null || cfg.watchBase.isEmpty()
                ? "https://www.youtube.com/watch" : cfg.watchBase;
        String hl = URLEncoder.encode(cfg.hl == null || cfg.hl.isEmpty() ? "zh-CN" : cfg.hl,
                StandardCharsets.UTF_8.name());
        String gl = URLEncoder.encode(cfg.gl == null || cfg.gl.isEmpty() ? "US" : cfg.gl,
                StandardCharsets.UTF_8.name());
        String url = base + (base.contains("?") ? "&" : "?") + "v=" + videoId
                + "&hl=" + hl + "&gl=" + gl;
        Connection.Response response = Jsoup.connect(url)
                .userAgent(DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .timeout(cfg.timeoutMs)
                .ignoreContentType(true)
                .followRedirects(true)
                .execute();
        String html = response.body();
        JSONObject root = extractInitialPlayerResponse(html);
        if (root == null) {
            throw new Extractor.ExtractorException(
                    "未在公开页面中找到视频数据（可能需要同意条款、登录或受地区限制），本工具不绕过限制");
        }
        PlayerResponse result = new PlayerResponse();
        result.root = root;
        JSONObject playability = root.optJSONObject("playabilityStatus");
        String status = playability == null ? "" : playability.optString("status", "");
        String reason = playability == null ? "" : playability.optString("reason", "");
        if ("OK".equalsIgnoreCase(status)) {
            result.playabilityOk = true;
            return result;
        }
        result.playabilityOk = false;
        result.error = playabilityError(status, reason);
        return result;
    }

    /** 从 watch HTML 提取 ytInitialPlayerResponse 对应的 JSON 对象（括号配对 + 字符串转义处理）。 */
    static JSONObject extractInitialPlayerResponse(String html) {
        if (html == null || html.isEmpty()) return null;
        String marker = "ytInitialPlayerResponse";
        int from = 0;
        while (true) {
            int pos = html.indexOf(marker, from);
            if (pos < 0) return null;
            int limit = Math.min(html.length(), pos + 260);
            int brace = -1;
            for (int i = pos + marker.length(); i < limit; i++) {
                char c = html.charAt(i);
                if (c == '{') {
                    brace = i;
                    break;
                }
                if (c == ';' || c == '<') break;
            }
            if (brace >= 0) {
                String json = balancedObjectAt(html, brace);
                if (json != null) {
                    try {
                        return new JSONObject(json);
                    } catch (Exception ignored) {
                        // 试下一个匹配位置
                    }
                }
            }
            from = pos + marker.length();
        }
    }

    private static String balancedObjectAt(String text, int start) {
        int depth = 0;
        boolean inString = false;
        boolean escaped = false;
        for (int i = start; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (escaped) {
                    escaped = false;
                } else if (c == '\\') {
                    escaped = true;
                } else if (c == '"') {
                    inString = false;
                }
                continue;
            }
            if (c == '"') {
                inString = true;
            } else if (c == '{') {
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0) {
                    return text.substring(start, i + 1);
                }
            }
        }
        return null;
    }

    private static String playabilityError(String status, String reason) {
        String detail = reason == null || reason.trim().isEmpty() ? "" : "：" + reason.trim();
        String upper = status == null ? "" : status.toUpperCase(Locale.ROOT);
        if ("LOGIN_REQUIRED".equals(upper)) {
            return "该 YouTube 视频需要登录或身份验证（" + status + detail
                    + "），可能为年龄限制、会员、私密或风控视频；本工具不绕过限制";
        }
        if ("AGE_VERIFICATION_REQUIRED".equals(upper)) {
            return "该 YouTube 视频需要年龄验证（" + status + detail + "），本工具不绕过限制";
        }
        if ("UNPLAYABLE".equals(upper) || "ERROR".equals(upper)) {
            return "该 YouTube 视频不可用（" + status + detail + "）";
        }
        if ("LIVE_STREAM_OFFLINE".equals(upper)) {
            return "该 YouTube 直播未开始或已结束（" + status + detail + "）";
        }
        return "YouTube 拒绝播放（" + (status.isEmpty() ? "未知状态" : status) + detail + "）";
    }

    private static ContentItem buildItem(String videoId, PlayerResponse parsed,
                                         Extractor.Logger logger) {
        JSONObject root = parsed.root;
        JSONObject details = root.optJSONObject("videoDetails");
        JSONObject micro = root.optJSONObject("microformat");
        JSONObject playerMicro = micro == null ? null : micro.optJSONObject("playerMicroformatRenderer");
        if (details == null && playerMicro == null) {
            parsed.error = "YouTube 返回缺少视频详情";
            return null;
        }
        // 1.061：videoDetails 缺失/字段不全时，用公开播放器 microformat 兜底，提升老页面/精简响应解析成功率。
        String title = details == null ? "" : details.optString("title", "").trim();
        if (title.isEmpty() && playerMicro != null) {
            title = readPlayerText(playerMicro.opt("title"));
        }
        if (title.isEmpty()) title = "YouTube 视频 " + videoId;
        String author = details == null ? "" : details.optString("author", "").trim();
        if (author.isEmpty() && playerMicro != null) {
            author = playerMicro.optString("ownerChannelName", "").trim();
        }
        String channelId = details == null ? "" : details.optString("channelId", "").trim();
        if (channelId.isEmpty() && playerMicro != null) {
            channelId = playerMicro.optString("externalChannelId", "").trim();
        }
        long lengthSeconds = details == null ? 0L : parseLong(details.optString("lengthSeconds", "0"));
        if (lengthSeconds <= 0 && playerMicro != null) {
            lengthSeconds = parseLong(playerMicro.optString("lengthSeconds", "0"));
        }
        long durationMs = lengthSeconds > 0 ? lengthSeconds * 1000L : 0L;
        String description = details == null ? "" : details.optString("shortDescription", "").trim();
        if (description.isEmpty() && playerMicro != null) {
            description = readPlayerText(playerMicro.opt("description"));
        }
        String viewCount = details == null ? "" : details.optString("viewCount", "").trim();
        if (viewCount.isEmpty() && playerMicro != null) {
            viewCount = playerMicro.optString("viewCount", "").trim();
        }
        boolean liveContent = details != null && details.optBoolean("isLiveContent", false);
        if (liveContent && (details.optBoolean("isLive", false) || details.optBoolean("isLiveNow", false))) {
            parsed.error = "暂不支持正在进行的 YouTube 直播流";
            return null;
        }
        JSONObject liveBroadcast = playerMicro == null ? null
                : playerMicro.optJSONObject("liveBroadcastDetails");
        if (liveBroadcast != null && liveBroadcast.optBoolean("isLiveNow", false)) {
            parsed.error = "暂不支持正在进行的 YouTube 直播流";
            return null;
        }
        String thumbnail = chooseThumbnail(details == null ? null : details.optJSONObject("thumbnail"),
                videoId);
        String publishedAt = "";
        if (playerMicro != null) {
            publishedAt = playerMicro.optString("uploadDate",
                    playerMicro.optString("publishDate", "")).trim();
        }

        JSONObject streaming = root.optJSONObject("streamingData");
        List<FormatInfo> muxed = new ArrayList<>();
        JSONArray available = new JSONArray();
        boolean drmPresent = false;
        boolean cipherPresent = false;
        if (streaming != null) {
            JSONArray formats = streaming.optJSONArray("formats");
            JSONArray adaptive = streaming.optJSONArray("adaptiveFormats");
            if (formats != null) {
                for (int i = 0; i < formats.length(); i++) {
                    JSONObject fmt = formats.optJSONObject(i);
                    if (fmt == null) continue;
                    boolean drm = hasDrm(fmt);
                    if (drm) drmPresent = true;
                    JSONObject info = describeFormat(fmt, "muxed", drm);
                    if (info != null) available.put(info);
                    if (drm) continue;
                    String url = fmt.optString("url", "");
                    if (url.isEmpty()) {
                        if (fmt.has("signatureCipher") || fmt.has("cipher")) cipherPresent = true;
                        continue;
                    }
                    FormatInfo parsedFormat = parseMuxedMp4(fmt, url);
                    if (parsedFormat != null) muxed.add(parsedFormat);
                }
            }
            if (adaptive != null) {
                for (int i = 0; i < adaptive.length(); i++) {
                    JSONObject fmt = adaptive.optJSONObject(i);
                    if (fmt == null) continue;
                    boolean drm = hasDrm(fmt);
                    if (drm) drmPresent = true;
                    JSONObject info = describeFormat(fmt, "adaptive", drm);
                    if (info != null) available.put(info);
                    if (drm) continue;
                    String url = fmt.optString("url", "");
                    if (url.isEmpty()) {
                        if (fmt.has("signatureCipher") || fmt.has("cipher")) cipherPresent = true;
                        continue;
                    }
                    // 少数返回会把带音轨 MP4 放在 adaptiveFormats；只有 mime 同时含视频+音频时才接受。
                    FormatInfo parsedFormat = parseMuxedMp4(fmt, url);
                    if (parsedFormat != null) muxed.add(parsedFormat);
                }
            }
        }
        if (muxed.isEmpty()) {
            if (drmPresent) {
                parsed.error = "该 YouTube 视频受 DRM 保护，本工具不绕过限制";
            } else if (cipherPresent) {
                parsed.error = "该 YouTube 视频的公开流需要签名解密或 PO Token，本工具不绕过平台限制";
            } else if (streaming == null) {
                parsed.error = "未获取到公开的视频流（可能需要登录、购买/租借或受地区/版权限制）";
            } else {
                parsed.error = "未找到带音轨的公开 MP4 流（该视频可能只提供分离音视频流或直播流）";
            }
            return null;
        }
        Collections.sort(muxed, new Comparator<FormatInfo>() {
            @Override
            public int compare(FormatInfo a, FormatInfo b) {
                if (a.height != b.height) return Integer.compare(b.height, a.height);
                if (a.bitrate != b.bitrate) return Integer.compare(b.bitrate, a.bitrate);
                return Integer.compare(a.itag, b.itag);
            }
        });
        List<String> candidates = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        FormatInfo best = muxed.get(0);
        for (FormatInfo fi : muxed) {
            if (fi.url != null && !fi.url.isEmpty() && seen.add(fi.url)) {
                candidates.add(fi.url);
                if (candidates.size() >= 6) break;
            }
        }
        if (candidates.isEmpty()) {
            parsed.error = "未找到可直接下载的公开 MP4 地址";
            return null;
        }
        JSONArray keywords = details == null ? null : details.optJSONArray("keywords");
        String category = playerMicro == null ? "" : playerMicro.optString("category", "").trim();
        String channelUrl = playerMicro == null ? "" : playerMicro.optString("ownerProfileUrl", "").trim();
        String canonical = "https://www.youtube.com/watch?v=" + videoId;
        ContentItem item = new ContentItem();
        item.id = videoId;
        item.platform = ContentItem.PLATFORM_YOUTUBE;
        item.kind = ContentItem.KIND_VIDEO;
        item.title = title;
        item.author = author;
        item.authorId = channelId;
        item.sourceUrl = canonical;
        item.coverUrl = thumbnail;
        item.videoUrls = new ArrayList<>(candidates);
        item.durationMs = durationMs;
        try {
            if (!viewCount.isEmpty()) item.stats.put("view_count", parseLong(viewCount));
            String body = description;
            if (body.isEmpty()) {
                body = buildSummary(title, author, durationMs, best.qualityLabel, canonical);
            }
            item.extra.put("site_name", "YouTube");
            item.extra.put("host", "www.youtube.com");
            item.extra.put("description", description.isEmpty() ? body : description);
            item.extra.put("content_text", body);
            item.extra.put("page_title", title);
            item.extra.put("platform_name", "YouTube");
            item.extra.put("youtube", true);
            item.extra.put("video_id", videoId);
            item.extra.put("watch_url", canonical);
            item.extra.put("channel_id", channelId);
            item.extra.put("thumbnail_url", thumbnail);
            item.extra.put("published_at", publishedAt);
            item.extra.put("duration_seconds", lengthSeconds);
            item.extra.put("quality_label", best.qualityLabel);
            item.extra.put("format_itag", best.itag);
            item.extra.put("mime_type", best.mimeType);
            item.extra.put("available_formats", available);
            if (keywords != null && keywords.length() > 0) item.extra.put("keywords", keywords);
            if (!category.isEmpty()) item.extra.put("category", category);
            if (!channelUrl.isEmpty()) item.extra.put("channel_url", https(channelUrl));
            if (details == null) item.extra.put("metadata_source", "microformat");
            // googlevideo 直链不需要 Referer；不写入 download_referer，下载端使用桌面 UA 直接请求。
        } catch (Exception ignored) {
            // JSONObject.put with primitives / JSONArray does not fail in practice.
        }
        log(logger, "YouTube 解析成功：" + title + " / " + author + "，可用带音轨 MP4 "
                + muxed.size() + " 个，优选 " + best.qualityLabel
                + (best.bitrate > 0 ? "（" + (best.bitrate / 1000) + " kbps）" : ""));
        return item;
    }

    private static String buildSummary(String title, String author, long durationMs,
                                       String quality, String canonical) {
        StringBuilder sb = new StringBuilder();
        sb.append("视频标题：").append(title).append('\n');
        if (author != null && !author.isEmpty()) sb.append("作者：").append(author).append('\n');
        sb.append("时长：").append(formatDuration(durationMs)).append('\n');
        if (quality != null && !quality.isEmpty()) sb.append("清晰度：").append(quality).append('\n');
        sb.append("来源：").append(canonical).append('\n');
        sb.append("说明：仅提取公开可访问且带音轨的渐进式 MP4；请遵守 YouTube 平台规则与版权要求。");
        return sb.toString();
    }

    private static String formatDuration(long durationMs) {
        long total = Math.max(0L, durationMs / 1000L);
        long h = total / 3600;
        long m = (total % 3600) / 60;
        long s = total % 60;
        return h > 0 ? String.format(Locale.ROOT, "%d:%02d:%02d", h, m, s)
                : String.format(Locale.ROOT, "%d:%02d", m, s);
    }

    private static String readPlayerText(Object node) {
        if (node == null) return "";
        if (node instanceof String) return ((String) node).trim();
        if (node instanceof JSONObject) {
            JSONObject object = (JSONObject) node;
            String simple = object.optString("simpleText", "").trim();
            if (!simple.isEmpty()) return simple;
            JSONArray runs = object.optJSONArray("runs");
            if (runs != null) {
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < runs.length(); i++) {
                    JSONObject run = runs.optJSONObject(i);
                    if (run != null) sb.append(run.optString("text", ""));
                }
                return sb.toString().trim();
            }
        }
        return "";
    }

    private static boolean hasDrm(JSONObject fmt) {
        Object drm = fmt.opt("drmInfos");
        if (drm instanceof JSONArray) return ((JSONArray) drm).length() > 0;
        if (drm instanceof JSONObject) return ((JSONObject) drm).length() > 0;
        Object license = fmt.opt("licenseInfos");
        if (license instanceof JSONArray) return ((JSONArray) license).length() > 0;
        return false;
    }

    private static FormatInfo parseMuxedMp4(JSONObject fmt, String url) {
        String mime = fmt.optString("mimeType", "").toLowerCase(Locale.ROOT);
        if (!mime.contains("video/mp4")) return null;
        String protocol = fmt.optString("protocol", "").toLowerCase(Locale.ROOT);
        if (protocol.contains("m3u8") || protocol.contains("dash")) return null;
        boolean hasAudio = mime.contains("mp4a") || fmt.has("audioQuality")
                || fmt.has("audioSampleRate") || fmt.has("audioChannels");
        if (!hasAudio) return null;
        FormatInfo info = new FormatInfo();
        info.itag = fmt.optInt("itag", 0);
        info.url = url;
        info.mimeType = mime;
        info.qualityLabel = fmt.optString("qualityLabel", fmt.optString("quality", ""));
        info.width = fmt.optInt("width", 0);
        info.height = fmt.optInt("height", 0);
        info.bitrate = fmt.optInt("bitrate", fmt.optInt("averageBitrate", 0));
        info.contentLength = parseLong(fmt.optString("contentLength", "0"));
        info.hasAudio = true;
        return info;
    }

    private static JSONObject describeFormat(JSONObject fmt, String bucket, boolean drm) {
        String mime = fmt.optString("mimeType", "").toLowerCase(Locale.ROOT);
        if (!mime.contains("video/") && !mime.contains("audio/")) return null;
        JSONObject out = new JSONObject();
        try {
            out.put("bucket", bucket);
            out.put("itag", fmt.optInt("itag", 0));
            out.put("mime_type", mime);
            out.put("quality_label", fmt.optString("qualityLabel", fmt.optString("quality", "")));
            out.put("width", fmt.optInt("width", 0));
            out.put("height", fmt.optInt("height", 0));
            out.put("bitrate", fmt.optInt("bitrate", fmt.optInt("averageBitrate", 0)));
            out.put("has_audio", mime.contains("mp4a") || fmt.has("audioQuality")
                    || fmt.has("audioSampleRate") || fmt.has("audioChannels"));
            out.put("direct_url", !fmt.optString("url", "").isEmpty());
            out.put("drm", drm);
        } catch (Exception ignored) {
            // primitives only
        }
        return out;
    }

    private static String chooseThumbnail(JSONObject thumbnail, String videoId) {
        String best = "";
        int bestWidth = -1;
        if (thumbnail != null) {
            JSONArray arr = thumbnail.optJSONArray("thumbnails");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject entry = arr.optJSONObject(i);
                    if (entry == null) continue;
                    String url = https(entry.optString("url", ""));
                    if (url.isEmpty()) continue;
                    int width = entry.optInt("width", 0);
                    if (width > bestWidth) {
                        bestWidth = width;
                        best = url;
                    }
                }
            }
        }
        return best.isEmpty() ? "https://i.ytimg.com/vi/" + videoId + "/hqdefault.jpg" : best;
    }

    private static String https(String url) {
        if (url == null) return "";
        String value = url.trim();
        if (value.startsWith("//")) return "https:" + value;
        if (value.startsWith("http://")) return "https://" + value.substring(7);
        return value;
    }

    private static long parseLong(String value) {
        if (value == null || value.trim().isEmpty()) return 0L;
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static void log(Extractor.Logger logger, String message) {
        if (logger != null) logger.log(message);
    }
}
