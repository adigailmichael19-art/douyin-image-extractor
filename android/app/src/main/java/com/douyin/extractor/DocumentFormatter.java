package com.douyin.extractor;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.text.StringEscapeUtils;
import org.commonmark.ext.autolink.AutolinkExtension;
import org.commonmark.ext.front.matter.YamlFrontMatterExtension;
import org.commonmark.ext.heading.anchor.HeadingAnchorExtension;
import org.commonmark.ext.image.attributes.ImageAttributesExtension;
import org.commonmark.ext.ins.InsExtension;
import org.commonmark.ext.gfm.strikethrough.StrikethroughExtension;
import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.ext.task.list.items.TaskListItemsExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.json.JSONObject;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.select.Elements;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 7.0 文档处理核心：基于开源 jsoup（MIT）、commonmark-java（BSD-2-Clause）与
 * Apache Commons Text/Lang（Apache-2.0）实现 HTML/Markdown 清洗、正文抽取与
 * 中文按显示宽度折行的 TXT 排版。
 */
final class DocumentFormatter {

    static final int DEFAULT_WIDTH = 38;
    // 1.02 性能优化：预编译热路径正则，避免每行/每次排版重复编译 Pattern。
    private static final Pattern INLINE_SPACE = Pattern.compile("[ \\t\\f\\u000b]+");
    private static final Pattern MULTI_NEWLINE = Pattern.compile("\\n{3,}");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern PARAGRAPH_SPLIT = Pattern.compile("\\n\\s*\\n");

    private DocumentFormatter() {
    }

    static String platformLabel(String platform, JSONObject extra) {
        if (ContentItem.PLATFORM_GENERIC.equals(platform)) {
            String site = "";
            if (extra != null) {
                site = extra.optString("site_name", "");
                if (site.isEmpty()) {
                    site = extra.optString("host", "");
                }
            }
            return site.isEmpty() ? "通用平台" : "通用平台（" + site + "）";
        }
        if (ContentItem.PLATFORM_BILIBILI.equals(platform)) {
            return "哔哩哔哩";
        }
        if (ContentItem.PLATFORM_DOUYIN.equals(platform)) {
            return "抖音";
        }
        if (ContentItem.PLATFORM_XGIF.equals(platform)) {
            return "X / Twitter (XGIF)";
        }
        if (platform != null) {
            for (PlatformApp app : PlatformApp.ALL) {
                if (app.id.equals(platform) && app != PlatformApp.GENERIC) {
                    return app.label;
                }
            }
        }
        return StringUtils.defaultIfBlank(platform, "未知平台");
    }

    /** 清理文本：HTML 实体解码、统一换行、行内空白压缩、压缩多余空行。 */
    static String cleanText(String raw) {
        if (raw == null) {
            return "";
        }
        String text = StringEscapeUtils.unescapeHtml4(raw);
        if (text.indexOf('\r') >= 0 || text.indexOf('\u00a0') >= 0) {
            text = text.replace("\r\n", "\n").replace('\r', '\n').replace('\u00a0', ' ');
        }
        // 1.02 性能优化：单次字符扫描完成按行去空白、空行压缩与首尾裁剪，避免逐行正则与中间数组。
        int n = text.length();
        StringBuilder out = new StringBuilder(n);
        int blankRun = 0;
        int i = 0;
        while (i <= n) {
            int lineEnd = text.indexOf('\n', i);
            if (lineEnd < 0) lineEnd = n;
            int start = i;
            int end = lineEnd;
            while (start < end && text.charAt(start) <= ' ') start++;
            while (end > start && text.charAt(end - 1) <= ' ') end--;
            if (start >= end) {
                blankRun++;
                if (blankRun <= 2 && out.length() > 0) out.append('\n');
            } else {
                blankRun = 0;
                if (out.length() > 0 && out.charAt(out.length() - 1) != '\n') out.append('\n');
                boolean lastSpace = false;
                for (int k = start; k < end; k++) {
                    char c = text.charAt(k);
                    if (c == ' ' || c == '\t' || c == '\f' || c == '\u000b') {
                        if (!lastSpace) out.append(' ');
                        lastSpace = true;
                    } else {
                        out.append(c);
                        lastSpace = false;
                    }
                }
                out.append('\n');
            }
            if (lineEnd == n) break;
            i = lineEnd + 1;
        }
        // 压缩 3 个及以上连续换行为 2 个，并裁剪首尾空白。
        StringBuilder collapsed = new StringBuilder(out.length());
        int newlineRun = 0;
        for (int k = 0; k < out.length(); k++) {
            char c = out.charAt(k);
            if (c == '\n') {
                newlineRun++;
                if (newlineRun <= 2) collapsed.append('\n');
            } else {
                newlineRun = 0;
                collapsed.append(c);
            }
        }
        int from = 0;
        int to = collapsed.length();
        while (from < to && collapsed.charAt(from) <= ' ') from++;
        while (to > from && collapsed.charAt(to - 1) <= ' ') to--;
        return collapsed.substring(from, to);
    }

