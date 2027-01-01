# Omni 1.10 交付报告：独立文字分析大模型接入与多轮模型对比

- 版本：`1.10`（`versionCode 34`），显示名 `Omni`，包名保持 `com.douyin.extractor`
- 日期：2027-01-02
- 目标：为评论区分析接入独立文字分析大模型；完全本地离线运行；在尽量小的 APK 体积下取得尽可能好的分析效果，并保留多轮实测对比数据
- 结论：采用 **llama.cpp（arm64-v8a JNI）+ Qwen3 GGUF 按需下载/导入**；APK 只增加已 strip 的原生运行时 `libomni_llm.so`（7,406,296 B），不打包近 1 GB 的模型文件；推荐 **Qwen3 1.7B Q3_K_M**（939,539,008 B），极速备选 **Qwen3 0.6B Q4_K_M**（396,705,472 B）。未下载模型、非 arm64-v8a 或推理失败时自动回退 1.063 离线规则。

## 1. 方案与体积取舍

| 项目 | 1.063 | 1.10 | 说明 |
| --- | --- | --- | --- |
| 评论区分析模型 | 离线规则（预留 `TextAnalysisBackend` 接口） | llama.cpp 本地 GGUF + 自动回退离线规则 | 独立文字分析大模型，完全离线 |
| APK 是否内置 GGUF | 否 | 否 | 模型按需下载或用户导入，避免安装包膨胀到 1 GB 级 |
| 原生运行时 | OCR 库（arm64-v8a / armeabi-v7a） | 新增 `libomni_llm.so`（仅 arm64-v8a，已 strip） | 7,406,296 B（约 7.4 MB） |
| 字体 | 仅 Noto Sans SC 一套 | 保持一套 | 不动字体，不靠字体填充体积 |
| 本地 APK | 49,189,343 B | 56,636,053 B | 较 1.063（49,189,343 B）增加 7,446,710 B（+15.1%），其中 `libomni_llm.so` 7,406,296 B 占增量 99.5%，字体/OCR 模型未变，未包含 GGUF |
| JVM 单测 / Lint | 232 / 0 error 64 warning | 245 / 0 error 68 warning | 见第 5 节 |

**为什么模型不打包进 APK**：1.7B Q3_K_M 为 896 MiB，0.6B Q4_K_M 为 378 MiB，打进 APK 会让安装包增加数百 MB 到近 1 GB，且多数用户不需要同时保留两个模型；应用内「本地模型管理」支持断点续传、多源回退、SHA-256 校验、删除与本地 GGUF 导入，做到「APK 只带最小运行时，模型按需获取」。

## 2. 实现架构

### 2.1 原生推理与 JNI

- 上游固定 `ggml-org/llama.cpp` 提交 `02c61cb395bddf6fd516077b73d95982cfd18b29`（MIT），NDK r27d 编译；CMake 选项：`BUILD_SHARED_LIBS=OFF`（静态链接进单个 `.so`）、`GGML_OPENMP=OFF`、`GGML_LLAMAFILE=OFF`、`GGML_NATIVE=OFF`、`LLAMA_OPENSSL=OFF`、`GGML_CPU_KLEIDIAI=OFF`，关闭 common/tools/examples/tests/server，仅链接 `llama` 与 ggml CPU 后端。
- 源码在 `android/llama-jni/`：`llama_engine.{h,cpp}` 负责加载模型、分词、GBNF 语法采样与逐 token 生成；`omni_llm_jni.cpp` 提供 `LlamaBridge` 的 `nativeInit/nativeLoad/nativeGenerate/nativeFree`；`build-android.sh` 可复现构建。
- **JNI 字符编码修复**：Android JNI 的 `GetStringUTFChars/NewStringUTF` 使用 Modified UTF-8（emoji 等增补字符按 CESU-8 编码），直接传给 llama.cpp 词表/JSON 解析会乱码或被 CheckJNI 拒绝；1.10 显式用 `GetStringChars` + UTF-16 → 标准 UTF-8，输出用 UTF-8 → UTF-16 + `NewString`。
- `LlamaBridge.ensureLoaded()` 静默加载失败；32 位设备、x86 模拟器或库缺失时 `NativeLlamaRuntime.isSupported()` 返回 false，不影响提取、OCR 与文档工具。

