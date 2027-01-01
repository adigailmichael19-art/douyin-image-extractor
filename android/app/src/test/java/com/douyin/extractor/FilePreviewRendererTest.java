package com.douyin.extractor;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class FilePreviewRendererTest {

    @Test
    public void detectsSupportedPreviewKinds() {
        assertEquals(FilePreviewRenderer.Kind.PDF, FilePreviewRenderer.kindFor("报告.pdf"));
        assertEquals(FilePreviewRenderer.Kind.IMAGE, FilePreviewRenderer.kindFor("图.JPG"));
        assertEquals(FilePreviewRenderer.Kind.HTML, FilePreviewRenderer.kindFor("page.htm"));
        assertEquals(FilePreviewRenderer.Kind.MARKDOWN, FilePreviewRenderer.kindFor("a.md"));
        assertEquals(FilePreviewRenderer.Kind.TEXT, FilePreviewRenderer.kindFor("notes.TXT"));
        assertEquals(FilePreviewRenderer.Kind.OFFICE_WORD, FilePreviewRenderer.kindFor("方案.docx"));
        assertEquals(FilePreviewRenderer.Kind.OFFICE_SHEET, FilePreviewRenderer.kindFor("成绩.xlsx"));
        assertEquals(FilePreviewRenderer.Kind.OFFICE_SLIDES, FilePreviewRenderer.kindFor("演示.pptx"));
        assertEquals(FilePreviewRenderer.Kind.TABLE, FilePreviewRenderer.kindFor("表格.CSV"));
        assertEquals(FilePreviewRenderer.Kind.UNKNOWN, FilePreviewRenderer.kindFor("archive.zip"));
        assertTrue(FilePreviewRenderer.isSupported("x.pdf"));
        assertFalse(FilePreviewRenderer.isSupported("x.zip"));
        assertEquals("Omni 文档", FilePreviewRenderer.baseName(null));
        assertEquals("a.b", FilePreviewRenderer.baseName("/tmp/a.b.pdf"));
    }

    @Test
    public void buildsEscapedPlainTextPreviewWithoutScript() {
        String html = FilePreviewRenderer.buildHtml("a.txt", FilePreviewRenderer.Kind.TEXT,
                "<script>alert(1)</script> & 你好");
        assertTrue(html.contains("&lt;script&gt;alert(1)&lt;/script&gt; &amp; 你好"));
        assertFalse(html.contains("<script>alert(1)</script>"));
        assertTrue(html.contains("Noto Sans SC"));
        assertTrue(html.contains("width=device-width"));
    }

    @Test
    public void buildsMarkdownPreviewThroughRichTextMarkup() {
        String html = FilePreviewRenderer.buildHtml("说明.md", FilePreviewRenderer.Kind.MARKDOWN,
                "# 标题\n\n**重点**");
        assertTrue(html.contains("<h1") && html.contains("标题"));
        assertTrue(html.contains("<strong>") || html.contains("font-weight"));
        assertTrue(html.contains("重点"));
    }

    @Test
    public void buildsCsvAndTsvTablesWithCaps() {
        String csv = "姓名,分数\n张三,95\n\"李,四\",88";
        String html = FilePreviewRenderer.buildHtml("成绩.csv", FilePreviewRenderer.Kind.TABLE, csv);
        assertTrue(html.contains("<table>"));
        assertTrue(html.contains("<th>姓名</th>"));
        assertTrue(html.contains("<td>张三</td>"));
        assertTrue(html.contains("<td>李,四</td>"));
        assertTrue(html.contains("共 3 行"));

        String tsv = "A\tB\n1\t2";
        String sheet = FilePreviewRenderer.buildHtml("sheet.xlsx", FilePreviewRenderer.Kind.OFFICE_SHEET, tsv);
        assertTrue(sheet.contains("<th>A</th>") && sheet.contains("<th>B</th>"));
        assertTrue(sheet.contains("<td>1</td>") && sheet.contains("<td>2</td>"));

        StringBuilder many = new StringBuilder("H\n");
        for (int i = 0; i < FilePreviewRenderer.MAX_TABLE_ROWS + 20; i++) many.append("r").append(i).append('\n');
        String capped = FilePreviewRenderer.buildHtml("big.csv", FilePreviewRenderer.Kind.TABLE, many.toString());
        assertTrue(capped.contains("仅预览前 " + FilePreviewRenderer.MAX_TABLE_ROWS + " 行"));
    }

    @Test
    public void htmlPreviewIsKeptAsIsForWebView() {
        String raw = "<!DOCTYPE html><html><body><h1>hi</h1></body></html>";
        assertEquals(raw, FilePreviewRenderer.buildHtml("p.html", FilePreviewRenderer.Kind.HTML, raw));
    }
}
