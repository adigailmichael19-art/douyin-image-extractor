package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** 1.062：OCR 预处理/后处理、表格公式引擎、富文本标记、WPS 级 DOCX/XLSX/CSV/PDF 排版回归。 */
public class V1062FeaturesTest {

    // ---------------- OCR ----------------
    @Test
    public void ocrPreprocessorDetectsLowContrastAndEnhances() {
        int width = 40;
        int height = 40;
        int[] lowContrast = new int[width * height];
        for (int i = 0; i < lowContrast.length; i++) {
            // 浅灰底 + 稍深灰块：对比度低，需要增强。
            int v = (i % width) < 12 ? 150 : 190;
            lowContrast[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        OcrPreprocessor.Analysis analysis = OcrPreprocessor.analyze(lowContrast);
        assertTrue("低对比图片应触发增强", analysis.needsEnhancement());
        int[] enhanced = OcrPreprocessor.enhance(lowContrast, width, height);
        assertEquals(lowContrast.length, enhanced.length);
        int min = 255;
        int max = 0;
        for (int pixel : enhanced) {
            int v = pixel & 0xFF;
            min = Math.min(min, v);
            max = Math.max(max, v);
            assertEquals(0xFF, (pixel >>> 24) & 0xFF);
        }
        assertTrue("增强后对比度应显著拉开", max - min >= 200);

        int[] highContrast = new int[width * height];
        for (int i = 0; i < highContrast.length; i++) {
            int v = (i / width) % 2 == 0 ? 15 : 240;
            highContrast[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        OcrPreprocessor.Analysis high = OcrPreprocessor.analyze(highContrast);
        assertFalse("高对比黑白图无需增强", high.needsEnhancement());
    }

    @Test
    public void ocrPreprocessorDetectsDarkBackground() {
        int[] dark = new int[100];
        for (int i = 0; i < dark.length; i++) {
            int v = i < 20 ? 220 : 40;
            dark[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        OcrPreprocessor.Analysis analysis = OcrPreprocessor.analyze(dark);
        assertTrue(analysis.darkBackground);
        assertTrue(analysis.needsEnhancement());
        int[] out = OcrPreprocessor.enhance(dark, 10, 10);
        // 暗底反相后背景应更亮。
        int average = 0;
        for (int pixel : out) average += pixel & 0xFF;
        average /= out.length;
        assertTrue("暗底反相后平均亮度应提升: " + average, average > 120);
    }

    @Test
    public void ocrTextNormalizerCleansChineseSpacingAndKeepsStructure() {
        String raw = "人 工 智 能 是 新 的 生 产 力 ， 它 正 在 改 变 世 界 。\n"
                + "\n"
                + "- 第一 项 内容\n"
                + "- 第二 项 内容\n"
                + "\n"
                + "This is an informa-\n"
                + "tion age.";
        String normalized = OcrPreprocessor.normalizeOcrText(raw);
        assertTrue(normalized.contains("人工智能是新的生产力，它正在改变世界。"));
        assertTrue(normalized.contains("- 第一项内容"));
        assertTrue(normalized.contains("- 第二项内容"));
        assertTrue(normalized.contains("information age."));
        assertFalse(normalized.contains("informa-"));
        // 空行分段保留
        assertTrue(normalized.contains("\n\n"));
    }

    @Test
    public void ocrTextNormalizerMergesChineseBrokenLines() {
        String raw = "这是一个比较长的中文段落第一行内容\n继续延续到第二行的中文内容";
        String normalized = OcrPreprocessor.normalizeOcrText(raw);
        assertTrue(normalized.contains("这是一个比较长的中文段落第一行内容继续延续到第二行的中文内容"));
        assertTrue(OcrPreprocessor.normalizeOcrText(null).isEmpty());
    }

    // ---------------- Spreadsheet engine ----------------
    private SpreadsheetEngine.CellResolver resolver(final Map<String, String> map) {
        return ref -> map.get(ref.replace("$", "").toUpperCase());
    }

    @Test
    public void spreadsheetFormulaEngineSupportsCommonFunctions() {
        Map<String, String> cells = new HashMap<>();
        cells.put("A1", "10");
        cells.put("A2", "20");
        cells.put("A3", "30");
        cells.put("B1", "5");
        cells.put("B2", "hello");
        SpreadsheetEngine.CellResolver r = resolver(cells);
        assertEquals("60", SpreadsheetEngine.evaluate("=SUM(A1:A3)", r));
        assertEquals("20", SpreadsheetEngine.evaluate("=AVERAGE(A1:A3)", r));
        assertEquals("10", SpreadsheetEngine.evaluate("=MIN(A1:A3)", r));
        assertEquals("30", SpreadsheetEngine.evaluate("=MAX(A1:A3)", r));
        assertEquals("3", SpreadsheetEngine.evaluate("=COUNT(A1:A3)", r));
        assertEquals("21", SpreadsheetEngine.evaluate("=A1*2+1", r));
        assertEquals("15", SpreadsheetEngine.evaluate("=$A$1+$B$1", r));
        assertEquals("50", SpreadsheetEngine.evaluate("=ROUND(A2/3,0)*5-15+30", r));
        assertEquals("3.33", SpreadsheetEngine.evaluate("=ROUND(A1/3,2)", r));
        assertEquals("大", SpreadsheetEngine.evaluate("=IF(A1>5,\"大\",\"小\")", r));
        assertEquals("小", SpreadsheetEngine.evaluate("=IF(A1<5,\"大\",\"小\")", r));
        assertEquals("AB", SpreadsheetEngine.evaluate("=CONCAT(\"A\",\"B\")", r));
        assertEquals("5", SpreadsheetEngine.evaluate("=LEN(B2)", r));
        assertEquals("5", SpreadsheetEngine.evaluate("=SQRT(25)", r));
        assertEquals("2", SpreadsheetEngine.evaluate("=POWER(2,1)", r));
        assertEquals("1", SpreadsheetEngine.evaluate("=AND(1,2)", r));
        assertEquals("0", SpreadsheetEngine.evaluate("=OR(0,0)", r));
    }

    @Test
    public void spreadsheetFormulaEngineReportsErrors() {
        Map<String, String> cells = new HashMap<>();
        cells.put("A1", "10");
        cells.put("B1", "text");
        SpreadsheetEngine.CellResolver r = resolver(cells);
        assertEquals("#DIV/0!", SpreadsheetEngine.evaluate("=A1/0", r));
        assertEquals("#VALUE!", SpreadsheetEngine.evaluate("=B1+1", r));
        assertEquals("#NAME?", SpreadsheetEngine.evaluate("=NOSUCHFUNC(1)", r));
        assertTrue(SpreadsheetEngine.isFormula(" =SUM(A1:A2)"));
        assertFalse(SpreadsheetEngine.isFormula("SUM(A1:A2)"));
    }

    @Test
    public void spreadsheetCellReferencesAndColumnNames() {
        int[] ref = SpreadsheetEngine.parseCellRef("$AB$12");
        assertNotNull(ref);
        assertEquals(27, ref[0]);
        assertEquals(11, ref[1]);
        int[] sheetRef = SpreadsheetEngine.parseCellRef("Sheet1!C5");
        assertNotNull(sheetRef);
        assertEquals(2, sheetRef[0]);
        assertEquals(4, sheetRef[1]);
        assertNull(SpreadsheetEngine.parseCellRef("A0"));
        assertNull(SpreadsheetEngine.parseCellRef("bad"));
        assertEquals("A", SpreadsheetEngine.columnName(0));
        assertEquals("Z", SpreadsheetEngine.columnName(25));
        assertEquals("AA", SpreadsheetEngine.columnName(26));
        assertEquals("AB", SpreadsheetEngine.columnName(27));
        assertEquals(27, SpreadsheetEngine.columnIndex("AB12"));
        assertEquals("3.5", SpreadsheetEngine.formatNumber(3.5));
        assertEquals("3", SpreadsheetEngine.formatNumber(3.0000000001));
    }

    // ---------------- Rich text markup ----------------
    @Test
    public void richTextMarkupParsesBlocksAndInlineStyles() {
        String markup = "# 文档标题\n\n"
                + "这是 **加粗** 和 *斜体* 以及 `代码`，还有 [链接](https://example.com)。\n\n"
                + "- 第一项\n- 第二项\n\n"
                + "1. 步骤一\n2. 步骤二\n\n"
                + "> 引用内容\n\n"
                + "```\nint a = 1;\n```\n\n"
                + "| 姓名 | 分数 |\n| --- | --- |\n| 张三 | 95 |\n| 李四 | 88 |\n\n"
                + "---";
        List<RichTextMarkup.Block> blocks = RichTextMarkup.parse(markup);
        boolean heading = false, paragraph = false, bullet = false, numbered = false,
                quote = false, code = false, table = false, hr = false;
        int bullets = 0, rows = 0;
        for (RichTextMarkup.Block block : blocks) {
            switch (block.type) {
                case HEADING: heading = true; assertEquals(1, block.level); break;
                case PARAGRAPH: paragraph = true; break;
                case BULLET: bullet = true; bullets++; break;
                case NUMBERED: numbered = true; break;
                case QUOTE: quote = true; break;
                case CODE: code = true; break;
                case TABLE: table = true; rows = block.rows.size(); break;
                case HR: hr = true; break;
            }
        }
        assertTrue(heading && paragraph && bullet && numbered && quote && code && table && hr);
        assertEquals(2, bullets);
        assertEquals(3, rows);
        List<RichTextMarkup.Span> inline = RichTextMarkup.parseInline("**粗** *斜* `code` [x](https://a.com)");
        StringBuilder plain = new StringBuilder();
        boolean foundBold = false, foundItalic = false, foundCode = false;
        for (RichTextMarkup.Span span : inline) {
            plain.append(span.text);
            if (span.bold && span.text.equals("粗")) foundBold = true;
            if (span.italic && span.text.equals("斜")) foundItalic = true;
            if (span.code && span.text.equals("code")) foundCode = true;
        }
        assertTrue(foundBold && foundItalic && foundCode);
        assertEquals("粗 斜 code x (https://a.com)", plain.toString());
    }

    @Test
    public void richTextMarkupRendersHtmlAndPlainText() {
        String markup = "# 标题\n\n段落 **重点**\n\n- 列表项\n\n| A | B |\n| --- | --- |\n| 1 | 2 |";
        String html = RichTextMarkup.toHtmlFragment(markup);
        assertTrue(html.contains("<h1>标题</h1>"));
        assertTrue(html.contains("<strong>重点</strong>"));
        assertTrue(html.contains("<ul>"));
        assertTrue(html.contains("<table>"));
        assertTrue(html.contains("<th>A</th>"));
        assertTrue(html.contains("<td>1</td>"));
        String standalone = RichTextMarkup.toStandaloneHtml("我的文档", markup);
        assertTrue(standalone.startsWith("<!doctype html>"));
        assertTrue(standalone.contains("<title>我的文档</title>"));
        assertTrue(standalone.contains("Noto Sans SC"));
        String plain = RichTextMarkup.toPlainText(markup);
        assertTrue(plain.contains("标题"));
        assertTrue(plain.contains("• 列表项"));
        assertTrue(plain.contains("A | B"));
    }

    @Test
    public void richTextMarkupSplitsTitleAndEstimatesPages() {
        String[] parts = RichTextMarkup.splitTitleAndBody("# 我的标题\n\n第一段\n第二段");
        assertEquals("我的标题", parts[0]);
        assertEquals("第一段\n第二段", parts[1]);
        String[] single = RichTextMarkup.splitTitleAndBody("只有一段正文");
        assertEquals("", single[0]);
        assertEquals("只有一段正文", single[1]);
        assertTrue(RichTextMarkup.estimatePages("# 标题\n\n短段落") >= 1);
        int shortPages = RichTextMarkup.estimatePages("短段落");
        StringBuilder longText = new StringBuilder();
        for (int i = 0; i < 120; i++) longText.append("这是一段用于估算页数的中文内容，每行约三十六个字。\n\n");
        assertTrue(RichTextMarkup.estimatePages(longText.toString()) > shortPages);
        assertEquals(0, RichTextMarkup.estimatePages(""));
    }

    // ---------------- Office toolkit 1.062 ----------------
    private static String readZipEntry(File file, String name) throws Exception {
        try (ZipFile zip = new ZipFile(file)) {
            ZipEntry entry = zip.getEntry(name);
            assertNotNull("缺少 ZIP 条目: " + name, entry);
            try (InputStream in = zip.getInputStream(entry)) {
                byte[] data = in.readAllBytes();
                return new String(data, StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    public void styledDocxExportsHeadingsTablesAndFooter() throws Exception {
        File dir = Files.createTempDirectory("omni-docx-1062").toFile();
        File docx = new File(dir, "styled.docx");
        String body = "## 一级小节\n\n正文包含 **加粗文字**、*斜体* 与 `行内代码`。\n\n"
                + "- 第一条\n- 第二条\n\n"
                + "| 姓名 | 分数 |\n| --- | --- |\n| 张三 | 95 |\n| 李四 | 88 |\n\n"
                + "> 引用说明\n\n```\nint main() { return 0; }\n```\n\n---\n\n1. 第一步骤";
        OfficeDocumentToolkit.writeDocx(docx, "1.062 测试文档", body);
        String docXml = readZipEntry(docx, "word/document.xml");
        assertTrue(docXml.contains("w:val=\"Title\""));
        assertTrue(docXml.contains("w:val=\"Heading2\""));
        assertTrue(docXml.contains("<w:b/>"));
        assertTrue(docXml.contains("<w:i/>"));
        assertTrue(docXml.contains("<w:tbl>"));
        assertTrue(docXml.contains("DDEBE8"));
        assertTrue(docXml.contains("<w:footerReference"));
        assertTrue(docXml.contains("w:val=\"Quote\""));
        assertTrue(docXml.contains("w:val=\"Code\""));
        String styles = readZipEntry(docx, "word/styles.xml");
        assertTrue(styles.contains("w:styleId=\"Title\""));
        assertTrue(styles.contains("w:styleId=\"Heading1\""));
        assertTrue(styles.contains("w:styleId=\"TableGrid\""));
        assertTrue(styles.contains("Noto Sans SC"));
        String footer = readZipEntry(docx, "word/footer1.xml");
        assertTrue(footer.contains("PAGE"));
        String settings = readZipEntry(docx, "word/settings.xml");
        assertTrue(settings.contains("updateFields"));
        String extracted = OfficeDocumentToolkit.extractDocx(docx);
        assertTrue(extracted.contains("1.062 测试文档"));
        assertTrue(extracted.contains("加粗文字"));
        assertTrue(extracted.contains("张三"));
        assertTrue(extracted.contains("95"));
        assertTrue(extracted.contains("第一步骤"));
    }

    @Test
    public void styledXlsxComputesFormulasAndStyles() throws Exception {
        File dir = Files.createTempDirectory("omni-xlsx-1062").toFile();
        File xlsx = new File(dir, "styled.xlsx");
        String content = "姓名\t分数\t等级\n"
                + "张三\t95\t=IF(B2>=90,\"A\",\"B\")\n"
                + "李四\t88\t=IF(B3>=90,\"A\",\"B\")\n"
                + "合计\t=SUM(B2:B3)\t=AVERAGE(B2:B3)";
        OfficeDocumentToolkit.writeXlsx(xlsx, content);
        String sheet = readZipEntry(xlsx, "xl/worksheets/sheet1.xml");
        assertTrue(sheet.contains("state=\"frozen\""));
        assertTrue(sheet.contains("<f>IF(B2&gt;=90,&quot;A&quot;,&quot;B&quot;)</f>"));
        assertTrue(sheet.contains("<f>SUM(B2:B3)</f>"));
        assertTrue(sheet.contains("<v>183</v>"));
        assertTrue(sheet.contains("<v>91.5</v>"));
        assertTrue(sheet.contains("<autoFilter"));
        String styles = readZipEntry(xlsx, "xl/styles.xml");
        assertTrue(styles.contains("FFDDEBE8"));
        String extracted = OfficeDocumentToolkit.extractXlsx(xlsx);
        assertTrue(extracted.contains("张三\t95\tA"));
        assertTrue(extracted.contains("李四\t88\tB"));
        assertTrue(extracted.contains("合计\t183\t91.5"));
    }

    @Test
    public void xlsxHandlesMarkdownTableAndFormulaReferences() throws Exception {
        File dir = Files.createTempDirectory("omni-xlsx-md").toFile();
        File xlsx = new File(dir, "table.xlsx");
        String content = "| 商品 | 数量 | 金额 |\n| --- | --- | --- |\n"
                + "| 苹果 | 3 | =B2*2.5 |\n| 香蕉 | 5 | =B3*2 |\n"
                + "| 合计 | =SUM(B2:B3) | =SUM(C2:C3) |";
        OfficeDocumentToolkit.writeXlsx(xlsx, content);
        String extracted = OfficeDocumentToolkit.extractXlsx(xlsx);
        assertTrue(extracted.contains("商品\t数量\t金额"));
        assertTrue(extracted.contains("苹果\t3\t7.5"));
        assertTrue(extracted.contains("香蕉\t5\t10"));
        assertTrue(extracted.contains("合计\t8\t17.5"));
    }

    @Test
    public void csvReadWriteRoundTripWithQuotes() throws Exception {
        File dir = Files.createTempDirectory("omni-csv-1062").toFile();
        File csv = new File(dir, "data.csv");
        String content = "姓名,备注,分数\n张三,\"喜欢,逗号\",95\n李四,\"他说\"\"你好\"\"\",88";
        OfficeDocumentToolkit.writeCsv(csv, content);
        String raw = OfficeDocumentToolkit.readUtf8(csv);
        assertTrue(raw.contains("\"喜欢,逗号\""));
        assertTrue(raw.contains("\"他说\"\"你好\"\"\""));
        String extracted = OfficeDocumentToolkit.extractCsv(csv);
        assertTrue(extracted.contains("张三\t喜欢,逗号\t95"));
        assertTrue(extracted.contains("李四\t他说\"你好\"\t88"));
        List<List<String>> rows = OfficeDocumentToolkit.splitTableRows(content);
        assertEquals(3, rows.size());
        assertEquals(3, rows.get(1).size());
        assertEquals("喜欢,逗号", rows.get(1).get(1));
    }

    @Test
    public void markdownDocxAndPlainTextRemainCompatible() throws Exception {
        File dir = Files.createTempDirectory("omni-compat-1062").toFile();
        File docx = new File(dir, "plain.docx");
        OfficeDocumentToolkit.writeDocx(docx, "简单标题", "第一段\n\n第二段");
        String text = OfficeDocumentToolkit.extractText(docx);
        assertTrue(text.contains("第一段"));
        assertTrue(text.contains("第二段"));
        File txt = new File(dir, "out.txt");
        OfficeDocumentToolkit.writeText(txt, "纯文本");
        assertEquals("纯文本", OfficeDocumentToolkit.readUtf8(txt));
        assertEquals("", OfficeDocumentToolkit.escapeXml(null));
        assertTrue(OfficeDocumentToolkit.escapeXml("<&>").contains("&lt;"));
    }
}
