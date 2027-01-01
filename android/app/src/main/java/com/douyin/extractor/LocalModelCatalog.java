package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 1.10：本地文字分析大模型目录。
 *
 * 模型不直接打进 APK（保持安装包最小），由用户在「本地模型」页面按需下载到应用私有目录。
 * 推荐 Qwen3-1.7B-Q3_K_M（939,539,008 字节，3-bit 量化）：1.10 多轮实测中质量最好、体积小于
 * 1.5B-Q4_K_M；Qwen3-0.6B-Q4_K_M（396,705,472 字节）作为极速轻量备选。
 * 下载源按 国内 ModelScope → hf-mirror → HuggingFace 顺序容错，三个源均校验同一 SHA-256。
 */
final class LocalModelCatalog {
    static final String RECOMMENDED_ID = "qwen3-1.7b-q3km";
    static final String FAST_ID = "qwen3-0.6b-q4km";
    static final String IMPORTED_ID = "imported";

    static final class ModelSpec {
        final String id;
        final String displayName;
        final String shortName;
        final String quantization;
        final String description;
        final String fileName;
        final long sizeBytes;
        final String sha256;
        final List<String> urls;
        final boolean recommended;

        ModelSpec(String id, String displayName, String shortName, String quantization,
                  String description, String fileName, long sizeBytes, String sha256,
                  List<String> urls, boolean recommended) {
            this.id = id;
            this.displayName = displayName;
            this.shortName = shortName;
            this.quantization = quantization;
            this.description = description;
            this.fileName = fileName;
            this.sizeBytes = sizeBytes;
            this.sha256 = sha256;
            this.urls = Collections.unmodifiableList(new ArrayList<>(urls));
            this.recommended = recommended;
        }

        String sizeLabel() {
            double mb = sizeBytes / (1024.0 * 1024.0);
            return String.format(Locale.ROOT, "%.0f MB", mb);
        }

        String sizeWithBytes() {
            return String.format(Locale.ROOT, "%,d 字节", sizeBytes);
        }
    }

    private static final List<ModelSpec> MODELS = Collections.unmodifiableList(Arrays.asList(
            new ModelSpec(
                    RECOMMENDED_ID,
                    "Qwen3 1.7B · Q3_K_M（推荐）",
                    "Qwen3 1.7B Q3_K_M",
                    "Q3_K_M",
                    "质量最好：摘要、主题、证据与建议更完整，实测综合质量最高；约 896 MB，适合 6GB+ 内存机型。",
                    "Qwen3-1.7B-Q3_K_M.gguf",
                    939539008L,
                    "8070f21b9763ef653289e20252592d0aab6680948f36eb5b4362d403fef09170",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Qwen3-1.7B-GGUF/resolve/master/Qwen3-1.7B-Q3_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q3_K_M.gguf",
                            "https://huggingface.co/unsloth/Qwen3-1.7B-GGUF/resolve/main/Qwen3-1.7B-Q3_K_M.gguf"),
                    true),
            new ModelSpec(
                    FAST_ID,
                    "Qwen3 0.6B · Q4_K_M（极速）",
                    "Qwen3 0.6B Q4_K_M",
                    "Q4_K_M",
                    "轻量快速：约 378 MB，生成更快，适合低内存机型或只看摘要与主题时使用；细节质量弱于 1.7B。",
                    "Qwen3-0.6B-Q4_K_M.gguf",
                    396705472L,
                    "ac2d97712095a558e31573f62f466a3f9d93990898b0ec79d7c974c1780d524a",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Qwen3-0.6B-GGUF/resolve/master/Qwen3-0.6B-Q4_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf",
                            "https://huggingface.co/unsloth/Qwen3-0.6B-GGUF/resolve/main/Qwen3-0.6B-Q4_K_M.gguf"),
                    false)));

    private LocalModelCatalog() {
    }

    static List<ModelSpec> all() {
        return MODELS;
    }

    static ModelSpec byId(String id) {
        if (id == null) return null;
        for (ModelSpec spec : MODELS) if (spec.id.equals(id)) return spec;
        return null;
    }

    static ModelSpec recommended() {
        return byId(RECOMMENDED_ID);
    }
}
