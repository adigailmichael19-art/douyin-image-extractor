package com.douyin.extractor;

import android.content.Context;

import com.tom_roush.pdfbox.android.PDFBoxResourceLoader;
import com.tom_roush.pdfbox.pdmodel.PDDocument;
import com.tom_roush.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.io.IOException;

/** PDFBox-Android（Apache-2.0）封装：PDF 文本提取，仅在文档工具页按需加载。 */
final class PdfBoxText {
    private static volatile boolean initialised;

    private PdfBoxText() {
    }

    static void init(Context context) {
        if (initialised || context == null) return;
        synchronized (PdfBoxText.class) {
            if (!initialised) {
                PDFBoxResourceLoader.init(context.getApplicationContext());
                initialised = true;
            }
        }
    }

    static String extract(File file) throws IOException {
        if (file == null || !file.exists()) {
            throw new IOException("PDF 文件不存在");
        }
        try (PDDocument document = PDDocument.load(file)) {
            if (document.isEncrypted()) {
                throw new IOException("PDF 已加密，请输入密码或先解除加密");
            }
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }
}
