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
            title = pageTitle;
        }
        if (title.isEmpty()) {
            Element h1 = doc.selectFirst("h1");
            if (h1 != null) {
                title = inline(h1.text());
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
        String author = firstMeta(meta, "author", "article:author");
        if (author.toLowerCase(Locale.ROOT).startsWith("http")) {
            author = "";
        } else if (author.startsWith("@")) {
            author = author.substring(1);
        }
        if (author.isEmpty() && !jsonLd.authors.isEmpty()) {
            author = inline(jsonLd.authors.get(0));
        }
        String published = firstMeta(meta, "article:published_time");
        if (published.isEmpty()) {
            published = jsonLd.publishedAt;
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
            String raw = img.attr("src");
            if (raw.isEmpty()) {
                raw = img.attr("data-src");
            }
            if (raw.isEmpty()) {
                raw = img.attr("data-original");
            }
            if (raw.isEmpty()) {
                raw = img.attr("data-lazy-src");
            }
            if (raw.isEmpty() && !img.attr("srcset").isEmpty()) {
                raw = img.attr("srcset").split(",")[0].trim().split("\\s+")[0];
            }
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

        String extractedBody = extractReadableText(doc, finalUrl);
        String body = extractedBody;
        for (String candidate : jsonLd.bodies) {
            String cleaned = cleanText(candidate);
            if (cleaned.length() > body.length()) {
                body = cleaned;
                break;
            }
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

    private static String extractReadableText(Document doc, String base) {
        Document working = doc.clone();
        working.select("script,style,noscript,svg,canvas,iframe,nav,footer,header,"
                + "aside,form,button,select,template").remove();
        Element container = working.selectFirst("article");
        if (container == null) {
            container = working.selectFirst("main");
        }
        if (container == null) {
            container = working.selectFirst("[role=main]");
        }
        if (container == null) {
            Element best = null;
            int bestScore = 0;
            for (Element candidate : working.select("article,main,section,div")) {
                String text = candidate.text();
                int length = text.length();
                if (length < 60) {
                    continue;
                }
                int linkLength = candidate.select("a").text().length();
                int score = length - linkLength * 2;
                if ("section".equals(candidate.tagName())) {
                    score += 10;
                }
                if (score > bestScore) {
                    bestScore = score;
                    best = candidate;
                }
            }
            container = best != null ? best : working.body();
        }
        if (container == null) {
            return "";
        }
        List<String> blocks = new ArrayList<>();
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
            } else {
                text = cleanText(element.text());
            }
            if (!text.isEmpty() && !blocks.contains(text)) {
                blocks.add(text);
            }
        }
        String joined = cleanText(join(blocks, "\n\n"));
        if (joined.isEmpty()) {
            joined = cleanText(container.text());
        }
        if (joined.length() > 20000) {
            joined = joined.substring(0, 20000).trim() + "…";
        }
        return joined;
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
