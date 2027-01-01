package com.douyin.extractor;

import org.junit.Test;

import java.io.File;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class ToolCatalogTest {

    @Test
    public void catalogHasElevenUniqueTools() {
        assertEquals(11, ToolCatalog.ALL.length);
        Set<Integer> ids = new HashSet<>();
        Set<String> glyphs = new HashSet<>();
        for (ToolCatalog.Spec spec : ToolCatalog.ALL) {
            assertTrue(ids.add(spec.id));
            assertTrue(glyphs.add(spec.glyph));
            assertTrue(spec.titleRes != 0);
            assertTrue(spec.subtitleRes != 0);
        }
        assertEquals(0, ToolCatalog.indexOf(ToolCatalog.TOOL_IMAGE_PDF));
        assertEquals(7, ToolCatalog.indexOf(ToolCatalog.TOOL_TEXT));
        assertEquals(8, ToolCatalog.indexOf(ToolCatalog.TOOL_PREVIEW));
        assertEquals(8, ToolCatalog.indexOf(ToolCatalog.TOOL_LIBRARY));
        assertEquals(9, ToolCatalog.indexOf(ToolCatalog.TOOL_DOC));
        assertEquals(10, ToolCatalog.indexOf(ToolCatalog.TOOL_BROWSER));
        assertEquals(-1, ToolCatalog.indexOf(99));
    }

    @Test
    public void sanitizeStripsPathCharacters() {
        assertEquals("a_b_c", PdfTools.sanitize("a/b\\c"));
        assertEquals("报告_2026", PdfTools.sanitize(" 报告:2026 "));
        assertEquals("文档", PdfTools.sanitize("///"));
        assertEquals("文档", PdfTools.sanitize(null));
    }

    @Test
    public void baseNameStripsOnlyLastExtension() {
        assertEquals("a.b", PdfTools.baseName(new File("a.b.pdf")));
        assertEquals("noext", PdfTools.baseName(new File("noext")));
        assertEquals(".hidden", PdfTools.baseName(new File(".hidden")));
    }

    @Test
    public void uniqueFileAddsSuffixWhenNameExists() throws Exception {
        File dir = new File(System.getProperty("java.io.tmpdir"), "pdf-tools-test-" + System.nanoTime());
        assertTrue(dir.mkdirs());
        File first = PdfTools.uniqueFile(dir, "合并_1", ".pdf");
        assertNotNull(first);
        assertTrue(first.createNewFile());
        File second = PdfTools.uniqueFile(dir, "合并_1", ".pdf");
        assertEquals("合并_1_2.pdf", second.getName());
        assertTrue(second.createNewFile());
        File third = PdfTools.uniqueFile(dir, "合并_1", ".pdf");
        assertEquals("合并_1_3.pdf", third.getName());
        first.delete();
        second.delete();
        dir.delete();
    }
}
