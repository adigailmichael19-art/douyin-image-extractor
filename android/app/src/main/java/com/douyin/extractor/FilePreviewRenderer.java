package com.douyin.extractor;

import java.util.List;
import java.util.Locale;

/**
 * 1.12 实时预览文件：按扩展名选择渲染方式，并生成安全的 HTML 预览页面。
 * PDF / 图片由 FilePreviewActivity 原生渲染；文本 / Markdown / Office / 表格统一走 WebView。
 * 纯 Java，无 Android 依赖，便于 JVM 单测覆盖。
 */
final class FilePreviewRenderer {

    enum Kind { PDF, IMAGE, HTML, MARKDOWN, TEXT, OFFICE_WORD, OFFICE_SHEET, OFFICE_SLIDES, TABLE, UNKNOWN }

    static final int MAX_TABLE_ROWS = 500;

    private FilePreviewRenderer() {
    }

    static String extension(String name) {
        if (name == null) return "";
        String lower = name.toLowerCase(Locale.ROOT);
        int slash = Math.max(lower.lastIndexOf('/'), lower.lastIndexOf('\\'));
        int dot = lower.lastIndexOf('.');
        return dot > slash ? lower.substring(dot + 1) : "";
    }

    static Kind kindFor(String name) {
        String ext = extension(name);
        switch (ext) {
            case "pdf": return Kind.PDF;
            case "png": case "jpg": case "jpeg": case "webp": case "bmp": case "gif":
                return Kind.IMAGE;
            case "html": case "htm": return Kind.HTML;
            case "md": case "markdown": return Kind.MARKDOWN;
            case "txt": case "log": case "json": case "xml": case "java": case "py":
                return Kind.TEXT;
            case "docx": return Kind.OFFICE_WORD;
            case "xlsx": return Kind.OFFICE_SHEET;
            case "pptx": return Kind.OFFICE_SLIDES;
            case "csv": case "tsv": return Kind.TABLE;
            default: return Kind.UNKNOWN;
        }
    }

    static boolean isSupported(String name) {
        return kindFor(name) != Kind.UNKNOWN;
    }

    static String labelFor(Kind kind) {
        switch (kind) {
            case PDF: return "PDF 页面预览";
            case IMAGE: return "图片预览";
            case HTML: return "HTML 预览";
            case MARKDOWN: return "Markdown 预览";
            case TEXT: return "文本预览";
            case OFFICE_WORD: return "Word 文档预览";
            case OFFICE_SHEET: return "Excel 表格预览";
            case OFFICE_SLIDES: return "PPT 幻灯片预览";
            case TABLE: return "表格预览";
            default: return "文件预览";
        }
    }

    static String baseName(String name) {
        if (name == null) return "Omni 文档";
        String clean = name;
        int slash = Math.max(clean.lastIndexOf('/'), clean.lastIndexOf('\\'));
        if (slash >= 0) clean = clean.substring(slash + 1);
        int dot = clean.lastIndexOf('.');
        if (dot > 0) clean = clean.substring(0, dot);
        return clean.trim().isEmpty() ? "Omni 文档" : clean.trim();
    }

