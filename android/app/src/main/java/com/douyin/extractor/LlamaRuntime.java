package com.douyin.extractor;

import java.io.IOException;

/** 1.10：本地模型运行时抽象，便于 JVM 单元测试注入假实现。 */
interface LlamaRuntime {
    boolean isSupported();
    long load(String modelPath, int nCtx, int nThreads) throws IOException;
    String generate(long handle, String prompt, int maxTokens, float temperature, int topK,
                    float topP, float minP, float repeatPenalty, int seed, String grammar)
            throws IOException;
    void free(long handle);
}
