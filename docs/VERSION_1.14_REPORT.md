# Omni 1.14 交付报告：本地大模型下载目录扩展为 8 个 GGUF 模型

- 版本：`1.14`（`versionCode 38`）
- 包名 / 显示名：`com.douyin.extractor` / `Omni`（保持不变）
- 发布日期：2027-01-02
- 需求原文：`多提供几个大模型下载，1.14`

## 一、实现结果

在原有 2 个模型基础上新增 6 个可下载 GGUF 模型，共 **8 个**；APK 仍不内置任何 GGUF 模型，不增加字体、原生库或第三方依赖。

| 模型 | ID | 量化 | 大小 | 定位 / 说明 | 下载源 |
| --- | --- | --- | --- | --- | --- |
| Qwen3 1.7B | `qwen3-1.7b-q3km` | Q3_K_M | 939,539,008 B（896 MB） | 推荐；1.10 基准综合分最高（78.0，后处理 79.8） | ModelScope / hf-mirror / HuggingFace |
| Qwen3 0.6B | `qwen3-0.6b-q4km` | Q4_K_M | 396,705,472 B（378 MB） | 极速轻量；低内存或只看摘要与主题 | 同上 |
| **Qwen3 4B**（新增） | `qwen3-4b-q3km` | Q3_K_M | 2,075,618,592 B（1.93 GB） | 更大参数；建议 8GB+ 内存，未纳入 1.10 基准 | 同上（unsloth/Qwen3-4B-GGUF） |
| **Qwen3 4B**（新增） | `qwen3-4b-q4km` | Q4_K_M | 2,497,281,312 B（2.33 GB） | 更高精度；建议 8GB+ 内存，预留 3GB+ 空间 | 同上（unsloth/Qwen3-4B-GGUF） |
| **Qwen3 8B**（新增） | `qwen3-8b-q3km` | Q3_K_M | 4,124,161,856 B（3.84 GB） | 旗舰参数；建议 12GB+ 内存，加载与生成明显更慢 | 同上（unsloth/Qwen3-8B-GGUF） |
| **Qwen2.5 3B**（新增） | `qwen2.5-3b-q4km` | Q4_K_M | 2,104,932,768 B（1.96 GB） | 均衡；非 Qwen3 思考模型，建议 6GB+ 内存，未纳入 1.10 基准 | 同上（Qwen/Qwen2.5-3B-Instruct-GGUF） |
| **Qwen2.5 1.5B**（新增） | `qwen2.5-1.5b-q4km` | Q4_K_M | 1,117,320,736 B（1.04 GB） | 兼容备选；1.10 综合分约 62.5，低于 Qwen3 1.7B | 同上（Qwen/Qwen2.5-1.5B-Instruct-GGUF） |
| **Qwen2.5 0.5B**（新增） | `qwen2.5-0.5b-q4km` | Q4_K_M | 491,400,032 B（469 MB） | 极轻尝鲜；1.10 实测易复述标题或编造论据，不建议作主力 | 同上（Qwen/Qwen2.5-0.5B-Instruct-GGUF） |

### 新增模型的固定 SHA-256

| 模型 | 文件名 | SHA-256 |
| --- | --- | --- |
| Qwen3 4B Q3_K_M | `Qwen3-4B-Q3_K_M.gguf` | `e78ff54a67f3b3f57e637fbf0770d5b73c1e215ea7c0153980f1e8140c2b2486` |
| Qwen3 4B Q4_K_M | `Qwen3-4B-Q4_K_M.gguf` | `f6f851777709861056efcdad3af01da38b31223a3ba26e61a4f8bf3a2195813a` |
| Qwen3 8B Q3_K_M | `Qwen3-8B-Q3_K_M.gguf` | `4924cf38a3b3c4b27ead5ccb93e27027f9418738506ac50a24a70dfe8581a007` |
| Qwen2.5 3B Q4_K_M | `qwen2.5-3b-instruct-q4_k_m.gguf` | `626b4a6678b86442240e33df819e00132d3ba7dddfe1cdc4fbb18e0a9615c62d` |
| Qwen2.5 1.5B Q4_K_M | `qwen2.5-1.5b-instruct-q4_k_m.gguf` | `6a1a2eb6d15622bf3c96857206351ba97e1af16c30d7a74ee38970e434e9407e` |
| Qwen2.5 0.5B Q4_K_M | `qwen2.5-0.5b-instruct-q4_k_m.gguf` | `74a4da8c9fdbcd15bd1f6d01d621410d31c6fc00986f5eb687824e7b93d7a9db` |

### 代码改动

- `LocalModelCatalog`：新增 6 个 `ModelSpec`（三路下载 URL、精确字节数、固定 SHA-256、定位描述）；`sizeLabel()` 在 ≥1 GiB 时显示 `GB`（两位小数），`896 MB` / `378 MB` 保持不变；类注释更新为 8 个模型。
- `LocalModelActivity`：顶部说明动态使用 `LocalModelCatalog.all().size()`，写明 8 个模型与内存/存储提示；导入卡说明补充 Qwen2.5 与 Qwen3 非思考模式文件名规则。
- `LocalPromptBuilder`：无需改动。Qwen3 文件名自动追加空 `<think>` 非思考块，Qwen2.5 不追加、直接 ChatML 输出 JSON；`LocalModelCatalogTest` 对 8 个模型逐一校验。
- 版本：`android/app/build.gradle` 升至 `versionCode 38`、`versionName "1.14"`。
- 测试：`V113ReleaseTest` → `V114ReleaseTest`（11 项，版本断言改为 1.14/38）；新增 `LocalModelCatalogTest` 5 项；`V110LocalModelTest` 等保留。

