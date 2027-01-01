package com.douyin.extractor;

import java.io.IOException;

/** 生产实现：转到 {@link LlamaBridge} 的 llama.cpp JNI。 */
final class NativeLlamaRuntime implements LlamaRuntime {
    static final NativeLlamaRuntime INSTANCE = new NativeLlamaRuntime();

    private NativeLlamaRuntime() {
    }

    @Override
    public boolean isSupported() {
        return LlamaBridge.ensureLoaded();
    }

    @Override
    public long load(String modelPath, int nCtx, int nThreads) throws IOException {
        return LlamaBridge.loadModel(modelPath, nCtx, nThreads);
    }

    @Override
    public String generate(long handle, String prompt, int maxTokens, float temperature, int topK,
                           float topP, float minP, float repeatPenalty, int seed, String grammar)
            throws IOException {
        return LlamaBridge.generate(handle, prompt, maxTokens, temperature, topK, topP, minP,
                repeatPenalty, seed, grammar);
    }

    @Override
    public void free(long handle) {
        LlamaBridge.free(handle);
    }
}
