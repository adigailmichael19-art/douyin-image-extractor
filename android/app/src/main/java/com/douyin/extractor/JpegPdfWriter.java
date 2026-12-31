package com.douyin.extractor;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Minimal PDF 1.4 writer that embeds one JPEG image per page (DCTDecode).
 * Used by the compress tool so the output really gets smaller: pages are
 * re-encoded as JPEG at a lower resolution and quality instead of stored
 * losslessly. Pure Java so the byte layout is covered by JVM unit tests.
 */
final class JpegPdfWriter {

    static final class PageImage {
        final int pageWidth;
        final int pageHeight;
        final int pixelWidth;
        final int pixelHeight;
        final byte[] jpeg;

        PageImage(int pageWidth, int pageHeight, int pixelWidth, int pixelHeight, byte[] jpeg) {
            this.pageWidth = Math.max(1, pageWidth);
            this.pageHeight = Math.max(1, pageHeight);
            this.pixelWidth = Math.max(1, pixelWidth);
            this.pixelHeight = Math.max(1, pixelHeight);
            this.jpeg = jpeg;
        }
    }

    private JpegPdfWriter() {
    }

    static byte[] write(List<PageImage> pages) throws IOException {
        if (pages == null || pages.isEmpty()) {
            throw new IOException("没有可写入的页面");
        }
        int count = pages.size();
        List<byte[]> objects = new ArrayList<>();
        // 1: catalog
        objects.add(ascii("<< /Type /Catalog /Pages 2 0 R >>"));
        // 2: pages tree
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < count; i++) {
            if (i > 0) {
                kids.append(' ');
            }
            kids.append(3 + i * 3).append(" 0 R");
        }
        objects.add(ascii("<< /Type /Pages /Kids [" + kids + "] /Count " + count + " >>"));

        for (int i = 0; i < count; i++) {
            PageImage page = pages.get(i);
            int pageId = 3 + i * 3;
            int contentId = pageId + 1;
            int imageId = pageId + 2;
            String pageObject = String.format(Locale.US,
                    "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %d %d] "
                            + "/Resources << /XObject << /Im0 %d 0 R >> >> /Contents %d 0 R >>",
                    page.pageWidth, page.pageHeight, imageId, contentId);
            objects.add(ascii(pageObject));

            String content = String.format(Locale.US,
                    "q %d 0 0 %d 0 0 cm /Im0 Do Q\n",
                    page.pageWidth, page.pageHeight);
            byte[] contentBytes = content.getBytes(StandardCharsets.US_ASCII);
            objects.add(streamObject(
                    "<< /Length " + contentBytes.length + " >>", contentBytes));

            if (page.jpeg == null || page.jpeg.length == 0) {
                throw new IOException("图片数据为空");
            }
            String imageDict = String.format(Locale.US,
                    "<< /Type /XObject /Subtype /Image /Width %d /Height %d "
                            + "/ColorSpace /DeviceRGB /BitsPerComponent 8 "
                            + "/Filter /DCTDecode /Length %d >>",
                    page.pixelWidth, page.pixelHeight, page.jpeg.length);
            objects.add(streamObject(imageDict, page.jpeg));
        }

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n".getBytes(StandardCharsets.ISO_8859_1));
        int[] offsets = new int[objects.size() + 1];
        for (int i = 0; i < objects.size(); i++) {
            offsets[i + 1] = out.size();
            out.write((i + 1 + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
            out.write(objects.get(i));
            out.write("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        }
        int xrefOffset = out.size();
        out.write(("xref\n0 " + (objects.size() + 1) + "\n").getBytes(StandardCharsets.US_ASCII));
        out.write("0000000000 65535 f \n".getBytes(StandardCharsets.US_ASCII));
        for (int i = 1; i <= objects.size(); i++) {
            out.write(String.format(Locale.US, "%010d 00000 n \n", offsets[i])
                    .getBytes(StandardCharsets.US_ASCII));
        }
        out.write(("trailer\n<< /Size " + (objects.size() + 1)
                + " /Root 1 0 R >>\nstartxref\n" + xrefOffset + "\n%%EOF\n")
                .getBytes(StandardCharsets.US_ASCII));
        return out.toByteArray();
    }

    private static byte[] ascii(String text) {
        return text.getBytes(StandardCharsets.US_ASCII);
    }

    private static byte[] streamObject(String dict, byte[] data) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream(dict.length() + data.length + 20);
        out.write(ascii(dict + "\nstream\n"));
        out.write(data);
        out.write(ascii("\nendstream"));
        return out.toByteArray();
    }
}
