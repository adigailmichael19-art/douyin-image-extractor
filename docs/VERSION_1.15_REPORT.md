# Omni 1.15 交付报告：新增 Gemma / Llama / SmolLM2 / Phi / Mistral 非千问模型与对话模板

- 版本：`1.15`（`versionCode 39`）
- 包名 / 显示名：`com.douyin.extractor` / `Omni`（保持不变）
- 发布日期：2027-01-02
- 需求原文：`加点千问以外的模型，1.15`

## 一、实现结果

在 1.14 的 8 个 Qwen 模型基础上新增 **5 个非千问系列共 7 个 GGUF 模型**，可下载目录合计 **15 个**；APK 仍不内置模型、不新增依赖 / 字体 / 原生库。

| 模型 | ID | 系列 / 模板 | 大小 | 定位与内存建议 |
| --- | --- | --- | --- | --- |
| Gemma 3 1B Q4_K_M | `gemma3-1b-q4km` | Google / Gemma | 806,058,272 B（769 MB） | 轻量尝鲜，4GB+ 内存；未纳入 1.10 基准 |
| Gemma 3 4B Q4_K_M | `gemma3-4b-q4km` | Google / Gemma | 2,489,894,016 B（2.32 GB） | 中量，8GB+ 内存；未纳入 1.10 基准 |
| Llama 3.2 1B Q4_K_M | `llama3.2-1b-q4km` | Meta / Llama 3 | 807,694,368 B（770 MB） | 轻量快速，4GB+ 内存；中文/JSON 能力未实测 |
| Llama 3.2 3B Q4_K_M | `llama3.2-3b-q4km` | Meta / Llama 3 | 2,019,377,600 B（1.88 GB） | 均衡，6GB+ 内存；未纳入 1.10 基准 |
| SmolLM2 1.7B Q4_K_M | `smollm2-1.7b-q4km` | Hugging Face / ChatML | 1,055,609,536 B（0.98 GB） | 极速对话，4GB+ 内存；中文能力未实测 |
| Phi-3.5-mini 3.8B Q4_K_M | `phi3.5-mini-q4km` | Microsoft / Phi-3（MIT） | 2,393,232,672 B（2.23 GB） | 推理潜力，8GB+ 内存；未纳入 1.10 基准 |
| Mistral 7B Instruct v0.3 Q4_K_M | `mistral-7b-v0.3-q4km` | Mistral / `[INST]` | 4,372,812,000 B（4.07 GB） | 旗舰尝鲜，12GB+ 内存；生成最慢，未纳入 1.10 基准 |

每个模型均配置 **ModelScope → hf-mirror → HuggingFace** 三路下载源、固定字节数、HuggingFace LFS SHA-256 与 GGUF 魔数校验，继续使用断点续传与失败源自动回退。

### 新增模型的固定 SHA-256

| 模型 | 文件名 | SHA-256 |
| --- | --- | --- |
| Gemma 3 1B | `gemma-3-1b-it-Q4_K_M.gguf` | `8270790f3ab69fdfe860b7b64008d9a19986d8df7e407bb018184caa08798ebd` |
| Gemma 3 4B | `gemma-3-4b-it-Q4_K_M.gguf` | `04a43a22e8d2003deda5acc262f68ec1005fa76c735a9962a8c77042a74a7d19` |
| Llama 3.2 1B | `Llama-3.2-1B-Instruct-Q4_K_M.gguf` | `3f5a22426976ab26cfe84dba63c1d08391717abb1af893e10f1b2968d862dcc1` |
| Llama 3.2 3B | `Llama-3.2-3B-Instruct-Q4_K_M.gguf` | `6c99cc00ae910f6a532a80022cb4bc1939094527a089c29294b841c0bd87f74d` |
| SmolLM2 1.7B | `smollm2-1.7b-instruct-q4_k_m.gguf` | `decd2598bc2c8ed08c19adc3c8fdd461ee19ed5708679d1c54ef54a5a30d4f33` |
| Phi-3.5-mini 3.8B | `Phi-3.5-mini-instruct-Q4_K_M.gguf` | `e4165e3a71af97f1b4820da61079826d8752a2088e313af0c7d346796c38eff5` |
| Mistral 7B v0.3 | `Mistral-7B-Instruct-v0.3-Q4_K_M.gguf` | `1270d22c0fbb3d092fb725d4d96c457b7b687a5f5a715abe1e818da303e562b6` |

