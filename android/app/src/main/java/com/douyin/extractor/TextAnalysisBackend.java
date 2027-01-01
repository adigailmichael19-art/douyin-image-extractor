package com.douyin.extractor;

/**
 * 1.063：独立文字分析大模型接入点。
 * 下个版本接入本地大模型（如 llama.cpp / ONNX Runtime / 独立模型进程）时，实现本接口并在
 * Application 或 Activity 启动时调用 {@link TextAnalysisEngine#registerModelBackend(TextAnalysisBackend)}。
 * 未注册或 isAvailable() 为 false 时，应用自动使用离线规则分析，不影响现有功能。
 */
interface TextAnalysisBackend {
    /** 稳定后端 ID，例如 "local-qwen-1.5b-q4"。 */
    String id();

    /** 展示给用户的模型名称。 */
    String modelName();

    /** 模型文件与运行时是否已就绪；未打包/未下载时返回 false。 */
    boolean isAvailable();

    /** 执行一次分析；实现方负责把请求交给模型并用 TextAnalysisResult.fromJson 解析输出。 */
    TextAnalysisResult analyze(TextAnalysisContract.Request request) throws Exception;
}