### 2.2 模型管理、下载与界面

| 类 | 职责 |
| --- | --- |
| `LocalModelCatalog` | 固定两个模型规格：`qwen3-1.7b-q3km`（896 MiB，SHA-256 `8070f21b…`）、`qwen3-0.6b-q4km`（378 MiB，SHA-256 `ac2d9771…`）；下载源顺序 ModelScope → hf-mirror → HuggingFace |
| `LocalModelStore` | 应用私有目录 `files/models/<id>/`、GGUF 魔数校验、SHA-256、字节数校验、大小格式化 |
| `LocalModelDownloader` | 纯 Java HTTPS：手动跟随最多 6 跳重定向、`Range: bytes=N-` 断点续传、HTTP 416 处理后清零重试、404/403/502/503 切换下一源、半途断流保留 `.part` 续传、SHA-256 校验、原子替换、取消 |
| `LocalModelManager` | 全局下载/导入状态机、当前模型偏好、进度监听、删除后自动修复当前模型；下载/导入在后台线程继续，离开页面不中断 |
| `LocalModelActivity` | 浅色高可读界面：当前分析引擎状态、两个模型卡片（大小/量化/SHA 固定/状态/进度/下载或继续/取消/设为当前/删除）、导入本地 GGUF 卡片 |
| `CommentAnalysisActivity` | 新增模型状态行与「本地模型管理」入口；抓取完成后若本地模型可用，提示「正在调用本地文字分析大模型（约需 20–60 秒）…」，随后由 `TextAnalysisEngine` 调度模型并在结束/失败时回退离线规则 |

### 2.3 提示词、GBNF 语法与输出后处理

- **`LocalPromptBuilder`**：按 `TextAnalysisContract.buildRequest` 的点赞降序抽样最多 24 条评论；单条 ≤140 字、总计 ≤1400 字；Qwen3 使用 ChatML 并在 assistant 起始追加空 `<think>\n\n</think>\n\n`（非思考模式）；Qwen2.5 不追加。动态数量约束：
  - 样本 ≥12 条：3–4 个主题；6–11 条：2–3 个；3–5 条：1–2 个；1–2 条：1 个；
  - highlights 1–3 条（≥3 条样本时 3 条）；suggestions ≥2 条样本时 2 条；questions 仅在样本中存在明显疑问句时强制 1–3 条，否则允许空数组。
- **`LocalGrammar`**：GBNF 语法强制输出 7 字段 JSON（summary / sentiment / topics / highlights / questions / suggestions / risk_flags），并限制主题/数组数量、字符串长度（summary 24–80、topicsum 12–40、label 2–8、key 1–8、q 2–28、s32 2–32、s24 2–24、cnt 0–99）、证据格式 `"#1".."#99"`；规则名不含下划线。
- **`LocalOutputPostProcessor`**：
  - 情感：计数或比例统一归一化为三比例；**优先保留模型显式 overall**，仅当显式非 mixed 但正、负比例均 ≥20% 时纠正为 mixed，显式缺失/非法时才由比例推导（Round 2 实测发现直接用计数推导 overall 会降低准确率）；
  - 主题与证据：按关键词、主题名/摘要 2-gram 与原评论匹配度打分重排，只保留得分 ≥2.0 的评论（最多 2 条），输出 `#编号「原句摘录」`，优先保留模型已引用且相关的评论；
  - 提问：优先从评论原句切分抽取真实疑问句（含 `?/？/吗/怎么/多少/多久/哪/能不能/有没有/是否/如何/值不值` 等），过滤“把陈述观点改成问句”的模型提问；
  - 高亮/建议/风险：去重、限长、补齐；风险过滤纯数字与无意义符号；`LEADING_REF` 只剥离真正的 `#编号 [赞X] @作者：` 前缀，修复把“3999 起步…”截成“9 起步…”的真实缺陷；
  - 提示词泄漏：主题 label 为“3到4个主题/讨论主题”等时，用该主题第一个关键词或摘要开头替换。
