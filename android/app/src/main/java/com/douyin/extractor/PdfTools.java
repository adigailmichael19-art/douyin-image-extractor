package com.douyin.extractor;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.graphics.pdf.PdfRenderer;
import android.os.ParcelFileDescriptor;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Document processing built on the Android framework PDF classes
 * ({@link PdfRenderer} / {@link PdfDocument}), so the app keeps zero
 * third-party dependencies. Pages are re-rendered at print-friendly resolution
 * and assembled into new PDFs; the source file is never modified in place.
 */
final class PdfTools {

    interface Progress {
        void onProgress(int current, int total);
    }

    static final int TEXT_DIAGONAL = 0;
    static final int TEXT_FOOTER = 1;

    private static final float MERGE_SCALE = 1.8f;
    private static final int MERGE_MAX_DIM = 1800;
    private static final float COMPRESS_SCALE = 1.35f;
    private static final int COMPRESS_MAX_DIM = 1200;
    private static final int COMPRESS_JPEG_QUALITY = 55;
    private static final float IMAGE_EXPORT_SCALE = 2.0f;
    private static final int IMAGE_EXPORT_MAX_DIM = 2000;

    private PdfTools() {
    }

    private static final class Rendered {
        final Bitmap bitmap;
        final int pageWidth;
        final int pageHeight;

        Rendered(Bitmap bitmap, int pageWidth, int pageHeight) {
            this.bitmap = bitmap;
            this.pageWidth = pageWidth;
            this.pageHeight = pageHeight;
        }
    }

