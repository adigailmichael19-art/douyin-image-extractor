package com.douyin.extractor;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;
import org.jsoup.Connection;
import org.jsoup.HttpStatusException;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.net.URL;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 7.0 通用平台适配器：任意公开 http(s) 分享链接 / 直链媒体。
 *
 * 使用 jsoup 抓取并解析 OpenGraph、Twitter Card、JSON-LD、video/audio/img 标签
 * 与 Readability 风格正文；遇到登录、验证码、付费墙或 401/403/429 时明确报错，
 * 不绕过访问控制、DRM 或平台风控。
 */
final class GenericWebAdapter {

    private static final Pattern URL_PATTERN = Pattern.compile("https?://[^\\s，。；、“”‘’）)】]+");
    private static final String UA_DESKTOP = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36";
    private static final Set<String> IMAGE_EXTS = new HashSet<>(Arrays.asList(
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "avif"));
    private static final Set<String> VIDEO_EXTS = new HashSet<>(Arrays.asList(
            "mp4", "webm", "mov", "m4v", "mkv"));
    private static final Set<String> AUDIO_EXTS = new HashSet<>(Arrays.asList(
            "mp3", "m4a", "aac", "ogg", "wav", "flac", "opus"));
    private static final Set<String> HLS_EXTS = new HashSet<>(Arrays.asList("m3u8", "mpd"));
    private static final String[] ANTIBOT_MARKERS = {
            "verify you are human", "just a moment", "captcha", "access denied",
            "安全验证", "人机验证", "滑块验证", "请登录后查看", "登录后继续"
    };
    private static final String[] NOISE_TOKENS = {
            "logo", "avatar", "icon", "emoji", "sprite", "spacer",
            "qrcode", "qr_code", "loading", "pixel", "favicon"
    };
    // 1.061 正文/元数据质量增强：容器评分、署名/日期微格式、尾部模板噪声清理。
    private static final Pattern SECTION_NOISE = Pattern.compile(
            "^(?:往年回顾|往期回顾|相关阅读|相关推荐|推荐阅读|延伸阅读|扩展阅读|热门评论|网友评论|"
                    + "精彩评论|猜你喜欢|为你推荐|精彩推荐|更多精彩|更多阅读|热门推荐|"
                    + "Related(?: articles| posts| stories)?|More from .{0,40}|You may also like|"
                    + "Read next|Up next|Recommended(?: for you)?|Further reading)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern TAIL_NOISE = Pattern.compile(
            "^(?:[•·\\-\\s]*(?:版权声明|免责声明|本文仅代表|本文来源|转载请注明|发表日期|发布时间|"
                    + "编辑|责任编辑|校对|审核|监制|来源)[:：].*|（完）|\\(完\\)|全文完|The End|END|"
                    + "文档信息|版权声明|免责声明|版权所有|免责条款|新闻报料|报料热线.*|报料邮箱.*|"
                    + "•?\\s*报料(?:热线|邮箱).*|沪ICP备.*|.*ICP备\\d+号.*|沪公网安备.*|.*公网安备.*|"
                    + "互联网新闻信息服务许可证.*|增值电信业务经营许可证.*|©.*|Copyright.*|"
                    + "All rights reserved.*|Register now.*|Follow us.*|Share(?: this| on)?.*|"
                    + "Tags?[:：].*|•?\\s*(?:澎湃新闻微博|澎湃新闻公众号|澎湃新闻抖音号|iPad版|"
                    + "SIXTH TONE|IP SHANGHAI|派生万物开放平台|下载客户端|扫码下载).*)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern LEADING_NOISE = Pattern.compile(
            "^(?:•|·|\\+?\\d{1,3}|•\\s*\\+?\\d{1,3}|登录|注册|分享|分享到.*|评论|首页|"
                    + "返回顶部|下载客户端|无障碍|扫码.*|关注我们|Subscribe|Share|Tweet|Follow us|Menu|Home|"
                    + "Skip to content)$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern BYLINE_LABEL = Pattern.compile(
            "^(?:作者|本文作者|文|撰文|记者)\\s*[:：]\\s*(.{1,40})$");
    private static final Pattern BYLINE_EN = Pattern.compile(
            "^(?:By|Written by)\\s+([\\p{L}\\p{N}][\\p{L}\\p{N} .'’\\-]{1,40})$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_LABEL = Pattern.compile(
            "^(?:日期|发布时间|发布日期|发表于|刊发时间|时间|Published(?: on)?|Posted(?: on)?)"
                    + "\\s*[:：]?\\s*(.{4,40})$",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern DATE_ZH = Pattern.compile(
            "(20\\d{2})\\s*年\\s*(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
    private static final Pattern DATE_ISO = Pattern.compile(
            "(20\\d{2})[-/.](\\d{1,2})[-/.](\\d{1,2})");
    private static final Pattern NEGATIVE_HINT = Pattern.compile(
            "(?i)(^|[-_ ])(nav|navbar|menu|header|footer|sidebar|aside|comment|comments|related|"
                    + "recommend|share|social|copyright|login|signin|signup|popup|modal|advert|ads|"
                    + "breadcrumb|pagination|toolbar|banner|subscribe|newsletter|beian|baoliao|qrcode)([-_ ]|$)");
    private static final Pattern POSITIVE_HINT = Pattern.compile(
            "(?i)(article|content|post|entry|story|detail|rich_media|main-text|text|body|markdown)");

    private GenericWebAdapter() {
    }

    static boolean matches(String url) {
        if (url == null) {
            return false;
        }
        String low = url.trim().toLowerCase(Locale.ROOT);
        return low.startsWith("http://") || low.startsWith("https://");
    }

    static String extractFirstUrl(String text) {
        if (text == null) {
            return "";
        }
        Matcher matcher = URL_PATTERN.matcher(text.trim());
        return matcher.find() ? matcher.group() : "";
    }

    static ContentItem extract(String rawText, Extractor.Logger logger) throws Exception {
        String url = extractFirstUrl(rawText);
        if (url.isEmpty()) {
            throw new Extractor.ExtractorException("内容中没有找到 http(s) 链接");
        }
        String ext = extension(url);
        if (HLS_EXTS.contains(ext)) {
            throw new Extractor.ExtractorException("这是 HLS/DASH 流媒体清单；当前版本不下载分片流");
        }
        if (IMAGE_EXTS.contains(ext) || VIDEO_EXTS.contains(ext) || AUDIO_EXTS.contains(ext)) {
            return buildDirect(url, "", logger);
        }
        log(logger, "通用链接解析: " + hostOf(url));
        Connection.Response response = null;
        int attempt = 0;
        Exception lastError = null;
        while (attempt < 2) {
            attempt++;
            try {
                response = Jsoup.connect(url)
                        .userAgent(UA_DESKTOP)
                        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                        .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.6")
                        .timeout(15000)
                        .maxBodySize(2 * 1024 * 1024)
                        .followRedirects(true)
                        .ignoreContentType(true)
                        .execute();
                lastError = null;
                break;
            } catch (HttpStatusException e) {
                lastError = e;
                int status = e.getStatusCode();
                if (status >= 500 && attempt < 2) {
                    sleepQuietly(250L);
                    continue;
                }
                throw statusError(status);
            } catch (java.net.SocketTimeoutException e) {
                lastError = e;
                if (attempt < 2) {
                    sleepQuietly(250L);
                    continue;
                }
                throw new Extractor.ExtractorException("页面请求超时，请检查网络后重试");
            } catch (java.io.IOException e) {
                lastError = e;
                if (attempt < 2) {
                    sleepQuietly(250L);
                    continue;
                }
                throw new Extractor.ExtractorException("页面请求失败: " + safeMessage(e));
            }
        }
        if (response == null) {
            throw new Extractor.ExtractorException("页面请求失败: " + safeMessage(lastError));
        }
        int status = response.statusCode();
        if (status >= 400) {
            throw statusError(status);
        }
        String finalUrl = response.url() == null ? url : response.url().toString();
        String contentType = response.contentType() == null
                ? "" : response.contentType().toLowerCase(Locale.ROOT);
        String directKind = directKind(finalUrl, contentType);
        if (!directKind.isEmpty() && !contentType.contains("html")) {
            return buildDirect(finalUrl, contentType, logger);
        }
        String html = response.body();
        if (html == null || html.trim().isEmpty()) {
            if (!directKind.isEmpty()) {
                return buildDirect(finalUrl, contentType, logger);
            }
            throw new Extractor.ExtractorException("页面内容为空，无法解析");
        }
        boolean htmlLike = contentType.contains("html") || contentType.contains("xml")
                || contentType.startsWith("text/") || html.substring(0, Math.min(2048, html.length()))
                .toLowerCase(Locale.ROOT).contains("<html");
        if (!htmlLike) {
            throw new Extractor.ExtractorException("不支持的响应类型（"
                    + (contentType.isEmpty() ? "未知" : contentType) + "），且链接不是媒体直链");
        }
        return parseHtml(html, finalUrl, logger);
    }

    private static Extractor.ExtractorException statusError(int status) {
        if (status == 401 || status == 402 || status == 403 || status == 407 || status == 451) {
            return new Extractor.ExtractorException(
                    "页面受访问限制（HTTP " + status + "），可能需要登录、付费或授权；本工具不绕过限制");
        }
        if (status == 429) {
            return new Extractor.ExtractorException("目标站点触发频率限制（HTTP 429），请稍后重试");
        }
        if (status == 404) {
            return new Extractor.ExtractorException("页面不存在或已失效（HTTP 404）");
        }
        return new Extractor.ExtractorException("页面无法访问（HTTP " + status + "）");
    }

    private static String directKind(String url, String contentType) {
        String ext = extension(url);
        String ct = contentType == null ? "" : contentType.toLowerCase(Locale.ROOT);
        if (IMAGE_EXTS.contains(ext) || ct.startsWith("image/")) {
            return ContentItem.KIND_NOTE;
        }
        if (VIDEO_EXTS.contains(ext) || ct.startsWith("video/")) {
            return ContentItem.KIND_VIDEO;
        }
        if (AUDIO_EXTS.contains(ext) || ct.startsWith("audio/")) {
            return ContentItem.KIND_AUDIO;
        }
        return "";
    }

    private static ContentItem buildDirect(String url, String contentType, Extractor.Logger logger) throws Exception {
        String kind = directKind(url, contentType);
        if (kind.isEmpty()) {
            throw new Extractor.ExtractorException("链接不是可识别的媒体文件");
        }
        String filename = fileNameOf(url);
        String host = hostOf(url);
        String origin = originOf(url);
        ContentItem item = new ContentItem();
        item.id = sha1(url).substring(0, 16);
        item.platform = ContentItem.PLATFORM_GENERIC;
        item.kind = kind;
        item.title = filename.isEmpty() ? host : filename;
        item.author = host;
        item.sourceUrl = url;
        item.coverUrl = kind.equals(ContentItem.KIND_NOTE) ? url : "";
        if (ContentItem.KIND_NOTE.equals(kind)) {
            item.imageUrls.add(url);
            List<String> candidates = new ArrayList<>();
            candidates.add(url);
            item.imageCandidates.add(candidates);
        } else if (ContentItem.KIND_VIDEO.equals(kind)) {
            item.videoUrls.add(url);
        } else if (ContentItem.KIND_AUDIO.equals(kind)) {
            item.audioUrls.add(url);
        }
        try {
            item.extra.put("site_name", host);
            item.extra.put("host", host);
            item.extra.put("description", item.title);
            item.extra.put("content_text", item.title);
            item.extra.put("page_title", item.title);
            item.extra.put("content_type", contentType == null ? "" : contentType);
            item.extra.put("download_referer", origin);
            item.extra.put("direct_media", true);
        } catch (org.json.JSONException ignored) {
            // JSONObject.put(String, String) does not fail in practice.
        }
        log(logger, "通用直链媒体（" + kind + "）: " + item.title);
        return item;
    }

    private static ContentItem parseHtml(String html, String finalUrl, Extractor.Logger logger)
            throws Exception {
        Document doc = Jsoup.parse(html, finalUrl);
        Map<String, List<String>> meta = readMeta(doc);
        JsonLd jsonLd = new JsonLd();
        for (Element script : doc.select("script")) {
            if (!script.attr("type").toLowerCase(Locale.ROOT).contains("ld+json")) {
                continue;
            }
            String raw = script.data();
            if (raw == null || raw.trim().isEmpty()) {
                continue;
            }
            try {
                Object parsed = new JSONTokener(raw.trim()).nextValue();
                jsonLd.feed(parsed);
            } catch (Exception ignored) {
                // Malformed JSON-LD on third-party pages must not abort extraction.
            }
        }
        String pageTitle = inline(doc.title());
        String preview = (pageTitle + " " + bodySnippet(doc)).toLowerCase(Locale.ROOT);
        boolean hasContent = !bodySnippet(doc).isEmpty();
        for (String marker : ANTIBOT_MARKERS) {
            if (preview.contains(marker)
                    && (!hasContent || pageTitle.toLowerCase(Locale.ROOT).contains(marker)
                    || bodySnippet(doc).length() < 60)) {
                throw new Extractor.ExtractorException("页面需要登录或安全验证，本工具不绕过访问限制");
            }
        }
        for (String marker : ANTIBOT_MARKERS) {
            if (pageTitle.toLowerCase(Locale.ROOT).contains(marker)) {
                throw new Extractor.ExtractorException("页面需要登录或安全验证，本工具不绕过访问限制");
            }
        }

        String canonical = resolve(finalUrl, firstLink(doc, "canonical"));
        String ogUrl = resolve(finalUrl, firstMeta(meta, "og:url"));
        String sourceUrl = !canonical.isEmpty() ? canonical : (!ogUrl.isEmpty() ? ogUrl : finalUrl);
        String host = hostOf(sourceUrl);
        String siteName = firstMeta(meta, "og:site_name");
        if (siteName.isEmpty() && !jsonLd.publishers.isEmpty()) {
            siteName = jsonLd.publishers.get(0);
        }
        if (siteName.isEmpty()) {
            siteName = host;
        }

        String title = firstMeta(meta, "og:title", "twitter:title");
        if (title.isEmpty() && !jsonLd.titles.isEmpty()) {
            title = inline(jsonLd.titles.get(0));
        }
        if (title.isEmpty()) {
            // 1.061：没有 og/JSON-LD 标题时优先取文章内 h1，其次清洗 <title> 的站点后缀。
            Element articleH1 = doc.selectFirst("article h1, main h1, [role=main] h1, h1");
            if (articleH1 != null) {
                title = cleanPageTitle(inline(articleH1.text()));
            }
            if (title.isEmpty()) {
                title = cleanPageTitle(pageTitle);
            }
        }
        if (title.isEmpty()) {
            title = host.isEmpty() ? "未命名网页" : host;
        }
        if (title.length() > 200) {
            title = title.substring(0, 200);
        }

        String description = firstMeta(meta, "og:description", "twitter:description", "description");
        if (description.isEmpty() && !jsonLd.descriptions.isEmpty()) {
            description = inline(jsonLd.descriptions.get(0));
        }
        String author = firstMeta(meta, "author", "article:author", "itemprop:author");
        if (author.toLowerCase(Locale.ROOT).startsWith("http")) {
            author = "";
        } else if (author.startsWith("@")) {
            author = author.substring(1);
        }
        author = cleanAuthor(author);
        if (author.isEmpty() && !jsonLd.authors.isEmpty()) {
            author = cleanAuthor(inline(jsonLd.authors.get(0)));
        }
        if (author.isEmpty()) {
            author = extractAuthorFromDoc(doc);
        }
        String published = firstMeta(meta, "article:published_time", "itemprop:datepublished",
                "datepublished", "pubdate", "publishdate");
        if (published.isEmpty()) {
            published = jsonLd.publishedAt;
        }
        if (published.isEmpty()) {
            published = jsonLd.modifiedAt;
        }
        if (published.isEmpty()) {
            published = extractDateFromDoc(doc);
        }

        List<String> trustedImages = new ArrayList<>();
        List<String> images = new ArrayList<>();
        List<String> videos = new ArrayList<>();
        List<String> audios = new ArrayList<>();
        List<String> hls = new ArrayList<>();

        for (String key : new String[]{"og:image", "og:image:url", "og:image:secure_url",
                "twitter:image", "twitter:image:src", "itemprop:image"}) {
            for (String value : metaValues(meta, key)) {
                String resolved = resolve(finalUrl, value);
                if (!resolved.isEmpty()) {
                    trustedImages.add(resolved);
                }
            }
        }
        for (String raw : jsonLd.images) {
            String resolved = resolve(finalUrl, raw);
            if (!resolved.isEmpty()) {
                trustedImages.add(resolved);
            }
        }
        for (String key : new String[]{"og:video", "og:video:url", "og:video:secure_url",
                "twitter:player:stream", "itemprop:video", "itemprop:contenturl"}) {
            for (String value : metaValues(meta, key)) {
                addVideo(videos, hls, images, finalUrl, value, trustedImages);
            }
        }
        for (String raw : jsonLd.videos) {
            addVideo(videos, hls, images, finalUrl, raw, trustedImages);
        }
        for (String key : new String[]{"og:audio", "og:audio:url", "og:audio:secure_url"}) {
            for (String value : metaValues(meta, key)) {
                String resolved = resolve(finalUrl, value);
                if (!resolved.isEmpty()) {
                    audios.add(resolved);
                }
            }
        }
        for (String raw : jsonLd.audios) {
            String resolved = resolve(finalUrl, raw);
            if (!resolved.isEmpty()) {
                audios.add(resolved);
            }
        }

        for (Element video : doc.select("video")) {
            String src = video.absUrl("src");
            if (!src.isEmpty()) {
                addVideo(videos, hls, images, finalUrl, src, trustedImages);
            }
            String poster = resolve(finalUrl, video.attr("poster"));
            if (!poster.isEmpty()) {
                trustedImages.add(poster);
            }
        }
        for (Element source : doc.select("source")) {
            String src = resolve(finalUrl, source.attr("src"));
            if (src.isEmpty()) {
                continue;
            }
            String type = source.attr("type").toLowerCase(Locale.ROOT);
            String parent = source.parent() == null ? "" : source.parent().tagName();
            if (type.startsWith("audio/") || "audio".equals(parent)) {
                audios.add(src);
            } else if (type.startsWith("video/") || "video".equals(parent)) {
                addVideo(videos, hls, images, finalUrl, src, trustedImages);
            } else if (IMAGE_EXTS.contains(extension(src))) {
                images.add(src);
            } else {
                addVideo(videos, hls, images, finalUrl, src, trustedImages);
            }
        }
        for (Element audio : doc.select("audio")) {
            String src = audio.absUrl("src");
            if (!src.isEmpty()) {
                audios.add(src);
            }
        }
        Elements imgElements = doc.select("img");
        for (Element img : imgElements) {
            if (images.size() >= 40) {
                break;
            }
            String raw = chooseImageSource(img);
            if (raw.isEmpty() || isNoiseImage(raw, img)) {
                continue;
            }
            String resolved = resolve(finalUrl, raw);
            if (!resolved.isEmpty()) {
                images.add(resolved);
            }
        }
        List<String> allImages = dedupe(concat(trustedImages, images), 40);
        List<String> videoList = dedupe(videos, 20);
        List<String> audioList = dedupe(audios, 20);
        List<String> hlsList = dedupe(hls, 10);

        ExtractedBody extracted = extractReadableText(doc, finalUrl, title, pageTitle);
        String extractedBody = extracted.text;
        String body = extractedBody;
        for (String candidate : jsonLd.bodies) {
            String cleaned = cleanText(candidate);
            if (cleaned.length() > body.length()) {
                body = cleaned;
                break;
            }
        }
        if (author.isEmpty()) {
            author = extracted.authorHint;
        }
        if (author.isEmpty()) {
            author = extractAuthorFromDoc(doc);
        }
        if (published.isEmpty()) {
            published = extracted.dateHint;
        }
        if (published.isEmpty()) {
            published = extractDateFromDoc(doc);
        }
        if (description.isEmpty() && !extracted.descHint.isEmpty()) {
            description = extracted.descHint;
        }
        if (body.length() > 20000) {
            body = body.substring(0, 20000).trim() + "…";
        }
        if (extractedBody.length() > 20000) {
            extractedBody = extractedBody.substring(0, 20000);
        }

        int durationMs = jsonLd.durationMs;
        if (durationMs <= 0) {
            String rawDuration = firstMeta(meta, "video:duration");
            if (!rawDuration.isEmpty()) {
                try {
                    durationMs = (int) (Double.parseDouble(rawDuration) * 1000);
                } catch (NumberFormatException ignored) {
                    durationMs = 0;
                }
            }
        }

        String kind;
        if (!videoList.isEmpty()) {
            kind = ContentItem.KIND_VIDEO;
        } else if (!allImages.isEmpty()) {
            kind = ContentItem.KIND_NOTE;
        } else if (!audioList.isEmpty()) {
            kind = ContentItem.KIND_AUDIO;
        } else {
            kind = ContentItem.KIND_TEXT;
        }

        ContentItem item = new ContentItem();
        item.id = sha1(sourceUrl).substring(0, 16);
        item.platform = ContentItem.PLATFORM_GENERIC;
        item.kind = kind;
        item.title = title;
        item.author = author;
        item.sourceUrl = sourceUrl;
        item.coverUrl = allImages.isEmpty() ? "" : allImages.get(0);
        if (ContentItem.KIND_NOTE.equals(kind)) {
            item.imageUrls = new ArrayList<>(allImages);
            for (String imageUrl : allImages) {
                List<String> one = new ArrayList<>();
                one.add(imageUrl);
                item.imageCandidates.add(one);
            }
        }
        item.videoUrls = new ArrayList<>(videoList);
        item.audioUrls = new ArrayList<>(audioList);
        item.durationMs = durationMs;
        try {
            item.extra.put("site_name", siteName);
            item.extra.put("host", host);
            item.extra.put("description", description);
            item.extra.put("content_text", body);
            item.extra.put("page_title", pageTitle);
            item.extra.put("content_type", "text/html");
            item.extra.put("published_at", published);
            item.extra.put("og_type", firstMeta(meta, "og:type"));
            item.extra.put("download_referer", originOf(sourceUrl));
            item.extra.put("generic", true);
            if (extracted.removedNoise > 0) {
                item.extra.put("noise_removed", extracted.removedNoise);
            }
            if (!hlsList.isEmpty()) {
                item.extra.put("hls_urls", new JSONArray(hlsList));
            }
            if (!jsonLd.types.isEmpty()) {
                item.extra.put("jsonld_types", new JSONArray(dedupe(jsonLd.types, 8)));
            }
        } catch (org.json.JSONException ignored) {
            // All values are non-null strings / arrays.
        }
        log(logger, "通用页面解析成功：" + siteName + "，图片 " + allImages.size()
                + "，视频 " + videoList.size() + "，音频 " + audioList.size()
                + "，正文 " + body.length() + " 字");
        if (!hlsList.isEmpty()) {
            log(logger, "检测到 HLS/DASH 流地址，当前版本不下载分片流，已保留在 info.json");
        }
        return item;
    }

    private static void addVideo(List<String> videos, List<String> hls, List<String> images,
                                 String base, String raw, List<String> trustedImages) {
        String url = resolve(base, raw);
        if (url.isEmpty()) {
            return;
        }
        if (HLS_EXTS.contains(extension(url))) {
            hls.add(url);
        } else if (looksLikeImage(url) && !VIDEO_EXTS.contains(extension(url))) {
            trustedImages.add(url);
        } else {
            videos.add(url);
        }
    }

    private static boolean looksLikeImage(String url) {
        String low = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (IMAGE_EXTS.contains(extension(low))) {
            return true;
        }
        for (String token : new String[]{"image", "photo", "picture", "thumbnail",
                "cover", "phead", "poster", "format=jpg", "format=png", "format=webp"}) {
            if (low.contains(token)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isNoiseImage(String url, Element img) {
        String low = url == null ? "" : url.toLowerCase(Locale.ROOT);
        if (low.endsWith(".svg") || low.contains("base64,") || low.startsWith("data:")) {
            return true;
        }
        for (String token : NOISE_TOKENS) {
            if (low.contains(token)) {
                return true;
            }
        }
        String hint = (img.className() + " " + img.id() + " " + img.attr("alt")
                + " " + img.attr("role")).toLowerCase(Locale.ROOT);
        for (String token : new String[]{"avatar", "logo", "icon", "emoji", "qrcode"}) {
            if (hint.contains(token)) {
                return true;
            }
        }
        for (String dim : new String[]{"width", "height"}) {
            String value = img.attr(dim).trim().toLowerCase(Locale.ROOT).replace("px", "");
            if (value.matches("\\d+") && Integer.parseInt(value) < 60) {
                return true;
            }
        }
        return false;
    }

    private static final Pattern TITLE_TRIM = Pattern.compile(
            "[\\s\\p{Punct}，。！？：；、“”‘’（）《》【】—…·|\\-]+");

    private static final class ExtractedBody {
        final String text;
        final String authorHint;
        final String dateHint;
        final String descHint;
        final int removedNoise;

        ExtractedBody(String text, String authorHint, String dateHint, String descHint,
                      int removedNoise) {
            this.text = text == null ? "" : text;
            this.authorHint = authorHint == null ? "" : authorHint;
            this.dateHint = dateHint == null ? "" : dateHint;
            this.descHint = descHint == null ? "" : descHint;
            this.removedNoise = removedNoise;
        }
    }

    private static ExtractedBody extractReadableText(Document doc, String base, String title,
                                                     String pageTitle) {
        Document working = doc.clone();
        working.select("script,style,noscript,svg,canvas,iframe,nav,footer,header,aside,form,"
                + "button,select,template,[aria-hidden=true]").remove();
        Element container = chooseContentContainer(working);
        if (container == null) {
            return new ExtractedBody("", "", "", "", 0);
        }
        List<String> blocks = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Element element : container.select(
                "h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,figcaption,tr")) {
            if (isNestedBlock(element, container)) {
                continue;
            }
            String text;
            if ("tr".equals(element.tagName())) {
                StringBuilder row = new StringBuilder();
                for (Element cell : element.select("th,td")) {
                    String cellText = inline(cell.text());
                    if (!cellText.isEmpty()) {
                        if (row.length() > 0) {
                            row.append(" | ");
                        }
                        row.append(cellText);
                    }
                }
                text = row.toString();
            } else if ("li".equals(element.tagName())) {
                text = "• " + inline(element.text());
            } else if ("pre".equals(element.tagName())) {
                text = cleanText(element.wholeText());
            } else {
                text = cleanText(element.text());
            }
            if (!text.isEmpty() && seen.add(text)) {
                blocks.add(text);
            }
        }
        int removedNoise = 0;
        // 1) 开头低信息量控件/导航残留（例如 “• / 登录 / • +1”）。
        int first = 0;
        while (first < blocks.size() && isLeadingNoise(blocks.get(first))) {
            first++;
        }
        if (first > 0) {
            removedNoise += first;
            blocks = new ArrayList<>(blocks.subList(first, blocks.size()));
        }
        // 2) 去掉与标题重复的首块（短文本页保留，避免正文只剩一句话）。
        if (!blocks.isEmpty() && isTitleBlock(blocks.get(0), title, pageTitle)
                && totalLength(blocks, 1) >= 120) {
            blocks.remove(0);
            removedNoise++;
        }
        // 3) 识别开头署名/日期块并转成结构化元数据，正文里不再重复排版。
        String authorHint = "";
        String dateHint = "";
        boolean[] drop = new boolean[blocks.size()];
        int scanLimit = Math.min(12, blocks.size());
        for (int i = 0; i < scanLimit; i++) {
            String block = blocks.get(i);
            String hintAuthor = parseByline(block);
            if (!hintAuthor.isEmpty()) {
                if (authorHint.isEmpty()) {
                    authorHint = hintAuthor;
                }
                if (isStandaloneByline(block)) {
                    drop[i] = true;
                    continue;
                }
            }
            String hintDate = parseDateLine(block);
            if (!hintDate.isEmpty()) {
                if (dateHint.isEmpty()) {
                    dateHint = hintDate;
                }
                if (isStandaloneDate(block)) {
                    drop[i] = true;
                }
            }
        }
        List<String> kept = new ArrayList<>(blocks.size());
        for (int i = 0; i < blocks.size(); i++) {
            if (drop[i]) {
                removedNoise++;
            } else {
                kept.add(blocks.get(i));
            }
        }
        blocks = kept;
        first = 0;
        while (first < blocks.size() && isLeadingNoise(blocks.get(first))) {
            first++;
        }
        if (first > 0) {
            removedNoise += first;
            blocks = new ArrayList<>(blocks.subList(first, blocks.size()));
        }
        // 4) 截断尾部 “往年回顾 / 相关阅读 / Related” 等模板区块。
        int marker = -1;
        int half = blocks.size() / 2;
        for (int i = blocks.size() - 1; i >= Math.max(1, half); i--) {
            String b = inline(blocks.get(i));
            if (b.length() <= 40 && SECTION_NOISE.matcher(b).matches()) {
                marker = i;
                break;
            }
        }
        if (marker >= 0) {
            removedNoise += blocks.size() - marker;
            blocks = new ArrayList<>(blocks.subList(0, marker));
        }
        // 5) 去掉末尾版权、备案、推广等页脚噪声块。
        while (!blocks.isEmpty() && isTailNoise(blocks.get(blocks.size() - 1))) {
            blocks.remove(blocks.size() - 1);
            removedNoise++;
        }
        String descHint = buildDescHint(blocks);
        String joined = cleanText(join(blocks, "\n\n"));
        if (joined.isEmpty()) {
            joined = cleanText(container.text());
        }
        return new ExtractedBody(joined, authorHint, dateHint, descHint, removedNoise);
    }

    private static Element chooseContentContainer(Document working) {
        Element mainArticle = pickMainArticle(working);
        List<Element> candidates = new ArrayList<>();
        if (mainArticle != null) {
            // 1.061：页面存在实质性 <article> 时只在其内部选择（避免外层容器把评论区一起算进正文）。
            candidates.add(mainArticle);
            candidates.addAll(mainArticle.select("section,div"));
        } else {
            candidates.addAll(working.select("article,main,[role=main],section,div"));
        }
        Element best = null;
        double bestScore = -1;
        for (Element candidate : candidates) {
            String text = candidate.text();
            int length = text.length();
            if (length < 60) {
                continue;
            }
            String hint = (candidate.className() + " " + candidate.id())
                    .toLowerCase(Locale.ROOT);
            boolean negative = NEGATIVE_HINT.matcher(hint).find();
            int linkLength = candidate.select("a").text().length();
            double linkDensity = linkLength / (double) Math.max(1, length);
            if (!negative && linkDensity > 0.55) {
                continue;
            }
            int pText = 0;
            int pCount = 0;
            for (Element block : candidate.select(
                    "p,h1,h2,h3,h4,h5,h6,li,blockquote,pre,figcaption")) {
                if (isNestedBlock(block, candidate)) {
                    continue;
                }
                int bl = block.text().length();
                if (bl == 0) {
                    continue;
                }
                pText += bl;
                if (bl >= 20) {
                    pCount++;
                }
            }
            if (pText < 40) {
                continue;
            }
            double paraDensity = pText / (double) Math.max(1, length);
            int offText = Math.max(0, length - pText);
            double score = pText * (0.50 + 0.50 * paraDensity) - offText * 0.55
                    + pCount * 10.0 - linkLength * 1.8 - (negative ? 1500.0 : 0.0);
            if ("article".equals(candidate.tagName())) {
                score += 80;
            } else if ("main".equals(candidate.tagName())) {
                score += 20;
            } else if ("section".equals(candidate.tagName())) {
                score += 8;
            }
            if ("main".equalsIgnoreCase(candidate.attr("role"))) {
                score += 35;
            }
            if (POSITIVE_HINT.matcher(hint).find()) {
                score += 30;
            }
            if (score > bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        if (best != null) {
            return best;
        }
        Element container = working.selectFirst("article");
        if (container == null) {
            container = working.selectFirst("main");
        }
        if (container == null) {
            container = working.selectFirst("[role=main]");
        }
        if (container == null) {
            container = working.body();
        }
        return container;
    }

    private static Element pickMainArticle(Document working) {
        Element best = null;
        int bestText = 0;
        for (Element article : working.select("article")) {
            String hint = (article.className() + " " + article.id()).toLowerCase(Locale.ROOT);
            if (NEGATIVE_HINT.matcher(hint).find()) {
                continue;
            }
            int length = article.text().length();
            if (length < 200) {
                continue;
            }
            int pText = 0;
            for (Element block : article.select("p,li,blockquote,pre,figcaption")) {
                if (!isNestedBlock(block, article)) {
                    pText += block.text().length();
                }
            }
            if (pText < 100) {
                continue;
            }
            if (pText > bestText) {
                bestText = pText;
                best = article;
            }
        }
        return best;
    }

    private static boolean isLeadingNoise(String block) {
        String t = inline(block);
        return !t.isEmpty() && t.length() <= 30 && LEADING_NOISE.matcher(t).matches();
    }

    private static String titleKey(String value) {
        if (value == null) {
            return "";
        }
        return TITLE_TRIM.matcher(value).replaceAll("").toLowerCase(Locale.ROOT);
    }

    private static boolean isTitleBlock(String block, String title, String pageTitle) {
        String key = titleKey(block);
        if (key.isEmpty()) {
            return false;
        }
        String tk = titleKey(title);
        if (!tk.isEmpty() && key.equals(tk)) {
            return true;
        }
        String pk = titleKey(pageTitle);
        return !pk.isEmpty() && key.equals(pk);
    }

    private static int totalLength(List<String> blocks, int from) {
        int total = 0;
        for (int i = Math.max(0, from); i < blocks.size(); i++) {
            total += blocks.get(i).length();
        }
        return total;
    }

    private static String parseByline(String block) {
        String t = inline(block);
        if (t.isEmpty() || t.length() > 60) {
            return "";
        }
        Matcher m = BYLINE_LABEL.matcher(t);
        if (m.matches()) {
            return cleanAuthor(m.group(1));
        }
        m = BYLINE_EN.matcher(t);
        if (m.matches()) {
            return cleanAuthor(m.group(1));
        }
        return "";
    }

    private static boolean isStandaloneByline(String block) {
        String t = inline(block);
        return t.length() <= 60 && (BYLINE_LABEL.matcher(t).matches()
                || BYLINE_EN.matcher(t).matches());
    }

    private static String cleanAuthor(String raw) {
        String a = inline(raw);
        a = a.replaceFirst("^(?:作者|文|撰文|By|Written by)\\s*[:：]?\\s*", "");
        if (a.startsWith("@")) {
            a = a.substring(1);
        }
        if (a.length() < 2 || a.length() > 40
                || a.toLowerCase(Locale.ROOT).startsWith("http")) {
            return "";
        }
        return a;
    }

    private static String parseDateLine(String block) {
        String t = inline(block);
        if (t.isEmpty() || t.length() > 60) {
            return "";
        }
        Matcher m = DATE_LABEL.matcher(t);
        if (!m.matches()) {
            return "";
        }
        return normalizeDate(m.group(1));
    }

    private static boolean isStandaloneDate(String block) {
        String t = inline(block);
        if (t.length() > 60) {
            return false;
        }
        Matcher m = DATE_LABEL.matcher(t);
        return m.matches() && !normalizeDate(m.group(1)).isEmpty();
    }

    private static String normalizeDate(String raw) {
        if (raw == null) {
            return "";
        }
        String t = inline(raw);
        Matcher zh = DATE_ZH.matcher(t);
        if (zh.find()) {
            return String.format(Locale.ROOT, "%s-%02d-%02d", zh.group(1),
                    parseInt(zh.group(2)), parseInt(zh.group(3)));
        }
        Matcher iso = DATE_ISO.matcher(t);
        if (iso.find()) {
            return String.format(Locale.ROOT, "%s-%02d-%02d", iso.group(1),
                    parseInt(iso.group(2)), parseInt(iso.group(3)));
        }
        return "";
    }

    private static String extractAuthorFromDoc(Document doc) {
        Element root = doc.selectFirst("article");
        if (root == null) {
            root = doc.selectFirst("main");
        }
        if (root == null) {
            root = doc.body();
        }
        if (root == null) {
            return "";
        }
        Element el = root.selectFirst(".vcard.author .fn, .author .fn, .fn.author, [rel=author], "
                + "[itemprop=author] [itemprop=name], [itemprop=author], .byline, .author-name, "
                + ".post-author, .entry-author, .article-author");
        if (el == null) {
            return "";
        }
        String raw = el.attr("content");
        if (raw == null || raw.trim().isEmpty()) {
            raw = el.text();
        }
        String author = cleanAuthor(raw);
        return "admin".equalsIgnoreCase(author) ? "" : author;
    }

    private static String extractDateFromDoc(Document doc) {
        Element root = doc.selectFirst("article");
        if (root == null) {
            root = doc.selectFirst("main");
        }
        if (root == null) {
            root = doc.body();
        }
        if (root == null) {
            return "";
        }
        String[] selectors = {"abbr.published", "time[datetime]", "time[pubdate]",
                "[itemprop=datePublished]", ".published", ".entry-date", ".post-date",
                ".article-date"};
        for (String selector : selectors) {
            for (Element el : root.select(selector)) {
                String raw = el.attr("title");
                if (raw.isEmpty()) {
                    raw = el.attr("datetime");
                }
                if (raw.isEmpty()) {
                    raw = el.attr("content");
                }
                if (raw.isEmpty()) {
                    raw = el.text();
                }
                raw = inline(raw);
                if (raw.isEmpty()) {
                    continue;
                }
                String normalized = normalizeDate(raw);
                if (!normalized.isEmpty()) {
                    if (raw.matches("20\\d{2}-\\d{2}-\\d{2}T.*")) {
                        return raw;
                    }
                    return normalized;
                }
            }
        }
        return "";
    }

    private static String buildDescHint(List<String> blocks) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < blocks.size() && i < 3 && sb.length() < 60; i++) {
            String b = inline(blocks.get(i));
            if (b.length() < 12) {
                continue;
            }
            if (sb.length() > 0) {
                sb.append(' ');
            }
            sb.append(b);
        }
        if (sb.length() == 0 && !blocks.isEmpty()) {
            sb.append(inline(blocks.get(0)));
        }
        String out = sb.toString();
        if (out.length() > 160) {
            out = out.substring(0, 160).trim() + "…";
        }
        return out;
    }

    private static boolean isTailNoise(String block) {
        String t = inline(block);
        if (t.isEmpty()) {
            return true;
        }
        if (t.length() > 140) {
            return false;
        }
        return TAIL_NOISE.matcher(t).matches();
    }

    private static String cleanPageTitle(String raw) {
        String t = inline(raw);
        if (t.isEmpty()) {
            return "";
        }
        String[] separators = {" - ", " | ", " — ", " – ", " _ "};
        for (String sep : separators) {
            int index = t.lastIndexOf(sep);
            if (index >= 4 && t.length() - index - sep.length() <= 24
                    && t.length() - index - sep.length() >= 2) {
                String stripped = t.substring(0, index).trim();
                if (stripped.length() >= 4) {
                    return stripped;
                }
            }
        }
        return t;
    }

    private static String chooseImageSource(Element img) {
        String best = "";
        double bestScore = -1;
        for (String attr : new String[]{"src", "data-original", "data-src", "data-lazy-src",
                "data-actualsrc", "data-url"}) {
            String raw = img.attr(attr).trim();
            if (raw.isEmpty() || raw.startsWith("data:") || raw.startsWith("blob:")) {
                continue;
            }
            double score = "src".equals(attr) ? 800.0 : 1000.0;
            if (score > bestScore) {
                bestScore = score;
                best = raw;
            }
        }
        String srcset = img.attr("srcset").trim();
        if (!srcset.isEmpty()) {
            for (String entry : srcset.split(",")) {
                String[] parts = entry.trim().split("\\s+");
                if (parts.length == 0 || parts[0].isEmpty()
                        || parts[0].startsWith("data:") || parts[0].startsWith("blob:")) {
                    continue;
                }
                double score = 500.0;
                if (parts.length > 1) {
                    String descriptor = parts[1].toLowerCase(Locale.ROOT);
                    try {
                        if (descriptor.endsWith("w")) {
                            score = Double.parseDouble(
                                    descriptor.substring(0, descriptor.length() - 1));
                        } else if (descriptor.endsWith("x")) {
                            score = Double.parseDouble(
                                    descriptor.substring(0, descriptor.length() - 1)) * 1000.0;
                        }
                    } catch (NumberFormatException ignored) {
                        score = 500.0;
                    }
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = parts[0];
                }
            }
        }
        return best;
    }

    private static boolean isNestedBlock(Element element, Element root) {
        Element parent = element.parent();
        while (parent != null && parent != root) {
            if (parent.tagName().matches("h[1-6]|p|li|blockquote|pre|figcaption|tr")) {
                return true;
            }
            parent = parent.parent();
        }
        return false;
    }

    private static String bodySnippet(Document doc) {
        if (doc == null || doc.body() == null) {
            return "";
        }
        String text = doc.body().text();
        return text.length() > 1200 ? text.substring(0, 1200) : text;
    }

    private static Map<String, List<String>> readMeta(Document doc) {
        Map<String, List<String>> meta = new HashMap<>();
        for (Element element : doc.select("meta")) {
            String content = element.attr("content").trim();
            if (content.isEmpty()) {
                continue;
            }
            String property = element.attr("property").trim().toLowerCase(Locale.ROOT);
            String name = element.attr("name").trim().toLowerCase(Locale.ROOT);
            String itemprop = element.attr("itemprop").trim().toLowerCase(Locale.ROOT);
            if (!property.isEmpty()) {
                addMeta(meta, property, content);
            }
            if (!name.isEmpty()) {
                addMeta(meta, name, content);
            }
            if (!itemprop.isEmpty()) {
                addMeta(meta, "itemprop:" + itemprop, content);
            }
        }
        return meta;
    }

    private static void addMeta(Map<String, List<String>> meta, String key, String value) {
        List<String> values = meta.get(key);
        if (values == null) {
            values = new ArrayList<>();
            meta.put(key, values);
        }
        values.add(value);
    }

    private static List<String> metaValues(Map<String, List<String>> meta, String key) {
        List<String> values = meta.get(key.toLowerCase(Locale.ROOT));
        return values == null ? new ArrayList<String>() : values;
    }

    private static String firstMeta(Map<String, List<String>> meta, String... keys) {
        for (String key : keys) {
            for (String value : metaValues(meta, key)) {
                String cleaned = inline(value);
                if (!cleaned.isEmpty()) {
                    return cleaned;
                }
            }
        }
        return "";
    }

    private static String firstLink(Document doc, String rel) {
        for (Element link : doc.select("link[rel]")) {
            String value = link.attr("rel").toLowerCase(Locale.ROOT);
            if (value.equals(rel) || value.contains(" " + rel + " ")) {
                return link.attr("href");
            }
        }
        return "";
    }

    static String cleanText(String raw) {
        return DocumentFormatter.cleanText(raw);
    }

    static String inline(String raw) {
        return DocumentFormatter.inlineText(raw);
    }

    private static String join(List<String> values, String sep) {
        StringBuilder out = new StringBuilder();
        for (String value : values) {
            if (value == null || value.isEmpty()) {
                continue;
            }
            if (out.length() > 0) {
                out.append(sep);
            }
            out.append(value);
        }
        return out.toString();
    }

    private static List<String> concat(List<String> a, List<String> b) {
        List<String> out = new ArrayList<>(a);
        out.addAll(b);
        return out;
    }

    private static List<String> dedupe(List<String> values, int limit) {
        LinkedHashSet<String> set = new LinkedHashSet<>();
        for (String value : values) {
            if (value != null && !value.isEmpty()) {
                set.add(value);
                if (set.size() >= limit) {
                    break;
                }
            }
        }
        return new ArrayList<>(set);
    }

    static String resolve(String base, String raw) {
        if (raw == null) {
            return "";
        }
        String value = raw.trim().replace("\"", "").replace("'", "");
        if (value.isEmpty()) {
            return "";
        }
        String low = value.toLowerCase(Locale.ROOT);
        if (low.startsWith("data:") || low.startsWith("javascript:")
                || low.startsWith("blob:") || low.startsWith("about:")
                || low.startsWith("mailto:") || low.startsWith("tel:")) {
            return "";
        }
        try {
            URL url = new URL(new URL(base), value);
            String protocol = url.getProtocol().toLowerCase(Locale.ROOT);
            if (!protocol.equals("http") && !protocol.equals("https")) {
                return "";
            }
            return url.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static String extension(String url) {
        if (url == null) {
            return "";
        }
        try {
            String path = new URL(url).getPath().toLowerCase(Locale.ROOT);
            String name = path.substring(path.lastIndexOf('/') + 1);
            int dot = name.lastIndexOf('.');
            return dot >= 0 ? name.substring(dot + 1) : "";
        } catch (Exception e) {
            String clean = url.toLowerCase(Locale.ROOT).split("[?#]")[0];
            int slash = clean.lastIndexOf('/');
            int dot = clean.lastIndexOf('.');
            return dot > slash ? clean.substring(dot + 1) : "";
        }
    }

    private static String hostOf(String url) {
        try {
            String host = new URL(url).getHost();
            return host == null ? "" : host;
        } catch (Exception e) {
            return "";
        }
    }

    private static String originOf(String url) {
        try {
            URL parsed = new URL(url);
            int port = parsed.getPort();
            String portPart = port > 0 ? ":" + port : "";
            return parsed.getProtocol() + "://" + parsed.getHost() + portPart + "/";
        } catch (Exception e) {
            return "";
        }
    }

    private static String fileNameOf(String url) {
        try {
            String path = new URL(url).getPath();
            String name = path.substring(path.lastIndexOf('/') + 1);
            try {
                return URLDecoder.decode(name, StandardCharsets.UTF_8.name());
            } catch (Exception e) {
                return name;
            }
        } catch (Exception e) {
            return "";
        }
    }

    static String sha1(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-1");
            byte[] bytes = digest.digest((text == null ? "" : text).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte value : bytes) {
                hex.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(text == null ? 0 : text.hashCode());
        }
    }

    private static int parseIsoDuration(String value) {
        if (value == null) {
            return 0;
        }
        Matcher matcher = Pattern.compile(
                "^P?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+(?:\\.\\d+)?)S)?)?$",
                Pattern.CASE_INSENSITIVE).matcher(value.trim());
        if (!matcher.matches()) {
            return 0;
        }
        int days = parseInt(matcher.group(1));
        int hours = parseInt(matcher.group(2));
        int minutes = parseInt(matcher.group(3));
        double seconds = 0;
        try {
            seconds = matcher.group(4) == null ? 0 : Double.parseDouble(matcher.group(4));
        } catch (NumberFormatException ignored) {
            seconds = 0;
        }
        return (int) ((((days * 24L + hours) * 60L + minutes) * 60L + seconds) * 1000L);
    }

    private static int parseInt(String value) {
        try {
            return value == null ? 0 : Integer.parseInt(value);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String safeMessage(Throwable t) {
        if (t == null) {
            return "未知错误";
        }
        String message = t.getMessage();
        return message == null || message.isEmpty() ? t.getClass().getSimpleName() : message;
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void log(Extractor.Logger logger, String message) {
        if (logger != null) {
            logger.log(message);
        }
    }

    /** JSON-LD (schema.org) recursive collector. */
    private static final class JsonLd {
        final List<String> titles = new ArrayList<>();
        final List<String> descriptions = new ArrayList<>();
        final List<String> authors = new ArrayList<>();
        final List<String> publishers = new ArrayList<>();
        final List<String> images = new ArrayList<>();
        final List<String> videos = new ArrayList<>();
        final List<String> audios = new ArrayList<>();
        final List<String> bodies = new ArrayList<>();
        final List<String> types = new ArrayList<>();
        String publishedAt = "";
        String modifiedAt = "";
        int durationMs = 0;

        void feed(Object node) {
            if (node instanceof JSONArray) {
                JSONArray array = (JSONArray) node;
                for (int i = 0; i < array.length(); i++) {
                    feed(array.opt(i));
                }
                return;
            }
            if (!(node instanceof JSONObject)) {
                return;
            }
            JSONObject object = (JSONObject) node;
            List<String> typeNames = readTypes(object.opt("@type"));
            types.addAll(typeNames);
            boolean isArticle = containsAny(typeNames, "Article", "NewsArticle",
                    "BlogPosting", "Report", "SocialMediaPosting", "WebPage");
            boolean isVideo = containsAny(typeNames, "VideoObject", "VideoClip");
            boolean isImage = containsAny(typeNames, "ImageObject");
            boolean isAudio = containsAny(typeNames, "AudioObject");
            if (!typeNames.isEmpty() && (isArticle || isVideo || isImage || isAudio)) {
                for (String key : new String[]{"headline", "name"}) {
                    String value = object.optString(key, "").trim();
                    if (!value.isEmpty()) {
                        titles.add(value);
                        break;
                    }
                }
                for (String key : new String[]{"description", "abstract"}) {
                    String value = object.optString(key, "").trim();
                    if (!value.isEmpty()) {
                        descriptions.add(value);
                        break;
                    }
                }
                for (String key : new String[]{"articleBody", "text"}) {
                    String value = object.optString(key, "").trim();
                    if (value.length() > 20) {
                        bodies.add(value);
                        break;
                    }
                }
                Object author = object.opt("author");
                readNames(author, authors);
                Object publisher = object.opt("publisher");
                readNames(publisher, publishers);
                String date = object.optString("datePublished", "").trim();
                if (!date.isEmpty()) {
                    publishedAt = date;
                }
                String modified = object.optString("dateModified", "").trim();
                if (!modified.isEmpty()) {
                    modifiedAt = modified;
                }
                String duration = object.optString("duration", "").trim();
                if (!duration.isEmpty()) {
                    durationMs = Math.max(durationMs, parseIsoDuration(duration));
                }
                if (isVideo) {
                    collectUrls(object.opt("contentUrl"), videos, false);
                    collectUrls(object.opt("url"), videos, false);
                    collectUrls(object.opt("embedUrl"), videos, false);
                } else if (isAudio) {
                    collectUrls(object.opt("contentUrl"), audios, false);
                    collectUrls(object.opt("url"), audios, false);
                } else if (isImage) {
                    collectUrls(object.opt("contentUrl"), images, false);
                    collectUrls(object.opt("url"), images, false);
                }
                collectUrls(object.opt("thumbnailUrl"), images, false);
                collectUrls(object.opt("image"), images, false);
                if (object.opt("video") != null) {
                    feed(object.opt("video"));
                }
                if (object.opt("audio") != null) {
                    feed(object.opt("audio"));
                }
            }
            for (String key : new String[]{"@graph", "mainEntity", "itemListElement"}) {
                Object child = object.opt(key);
                if (child instanceof JSONObject || child instanceof JSONArray) {
                    feed(child);
                }
            }
            Object main = object.opt("mainEntityOfPage");
            if (main instanceof JSONObject) {
                feed(main);
            }
        }

        private static List<String> readTypes(Object value) {
            List<String> out = new ArrayList<>();
            if (value instanceof String) {
                out.add((String) value);
            } else if (value instanceof JSONArray) {
                JSONArray array = (JSONArray) value;
                for (int i = 0; i < array.length(); i++) {
                    String type = array.optString(i, "");
                    if (!type.isEmpty()) {
                        out.add(type);
                    }
                }
            }
            return out;
        }

        private static boolean containsAny(List<String> values, String... expected) {
            for (String value : values) {
                for (String want : expected) {
                    if (want.equals(value)) {
                        return true;
                    }
                }
            }
            return false;
        }

        private static void readNames(Object node, List<String> out) {
            if (node instanceof String) {
                String text = ((String) node).trim();
                if (!text.isEmpty()) {
                    out.add(text);
                }
            } else if (node instanceof JSONObject) {
                JSONObject object = (JSONObject) node;
                for (String key : new String[]{"name", "alternateName"}) {
                    String text = object.optString(key, "").trim();
                    if (!text.isEmpty()) {
                        out.add(text);
                        return;
                    }
                }
            } else if (node instanceof JSONArray) {
                JSONArray array = (JSONArray) node;
                for (int i = 0; i < array.length(); i++) {
                    readNames(array.opt(i), out);
                }
            }
        }

        private static void collectUrls(Object node, List<String> out, boolean image) {
            if (node == null) {
                return;
            }
            if (node instanceof String) {
                String text = ((String) node).trim();
                if (!text.isEmpty()) {
                    out.add(text);
                }
            } else if (node instanceof JSONArray) {
                JSONArray array = (JSONArray) node;
                for (int i = 0; i < array.length(); i++) {
                    collectUrls(array.opt(i), out, image);
                }
            } else if (node instanceof JSONObject) {
                JSONObject object = (JSONObject) node;
                for (String key : new String[]{"contentUrl", "url", "embedUrl", "@id"}) {
                    if (object.has(key)) {
                        collectUrls(object.opt(key), out, image);
                    }
                }
            }
        }
    }
}