- **`LocalTextAnalysisBackend`**：实现 `TextAnalysisBackend`；句柄缓存 + 按路径/大小/mtime 重载；上下文 2048、max tokens ≤720、线程 `min(4, max(2, cores/2))`、temperature 0.2 / top_k 40 / top_p 0.9 / min_p 0.05 / repeat_penalty 1.1 / seed 42；`isAvailable()` 与 `analyze()` 共用同一把锁，避免删除模型时释放正在推理的句柄；异常抛 `IOException` 交由 `TextAnalysisEngine` 回退。

## 3. 多轮实测对比

> 测试环境：Linux x86_64 2 核主机，`omni_cli_host`（与 Android JNI 共用同一份 `llama_engine.cpp` 与推理参数）+ 编译后的真实 Java `LocalOutputPostProcessor` 临时 JVM harness。**全部是主机数据，不是 Android 真机实测**；耗时含模型加载，且与构建/其他任务共享 CPU，仅用于同轮相对比较。

### 3.1 评测集与轮次

- **数据集**：`docs/model_bench_1.10/dataset.json`，6 个中文评论场景 × 24 条评论（phone_review、ielts_study、drama_review、food_explore、game_update、travel_city），含参考情感、参考主题词组与参考提问词组。
- **Round 0（探索性提示词/语法实验，不作正式均分）**：比较 A_base15 / B_v2full24 / C_fewshot24、D_counts / E_counts_ex / F_counts_strict 与 schema4/5/6。观察到：
  - Qwen2.5-0.5B / Qwen3-0.6B 即使加 GBNF 语法，早期仍出现照搬提示词数量描述、内容前后不一致、evidence 错引，以及非法情感比例、风险字段乱填；
  - few-shot（E）会被 1.5B 整段照抄；无示例且无数量约束（D）时 1.5B 只输出 1 个主题；
  - 最终固定 **F_counts_strict + schema6**：不写示例、以计数约束配合动态 GBNF 强制数量，再由后处理修正结构与内容。
- **Round 1（6 模型 × 3 场景 = 18 次推理）**：phone_review / ielts_study / drama_review 横向对比。
- **Round 2（同一 18 份原始输出经真实 Java 后处理前后对比）**：重新评分并汇总。
- **Round 3（推荐模型补充验证）**：对 Qwen3-1.7B Q3_K_M 在其余 3 个场景（food_explore / game_update / travel_city）补充原始→后处理对比，检查跨领域稳定性（不计入 3 场景均分）。

### 3.2 Round 1 + Round 2：模型横向对比（3 场景平均）

| 模型 | 模型体积（MiB） | 原始综合分 | 后处理后综合分 | 平均耗时* | 主题召回 | 提问召回（前→后） | 提问精度（前→后） | 证据接地（前→后） |
| --- | ---: | ---: | ---: | ---: | ---: | --- | --- | --- |
| **Qwen3-1.7B Q3_K_M（推荐）** | 896 MiB | **78.0** | **79.8** | 79.0 s | **0.74** | 0.34 → 0.40 | 0.78 → 0.89 | 0.96 → 1.00 |
| Qwen3-0.6B Q4_K_M（极速） | 378 MiB | 72.5 | 78.0 | 68.8 s | 0.70 | 0.26 → 0.40 | 0.83 → 0.89 | 0.62 → 1.00 |
| Qwen3-0.6B Q3_K_M | 331 MiB | 70.9 | 78.0 | 61.4 s | 0.61 | 0.29 → 0.40 | 0.61 → 0.89 | 0.44 → 1.00 |
| Qwen2.5-1.5B-Instruct Q4_K_M | 940 MiB | 62.5 | 76.0 | 87.9 s | 0.57 | 0.19 → 0.40 | 0.33 → 0.89 | 0.42 → 1.00 |
| Qwen2.5-0.5B-Instruct Q4_K_M | 379 MB | 62.8 | 77.5 | 32.7 s | 0.65 | 0.00 → 0.40 | 0.00 → 0.89 | 0.46 → 1.00 |
| Qwen2.5-0.5B-Instruct Q4_0 | 337 MiB | 57.7 | 77.3 | 27.6 s | 0.61 | 0.17 → 0.40 | 0.56 → 0.89 | 0.14 → 1.00 |

\* 耗时为主机 CLI 平均单次耗时（3 场景），含模型加载；测试期间与 Gradle 构建/其他进程共享 2 核 CPU。原始综合分含提示词泄漏扣分；`results_round1_models.json` 保留未扣分版本，以 `results_round2_compare.json` 为准。

