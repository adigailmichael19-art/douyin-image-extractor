package com.douyin.extractor;

import java.util.ArrayList;
import java.util.List;

/**
 * 1.062 离线 OCR 图像预处理与文本后处理（纯 Java，可在 JVM 单测）。
 * 针对拍照/截图常见的低对比、暗底、阴影与 Tesseract 中文断行/字间空格做增强；
 * 不依赖任何第三方库，不上传图片。
 */
final class OcrPreprocessor {
    static final class Analysis {
        final double meanBrightness;
        final double contrast;
        final boolean darkBackground;
        final int otsuThreshold;
        final double separability;

        Analysis(double meanBrightness, double contrast, boolean darkBackground,
                 int otsuThreshold, double separability) {
            this.meanBrightness = meanBrightness;
            this.contrast = contrast;
            this.darkBackground = darkBackground;
            this.otsuThreshold = otsuThreshold;
            this.separability = separability;
        }

        boolean needsEnhancement() {
            return contrast < 72.0 || darkBackground || meanBrightness > 238.0 || meanBrightness < 95.0;
        }
    }

    private OcrPreprocessor() {
    }

    static int luminance(int argb) {
        int r = (argb >>> 16) & 0xFF;
        int g = (argb >>> 8) & 0xFF;
        int b = argb & 0xFF;
        return (int) Math.round(0.299 * r + 0.587 * g + 0.114 * b);
    }

    private static int[] luminanceArray(int[] argb) {
        int[] lum = new int[argb.length];
        for (int i = 0; i < argb.length; i++) lum[i] = luminance(argb[i]);
        return lum;
    }

    static Analysis analyze(int[] argb) {
        if (argb == null || argb.length == 0) {
            return new Analysis(255, 0, false, 127, 0);
        }
        int[] lum = luminanceArray(argb);
        int[] hist = histogram(lum);
        double mean = 0;
        for (int i = 0; i < 256; i++) mean += (double) i * hist[i];
        mean /= lum.length;
        double variance = 0;
        for (int i = 0; i < 256; i++) {
            double d = i - mean;
            variance += d * d * hist[i];
        }
        variance /= lum.length;
        int threshold = otsu(lum);
        double[] sep = otsuSeparability(lum, threshold);
        return new Analysis(mean, Math.sqrt(Math.max(0, variance)),
                mean < 108.0, threshold, sep[1]);
    }

    /**
     * 图像增强：1%–99% 对比度拉伸 → 暗底自动反相 → 根据 Otsu 可分性决定二值化或保留灰度抗锯齿。
     * 输入输出均为 ARGB_8888 像素数组，输出 alpha 固定为 0xFF。
     */
    static int[] enhance(int[] argb, int width, int height) {
        if (argb == null || argb.length == 0) return new int[0];
        Analysis analysis = analyze(argb);
        int[] lum = luminanceArray(argb);
        int[] out = new int[argb.length];
        if (analysis.darkBackground) {
            for (int i = 0; i < lum.length; i++) lum[i] = 255 - lum[i];
        }
        int[] hist = histogram(lum);
        int total = lum.length;
        int lowCut = Math.max(1, total / 100);
        int highCut = Math.max(1, total / 100);
        int low = 0;
        int acc = 0;
        for (int i = 0; i < 256; i++) {
            acc += hist[i];
            if (acc >= lowCut) { low = i; break; }
        }
        int high = 255;
        acc = 0;
        for (int i = 255; i >= 0; i--) {
            acc += hist[i];
            if (acc >= highCut) { high = i; break; }
        }
        if (high <= low + 4) { low = 0; high = 255; }
        int range = high - low;
        int[] stretched = new int[lum.length];
        for (int i = 0; i < lum.length; i++) {
            int v = Math.max(0, Math.min(255, (lum[i] - low) * 255 / range));
            stretched[i] = v;
        }
        int threshold = otsu(stretched);
        double sep = otsuSeparability(stretched, threshold)[1];
        boolean binarize = sep >= 0.72;
        for (int i = 0; i < stretched.length; i++) {
            int v = binarize ? (stretched[i] <= threshold ? 0 : 255) : stretched[i];
            out[i] = 0xFF000000 | (v << 16) | (v << 8) | v;
        }
        return out;
    }

    private static int[] histogram(int[] values) {
        int[] hist = new int[256];
        for (int value : values) {
            if (value < 0) value = 0;
            if (value > 255) value = 255;
            hist[value]++;
        }
        return hist;
    }

    /** Otsu 阈值（纯整数遍历，对 0..255 灰度）。 */
    static int otsuThreshold(int[] argb) {
        if (argb == null || argb.length == 0) return 127;
        return otsu(luminanceArray(argb));
    }

    private static int otsu(int[] lum) {
        int[] hist = histogram(lum);
        double sum = 0;
        for (int i = 0; i < 256; i++) sum += (double) i * hist[i];
        double sumB = 0;
        int wB = 0;
        double maxVar = -1;
        int best = 127;
        int total = lum.length;
        for (int t = 0; t < 256; t++) {
            wB += hist[t];
            if (wB == 0) continue;
            int wF = total - wB;
            if (wF == 0) break;
            sumB += (double) t * hist[t];
            double mB = sumB / wB;
            double mF = (sum - sumB) / wF;
            double between = (double) wB * wF * (mB - mF) * (mB - mF);
            if (between > maxVar) {
                maxVar = between;
                best = t;
            }
        }
        return best;
    }

