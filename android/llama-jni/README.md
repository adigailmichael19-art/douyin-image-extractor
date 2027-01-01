# Omni 本地文字分析 JNI（1.10）

`app/src/main/jniLibs/arm64-v8a/libomni_llm.so` 是预编译的 llama.cpp 最小 JNI 运行时（仅 arm64-v8a，约 7.4 MB（7,406,296 字节），已 strip）。APK 不内置 GGUF 模型；模型由应用内「本地模型管理」按需下载或导入。

- 上游：`ggml-org/llama.cpp`，固定提交 `02c61cb395bddf6fd516077b73d95982cfd18b29`（MIT）。
- 构建：`./build-android.sh`（需要 Android NDK r27d、CMake ≥ 3.22、Ninja）。
- 编译选项：`BUILD_SHARED_LIBS=OFF`（静态链接进单个 `libomni_llm.so`）、`GGML_OPENMP=OFF`、`GGML_LLAMAFILE=OFF`、`GGML_NATIVE=OFF`、`LLAMA_BUILD_COMMON/TOOLS/EXAMPLES/TESTS/SERVER=OFF`、`LLAMA_OPENSSL=OFF`。
- JNI 接口：`com.douyin.extractor.LlamaBridge`（`nativeInit/nativeLoad/nativeGenerate/nativeFree`）；JNI 侧显式做 UTF-16 ↔ 标准 UTF-8 转换（不使用 Modified UTF-8 的 `GetStringUTFChars/NewStringUTF`），避免评论或模型输出中的 emoji 等增补字符乱码。
- 运行时只编译 arm64-v8a；armeabi-v7a 等 32 位设备加载失败后由 `TextAnalysisEngine` 自动回退离线规则。
- 模型下载地址与 SHA-256 固定写在 `LocalModelCatalog.java`，模型许可：Qwen3 系列 Apache-2.0。

## 为什么不用上游 `examples/llama.android`

上游示例依赖 `common`、CMake 3.31.6 且包含 Chat 模板/多模态等大量代码，会让 APK 增加数 MB；本目录直接调用稳定的 C API（`llama_model_load_from_file`、`llama_init_from_model`、`llama_batch_ext`、`llama_process`、`llama_sampler_init_grammar`），只链接 `llama` 与 ggml CPU 后端。
