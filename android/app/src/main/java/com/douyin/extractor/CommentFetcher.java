package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URL;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.02 公开评论区抓取：
 * - B 站：公开 web-interface/view 取 aid，再读取公开 reply 接口（可选 Cookie 提高额度）；
 * - 普通公开网页：jsoup 启发式抽取静态评论区（class/id 含 comment/reply/review）；
 * - 抖音 / X(Twitter)：公开评论接口需要签名或登录，明确提示限制，不绕过访问控制。
 */
final class CommentFetcher {
    static final class Config {
        String viewApi = "https://api.bilibili.com/x/web-interface/view";
        String replyApi = "https://api.bilibili.com/x/v2/reply";
        int timeoutMs = 15000;
        int pageSize = 20;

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
        String platform = "";
    }

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s，。；、“”‘’）)】]+");
    private static final Pattern BV_PATTERN = Pattern.compile("(BV[0-9A-Za-z]{10})");
    private static final Pattern AV_PATTERN = Pattern.compile("(?:/video/av|\\bav)(\\d+)",
            Pattern.CASE_INSENSITIVE);
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";

    private CommentFetcher() {
    }

    static String extractFirstUrl(String text) {
        if (text == null) return "";
        Matcher matcher = URL_PATTERN.matcher(text.trim());
        return matcher.find() ? matcher.group() : "";
    }

    static Result fetch(String rawLink, String cookie, int maxPages, Extractor.Logger logger)
            throws Exception {
        return fetch(rawLink, cookie, maxPages, new Config(), logger);
    }

    static Result fetch(String rawLink, String cookie, int maxPages, Config config,
                        Extractor.Logger logger) throws Exception {
        String url = extractFirstUrl(rawLink);
        if (url.isEmpty()) {
            throw new Extractor.ExtractorException("请填写包含 http(s) 链接的内容");
        }
        Config cfg = config == null ? new Config() : config;
        int pages = Math.max(1, Math.min(maxPages, 10));
        String platform = PlatformApp.detect(url);
        if (ContentItem.PLATFORM_BILIBILI.equals(platform)) {
            return fetchBilibili(url, cookie == null ? "" : cookie.trim(), pages, cfg, logger);
        }
        if (ContentItem.PLATFORM_DOUYIN.equals(platform)) {
            throw new Extractor.ExtractorException(
                    "抖音评论区需要平台签名/登录态，本版本不绕过访问控制，未抓取评论");
        }
        if (ContentItem.PLATFORM_XGIF.equals(platform)) {
            throw new Extractor.ExtractorException(
                    "X / Twitter 公开 syndication 接口不提供评论列表，本版本不绕过登录或私有接口");
        }
        return fetchGenericHtml(url, logger);
    }

    private static Result fetchBilibili(String url, String cookie, int maxPages, Config cfg,
                                        Extractor.Logger logger) throws Exception {
        String bvid = "";
        String aid = "";
        Matcher bv = BV_PATTERN.matcher(url);
        if (bv.find()) {
            bvid = bv.group(1);
        } else {
            Matcher av = AV_PATTERN.matcher(url);
            if (av.find()) aid = av.group(1);
        }
        if (bvid.isEmpty() && aid.isEmpty()) {
            throw new Extractor.ExtractorException("未在链接中找到 B 站 BV 号或 av 号");
        }
        Result result = new Result();
        result.platform = ContentItem.PLATFORM_BILIBILI;
        result.sourceUrl = url;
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
            if (viewCode != 0) {
                throw new Extractor.ExtractorException("B 站视频公开信息接口不可用 (code="
                        + viewCode + "): " + view.optString("message", ""));
            }
            JSONObject data = view.optJSONObject("data");
            if (data == null) throw new Extractor.ExtractorException("B 站视频信息为空");
            if (aid.isEmpty()) aid = data.optString("aid", "");
            result.sourceTitle = data.optString("title", "");
            JSONObject stat = data.optJSONObject("stat");
            if (stat != null) result.totalReported = stat.optInt("reply", 0);
        } catch (HttpStatusException e) {
            throw new Extractor.ExtractorException("B 站视频信息请求失败（HTTP "
                    + e.getStatusCode() + "）");
        } catch (java.io.IOException e) {
            throw new Extractor.ExtractorException("B 站公开接口网络失败: " + safeMessage(e));
        }
        if (aid.isEmpty()) throw new Extractor.ExtractorException("未能解析 B 站视频 aid");
        Set<String> seen = new LinkedHashSet<>();
        log(logger, "评论区抓取: B站 aid=" + aid + "，最多 " + maxPages + " 页");
        for (int page = 1; page <= maxPages; page++) {
            JSONObject root;
            try {
                Connection replyConn = Jsoup.connect(cfg.replyApi)
                        .data("type", "1").data("oid", aid).data("sort", "2")
                        .data("ps", String.valueOf(cfg.pageSize))
                        .data("pn", String.valueOf(page))
                        .userAgent(UA).timeout(cfg.timeoutMs)
                        .header("Referer", "https://www.bilibili.com/video/" + bvid + "/")
                        .header("Accept", "application/json, text/plain, */*")
                        .ignoreContentType(true);
                if (!cookie.isEmpty()) replyConn.header("Cookie", cookie);
                root = new JSONObject(replyConn.execute().body());
            } catch (HttpStatusException e) {
                throw new Extractor.ExtractorException("B 站评论接口请求失败（HTTP "
                        + e.getStatusCode() + "），可能需要登录 Cookie 或触发频率限制");
            } catch (java.io.IOException e) {
                throw new Extractor.ExtractorException("B 站评论接口网络失败: " + safeMessage(e));
            }
            int code = root.optInt("code", -1);
            if (code != 0) {
                throw new Extractor.ExtractorException("B 站评论公开接口不可用 (code=" + code
                        + "): " + root.optString("message", "")
                        + (code == -403 || code == -412 ? "（可能触发风控/限流，请稍后重试或填写 Cookie）" : ""));
            }
            JSONObject data = root.optJSONObject("data");
            if (data == null) break;
            JSONObject pageInfo = data.optJSONObject("page");
            if (pageInfo != null && pageInfo.optInt("count", 0) > 0) {
                result.totalReported = Math.max(result.totalReported, pageInfo.optInt("count", 0));
            }
            JSONArray replies = data.optJSONArray("replies");
            if (replies == null || replies.length() == 0) break;
            int addedBefore = result.comments.size();
            for (int i = 0; i < replies.length(); i++) {
                JSONObject reply = replies.optJSONObject(i);
                if (reply == null) continue;
                CommentItem item = parseBilibiliReply(reply);
                if (item == null || !seen.add(item.id)) continue;
                result.comments.add(item);
                JSONArray nested = reply.optJSONArray("replies");
                if (nested != null) {
                    for (int n = 0; n < nested.length() && n < 3; n++) {
                        JSONObject child = nested.optJSONObject(n);
                        if (child == null) continue;
                        CommentItem childItem = parseBilibiliReply(child);
                        if (childItem != null && seen.add(childItem.id)) result.comments.add(childItem);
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
        item.likes = reply.optInt("like", 0);
        item.timeSeconds = reply.optLong("ctime", 0L);
        item.replyCount = reply.optInt("rcount", 0);
        JSONObject control = reply.optJSONObject("reply_control");
        item.location = control == null ? "" : control.optString("location", "");
        return item;
    }

    private static Result fetchGenericHtml(String url, Extractor.Logger logger) throws Exception {
        String html;
        try {
            Connection.Response response = Jsoup.connect(url)
                    .userAgent(UA).timeout(15000)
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
        Set<String> seen = new LinkedHashSet<>();
        Elements candidates = doc.select(
                "[class*=comment],[id*=comment],[class*=reply],[class*=review],[data-testid*=comment]");
        for (Element element : candidates) {
            if (result.comments.size() >= 60) break;
            String text = element.text().replaceAll("\\s+", " ").trim();
            if (text.length() < 6 || text.length() > 400) continue;
            // 跳过包裹大量子评论的容器，优先取最内层文本节点。
            if (element.select("[class*=comment],[class*=reply]").size() > 2) continue;
            if (!seen.add(text)) continue;
            CommentItem item = new CommentItem();
            item.id = Integer.toHexString(text.hashCode());
            item.text = text;
            item.author = element.attr("data-user");
            if (item.author.isEmpty()) item.author = "";
            item.location = "";
            result.comments.add(item);
        }
        log(logger, "通用网页评论区启发式抽取: " + result.comments.size() + " 条");
        if (result.comments.isEmpty()) {
            throw new Extractor.ExtractorException(
                    "未在公开页面找到静态评论区（评论可能需登录或由脚本动态加载），本工具不绕过限制");
        }
        return result;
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
