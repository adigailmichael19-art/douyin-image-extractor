package com.douyin.extractor;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 1.062 WPS 风格轻量富文本标记（Markdown 子集）：
 * 标题 / 段落 / 加粗 / 斜体 / 行内代码 / 无序列表 / 有序列表 / 引用 / 代码块 / 表格 / 分割线。
 * 供编辑器排版工具栏、HTML 预览、DOCX 样式导出、PDF 排版与 HTML 导出共用（纯 Java，可单测）。
 */
final class RichTextMarkup {
    enum BlockType { HEADING, PARAGRAPH, BULLET, NUMBERED, QUOTE, CODE, TABLE, HR }

    static final class Span {
        final String text;
        final boolean bold;
        final boolean italic;
        final boolean code;

        Span(String text, boolean bold, boolean italic, boolean code) {
            this.text = text;
            this.bold = bold;
            this.italic = italic;
            this.code = code;
        }

        String key() {
            return text + "\u0001" + bold + "\u0001" + italic + "\u0001" + code;
        }
    }

    static final class Block {
        final BlockType type;
        final int level;
        final List<Span> spans;
        final List<List<Span>> rows;
        final String raw;

        Block(BlockType type, int level, List<Span> spans, List<List<Span>> rows, String raw) {
            this.type = type;
            this.level = level;
            this.spans = spans == null ? new ArrayList<>() : spans;
            this.rows = rows == null ? new ArrayList<>() : rows;
            this.raw = raw == null ? "" : raw;
        }

        String plainText() {
            StringBuilder out = new StringBuilder();
            if (type == BlockType.TABLE) {
                for (int r = 0; r < rows.size(); r++) {
                    if (r > 0) out.append('\n');
                    List<Span> row = rows.get(r);
                    for (int c = 0; c < row.size(); c++) {
                        if (c > 0) out.append(" | ");
                        out.append(row.get(c).text);
                    }
                }
                return out.toString();
            }
            for (Span span : spans) out.append(span.text);
            return out.toString();
        }
    }

    private static final Pattern HEADING = Pattern.compile("^(#{1,6})\\s+(.*)$");
    private static final Pattern BULLET = Pattern.compile("^\\s*[-*+•]\\s+(.*)$");
    private static final Pattern NUMBERED = Pattern.compile("^\\s*(\\d+)[.)、]\\s+(.*)$");
    private static final Pattern QUOTE = Pattern.compile("^\\s*>\\s?(.*)$");
    private static final Pattern TABLE_SEPARATOR = Pattern.compile(
            "^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?\\s*$");

    private RichTextMarkup() {
    }