    static String inlineText(String raw) {
        return StringUtils.normalizeSpace(cleanText(raw).replace('\n', ' '));
    }

    static int charWidth(int codePoint) {
        if (codePoint == '\n' || codePoint == '\r' || Character.isISOControl(codePoint)) {
            return 0;
        }
        if (Character.isWhitespace(codePoint)) {
            return 1;
        }
        if (codePoint >= 0x1100 && (
                codePoint <= 0x115f
                        || codePoint == 0x2329 || codePoint == 0x232a
                        || (codePoint >= 0x2e80 && codePoint <= 0xa4cf && codePoint != 0x303f)
                        || (codePoint >= 0xac00 && codePoint <= 0xd7a3)
                        || (codePoint >= 0xf900 && codePoint <= 0xfaff)
                        || (codePoint >= 0xfe30 && codePoint <= 0xfe6f)
                        || (codePoint >= 0xff00 && codePoint <= 0xff60)
                        || (codePoint >= 0xffe0 && codePoint <= 0xffe6)
                        || (codePoint >= 0x20000 && codePoint <= 0x3fffd))) {
            return 2;
        }
        return 1;
    }

    static String wrapLine(String line, int width) {
        int limit = Math.max(8, width <= 0 ? DEFAULT_WIDTH : width);
        if (line == null || line.isEmpty()) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        StringBuilder current = new StringBuilder();
        int used = 0;
        int i = 0;
        while (i < line.length()) {
            int cp = line.codePointAt(i);
            int count = Character.charCount(cp);
            int cw = charWidth(cp);
            if (used + cw > limit && current.length() > 0) {
                out.append(current.toString().stripTrailing()).append('\n');
                current.setLength(0);
                used = 0;
                if (cp == ' ') {
                    i += count;
                    continue;
                }
            }
            current.appendCodePoint(cp);
            used += cw;
            i += count;
        }
        if (current.length() > 0) {
            out.append(current.toString().stripTrailing());
        }
        return out.toString();
    }

    static String wrapParagraphs(String text, int width) {
        String normalized = cleanText(text);
        if (normalized.isEmpty()) {
            return "";
        }
        String[] paragraphs = PARAGRAPH_SPLIT.split(normalized);
        StringBuilder out = new StringBuilder();
        for (String paragraph : paragraphs) {
            String[] lines = paragraph.split("\n", -1);
            boolean preformatted = true;
            for (String line : lines) {
                if (!line.isEmpty() && !line.startsWith("    ")) {
                    preformatted = false;
                    break;
                }
            }
            if (preformatted) {
                out.append(paragraph).append('\n');
            } else {
                for (String line : lines) {
                    out.append(wrapLine(line, width)).append('\n');
                }
            }
            out.append('\n');
        }
        return out.toString().stripTrailing();
    }

    /** 任意文本排版（工具面板用）：清洗并按显示宽度折行。 */
    static String formatPlainText(String raw, int width) {
        return wrapParagraphs(raw, width);
    }

    /** 把统一内容模型排版为 UTF-8 TXT 文档。 */
    static String formatContent(ContentItem item) {
        return formatContent(item, System.currentTimeMillis());
    }