    static int pageCount(File pdf) throws IOException {
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                pdf, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            return renderer.getPageCount();
        }
    }

    static File merge(List<File> inputs, File output, Progress callback) throws Exception {
        if (inputs == null || inputs.size() < 2) {
            throw new Exception("至少需要 2 个 PDF 文件");
        }
        int total = 0;
        for (File input : inputs) {
            total += pageCount(input);
        }
        File part = partFile(output);
        PdfDocument document = new PdfDocument();
        int current = 0;
        try {
            for (File input : inputs) {
                try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                        input, ParcelFileDescriptor.MODE_READ_ONLY);
                     PdfRenderer renderer = new PdfRenderer(pfd)) {
                    for (int i = 0; i < renderer.getPageCount(); i++) {
                        Rendered page = renderPage(renderer, i, MERGE_SCALE, MERGE_MAX_DIM);
                        try {
                            appendPage(document, page.bitmap, page.pageWidth, page.pageHeight,
                                    current + 1);
                        } finally {
                            recycle(page.bitmap);
                        }
                        current++;
                        if (callback != null) {
                            callback.onProgress(current, total);
                        }
                    }
                }
            }
            writeDocument(document, part, output);
            return output;
        } finally {
            document.close();
            if (part.exists()) {
                part.delete();
            }
        }
    }

    static File copyPages(File source, File output, List<Integer> pageIndices,
                          List<Integer> rotations, Progress callback) throws Exception {
        if (pageIndices == null || pageIndices.isEmpty()) {
            throw new Exception("没有选择任何页面");
        }
        File part = partFile(output);
        PdfDocument document = new PdfDocument();
        int total = pageIndices.size();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            for (int position = 0; position < pageIndices.size(); position++) {
                int index = pageIndices.get(position);
                if (index < 0 || index >= renderer.getPageCount()) {
                    throw new Exception("页码超出范围");
                }
                int rotation = rotations != null && position < rotations.size()
                        ? ((rotations.get(position) % 4) + 4) % 4 : 0;
                Rendered page = renderPage(renderer, index, MERGE_SCALE, MERGE_MAX_DIM);
                Bitmap content = page.bitmap;
                try {
                    if (rotation != 0) {
                        content = rotateBitmap(content, rotation * 90);
                    }
                    int pageWidth = rotation % 2 == 1 ? page.pageHeight : page.pageWidth;
                    int pageHeight = rotation % 2 == 1 ? page.pageWidth : page.pageHeight;
                    appendPage(document, content, pageWidth, pageHeight, position + 1);
                } finally {
                    recycle(content);
                    if (content != page.bitmap) {
                        recycle(page.bitmap);
                    }
                }
                if (callback != null) {
                    callback.onProgress(position + 1, total);
                }
            }
            writeDocument(document, part, output);
            return output;
        } finally {
            document.close();
            if (part.exists()) {
                part.delete();
            }
        }
    }

    static File extractPages(File source, File output, List<Integer> pages,
                             Progress callback) throws Exception {
        return copyPages(source, output, pages, null, callback);
    }

    static File saveEdited(File source, File output, List<PdfPagePlan.Item> items,
                           Progress callback) throws Exception {
        if (items == null || items.isEmpty()) {
            throw new Exception("至少保留一页");
        }
        List<Integer> indices = new ArrayList<>();
        List<Integer> rotations = new ArrayList<>();
        for (PdfPagePlan.Item item : items) {
            indices.add(item.pageIndex);
            rotations.add(item.rotation);
        }
        return copyPages(source, output, indices, rotations, callback);
    }

    static List<File> splitEachPage(File source, File outDir, String baseName,
                                    Progress callback) throws Exception {
        int count = pageCount(source);
        List<File> outputs = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            List<Integer> one = new ArrayList<>();
            one.add(i);
            File out = uniqueFile(outDir, baseName + "_第" + (i + 1) + "页", ".pdf");
            copyPages(source, out, one, null, null);
            outputs.add(out);
            if (callback != null) {
                callback.onProgress(i + 1, count);
            }
        }
        return outputs;
    }

    static File addText(File source, File output, String text, int mode,
                        Progress callback) throws Exception {
        String line = text == null ? "" : text.trim().replace('\n', ' ');
        if (line.isEmpty()) {
            throw new Exception("请输入要添加的文字");
        }
        File part = partFile(output);
        PdfDocument document = new PdfDocument();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            int total = renderer.getPageCount();
            for (int i = 0; i < total; i++) {
                Rendered page = renderPage(renderer, i, MERGE_SCALE, MERGE_MAX_DIM);
                try {
                    drawOverlayText(page.bitmap, line, mode);
                    appendPage(document, page.bitmap, page.pageWidth, page.pageHeight, i + 1);
                } finally {
                    recycle(page.bitmap);
                }
                if (callback != null) {
                    callback.onProgress(i + 1, total);
                }
            }
            writeDocument(document, part, output);
            return output;
        } finally {
            document.close();
            if (part.exists()) {
                part.delete();
            }
        }
    }

    static File compress(File source, File output, Progress callback) throws Exception {
        List<JpegPdfWriter.PageImage> pages = new ArrayList<>();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            int total = renderer.getPageCount();
            for (int i = 0; i < total; i++) {
                Rendered page = renderPage(renderer, i, COMPRESS_SCALE, COMPRESS_MAX_DIM);
                Bitmap flat = flattenWhite(page.bitmap);
                try {
                    ByteArrayOutputStream jpeg = new ByteArrayOutputStream();
                    if (!flat.compress(Bitmap.CompressFormat.JPEG, COMPRESS_JPEG_QUALITY, jpeg)) {
                        throw new IOException("JPEG 编码失败");
                    }
                    pages.add(new JpegPdfWriter.PageImage(page.pageWidth, page.pageHeight,
                            flat.getWidth(), flat.getHeight(), jpeg.toByteArray()));
                } finally {
                    if (flat != page.bitmap) {
                        recycle(flat);
                    }
                    recycle(page.bitmap);
                }
                if (callback != null) {
                    callback.onProgress(i + 1, total);
                }
            }
        }
        byte[] pdf = JpegPdfWriter.write(pages);
        File part = partFile(output);
        try (FileOutputStream out = new FileOutputStream(part)) {
            out.write(pdf);
        }
        replaceFile(part, output);
        return output;
    }

    static List<File> exportImages(File source, File outDir, Progress callback)
            throws Exception {
        if (outDir != null && !outDir.exists() && !outDir.mkdirs()) {
            throw new IOException("无法创建导出目录");
        }
        List<File> outputs = new ArrayList<>();
        try (ParcelFileDescriptor pfd = ParcelFileDescriptor.open(
                source, ParcelFileDescriptor.MODE_READ_ONLY);
             PdfRenderer renderer = new PdfRenderer(pfd)) {
            int total = renderer.getPageCount();
            for (int i = 0; i < total; i++) {
                Rendered page = renderPage(renderer, i, IMAGE_EXPORT_SCALE, IMAGE_EXPORT_MAX_DIM);
                try {
                    File out = new File(outDir, "第" + (i + 1) + "页.jpg");
                    try (FileOutputStream stream = new FileOutputStream(out)) {
                        if (!page.bitmap.compress(Bitmap.CompressFormat.JPEG, 88, stream)) {
                            throw new IOException("图片写入失败");
                        }
                    }
                    outputs.add(out);
                } finally {
                    recycle(page.bitmap);
                }
                if (callback != null) {
                    callback.onProgress(i + 1, total);
                }
            }
        }
        return outputs;
    }

    private static Rendered renderPage(PdfRenderer renderer, int index,
                                       float desiredScale, int maxDim) throws IOException {
        PdfRenderer.Page page = renderer.openPage(index);
        try {
            int pw = Math.max(1, page.getWidth());
            int ph = Math.max(1, page.getHeight());
            float scale = desiredScale;
            float limit = Math.min(maxDim / (float) pw, maxDim / (float) ph);
            if (scale > limit) {
                scale = limit;
            }
            int bw = Math.max(1, Math.round(pw * scale));
            int bh = Math.max(1, Math.round(ph * scale));
            Bitmap bitmap = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            bitmap.eraseColor(Color.WHITE);
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
            return new Rendered(bitmap, pw, ph);
        } finally {
            page.close();
        }
    }

    private static void appendPage(PdfDocument document, Bitmap bitmap, int pageWidth,
                                   int pageHeight, int pageNumber) {
        PdfDocument.PageInfo info = new PdfDocument.PageInfo.Builder(
                Math.max(1, pageWidth), Math.max(1, pageHeight), pageNumber).create();
        PdfDocument.Page page = document.startPage(info);
        Canvas canvas = page.getCanvas();
        canvas.drawColor(Color.WHITE);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        canvas.drawBitmap(bitmap, null,
                new RectF(0, 0, info.getPageWidth(), info.getPageHeight()), paint);
        document.finishPage(page);
    }

    private static void drawOverlayText(Bitmap bitmap, String text, int mode) {
        Canvas canvas = new Canvas(bitmap);
        Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        paint.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        paint.setTextAlign(Paint.Align.CENTER);
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (mode == TEXT_FOOTER) {
            float size = Math.max(18f, Math.min(width, height) * 0.038f);
            paint.setTextSize(size);
            float maxWidth = width * 0.86f;
            float measured = paint.measureText(text);
            if (measured > maxWidth && measured > 0) {
                paint.setTextSize(size * maxWidth / measured);
            }
            paint.setColor(0xAA000000);
            float baseline = height - Math.max(24f, height * 0.035f);
            canvas.drawText(text, width / 2f, baseline, paint);
        } else {
            float size = Math.min(width, height) * 0.10f;
            paint.setTextSize(size);
            float maxWidth = (float) Math.hypot(width, height) * 0.86f;
            float measured = paint.measureText(text);
            if (measured > maxWidth && measured > 0) {
                paint.setTextSize(size * maxWidth / measured);
            }
            paint.setColor(0x55000000);
            canvas.save();
            canvas.rotate(-30f, width / 2f, height / 2f);
            Paint.FontMetrics metrics = paint.getFontMetrics();
            float baseline = height / 2f - (metrics.ascent + metrics.descent) / 2f;
            canvas.drawText(text, width / 2f, baseline, paint);
            canvas.restore();
        }
    }

    private static Bitmap flattenWhite(Bitmap source) {
        if (source.getConfig() == Bitmap.Config.ARGB_8888) {
            return source;
        }
        Bitmap converted = source.copy(Bitmap.Config.ARGB_8888, false);
        return converted == null ? source : converted;
    }

    private static Bitmap rotateBitmap(Bitmap source, int degreesClockwise) {
        Matrix matrix = new Matrix();
        matrix.postRotate(degreesClockwise);
        Bitmap rotated = Bitmap.createBitmap(source, 0, 0,
                source.getWidth(), source.getHeight(), matrix, true);
        if (rotated != source) {
            source.recycle();
        }
        return rotated;
    }

    private static void writeDocument(PdfDocument document, File part, File output)
            throws IOException {
        if (output.getParentFile() != null && !output.getParentFile().exists()) {
            output.getParentFile().mkdirs();
        }
        try (FileOutputStream stream = new FileOutputStream(part)) {
            document.writeTo(stream);
        }
        replaceFile(part, output);
    }

    private static void replaceFile(File part, File output) throws IOException {
        if (output.exists() && !output.delete()) {
            throw new IOException("无法覆盖旧文件");
        }
        if (!part.renameTo(output)) {
            throw new IOException("写入文件失败");
        }
    }

    private static File partFile(File output) {
        File parent = output.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        return new File(parent, output.getName() + ".part");
    }

    private static void recycle(Bitmap bitmap) {
        if (bitmap != null && !bitmap.isRecycled()) {
            bitmap.recycle();
        }
    }

    static File uniqueFile(File dir, String baseName, String extension) {
        if (dir == null) {
            return null;
        }
        if (!dir.exists()) {
            dir.mkdirs();
        }
        String safe = sanitize(baseName);
        File candidate = new File(dir, safe + extension);
        int suffix = 2;
        while (candidate.exists()) {
            candidate = new File(dir, safe + "_" + suffix + extension);
            suffix++;
        }
        return candidate;
    }

    static String baseName(File file) {
        String name = file == null ? "" : file.getName();
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    static String sanitize(String name) {
        String value = name == null ? "" : name.trim();
        value = value.replaceAll("[\\\\/:*?\"<>|\\r\\n]+", "_");
        value = value.replaceAll("^_+|_+$", "");
        return value.isEmpty() ? "文档" : value;
    }
}
