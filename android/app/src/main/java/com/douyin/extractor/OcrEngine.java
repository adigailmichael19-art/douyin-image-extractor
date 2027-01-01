package com.douyin.extractor;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.pdf.PdfRenderer;
import android.media.ExifInterface;
import android.os.ParcelFileDescriptor;

import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Locale;

/**
 * 1.062 离线 OCR 引擎：基于 Tesseract4Android（Apache-2.0）与 tessdata_best 中英文模型（Apache-2.0）。
 * 能力：EXIF 方向校正与尺寸适配、低对比/暗底自动增强、中文断行与字间空格后处理、
 * 置信度评估、图片批量识别与扫描件 PDF 逐页 OCR；仅在本地处理，不上传图片或文档。
 */
final class OcrEngine {
    static final String LANGUAGES = "chi_sim+eng";
    /** 语言数据版本标记：模型从 tessdata_fast 升级到 tessdata_best 后用于触发重新解压。 */
    static final String DATA_REVISION = "tessdata_best_2027_01_v1";
    private static final String[] DATA_FILES = {"chi_sim.traineddata", "eng.traineddata"};
    private static final long MIN_CHI_BYTES = 10_000_000L;
    private static final long MIN_ENG_BYTES = 12_000_000L;
    private static final int MAX_IMAGE_DIMENSION = 2600;
    private static final String[] IMAGE_EXTENSIONS = {
            "jpg", "jpeg", "png", "webp", "bmp", "tif", "tiff"
    };
    private static final Object DATA_LOCK = new Object();

    private OcrEngine() {
    }

    static final class OcrOptions {
        boolean autoEnhance = true;
        String languages = LANGUAGES;
        int pageSegMode = TessBaseAPI.PageSegMode.PSM_AUTO;
        int maxDimension = MAX_IMAGE_DIMENSION;
    }

    static final class OcrResult {
        String text = "";
        float confidence;
        boolean enhanced;
        int passes;
        int width;
        int height;
        long elapsedMs;
    }

    interface ProgressListener {
        void onProgress(int current, int total);
    }

    static boolean isImageExtension(String extension) {
        if (extension == null) return false;
        String ext = extension.toLowerCase(Locale.ROOT);
        for (String item : IMAGE_EXTENSIONS) {
            if (item.equals(ext)) return true;
        }
        return false;
    }

    /** 兼容旧调用：返回自动增强 + 多遍择优后的识别文本。 */
    static String recognize(Context context, File imageFile) throws IOException {
        return recognizeDetailed(context, imageFile, new OcrOptions()).text;
    }

