package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 1.14：本地文字分析大模型目录（8 个可下载 GGUF 模型）。
 *
 * 模型不直接打进 APK（保持安装包最小），由用户在「本地模型」页面按需下载到应用私有目录。
 * 推荐 Qwen3-1.7B-Q3_K_M（939,539,008 字节，3-bit 量化）：1.10 多轮实测中质量最好、体积小于
 * 1.5B-Q4_K_M；Qwen3-0.6B-Q4_K_M（396,705,472 字节）作为极速轻量备选；另提供 Qwen3 4B（Q3_K_M /
 * Q4_K_M）、Qwen3 8B Q3_K_M 与 Qwen2.5 0.5B / 1.5B / 3B Q4_K_M，覆盖约 378 MB 到 3.84 GB。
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
            if (mb >= 1024.0) return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0);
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
                    false),
            new ModelSpec(
                    "qwen3-4b-q3km",
                    "Qwen3 4B · Q3_K_M（更大更强）",
                    "Qwen3 4B Q3_K_M",
                    "Q3_K_M",
                    "更大参数：约 1.93 GB，适合 8GB+ 内存机型；理解与归纳潜力高于 1.7B，但加载和生成更慢，需预留充足存储空间。",
                    "Qwen3-4B-Q3_K_M.gguf",
                    2075618592L,
                    "e78ff54a67f3b3f57e637fbf0770d5b73c1e215ea7c0153980f1e8140c2b2486",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Qwen3-4B-GGUF/resolve/master/Qwen3-4B-Q3_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q3_K_M.gguf",
                            "https://huggingface.co/unsloth/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q3_K_M.gguf"),
                    false),
            new ModelSpec(
                    "qwen3-4b-q4km",
                    "Qwen3 4B · Q4_K_M（高精度）",
                    "Qwen3 4B Q4_K_M",
                    "Q4_K_M",
                    "Qwen3 4B 的更高精度量化：约 2.33 GB，细节保留更好；建议 8GB+ 内存，首次加载较慢，下载前请预留 3GB 以上可用空间。",
                    "Qwen3-4B-Q4_K_M.gguf",
                    2497281312L,
                    "f6f851777709861056efcdad3af01da38b31223a3ba26e61a4f8bf3a2195813a",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Qwen3-4B-GGUF/resolve/master/Qwen3-4B-Q4_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf",
                            "https://huggingface.co/unsloth/Qwen3-4B-GGUF/resolve/main/Qwen3-4B-Q4_K_M.gguf"),
                    false),
            new ModelSpec(
                    "qwen3-8b-q3km",
                    "Qwen3 8B · Q3_K_M（旗舰）",
                    "Qwen3 8B Q3_K_M",
                    "Q3_K_M",
                    "旗舰参数：约 3.84 GB，适合 12GB+ 内存与充足存储；质量潜力最高，但手机端加载和逐字生成明显更慢，建议高配机型尝试。",
                    "Qwen3-8B-Q3_K_M.gguf",
                    4124161856L,
                    "4924cf38a3b3c4b27ead5ccb93e27027f9418738506ac50a24a70dfe8581a007",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Qwen3-8B-GGUF/resolve/master/Qwen3-8B-Q3_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Qwen3-8B-GGUF/resolve/main/Qwen3-8B-Q3_K_M.gguf",
                            "https://huggingface.co/unsloth/Qwen3-8B-GGUF/resolve/main/Qwen3-8B-Q3_K_M.gguf"),
                    false),
            new ModelSpec(
                    "qwen2.5-3b-q4km",
                    "Qwen2.5 3B · Q4_K_M（均衡）",
                    "Qwen2.5 3B Q4_K_M",
                    "Q4_K_M",
                    "Qwen2.5 3B 指令版：约 1.96 GB，不使用 Qwen3 空思考块，按 ChatML 直接输出 JSON；适合 6GB+ 内存机型对比不同系列。",
                    "qwen2.5-3b-instruct-q4_k_m.gguf",
                    2104932768L,
                    "626b4a6678b86442240e33df819e00132d3ba7dddfe1cdc4fbb18e0a9615c62d",
                    Arrays.asList(
                            "https://modelscope.cn/models/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/master/qwen2.5-3b-instruct-q4_k_m.gguf",
                            "https://hf-mirror.com/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
                            "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf"),
                    false),
            new ModelSpec(
                    "qwen2.5-1.5b-q4km",
                    "Qwen2.5 1.5B · Q4_K_M（兼容备选）",
                    "Qwen2.5 1.5B Q4_K_M",
                    "Q4_K_M",
                    "Qwen2.5 1.5B 经典轻量版：约 1.04 GB；1.10 横向实测综合分约 62.5，低于 Qwen3 1.7B，作为不同系列兼容备选。",
                    "qwen2.5-1.5b-instruct-q4_k_m.gguf",
                    1117320736L,
                    "6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e",
                    Arrays.asList(
                            "https://modelscope.cn/models/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/master/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                            "https://hf-mirror.com/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf",
                            "https://huggingface.co/Qwen/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/qwen2.5-1.5b-instruct-q4_k_m.gguf"),
                    false),
            new ModelSpec(
                    "qwen2.5-0.5b-q4km",
                    "Qwen2.5 0.5B · Q4_K_M（极轻尝鲜）",
                    "Qwen2.5 0.5B Q4_K_M",
                    "Q4_K_M",
                    "Qwen2.5 0.5B 极轻版：约 469 MB，加载最快；1.10 实测易复述标题或编造论据，仅适合低内存设备尝鲜或对比，不建议作为主力。",
                    "qwen2.5-0.5b-instruct-q4_k_m.gguf",
                    491400032L,
                    "74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db",
                    Arrays.asList(
                            "https://modelscope.cn/models/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/master/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                            "https://hf-mirror.com/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf",
                            "https://huggingface.co/Qwen/Qwen2.5-0.5B-Instruct-GGUF/resolve/main/qwen2.5-0.5b-instruct-q4_k_m.gguf"),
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