### 代码改动

- **`LocalPromptBuilder`（1.15）**：
  - 新增 `PromptFamily { CHATML, QWEN3, GEMMA, LLAMA3, PHI3, MISTRAL }` 与 `promptFamilyFor(String fileName)`，按文件名识别模型家族；未知模型默认 ChatML。
  - **Gemma 3**：`<start_of_turn>user\n{system}\n\n{user}<end_of_turn>\n<start_of_turn>model\n`（system 并入首个 user turn，两个换行分隔）。
  - **Llama 3.2**：`<|start_header_id|>system<|end_header_id|>\n\n{system}<|eot_id|><|start_header_id|>user<|end_header_id|>\n\n{user}<|eot_id|><|start_header_id|>assistant<|end_header_id|>\n\n`（BOS 由 `llama_tokenize` 的 `add_bos=true` 自动添加）。
  - **Phi-3.5**：`<|system|>\n{system}<|end|>\n<|user|>\n{user}<|end|>\n<|assistant|>\n`。
  - **Mistral v0.3**：`[INST] {system}\n\n{user}[/INST]`（BOS 自动添加）。
  - **SmolLM2 / Qwen2.5**：保持 ChatML；**Qwen3** 仍追加 `<think>\n\n</think>\n\n` 非思考块。
  - `PROMPT_VERSION = "omni-local-text-v1.15"`；`isQwen3Model()` 保留并委托给 `promptFamilyFor()`。
- **`LocalModelCatalog`**：新增 7 个 `ModelSpec`（三路源、大小、SHA-256、中文说明）；类注释更新为 15 个模型；`sizeLabel()` 的 GB 阈值从 1024 MiB 调整为 1000 MiB（SmolLM2 1.7B 显示 `0.98 GB`，原有 `896 MB` / `378 MB` 保持 `MB`）。
- **`LocalModelActivity`**：顶部说明动态显示 15 个模型与 6 个系列（Qwen3/Qwen2.5、Gemma 3、Llama 3.2、SmolLM2、Phi-3.5、Mistral），提示非千问模型自动匹配对话模板；导入卡说明补充按文件名自动匹配模板。
- 版本：`android/app/build.gradle` 升至 `versionCode 39`、`versionName "1.15"`。
- 测试：`V114ReleaseTest` → `V115ReleaseTest`（11 项，版本断言 `1.15/39`）；`LocalModelCatalogTest` 扩展为 15 个模型并新增 7 个模型的固定大小 / SHA-256 / PromptFamily 断言；新增 `LocalPromptFamilyTest` 5 项模板测试。

### 下载源核验

- HuggingFace API（`/api/models/<repo>/tree/main?recursive=true&expand=true`）读取 7 个新增文件的精确 `size` 与 `lfs.oid`（SHA-256）。
- 对三路 URL（`modelscope.cn` / `hf-mirror.com` / `huggingface.co`）执行 HEAD 或 Range `0-7` 请求：ModelScope 均返回 HTTP 206、`Content-Range: bytes 0-7/<与 HF 一致>` 且 8 字节文件头为 `47 47 55 46 03 00 00 00`（`GGUF` 魔数 + 版本 3）；hf-mirror 与 HuggingFace 均返回 HTTP 200 且 `Content-Length` 与固定大小一致。

## 二、验证结果（本地 clean 构建）

