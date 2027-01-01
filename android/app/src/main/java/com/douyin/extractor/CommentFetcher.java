package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.HttpURLConnection;
import java.net.URL;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 公开评论区抓取（1.063 增强）：
 * - B 站：支持 BV/av 链接、b23.tv / bili2233.cn 短链解析；公开 view/reply 接口（可选 Cookie），
 *   支持置顶评论、楼中楼展开与 view 接口失败时的公开视频页回退；
 * - Reddit：公开帖子 JSON 接口（/comments/<id>.json），递归读取评论与回复；
 * - 普通公开网页：JSON-LD Comment/UserComments + 改进的静态 DOM 评论启发式；
 * - 抖音 / X(Twitter)：公开评论接口需要签名或登录，明确提示限制，不绕过访问控制。
 */
final class CommentFetcher {
    static final class Config {
        String viewApi = "https://api.bilibili.com/x/web-interface/view";
        String replyApi = "https://api.bilibili.com/x/v2/reply";
        String replySubApi = "https://api.bilibili.com/x/v2/reply/reply";
        String webBase = "https://www.bilibili.com/video/";
        String redditBase = "https://www.reddit.com";
        int timeoutMs = 15000;
        int pageSize = 20;
        boolean expandReplies = true;
        int maxThreads = 4;

        Config() {
        }

        Config(String viewApi, String replyApi) {
            this.viewApi = viewApi;
            this.replyApi = replyApi;
        }
    }

    static final class Result {
        final List<CommentItem> comments = new ArrayList<>();
        int totalReported;
        String sourceTitle = "";
        String sourceUrl = "";
        String resolvedUrl = "";
        String platform = "";
        String strategy = "";
    }

