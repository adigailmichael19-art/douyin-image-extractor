package com.douyin.extractor;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * 1.15：本地文字分析大模型目录（15 个可下载 GGUF 模型，含 7 个非千问系列）。
 *
 * 模型不直接打进 APK（保持安装包最小），由用户在「本地模型」页面按需下载到应用私有目录。
 * 推荐 Qwen3-1.7B-Q3_K_M（939,539,008 字节，3-bit 量化）：1.10 多轮实测中质量最好、体积小于
 * 1.5B-Q4_K_M；Qwen3-0.6B-Q4_K_M（396,705,472 字节）作为极速轻量备选；1.14 增加 Qwen3 4B / 8B 与
 * Qwen2.5 0.5B / 1.5B / 3B；1.15 增加 Gemma 3 1B/4B、Llama 3.2 1B/3B、SmolLM2 1.7B、Phi-3.5-mini、
 * Mistral 7B，覆盖约 378 MB 到 4.07 GB。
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
            if (mb >= 1000.0) return String.format(Locale.ROOT, "%.2f GB", mb / 1024.0);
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
                    false),
            new ModelSpec(
                    "gemma3-1b-q4km",
                    "Gemma 3 1B · Q4_K_M（谷歌轻量）",
                    "Gemma 3 1B Q4_K_M",
                    "Q4_K_M",
                    "Google Gemma 3 1B 指令版：约 769 MB，使用 Gemma 对话模板并支持中文，响应快；适合 4GB+ 内存尝鲜非千问风格，未纳入 1.10 主机基准。",
                    "gemma-3-1b-it-Q4_K_M.gguf",
                    806058272L,
                    "8270790f3ab69fdfe860b7b64008d9a19986d8df7e407bb018184caa08798ebd",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/gemma-3-1b-it-GGUF/resolve/master/gemma-3-1b-it-Q4_K_M.gguf",
                            "https://hf-mirror.com/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
                            "https://huggingface.co/unsloth/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf"),
                    false),
            new ModelSpec(
                    "gemma3-4b-q4km",
                    "Gemma 3 4B · Q4_K_M（谷歌中量）",
                    "Gemma 3 4B Q4_K_M",
                    "Q4_K_M",
                    "Google Gemma 3 4B 指令版：约 2.32 GB，理解与表达潜力高于 1B；建议 8GB+ 内存，加载与生成较慢，未纳入 1.10 主机基准。",
                    "gemma-3-4b-it-Q4_K_M.gguf",
                    2489894016L,
                    "04a43a22e8d2003deda5acc262f68ec1005fa76c735a9962a8c77042a74a7d19",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/gemma-3-4b-it-GGUF/resolve/master/gemma-3-4b-it-Q4_K_M.gguf",
                            "https://hf-mirror.com/unsloth/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
                            "https://huggingface.co/unsloth/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf"),
                    false),
            new ModelSpec(
                    "llama3.2-1b-q4km",
                    "Llama 3.2 1B · Q4_K_M（Meta 轻量）",
                    "Llama 3.2 1B Q4_K_M",
                    "Q4_K_M",
                    "Meta Llama 3.2 1B 指令版：约 770 MB，使用 Llama 3 对话模板，轻量快速；中文与 JSON 能力未在本项目实测，适合 4GB+ 内存尝鲜。",
                    "Llama-3.2-1B-Instruct-Q4_K_M.gguf",
                    807694368L,
                    "3f5a22426976ab26cfe84dba63c1d08391717abb1af893e10f1b2968d862dcc1",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Llama-3.2-1B-Instruct-GGUF/resolve/master/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf",
                            "https://huggingface.co/unsloth/Llama-3.2-1B-Instruct-GGUF/resolve/main/Llama-3.2-1B-Instruct-Q4_K_M.gguf"),
                    false),
            new ModelSpec(
                    "llama3.2-3b-q4km",
                    "Llama 3.2 3B · Q4_K_M（Meta 均衡）",
                    "Llama 3.2 3B Q4_K_M",
                    "Q4_K_M",
                    "Meta Llama 3.2 3B 指令版：约 1.88 GB，使用 Llama 3 对话模板；建议 6GB+ 内存，质量潜力高于 1B，未纳入 1.10 主机基准。",
                    "Llama-3.2-3B-Instruct-Q4_K_M.gguf",
                    2019377600L,
                    "6c99cc00ae910f6a532a80022cb4bc1939094527a089c29294b841c0bd87f74d",
                    Arrays.asList(
                            "https://modelscope.cn/models/unsloth/Llama-3.2-3B-Instruct-GGUF/resolve/master/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
                            "https://hf-mirror.com/unsloth/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf",
                            "https://huggingface.co/unsloth/Llama-3.2-3B-Instruct-GGUF/resolve/main/Llama-3.2-3B-Instruct-Q4_K_M.gguf"),
                    false),
            new ModelSpec(
                    "smollm2-1.7b-q4km",
                    "SmolLM2 1.7B · Q4_K_M（极速对话）",
                    "SmolLM2 1.7B Q4_K_M",
                    "Q4_K_M",
                    "Hugging Face SmolLM2 1.7B 指令版：约 0.98 GB，ChatML 模板、非千问系列，生成较快；适合 4GB+ 内存尝鲜，中文能力未在本项目实测。",
                    "smollm2-1.7b-instruct-q4_k_m.gguf",
                    1055609536L,
                    "decd2598bc2c8ed08c19adc3c8fdd461ee19ed5708679d1c54ef54a5a30d4f33",
                    Arrays.asList(
                            "https://modelscope.cn/models/HuggingFaceTB/SmolLM2-1.7B-Instruct-GGUF/resolve/master/smollm2-1.7b-instruct-q4_k_m.gguf",
                            "https://hf-mirror.com/HuggingFaceTB/SmolLM2-1.7B-Instruct-GGUF/resolve/main/smollm2-1.7b-instruct-q4_k_m.gguf",
                            "https://huggingface.co/HuggingFaceTB/SmolLM2-1.7B-Instruct-GGUF/resolve/main/smollm2-1.7b-instruct-q4_k_m.gguf"),
                    false),
            new ModelSpec(
                    "phi3.5-mini-q4km",
                    "Phi-3.5 mini 3.8B · Q4_K_M（微软）",
                    "Phi-3.5 mini 3.8B Q4_K_M",
                    "Q4_K_M",
                    "Microsoft Phi-3.5-mini 3.8B 指令版（MIT）：约 2.23 GB，使用 <|system|>/<|user|>/<|assistant|> 模板；建议 8GB+ 内存，推理潜力较好，未纳入 1.10 主机基准。",
                    "Phi-3.5-mini-instruct-Q4_K_M.gguf",
                    2393232672L,
                    "e4165e3a71af97f1b4820da61079826d8752a2088e313af0c7d346796c38eff5",
                    Arrays.asList(
                            "https://modelscope.cn/models/bartowski/Phi-3.5-mini-instruct-GGUF/resolve/master/Phi-3.5-mini-instruct-Q4_K_M.gguf",
                            "https://hf-mirror.com/bartowski/Phi-3.5-mini-instruct-GGUF/resolve/main/Phi-3.5-mini-instruct-Q4_K_M.gguf",
                            "https://huggingface.co/bartowski/Phi-3.5-mini-instruct-GGUF/resolve/main/Phi-3.5-mini-instruct-Q4_K_M.gguf"),
                    false),
            new ModelSpec(
                    "mistral-7b-v0.3-q4km",
                    "Mistral 7B · Q4_K_M（Mistral 旗舰）",
                    "Mistral 7B Instruct v0.3 Q4_K_M",
                    "Q4_K_M",
                    "Mistral 7B Instruct v0.3：约 4.07 GB，使用 [INST] 模板；建议 12GB+ 内存与充足存储，生成最慢，仅适合高配机型尝鲜，未纳入 1.10 主机基准。",
                    "Mistral-7B-Instruct-v0.3-Q4_K_M.gguf",
                    4372812000L,
                    "1270d22c0fbb3d092fb725d4d96c457b7b687a5f5a715abe1e818da303e562b6",
                    Arrays.asList(
                            "https://modelscope.cn/models/bartowski/Mistral-7B-Instruct-v0.3-GGUF/resolve/master/Mistral-7B-Instruct-v0.3-Q4_K_M.gguf",
                            "https://hf-mirror.com/bartowski/Mistral-7B-Instruct-v0.3-GGUF/resolve/main/Mistral-7B-Instruct-v0.3-Q4_K_M.gguf",
                            "https://huggingface.co/bartowski/Mistral-7B-Instruct-v0.3-GGUF/resolve/main/Mistral-7B-Instruct-v0.3-Q4_K_M.gguf"),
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