- **JVM 单测**：**266/266** 通过（0 failures / 0 errors / 0 skipped）。
  - `LocalPromptFamilyTest` 5 项：Gemma 模板与 system 合并、Llama 3 Header 模板、Phi-3.5 `<|system|>` 模板、Mistral `[INST]` 模板、SmolLM2 / Qwen2.5 ChatML 与 Qwen3 空思考块回归。
  - `LocalModelCatalogTest` 6 项：15 个唯一模型与唯一推荐标记、每个模型描述/大小/64 位 SHA-256/三路源、GB/MB 标签、13 个固定元数据（含 7 个新增）、全部 15 个模型的 PromptFamily 映射。
  - `V115ReleaseTest` 11 项与 `V110LocalModelTest` 等既有测试全部通过（1.13 单 Activity 内嵌切换、1.12 工具箱/预览/浏览器、1.10 本地模型下载/提示词/语法/后处理/后端、1.062 WPS/OCR 回归）。
- **Lint**：**0 error / 88 warning**。
- **编译**：clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，1m 33s）。
- **本地 debug APK**：
  - 大小：**56,670,513 字节**（约 54.04 MiB / 56.67 MB；较 1.14 的 56,666,413 B 增加 4,100 B，约 +0.007%）。
  - SHA-256：`e1ae0097131651e733ee16935eeba6ae258f9144764ed7436b5019ad8030c028`
  - debug 证书 SHA-256：`6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`
  - `aapt2 dump badging`：`versionCode='39'`、`versionName='1.15'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`。
  - APK 内关键资产未变：`NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B。
- **GitHub Actions 发布**：run **#69** 成功（`Android APK`，耗时 **2m 7s**，触发提交 `e72d7a016b9dd577d87e89e31d6a58e33b7cf148`，2027-01-02 04:04:33 UTC 发布）。
  - 正式版 `v1.15`：https://github.com/adigailmichael19-art/douyin-image-extractor/releases/tag/v1.15
  - 固定资产：https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.15/douyin-image-extractor-1.15.apk
  - CI APK：**56,670,513 字节**（与本地构建同大小），SHA-256 `ddf8b6c0166540680e5c4c624a7740de7c0db37ebe1c60e3746a9924e860c94f`，debug 证书 SHA-256 `dd24a105e035f0046e9821e577ea68d6aa09ed1c68b5fd3a0b83edbcde44fd7f`；`aapt2` 确认 `versionCode='39'`、`versionName='1.15'`。
  - 预发布 `android-debug` 已同步刷新到 1.15 构建（同一证书 `dd24a105…`）。

## 三、验证边界

- 当前环境无 Android 模拟器 / 真机，**未执行设备端仪器测试、真机截图/触控与新增模型实际下载/推理验收**。
- 7 个新增非千问模型**均未纳入 1.10 主机基准或手机实测**；中文输出质量、对 GBNF JSON 结构的遵循度、实际生成速度与内存占用均未验证。对话模板按官方 tokenizer 模板实现并做 JVM 字符串断言，但不同 GGUF 量化版本 / llama.cpp 分词细节仍可能导致输出差异，如遇异常可回退 Qwen3 1.7B 或导入其它 GGUF。
- 6GB / 8GB / 12GB 内存建议与 4GB+ 等估算值仅作参考；Mistral 7B 文件 4.07 GB、Phi-3.5 2.23 GB、Gemma 3 4B 2.32 GB，下载前请确认设备 RAM 与可用存储。
- 非千问模型受各自许可约束：Gemma Terms of Use、Llama 3.2 Community License、MIT（Phi-3.5）、Apache-2.0（Mistral 7B v0.3）、SmolLM2 等；应用只提供官方 / 社区 GGUF 仓库的下载入口，不打包模型文件，用户需自行遵守对应许可。
- 旧 `androidTest` 中依赖旧顶部栏 / 旧 Activity 的运行时用例未运行（仅确认 `compileDebugAndroidTestJavaWithJavac` 通过）；CI 仍只运行 `testDebugUnitTest` / `lintDebug` / `assembleDebug`。
- CI 每次使用新的 Android debug 密钥签名，APK 证书每次不同；从 1.14 或更旧版本升级前需先卸载旧版。