    static String formatContent(ContentItem item, long timestamp) {
        if (item == null) {
            item = new ContentItem();
        }
        JSONObject extra = item.extra == null ? new JSONObject() : item.extra;
        String title = inlineText(item.title);
        if (title.isEmpty()) {
            title = "未命名内容";
        }
        if (title.length() > 200) {
            title = title.substring(0, 200);
        }
        String author = inlineText(item.author);
        if (author.isEmpty()) {
            author = "未提供";
        }
        String siteName = inlineText(extra.optString("site_name", ""));
        String description = cleanText(extra.optString("description", ""));
        String content = cleanText(extra.optString("content_text", ""));
        if (content.isEmpty()) {
            content = cleanText(item.title);
        }
        if (content.length() < 80 && description.length() > content.length()) {
            content = description;
        }
        if (content.isEmpty()) {
            content = title;
        }
        if (content.length() > 30000) {
            content = content.substring(0, 30000).trim() + "\n…（内容过长，已截断）";
        }
        String wrapped = wrapParagraphs(content, DEFAULT_WIDTH);
        int words = WHITESPACE.matcher(content).replaceAll("").length();
        String stamp = new SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT)
                .format(new Date(timestamp));
        StringBuilder out = new StringBuilder();
        String authorId = inlineText(item.authorId);
        String published = formatPublishedDate(extra.optString("published_at", ""));
        String duration = formatDurationDisplay(item, extra);
        String quality = inlineText(extra.optString("quality_label", ""));
        String views = formatViewCount(item.stats, extra);
        out.append("标题：").append(title).append('\n');
        out.append("作者：").append(author).append('\n');
        if (!authorId.isEmpty()) {
            out.append("作者ID：").append(authorId).append('\n');
        }
        out.append("平台：").append(platformLabel(item.platform, extra)).append('\n');
        if (!siteName.isEmpty()) {
            out.append("站点：").append(siteName).append('\n');
        }
        String url = item.sourceUrl == null ? "" : item.sourceUrl.trim();
        out.append("链接：").append(url.isEmpty() ? "未提供" : url).append('\n');
        if (!published.isEmpty()) {
            out.append("发布时间：").append(published).append('\n');
        }
        if (!duration.isEmpty()) {
            out.append("时长：").append(duration).append('\n');
        }
        if (!quality.isEmpty()) {
            out.append("清晰度：").append(quality).append('\n');
        }
        if (!views.isEmpty()) {
            out.append("播放量：").append(views).append('\n');
        }
        out.append("字数：").append(words).append('\n');
        out.append("生成时间：").append(stamp).append('\n');
        out.append("────────────────────────────────────────").append('\n');
        out.append('\n');
        out.append("【正文】").append('\n');
        out.append('\n');
        out.append(wrapped).append('\n');
        return out.toString();
    }

    /** 1.061：把 ISO/中文日期整理成 YYYY-MM-DD，供 TXT 头部稳定展示。 */
    static String formatPublishedDate(String raw) {
        String value = inlineText(raw);
        if (value.isEmpty()) {
            return "";
        }
        Matcher matcher = Pattern.compile(
                "(20\\d{2})[-/.年](\\d{1,2})[-/.月](\\d{1,2})").matcher(value);
        if (matcher.find()) {
            try {
                return String.format(Locale.ROOT, "%s-%02d-%02d", matcher.group(1),
                        Integer.parseInt(matcher.group(2)), Integer.parseInt(matcher.group(3)));
            } catch (NumberFormatException ignored) {
                // fall through to raw value
            }
        }
        return value.length() > 40 ? value.substring(0, 40) : value;
    }

    /** 1.061：时长统一格式化为 H:MM:SS / M:SS。 */
    static String formatDurationDisplay(ContentItem item, JSONObject extra) {
        long durationMs = item == null ? 0L : item.durationMs;
        if (durationMs <= 0 && extra != null) {
            long seconds = extra.optLong("duration_seconds", 0L);
            if (seconds > 0) {
                durationMs = seconds * 1000L;
            }
        }
        if (durationMs <= 0) {
            return "";
        }
        long total = Math.max(1L, Math.round(durationMs / 1000.0));
        long hours = total / 3600L;
        long minutes = (total % 3600L) / 60L;
        long seconds = total % 60L;
        if (hours > 0) {
            return String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format(Locale.ROOT, "%d:%02d", minutes, seconds);
    }

    /** 1.061：从统一 stats/extra 字段提取播放量并加千分位。 */
    static String formatViewCount(JSONObject stats, JSONObject extra) {
        long count = positiveLong(stats, "view_count", "play", "play_count", "view",
                "read_count", "reads");
        if (count <= 0) {
            count = positiveLong(extra, "view_count", "play", "play_count", "views");
        }
        if (count <= 0) {
            return "";
        }
        return String.format(Locale.ROOT, "%,d", count);
    }

    private static long positiveLong(JSONObject object, String... keys) {
        if (object == null) {
            return 0L;
        }
        for (String key : keys) {
            Object value = object.opt(key);
            if (value == null || value == JSONObject.NULL) {
                continue;
            }
            long parsed = 0L;
            if (value instanceof Number) {
                parsed = ((Number) value).longValue();
            } else {
                String text = String.valueOf(value).trim().replace(",", "");
                if (text.isEmpty()) {
                    continue;
                }
                try {
                    parsed = Long.parseLong(text);
                } catch (NumberFormatException ignored) {
                    parsed = 0L;
                }
            }
            if (parsed > 0) {
                return parsed;
            }
        }
        return 0L;
    }

    /** HTML → 保留标题/段落/列表层级的纯文本（jsoup 去噪）。 */
    static String htmlToFormattedText(String html, int width) {
        if (html == null || html.trim().isEmpty()) {
            return "";
        }
        Document doc = Jsoup.parse(html);
        extractHtmlBody(doc, width);
        String body = renderBlocks(doc, width);
        return body;
    }

    private static void extractHtmlBody(Document doc, int width) {
        doc.select("script,style,noscript,svg,canvas,iframe,nav,footer,header,"
                + "aside,form,button,select,template").remove();
    }

    private static String renderBlocks(Document doc, int width) {
        String title = inlineText(doc.title());
        Element root = doc.selectFirst("article");
        if (root == null) {
            root = doc.selectFirst("main");
        }
        if (root == null) {
            root = doc.selectFirst("[role=main]");
        }
        if (root == null) {
            root = doc.body();
        }
        if (root == null) {
            return wrapParagraphs(title, width);
        }
        StringBuilder out = new StringBuilder();
        if (!title.isEmpty() && root.selectFirst("h1") == null
                && !root.text().startsWith(title)) {
            out.append(title).append("\n\n");
        }
        Elements blocks = root.select("h1,h2,h3,h4,h5,h6,p,li,blockquote,pre,figcaption,tr");
        for (Element element : blocks) {
            if (isNestedBlock(element, root)) {
                continue;
            }
            String tag = element.tagName();
            if ("tr".equals(tag)) {
                Elements cells = element.select("th,td");
                StringBuilder row = new StringBuilder();
                for (Element cell : cells) {
                    String cellText = inlineText(cell.text());
                    if (!cellText.isEmpty()) {
                        if (row.length() > 0) {
                            row.append(" | ");
                        }
                        row.append(cellText);
                    }
                }
                if (row.length() > 0) {
                    out.append(wrapLine(row.toString(), width)).append("\n\n");
                }
                continue;
            }
            if ("pre".equals(tag)) {
                String pre = cleanText(element.wholeText());
                if (!pre.isEmpty()) {
                    for (String line : pre.split("\n", -1)) {
                        out.append("    ").append(line).append('\n');
                    }
                    out.append('\n');
                }
                continue;
            }
            String text = inlineWithLinks(element);
            if (text.isEmpty()) {
                continue;
            }
            if (tag.startsWith("h")) {
                out.append(wrapLine(text, width)).append("\n\n");
            } else if ("li".equals(tag)) {
                out.append(wrapParagraphs("• " + text, width)).append("\n");
            } else if ("blockquote".equals(tag)) {
                out.append(wrapParagraphs("> " + text, width)).append("\n\n");
            } else if ("figcaption".equals(tag)) {
                out.append("说明：").append(wrapLine(text, width)).append("\n\n");
            } else {
                out.append(wrapParagraphs(text, width)).append("\n\n");
            }
        }
        if (out.length() == 0) {
            out.append(wrapParagraphs(root.text(), width));
        }
        return out.toString().stripTrailing();
    }


    private static String inlineWithLinks(Element element) {
        Element copy = element.clone();
        for (Element link : copy.select("a[href]")) {
            String href = link.attr("href").trim();
            String label = link.text().trim();
            if (!href.isEmpty() && href.startsWith("http")
                    && !label.contains(href)) {
                link.text(label.isEmpty() ? href : label + " (" + href + ")");
            }
        }
        return inlineText(copy.text());
    }

    private static boolean isNestedBlock(Element element, Element root) {
        Element parent = element.parent();
        while (parent != null && parent != root) {
            String tag = parent.tagName();
            if (tag.matches("h[1-6]|p|li|blockquote|pre|figcaption|tr")) {
                return true;
            }
            parent = parent.parent();
        }
        return false;
    }

    /** Markdown → 通过 commonmark-java 渲染后交给 jsoup 输出排版纯文本。 */
    static String markdownToFormattedText(String markdown, int width) {
        if (markdown == null || markdown.trim().isEmpty()) {
            return "";
        }
        List<org.commonmark.Extension> extensions = Arrays.asList(
                TablesExtension.create(), AutolinkExtension.create(),
                StrikethroughExtension.create(), TaskListItemsExtension.create(),
                YamlFrontMatterExtension.create(), InsExtension.create(),
                ImageAttributesExtension.create(), HeadingAnchorExtension.create());
        Parser parser = Parser.builder().extensions(extensions).build();
        Node document = parser.parse(markdown);
        HtmlRenderer renderer = HtmlRenderer.builder().extensions(extensions)
                .escapeHtml(false).build();
        return htmlToFormattedText(renderer.render(document), width);
    }

    static String convertDocument(String content, String filename, int width) {
        String lower = filename == null ? "" : filename.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".html") || lower.endsWith(".htm")) {
            return htmlToFormattedText(content, width);
        }
        if (lower.endsWith(".md") || lower.endsWith(".markdown")) {
            return markdownToFormattedText(content, width);
        }
        return formatPlainText(content, width);
    }

    static File writeDocument(File dir, String filename, String content) throws IOException {
        if (dir == null) {
            throw new IOException("输出目录为空");
        }
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("无法创建目录: " + dir.getAbsolutePath());
        }
        File target = new File(dir, filename);
        try (OutputStreamWriter writer = new OutputStreamWriter(
                new FileOutputStream(target, false), StandardCharsets.UTF_8)) {
            writer.write(content);
        }
        return target;
    }
}
