package com.douyin.extractor;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 1.062 WPS 级离线文档内核（纯 Java + Android 标准库）：
 * DOCX / XLSX / PPTX / CSV 文本提取、带样式 DOCX（标题/加粗/斜体/列表/引用/代码块/表格/页脚页码）生成、
 * 带样式与公式（SUM/AVERAGE/MIN/MAX/COUNT/IF 等）的 XLSX 生成与导入计算、
 * Office 文档保留格式查找替换、TXT/MD/HTML/CSV 排版；PDF 文本提取委托 PdfBox-Android。
 * 所有 XML 解析禁用 DOCTYPE，避免 XXE；不支持的旧版二进制 .doc/.xls/.ppt 会给出明确提示。
 */
final class OfficeDocumentToolkit {
    static final class Stats {
        int chars;
        int words;
        int paragraphs;
        int lines;
    }

    private OfficeDocumentToolkit() {
    }

    static String extension(File file) {
        String name = file == null ? "" : file.getName().toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        return dot >= 0 ? name.substring(dot + 1) : "";
    }

    static String extractText(File file) throws Exception {
        String ext = extension(file);
        if (ext.equals("docx")) return extractDocx(file);
        if (ext.equals("xlsx")) return extractXlsx(file);
        if (ext.equals("pptx")) return extractPptx(file);
        if (ext.equals("csv")) return extractCsv(file);
        if (ext.equals("pdf")) {
            try {
                return PdfBoxText.extract(file);
            } catch (Throwable error) {
                if (error instanceof IOException) throw (IOException) error;
                throw new IOException("PDF 文本提取需要在 Android 设备上运行: "
                        + error.getClass().getSimpleName());
            }
        }
        if (ext.equals("doc") || ext.equals("xls") || ext.equals("ppt")) {
            throw new IOException("暂不支持旧版二进制 ." + ext + " 格式，请先用 WPS/Office 另存为 "
                    + ext + "x 后再打开");
        }
        if (ext.equals("html") || ext.equals("htm")) {
            return DocumentFormatter.htmlToFormattedText(readUtf8(file), DocumentFormatter.DEFAULT_WIDTH);
        }
        if (ext.equals("md") || ext.equals("markdown")) {
            return DocumentFormatter.markdownToFormattedText(readUtf8(file), DocumentFormatter.DEFAULT_WIDTH);
        }
        return DocumentFormatter.formatPlainText(readUtf8(file), DocumentFormatter.DEFAULT_WIDTH);
    }

    static String readUtf8(File file) throws IOException {
        if (file == null || !file.exists()) throw new IOException("文件不存在");
        byte[] data = readAll(new FileInputStream(file));
        String text = new String(data, StandardCharsets.UTF_8);
        if (!text.isEmpty() && text.charAt(0) == '\ufeff') text = text.substring(1);
        return text;
    }

    // ---------------- DOCX ----------------
    static String extractDocx(File file) throws Exception {
        String xml = readZipEntry(file, "word/document.xml");
        if (xml == null) throw new IOException("DOCX 缺少 word/document.xml");
        Node root = parseXml(xml).getDocumentElement();
        StringBuilder out = new StringBuilder();
        collectWordBody(root, out);
        return normalizeLines(out.toString());
    }

