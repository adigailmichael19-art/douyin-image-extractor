package com.douyin.extractor;

import org.junit.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class JpegPdfWriterTest {

    private static JpegPdfWriter.PageImage page(int w, int h, byte[] jpeg) {
        return new JpegPdfWriter.PageImage(w, h, 100, 140, jpeg);
    }

    @Test
    public void writesValidStructureWithObjectOffsets() throws Exception {
        byte[] jpeg1 = new byte[]{(byte) 0xFF, (byte) 0xD8, 1, 2, 3, (byte) 0xFF, (byte) 0xD9};
        byte[] jpeg2 = new byte[]{(byte) 0xFF, (byte) 0xD8, 4, 5, (byte) 0xFF, (byte) 0xD9};
        byte[] pdf = JpegPdfWriter.write(Arrays.asList(
                page(595, 842, jpeg1), page(842, 595, jpeg2)));
        String head = new String(pdf, 0, Math.min(pdf.length, 900), StandardCharsets.ISO_8859_1);
        assertTrue(head.startsWith("%PDF-1.4"));
        assertTrue(head.contains("/Type /Catalog"));
        assertTrue(head.contains("/Count 2"));
        assertTrue(head.contains("/MediaBox [0 0 595 842]"));
        assertTrue(head.contains("/MediaBox [0 0 842 595]"));
        assertTrue(head.contains("/Filter /DCTDecode"));
        assertTrue(head.contains("/Width 100 /Height 140"));
        String whole = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(whole.contains("xref\n0 9\n"));
        assertTrue(whole.endsWith("%%EOF\n"));

        int xrefPos = Integer.parseInt(whole.substring(whole.lastIndexOf("startxref\n")
                + "startxref\n".length()).split("\n")[0]);
        assertEquals("xref", new String(pdf, xrefPos, 4, StandardCharsets.US_ASCII));
        String xref = new String(pdf, xrefPos, whole.length() - xrefPos, StandardCharsets.ISO_8859_1);
        String[] lines = xref.split("\n");
        // lines[0]=xref, lines[1]="0 8", lines[2]=free entry, lines[3..9]=7 objects
        for (int i = 1; i <= 8; i++) {
            String entry = lines[i + 2];
            int offset = Integer.parseInt(entry.substring(0, 10));
            String expected = i + " 0 obj";
            String actual = new String(pdf, offset, expected.length(), StandardCharsets.US_ASCII);
            assertEquals("对象 " + i + " 偏移应正确", expected, actual);
        }
        // JPEG bytes should be embedded verbatim
        String binary = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(binary.contains(new String(jpeg1, StandardCharsets.ISO_8859_1)));
        assertTrue(binary.contains(new String(jpeg2, StandardCharsets.ISO_8859_1)));
    }

    @Test
    public void writesSinglePagePdfWithExpectedObjectCount() throws Exception {
        byte[] pdf = JpegPdfWriter.write(Collections.singletonList(
                page(200, 300, new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xD9})));
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("/Count 1"));
        assertTrue(text.contains("xref\n0 6\n"));
        assertTrue(text.contains("/Size 6"));
    }

    @Test
    public void rejectsEmptyOrMissingImageData() {
        try {
            JpegPdfWriter.write(new ArrayList<>());
            fail("空页面列表应抛异常");
        } catch (IOException expected) {
            // expected
        }
        try {
            JpegPdfWriter.write(Collections.singletonList(page(100, 100, new byte[0])));
            fail("空图片数据应抛异常");
        } catch (IOException expected) {
            // expected
        }
    }

    @Test
    public void pageDimensionsAreClampedToAtLeastOne() {
        JpegPdfWriter.PageImage p = new JpegPdfWriter.PageImage(0, -5, 0, 0,
                new byte[]{1});
        assertEquals(1, p.pageWidth);
        assertEquals(1, p.pageHeight);
        assertEquals(1, p.pixelWidth);
        assertEquals(1, p.pixelHeight);
    }
}