    /**
     * 详细识别：读取图片（EXIF 旋转 + 缩放）→ 像素质量分析 → 原始/增强双版本按需识别并择优 →
     * 置信度与耗时回传。必须在后台线程调用（TessBaseAPI 非线程安全，每次识别独立实例）。
     */
    static OcrResult recognizeDetailed(Context context, File imageFile, OcrOptions options)
            throws IOException {
        long start = System.currentTimeMillis();
        if (context == null) throw new IOException("OCR 上下文为空");
        if (imageFile == null || !imageFile.isFile() || imageFile.length() == 0) {
            throw new IOException("图片文件不存在或为空");
        }
        if (options == null) options = new OcrOptions();
        Bitmap bitmap = loadBitmapForOcr(imageFile, options.maxDimension);
        if (bitmap == null) {
            throw new IOException("无法解码图片，请确认文件是有效的 JPG/PNG/WebP/BMP 图片");
        }
        File dataRoot = prepareLanguageData(context);
        OcrResult result = new OcrResult();
        result.width = bitmap.getWidth();
        result.height = bitmap.getHeight();
        TessBaseAPI tess = new TessBaseAPI();
        try {
            if (!tess.init(dataRoot.getAbsolutePath(), options.languages)) {
                throw new IOException("OCR 引擎初始化失败，请检查语言数据是否完整");
            }
            try {
                tess.setVariable("user_defined_dpi", "300");
            } catch (Throwable ignored) {
                // 个别 Tesseract 构建不暴露 DPI 变量，不影响识别。
            }
            tess.setPageSegMode(options.pageSegMode);
            int[] pixels = pixelsOf(bitmap);
            OcrPreprocessor.Analysis analysis = OcrPreprocessor.analyze(pixels);
            boolean useEnhancedFirst = options.autoEnhance && analysis.needsEnhancement();
            PassResult first = runPass(tess, useEnhancedFirst ? enhancedBitmap(pixels, bitmap) : bitmap,
                    useEnhancedFirst, options.pageSegMode);
            PassResult best = first;
            boolean lowQuality = first.confidence < 68f || nonSpaceCount(first.text) < 8;
            if (options.autoEnhance && lowQuality) {
                Bitmap alternate = useEnhancedFirst ? bitmap : enhancedBitmap(pixels, bitmap);
                PassResult second = runPass(tess, alternate, !useEnhancedFirst, options.pageSegMode);
                if (score(second) > score(best)) best = second;
                result.passes = 2;
            } else {
                result.passes = 1;
            }
            result.text = best.text;
            result.confidence = best.confidence;
            result.enhanced = best.enhanced;
            result.elapsedMs = System.currentTimeMillis() - start;
            return result;
        } catch (IOException e) {
            throw e;
        } catch (Throwable e) {
            String detail = e.getMessage() == null ? "" : "：" + e.getMessage();
            throw new IOException("OCR 识别失败（" + e.getClass().getSimpleName() + "）" + detail);
        } finally {
            try {
                tess.recycle();
            } catch (Throwable ignored) {
                // Native 资源释放失败不影响已识别文本。
            }
            if (!bitmap.isRecycled()) bitmap.recycle();
        }
    }

    private static final class PassResult {
        String text;
        float confidence;
        boolean enhanced;
    }

    private static PassResult runPass(TessBaseAPI tess, Bitmap bitmap, boolean enhanced, int pageSegMode) {
        PassResult pass = new PassResult();
        tess.setPageSegMode(pageSegMode);
        tess.setImage(bitmap);
        String raw = tess.getUTF8Text();
        pass.confidence = Math.max(0f, Math.min(100f, tess.meanConfidence()));
        pass.enhanced = enhanced;
        pass.text = OcrPreprocessor.normalizeOcrText(raw == null ? "" : raw);
        return pass;
    }

    private static double score(PassResult result) {
        int chars = nonSpaceCount(result.text);
        return chars * (0.45 + result.confidence / 100.0);
    }

    private static int nonSpaceCount(String value) {
        if (value == null) return 0;
        int count = 0;
        for (int i = 0; i < value.length(); i++) {
            if (!Character.isWhitespace(value.charAt(i))) count++;
        }
        return count;
    }

    private static Bitmap enhancedBitmap(int[] pixels, Bitmap source) {
        int width = source.getWidth();
        int height = source.getHeight();
        int[] enhanced = OcrPreprocessor.enhance(pixels, width, height);
        Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        bitmap.setPixels(enhanced, 0, width, 0, 0, width, height);
        return bitmap;
    }

