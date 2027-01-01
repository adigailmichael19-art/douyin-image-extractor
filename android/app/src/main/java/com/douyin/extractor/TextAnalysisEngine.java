package com.douyin.extractor;

/**
 * 1.063：评论区文字分析调度器。
 * 当前版本默认使用离线规则引擎生成报告；同时维护一个可插拔的独立文字分析大模型后端槽位，
 * 下个版本注册 TextAnalysisBackend 后会自动在报告末尾追加模型分析段落，失败时回退离线规则。
 */
final class TextAnalysisEngine {
    static final String ENGINE_ID = "offline-rules-1.10";
    static final String ENGINE_LABEL = "离线规则引擎 1.10";
    static final String TEXT_MODEL_VERSION = "local-llama.cpp-1.10";

    static final class Output {
        final String report;
        final String requestJson;
        final boolean usedModel;
        final String modelName;

        Output(String report, String requestJson, boolean usedModel, String modelName) {
            this.report = report == null ? "" : report;
            this.requestJson = requestJson == null ? "{}" : requestJson;
            this.usedModel = usedModel;
            this.modelName = modelName == null ? "" : modelName;
        }
    }

    private static volatile TextAnalysisBackend modelBackend;

    private TextAnalysisEngine() {
    }

    static void registerModelBackend(TextAnalysisBackend backend) {
        modelBackend = backend;
    }

    static void clearModelBackendForTests() {
        modelBackend = null;
    }

    static TextAnalysisBackend modelBackend() {
        return modelBackend;
    }

    static boolean isModelAvailable() {
        TextAnalysisBackend backend = modelBackend;
        if (backend == null) return false;
        try {
            return backend.isAvailable();
        } catch (Throwable ignored) {
            return false;
        }
    }

    static String engineDescription() {
        TextAnalysisBackend backend = modelBackend;
        if (backend != null) {
            if (isModelAvailable()) {
                return "分析引擎：" + ENGINE_LABEL + " · 文字分析大模型：" + safeModelName(backend);
            }
            String detail = "";
            try {
                detail = backend.statusDetail();
            } catch (Throwable ignored) {
                // 使用默认提示。
            }
            if (detail != null && !detail.trim().isEmpty()) {
                return "分析引擎：" + ENGINE_LABEL + " · 文字分析大模型：" + detail.trim();
            }
        }
        return "分析引擎：" + ENGINE_LABEL + " · 文字分析大模型接口已预留（" + TextAnalysisContract.PROMPT_VERSION + "）";
    }

    private static String safeModelName(TextAnalysisBackend backend) {
        try {
            String name = backend.modelName();
            return name == null || name.trim().isEmpty() ? safeId(backend) : name.trim();
        } catch (Throwable ignored) {
            return "已加载";
        }
    }

    private static String safeId(TextAnalysisBackend backend) {
        try {
            String id = backend.id();
            return id == null ? "" : id;
        } catch (Throwable ignored) {
            return "";
        }
    }

    static TextAnalysisContract.Request buildRequest(CommentFetcher.Result fetched,
                                                     CommentAnalyzer.Analysis analysis,
                                                     long timestamp) {
        return TextAnalysisContract.buildRequest(fetched, analysis, timestamp);
    }

    static Output run(CommentFetcher.Result fetched, CommentAnalyzer.Analysis analysis, long timestamp) {
        TextAnalysisContract.Request request = buildRequest(fetched, analysis, timestamp);
        String base = analysis == null || analysis.report == null ? "" : analysis.report;
        TextAnalysisBackend backend = modelBackend;
        if (backend != null && isModelAvailable()) {
            try {
                TextAnalysisResult modelResult = backend.analyze(request);
                if (modelResult != null) {
                    String section = modelResult.toReportSection();
                    String report = section.isEmpty() ? base : base + "\n" + section;
                    return new Output(report, request.toJson(), true, safeModelName(backend));
                }
            } catch (Throwable e) {
                String message = e.getMessage() == null || e.getMessage().isEmpty()
                        ? e.getClass().getSimpleName() : e.getMessage();
                String note = "\n【文字分析大模型】\n本地模型调用失败，已回退离线规则：" + message + "\n";
                return new Output(base + note, request.toJson(), false, "");
            }
        }
        return new Output(base, request.toJson(), false, "");
    }
}
