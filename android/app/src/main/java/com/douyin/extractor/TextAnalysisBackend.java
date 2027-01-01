package com.douyin.extractor;

/**
 * 1.063/1.10：独立文字分析大模型接入点。
 * 本地实现见 {@link LocalTextAnalysisBackend}；未注册、未下载模型或设备不兼容时，
 * 应用自动使用离线规则分析，不影响现有功能。
 */
interface TextAnalysisBackend {
    /** 稳定后端 ID，例如 "local-llama-qwen3-1.7b-q3km"。 */
    String id();

    /** 展示给用户的模型名称。 */
    String modelName();

    /** 模型文件与运行时是否已就绪；未打包/未下载时返回 false。 */
    boolean isAvailable();

    /** 1.10：不可用时的原因说明，供界面提示；默认空串保持旧实现兼容。 */
    default String statusDetail() {
        return "";
    }

    /** 执行一次分析；实现方负责把请求交给模型并用 TextAnalysisResult.fromJson 解析输出。 */
    TextAnalysisResult analyze(TextAnalysisContract.Request request) throws Exception;
}