    private static int[] pixelsOf(Bitmap bitmap) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        int[] pixels = new int[width * height];
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height);
        return pixels;
    }

    /** 解码并按最大边缩放、按 EXIF 校正方向。 */
    static Bitmap loadBitmapForOcr(File imageFile, int maxDimension) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(imageFile.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
        int sample = 1;
        int maxSide = Math.max(bounds.outWidth, bounds.outHeight);
        int limit = Math.max(800, maxDimension);
        while (maxSide / sample > limit * 2) sample *= 2;
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap decoded = BitmapFactory.decodeFile(imageFile.getAbsolutePath(), opts);
        if (decoded == null) return null;
        int width = decoded.getWidth();
        int height = decoded.getHeight();
        if (Math.max(width, height) > limit) {
            float scale = (float) limit / Math.max(width, height);
            int targetW = Math.max(1, Math.round(width * scale));
            int targetH = Math.max(1, Math.round(height * scale));
            Bitmap scaled = Bitmap.createScaledBitmap(decoded, targetW, targetH, true);
            if (scaled != decoded) decoded.recycle();
            decoded = scaled;
            width = targetW;
            height = targetH;
        }
        int orientation = ExifInterface.ORIENTATION_NORMAL;
        try {
            ExifInterface exif = new ExifInterface(imageFile.getAbsolutePath());
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,
                    ExifInterface.ORIENTATION_NORMAL);
        } catch (Throwable ignored) {
            // 无 EXIF 或格式不支持时按正常方向处理。
        }
        Matrix matrix = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_ROTATE_90:
                matrix.postRotate(90);
                break;
            case ExifInterface.ORIENTATION_ROTATE_180:
                matrix.postRotate(180);
                break;
            case ExifInterface.ORIENTATION_ROTATE_270:
                matrix.postRotate(270);
                break;
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL:
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL:
                matrix.postScale(1, -1);
                break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                matrix.postRotate(90);
                matrix.postScale(-1, 1);
                break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                matrix.postRotate(270);
                matrix.postScale(-1, 1);
                break;
            default:
                break;
        }
        if (!matrix.isIdentity()) {
            Bitmap rotated = Bitmap.createBitmap(decoded, 0, 0, width, height, matrix, true);
            if (rotated != decoded) decoded.recycle();
            decoded = rotated;
        }
        return decoded;
    }

    /**
     * 扫描件 PDF 逐页 OCR（最多 maxPages 页，单页渲染最长边约 2200px）：
     * 复用同一个 Tesseract 实例避免逐页重复加载语言模型；逐页回调进度。
     */
    static String recognizePdf(Context context, File pdfFile, int maxPages, ProgressListener listener)
            throws IOException {
        if (context == null) throw new IOException("OCR 上下文为空");
        if (pdfFile == null || !pdfFile.isFile() || pdfFile.length() == 0) {
            throw new IOException("PDF 文件不存在或为空");
        }
        File dataRoot = prepareLanguageData(context);
        ParcelFileDescriptor descriptor = null;
        PdfRenderer renderer = null;
        TessBaseAPI tess = new TessBaseAPI();
        boolean tessReady = false;
        try {
            descriptor = ParcelFileDescriptor.open(pdfFile, ParcelFileDescriptor.MODE_READ_ONLY);
            renderer = new PdfRenderer(descriptor);
            int total = renderer.getPageCount();
            int limit = Math.min(total, Math.max(1, maxPages));
            if (!tess.init(dataRoot.getAbsolutePath(), LANGUAGES)) {
                throw new IOException("OCR 引擎初始化失败，请检查语言数据是否完整");
            }
            tessReady = true;
            try {
                tess.setVariable("user_defined_dpi", "300");
            } catch (Throwable ignored) {
                // 可选变量。
            }
            tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            StringBuilder out = new StringBuilder();
            for (int index = 0; index < limit; index++) {
                if (listener != null) listener.onProgress(index + 1, limit);
                try (PdfRenderer.Page page = renderer.openPage(index)) {
                    float scale = 2200f / Math.max(page.getWidth(), page.getHeight());
                    scale = Math.max(1f, Math.min(3f, scale));
                    int width = Math.max(1, Math.round(page.getWidth() * scale));
                    int height = Math.max(1, Math.round(page.getHeight() * scale));
                    Bitmap bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
                    bitmap.eraseColor(Color.WHITE);
                    Canvas canvas = new Canvas(bitmap);
                    int saved = canvas.save();
                    canvas.scale(scale, scale);
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY);
                    canvas.restoreToCount(saved);
                    int[] pixels = pixelsOf(bitmap);
                    OcrPreprocessor.Analysis analysis = OcrPreprocessor.analyze(pixels);
                    PassResult pass = runPass(tess,
                            analysis.needsEnhancement() ? enhancedBitmap(pixels, bitmap) : bitmap,
                            analysis.needsEnhancement(), TessBaseAPI.PageSegMode.PSM_AUTO);
                    if (pass.confidence < 55f || nonSpaceCount(pass.text) < 6) {
                        PassResult alt = runPass(tess,
                                analysis.needsEnhancement() ? bitmap : enhancedBitmap(pixels, bitmap),
                                !analysis.needsEnhancement(), TessBaseAPI.PageSegMode.PSM_SINGLE_BLOCK);
                        if (score(alt) > score(pass)) pass = alt;
                    }
                    if (out.length() > 0) out.append("\n\n");
                    out.append("--- 第 ").append(index + 1).append(" 页 ---\n");
                    out.append(pass.text);
                    if (!bitmap.isRecycled()) bitmap.recycle();
                }
            }
            if (limit < total) {
                out.append("\n\n（共 ").append(total).append(" 页，本次识别前 ")
                        .append(limit).append(" 页；可用 PDF 拆分后继续识别）");
            }
            return out.toString().trim();
        } catch (IOException e) {
            throw e;
        } catch (Throwable e) {
            String detail = e.getMessage() == null ? "" : "：" + e.getMessage();
            throw new IOException("PDF OCR 失败（" + e.getClass().getSimpleName() + "）" + detail);
        } finally {
            if (tessReady) {
                try {
                    tess.recycle();
                } catch (Throwable ignored) {
                }
            }
            if (renderer != null) {
                try {
                    renderer.close();
                } catch (Throwable ignored) {
                }
            }
            if (descriptor != null) {
                try {
                    descriptor.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 把 assets/tessdata 下两个最佳精度模型复制到 filesDir/tesseract/tessdata；版本或大小不符会重新解压。 */
    static File prepareLanguageData(Context context) throws IOException {
        File root = new File(context.getFilesDir(), "tesseract");
        File tessdata = new File(root, "tessdata");
        File revisionFile = new File(root, "data_revision.txt");
        synchronized (DATA_LOCK) {
            if (!tessdata.exists() && !tessdata.mkdirs() && !tessdata.isDirectory()) {
                throw new IOException("无法创建 OCR 数据目录");
            }
            File chi = new File(tessdata, "chi_sim.traineddata");
            File eng = new File(tessdata, "eng.traineddata");
            String revision = readSmallFile(revisionFile);
            boolean current = DATA_REVISION.equals(revision)
                    && isValidModel(chi, MIN_CHI_BYTES) && isValidModel(eng, MIN_ENG_BYTES);
            if (!current) {
                copyAssetModel(context, "chi_sim.traineddata", chi, MIN_CHI_BYTES);
                copyAssetModel(context, "eng.traineddata", eng, MIN_ENG_BYTES);
                try (OutputStream out = new FileOutputStream(revisionFile)) {
                    out.write(DATA_REVISION.getBytes(StandardCharsets.UTF_8));
                }
            }
        }
        return root;
    }

    private static boolean isValidModel(File file, long minBytes) {
        return file.isFile() && file.length() >= minBytes;
    }

    private static String readSmallFile(File file) {
        if (!file.isFile() || file.length() > 256) return "";
        try (InputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int read = in.read(data);
            return read <= 0 ? "" : new String(data, 0, read, StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            return "";
        }
    }

    private static void copyAssetModel(Context context, String name, File target, long minBytes)
            throws IOException {
        File temp = new File(target.getParentFile(), name + ".tmp");
        try (InputStream in = context.getAssets().open("tessdata/" + name);
             OutputStream out = new FileOutputStream(temp)) {
            byte[] buffer = new byte[32768];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) out.write(buffer, 0, read);
            }
        }
        if (!temp.isFile() || temp.length() < minBytes) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw new IOException("OCR 语言数据缺失或损坏：" + name);
        }
        if (target.exists()) {
            //noinspection ResultOfMethodCallIgnored
            target.delete();
        }
        if (!temp.renameTo(target)) {
            //noinspection ResultOfMethodCallIgnored
            temp.delete();
            throw new IOException("无法写入 OCR 语言数据：" + name);
        }
    }
}