    private static final class VideoMeta {
        String title = "";
        String aid = "";
    }

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s，。；、“”‘’）)】\\]}>\"']+");
    private static final Pattern BV_PATTERN = Pattern.compile("(BV[0-9A-Za-z]{10})");
    private static final Pattern AV_PATTERN = Pattern.compile("(?:/video/av|\\bav)(\\d+)",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern AID_HTML_PATTERN = Pattern.compile("\"aid\"\\s*:\\s*\"?(\\d+)");
    private static final Pattern COUNT_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(万|w|W|k|K|m|M)?");
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";
    private static final String[] UI_NOISE = {
            "评论", "写评论", "添加评论", "发表评论", "暂无评论", "还没有评论", "登录后查看",
            "查看更多评论", "查看全部评论", "回复", "点赞", "分享", "收藏", "举报", "展开",
            "收起", "评论详情", "全部评论", "热门评论", "最新评论", "comment", "comments",
            "reply", "replies", "like", "share", "load more", "view replies", "add a comment"
    };

    private CommentFetcher() {
    }

    static String extractFirstUrl(String text) {
        if (text == null) return "";
        Matcher matcher = URL_PATTERN.matcher(text.trim());
        if (!matcher.find()) return "";
        String url = matcher.group();
        while (!url.isEmpty() && ".,;:!?)]}>'\"，。；：！？）】”’".indexOf(url.charAt(url.length() - 1)) >= 0) {
            url = url.substring(0, url.length() - 1);
        }
        return url;
    }

    static Result fetch(String rawLink, String cookie, int maxPages, Extractor.Logger logger)
            throws Exception {
        return fetch(rawLink, cookie, maxPages, new Config(), logger);
    }

    static Result fetch(String rawLink, String cookie, int maxPages, Config config,
                        Extractor.Logger logger) throws Exception {
        String input = rawLink == null ? "" : rawLink.trim();
        String url = extractFirstUrl(input);
        if (url.isEmpty()) {
            Matcher bv = BV_PATTERN.matcher(input);
            if (bv.find()) {
                url = "https://www.bilibili.com/video/" + bv.group(1);
            } else {
                Matcher av = AV_PATTERN.matcher(input);
                if (av.find()) url = "https://www.bilibili.com/video/av" + av.group(1);
            }
        }
        if (url.isEmpty()) {
            throw new Extractor.ExtractorException("请填写包含 http(s) 链接的内容，或直接粘贴 B 站 BV 号");
        }
        Config cfg = config == null ? new Config() : config;
        int pages = Math.max(1, Math.min(maxPages, 10));
        String platform = PlatformApp.detect(url);
        if (ContentItem.PLATFORM_BILIBILI.equals(platform)) {
            return fetchBilibili(url, cookie == null ? "" : cookie.trim(), pages, cfg, logger);
        }
        if (ContentItem.PLATFORM_REDDIT.equals(platform)) {
            return fetchReddit(url, cfg, logger);
        }
        if (ContentItem.PLATFORM_DOUYIN.equals(platform)) {
            throw new Extractor.ExtractorException(
                    "抖音评论区需要平台签名/登录态，本版本不绕过访问控制，未抓取评论");
        }
        if (ContentItem.PLATFORM_XGIF.equals(platform)) {
            throw new Extractor.ExtractorException(
                    "X / Twitter 公开 syndication 接口不提供评论列表，本版本不绕过登录或私有接口");
        }
        return fetchGenericHtml(url, cfg, logger);
    }

    /** 跟随短链 30x 跳转，返回最终 URL；直接用于测试与 B 站 b23.tv 短链解析。 */
    static String resolveRedirects(String url, Config config) throws Exception {
        Config cfg = config == null ? new Config() : config;
        String current = url;
        for (int hop = 0; hop < 6; hop++) {
            HttpURLConnection conn = null;
            try {
                URL u = new URL(current);
                conn = (HttpURLConnection) u.openConnection();
                conn.setInstanceFollowRedirects(false);
                conn.setConnectTimeout(cfg.timeoutMs);
                conn.setReadTimeout(cfg.timeoutMs);
                conn.setRequestMethod("GET");
                conn.setRequestProperty("User-Agent", UA);
                conn.setRequestProperty("Accept", "text/html,application/xhtml+xml,*/*;q=0.8");
                int code = conn.getResponseCode();
                String location = conn.getHeaderField("Location");
                if (code >= 300 && code < 400 && location != null && !location.trim().isEmpty()) {
                    current = new URL(u, location.trim()).toString();
                    continue;
                }
                break;
            } finally {
                if (conn != null) conn.disconnect();
            }
        }
        return current;
    }

    private static Result fetchBilibili(String url, String cookie, int maxPages, Config cfg,
                                        Extractor.Logger logger) throws Exception {
        String originalUrl = url;
        String bvid = "";
        String aid = "";
        Matcher bv = BV_PATTERN.matcher(url);
        if (bv.find()) {
            bvid = bv.group(1);
        } else {
            Matcher av = AV_PATTERN.matcher(url);
            if (av.find()) aid = av.group(1);
        }
        Result result = new Result();
        result.platform = ContentItem.PLATFORM_BILIBILI;
        result.sourceUrl = originalUrl;
        // 1.063：B站 App 分享出来的 b23.tv / bili2233.cn 短链不含 BV/av，先跟随跳转解析。
        if (bvid.isEmpty() && aid.isEmpty()) {
            String resolved = resolveRedirects(url, cfg);
            result.resolvedUrl = resolved;
            if (!resolved.equals(url)) {
                url = resolved;
                Matcher rbv = BV_PATTERN.matcher(url);
                if (rbv.find()) {
                    bvid = rbv.group(1);
                } else {
                    Matcher rav = AV_PATTERN.matcher(url);
                    if (rav.find()) aid = rav.group(1);
                }
                result.sourceUrl = url;
            }
        }
        if (bvid.isEmpty() && aid.isEmpty()) {
            throw new Extractor.ExtractorException(
                    "未在链接中找到 B 站 BV 号或 av 号"
                            + (result.resolvedUrl.isEmpty() || result.resolvedUrl.equals(originalUrl)
                            ? "" : "（短链解析到 " + result.resolvedUrl + "，可能不是视频链接）"));
        }
        VideoMeta meta = new VideoMeta();
        String viewError = "";
        try {
            Connection viewConn = Jsoup.connect(cfg.viewApi)
                    .userAgent(UA).timeout(cfg.timeoutMs)
                    .header("Referer", "https://www.bilibili.com/")
                    .header("Accept", "application/json, text/plain, */*")
                    .ignoreContentType(true);
            if (!bvid.isEmpty()) viewConn.data("bvid", bvid); else viewConn.data("aid", aid);
            if (!cookie.isEmpty()) viewConn.header("Cookie", cookie);
            JSONObject view = new JSONObject(viewConn.execute().body());
            int viewCode = view.optInt("code", -1);
            if (viewCode == 0) {
                JSONObject data = view.optJSONObject("data");
                if (data != null) {
                    if (aid.isEmpty()) aid = data.optString("aid", "");
                    meta.title = data.optString("title", "");
                    JSONObject stat = data.optJSONObject("stat");
                    if (stat != null) result.totalReported = stat.optInt("reply", 0);
                } else {
                    viewError = "B 站视频信息为空";
                }
            } else {
                viewError = "B 站视频公开信息接口不可用 (code=" + viewCode + "): "
                        + view.optString("message", "");
            }
        } catch (HttpStatusException e) {
            viewError = "B 站视频信息请求失败（HTTP " + e.getStatusCode() + "）";
        } catch (Exception e) {
            viewError = "B 站公开接口网络失败: " + safeMessage(e);
        }
        // view 接口被风控或返回 HTML 时，尝试从公开视频页 HTML 兜底取 aid 与标题。
        if (aid.isEmpty() || meta.title.isEmpty()) {
            VideoMeta fallback = fetchVideoPageFallback(url, bvid, cfg);
            if (fallback != null) {
                if (!fallback.aid.isEmpty() && aid.isEmpty()) aid = fallback.aid;
                if (!fallback.title.isEmpty()) meta.title = fallback.title;
                if (result.totalReported == 0) result.totalReported = 0;
            }
        }
        if (aid.isEmpty()) {
            throw new Extractor.ExtractorException(viewError.isEmpty()
                    ? "未能解析 B 站视频 aid（视频可能不可见或链接不是视频）" : viewError);
        }
        result.sourceTitle = meta.title;
        result.strategy = "B站公开评论接口（sort=2 热门，最多 " + maxPages + " 页）";
        Set<String> seen = new LinkedHashSet<>();
        log(logger, "评论区抓取: B站 aid=" + aid + "，最多 " + maxPages + " 页");
        int expandedThreads = 0;
        for (int page = 1; page <= maxPages; page++) {
            JSONObject root;
            try {
                Connection replyConn = Jsoup.connect(cfg.replyApi)
                        .data("type", "1").data("oid", aid).data("sort", "2")
                        .data("ps", String.valueOf(cfg.pageSize))
                        .data("pn", String.valueOf(page))
                        .userAgent(UA).timeout(cfg.timeoutMs)
                        .header("Referer", bvid.isEmpty() ? "https://www.bilibili.com/" : "https://www.bilibili.com/video/" + bvid + "/")
                        .header("Accept", "application/json, text/plain, */*")
                        .ignoreContentType(true);
                if (!cookie.isEmpty()) replyConn.header("Cookie", cookie);
                root = new JSONObject(replyConn.execute().body());
            } catch (HttpStatusException e) {
                throw new Extractor.ExtractorException("B 站评论接口请求失败（HTTP "
                        + e.getStatusCode() + "），可能需要登录 Cookie 或触发频率限制");
            } catch (java.io.IOException e) {
                throw new Extractor.ExtractorException("B 站评论接口网络失败: " + safeMessage(e));
            } catch (JSONException e) {
                throw new Extractor.ExtractorException("B 站评论接口返回非 JSON 内容（可能触发风控/验证码），请稍后重试或填写 Cookie");
            }
            int code = root.optInt("code", -1);
            if (code != 0) {
                String hint = "";
                if (code == -403 || code == -412) hint = "（可能触发风控/限流，请稍后重试或填写 Cookie）";
                else if (code == 12002) hint = "（该视频评论功能已关闭）";
                else if (code == 12009) hint = "（需要登录态，请填写公开账号 Cookie 后重试）";
                throw new Extractor.ExtractorException("B 站评论公开接口不可用 (code=" + code
                        + "): " + root.optString("message", "") + hint);
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) break;
            JSONObject pageInfo = data.optJSONObject("page");
            if (pageInfo != null && pageInfo.optInt("count", 0) > 0) {
                result.totalReported = Math.max(result.totalReported, pageInfo.optInt("count", 0));
            }
            // 置顶评论（部分视频由 top 字段返回，可能为对象或数组）。
            Object top = data.opt("top");
            if (top instanceof JSONObject) {
                addReplyWithAuthor((JSONObject) top, result.comments, seen, "");
            } else if (top instanceof JSONArray) {
                JSONArray topArray = (JSONArray) top;
                for (int t = 0; t < topArray.length(); t++) {
                    JSONObject topReply = topArray.optJSONObject(t);
                    if (topReply != null) addReplyWithAuthor(topReply, result.comments, seen, "");
                }
            }
            JSONArray replies = data.optJSONArray("replies");
            if (replies == null) replies = data.optJSONArray("hots");
            if (replies == null || replies.length() == 0) break;
            int addedBefore = result.comments.size();
            for (int i = 0; i < replies.length(); i++) {
                JSONObject reply = replies.optJSONObject(i);
                if (reply == null) continue;
                CommentItem item = parseBilibiliReply(reply);
                if (item == null || !seen.add(item.id)) continue;
                item.platform = ContentItem.PLATFORM_BILIBILI;
                result.comments.add(item);
                int nestedAdded = 0;
                JSONArray nested = reply.optJSONArray("replies");
                if (nested != null) {
                    for (int n = 0; n < nested.length() && n < 3; n++) {
                        JSONObject child = nested.optJSONObject(n);
                        if (child == null) continue;
                        CommentItem childItem = parseBilibiliReply(child);
                        if (childItem != null && seen.add(childItem.id)) {
                            childItem.parentId = item.id;
                            childItem.platform = ContentItem.PLATFORM_BILIBILI;
                            result.comments.add(childItem);
                            nestedAdded++;
                        }
                    }
                }
                if (cfg.expandReplies && expandedThreads < cfg.maxThreads
                        && item.replyCount > nestedAdded) {
                    expandedThreads++;
                    int subAdded = fetchSubReplies(item.id, aid, bvid, cfg, result.comments, seen, logger);
                    if (subAdded > 0) {
                        log(logger, "  展开楼中楼 @" + (item.author.isEmpty() ? "匿名" : item.author) + " +" + subAdded);
                    }
                }
            }
            log(logger, "  第 " + page + " 页评论 +" + (result.comments.size() - addedBefore)
                    + "，累计 " + result.comments.size());
            if (replies.length() < cfg.pageSize) break;
        }
        if (result.comments.isEmpty()) {
            throw new Extractor.ExtractorException("该视频暂无可抓取的公开评论（可能评论关闭或接口返回空）");
        }
        return result;
    }

    private static int addReplyWithAuthor(JSONObject reply, List<CommentItem> comments,
                                          Set<String> seen, String parentId) {
        CommentItem item = parseBilibiliReply(reply);
        if (item == null || !seen.add(item.id)) return 0;
        item.parentId = parentId == null ? "" : parentId;
        item.platform = ContentItem.PLATFORM_BILIBILI;
        comments.add(item);
        return 1;
    }

    private static int fetchSubReplies(String rootId, String aid, String bvid, Config cfg,
                                       List<CommentItem> comments, Set<String> seen,
                                       Extractor.Logger logger) {
        try {
            Connection conn = Jsoup.connect(cfg.replySubApi)
                    .data("type", "1").data("oid", aid).data("root", rootId)
                    .data("ps", String.valueOf(Math.min(cfg.pageSize, 20)))
                    .data("pn", "1").data("sort", "2")
                    .userAgent(UA).timeout(cfg.timeoutMs)
                    .header("Referer", bvid.isEmpty() ? "https://www.bilibili.com/" : "https://www.bilibili.com/video/" + bvid + "/")
                    .header("Accept", "application/json, text/plain, */*")
                    .ignoreContentType(true);
            JSONObject root = new JSONObject(conn.execute().body());
            if (root.optInt("code", -1) != 0) return 0;
            JSONObject data = root.optJSONObject("data");
            JSONArray replies = data == null ? null : data.optJSONArray("replies");
            if (replies == null) return 0;
            int added = 0;
            for (int i = 0; i < replies.length() && i < 20; i++) {
                JSONObject reply = replies.optJSONObject(i);
                if (reply == null) continue;
                added += addReplyWithAuthor(reply, comments, seen, rootId);
            }
            return added;
        } catch (Exception e) {
            log(logger, "  楼中楼展开失败（已跳过）: " + safeMessage(e));
            return 0;
        }
    }

    private static VideoMeta fetchVideoPageFallback(String rawUrl, String bvid, Config cfg) {
        if (bvid == null || bvid.isEmpty()) return null;
        String pageUrl = cfg.webBase != null && cfg.webBase.endsWith("/")
                ? cfg.webBase + bvid : (cfg.webBase == null ? "https://www.bilibili.com/video/" : cfg.webBase) + bvid;
        try {
            Document doc = Jsoup.connect(pageUrl).userAgent(UA).timeout(cfg.timeoutMs)
                    .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9")
                    .maxBodySize(2 * 1024 * 1024).ignoreContentType(true).get();
            VideoMeta meta = new VideoMeta();
            meta.title = doc.title().replace("_哔哩哔哩_bilibili", "").trim();
            Matcher m = AID_HTML_PATTERN.matcher(doc.html());
            if (m.find()) meta.aid = m.group(1);
            return meta.aid.isEmpty() && meta.title.isEmpty() ? null : meta;
        } catch (Exception ignored) {
            return null;
        }
    }

    private static CommentItem parseBilibiliReply(JSONObject reply) {
        if (reply == null) return null;
        JSONObject member = reply.optJSONObject("member");
        JSONObject content = reply.optJSONObject("content");
        String message = content == null ? "" : content.optString("message", "").trim();
        if (message.isEmpty()) return null;
        CommentItem item = new CommentItem();
        item.id = reply.optString("rpid", reply.optString("rpid_str", ""));
        if (item.id.isEmpty()) item.id = Integer.toHexString(message.hashCode());
        item.author = member == null ? "" : member.optString("uname", "");
        item.text = message;
        item.likes = Math.max(0, reply.optInt("like", 0));
        item.timeSeconds = reply.optLong("ctime", 0L);
        item.replyCount = reply.optInt("rcount", 0);
        JSONObject control = reply.optJSONObject("reply_control");
        item.location = control == null ? "" : control.optString("location", "");
        item.platform = ContentItem.PLATFORM_BILIBILI;
        return item;
    }

    // ---------------- Reddit ----------------

    private static Result fetchReddit(String url, Config cfg, Extractor.Logger logger)
            throws Exception {
        String path = redditPath(url);
        String base = cfg.redditBase == null || cfg.redditBase.trim().isEmpty()
                ? "https://www.reddit.com" : cfg.redditBase.trim();
        while (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        String api = base + path + ".json?limit=100&raw_json=1";
        String body;
        try {
            Connection.Response response = Jsoup.connect(api)
                    .userAgent(UA).timeout(cfg.timeoutMs)
                    .header("Accept", "application/json, text/plain, */*")
                    .ignoreContentType(true).followRedirects(true).execute();
            if (response.statusCode() >= 400) {
                throw new Extractor.ExtractorException("Reddit 公开评论接口返回 HTTP "
                        + response.statusCode() + "（可能被限流或需要登录），本工具不绕过访问控制");
            }
            body = response.body();
        } catch (HttpStatusException e) {
            throw new Extractor.ExtractorException("Reddit 公开评论接口请求失败（HTTP "
                    + e.getStatusCode() + "），请稍后重试");
        } catch (java.io.IOException e) {
            throw new Extractor.ExtractorException("Reddit 公开评论接口网络失败: " + safeMessage(e));
        }
        JSONArray root;
        try {
            root = new JSONArray(body);
        } catch (JSONException e) {
            throw new Extractor.ExtractorException(
                    "Reddit 公开评论接口返回非 JSON 内容（可能被限流或要求登录），本工具不绕过访问控制");
        }
        if (root.length() < 2) throw new Extractor.ExtractorException("Reddit 返回格式异常（缺少帖子或评论列表）");
        Result result = new Result();
        result.platform = ContentItem.PLATFORM_REDDIT;
        result.sourceUrl = url;
        result.strategy = "Reddit 公开帖子 JSON 接口";
        JSONObject post = firstListingData(root.optJSONObject(0));
        if (post != null) {
            result.sourceTitle = post.optString("title", "");
            result.totalReported = post.optInt("num_comments", 0);
        }
        Set<String> seen = new LinkedHashSet<>();
        collectRedditComments(root.optJSONObject(1), result.comments, seen, "", 0);
        log(logger, "Reddit 公开评论 JSON 抽取: " + result.comments.size() + " 条");
        if (result.comments.isEmpty()) {
            throw new Extractor.ExtractorException("Reddit 帖子暂无可读取的公开评论（可能已关闭或评论已删除）");
        }
        return result;
    }

    private static String redditPath(String url) throws Exception {
        URL u = new URL(url);
        String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
        String path = u.getPath() == null ? "" : u.getPath();
        if (host.equals("redd.it") || host.endsWith(".redd.it")) {
            String id = path.replace("/", "").trim();
            if (id.isEmpty()) throw new Extractor.ExtractorException("Reddit 短链缺少帖子 ID");
            return "/comments/" + id;
        }
        while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
        if (path.endsWith(".json")) path = path.substring(0, path.length() - 5);
        if (!path.contains("/comments/")) {
            throw new Extractor.ExtractorException("未在链接中找到 Reddit 帖子路径（/comments/<id>）");
        }
        return path;
    }

    private static JSONObject firstListingData(JSONObject listing) {
        if (listing == null) return null;
        JSONObject data = listing.optJSONObject("data");
        if (data == null) return null;
        JSONArray children = data.optJSONArray("children");
        if (children == null || children.length() == 0) return null;
        JSONObject child = children.optJSONObject(0);
        return child == null ? null : child.optJSONObject("data");
    }

    private static void collectRedditComments(JSONObject listing, List<CommentItem> out,
                                              Set<String> seen, String parentId, int depth) {
        if (listing == null || depth > 5 || out.size() >= 200) return;
        JSONObject data = listing.optJSONObject("data");
        if (data == null) return;
        JSONArray children = data.optJSONArray("children");
        if (children == null) return;
        for (int i = 0; i < children.length() && out.size() < 200; i++) {
            JSONObject child = children.optJSONObject(i);
            if (child == null) continue;
            if (!"t1".equals(child.optString("kind", ""))) continue;
            JSONObject d = child.optJSONObject("data");
            if (d == null) continue;
            String body = d.optString("body", "").replaceAll("\\s+", " ").trim();
            if (body.isEmpty() || "[deleted]".equals(body) || "[removed]".equals(body)) continue;
            CommentItem item = new CommentItem();
            item.id = d.optString("id", "");
            if (item.id.isEmpty()) item.id = Integer.toHexString(body.hashCode());
            if (!seen.add(item.id)) continue;
            String author = d.optString("author", "");
            item.author = "[deleted]".equals(author) ? "" : author;
            item.text = body;
            item.likes = Math.max(0, d.optInt("score", 0));
            item.timeSeconds = (long) d.optDouble("created_utc", 0d);
            item.location = d.optString("author_flair_text", "");
            item.parentId = parentId == null ? "" : parentId;
            item.platform = ContentItem.PLATFORM_REDDIT;
            JSONObject replies = d.optJSONObject("replies");
            if (replies != null) {
                JSONObject repliesData = replies.optJSONObject("data");
                JSONArray replyChildren = repliesData == null ? null : repliesData.optJSONArray("children");
                item.replyCount = replyChildren == null ? 0 : replyChildren.length();
            }
            out.add(item);
            if (replies != null) collectRedditComments(replies, out, seen, item.id, depth + 1);
        }
    }

    // ---------------- 普通公开网页 ----------------

    private static Result fetchGenericHtml(String url, Config cfg, Extractor.Logger logger)
            throws Exception {
        String html;
        try {
            Connection.Response response = Jsoup.connect(url)
                    .userAgent(UA).timeout(cfg.timeoutMs)
                    .header("Accept", "text/html,application/xhtml+xml,*/*;q=0.8")
                    .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
                    .maxBodySize(2 * 1024 * 1024).followRedirects(true)
                    .ignoreContentType(true).execute();
            if (response.statusCode() >= 400) {
                throw new Extractor.ExtractorException("页面无法访问（HTTP "
                        + response.statusCode() + "），无法读取公开评论");
            }
            html = response.body();
        } catch (HttpStatusException e) {
            throw new Extractor.ExtractorException("页面无法访问（HTTP " + e.getStatusCode()
                    + "），无法读取公开评论");
        } catch (java.io.IOException e) {
            throw new Extractor.ExtractorException("页面请求失败: " + safeMessage(e));
        }
        if (html == null || html.trim().isEmpty()) {
            throw new Extractor.ExtractorException("页面内容为空，无法读取评论");
        }
        Document doc = Jsoup.parse(html, url);
        Result result = new Result();
        result.platform = PlatformApp.detect(url);
        result.sourceUrl = url;
        result.sourceTitle = doc.title();
        result.strategy = "公开网页静态评论（JSON-LD + DOM 启发式）";
        Set<String> seen = new LinkedHashSet<>();
        int jsonLdCount = extractJsonLdComments(doc, result.comments, seen);
        int domCount = extractHtmlComments(doc, result.comments, seen);
        log(logger, "通用网页评论区抽取: JSON-LD " + jsonLdCount + " 条，DOM " + domCount + " 条");
        if (result.comments.isEmpty()) {
            throw new Extractor.ExtractorException(
                    "未在公开页面找到可读的静态评论文字（该页面评论可能由脚本动态加载，或需要登录/Cookie）。"
                            + "可尝试 B 站视频链接（含 b23.tv 短链）、Reddit 帖子链接，或确认页面公开且评论文字直接写在 HTML 中。");
        }
        return result;
    }

    private static int extractJsonLdComments(Document doc, List<CommentItem> out, Set<String> seen) {
        Elements scripts = doc.select("script[type=application/ld+json]");
        int index = 0;
        for (Element script : scripts) {
            if (out.size() >= 120) break;
            String raw = script.data();
            if (raw == null) continue;
            raw = raw.trim();
            if (raw.startsWith("<!--")) raw = raw.substring(4);
            if (raw.endsWith("-->")) raw = raw.substring(0, raw.length() - 3);
            raw = raw.trim();
            if (raw.isEmpty()) continue;
            try {
                if (raw.startsWith("[")) {
                    walkJsonLd(new JSONArray(raw), out, seen, "", "ld_" + index);
                } else if (raw.startsWith("{")) {
                    walkJsonLd(new JSONObject(raw), out, seen, "", "ld_" + index);
                }
            } catch (JSONException ignored) {
                // 页面里可能有不规范的 JSON-LD，跳过这一块即可。
            }
            index++;
        }
        return out.size();
    }

    private static void walkJsonLd(Object node, List<CommentItem> out, Set<String> seen,
                                   String parentId, String idPrefix) {
        if (node == null || out.size() >= 120) return;
        if (node instanceof JSONArray) {
            JSONArray arr = (JSONArray) node;
            for (int i = 0; i < arr.length() && out.size() < 120; i++) {
                walkJsonLd(arr.opt(i), out, seen, parentId, idPrefix + "_" + i);
            }
            return;
        }
        if (!(node instanceof JSONObject)) return;
        JSONObject obj = (JSONObject) node;
        String type = jsonLdType(obj).toLowerCase(Locale.ROOT);
        if (type.contains("comment")) {
            CommentItem item = parseJsonLdComment(obj);
            if (item != null) {
                if (seen.add("ld:" + normalizedText(item.text))) {
                    item.id = idPrefix + "_" + out.size();
                    item.parentId = parentId == null ? "" : parentId;
                    out.add(item);
                    String newParent = item.id;
                    Object nested = obj.opt("comment");
                    if (nested == null) nested = obj.opt("comments");
                    if (nested != null) walkJsonLd(nested, out, seen, newParent, newParent);
                }
                return;
            }
            // UserComments 等容器类型没有正文，继续向下遍历 comment / comments。
        }
        Object graph = obj.opt("@graph");
        if (graph != null) walkJsonLd(graph, out, seen, parentId, idPrefix);
        Object comment = obj.opt("comment");
        if (comment != null) walkJsonLd(comment, out, seen, parentId, idPrefix + "_c");
        Object comments = obj.opt("comments");
        if (comments != null) walkJsonLd(comments, out, seen, parentId, idPrefix + "_cs");
        JSONArray items = obj.optJSONArray("itemListElement");
        if (items != null) walkJsonLd(items, out, seen, parentId, idPrefix + "_il");
    }

    private static String jsonLdType(JSONObject obj) {
        Object type = obj.opt("@type");
        if (type instanceof JSONArray) {
            JSONArray arr = (JSONArray) type;
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (s.toLowerCase(Locale.ROOT).contains("comment")) return s;
            }
            return arr.length() > 0 ? arr.optString(0, "") : "";
        }
        if (type instanceof String) return (String) type;
        return obj.optString("@type", "");
    }

    private static CommentItem parseJsonLdComment(JSONObject obj) {
        String text = firstNonEmpty(obj.optString("text"), obj.optString("commentText"),
                obj.optString("description"));
        text = normalizedText(text);
        if (text.length() < 1 || text.length() > 1000) return null;
        if (isUiNoise(text)) return null;
        CommentItem item = new CommentItem();
        item.text = text;
        item.author = jsonLdAuthor(obj.opt("author"));
        if (item.author.isEmpty()) item.author = jsonLdAuthor(obj.opt("creator"));
        item.likes = Math.max(0, obj.optInt("upvoteCount", 0));
        if (item.likes == 0) item.likes = parseInteractionLikes(obj.opt("interactionStatistic"));
        item.timeSeconds = parseTimestamp(firstNonEmpty(obj.optString("datePublished"),
                obj.optString("dateCreated"), obj.optString("dateModified")));
        item.location = "";
        item.platform = "";
        return item;
    }

    private static String jsonLdAuthor(Object author) {
        if (author == null) return "";
        if (author instanceof JSONObject) {
            JSONObject a = (JSONObject) author;
            return firstNonEmpty(a.optString("name"), a.optString("alternateName"), a.optString("@id"));
        }
        if (author instanceof JSONArray) {
            JSONArray arr = (JSONArray) author;
            for (int i = 0; i < arr.length(); i++) {
                String s = jsonLdAuthor(arr.opt(i));
                if (!s.isEmpty()) return s;
            }
            return "";
        }
        String s = String.valueOf(author).trim();
        return s.startsWith("http") ? "" : s;
    }

    private static int parseInteractionLikes(Object interaction) {
        if (interaction instanceof JSONArray) {
            JSONArray arr = (JSONArray) interaction;
            int sum = 0;
            for (int i = 0; i < arr.length(); i++) {
                Object o = arr.opt(i);
                if (o instanceof JSONObject) {
                    int n = parseInteractionLikes(o);
                    if (n > 0) return n;
                    sum += n;
                }
            }
            return sum;
        }
        if (!(interaction instanceof JSONObject)) return 0;
        JSONObject o = (JSONObject) interaction;
        String type = o.optString("interactionType", "");
        if (type.toLowerCase(Locale.ROOT).contains("like") || type.toLowerCase(Locale.ROOT).contains("vote")) {
            return Math.max(0, parseCount(o.optString("userInteractionCount", "")));
        }
        Object count = o.opt("userInteractionCount");
        if (count instanceof Number) return Math.max(0, ((Number) count).intValue());
        return 0;
    }

    private static int extractHtmlComments(Document doc, List<CommentItem> out, Set<String> seen) {
        int before = out.size();
        // 优先提取明确的评论正文节点（避免把外层容器连同作者、时间、按钮一起重复抽取）。
        Elements contentEls = doc.select(
                "[itemprop=commentText],[class*=comment-content],[class*=comment-body],"
                        + "[class*=comment-text],[class*=comment-message],[class*=reply-content],"
                        + "[class*=reply-body],[class*=review-text],[class*=review-content]");
        for (Element content : contentEls) {
            if (out.size() >= 120) break;
            Element container = findCommentContainer(content);
            addDomComment(content, container, out, seen);
        }
        if (out.size() == before) {
            // 没有明确正文类名时退回通用启发式：只取最内层候选节点。
            Elements candidates = doc.select(
                    "[itemprop=comment],[itemtype*=Comment],[class*=comment],[id*=comment],"
                            + "[class*=reply],[class*=review],[data-testid*=comment],[data-testid*=reply]");
            for (Element element : candidates) {
                if (out.size() >= 120) break;
                String tag = element.tagName() == null ? "" : element.tagName().toLowerCase(Locale.ROOT);
                if (tag.equals("script") || tag.equals("style") || tag.equals("html") || tag.equals("body")) continue;
                // 跳过包裹大量子评论的外层容器，优先取最内层评论节点。
                if (element.select("[itemprop=comment],[itemtype*=Comment],[class*=comment],"
                        + "[id*=comment],[class*=reply]").size() > 2) {
                    continue;
                }
                addDomComment(element, element, out, seen);
            }
        }
        return out.size() - before;
    }

    private static Element findCommentContainer(Element content) {
        Element current = content.parent();
        for (int depth = 0; depth < 5 && current != null; depth++) {
            String cls = (current.className() == null ? "" : current.className()) + " "
                    + current.id() + " " + current.attr("itemprop") + " " + current.attr("itemtype")
                    + " " + current.attr("data-testid");
            String low = cls.toLowerCase(Locale.ROOT);
            if (low.contains("comment") || low.contains("reply") || low.contains("review")) {
                return current;
            }
            current = current.parent();
            if (current != null && "body".equalsIgnoreCase(current.tagName())) break;
        }
        return content;
    }

    private static void addDomComment(Element content, Element container, List<CommentItem> out,
                                      Set<String> seen) {
        String text = normalizedText(content.text());
        if (text.length() < 2 || text.length() > 600) return;
        if (isUiNoise(text)) return;
        if (!seen.add("dom:" + normalizedText(text))) return;
        CommentItem item = new CommentItem();
        Element scope = container == null ? content : container;
        item.id = firstNonEmpty(scope.attr("data-id"), scope.attr("data-comment-id"),
                content.attr("data-id"), Integer.toHexString(text.hashCode()));
        item.text = text;
        item.author = extractDomAuthor(scope);
        if (item.author.isEmpty() && scope != content) item.author = extractDomAuthor(content);
        item.likes = extractDomLikes(scope);
        if (item.likes == 0 && scope != content) item.likes = extractDomLikes(content);
        item.timeSeconds = extractDomTime(scope);
        if (item.timeSeconds == 0 && scope != content) item.timeSeconds = extractDomTime(content);
        item.location = "";
        item.platform = "";
        out.add(item);
    }

    private static String extractDomAuthor(Element element) {
        String[] attrs = {"data-user", "data-author", "data-nickname", "data-username"};
        for (String attr : attrs) {
            String value = element.attr(attr).trim();
            if (!value.isEmpty() && value.length() <= 40) return value;
        }
        Element author = element.selectFirst(
                "[itemprop=author],[class*=author],[class*=username],[class*=user-name],[class*=nickname]");
        if (author == null) return "";
        String value = normalizedText(author.text());
        value = value.replaceFirst("^(作者|用户|昵称)[：:]\\s*", "");
        return value.length() <= 40 ? value : value.substring(0, 40);
    }

    private static int extractDomLikes(Element element) {
        String[] attrs = {"data-likes", "data-like", "data-vote-count", "data-upvotes"};
        for (String attr : attrs) {
            String raw = element.attr(attr).trim();
            if (!raw.isEmpty()) {
                int n = parseCount(raw);
                if (n > 0 || "0".equals(raw)) return n;
            }
        }
        Elements likeEls = element.select("[class*=like],[class*=vote],[class*=upvote]");
        for (int i = 0; i < likeEls.size() && i < 3; i++) {
            Element e = likeEls.get(i);
            int n = parseCount(e.attr("aria-label") + " " + e.text());
            if (n > 0) return n;
        }
        return 0;
    }

    private static long extractDomTime(Element element) {
        String[] attrs = {"data-time", "data-timestamp", "data-created", "timestamp"};
        for (String attr : attrs) {
            String raw = element.attr(attr).trim();
            if (!raw.isEmpty()) {
                long parsed = parseTimestamp(raw);
                if (parsed > 0) return parsed;
            }
        }
        Element time = element.selectFirst("time[datetime],time");
        if (time != null) {
            String raw = time.attr("datetime");
            if (raw.isEmpty()) raw = time.text();
            return parseTimestamp(raw);
        }
        return 0;
    }

    static int parseCount(String raw) {
        if (raw == null || raw.isEmpty()) return 0;
        Matcher matcher = COUNT_PATTERN.matcher(raw);
        if (!matcher.find()) return 0;
        try {
            double value = Double.parseDouble(matcher.group(1));
            String unit = matcher.group(2);
            if (unit != null) {
                char u = unit.charAt(0);
                if (u == '万' || u == 'w' || u == 'W') value *= 10000d;
                else if (u == 'k' || u == 'K') value *= 1000d;
                else if (u == 'm' || u == 'M') value *= 1000000d;
            }
            return (int) Math.min(Integer.MAX_VALUE, Math.max(0, Math.round(value)));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    static long parseTimestamp(String raw) {
        if (raw == null) return 0;
        String value = raw.trim();
        if (value.isEmpty()) return 0;
        if (value.matches("\\d{10,13}")) {
            try {
                long n = Long.parseLong(value);
                return n > 9999999999L ? n / 1000L : n;
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd", "yyyy/MM/dd HH:mm:ss"};
        for (String pattern : patterns) {
            try {
                SimpleDateFormat fmt = new SimpleDateFormat(pattern, Locale.ROOT);
                fmt.setTimeZone(TimeZone.getTimeZone("UTC"));
                String part = value.length() > pattern.length() ? value.substring(0, pattern.length()) : value;
                Date d = fmt.parse(part);
                if (d != null) return d.getTime() / 1000L;
            } catch (ParseException ignored) {
                // try next pattern
            }
        }
        return 0;
    }

    private static String normalizedText(String raw) {
        if (raw == null) return "";
        return raw.replace('\u00A0', ' ').replaceAll("\\s+", " ").trim();
    }

    private static boolean isUiNoise(String text) {
        String low = text.toLowerCase(Locale.ROOT).trim();
        for (String noise : UI_NOISE) {
            if (low.equals(noise)) return true;
        }
        if (low.length() < 30 && (low.contains("登录后查看") || low.contains("登录后参与")
                || low.contains("登录后评论") || low.contains("sign in to comment")
                || low.contains("log in to comment"))) return true;
        return false;
    }

    private static String firstNonEmpty(String... values) {
        if (values == null) return "";
        for (String v : values) if (v != null && !v.trim().isEmpty()) return v.trim();
        return "";
    }

    private static String safeMessage(Throwable t) {
        if (t == null) return "未知错误";
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.getClass().getSimpleName() : message;
    }

    private static void log(Extractor.Logger logger, String message) {
        if (logger != null) logger.log(message);
    }
}
