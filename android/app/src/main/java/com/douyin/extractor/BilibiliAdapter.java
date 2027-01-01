package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * B 站公开内容适配器：BV/av 视频基础信息 + 公开 playurl 码流 + UP 主投稿分页。
 * 仅访问公开页面/接口，不绕过登录、付费、地区限制或风控验证。
 */
final class BilibiliAdapter {

    static final String PLATFORM = ContentItem.PLATFORM_BILIBILI;
    private static final Pattern URL_PATTERN =
            Pattern.compile("https?://[^\\s，。；、“”‘’）)】]+");
    private static final Pattern BV_PATTERN = Pattern.compile("BV[0-9A-Za-z]{10}");
    private static final Pattern AV_PATTERN =
            Pattern.compile("(?:/video/av|\\bav)(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SPACE_PATTERN =
            Pattern.compile("space\\.bilibili\\.com/(\\d+)");

    private static final String UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";
    private static final String CANONICAL_WEB = "https://www.bilibili.com";

    static final class Config {
        String apiBase = "https://api.bilibili.com";
        String webBase = "https://www.bilibili.com";
        String spaceBase = "https://space.bilibili.com";
        int playQn = 64;
        int timeoutMs = 15000;
    }

    private static final class HttpResponse {
        int code;
        String body;
        String finalUrl;
    }

    private BilibiliAdapter() {
    }

    static boolean matches(String text) {
        String low = text == null ? "" : text.toLowerCase(Locale.ROOT);
        return low.contains("bilibili.com") || low.contains("b23.tv")
                || low.contains("bili2233.cn");
    }

    static boolean isAccountLink(String text) {
        return text != null && SPACE_PATTERN.matcher(text).find();
    }

    static String extractFirstUrl(String text) {
        Matcher matcher = URL_PATTERN.matcher(text == null ? "" : text.trim());
        return matcher.find() ? matcher.group(0) : "";
    }

    static ContentItem extract(String rawText, String cookie, Config config, Extractor.Logger logger)
            throws Exception {
        String url = extractFirstUrl(rawText);
        if (url.isEmpty()) {
            throw new Extractor.ExtractorException("内容中没有找到 http(s) 链接");
        }
        if (isAccountLink(url)) {
            throw new Extractor.ExtractorException("这是 B 站账号主页链接，请使用账号批量提取");
        }
        String[] ident = resolveId(url, cookie, config, logger);
        String query = "bvid".equals(ident[0])
                ? "bvid=" + enc(ident[1]) : "aid=" + enc(ident[1]);
        logger.log("读取 B 站视频信息: " + ident[1]);
        HttpResponse viewResp = get(config.apiBase + "/x/web-interface/view?" + query,
                cookie, config, CANONICAL_WEB + "/", logger);
        if (viewResp.code >= 400) {
            throw new Extractor.ExtractorException("B 站视频信息请求失败: HTTP " + viewResp.code);
        }
        JSONObject root = new JSONObject(viewResp.body);
        int code = root.optInt("code", -1);
        if (code != 0) {
            throw new Extractor.ExtractorException("B 站视频不可访问 (code=" + code + "): "
                    + root.optString("message", ""));
        }
        JSONObject data = root.optJSONObject("data");
        if (data == null) {
            throw new Extractor.ExtractorException("B 站视频信息为空");
        }
        String bvid = data.optString("bvid", "");
        if (bvid.isEmpty()) {
            throw new Extractor.ExtractorException("B 站返回缺少 bvid");
        }
        JSONObject owner = data.optJSONObject("owner");
        String author = owner == null ? "" : owner.optString("name", "");
        String authorId = owner == null ? "" : owner.optString("mid", "");
        String title = data.optString("title", "bilibili_" + bvid);
        String desc = data.optString("desc", "");
        String cover = normalizeUrl(data.optString("pic", ""));
        long durationMs = data.optLong("duration", 0L) * 1000L;
        JSONArray pages = data.optJSONArray("pages");
        String cid = "";
        JSONArray pageMeta = new JSONArray();
        if (pages != null) {
            for (int i = 0; i < pages.length(); i++) {
                JSONObject page = pages.optJSONObject(i);
                if (page == null) {
                    continue;
                }
                JSONObject meta = new JSONObject();
                meta.put("cid", page.optLong("cid", 0L));
                meta.put("page", page.optInt("page", i + 1));
                meta.put("part", page.optString("part", ""));
                meta.put("duration", page.optLong("duration", 0L));
                pageMeta.put(meta);
                if (i == 0) {
                    cid = page.optString("cid", "");
                    if (page.optLong("duration", 0L) > 0) {
                        durationMs = page.optLong("duration", 0L) * 1000L;
                    }
                }
            }
        }
        if (cid.isEmpty() && data.has("cid")) {
            cid = data.optString("cid", "");
        }
        JSONObject statObj = data.optJSONObject("stat");
        JSONObject stats = new JSONObject();
        if (statObj != null) {
            for (String key : new String[]{"view", "danmaku", "reply", "favorite", "coin", "share", "like"}) {
                if (statObj.has(key)) {
                    stats.put(key, statObj.opt(key));
                }
            }
        }
        List<String> videoUrls = new ArrayList<>();
        List<String> audioUrls = new ArrayList<>();
        String streamError = "";
        if (!cid.isEmpty()) {
            try {
                String playQuery = "bvid=" + enc(bvid) + "&cid=" + enc(cid)
                        + "&qn=" + config.playQn + "&fnval=16&fourk=1"
                        + "&platform=html5&high_quality=1";
                HttpResponse playResp = get(config.apiBase + "/x/player/playurl?" + playQuery,
                        cookie, config, CANONICAL_WEB + "/video/" + bvid, logger);
                JSONObject playRoot = playResp.code >= 400
                        ? null : new JSONObject(playResp.body);
                if (playRoot != null && playRoot.optInt("code", -1) == 0) {
                    JSONObject pdata = playRoot.optJSONObject("data");
                    JSONObject dash = pdata == null ? null : pdata.optJSONObject("dash");
                    if (dash != null) {
                        collectStream(dash.optJSONArray("video"), videoUrls, true);
                        collectStream(dash.optJSONArray("audio"), audioUrls, false);
                    }
                    JSONArray durl = pdata == null ? null : pdata.optJSONArray("durl");
                    if (videoUrls.isEmpty() && durl != null) {
                        for (int i = 0; i < durl.length(); i++) {
                            JSONObject seg = durl.optJSONObject(i);
                            if (seg != null) {
                                addUnique(videoUrls, seg.optString("url", ""));
                            }
                        }
                    }
                } else {
                    streamError = "playurl code="
                            + (playRoot == null ? playResp.code : playRoot.optInt("code", -1));
                }
            } catch (Exception e) {
                streamError = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            }
        } else {
            streamError = "缺少 cid";
        }
        ContentItem item = new ContentItem();
        item.id = bvid;
        item.platform = PLATFORM;
        item.kind = ContentItem.KIND_VIDEO;
        item.title = title;
        item.author = author;
        item.authorId = authorId;
        item.sourceUrl = CANONICAL_WEB + "/video/" + bvid;
        item.coverUrl = cover;
        item.videoUrls = videoUrls;
        item.audioUrls = audioUrls;
        item.durationMs = durationMs;
        item.stats = stats;
        item.extra.put("bvid", bvid);
        item.extra.put("aid", data.opt("aid"));
        item.extra.put("cid", cid);
        item.extra.put("desc", desc);
        item.extra.put("pages", pageMeta);
        item.extra.put("download_referer", CANONICAL_WEB + "/");
        if (!streamError.isEmpty()) {
            item.extra.put("stream_error", streamError);
            logger.log("B 站公开码流暂不可用: " + streamError);
        }
        logger.log("B 站视频 " + bvid + "：" + title + " · " + author
                + (videoUrls.isEmpty() ? "（仅基础信息）" : "（视频 " + videoUrls.size()
                + " 个候选，音频 " + audioUrls.size() + " 个候选）"));
        return item;
    }

    private static void collectStream(JSONArray streams, List<String> out, boolean video) {
        if (streams == null || streams.length() == 0) {
            return;
        }
        JSONObject chosen = null;
        if (video) {
            for (int i = 0; i < streams.length(); i++) {
                JSONObject entry = streams.optJSONObject(i);
                if (entry != null && entry.optInt("codecid", -1) == 7) {
                    if (chosen == null || entry.optLong("bandwidth", 0L)
                            > chosen.optLong("bandwidth", 0L)) {
                        chosen = entry;
                    }
                }
            }
        }
        if (chosen == null) {
            for (int i = 0; i < streams.length(); i++) {
                JSONObject entry = streams.optJSONObject(i);
                if (entry != null && (chosen == null
                        || entry.optLong("bandwidth", 0L) > chosen.optLong("bandwidth", 0L))) {
                    chosen = entry;
                }
            }
        }
        if (chosen == null) {
            return;
        }
        addUnique(out, chosen.optString("baseUrl", ""));
        addUnique(out, chosen.optString("base_url", ""));
        JSONArray backup = chosen.optJSONArray("backupUrl");
        if (backup == null) {
            backup = chosen.optJSONArray("backup_url");
        }
        if (backup != null) {
            for (int i = 0; i < backup.length(); i++) {
                addUnique(out, backup.optString(i, ""));
            }
        }
    }

    private static void addUnique(List<String> list, String value) {
        if (value != null && !value.isEmpty() && !list.contains(value)) {
            list.add(value);
        }
    }

    private static String[] resolveId(String url, String cookie, Config config,
                                      Extractor.Logger logger) throws Exception {
        String text = url;
        if (!BV_PATTERN.matcher(text).find() && !AV_PATTERN.matcher(text).find()) {
            HttpResponse resp = get(url, cookie, config, CANONICAL_WEB + "/", logger);
            text = resp.finalUrl + " " + (resp.body == null ? "" : resp.body);
            if (text.length() > 8192) {
                text = text.substring(0, 8192);
            }
        }
        Matcher bv = BV_PATTERN.matcher(text);
        if (bv.find()) {
            return new String[]{"bvid", bv.group(0)};
        }
        Matcher av = AV_PATTERN.matcher(text);
        if (av.find()) {
            return new String[]{"aid", av.group(1)};
        }
        throw new Extractor.ExtractorException("无法从链接中解析 B 站 BV/av 号");
    }

    private static String normalizeUrl(String url) {
        if (url == null) {
            return "";
        }
        if (url.startsWith("//")) {
            return "https:" + url;
        }
        return url;
    }

    // ------------------------------------------------------------------
    // Account pagination
    // ------------------------------------------------------------------
    static String parseMid(String link) {
        if (link == null) {
            return "";
        }
        Matcher matcher = SPACE_PATTERN.matcher(link);
        return matcher.find() ? matcher.group(1) : "";
    }

    static AccountPage listAccount(String link, String cursor, int limit, String cookie,
                                   Config config, Extractor.Logger logger) throws Exception {
        String mid = parseMid(link);
        if (mid.isEmpty()) {
            throw new AccountFetchException("无法从链接中解析 B 站 UP 主 mid", false);
        }
        int page;
        try {
            page = Math.max(1, Integer.parseInt(cursor == null || cursor.isEmpty() ? "1" : cursor));
        } catch (NumberFormatException e) {
            page = 1;
        }
        int ps = Math.max(1, Math.min(limit, 50));
        String query = "mid=" + enc(mid) + "&ps=" + ps + "&pn=" + page + "&order=pubdate";
        logger.log("读取 B 站 UP 主投稿: mid=" + mid + " 第 " + page + " 页");
        HttpResponse resp = get(config.apiBase + "/x/space/arc/search?" + query,
                cookie, config, config.spaceBase + "/" + mid, logger);
        if (resp.code >= 400) {
            boolean retryable = resp.code == 408 || resp.code == 425
                    || resp.code == 429 || resp.code >= 500;
            throw new AccountFetchException("B 站 UP 主投稿请求失败: HTTP " + resp.code,
                    retryable);
        }
        JSONObject root = new JSONObject(resp.body);
        int code = root.optInt("code", -1);
        if (code != 0) {
            throw new AccountFetchException("B 站 UP 主投稿公开接口不可用 (code="
                    + code + "): " + root.optString("message", ""), false);
        }
        JSONObject data = root.optJSONObject("data");
        JSONObject list = data == null ? null : data.optJSONObject("list");
        JSONArray vlist = list == null ? null : list.optJSONArray("vlist");
        JSONObject pageInfo = data == null ? null : data.optJSONObject("page");
        AccountPage result = new AccountPage();
        Set<String> seen = new LinkedHashSet<>();
        if (vlist != null) {
            for (int i = 0; i < vlist.length(); i++) {
                JSONObject row = vlist.optJSONObject(i);
                if (row == null) {
                    continue;
                }
                String bvid = row.optString("bvid", "");
                if (bvid.isEmpty() || !seen.add(bvid)) {
                    continue;
                }
                ContentItem item = new ContentItem();
                item.id = bvid;
                item.platform = PLATFORM;
                item.kind = ContentItem.KIND_VIDEO;
                item.title = row.optString("title", "bilibili_" + bvid);
                item.author = row.optString("author", row.optString("name", ""));
                item.authorId = row.optString("mid", mid);
                item.sourceUrl = CANONICAL_WEB + "/video/" + bvid;
                item.coverUrl = normalizeUrl(row.optString("pic", ""));
                item.durationMs = parseLengthMs(row.optString("length",
                        row.optString("duration", "0")));
                JSONObject stats = new JSONObject();
                for (String key : new String[]{"play", "video_review", "comment", "favorites"}) {
                    if (row.has(key)) {
                        stats.put(key, row.opt(key));
                    }
                }
                item.stats = stats;
                item.extra.put("needs_extract", true);
                item.extra.put("aid", row.opt("aid"));
                item.extra.put("download_referer", CANONICAL_WEB + "/video/" + bvid);
                result.items.add(item);
            }
        }
        int count = pageInfo == null ? -1 : pageInfo.optInt("count", -1);
        boolean hasMore = vlist != null && vlist.length() >= ps;
        if (count >= 0) {
            hasMore = page * ps < count;
        }
        result.hasMore = hasMore;
        result.nextCursor = hasMore ? String.valueOf(page + 1) : "";
        logger.log("UP 主第 " + page + " 页返回 " + result.items.size() + " 条"
                + (hasMore ? "，还有下一页" : "，已到末页"));
        return result;
    }

    private static long parseLengthMs(String value) {
        if (value == null || value.isEmpty()) {
            return 0L;
        }
        if (value.contains(":")) {
            long total = 0L;
            for (String part : value.split(":")) {
                try {
                    total = total * 60L + Long.parseLong(part.trim());
                } catch (NumberFormatException e) {
                    return 0L;
                }
            }
            return total * 1000L;
        }
        try {
            long number = Long.parseLong(value.trim());
            return number < 1000000L ? number * 1000L : number;
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    private static HttpResponse get(String url, String cookie, Config config,
                                    String referer, Extractor.Logger logger) throws Exception {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(url).openConnection();
            connection.setInstanceFollowRedirects(true);
            connection.setConnectTimeout(config.timeoutMs);
            connection.setReadTimeout(config.timeoutMs);
            connection.setRequestProperty("User-Agent", UA);
            connection.setRequestProperty("Accept", "application/json,text/html,*/*;q=0.8");
            connection.setRequestProperty("Accept-Language", "zh-CN,zh;q=0.9");
            connection.setRequestProperty("Referer", referer == null
                    ? config.webBase + "/" : referer);
            connection.setRequestProperty("Accept-Encoding", "gzip");
            if (cookie != null && !cookie.trim().isEmpty()) {
                connection.setRequestProperty("Cookie", cookie.trim());
            }
            HttpResponse response = new HttpResponse();
            response.code = connection.getResponseCode();
            response.finalUrl = connection.getURL().toString();
            InputStream raw = response.code >= 400
                    ? connection.getErrorStream() : connection.getInputStream();
            if (raw != null) {
                InputStream input = raw;
                String encoding = connection.getContentEncoding();
                if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("gzip")) {
                    input = new GZIPInputStream(raw);
                }
                try {
                    response.body = readAll(input);
                } finally {
                    input.close();
                }
            } else {
                response.body = "";
            }
            return response;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    private static String readAll(InputStream input) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[32768];
        int read;
        while ((read = input.read(buffer)) != -1) {
            output.write(buffer, 0, read);
        }
        return output.toString(StandardCharsets.UTF_8.name());
    }

    private static String enc(String value) throws IOException {
        return URLEncoder.encode(value == null ? "" : value, "UTF-8");
    }
}