**选型解读**：
- **Qwen3-1.7B Q3_K_M** 原始综合分最高（78.0）、主题召回最高（0.74）、原始证据接地 0.96，且 3 个场景都能稳定产出完整主题、可执行建议和风险提示；896 MiB 比 Qwen2.5-1.5B Q4_K_M（940 MiB）更小。选择它为**推荐模型**。
- **Qwen3-0.6B Q4_K_M** 原始分 72.5、378 MiB、速度更快（68.8s），适合内存较小或只看摘要/快速分析的机型，作为**极速备选**；其原始证据接地（0.62）与主题召回（0.70）低于 1.7B，质量差距明显但后处理后可达到 78.0。
- **Qwen2.5-0.5B / 1.5B 不建议**：0.5B 原始分 57.7–62.8，抽查发现经常复述标题、把标题当提问、编造论点，即使后处理把结构指标补齐，摘要与主题内容仍明显更差；1.5B 模型最大、最慢（87.9s），原始分仅 62.5，且出现 neutral/positive 情感误判。后处理后的综合分因证据/提问被统一修正而压缩了差距，故选型以**原始分 + 逐条人工抽查**为准。

### 3.3 Round 2：后处理前后汇总（18 份输出）

| 指标（0–1，除综合分） | 原始输出 | 后处理后 | 变化 |
| --- | ---: | ---: | ---: |
| 综合分（0–100） | 67.4 | 77.7 | **+10.3** |
| JSON / Schema / 比例和合法 | 1.00 / 1.00 / 1.00 | 1.00 / 1.00 / 1.00 | 0 |
| 情感整体标签准确率 | 0.611 | 0.667 | +0.056 |
| 主题召回 / 精度 | 0.647 / 0.958 | 0.647 / 0.958 | 0 |
| 提问召回 | 0.209 | 0.400 | **+0.191** |
| 提问精度 | 0.519 | 0.889 | **+0.370** |
| 证据编号有效率 | 0.938 | 1.000 | +0.062 |
| 证据接地率 | 0.507 | 1.000 | **+0.493** |
| 代表性观点接地率 | 0.778 | 0.778 | 0 |

后处理不会改变主题内容（所以主题召回/精度不变），主要贡献是：把证据编号修正到真正谈到该主题的评论并附上原句（接地 0.507 → 1.000，编号有效 0.938 → 1.000）；从评论原句抽取真实提问（提问召回 +0.191、精度 +0.370）；保留正确显式情感并把 1.5B 的两个 neutral 误判纠正为 mixed。**Round 2 还暴露并修复了 3 个真实后处理缺陷**：① `new JSONArray(JSONArray)` 在 JVM/Android `org.json` 上抛异常 → 直接放入证据数组；② 用估计条数推导 overall 反而降低准确率 → 保留显式 overall；③ `LEADING_REF` 把以数字开头的正文截断、提示词泄漏标签与 `]1`/`[]` 等垃圾风险项未过滤 → 已补测试与修复。

### 3.4 Round 3：推荐模型跨领域补充验证

对推荐模型 Qwen3-1.7B Q3_K_M 在正式 3 场景之外补跑 food_explore / game_update / travel_city，原始输出仍用同一真实 Java 后处理重算（原始输出保存在 `docs/model_bench_1.10/outputs/round1_extra/`，逐条对比在 `results_round2_extra.json`；不计入 18 次横向均分）：

| 场景 | 原始综合分 | 后处理后 | 变化 | 提问召回（前→后） | 提问精度（前→后） | 证据接地（前→后） | 耗时 |
| --- | ---: | ---: | ---: | --- | --- | --- | ---: |
| food_explore（参考情感 mixed） | 76.63 | 85.71 | +9.08 | 0.25 → 0.50 | 0.33 → 1.00 | 0.75 → 1.00 | 133.1 s* |
| game_update（参考情感 negative） | 71.85 | 70.40 | **-1.45** | 0.60 → 0.40 | 0.67 → 0.67 | 0.75 → 1.00 | 75.2 s |
| travel_city（参考情感 positive） | 66.25 | 76.58 | +10.33 | 0.00 → 0.33 | 0.00 → 1.00 | 1.00 → 1.00 | 66.8 s |
| 3 场景平均 | 71.58 | 77.56 | +5.99 | 0.28 → 0.41 | 0.33 → 0.89 | 0.83 → 1.00 | 91.7 s |