    private static void collectWordBody(Node node, StringBuilder out) {
        if (node == null) return;
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            String name = local(node);
            if ("p".equals(name)) {
                String text = wordParagraphText(node);
                if (!text.isEmpty()) out.append(text).append('\n');
                return;
            }
            if ("tbl".equals(name)) {
                collectWordTable(node, out);
                return;
            }
            if ("sectPr".equals(name)) return;
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) collectWordBody(children.item(i), out);
    }

    private static String wordParagraphText(Node paragraph) {
        StringBuilder text = new StringBuilder();
        collectWordText(paragraph, text);
        return text.toString().replaceAll("[ \\t]+", " ").trim();
    }

    private static void collectWordText(Node node, StringBuilder out) {
        if (node == null) return;
        if (node.getNodeType() == Node.ELEMENT_NODE) {
            String name = local(node);
            if ("t".equals(name)) {
                out.append(node.getTextContent());
                return;
            }
            if ("tab".equals(name)) {
                out.append('\t');
                return;
            }
            if ("br".equals(name) || "cr".equals(name)) {
                out.append('\n');
                return;
            }
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) collectWordText(children.item(i), out);
    }

    private static void collectWordTable(Node table, StringBuilder out) {
        NodeList rows = ((Element) table).getElementsByTagName("w:tr");
        if (rows.getLength() == 0) rows = ((Element) table).getElementsByTagName("*");
        for (int i = 0; i < rows.getLength(); i++) {
            Node row = rows.item(i);
            if (!(row instanceof Element) || !"tr".equals(local(row))) continue;
            List<String> cells = new ArrayList<>();
            NodeList children = row.getChildNodes();
            for (int c = 0; c < children.getLength(); c++) {
                Node cell = children.item(c);
                if (cell.getNodeType() == Node.ELEMENT_NODE && "tc".equals(local(cell))) {
                    StringBuilder cellText = new StringBuilder();
                    collectWordText(cell, cellText);
                    cells.add(cellText.toString().replaceAll("\\s+", " ").trim());
                }
            }
            if (!cells.isEmpty()) out.append(join(cells, " | ")).append('\n');
        }
    }

    /**
     * 1.062 样式化 DOCX：解析 Markdown 子集标记为真实 Word 结构（标题样式、加粗/斜体/行内代码、
     * 列表、引用、代码块、带边框与表头底色的表格、分割线），并写入 styles.xml、页脚页码与分页设置。
     * 传入普通纯文本时逐段输出，保持旧版兼容。
     */
    static File writeDocx(File output, String title, String body) throws IOException {
        String docTitle = title == null ? "" : title.trim();
        List<RichTextMarkup.Block> blocks = RichTextMarkup.parse(body == null ? "" : body);
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\" ")
                .append("xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">")
                .append("<w:body>");
        if (!docTitle.isEmpty()) {
            xml.append("<w:p><w:pPr><w:pStyle w:val=\"Title\"/></w:pPr><w:r><w:t xml:space=\"preserve\">")
                    .append(escapeXml(docTitle)).append("</w:t></w:r></w:p>");
        }
        for (RichTextMarkup.Block block : blocks) {
            appendWordBlock(xml, block);
        }
        xml.append("<w:sectPr><w:footerReference w:type=\"default\" r:id=\"rId1\"/>")
                .append("<w:pgSz w:w=\"11906\" w:h=\"16838\"/>")
                .append("<w:pgMar w:top=\"1440\" w:right=\"1440\" w:bottom=\"1440\" w:left=\"1440\" ")
                .append("w:header=\"851\" w:footer=\"992\" w:gutter=\"0\"/>")
                .append("</w:sectPr></w:body></w:document>");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(zip)) {
            putEntry(out, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "<Override PartName=\"/word/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.styles+xml\"/>"
                    + "<Override PartName=\"/word/settings.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.settings+xml\"/>"
                    + "<Override PartName=\"/word/footer1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.footer+xml\"/>"
                    + "</Types>");
            putEntry(out, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "word/_rels/document.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/footer\" Target=\"footer1.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                    + "<Relationship Id=\"rId3\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/settings\" Target=\"settings.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "word/document.xml", xml.toString());
            putEntry(out, "word/styles.xml", wordStylesXml());
            putEntry(out, "word/settings.xml", wordSettingsXml());
            putEntry(out, "word/footer1.xml", wordFooterXml());
        }
        writeBytes(output, zip.toByteArray());
        return output;
    }

    private static String wordStylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:styles xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:docDefaults><w:rPrDefault><w:rPr>"
                + "<w:rFonts w:ascii=\"Noto Sans SC\" w:hAnsi=\"Noto Sans SC\" w:eastAsia=\"Noto Sans SC\" w:cs=\"Noto Sans SC\"/>"
                + "<w:sz w:val=\"21\"/><w:szCs w:val=\"21\"/><w:lang w:val=\"en-US\" w:eastAsia=\"zh-CN\"/>"
                + "</w:rPr></w:rPrDefault><w:pPrDefault><w:pPr><w:spacing w:after=\"120\" w:line=\"320\" w:lineRule=\"auto\"/></w:pPr></w:pPrDefault></w:docDefaults>"
                + "<w:style w:type=\"paragraph\" w:default=\"1\" w:styleId=\"Normal\"><w:name w:val=\"Normal\"/><w:qFormat/></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Title\"><w:name w:val=\"Title\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:spacing w:before=\"120\" w:after=\"240\"/><w:jc w:val=\"left\"/></w:pPr>"
                + "<w:rPr><w:b/><w:color w:val=\"176C6B\"/><w:sz w:val=\"40\"/><w:szCs w:val=\"40\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading1\"><w:name w:val=\"heading 1\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:keepNext/><w:spacing w:before=\"240\" w:after=\"120\"/><w:outlineLvl w:val=\"0\"/></w:pPr>"
                + "<w:rPr><w:b/><w:color w:val=\"10201F\"/><w:sz w:val=\"32\"/><w:szCs w:val=\"32\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading2\"><w:name w:val=\"heading 2\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:keepNext/><w:spacing w:before=\"200\" w:after=\"100\"/><w:outlineLvl w:val=\"1\"/></w:pPr>"
                + "<w:rPr><w:b/><w:color w:val=\"176C6B\"/><w:sz w:val=\"27\"/><w:szCs w:val=\"27\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Heading3\"><w:name w:val=\"heading 3\"/><w:basedOn w:val=\"Normal\"/><w:next w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:keepNext/><w:spacing w:before=\"160\" w:after=\"80\"/><w:outlineLvl w:val=\"2\"/></w:pPr>"
                + "<w:rPr><w:b/><w:sz w:val=\"24\"/><w:szCs w:val=\"24\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Quote\"><w:name w:val=\"Quote\"/><w:basedOn w:val=\"Normal\"/><w:qFormat/>"
                + "<w:pPr><w:ind w:left=\"420\"/><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F3F8F7\"/></w:pPr>"
                + "<w:rPr><w:color w:val=\"375553\"/><w:i/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"Code\"><w:name w:val=\"Code\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:pPr><w:spacing w:after=\"0\" w:line=\"260\" w:lineRule=\"auto\"/><w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F1F5F4\"/></w:pPr>"
                + "<w:rPr><w:sz w:val=\"18\"/><w:szCs w:val=\"18\"/></w:rPr></w:style>"
                + "<w:style w:type=\"paragraph\" w:styleId=\"ListParagraph\"><w:name w:val=\"List Paragraph\"/><w:basedOn w:val=\"Normal\"/>"
                + "<w:pPr><w:ind w:left=\"420\" w:hanging=\"210\"/><w:spacing w:after=\"80\"/></w:pPr></w:style>"
                + "<w:style w:type=\"table\" w:styleId=\"TableGrid\"><w:name w:val=\"Table Grid\"/><w:tblPr><w:tblBorders>"
                + "<w:top w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"B7C7C4\"/>"
                + "<w:left w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"B7C7C4\"/>"
                + "<w:bottom w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"B7C7C4\"/>"
                + "<w:right w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"B7C7C4\"/>"
                + "<w:insideH w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"B7C7C4\"/>"
                + "<w:insideV w:val=\"single\" w:sz=\"4\" w:space=\"0\" w:color=\"B7C7C4\"/>"
                + "</w:tblBorders></w:tblPr></w:style>"
                + "</w:styles>";
    }

    private static String wordSettingsXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:settings xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:zoom w:percent=\"100\"/><w:defaultTabStop w:val=\"420\"/>"
                + "<w:updateFields w:val=\"true\"/></w:settings>";
    }

    private static String wordFooterXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<w:ftr xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">"
                + "<w:p><w:pPr><w:jc w:val=\"center\"/></w:pPr>"
                + "<w:r><w:rPr><w:color w:val=\"6B7F7C\"/><w:sz w:val=\"18\"/></w:rPr><w:t xml:space=\"preserve\">第 </w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"begin\"/></w:r>"
                + "<w:r><w:instrText xml:space=\"preserve\"> PAGE </w:instrText></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"separate\"/></w:r>"
                + "<w:r><w:t>1</w:t></w:r>"
                + "<w:r><w:fldChar w:fldCharType=\"end\"/></w:r>"
                + "<w:r><w:t xml:space=\"preserve\"> 页 · Omni 文档</w:t></w:r></w:p></w:ftr>";
    }

    private static void appendWordBlock(StringBuilder xml, RichTextMarkup.Block block) {
        switch (block.type) {
            case HEADING: {
                String style = block.level <= 1 ? "Heading1" : block.level == 2 ? "Heading2" : "Heading3";
                xml.append("<w:p><w:pPr><w:pStyle w:val=\"").append(style).append("\"/></w:pPr>");
                appendWordRuns(xml, block.spans, true, false, false);
                xml.append("</w:p>");
                break;
            }
            case PARAGRAPH: {
                xml.append("<w:p>");
                appendWordRuns(xml, block.spans, false, false, false);
                xml.append("</w:p>");
                break;
            }
            case BULLET:
            case NUMBERED: {
                xml.append("<w:p><w:pPr><w:pStyle w:val=\"ListParagraph\"/>");
                if (block.type == RichTextMarkup.BlockType.QUOTE) xml.append("<w:ind w:left=\"420\"/>");
                xml.append("</w:pPr><w:r><w:t xml:space=\"preserve\">")
                        .append(block.type == RichTextMarkup.BlockType.BULLET ? "• " : escapeXml(block.raw) + ". ")
                        .append("</w:t></w:r>");
                appendWordRuns(xml, block.spans, false, false, false);
                xml.append("</w:p>");
                break;
            }
            case QUOTE: {
                xml.append("<w:p><w:pPr><w:pStyle w:val=\"Quote\"/></w:pPr>");
                appendWordRuns(xml, block.spans, false, true, false);
                xml.append("</w:p>");
                break;
            }
            case CODE: {
                String[] lines = block.raw.split("\n", -1);
                for (String line : lines) {
                    xml.append("<w:p><w:pPr><w:pStyle w:val=\"Code\"/></w:pPr><w:r><w:t xml:space=\"preserve\">")
                            .append(escapeXml(line)).append("</w:t></w:r></w:p>");
                }
                break;
            }
            case HR: {
                xml.append("<w:p><w:pPr><w:pBdr><w:bottom w:val=\"single\" w:sz=\"6\" w:space=\"1\" w:color=\"B7C7C4\"/></w:pBdr></w:pPr></w:p>");
                break;
            }
            case TABLE: {
                appendWordTable(xml, block);
                break;
            }
            default:
                break;
        }
    }

    private static void appendWordRuns(StringBuilder xml, List<RichTextMarkup.Span> spans,
                                       boolean forceBold, boolean forceItalic, boolean codeBlock) {
        for (RichTextMarkup.Span span : spans) {
            xml.append("<w:r>");
            boolean bold = forceBold || span.bold;
            boolean italic = forceItalic || span.italic;
            if (bold || italic || span.code || codeBlock) {
                xml.append("<w:rPr>");
                if (bold) xml.append("<w:b/>");
                if (italic) xml.append("<w:i/>");
                if (span.code || codeBlock) {
                    xml.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"F1F5F4\"/>");
                    xml.append("<w:sz w:val=\"18\"/><w:szCs w:val=\"18\"/>");
                }
                xml.append("</w:rPr>");
            }
            xml.append("<w:t xml:space=\"preserve\">").append(escapeXml(span.text)).append("</w:t></w:r>");
        }
    }

    private static void appendWordTable(StringBuilder xml, RichTextMarkup.Block block) {
        int cols = 0;
        for (List<RichTextMarkup.Span> row : block.rows) cols = Math.max(cols, row.size());
        if (cols == 0) return;
        int totalWidth = 9026;
        int colWidth = totalWidth / cols;
        xml.append("<w:tbl><w:tblPr><w:tblStyle w:val=\"TableGrid\"/>")
                .append("<w:tblW w:w=\"5000\" w:type=\"pct\"/>")
                .append("<w:tblLook w:val=\"04A0\" w:firstRow=\"1\" w:lastRow=\"0\" w:firstColumn=\"1\" w:lastColumn=\"0\" w:noHBand=\"0\" w:noVBand=\"1\"/>")
                .append("</w:tblPr><w:tblGrid>");
        for (int c = 0; c < cols; c++) xml.append("<w:gridCol w:w=\"").append(colWidth).append("\"/>");
        xml.append("</w:tblGrid>");
        for (int r = 0; r < block.rows.size(); r++) {
            boolean header = r == 0;
            xml.append("<w:tr>");
            if (header) xml.append("<w:trPr><w:tblHeader/></w:trPr>");
            List<RichTextMarkup.Span> row = block.rows.get(r);
            for (int c = 0; c < cols; c++) {
                xml.append("<w:tc><w:tcPr><w:tcW w:w=\"").append(colWidth).append("\" w:type=\"dxa\"/>");
                if (header) xml.append("<w:shd w:val=\"clear\" w:color=\"auto\" w:fill=\"DDEBE8\"/>");
                xml.append("</w:tcPr><w:p><w:pPr>");
                if (header) xml.append("<w:rPr><w:b/></w:rPr>");
                xml.append("<w:spacing w:after=\"40\" w:line=\"260\" w:lineRule=\"auto\"/></w:pPr>");
                if (c < row.size()) appendWordRuns(xml, Collections.singletonList(row.get(c)), header, false, false);
                xml.append("</w:p></w:tc>");
            }
            xml.append("</w:tr>");
        }
        xml.append("</w:tbl>");
    }

    // ---------------- XLSX ----------------
    static String extractXlsx(File file) throws Exception {
        String sharedXml = readZipEntry(file, "xl/sharedStrings.xml");
        List<String> shared = new ArrayList<>();
        if (sharedXml != null) {
            Element root = parseXml(sharedXml).getDocumentElement();
            NodeList items = root.getElementsByTagName("si");
            for (int i = 0; i < items.getLength(); i++) {
                shared.add(textContentByLocal(items.item(i), "t"));
            }
        }
        String sheetXml = null;
        String sheetPath = firstSheetPath(file);
        if (sheetPath != null) sheetXml = readZipEntry(file, sheetPath);
        if (sheetXml == null) sheetXml = readZipEntry(file, "xl/worksheets/sheet1.xml");
        if (sheetXml == null) throw new IOException("XLSX 缺少工作表");
        Element root = parseXml(sheetXml).getDocumentElement();
        NodeList rows = root.getElementsByTagName("row");
        // 第一遍：收集每个单元格的原始内容（含公式），用于公式引用求值。
        Map<String, String> rawCells = new HashMap<>();
        Map<String, String> cachedValues = new HashMap<>();
        Map<Integer, Map<Integer, String>> rowOrder = new LinkedHashMap<>();
        for (int r = 0; r < rows.getLength(); r++) {
            Node row = rows.item(r);
            if (!(row instanceof Element)) continue;
            Element rowElement = (Element) row;
            int rowIndex = parseIntSafe(rowElement.getAttribute("r"), r + 1) - 1;
            Map<Integer, String> cellsInRow = new LinkedHashMap<>();
            NodeList cells = row.getChildNodes();
            int fallbackCol = 0;
            for (int c = 0; c < cells.getLength(); c++) {
                Node cell = cells.item(c);
                if (!(cell instanceof Element) || !"c".equals(local(cell))) continue;
                Element element = (Element) cell;
                String ref = element.getAttribute("r");
                int column = ref == null || ref.isEmpty() ? fallbackCol : columnIndex(ref);
                fallbackCol = column + 1;
                String cellRef = SpreadsheetEngine.columnName(column) + (rowIndex + 1);
                String type = element.getAttribute("t");
                String cached = cachedValue(element, shared, type);
                String formula = formulaText(element);
                cachedValues.put(cellRef, cached);
                if (formula != null && !formula.isEmpty()) {
                    rawCells.put(cellRef, "=" + formula);
                } else {
                    rawCells.put(cellRef, cached);
                }
                cellsInRow.put(column, cellRef);
            }
            if (!cellsInRow.isEmpty()) rowOrder.put(rowIndex, cellsInRow);
        }
        Map<String, String> resolvedCache = new HashMap<>();
        StringBuilder out = new StringBuilder();
        List<Integer> rowIndexes = new ArrayList<>(rowOrder.keySet());
        Collections.sort(rowIndexes);
        for (Integer rowIndex : rowIndexes) {
            Map<Integer, String> cellsInRow = rowOrder.get(rowIndex);
            int maxCol = 0;
            for (int col : cellsInRow.keySet()) maxCol = Math.max(maxCol, col);
            List<String> values = new ArrayList<>();
            for (int c = 0; c <= maxCol; c++) values.add("");
            for (Map.Entry<Integer, String> entry : cellsInRow.entrySet()) {
                String ref = entry.getValue();
                String resolved = resolveCell(ref, rawCells, cachedValues, resolvedCache, new HashSet<>());
                values.set(entry.getKey(), resolved);
            }
            while (!values.isEmpty() && values.get(values.size() - 1).isEmpty()) {
                values.remove(values.size() - 1);
            }
            if (!values.isEmpty()) out.append(join(values, "\t")).append('\n');
        }
        return out.toString().trim();
    }

    private static String resolveCell(String ref, Map<String, String> rawCells,
                                      Map<String, String> cached, Map<String, String> resolved,
                                      Set<String> visiting) {
        if (resolved.containsKey(ref)) return resolved.get(ref);
        String raw = rawCells.get(ref);
        if (raw == null) raw = "";
        String result;
        if (SpreadsheetEngine.isFormula(raw)) {
            if (!visiting.add(ref)) return "#REF!";
            String evaluated = SpreadsheetEngine.evaluate(raw, cellRef -> {
                String next = (cellRef == null ? "" : cellRef.replace("$", "")).toUpperCase(Locale.ROOT);
                if (!next.matches("[A-Z]{1,3}[0-9]{1,7}")) return "";
                if (visiting.contains(next)) return "";
                return resolveCell(next, rawCells, cached, resolved, visiting);
            });
            visiting.remove(ref);
            String cachedValue = cached.get(ref);
            if (evaluated != null && !evaluated.startsWith("#")) result = evaluated;
            else result = cachedValue != null && !cachedValue.isEmpty() ? cachedValue : evaluated;
        } else {
            result = raw;
        }
        resolved.put(ref, result == null ? "" : result);
        return resolved.get(ref);
    }

    private static String cachedValue(Element cell, List<String> shared, String type) {
        if ("inlineStr".equals(type)) return textContentByLocal(cell, "t");
        NodeList values = cell.getElementsByTagName("v");
        String raw = values.getLength() == 0 ? "" : values.item(0).getTextContent();
        if ("s".equals(type)) {
            try {
                int index = Integer.parseInt(raw.trim());
                return index >= 0 && index < shared.size() ? shared.get(index) : "";
            } catch (NumberFormatException e) {
                return "";
            }
        }
        return raw;
    }

    private static String formulaText(Element cell) {
        NodeList formulas = cell.getElementsByTagName("f");
        if (formulas.getLength() == 0) return null;
        String text = formulas.item(0).getTextContent();
        return text == null ? "" : text.trim();
    }

    private static String cellValue(Element cell, List<String> shared) {
        String type = cell.getAttribute("t");
        return cachedValue(cell, shared, type);
    }

    private static int columnIndex(String ref) {
        return SpreadsheetEngine.columnIndex(ref);
    }

    private static String columnName(int index) {
        return SpreadsheetEngine.columnName(index);
    }

    private static String firstSheetPath(File file) throws IOException {
        String workbook = readZipEntry(file, "xl/workbook.xml");
        if (workbook == null) return null;
        try {
            Element root = parseXml(workbook).getDocumentElement();
            NodeList sheets = root.getElementsByTagName("sheet");
            if (sheets.getLength() == 0) return null;
            Element first = (Element) sheets.item(0);
            String rid = first.getAttribute("r:id");
            if (rid == null || rid.isEmpty()) return null;
            String rels = readZipEntry(file, "xl/_rels/workbook.xml.rels");
            if (rels == null) return null;
            Element relRoot = parseXml(rels).getDocumentElement();
            NodeList relations = relRoot.getElementsByTagName("Relationship");
            for (int i = 0; i < relations.getLength(); i++) {
                Element rel = (Element) relations.item(i);
                if (rid.equals(rel.getAttribute("Id"))) {
                    String target = rel.getAttribute("Target");
                    if (target.startsWith("/")) return target.substring(1);
                    if (target.startsWith("xl/")) return target;
                    return "xl/" + target;
                }
            }
        } catch (Exception ignored) {
            return null;
        }
        return null;
    }

    private static int parseIntSafe(String raw, int fallback) {
        try {
            return Integer.parseInt(raw.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    /**
     * 1.062 样式化 XLSX：支持制表符 / 逗号（带引号转义）/ Markdown 表格输入；
     * 数字写为数值单元格、`=公式` 写为带缓存结果的真公式（SUM/AVERAGE/MIN/MAX/COUNT/IF 等）、
     * 表头加粗底色、冻结首行、自动筛选、列宽自适应，并附带完整 styles.xml。
     */
    static File writeXlsx(File output, String content) throws IOException {
        List<List<String>> rows = splitTableRows(content);
        int cols = 0;
        for (List<String> row : rows) cols = Math.max(cols, row.size());
        Map<String, String> rawMap = new HashMap<>();
        for (int r = 0; r < rows.size(); r++) {
            for (int c = 0; c < rows.get(r).size(); c++) {
                rawMap.put(columnName(c) + (r + 1), rows.get(r).get(c));
            }
        }
        Map<String, String> cache = new HashMap<>();
        SpreadsheetEngine.CellResolver resolver = ref -> {
            String key = ref.replace("$", "").toUpperCase(Locale.ROOT);
            return resolveCell(key, rawMap, new HashMap<>(), cache, new HashSet<>());
        };
        StringBuilder sheet = new StringBuilder();
        sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">")
                .append("<sheetViews><sheetView workbookViewId=\"0\">");
        if (rows.size() > 1) {
            sheet.append("<pane ySplit=\"1\" topLeftCell=\"A2\" activePane=\"bottomLeft\" state=\"frozen\"/>");
        }
        sheet.append("</sheetView></sheetViews>");
        if (cols > 0) {
            sheet.append("<cols>");
            for (int c = 0; c < cols; c++) {
                int width = 10;
                for (List<String> row : rows) {
                    if (c < row.size()) width = Math.max(width, Math.min(42, displayWidth(row.get(c)) + 2));
                }
                sheet.append("<col min=\"").append(c + 1).append("\" max=\"").append(c + 1)
                        .append("\" width=\"").append(width).append("\" customWidth=\"1\"/>");
            }
            sheet.append("</cols>");
        }
        sheet.append("<sheetData>");
        for (int r = 0; r < rows.size(); r++) {
            List<String> row = rows.get(r);
            boolean header = r == 0 && rows.size() > 1;
            sheet.append("<row r=\"").append(r + 1).append("\">");
            for (int c = 0; c < row.size(); c++) {
                String raw = row.get(c) == null ? "" : row.get(c);
                String ref = columnName(c) + (r + 1);
                String style = header ? " s=\"1\"" : "";
                if (SpreadsheetEngine.isFormula(raw)) {
                    String formula = raw.trim().substring(1);
                    String value = SpreadsheetEngine.evaluate(raw, resolver);
                    if (isNumeric(value)) {
                        sheet.append("<c r=\"").append(ref).append("\"").append(style)
                                .append("><f>").append(escapeXml(formula)).append("</f><v>")
                                .append(escapeXml(value)).append("</v></c>");
                    } else {
                        sheet.append("<c r=\"").append(ref).append("\" t=\"str\"").append(style)
                                .append("><f>").append(escapeXml(formula)).append("</f><v>")
                                .append(escapeXml(value)).append("</v></c>");
                    }
                } else if (!header && isNumeric(raw) && raw.length() <= 16) {
                    sheet.append("<c r=\"").append(ref).append("\" s=\"2\"><v>")
                            .append(escapeXml(raw.trim())).append("</v></c>");
                } else {
                    sheet.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"").append(style)
                            .append("><is><t xml:space=\"preserve\">")
                            .append(escapeXml(raw)).append("</t></is></c>");
                }
            }
            sheet.append("</row>");
        }
        sheet.append("</sheetData>");
        if (rows.size() > 1 && cols > 0) {
            sheet.append("<autoFilter ref=\"A1:").append(columnName(cols - 1)).append(rows.size()).append("\"/>");
        }
        sheet.append("</worksheet>");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(zip)) {
            putEntry(out, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                    + "<Override PartName=\"/xl/styles.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml\"/>"
                    + "</Types>");
            putEntry(out, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                    + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                    + "<sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets>"
                    + "<calcPr calcId=\"191029\" fullCalcOnLoad=\"1\"/></workbook>");
            putEntry(out, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                    + "<Relationship Id=\"rId2\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles\" Target=\"styles.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "xl/worksheets/sheet1.xml", sheet.toString());
            putEntry(out, "xl/styles.xml", xlsxStylesXml());
        }
        writeBytes(output, zip.toByteArray());
        return output;
    }

    private static String xlsxStylesXml() {
        return "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                + "<styleSheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\">"
                + "<fonts count=\"2\">"
                + "<font><sz val=\"11\"/><name val=\"Noto Sans SC\"/></font>"
                + "<font><b/><sz val=\"11\"/><color rgb=\"FF10201F\"/><name val=\"Noto Sans SC\"/></font>"
                + "</fonts>"
                + "<fills count=\"3\"><fill><patternFill patternType=\"none\"/></fill>"
                + "<fill><patternFill patternType=\"gray125\"/></fill>"
                + "<fill><patternFill patternType=\"solid\"><fgColor rgb=\"FFDDEBE8\"/><bgColor indexed=\"64\"/></patternFill></fill></fills>"
                + "<borders count=\"2\"><border><left/><right/><top/><bottom/><diagonal/></border>"
                + "<border><left style=\"thin\"><color rgb=\"FFB7C7C4\"/></left><right style=\"thin\"><color rgb=\"FFB7C7C4\"/></right>"
                + "<top style=\"thin\"><color rgb=\"FFB7C7C4\"/></top><bottom style=\"thin\"><color rgb=\"FFB7C7C4\"/></bottom><diagonal/></border></borders>"
                + "<cellStyleXfs count=\"1\"><xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\"/></cellStyleXfs>"
                + "<cellXfs count=\"3\">"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"0\" xfId=\"0\"/>"
                + "<xf numFmtId=\"0\" fontId=\"1\" fillId=\"2\" borderId=\"1\" xfId=\"0\" applyFont=\"1\" applyFill=\"1\" applyBorder=\"1\" applyAlignment=\"1\"><alignment horizontal=\"center\" vertical=\"center\"/></xf>"
                + "<xf numFmtId=\"0\" fontId=\"0\" fillId=\"0\" borderId=\"1\" xfId=\"0\" applyBorder=\"1\"><alignment vertical=\"center\"/></xf>"
                + "</cellXfs>"
                + "<cellStyles count=\"1\"><cellStyle name=\"Normal\" xfId=\"0\" builtinId=\"0\"/></cellStyles>"
                + "</styleSheet>";
    }

    private static boolean isNumeric(String raw) {
        if (raw == null) return false;
        return raw.trim().matches("[-+]?(\\d+\\.?\\d*|\\.\\d+)([eE][-+]?\\d+)?");
    }

    private static int displayWidth(String value) {
        if (value == null) return 0;
        int width = 0;
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            i += Character.charCount(cp);
            width += cp > 0x2E80 ? 2 : 1;
        }
        return width;
    }

    /** 拆分表格文本：支持 Markdown 表格（含 | 且第二行为 --- 分隔行）、TSV 与带引号 CSV。 */
    static List<List<String>> splitTableRows(String content) {
        String normalized = (content == null ? "" : content).replace("\r\n", "\n").replace('\r', '\n');
        String[] lines = normalized.split("\n", -1);
        List<List<String>> rows = new ArrayList<>();
        if (lines.length >= 2 && lines[0].trim().contains("|")
                && lines[1].trim().matches("^\\s*\\|?\\s*:?-{2,}:?\\s*(\\|\\s*:?-{2,}:?\\s*)+\\|?\\s*$")) {
            for (int i = 0; i < lines.length; i++) {
                String line = lines[i].trim();
                if (line.isEmpty()) continue;
                if (i == 1) continue;
                rows.add(splitPipeRow(line));
            }
            return rows;
        }
        boolean tab = normalized.indexOf('\t') >= 0;
        for (String line : lines) {
            if (line.isEmpty() && rows.isEmpty()) continue;
            if (line.isEmpty()) { rows.add(new ArrayList<>()); continue; }
            rows.add(tab ? splitKeepEmpty(line, "\t") : parseCsvRow(line));
        }
        // 去掉末尾空行
        while (!rows.isEmpty() && rows.get(rows.size() - 1).isEmpty()) rows.remove(rows.size() - 1);
        return rows;
    }

    private static List<String> splitPipeRow(String line) {
        String trimmed = line.trim();
        if (trimmed.startsWith("|")) trimmed = trimmed.substring(1);
        if (trimmed.endsWith("|")) trimmed = trimmed.substring(0, trimmed.length() - 1);
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean escaped = false;
        for (int i = 0; i < trimmed.length(); i++) {
            char ch = trimmed.charAt(i);
            if (escaped) { cell.append(ch); escaped = false; }
            else if (ch == '\\') { escaped = true; }
            else if (ch == '|') { cells.add(cell.toString().trim()); cell.setLength(0); }
            else cell.append(ch);
        }
        cells.add(cell.toString().trim());
        return cells;
    }

    private static List<String> splitKeepEmpty(String line, String separator) {
        String[] parts = line.split(java.util.regex.Pattern.quote(separator), -1);
        List<String> out = new ArrayList<>();
        Collections.addAll(out, parts);
        return out;
    }

    static List<String> parseCsvRow(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') { cell.append('"'); i++; }
                    else quoted = false;
                } else cell.append(ch);
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                cells.add(cell.toString().trim());
                cell.setLength(0);
            } else {
                cell.append(ch);
            }
        }
        cells.add(cell.toString().trim());
        return cells;
    }

    static String extractCsv(File file) throws IOException {
        List<List<String>> rows = splitTableRows(readUtf8(file));
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < rows.size(); r++) {
            if (r > 0) out.append('\n');
            out.append(join(rows.get(r), "\t"));
        }
        return out.toString().trim();
    }

    static File writeCsv(File output, String content) throws IOException {
        List<List<String>> rows = splitTableRows(content);
        StringBuilder out = new StringBuilder();
        for (List<String> row : rows) {
            for (int c = 0; c < row.size(); c++) {
                if (c > 0) out.append(',');
                String cell = row.get(c) == null ? "" : row.get(c);
                if (cell.contains(",") || cell.contains("\"") || cell.contains("\n")) {
                    cell = "\"" + cell.replace("\"", "\"\"") + "\"";
                }
                out.append(cell);
            }
            out.append("\r\n");
        }
        writeText(output, out.toString());
        return output;
    }

    // ---------------- PPTX ----------------
    static String extractPptx(File file) throws Exception {
        List<String> slideNames = new ArrayList<>();
        try (ZipFile zip = new ZipFile(file)) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.matches("ppt/slides/slide\\d+\\.xml")) slideNames.add(name);
            }
        }
        if (slideNames.isEmpty()) throw new IOException("PPTX 中没有幻灯片");
        Collections.sort(slideNames, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return slideNumber(a) - slideNumber(b);
            }
        });
        StringBuilder out = new StringBuilder();
        for (String name : slideNames) {
            String xml = readZipEntry(file, name);
            if (xml == null) continue;
            Node root = parseXml(xml).getDocumentElement();
            out.append("--- 幻灯片 ").append(slideNumber(name)).append(" ---\n");
            collectPptxParagraphs(root, out);
            out.append('\n');
        }
        return out.toString().trim();
    }

    private static int slideNumber(String path) {
        try {
            String digits = path.replaceAll("[^0-9]", "");
            return digits.isEmpty() ? 0 : Integer.parseInt(digits);
        } catch (Exception e) {
            return 0;
        }
    }

    private static void collectPptxParagraphs(Node node, StringBuilder out) {
        if (node == null) return;
        if (node.getNodeType() == Node.ELEMENT_NODE && "p".equals(local(node))) {
            String text = textContentByLocal(node, "t").trim();
            if (!text.isEmpty()) out.append(text).append('\n');
            return;
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) collectPptxParagraphs(children.item(i), out);
    }

    // ---------------- find & replace ----------------
    /** 保留 DOCX/XLSX/PPTX 结构与格式，仅替换 XML 文本节点中的匹配字符串（不跨 run）。 */
    static int replaceTextInArchive(File input, File output, String find, String replace)
            throws IOException {
        if (find == null || find.isEmpty()) throw new IOException("查找内容不能为空");
        String safeReplace = replace == null ? "" : replace;
        String escapedFind = escapeXml(find);
        String escapedReplace = escapeXml(safeReplace);
        File target = output;
        File temp = null;
        if (input.getCanonicalPath().equals(output.getCanonicalPath())) {
            temp = new File(output.getParentFile(), output.getName() + ".tmp");
            target = temp;
        }
        int replacements = 0;
        try (ZipFile zip = new ZipFile(input);
             ZipOutputStream out = new ZipOutputStream(new FileOutputStream(target))) {
            java.util.Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                out.putNextEntry(new ZipEntry(entry.getName()));
                if (entry.isDirectory()) {
                    out.closeEntry();
                    continue;
                }
                byte[] bytes = readAll(zip.getInputStream(entry));
                String name = entry.getName().toLowerCase(Locale.ROOT);
                boolean editable = name.endsWith(".xml") && (name.startsWith("word/")
                        || name.startsWith("xl/") || name.startsWith("ppt/"));
                if (editable) {
                    String xml = new String(bytes, StandardCharsets.UTF_8);
                    int count = countOccurrences(xml, escapedFind);
                    if (count > 0) {
                        xml = xml.replace(escapedFind, escapedReplace);
                        replacements += count;
                    } else if (xml.contains(find)) {
                        int raw = countOccurrences(xml, find);
                        xml = xml.replace(find, safeReplace);
                        replacements += raw;
                    }
                    bytes = xml.getBytes(StandardCharsets.UTF_8);
                }
                out.write(bytes);
                out.closeEntry();
            }
        } catch (IOException error) {
            if (temp != null) temp.delete();
            throw error;
        }
        if (temp != null) {
            if (!temp.renameTo(output)) {
                writeBytes(output, readAll(new FileInputStream(temp)));
                temp.delete();
            }
        }
        return replacements;
    }

    private static int countOccurrences(String text, String needle) {
        if (needle.isEmpty()) return 0;
        int count = 0;
        int from = 0;
        while (true) {
            int at = text.indexOf(needle, from);
            if (at < 0) break;
            count++;
            from = at + needle.length();
        }
        return count;
    }

    static Stats stats(String text) {
        Stats s = new Stats();
        String value = text == null ? "" : text;
        s.chars = value.codePointCount(0, value.length());
        int words = 0;
        boolean inWord = false;
        boolean inCjk = false;
        for (int i = 0; i < value.length(); ) {
            int cp = value.codePointAt(i);
            i += Character.charCount(cp);
            boolean space = Character.isWhitespace(cp);
            if (cp == '\n') s.lines++;
            if (space) {
                if (inWord) { words++; inWord = false; }
                if (inCjk) inCjk = false;
                continue;
            }
            if (isCjk(cp)) {
                if (inWord) { words++; inWord = false; }
                words++;
                inCjk = true;
            } else {
                inWord = true;
                inCjk = false;
            }
        }
        if (inWord) words++;
        s.words = words;
        String trimmed = value.trim();
        s.paragraphs = trimmed.isEmpty() ? 0 : trimmed.split("\\n\\s*\\n").length;
        if (!value.isEmpty() && value.charAt(value.length() - 1) != '\n') s.lines++;
        return s;
    }

    private static boolean isCjk(int cp) {
        return (cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)
                || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x3040 && cp <= 0x30FF);
    }

    // ---------------- helpers ----------------
    private static String readZipEntry(File file, String name) throws IOException {
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry entry = zip.getEntry(name);
            if (entry == null) return null;
            return new String(readAll(zip.getInputStream(entry)), StandardCharsets.UTF_8);
        }
    }

    private static org.w3c.dom.Document parseXml(String xml) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(false);
        try {
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        } catch (Exception ignored) {
            // Older Android XML parsers may not expose this feature.
        }
        factory.setExpandEntityReferences(false);
        DocumentBuilder builder = factory.newDocumentBuilder();
        return builder.parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
    }

    private static String local(Node node) {
        String name = node.getNodeName();
        int colon = name.indexOf(':');
        return colon >= 0 ? name.substring(colon + 1) : name;
    }

    private static String textContentByLocal(Node node, String localName) {
        StringBuilder out = new StringBuilder();
        collectTextByLocal(node, localName, out);
        return out.toString();
    }

    private static void collectTextByLocal(Node node, String localName, StringBuilder out) {
        if (node == null) return;
        if (node.getNodeType() == Node.ELEMENT_NODE && localName.equals(local(node))) {
            out.append(node.getTextContent());
            return;
        }
        NodeList children = node.getChildNodes();
        for (int i = 0; i < children.getLength(); i++) {
            collectTextByLocal(children.item(i), localName, out);
        }
    }

    private static void putEntry(ZipOutputStream out, String name, String content) throws IOException {
        out.putNextEntry(new ZipEntry(name));
        out.write(content.getBytes(StandardCharsets.UTF_8));
        out.closeEntry();
    }

    static File writeText(File output, String content) throws IOException {
        writeBytes(output, (content == null ? "" : content).getBytes(StandardCharsets.UTF_8));
        return output;
    }

    private static void writeBytes(File file, byte[] bytes) throws IOException {
        File parent = file.getParentFile();
        if (parent != null && !parent.exists()) parent.mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(bytes);
        }
    }

    private static byte[] readAll(InputStream input) throws IOException {
        try (InputStream in = input; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) out.write(buffer, 0, read);
            return out.toByteArray();
        }
    }

    private static String normalizeLines(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n')
                .replaceAll("\\n{3,}", "\n\n").trim();
    }

    private static String join(List<String> values, String sep) {
        StringBuilder out = new StringBuilder();
        for (String value : values) {
            if (out.length() > 0) out.append(sep);
            out.append(value == null ? "" : value);
        }
        return out.toString();
    }

    static String escapeXml(String raw) {
        if (raw == null) return "";
        return raw.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
                .replace("\"", "&quot;").replace("'", "&apos;");
    }
}