    static String pageShell(String title, String body, boolean allowRawStyles) {
        String safeTitle = RichTextMarkup.escapeHtml(title == null ? "Omni 预览" : title);
        String extra = allowRawStyles ? "" : "";
        return "<!DOCTYPE html><html><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">"
                + "<title>" + safeTitle + "</title><style>"
                + "*{box-sizing:border-box}"
                + "body{margin:0;padding:14px;background:#ffffff;color:#0f172a;"
                + "font-family:'Noto Sans SC',-apple-system,'PingFang SC','Microsoft YaHei',sans-serif;"
                + "font-size:15px;line-height:1.72;word-break:break-word;}"
                + "pre.plain{white-space:pre-wrap;word-break:break-word;margin:0;font-family:inherit;}"
                + ".preview-note{font-size:12px;color:#64748b;background:#f1f5f9;}"
                + "h1{font-size:24px;line-height:1.35;margin:0 0 14px;color:#0f172a;border-bottom:1px solid #e2e8f0;padding-bottom:8px}"
                + "h2{font-size:19px;margin:18px 0 8px} h3{font-size:16px;margin:14px 0 6px}"
                + "p{margin:8px 0} ul,ol{padding-left:22px;margin:8px 0} blockquote{margin:10px 0;padding:8px 12px;"
                + "border-left:4px solid #2563eb;background:#eff6ff;color:#1e3a8a}"
                + "code{font-family:monospace;background:#f1f5f9;padding:1px 4px;border-radius:4px}"
                + "pre{background:#0f172a;color:#e2e8f0;padding:12px;border-radius:10px;overflow:auto;white-space:pre-wrap}"
                + "table{border-collapse:collapse;width:100%;font-size:13px;margin:8px 0}"
                + "th,td{border:1px solid #dbe3ee;padding:7px 8px;text-align:left;vertical-align:top}"
                + "th{background:#eff6ff;color:#1d4ed8;font-weight:700;position:sticky;top:0}"
                + "tr:nth-child(even) td{background:#f8fafc}"
                + extra
                + "</style></head><body>" + body + "</body></html>";
    }

    static String buildHtml(String name, Kind kind, String content) {
        String safe = content == null ? "" : content;
        if (kind == Kind.HTML) {
            return safe;
        }
        if (kind == Kind.MARKDOWN) {
            return RichTextMarkup.toStandaloneHtml(baseName(name), safe);
        }
        if (kind == Kind.TABLE || kind == Kind.OFFICE_SHEET) {
            return buildTableHtml(name, safe);
        }
        if (kind == Kind.OFFICE_WORD || kind == Kind.OFFICE_SLIDES) {
            return RichTextMarkup.toStandaloneHtml(baseName(name), safe);
        }
        if (kind == Kind.TEXT) {
            return pageShell(name, "<pre class=\"plain\">" + RichTextMarkup.escapeHtml(safe) + "</pre>", false);
        }
        return pageShell(name, "<pre class=\"plain\">" + RichTextMarkup.escapeHtml(safe) + "</pre>", false);
    }

    static String buildTableHtml(String name, String content) {
        String normalized = content == null ? "" : content.replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        boolean tab = normalized.indexOf('\t') >= 0;
        int maxCols = 0;
        StringBuilder rows = new StringBuilder();
        int displayRows = 0;
        for (String line : lines) {
            if (line.isEmpty() && displayRows == 0) continue;
            List<String> cells = tab ? splitTabs(line) : OfficeDocumentToolkit.parseCsvRow(line);
            if (cells.isEmpty()) continue;
            if (displayRows >= MAX_TABLE_ROWS) break;
            maxCols = Math.max(maxCols, cells.size());
            rows.append("<tr>");
            String tag = displayRows == 0 ? "th" : "td";
            for (String cell : cells) {
                rows.append("<").append(tag).append(">")
                        .append(RichTextMarkup.escapeHtml(cell))
                        .append("</").append(tag).append(">");
            }
            rows.append("</tr>");
            displayRows++;
        }
        StringBuilder body = new StringBuilder();
        int totalRows = 0;
        for (String line : lines) {
            if (!line.isEmpty() || totalRows > 0) totalRows++;
        }
        if (displayRows == 0) {
            body.append("<p>（空表格）</p>");
        } else {
            body.append("<div style=\"font-size:12px;color:#64748b;margin-bottom:6px\">共 ")
                    .append(displayRows).append(" 行 · ").append(maxCols).append(" 列")
                    .append(totalRows > displayRows ? "（仅预览前 " + MAX_TABLE_ROWS + " 行）" : "")
                    .append("</div><table>").append(rows).append("</table>");
        }
        return pageShell(name, body.toString(), false);
    }

    private static List<String> splitTabs(String line) {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        int start = 0;
        for (int i = 0; i < line.length(); i++) {
            if (line.charAt(i) == '\t') {
                out.add(line.substring(start, i));
                start = i + 1;
            }
        }
        out.add(line.substring(start));
        return out;
    }
}