\* food_explore 与 Gradle 干净构建并发运行，耗时偏高，不可与其余两次直接比较。

**补充验证暴露的问题（如实记录，未掩盖）**：
1. **情感标签“mixed”偏置**：1.7B 在这 3 个场景全部输出 `mixed`；food_explore（参考 mixed）判对，game_update（参考 negative）与 travel_city（参考 positive）判错；3 个正式场景中也只有 phone_review / drama_review（参考 mixed）判对、ielts_study（参考 positive）判错。即 6 个场景情感仅 3/6 正确。原因是模型给出的正/中/负计数近似均匀（如 travel_city 12/10/2、game_update 10/12/12），并非按评论真实占比统计，后处理无法在不作弊的前提下可靠纠正；这是 1.7B 小模型的能力限制，后续版本可通过更强提示词/更明确的分类步骤改进。
2. **game_update 后处理分数 -1.45**：实体证据接地 0.75 → 1.00，但提问抽取以“高赞评论原句”优先并取前 3 条，替换掉了模型原始提问中命中“充值不到账”等参考提问组的句子，使该场景提问召回 0.60 → 0.40；整体 3 场景平均提问召回仍从 0.28 提升到 0.41、精度 0.33 → 0.89，因此保留当前策略，但记录该单场景回退作为后续优化点（合并规则问题与已接地模型问题）。
3. 除上述情感与单场景提问外，1.7B 在 6 个场景均能输出结构合法的 JSON、4 个主题与有信息量的建议；主题召回 6 场景平均约 0.75，证据接地经后处理全部达到 1.00。

### 3.5 下载源校验

- 三个下载源均用 Range `0-15` 校验返回 GGUF 魔数 `GGUF` 与完整 `Content-Length`：ModelScope / hf-mirror / HuggingFace 返回的字节数与 `LocalModelCatalog` 固定规格一致；`x-linked-etag`/文件 SHA-256 与目录固定值一致。
- 下载器 JVM 测试覆盖：404 源回退、半途断流保留分片并通过 Range 从断点续传完成、302 重定向后继续 Range、URL 错误/无下载源、取消、SHA-256 不匹配拒绝且不留下目标文件。

## 4. 测试与缺陷修复记录

- **测试**：JVM 单测 **245/245** 通过（`V110LocalModelTest` 11 项 + `V110ReleaseTest` 10 项 + 既有 1.063/1.062 等回归）；Lint **0 error / 68 warning**；clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。
  - `V110LocalModelTest` 覆盖：GBNF 动态数量/无下划线规则名、提示词 24 条/140 字/1400 字预算与 Qwen3 空 think 格式、后处理情感计数归一化与显式 overall 优先、证据修复带原句、真实疑问句抽取、`#编号 [赞X] @作者：` 前缀清理（保留“3999 起步…”）、提示词泄漏标签替换、`]1`/`[]` 垃圾风险过滤、Fake `LlamaRuntime` 端到端与句柄复用/模型移除释放、推理异常回退离线规则并写入报告、目录/存储/GGUF 魔数、下载器多源回退+Range 续传+重定向+SHA 拒绝。
  - `V110ReleaseTest` 断言版本 `1.10/34`、原生库 ELF AArch64 且 5–10 MB、JNI 源码使用 `GetStringChars`/`NewString`、模型目录固定尺寸/SHA、模型管理界面/下载器/后处理接线、单字体与 tessdata_best、WPS 文档工作台和 API Key 检查。
