package com.douyin.extractor;

import java.io.IOException;

/**
 * 1.10：llama.cpp 最小 JNI 桥（arm64-v8a）。
 * 只在调用本地文字分析大模型时加载 libomni_llm.so；其它 ABI 或加载失败时返回 false，
 * 分析引擎自动回退 1.063 离线规则，不影响提取/OCR/文档工具。
 */
final class LlamaBridge {
    private static boolean loadTried;
    private static boolean loaded;

    private LlamaBridge() {
    }

    static synchronized boolean ensureLoaded() {
        if (loadTried) return loaded;
        loadTried = true;
        try {
            System.loadLibrary("omni_llm");
            nativeInit();
            loaded = true;
        } catch (Throwable t) {
            loaded = false;
        }
        return loaded;
    }

    static long loadModel(String path, int nCtx, int nThreads) throws IOException {
        if (!ensureLoaded()) throw new IOException("当前设备不支持本地模型运行时（需要 arm64-v8a）");
        try {
            return nativeLoad(path, nCtx, nThreads);
        } catch (UnsatisfiedLinkError e) {
            throw new IOException("本地模型运行时未加载");
        }
    }

    static String generate(long handle, String prompt, int maxTokens, float temperature,
                           int topK, float topP, float minP, float repeatPenalty, int seed,
                           String grammar) throws IOException {
        if (!ensureLoaded()) throw new IOException("本地模型运行时未加载");
        try {
            return nativeGenerate(handle, prompt, maxTokens, temperature, topK, topP, minP,
                    repeatPenalty, seed, grammar == null ? "" : grammar);
        } catch (UnsatisfiedLinkError e) {
            throw new IOException("本地模型运行时调用失败");
        }
    }

    static void free(long handle) {
        if (handle == 0) return;
        try {
            nativeFree(handle);
        } catch (Throwable ignored) {
            // 进程退出/库未加载时无需处理。
        }
    }

    private static native boolean nativeInit();
    private static native long nativeLoad(String modelPath, int nCtx, int nThreads) throws IOException;
    private static native String nativeGenerate(long handle, String prompt, int maxTokens,
                                                float temperature, int topK, float topP,
                                                float minP, float repeatPenalty, int seed,
                                                String grammar) throws IOException;
    private static native void nativeFree(long handle);
}
