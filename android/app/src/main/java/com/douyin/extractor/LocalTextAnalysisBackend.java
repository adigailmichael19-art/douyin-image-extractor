package com.douyin.extractor;

import android.content.Context;

import org.json.JSONException;

import java.io.File;
import java.io.IOException;
import java.util.List;

/**
 * 1.10：独立文字分析大模型的本地实现（llama.cpp + GGUF，完全离线）。
 * 仅在选中模型已完整下载（或导入）且设备为 arm64-v8a 时可用；否则调度器自动使用离线规则。
 */
final class LocalTextAnalysisBackend implements TextAnalysisBackend {
    interface ModelSource {
        File activeFile();
        String activeId();
        String activeTitle();
    }

    private static LocalTextAnalysisBackend instance;

    private final ModelSource source;
    private final LlamaRuntime runtime;
    private final Object lock = new Object();
    private long handle;
    private String loadedKey = "";

    LocalTextAnalysisBackend(ModelSource source, LlamaRuntime runtime) {
        this.source = source;
        this.runtime = runtime;
    }

    static synchronized void install(Context context) {
        final Context app = context.getApplicationContext();
        final LocalModelManager manager = LocalModelManager.get(app);
        if (instance == null) {
            ModelSource source = new ModelSource() {
                @Override public File activeFile() { return manager.activeFile(); }
                @Override public String activeId() { return manager.activeId(); }
                @Override public String activeTitle() { return manager.activeTitle(); }
            };
            instance = new LocalTextAnalysisBackend(source, NativeLlamaRuntime.INSTANCE);
        }
        TextAnalysisEngine.registerModelBackend(instance);
    }

    @Override
    public String id() {
        String active = source.activeId();
        return "local-llama-" + (active == null || active.trim().isEmpty() ? "none" : active);
    }

    @Override
    public String modelName() {
        String title = source.activeTitle();
        return title == null || title.trim().isEmpty() ? "本地 GGUF 模型" : title;
    }

    @Override
    public String statusDetail() {
        boolean supported;
        try {
            supported = runtime.isSupported();
        } catch (Throwable t) {
            supported = false;
        }
        if (!supported) return "本地推理不可用（需 arm64-v8a），当前使用离线规则";
        if (source.activeFile() == null) {
            LocalModelCatalog.ModelSpec rec = LocalModelCatalog.recommended();
            return "未下载（推荐 " + rec.shortName + "，" + rec.sizeLabel() + "），点「本地模型管理」下载";
        }
        return "已就绪：" + modelName();
    }

    @Override
    public boolean isAvailable() {
        synchronized (lock) {
            try {
                if (!runtime.isSupported()) return false;
            } catch (Throwable t) {
                return false;
            }
            if (source.activeFile() == null) {
                releaseHandleLocked();
                return false;
            }
            return true;
        }
    }

    @Override
    public TextAnalysisResult analyze(TextAnalysisContract.Request request) throws Exception {
        synchronized (lock) {
            if (request == null || request.comments == null || request.comments.isEmpty()) {
                throw new IOException("没有可分析的评论样本");
            }
            if (!runtime.isSupported()) {
                throw new IOException("当前设备不支持本地模型运行时（需要 arm64-v8a）");
            }
            File modelFile = source.activeFile();
            if (modelFile == null || !modelFile.isFile()) {
                throw new IOException("本地模型未就绪，请先在「本地模型管理」下载或导入模型");
            }
            String key = modelFile.getAbsolutePath() + "|" + modelFile.length() + "|"
                    + modelFile.lastModified();
            if (handle == 0 || !key.equals(loadedKey)) {
                releaseHandleLocked();
                int threads = Math.min(4, Math.max(2, Runtime.getRuntime().availableProcessors() / 2));
                handle = runtime.load(modelFile.getAbsolutePath(), LocalPromptBuilder.CONTEXT_SIZE, threads);
                if (handle == 0) throw new IOException("本地模型加载失败（内存不足或文件损坏）");
                loadedKey = key;
            }
            LocalPromptBuilder.Built built = LocalPromptBuilder.build(request, modelFile.getName());
            long start = System.nanoTime();
            String raw = runtime.generate(handle, built.prompt, built.maxTokens,
                    0.2f, 40, 0.9f, 0.05f, 1.1f, 42, built.grammar);
            long elapsedMs = Math.max(1L, (System.nanoTime() - start) / 1_000_000L);
            if (raw == null || raw.trim().isEmpty()) {
                throw new IOException("本地模型没有返回内容");
            }
            String cleaned;
            try {
                cleaned = LocalOutputPostProcessor.process(raw, built.samples, request.stats, built.hasQuestions);
            } catch (JSONException e) {
                throw new IOException("本地模型输出解析失败：" + e.getMessage());
            }
            TextAnalysisResult result = TextAnalysisResult.fromJson(cleaned);
            if (result.summary.isEmpty() && result.topics.isEmpty()) {
                throw new IOException("本地模型输出为空或无法解析");
            }
            result.modelId = modelName() + " · llama.cpp 本地离线推理";
            result.latencyMs = elapsedMs;
            return result;
        }
    }

    private void releaseHandleLocked() {
        if (handle != 0) {
            try {
                runtime.free(handle);
            } catch (Throwable ignored) {
                // 释放失败不影响后续重试。
            }
            handle = 0;
            loadedKey = "";
        }
    }
}