- **首轮测试发现的问题**：
  1. `LocalOutputPostProcessor` 证据数组 `new JSONArray(evidence)` 在 JVM 测试中抛 `JSONArray initial value should be a string or collection or array`（Android `org.json` 亦不应依赖复制构造）→ 改为 `out.put("evidence", evidence)`；
  2. 后处理 `LEADING_REF` 误截断以数字开头的正文（如“3999 起步…”→“9 起步…”），同时修复提问/高亮中同类风险；
  3. 用模型估计条数推导 overall 会把原本判对的情感改错，降低 18 份输出的情感准确率 → 改为优先显式 overall、仅正负均 ≥20% 时改判 mixed；
  4. 0.5B 照搬提示词“3到4个主题”标签、输出 `]1`/`[]` 垃圾风险项 → 增加主题标签清洗与有意义文本过滤；
  5. `LocalTextAnalysisBackend.isAvailable()` 与 `analyze()` 锁对象不一致，删除模型时可能释放正在推理的句柄 → 统一到同一把锁；
  6. JNI 原使用 Modified UTF-8 的 `GetStringUTFChars/NewStringUTF`，评论或输出中的 emoji 存在乱码/CheckJNI 风险 → 改为显式 UTF-16 ↔ 标准 UTF-8 转换并重新编译原生库。
- **本地 debug APK**：56,636,053 字节（约 54.01 MiB / 56.64 MB），SHA-256 `1529ef4dc2275b4e42d23e184d9231f3b7acd0ec85cbb47fd01abb04dcd04322`；`aapt2` 确认 `package='com.douyin.extractor' versionCode='34' versionName='1.10'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`；本地 debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`。
- **GitHub Actions 发布**：GitHub Actions `Android APK` run #64（2m 41s）已发布 `v1.10` 并刷新 `android-debug`，CI APK 56,636,053 字节、SHA-256 `0e4a84c87a2543701dddef7ed3df66cc8ff0215147bb4e2be2902ebe4adf1ff8`、证书 SHA-256 `d6a98302753c014151d18a00bb7a46d7a272e6ab3b896c6860cf0d56dbeba5f1`。

## 5. 验证边界与已知限制

- 当前环境无 Android 模拟器/真机，**未执行设备端仪器测试与真机 JNI 端到端推理**；本地模型 JNI 通过 NDK r27d 编译/链接成功、ELF AArch64 静态检查、JVM 单测与主机同源 `llama_engine.cpp` 推理验证，并未在手机上实测加载 1.7B 模型（内存较大的机型更稳妥）。32 位设备、x86 模拟器或 arm64 但内存不足时会自动回退离线规则并在报告中说明。
- 模型下载源（ModelScope / hf-mirror / HuggingFace）是第三方服务，网络不可达或被限流时需重试或改用「导入 GGUF 文件」；模型不随 APK 分发，首次使用需联网下载或自备 GGUF。
- 模型质量数据为 2 核 x86_64 Linux 主机 CLI + 临时 JVM harness（调用真实 Java 后处理）结果，**不是手机性能**；2 核主机单次耗时 27–88 秒（含模型加载），手机上预计更长，且受内存、CPU 调度与温控影响。评分指标为词面/结构指标，不能完全代表语义质量；报告同时给出逐条抽查与选型解释。
- 小模型仍可能编造评论中没有的观点、遗漏长尾主题或给出泛泛建议；1.10 通过 GBNF 语法、后处理证据重排与显式回退保证结构可靠，但不保证每次分析都完美。1.7B Q3_K_M 896 MiB 对低内存机型不友好，可改用 0.6B Q4_K_M 或离线规则。
- 1.10 其他模块（提取、OCR、文档工作台、评论区抓取）未改变行为；既有验证边界（无真机、YouTube 真网 503、平台页面结构变化等）继续适用。

## 6. 可追溯数据文件

位于 `docs/model_bench_1.10/`：

- `dataset.json`：6 场景 × 24 条评论与参考标签
- `schema6.gbnf`、`prompts/F_counts_strict__*.txt`：正式评测提示词与语法
- `outputs/round1_models/*.txt`：18 份模型原始输出
- `results_round1_models.json`：Round 1 原始指标（未扣提示词泄漏分）
- `results_round2_compare.json`：18 份输出原始 / 后处理逐条对比（含未扣/扣分标记）
- `benchmark_summary_1.10.json`：模型与总体汇总
- `methodology.md`：评测方法、指标定义与局限
- `eval_bench.py`、`eval_bench2.py`、`run_bench.py`、`summarize_bench.py`：评测脚本（不包含任何密钥）

> 说明：`docs/model_bench_1.10/` 中的耗时与分数为主机评测记录，不是 CI 或真机测试报告。