    /** 返回 {阈值, 类间方差 / 总方差(0..1)}，用于判断是否适合二值化。 */
    private static double[] otsuSeparability(int[] lum, int threshold) {
        int total = lum.length;
        if (total == 0) return new double[]{threshold, 0};
        double sum = 0;
        for (int v : lum) sum += v;
        double mean = sum / total;
        int wB = 0;
        double sumB = 0;
        for (int v : lum) {
            if (v <= threshold) { wB++; sumB += v; }
        }
        int wF = total - wB;
        double totalVar = 0;
        for (int v : lum) totalVar += (v - mean) * (v - mean);
        if (wB == 0 || wF == 0 || totalVar <= 1e-9) return new double[]{threshold, 0};
        double mB = sumB / wB;
        double mF = (sum - sumB) / wF;
        double between = ((double) wB / total) * ((double) wF / total) * (mB - mF) * (mB - mF);
        return new double[]{threshold, Math.max(0, Math.min(1, between / (totalVar / total)))};
    }

    /**
     * OCR 文本后处理：统一空白、去掉中文字符间空格、合并被 Tesseract 折断的段落与英文连字符换行，
     * 同时保留空行分段、列表项、编号、表格竖线与标题层级，不破坏排版结构。
     */
    static String normalizeOcrText(String raw) {
        if (raw == null) return "";
        String text = raw.replace("\r\n", "\n").replace('\r', '\n')
                .replace('\u00A0', ' ').replace('\u3000', ' ')
                .replace('\f', '\n');
        text = text.replaceAll("[\\t ]+", " ");
        // 中文字符之间的空格通常是 OCR 误识别，直接移除。
        String cjk = "\\u3400-\\u4DBF\\u4E00-\\u9FFF\\uF900-\\uFAFF";
        String prev;
        do {
            prev = text;
            text = text.replaceAll("([" + cjk + "])[ ]+([" + cjk + "])", "$1$2");
        } while (!prev.equals(text));
        // 标点前后的多余空格。
        text = text.replaceAll("[ ]+([，。！？；：、）》】”’])", "$1")
                .replaceAll("([，。！？；：、])[ ]+", "$1")
                .replaceAll("([（《【“‘])[ ]+", "$1");
        String[] rawLines = text.split("\n", -1);
        List<String> lines = new ArrayList<>();
        for (String item : rawLines) {
            String line = item.trim();
            if (line.isEmpty()) {
                if (!lines.isEmpty() && !lines.get(lines.size() - 1).isEmpty()) lines.add("");
                continue;
            }
            lines.add(line);
        }
        List<String> merged = new ArrayList<>();
        for (String line : lines) {
            if (line.isEmpty()) { merged.add(""); continue; }
            if (!merged.isEmpty() && !merged.get(merged.size() - 1).isEmpty()) {
                String last = merged.get(merged.size() - 1);
                if (last.startsWith("|") || line.startsWith("|")) {
                    merged.add(line);
                    continue;
                }
                // 英文行末连字符断词：informa-\ntion → information
                if (last.endsWith("-") && last.length() >= 3
                        && Character.isLetter(last.charAt(last.length() - 2))
                        && Character.isLetter(line.charAt(0)) && !Character.isUpperCase(line.charAt(0))) {
                    merged.set(merged.size() - 1, last.substring(0, last.length() - 1) + line);
                    continue;
                }
                boolean lastCjk = isCjk(last.codePointBefore(last.length()));
                boolean nextCjk = isCjk(line.codePointAt(0));
                boolean structural = isListOrNumbered(last) || isListOrNumbered(line)
                        || isHeading(last) || isHeading(line);
                if (!structural && lastCjk && nextCjk && last.length() >= 6 && line.length() >= 6
                        && !endsSentence(last)) {
                    merged.set(merged.size() - 1, last + line);
                    continue;
                }
                if (!structural && !lastCjk && !nextCjk && last.length() >= 8
                        && Character.isLowerCase(line.charAt(0))
                        && (last.endsWith(",") || Character.isLetter(last.charAt(last.length() - 1)))) {
                    merged.set(merged.size() - 1, last + " " + line);
                    continue;
                }
            }
            merged.add(line);
        }
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < merged.size(); i++) {
            if (i > 0) out.append('\n');
            out.append(merged.get(i));
        }
        return out.toString().trim();
    }

    private static boolean isCjk(int cp) {
        return (cp >= 0x4E00 && cp <= 0x9FFF) || (cp >= 0x3400 && cp <= 0x4DBF)
                || (cp >= 0xF900 && cp <= 0xFAFF) || (cp >= 0x3040 && cp <= 0x30FF);
    }

    private static boolean endsSentence(String s) {
        if (s.isEmpty()) return true;
        char c = s.charAt(s.length() - 1);
        return c == '。' || c == '！' || c == '？' || c == '.' || c == '!' || c == '?'
                || c == '：' || c == ':' || c == '；' || c == ';' || c == '”' || c == '）';
    }

    private static boolean isListOrNumbered(String s) {
        return s.matches("^([•·\\-*]|\\d+[.、)）]|\\(?\\d+\\)|[一二三四五六七八九十]+[、.]).*");
    }

    private static boolean isHeading(String s) {
        return s.startsWith("#");
    }
}