### 下载源核验

- HuggingFace API（`/api/models/<repo>/tree/main?recursive=true&expand=true`）读取 6 个新增文件的精确 `size` 与 `lfs.oid`（即 SHA-256）。
- 对三路 URL（`modelscope.cn` / `hf-mirror.com` / `huggingface.co`）执行 HEAD 或 Range `0-7` 请求：均返回 HTTP 200 / 206；ModelScope 返回 `Content-Range: bytes 0-7/<与 HF 相同的字节数>`，且 8 字节文件头为 `47 47 55 46 03 00 00 00`（`GGUF` 魔数 + 版本 3）；hf-mirror / HuggingFace 返回相同 `Content-Length`。
- 下载继续由 `LocalModelDownloader` 处理 HTTPS 重定向、Range 断点续传、三源自动回退、SHA-256 校验与 `.part` 原子改名。

## 二、验证结果（本地 clean 构建）

- **JVM 单测**：**261/261** 通过（0 failures / 0 errors / 0 skipped）。
  - 新增 `LocalModelCatalogTest` 5 项：8 个唯一模型与唯一推荐标记、每个模型描述/文件大小/64 位 SHA-256/三路 HTTPS 源与文件名匹配、GB/MB 尺寸标签、6 个新模型精确大小与 SHA-256、Qwen3 与 Qwen2.5 提示词模式。
  - `V114ReleaseTest` 11 项与 `V110LocalModelTest` 等既有测试全部通过（1.13 单 Activity 内嵌切换、1.12 工具箱/预览/浏览器、1.10 本地模型下载/提示词/语法/后处理/后端、1.062 WPS/OCR 回归）。
- **Lint**：**0 error / 88 warning**。
- **编译**：clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，1m 32s）。
- **本地 debug APK**：
  - 大小：**56,666,413 字节**（约 54.04 MiB / 56.67 MB；较 1.13 的 56,662,321 B 增加 4,092 B，约 +0.007%）。
  - SHA-256：`38ac1a97d3490a3712bf78eadf1bff9e2a22d88431f1ae67f04f0c832b25262c`
  - debug 证书 SHA-256：`6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`
  - `aapt2 dump badging`：`versionCode='38'`、`versionName='1.14'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`。
  - APK 内关键资产未变：`NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B。
- **GitHub Actions 发布**：`Android APK` run #68（2m 31s）成功，发布 `v1.14` 并刷新 `android-debug`；CI APK 56,666,413 字节（与本地 clean 构建大小一致，签名/时间戳不同故哈希不同）、SHA-256 `e3efb284fa933741efc6a985d73e713773cc22bb33573551c207fee7027ab664`、debug 证书 SHA-256 `89e0bc0c059bb662f200e80df55b0b52a8fdfd9ddce2d728e97363f7b9d6f3b0`；`aapt2` 确认 `versionCode='38'`、`versionName='1.14'`、`application-label:'Omni'`；发行资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.14/douyin-image-extractor-1.14.apk`。

## 三、验证边界

- 当前环境无 Android 模拟器 / 真机，**未执行设备端仪器测试、真机截图/触控与 GB 级模型实际下载/推理验收**；新增模型条目基于官方 LFS 元数据、三路 HTTP 元数据核验、JVM 单测、Lint 与 clean 构建，不声称已完成手机实测。
- Qwen3 4B / 8B 与 Qwen2.5 3B **未纳入 1.10 的 2 核主机基准实测**，定位描述只代表参数量与系列特征，不保证在手机上更快或质量一定更高；6GB / 8GB / 12GB 内存建议为估算值，4B / 8B 模型下载前请确认设备 RAM 与 3–4 GB 以上可用存储。
- Qwen2.5 1.5B / 0.5B 的综合分约 62.5 / 62.8（来自 1.10 主机基准，非手机实测），低于推荐 Qwen3 1.7B Q3_K_M 的 78.0（后处理 79.8）；这两项保留为轻量与系列对比备选，界面描述已如实提示。
- 未在真机实际下载 GB 级新模型，三路下载源当前可达性依赖网络环境；ModelScope / hf-mirror / HuggingFace 的长期可用性不由本项目保证，下载器会在源失败时自动回退。
- 旧 `androidTest` 中依赖旧顶部栏 / 旧 Activity 的运行时用例未运行（仅确认 `compileDebugAndroidTestJavaWithJavac` 通过）；CI 仍只运行 `testDebugUnitTest` / `lintDebug` / `assembleDebug`。
- CI 每次使用新的 Android debug 密钥签名，APK 证书每次不同；从 1.13 或更旧版本升级前需先卸载旧版。
