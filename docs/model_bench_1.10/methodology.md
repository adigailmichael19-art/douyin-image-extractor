# Omni 1.10 本地文字分析大模型评测方法

## 1. 目标与原则

- 目标：在尽量小的 APK 与尽量小的模型体积下，让「评论区分析」得到结构化、可落地、与评论原文一致的中文分析。
- 不把 GGUF 模型打进 APK：APK 只增加已 strip 的 arm64-v8a llama.cpp JNI（`libomni_llm.so`，约 7.4 MB）；模型由用户在应用内「本地模型管理」按需下载（ModelScope → hf-mirror → HuggingFace）或导入本地 GGUF，均离线推理、不上传评论。
- 所有质量与耗时数据均在 Linux x86_64 2 核主机上用 llama.cpp CLI 实测；**不是 Android 真机数据**。CLI 与 Android JNI 共用同一份 `llama_engine.cpp` 推理参数（Qwen3 非思考 ChatML、GBNF 语法、ctx 2048、max_tokens 720、temperature 0.2、top_k 40、top_p 0.9、min_p 0.05、repeat_penalty 1.1、seed 42）。

## 2. 数据集

`dataset.json`：6 个中文评论场景 × 24 条评论（点赞数、作者、正文），每个场景带参考情感（positive/neutral/negative/mixed）、参考主题词组、参考提问词组：

| 场景 | 评论数 | 参考情感 | 主要内容 |
| --- | ---: | --- | --- |
| phone_review | 24 | mixed | 星屿 X7 续航、发热、拍照、价格、快充、广告 |
| ielts_study | 24 | positive | 雅思阅读 7 分经验、单词/刷题/时间分配 |
| drama_review | 24 | mixed | 悬疑剧《雾港》结局反转与逻辑争议 |
| food_explore | 24 | mixed | 老牌牛肉面排队 40 分钟值不值 |
| game_update | 24 | negative | 《星海远征》3.2 更新、新角色强度、回归 |
| travel_city | 24 | positive | 泉州两天一夜路线、踩雷与交通 |

同一轮横向对比统一使用 3 个代表场景（phone_review / ielts_study / drama_review），因为每个 1.7B 推理在 2 核主机上约 70–120 秒；6 个模型 × 3 场景 = 18 次推理。

## 3. 轮次

- **Round 0（探索性单次实测，不进入正式均分）**：对比提示词策略 A_base15 / B_v2full24 / C_fewshot24、D_counts / E_counts_ex / F_counts_strict 与 schema4/5/6。发现 few-shot 会被 1.5B 整段照抄；无示例、无数量约束时模型常只输出 1 个主题；0.5B 即使加语法也频繁照搬提示词标签、情感比例非法或证据错引。最终固定 F_counts_strict + schema6（不写示例、以“必须输出3到4个主题/3条 highlights/1到3条 questions/2条 suggestions”等计数约束 + 动态 GBNF 语法强制 JSON 结构）。
- **Round 1（模型横向对比）**：6 个模型（Qwen2.5-0.5B Q4_0/Q4_K_M、Qwen3-0.6B Q3_K_M/Q4_K_M、Qwen2.5-1.5B Q4_K_M、Qwen3-1.7B Q3_K_M）× 3 场景 = 18 次；原始输出保存在 `outputs/round1_models/`，原始指标 `results_round1_models.json`。
- **Round 2（真实 Java 后处理前后对比）**：把 Round 1 的 18 份原始输出逐份送入 Android 端真实 `LocalOutputPostProcessor`（通过临时 JVM harness 调用编译后的 class，不是 Python 复刻；样本按提示词 `#1..#24` 原顺序传入，保证 evidence 编号与样本对应），再按统一指标重算，得到 `results_round2_compare.json` 与 `benchmark_summary_1.10.json`。Round 2 中发现两个真实问题并修复：① 直接用模型估算的评论条数推导 overall 会把原本正确的情感判错 → 改为优先保留显式 overall、仅正负比例均 ≥20% 时纠正为 mixed；② 0.5B 偶发照搬提示词标签“3到4个主题” → 后处理用主题首个关键词替换。
- **Round 3（推荐模型补充验证）**：Qwen3-1.7B Q3_K_M 在其余 3 个场景（food_explore / game_update / travel_city）补跑，原始输出 `outputs/round1_extra/`，经同一 Java 后处理后写入 `results_round2_extra.json` 与 `benchmark_summary_1.10_extra.json`，不计入 3 场景横向均分。该轮如实记录了模型的 `mixed` 情感偏置与 game_update 单场景提问召回回退。
- **Round 4（体积与运行时验证）**：APK 体积增量、原生库 strip 大小、模型下载源 Range 请求与 SHA-256 校验；JNI UTF-16 ↔ 标准 UTF-8 转换（修复 emoji 等增补字符在 Modified UTF-8 下的乱码风险）。

## 4. 指标定义与综合分

- `json_ok`：输出中能提取出 JSON 对象。
- `schema_ok`：summary、sentiment、topics、highlights、questions、suggestions、risk_flags 七字段齐全、类型正确、sentiment.overall 合法、主题 1–4 个。
- `ratio_sum_ok`：positive/neutral/negative 归一化后比例和为 1（0 或非法计 0）。
- `sent_acc`：`sentiment.overall` 是否等于场景参考情感。
- `topic_recall` / `topic_precision`：模型主题的 label+summary+keywords 是否命中参考主题词组；召回按参考主题组，精度按模型主题数。
- `question_recall` / `question_precision`：模型 questions 命中参考提问词组的比例 / 有效提问占全部提问比例。
- `evidence_valid`：主题 evidence 中引用的 `#编号` 是否在样本编号范围内；`evidence_ground`：所引评论正文是否确实包含该主题关键词/2-gram/参考主题词。
- `highlight_ground`：代表性观点是否能在原评论中找到（原文子串或 2-gram 覆盖率 ≥0.3）。
- 综合分 0–100：
  `100 × (0.10 json + 0.08 schema + 0.06 ratio + 0.10 sent + 0.22 topic_recall + 0.08 topic_precision + 0.16 question_recall + 0.05 question_precision + 0.07 evidence_ground + 0.05 evidence_valid + 0.03 highlight_ground)`，主题数 <3 扣 3 分、questions 为空扣 4 分；出现提示词泄漏标签（如“3到4个主题”）额外扣 20 分（`eval_bench2.py` 起统一使用，Round 1 原始 `results_round1_models.json` 保留未扣分版本，正式对比以 `results_round2_compare.json` 为准）。
- 延迟：主机 CLI 端到端耗时（含模型加载、提示词处理与生成），受 2 核主机并发影响，仅用于同一轮内相对比较，不是手机实测。

## 5. 评分局限

- 关键词组匹配是词面指标，无法完全代表语义质量；因此报告同时给出原始输出抽查结论、后处理前后变化与模型选型理由，不宣称单一分数等于全部质量。
- `evidence_ground` 的方向性：引用编号合法不代表论证一定成立；后处理通过关键词/2-gram/参考主题词重排并附带原句摘录，显著降低“编号合法但答非所问”。