    static List<Block> parse(String markup) {
        List<Block> blocks = new ArrayList<>();
        if (markup == null) return blocks;
        String[] lines = markup.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int i = 0;
        while (i < lines.length) {
            String line = lines[i];
            String trimmed = line.trim();
            if (trimmed.isEmpty()) { i++; continue; }
            if (trimmed.startsWith("```")) {
                StringBuilder code = new StringBuilder();
                i++;
                while (i < lines.length && !lines[i].trim().startsWith("```")) {
                    if (code.length() > 0) code.append('\n');
                    code.append(lines[i]);
                    i++;
                }
                if (i < lines.length) i++;
                blocks.add(new Block(BlockType.CODE, 0,
                        singleSpan(code.toString(), false, false, true), null, code.toString()));
                continue;
            }
            if (isHorizontalRule(trimmed)) {
                blocks.add(new Block(BlockType.HR, 0, null, null, trimmed));
                i++;
                continue;
            }
            Matcher heading = HEADING.matcher(trimmed);
            if (heading.matches()) {
                int level = Math.min(6, heading.group(1).length());
                blocks.add(new Block(BlockType.HEADING, level, parseInline(heading.group(2)), null, line));
                i++;
                continue;
            }
            if (i + 1 < lines.length && trimmed.contains("|")
                    && TABLE_SEPARATOR.matcher(lines[i + 1]).matches()) {
                List<List<Span>> rows = new ArrayList<>();
                rows.add(parseTableRow(line));
                i += 2;
                while (i < lines.length && lines[i].trim().contains("|") && !lines[i].trim().isEmpty()) {
                    rows.add(parseTableRow(lines[i]));
                    i++;
                }
                int cols = 0;
                for (List<Span> row : rows) cols = Math.max(cols, row.size());
                for (List<Span> row : rows) {
                    while (row.size() < cols) row.add(new Span("", false, false, false));
                }
                blocks.add(new Block(BlockType.TABLE, 0, null, rows, ""));
                continue;
            }
            Matcher bullet = BULLET.matcher(line);
            if (bullet.matches() && !isHorizontalRule(trimmed)) {
                blocks.add(new Block(BlockType.BULLET, 0, parseInline(bullet.group(1)), null, line));
                i++;
                continue;
            }
            Matcher numbered = NUMBERED.matcher(line);
            if (numbered.matches()) {
                blocks.add(new Block(BlockType.NUMBERED, 0, parseInline(numbered.group(2)),
                        null, numbered.group(1)));
                i++;
                continue;
            }
            Matcher quote = QUOTE.matcher(line);
            if (quote.matches()) {
                blocks.add(new Block(BlockType.QUOTE, 0, parseInline(quote.group(1)), null, line));
                i++;
                continue;
            }
            // 普通段落：合并到下一个空行/块级语法之前。
            StringBuilder paragraph = new StringBuilder(trimmed);
            i++;
            while (i < lines.length) {
                String next = lines[i];
                String nextTrim = next.trim();
                if (nextTrim.isEmpty() || startsBlock(lines, i)) break;
                paragraph.append(joinParagraph(paragraph.toString(), nextTrim));
                i++;
            }
            blocks.add(new Block(BlockType.PARAGRAPH, 0, parseInline(paragraph.toString()), null, paragraph.toString()));
        }
        return blocks;
    }

    private static boolean startsBlock(String[] lines, int index) {
        String line = lines[index];
        String trimmed = line.trim();
        if (trimmed.startsWith("```") || isHorizontalRule(trimmed)) return true;
        if (HEADING.matcher(trimmed).matches() || QUOTE.matcher(line).matches()) return true;
        if (BULLET.matcher(line).matches() || NUMBERED.matcher(line).matches()) return true;
        if (trimmed.contains("|") && index + 1 < lines.length
                && TABLE_SEPARATOR.matcher(lines[index + 1]).matches()) return true;
        return false;
    }

    private static String joinParagraph(String previous, String next) {
        if (previous.isEmpty()) return next;
        char last = previous.charAt(previous.length() - 1);
        char first = next.charAt(0);
        boolean lastCjk = isCjk(last);
        boolean firstCjk = isCjk(first);
        if (lastCjk && firstCjk) return next;
        return " " + next;
    }

    private static boolean isCjk(char c) {
        return (c >= 0x4E00 && c <= 0x9FFF) || (c >= 0x3400 && c <= 0x4DBF)
                || (c >= 0xF900 && c <= 0xFAFF) || (c >= 0x3000 && c <= 0x303F);
    }

