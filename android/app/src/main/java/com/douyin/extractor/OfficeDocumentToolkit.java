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
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * 1.02 WPS 风格离线文档内核（纯 Java + Android 标准库）：
 * DOCX / XLSX / PPTX 文本提取、DOCX / XLSX 生成、Office 文档文本查找替换、
 * TXT/MD/HTML 排版；PDF 文本提取委托 PdfBox-Android。所有 XML 解析禁用 DOCTYPE，
 * 避免 XXE；不支持的旧版二进制 .doc/.xls/.ppt 会给出明确提示。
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

    static File writeDocx(File output, String title, String body) throws IOException {
        String docTitle = title == null ? "" : title.trim();
        String content = body == null ? "" : body;
        StringBuilder xml = new StringBuilder();
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<w:document xmlns:w=\"http://schemas.openxmlformats.org/wordprocessingml/2006/main\">")
                .append("<w:body>");
        if (!docTitle.isEmpty()) {
            xml.append("<w:p><w:pPr><w:pStyle w:val=\"Title\"/></w:pPr><w:r><w:t xml:space=\"preserve\">")
                    .append(escapeXml(docTitle)).append("</w:t></w:r></w:p>");
        }
        String normalized = content.replace("\r\n", "\n").replace('\r', '\n');
        String[] paragraphs = normalized.split("\n", -1);
        for (String paragraph : paragraphs) {
            xml.append("<w:p>");
            if (!paragraph.isEmpty()) {
                xml.append("<w:r><w:t xml:space=\"preserve\">")
                        .append(escapeXml(paragraph)).append("</w:t></w:r>");
            }
            xml.append("</w:p>");
        }
        xml.append("<w:sectPr><w:pgSz w:w=\"11906\" w:h=\"16838\"/></w:sectPr>")
                .append("</w:body></w:document>");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(zip)) {
            putEntry(out, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/word/document.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml\"/>"
                    + "</Types>");
            putEntry(out, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"word/document.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "word/document.xml", xml.toString());
        }
        writeBytes(output, zip.toByteArray());
        return output;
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
        StringBuilder out = new StringBuilder();
        for (int r = 0; r < rows.getLength(); r++) {
            Node row = rows.item(r);
            if (!(row instanceof Element)) continue;
            NodeList cells = row.getChildNodes();
            List<String> values = new ArrayList<>();
            for (int c = 0; c < cells.getLength(); c++) {
                Node cell = cells.item(c);
                if (!(cell instanceof Element) || !"c".equals(local(cell))) continue;
                Element element = (Element) cell;
                String ref = element.getAttribute("r");
                int column = columnIndex(ref);
                while (values.size() <= column) values.add("");
                values.set(column, cellValue(element, shared));
            }
            if (!values.isEmpty()) out.append(join(values, "\t")).append('\n');
        }
        return out.toString().trim();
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

    private static String cellValue(Element cell, List<String> shared) {
        String type = cell.getAttribute("t");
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

    private static int columnIndex(String ref) {
        int col = 0;
        if (ref == null) return 0;
        for (int i = 0; i < ref.length(); i++) {
            char c = Character.toUpperCase(ref.charAt(i));
            if (c < 'A' || c > 'Z') break;
            col = col * 26 + (c - 'A' + 1);
        }
        return Math.max(0, col - 1);
    }

    static File writeXlsx(File output, String content) throws IOException {
        String normalized = (content == null ? "" : content).replace("\r\n", "\n").replace('\r', '\n');
        String[] rows = normalized.split("\n", -1);
        String separator = normalized.contains("\t") ? "\t" : ",";
        StringBuilder sheet = new StringBuilder();
        sheet.append("<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>")
                .append("<worksheet xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\"><sheetData>");
        for (int r = 0; r < rows.length; r++) {
            String[] cells = rows[r].split(java.util.regex.Pattern.quote(separator), -1);
            sheet.append("<row r=\"").append(r + 1).append("\">");
            for (int c = 0; c < cells.length; c++) {
                String ref = columnName(c) + (r + 1);
                sheet.append("<c r=\"").append(ref).append("\" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                        .append(escapeXml(cells[c])).append("</t></is></c>");
            }
            sheet.append("</row>");
        }
        sheet.append("</sheetData></worksheet>");
        ByteArrayOutputStream zip = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(zip)) {
            putEntry(out, "[Content_Types].xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Types xmlns=\"http://schemas.openxmlformats.org/package/2006/content-types\">"
                    + "<Default Extension=\"rels\" ContentType=\"application/vnd.openxmlformats-package.relationships+xml\"/>"
                    + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                    + "<Override PartName=\"/xl/workbook.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml\"/>"
                    + "<Override PartName=\"/xl/worksheets/sheet1.xml\" ContentType=\"application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml\"/>"
                    + "</Types>");
            putEntry(out, "_rels/.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument\" Target=\"xl/workbook.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "xl/workbook.xml", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<workbook xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" "
                    + "xmlns:r=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships\">"
                    + "<sheets><sheet name=\"Sheet1\" sheetId=\"1\" r:id=\"rId1\"/></sheets></workbook>");
            putEntry(out, "xl/_rels/workbook.xml.rels", "<?xml version=\"1.0\" encoding=\"UTF-8\" standalone=\"yes\"?>"
                    + "<Relationships xmlns=\"http://schemas.openxmlformats.org/package/2006/relationships\">"
                    + "<Relationship Id=\"rId1\" Type=\"http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                    + "</Relationships>");
            putEntry(out, "xl/worksheets/sheet1.xml", sheet.toString());
        }
        writeBytes(output, zip.toByteArray());
        return output;
    }

    private static String columnName(int index) {
        StringBuilder name = new StringBuilder();
        int value = index;
        do {
            name.insert(0, (char) ('A' + value % 26));
            value = value / 26 - 1;
        } while (value >= 0);
        return name.toString();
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
        int index = 1;
        for (String name : slideNames) {
            String xml = readZipEntry(file, name);
            if (xml == null) continue;
            Node root = parseXml(xml).getDocumentElement();
            out.append("--- 幻灯片 ").append(slideNumber(name)).append(" ---\n");
            collectPptxParagraphs(root, out);
            out.append('\n');
            index++;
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
