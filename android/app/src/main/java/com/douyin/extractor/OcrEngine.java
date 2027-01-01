package com.douyin.extractor;

import android.content.Context;
import android.graphics.BitmapFactory;

import com.googlecode.tesseract.android.TessBaseAPI;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/**
 * 1.05 离线 OCR 引擎：基于 Tesseract4Android（Apache-2.0）与 tessdata_fast 中英文模型（Apache-2.0）。
 * 首次识别时把 assets/tessdata 中的语言数据解压到应用私有目录，之后复用；仅本地处理图片，不上传。
 */
final class OcrEngine {
    static final String LANGUAGES = "chi_sim+eng";
    private static final String[] DATA_FILES = {"chi_sim.traineddata", "eng.traineddata"};
    private static final String[] IMAGE_EXTENSIONS = {
            "jpg", "jpeg", "png", "webp", "bmp", "tif", "tiff"
    };
    private static final Object DATA_LOCK = new Object();

    private OcrEngine() {
    }

    static boolean isImageExtension(String extension) {
        if (extension == null) return false;
        String ext = extension.toLowerCase(Locale.ROOT);
        for (String item : IMAGE_EXTENSIONS) {
            if (item.equals(ext)) return true;
        }
        return false;
    }

    /**
     * 识别图片中的中文与英文文字；必须在后台线程调用（TessBaseAPI 非线程安全，每次识别独立实例）。
     */
    static String recognize(Context context, File imageFile) throws IOException {
        if (context == null) throw new IOException("OCR 上下文为空");
        if (imageFile == null || !imageFile.isFile() || imageFile.length() == 0) {
            throw new IOException("图片文件不存在或为空");
        }
        // 先校验图片可解码，避免把损坏文件交给 native 层。
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(imageFile.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            throw new IOException("无法解码图片，请确认文件是有效的 JPG/PNG/WebP/BMP 图片");
        }
        File dataRoot = prepareLanguageData(context);
        TessBaseAPI tess = new TessBaseAPI();
        try {
            if (!tess.init(dataRoot.getAbsolutePath(), LANGUAGES)) {
                throw new IOException("OCR 引擎初始化失败，请检查语言数据是否完整");
            }
            tess.setPageSegMode(TessBaseAPI.PageSegMode.PSM_AUTO);
            tess.setImage(imageFile);
            String raw = tess.getUTF8Text();
            if (raw == null) return "";
            return DocumentFormatter.cleanText(raw.replace("\r\n", "\n").replace('\r', '\n'));
        } catch (IOException e) {
            throw e;
        } catch (Throwable e) {
            String detail = e.getMessage() == null ? "" : "：" + e.getMessage();
            throw new IOException("OCR 识别失败（" + e.getClass().getSimpleName() + "）" + detail);
        } finally {
            try {
                tess.recycle();
            } catch (Throwable ignored) {
                // Native 资源释放失败不影响已识别的文本。
            }
        }
    }

    /** 把 assets/tessdata 下两个语言文件复制到 filesDir/tesseract/tessdata；已完整存在则直接复用。 */
    static File prepareLanguageData(Context context) throws IOException {
        File root = new File(context.getFilesDir(), "tesseract");
        File tessdata = new File(root, "tessdata");
        synchronized (DATA_LOCK) {
            if (!tessdata.exists() && !tessdata.mkdirs() && !tessdata.isDirectory()) {
                throw new IOException("无法创建 OCR 数据目录");
            }
            for (String name : DATA_FILES) {
                File target = new File(tessdata, name);
                if (target.isFile() && target.length() > 1_000_000L) continue;
                File temp = new File(tessdata, name + ".tmp");
                try (InputStream in = context.getAssets().open("tessdata/" + name);
                     OutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[16384];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        if (read > 0) out.write(buffer, 0, read);
                    }
                }
                if (!temp.isFile() || temp.length() <= 1_000_000L) {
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
        return root;
    }
}