    private static boolean isHorizontalRule(String trimmed) {
        if (trimmed.length() < 3) return false;
        char c = trimmed.charAt(0);
        if (c != '-' && c != '*' && c != '_') return false;
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (ch != c && ch != ' ') return false;
        }
        return true;
    }

    private static List<Span> singleSpan(String text, boolean bold, boolean italic, boolean code) {
        List<Span> spans = new ArrayList<>();
        spans.add(new Span(text, bold, italic, code));
        return spans;
    }

    private static List<Span> parseTableRow(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("|")) trimmed = trimmed.substring(1);
        if (trimmed.endsWith("|")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        List<Span> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char c = trimmed.charAt(i);
            if (escaped) {
                cell.append(c);
                escaped = false;
            } else if (c == '\\') {
                escaped = true;
            } else if (c == '|') {
                cells.add(new Span(cell.toString().trim(), false, false, false));
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(new Span(cell.toString().trim(), false, false, false));
        return cells;
    }

    /** 行内标记解析：**加粗**、*斜体*、_斜体_、`代码`、[文字](链接)；保留未闭合标记为字面量。 */
    static List<Span> parseInline(String text) {
        List<Span> spans = new ArrayList<>();
        if (text == null || text.isEmpty()) return spans;
        StringBuilder buffer = new StringBuilder();
        boolean bold = false;
        boolean italic = false;
        boolean code = false;
        int i = 0;
        while (i < text.length()) {
            char c = text.charAt(i);
            if (c == '\\' && i + 1 < text.length() && isEscapable(text.charAt(i + 1))) {
                buffer.append(text.charAt(i + 1));
                i += 2;
                continue;
            }
            if (!code && c == '`') {
                flush(spans, buffer, bold, italic, code);
                code = true;
                i++;
                continue;
            }
            if (code) {
                if (c == '`') {
                    flush(spans, buffer, bold, italic, true);
                    code = false;
                } else {
                    buffer.append(c);
                }
                i++;
                continue;
            }
            if (c == '*' && i + 1 < text.length() && text.charAt(i + 1) == '*') {
                flush(spans, buffer, bold, italic, false);
                bold = !bold;
                i += 2;
                continue;
            }
            if (c == '*' || (c == '_' && isWordBoundary(text, i))) {
                flush(spans, buffer, bold, italic, false);
                italic = !italic;
                i++;
                continue;
            }
            if (c == '[') {
                int close = text.indexOf(']', i + 1);
                if (close > i + 1 && close + 1 < text.length() && text.charAt(close + 1) == '(') {
                    int end = text.indexOf(')', close + 2);
                    if (end > close + 2) {
                        flush(spans, buffer, bold, italic, false);
                        String label = text.substring(i + 1, close);
                        String url = text.substring(close + 2, end).trim();
                        if (url.isEmpty() || url.equals(label)) buffer.append(label);
                        else buffer.append(label).append(" (").append(url).append(')');
                        flush(spans, buffer, bold, italic, false);
                        i = end + 1;
                        continue;
                    }
                }
            }
            buffer.append(c);
            i++;
        }
        flush(spans, buffer, bold, italic, code);
        return spans;
    }

    private static boolean isEscapable(char c) {
        return c == '*' || c == '_' || c == '`' || c == '[' || c == ']' || c == '\\' || c == '|' || c == '#';
    }

    private static boolean isWordBoundary(String text, int index) {
        if (index > 0 && Character.isLetterOrDigit(text.charAt(index - 1))) return false;
        if (index + 1 >= text.length()) return false;
        char next = text.charAt(index + 1);
        if (Character.isWhitespace(next)) return false;
        int close = text.indexOf('_', index + 1);
        if (close < 0) return false;
        if (close + 1 < text.length() && Character.isLetterOrDigit(text.charAt(close + 1))) return false;
        return true;
    }

    private static void flush(List<Span> spans, StringBuilder buffer, boolean bold, boolean italic, boolean code) {
        if (buffer.length() == 0) return;
        String value = buffer.toString();
        buffer.setLength(0);
        if (!spans.isEmpty()) {
            Span last = spans.get(spans.size() - 1);
            if (last.bold == bold && last.italic == italic && last.code == code) {
                spans.set(spans.size() - 1, new Span(last.text + value, bold, italic, code));
                return;
            }
        }
        spans.add(new Span(value, bold, italic, code));
    }

    static String inlineToHtml(List<Span> spans) {
        StringBuilder out = new StringBuilder();
        for (Span span : spans) {
            String text = escapeHtml(span.text);
            if (span.code) text = "<code>" + text + "</code>";
            if (span.italic) text = "<em>" + text + "</em>";
            if (span.bold) text = "<strong>" + text + "</strong>";
            out.append(text);
        }
        return out.toString();
    }

    static String toHtmlFragment(String markup) {
        List<Block> blocks = parse(markup);
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < blocks.size()) {
            Block block = blocks.get(i);
            switch (block.type) {
                case HEADING:
                    int level = Math.min(6, Math.max(1, block.level));
                    out.append("<h").append(level).append(">").append(inlineToHtml(block.spans))
                            .append("</h").append(level).append(">\n");
                    i++;
                    break;
                case PARAGRAPH:
                    out.append("<p>").append(inlineToHtml(block.spans)).append("</p>\n");
                    i++;
                    break;
                case QUOTE:
                    out.append("<blockquote>").append(inlineToHtml(block.spans)).append("</blockquote>\n");
                    i++;
                    break;
                case CODE:
                    out.append("<pre><code>").append(escapeHtml(block.raw)).append("</code></pre>\n");
                    i++;
                    break;
                case HR:
                    out.append("<hr>\n");
                    i++;
                    break;
                case BULLET: {
                    out.append("<ul>\n");
                    while (i < blocks.size() && blocks.get(i).type == BlockType.BULLET) {
                        out.append("<li>").append(inlineToHtml(blocks.get(i).spans)).append("</li>\n");
                        i++;
                    }
                    out.append("</ul>\n");
                    break;
                }
                case NUMBERED: {
                    out.append("<ol>\n");
                    while (i < blocks.size() && blocks.get(i).type == BlockType.NUMBERED) {
                        out.append("<li>").append(inlineToHtml(blocks.get(i).spans)).append("</li>\n");
                        i++;
                    }
                    out.append("</ol>\n");
                    break;
                }
                case TABLE: {
                    out.append("<table>\n");
                    for (int r = 0; r < block.rows.size(); r++) {
                        if (r == 0) out.append("<thead><tr>");
                        else if (r == 1) out.append("<tbody><tr>");
                        else out.append("<tr>");
                        for (Span cell : block.rows.get(r)) {
                            String tag = r == 0 ? "th" : "td";
                            out.append("<").append(tag).append(">").append(escapeHtml(cell.text))
                                    .append("</").append(tag).append(">");
                        }
                        out.append("</tr>");
                        if (r == 0) out.append("</thead>\n");
                        if (r == block.rows.size() - 1 && r > 0) out.append("</tbody>\n");
                    }
                    out.append("</table>\n");
                    i++;
                    break;
                }
                default:
                    i++;
                    break;
            }
        }
        return out.toString();
    }

    static String toStandaloneHtml(String title, String markup) {
        String safeTitle = escapeHtml(title == null || title.trim().isEmpty() ? "Omni 文档" : title.trim());
        return "<!doctype html>\n<html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + safeTitle + "</title>\n<style>\n"
                + "body{margin:0;background:#eef2f1;color:#0f2322;font-family:'Noto Sans SC',-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;line-height:1.8;}\n"
                + ".page{max-width:820px;margin:24px auto;background:#fff;padding:48px 56px;box-shadow:0 8px 32px rgba(15,35,34,.12);border-radius:10px;}\n"
                + "h1{font-size:28px;line-height:1.35;border-bottom:2px solid #176C6B;padding-bottom:10px;}h2{font-size:22px;}h3{font-size:18px;}\n"
                + "p{margin:0 0 14px;}ul,ol{margin:0 0 14px;padding-left:26px;}li{margin:4px 0;}\n"
                + "blockquote{margin:0 0 14px;padding:10px 16px;border-left:4px solid #176C6B;background:#f3f8f7;color:#375553;}\n"
                + "code{background:#eef2f1;padding:1px 5px;border-radius:4px;font-family:monospace;}pre{background:#0f2322;color:#e4efec;padding:14px 16px;border-radius:8px;overflow:auto;}pre code{background:transparent;padding:0;}\n"
                + "table{width:100%;border-collapse:collapse;margin:0 0 16px;font-size:14px;}th,td{border:1px solid #cfdcda;padding:8px 10px;text-align:left;vertical-align:top;}th{background:#ddebe8;font-weight:700;}\n"
                + "hr{border:0;border-top:1px solid #cfdcda;margin:20px 0;}\n"
                + "@media (max-width:640px){.page{margin:0;border-radius:0;padding:24px 18px;}body{background:#fff;}}\n"
                + "</style></head><body><article class=\"page\">\n"
                + toHtmlFragment(markup)
                + "</article></body></html>\n";
    }

    /** 把富文本标记按纯文本块还原（列表保留符号、表格管道分隔），用于 TXT 导出/搜索。 */
    static String toPlainText(String markup) {
        List<Block> blocks = parse(markup);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < blocks.size(); i++) {
            Block block = blocks.get(i);
            if (i > 0) out.append(block.type == BlockType.TABLE ? "\n" : "\n");
            switch (block.type) {
                case HEADING:
                    out.append(block.plainText());
                    break;
                case BULLET:
                    out.append("• ").append(block.plainText());
                    break;
                case NUMBERED:
                    out.append(block.raw).append(". ").append(block.plainText());
                    break;
                case QUOTE:
                    out.append("> ").append(block.plainText());
                    break;
                case CODE:
                case PARAGRAPH:
                case TABLE:
                    out.append(block.plainText());
                    break;
                case HR:
                    out.append("────────────");
                    break;
                default:
                    break;
            }
        }
        return out.toString();
    }

    /**
     * 拆分导出标题与正文：
     * 首行若为 # 标题（或首行较短且后续还有内容），拆成 title + 剩余正文，避免标题重复。
     */
    static String[] splitTitleAndBody(String markup) {
        String text = markup == null ? "" : markup.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = text.split("\n", -1);
        int first = 0;
        while (first < lines.length && lines[first].trim().isEmpty()) first++;
        if (first >= lines.length) return new String[]{"", ""};
        String head = lines[first].trim();
        String title;
        int bodyStart;
        Matcher heading = HEADING.matcher(head);
        if (heading.matches()) {
            title = stripInlineMarkers(heading.group(2)).trim();
            bodyStart = first + 1;
        } else if (lines.length > first + 1 && head.length() <= 60
                && !head.endsWith("。") && !head.endsWith(".") && !head.contains("|")) {
            title = stripInlineMarkers(head);
            bodyStart = first + 1;
        } else {
            title = "";
            bodyStart = first;
        }
        StringBuilder body = new StringBuilder();
        for (int i = bodyStart; i < lines.length; i++) {
            if (body.length() > 0) body.append('\n');
            body.append(lines[i]);
        }
        String bodyText = body.toString().trim();
        if (title.isEmpty()) {
            // 没有独立标题时仍保留完整原文。
            bodyText = text.trim();
        }
        return new String[]{title, bodyText};
    }

    static String stripInlineMarkers(String text) {
        StringBuilder out = new StringBuilder();
        for (Span span : parseInline(text == null ? "" : text)) out.append(span.text);
        return out.toString();
    }

    /** 粗略估算 A4 页数：按每页约 45 行、每行约 36 个中文字符估算，用于状态栏展示。 */
    static int estimatePages(String markup) {
        List<Block> blocks = parse(markup);
        if (blocks.isEmpty()) return 0;
        int lines = 0;
        for (Block block : blocks) {
            switch (block.type) {
                case HEADING:
                    lines += 2;
                    break;
                case TABLE:
                    lines += Math.max(1, block.rows.size()) * 2;
                    break;
                case CODE:
                    lines += Math.max(1, block.raw.split("\n", -1).length);
                    break;
                case HR:
                    lines += 1;
                    break;
                default:
                    int chars = block.plainText().length();
                    lines += Math.max(1, (chars + 35) / 36);
                    if (block.type == BlockType.BULLET || block.type == BlockType.NUMBERED
                            || block.type == BlockType.QUOTE) lines += 1;
                    break;
            }
        }
        return Math.max(1, (lines + 44) / 45);
    }

    static String escapeHtml(String raw) {
        if (raw == null) return "";
        StringBuilder out = new StringBuilder(raw.length() + 16);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '&': out.append("&amp;"); break;
                case '<': out.append("&lt;"); break;
                case '>': out.append("&gt;"); break;
                case '"': out.append("&quot;"); break;
                default: out.append(c);
            }
        }
        return out.toString();
    }
}
