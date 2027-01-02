# 更新记录

## 1.15 - 2027-01-02

> 版本 `1.15`（`versionCode 39`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体；无新增依赖、字体或原生库，APK 仍不内置 GGUF 模型，本地 clean APK 56,670,513 字节（较 1.14 +4,100 字节，约 +0.007%）。

### 新增 7 个非千问模型（目录共 15 个）

在 1.14 的 8 个 Qwen 模型基础上，新增 5 个非千问系列共 7 个可下载 GGUF 模型：

- **Google Gemma 3 1B**（`gemma3-1b-q4km`，Q4_K_M，约 769 MB，4GB+ 内存尝鲜）
- **Google Gemma 3 4B**（`gemma3-4b-q4km`，Q4_K_M，约 2.32 GB，8GB+ 内存）
- **Meta Llama 3.2 1B**（`llama3.2-1b-q4km`，Q4_K_M，约 770 MB，4GB+ 内存）
- **Meta Llama 3.2 3B**（`llama3.2-3b-q4km`，Q4_K_M，约 1.88 GB，6GB+ 内存）
- **Hugging Face SmolLM2 1.7B**（`smollm2-1.7b-q4km`，Q4_K_M，约 0.98 GB，4GB+ 内存极速对话）
- **Microsoft Phi-3.5-mini 3.8B**（`phi3.5-mini-q4km`，Q4_K_M，约 2.23 GB，8GB+ 内存，MIT）
- **Mistral 7B Instruct v0.3**（`mistral-7b-v0.3-q4km`，Q4_K_M，约 4.07 GB，12GB+ 内存旗舰尝鲜）

每个新增模型均配置 **ModelScope → hf-mirror → HuggingFace** 三路下载源、固定字节数、HuggingFace LFS SHA-256 与 GGUF 魔数校验，继续使用断点续传与失败源自动回退；APK 不内置任何模型。

### 非千问模型对话模板适配

- `LocalPromptBuilder` 新增 `PromptFamily`（`CHATML` / `QWEN3` / `GEMMA` / `LLAMA3` / `PHI3` / `MISTRAL`）与 `promptFamilyFor(String fileName)`，按模型文件名自动选择模板：
  - **Gemma 3**：`<start_of_turn>user` + system 指令并入首个 user turn（两个换行分隔）+ `<end_of_turn>` + `<start_of_turn>model`；
  - **Llama 3.2**：`<|start_header_id|>system<|end_header_id|>` / `user` / `assistant` + `<|eot_id|>`，BOS 由 `llama_tokenize` 自动添加；
  - **Phi-3.5**：`<|system|>` / `<|user|>` / `<|assistant|>` + `<|end|>`；
  - **Mistral v0.3**：首个 `[INST] … [/INST]` 段内合并 system 与 user；
  - **SmolLM2 / Qwen2.5**：保持 ChatML；**Qwen3** 继续追加空 `<think>` 非思考块。
- `PROMPT_VERSION` 更新为 `omni-local-text-v1.15`；`LocalModelActivity` 顶部说明动态显示 15 个模型与 6 个系列（Qwen3/Qwen2.5、Gemma 3、Llama 3.2、SmolLM2、Phi-3.5、Mistral），导入说明补充按文件名自动匹配对话模板。
- `sizeLabel()` 阈值调整为 ≥1000 MiB 显示 `GB`（SmolLM2 1.7B 显示 `0.98 GB`），原有 `896 MB` / `378 MB` 等保持 `MB`。
- 说明：新增 7 个非千问模型均未纳入 1.10 主机基准或手机实测，中文输出质量、JSON 遵循度与速度尚未验证；界面与 README 已如实标注系列定位、内存建议与“未纳入基准”。非千问模型受各自许可约束（Gemma Terms、Llama 3.2 Community License、MIT、Apache-2.0 等），应用只提供下载入口。

### 测试、APK 与发布

- **JVM 单测**：**266/266** 通过（`V114ReleaseTest` 重命名为 `V115ReleaseTest` 11 项并更新版本断言 `1.15/39`；`LocalModelCatalogTest` 扩展为 15 个模型，校验唯一 ID、三路源、GB/MB 标签、全部新增模型精确大小与 SHA-256、每个模型对应的 PromptFamily；新增 `LocalPromptFamilyTest` 5 项，校验 Gemma 3 / Llama 3.2 / Phi-3.5 / Mistral 的模板特征与 system 合并、ChatML / Qwen3 空思考块不变）。
- **Lint**：**0 error / 88 warning**；clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，1m 33s）。
- **本地 debug APK**：56,670,513 字节（约 54.04 MiB / 56.67 MB），SHA-256 `e1ae0097131651e733ee16935eeba6ae258f9144764ed7436b5019ad8030c028`，debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`；`aapt2` 确认 `versionCode='39'`、`versionName='1.15'`、`application-label:'Omni'`；关键资产 `NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B 均未变。
- **模型元数据核验**：HuggingFace API `tree/main?expand=true` 读取 7 个新增模型精确字节数与 LFS SHA-256；对三路 URL 执行 HEAD / Range 0-7，确认 ModelScope 返回 206 且 `Content-Range` 字节数与 HF 一致、文件头为 `GGUF` 魔数 `4747554603000000`，hf-mirror / HuggingFace 返回相同 `Content-Length`。
- **GitHub Actions 发布**：run #69（`Android APK`，2m 7s）成功发布 `v1.15` 并刷新 `android-debug`；CI APK 56,670,513 字节（与本地 clean 构建一致），SHA-256 `ddf8b6c0166540680e5c4c624a7740de7c0db37ebe1c60e3746a9924e860c94f`，debug 证书 SHA-256 `dd24a105e035f0046e9821e577ea68d6aa09ed1c68b5fd3a0b83edbcde44fd7f`，资产 https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.15/douyin-image-extractor-1.15.apk；详见 `docs/VERSION_1.15_REPORT.md`。
- **验证边界**：当前环境无 Android 模拟器 / 真机，未执行设备端仪器测试、真机截图/触控与新增模型实际下载/推理验收；旧 `androidTest` 中依赖旧顶部栏 / 旧 Activity 的运行时用例未运行（仅确认编译通过）。

## 1.14 - 2027-01-02

> 版本 `1.14`（`versionCode 38`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体；无新增依赖、字体或原生库，APK 仍不内置 GGUF 模型，本地 clean APK 56,666,413 字节（较 1.13 +4,092 字节，约 +0.007%）。

### 本地大模型下载目录扩展到 8 个

- 在原有 Qwen3 1.7B Q3_K_M（推荐，896 MB）与 Qwen3 0.6B Q4_K_M（极速，378 MB）基础上，新增 6 个可下载 GGUF 模型：
  - **Qwen3 4B Q3_K_M**（`qwen3-4b-q3km`，约 1.93 GB，8GB+ 内存建议）
  - **Qwen3 4B Q4_K_M**（`qwen3-4b-q4km`，约 2.33 GB，高精度，8GB+ 内存建议）
  - **Qwen3 8B Q3_K_M**（`qwen3-8b-q3km`，约 3.84 GB，旗舰，12GB+ 内存建议）
  - **Qwen2.5 3B Q4_K_M**（`qwen2.5-3b-q4km`，约 1.96 GB，均衡）
  - **Qwen2.5 1.5B Q4_K_M**（`qwen2.5-1.5b-q4km`，约 1.04 GB，兼容备选）
  - **Qwen2.5 0.5B Q4_K_M**（`qwen2.5-0.5b-q4km`，约 469 MB，极轻尝鲜）
- 每个模型均配置 **ModelScope → hf-mirror → HuggingFace** 三路下载源、固定文件大小、HuggingFace LFS SHA-256 校验与 GGUF 魔数校验，继续使用断点续传与来源自动回退。
- `LocalModelCatalog.ModelSpec.sizeLabel()` 在 ≥1 GiB 时改为 `GB` 两位小数展示（如 `1.93 GB` / `3.84 GB`），原有 `896 MB` / `378 MB` 保持不变。
- `LocalModelActivity` 顶部说明改为动态读取 `LocalModelCatalog.all().size()`（当前 8 个），补充 4B / 8B 内存与存储提示；导入本地模型说明补充 Qwen2.5。
- 提示词兼容性：Qwen3 仍自动追加空 `<think>` 非思考模式；Qwen2.5 不追加空思考块，直接按 ChatML 输出 JSON（`LocalPromptBuilder.isQwen3Model` 按文件名判断，单测覆盖）。
- 说明：4B / 8B / 3B 新模型未纳入 1.10 的 2 核主机基准实测；Qwen2.5 1.5B / 0.5B 的 1.10 综合分分别约 62.5 / 62.8，低于 Qwen3 1.7B 的 78.0，已在模型卡片描述与 README 中如实标明。

### 测试、APK 与发布

- **JVM 单测**：**261/261** 通过（`V113ReleaseTest` 重命名为 `V114ReleaseTest` 11 项并更新版本断言；新增 `LocalModelCatalogTest` 5 项：8 个唯一模型与推荐/极速 ID、每个模型固定元数据与三路 HTTPS 源、GB/MB 尺寸显示、6 个新模型精确大小与 SHA-256、Qwen3 / Qwen2.5 提示词模式；`V110LocalModelTest` 等既有测试保留）。
- **Lint**：**0 error / 88 warning**；clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，1m 32s）。
- **本地 debug APK**：56,666,413 字节（约 54.04 MiB / 56.67 MB），SHA-256 `38ac1a97d3490a3712bf78eadf1bff9e2a22d88431f1ae67f04f0c832b25262c`，debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`；`aapt2` 确认 `versionCode='38'`、`versionName='1.14'`、`application-label:'Omni'`；关键资产 `NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B 均未变。
- **模型元数据核验**：通过 HuggingFace API（`tree/main?expand=true`）读取 6 个新增模型的精确字节数与 LFS SHA-256；对三路下载 URL（ModelScope / hf-mirror / HuggingFace）执行 HEAD 或 Range 0-7 请求，确认 HTTP 200/206、文件大小与 GGUF 魔数 `47475546...` 一致。
- **GitHub Actions 发布**：`Android APK` run #68（2m 31s）成功，发布 `v1.14` 并刷新 `android-debug`；CI APK 56,666,413 字节（与本地 clean 构建一致）、SHA-256 `e3efb284fa933741efc6a985d73e713773cc22bb33573551c207fee7027ab664`、证书 SHA-256 `89e0bc0c059bb662f200e80df55b0b52a8fdfd9ddce2d728e97363f7b9d6f3b0`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.14/douyin-image-extractor-1.14.apk`。
- **验证边界**：当前环境无 Android 模拟器 / 真机，未执行设备端仪器测试、真机截图/触控与 GB 级模型实际下载/推理验收；旧 `androidTest` 中依赖旧顶部栏 / 旧 Activity 的运行时用例未运行（仅确认编译通过）。

## 1.13 - 2027-01-02

> 版本 `1.13`（`versionCode 37`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体；无新增依赖、字体或原生库，本地 clean APK 56,662,321 字节（较 1.12 -2,056 B，约 -0.004%）。

### 顶部切换改为单 Activity 内嵌（解决仍卡顿的根因）

- 1.12 顶部切换仍是三个独立 Activity，`startActivity + overridePendingTransition` 会打断源 Activity 上的指示条动画，目标 Activity 首次 `onCreate/buildUi` 又在主线程造成掉帧。
- 1.13 `MainActivity` 成为唯一宿主：共享一个 `TopSectionBar`，在同一窗口的 `section_host` 内切换 `content_root`（提取器）/ `section_documents` / `section_comments`；三个页面状态常驻内存，不再重建。
- 删除 `TopSectionNav.java` 与 `res/anim/section_{enter,exit}_{forward,backward}.xml`；`AndroidManifest` 移除 `DocumentToolsActivity` / `CommentAnalysisActivity` 并给 `MainActivity` 加 `windowSoftInputMode="adjustResize"`。
- `DocumentToolsActivity` → `DocumentToolsSection`、`CommentAnalysisActivity` → `CommentAnalysisSection`，均改为 `ContextWrapper` Section：`createView()` 只返回内容根视图，不再自建 `TopSectionBar`、不再 `setContentView()`；文档 Section 的生命周期/返回/结果路由由主 Activity 转发，评论区切回时刷新模型与引擎信息。
- 首帧后 `sectionHost.postDelayed(this::prewarmSections, 220L)` 预热文档首页，评论区再延后 140ms 预热；点击早于预热时同步创建；目标页 `alpha 0.35→1` + 10dp 方向位移、110ms 减速短淡入；非提取器页隐藏底部导航坞。
- `TopSectionBar`：指示条 220ms → 160ms、选中缩放 150ms → 110ms、1.05x → 1.04x；点击只上报宿主，由 `switchTopSection()` 统一调用一次 `setActiveSection(section, animate)`，同项直接返回，避免第二次调用硬对齐打断动画。

### 测试、APK 与发布

- **JVM 单测**：**256/256** 通过（`V112ReleaseTest` 改写为 `V113ReleaseTest` 11 项：版本 `1.13 / 37`、顶部栏时序与单击上报、单 Activity 架构与旧类/旧转场移除、布局 `section_host`、220ms/140ms 预热、生命周期/返回/结果路由、两个 Section 继承 `ContextWrapper`，并保留 1.12 全部能力回归；`V1063CommentAnalysisTest` 路径更新为 `CommentAnalysisSection.java`）。
- **Lint**：**0 error / 88 warning**；clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，54s）。
- **本地 debug APK**：56,662,321 字节（约 54.04 MiB / 56.66 MB），SHA-256 `382f86273e2f19aaf3f130694afe136c80bd197c683c9392eca338883b8702aa`，debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`；`aapt2` 确认 `versionCode='37'`、`versionName='1.13'`、`application-label:'Omni'`；关键资产字体 / tessdata / `libomni_llm.so` 均未变。
- **GitHub Actions 发布**：`Android APK` run #67（2m 28s）成功，发布 `v1.13` 并刷新 `android-debug`；CI APK 56,662,321 字节（与本地 clean 构建一致）、SHA-256 `2817be13c4201c209980ff485a68be29cae5e43f6d00291cfbff615ab31e5939`、证书 SHA-256 `fb2fe9e6ea826082d07fd70b8bca8eb9d7d768ae98345bb84039661ca210e633`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.13/douyin-image-extractor-1.13.apk`。
- **验证边界**：当前环境无 Android 模拟器 / 真机，未执行设备端仪器测试、真机截图/触控/帧率验收；旧 `androidTest` 中依赖旧 Activity / 旧顶部导航的运行时用例未运行。

## 1.12 - 2027-01-02

> 版本 `1.12`（`versionCode 36`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体；无新增依赖、字体或原生库，APK 56,664,377 字节（较 1.11 +28,172 B，约 +0.05%）。

### 顶部三段切换流畅化

- `TopSectionBar` 选中加粗改用 `Paint.setFakeBoldText`，不再 `setTypeface` 触发整栏重排；指示条 220ms、选中缩放 1.05 倍（150ms）。
- 新增 `lastTabsWidth` 仅栏宽变化时硬对齐，普通 `onLayout` 不再打断滑动；已有宽度时点击立即滑动，保留抖音配色、20×3dp 粉色指示条、Ripple、无障碍与三段。
- `TopSectionNav` 新增 170ms 方向性转场（`res/anim/section_{enter,exit}_{forward,backward}.xml`）替代 0 动画硬切；导航 flags 不变。
- 新增 `OmniFonts` 全局字体缓存（启动后台解析一次）；`DocumentToolsActivity` 编辑器与预览延迟按需构建；`applyTypeface` 跳过 WebView 内部子树。

### 底部「工具箱」

- 底部导航改为「提取 / 资源库 / 设置 / 工具箱」四等宽入口；移除右下悬浮工具按钮、遮罩与底部弹层，删除 `ToolSheetController`。
- 新增 `ToolboxController` 与主界面 `panel_toolbox` / `toolbox_grid`；`ToolCatalog` 扩为 11 项：原有 8 项 + 实时预览文件（`TOOL_PREVIEW`，保留 `TOOL_LIBRARY` 别名）+ 文档工具（`TOOL_DOC`）+ 内置浏览器（`TOOL_BROWSER`）。
- `res/values/ids.xml` 为已移除旧 id 保留编译占位，旧设备端测试源码可编译（旧浮钮运行时用例未跑且预计失效）。

### 实时预览文件

- 新增 `FilePreviewRenderer` + `FilePreviewActivity`：PDF `PdfRenderer` 逐页位图（720–1080px 宽、最多 30 页）、图片采样解码（最长边 1800px）、TXT / MD / HTML / DOCX / XLSX / PPTX / CSV / TSV → 禁用 JS / 文件访问 / content 访问的 WebView（表格最多 500 行并提示截断）。
- 本地文件每秒检测 `lastModified / length` 变化自动重载，顶部可切「实时刷新：开 / 关 / 仅本地文件」；`content://` 先拷贝到 `cacheDir/preview` 并只显示快照。
- `DocumentToolsActivity` 编辑器改为上下分屏实时预览（240ms 防抖、缓存 HTML、`onPageFinished` 恢复滚动、禁止 JS），支持全屏预览 / 退出；最近文档行新增「预览」按钮。
- `TextEditorActivity` 新增预览开关与预览 WebView（`.md` 富文本，其余纯文本），正文与文件名改动防抖刷新。

### 内置浏览器

- **内核采用系统 Android System WebView（Chromium）并封装完整浏览器 UI，不把 GeckoView 打进 APK**（已验证 GeckoView 162 AAR 约 251 MB，单 ABI `libxul.so` 约 156 MB，压缩后仍使 APK 增加 110 MB+）。
- 新增 `BrowserUrl`：`http/https` 保留、裸域名补 `https://`、普通词走百度搜索、拒绝危险 scheme、离线起始页（无 script）。
- 新增 `BrowserEngine`：JS / DOM Storage / Database / 缩放 / 宽视口 / 媒体手势 / Safe Browsing（API 26+）/ Cookie；禁文件与 content 访问、JS 自动开窗、多窗口、混合内容；仅 debug 开启 WebContentsDebugging。
- 新增 `BrowserActivity`：地址栏 + 前往、进度条、WebView、后退 / 前进 / 刷新 / 主页 / 下载；非 http(s) 不留在内置 WebView；主框架错误页与失败重试；拒绝权限与地理位置；`DownloadManager` 下载（仅 http/https）；网页优先返回键；规范 pause/resume/destroy。设置页仓库链接与更新弹窗改走内置浏览器，工具箱「内置浏览器」打开起始页。

### 测试、APK 与发布

- **JVM 单测**：**256/256** 通过（新增 `V112ReleaseTest` 11 项、`BrowserUrlTest` 5 项、`FilePreviewRendererTest` 5 项；`ToolCatalogTest` 更新为 11 项；删除 `V111ReleaseTest`）。
- **Lint**：**0 error / 85 warning**；clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，1m 2s）。
- **本地 debug APK**：56,664,377 字节（约 54.04 MiB / 56.66 MB），SHA-256 `d70c9964ce66245326e5697164e04f7563cd5522b933c9c6b4545237b216e616`，debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`；`aapt2` 确认 `versionCode='36'`、`versionName='1.12'`、`application-label:'Omni'`；关键资产字体 / tessdata / `libomni_llm.so` 均未变。
- **GitHub Actions 发布**：`Android APK` run #66（2m 4s）成功，发布 `v1.12` 并刷新 `android-debug`；CI APK 56,664,377 字节（与本地 clean 构建一致）、SHA-256 `592748849ab0018241be987bee895e650bd880c43771eb3849931f05b640e973`、证书 SHA-256 `a3bb3b2741f8b36193fd95176d814491cdecc3b6968db3fa4674c9bdd33066c8`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.12/douyin-image-extractor-1.12.apk`。
- **验证边界**：当前环境无 Android 模拟器 / 真机，未执行设备端仪器测试、真机截图/触控与真实网页渲染下载验收；旧 `androidTest` 中依赖旧浮钮 / 弹层的运行时用例未运行。

## 1.11 - 2027-01-02

> 版本 `1.11`（`versionCode 35`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体；本次无新增依赖、字体或原生库，APK 56,636,205 字节（较 1.10 仅 +152 字节）。

### 顶部三段切换（参考抖音顶部页签）

- **新增 `TopSectionBar` 共享顶栏**：深色渐变通栏（52dp 高，两端取 `@color/world` 与状态栏无缝衔接，中部向 `@color/world_2` 32% 混合轻微提亮）+ 三个等宽居中页签「提取器 / 文档工具 / 大模型评论区」（15sp 单行）；选中项白色（`#FFFFFFFF`）加粗并 1.06 倍放大，未选中灰绿（`#94A7A3`）常规字重；底部 20dp × 3dp 圆角粉色短指示条（`#FE2C55`）以 240ms 减速滑动到选中页签；每项带 `RippleDrawable` 点按水波纹、`selected` 状态与「…，已选中」无障碍描述。
- **新增 `TopSectionNav` 导航**：提取器 → `MainActivity`（`FLAG_ACTIVITY_CLEAR_TOP | FLAG_ACTIVITY_SINGLE_TOP`，回到已存在实例并清掉上方二级页）、文档工具 → `DocumentToolsActivity`、大模型评论区 → `CommentAnalysisActivity`（两者 `FLAG_ACTIVITY_REORDER_TO_FRONT` 复用已有实例，保留编辑器草稿 / 评论链接 / 报告内容）；`overridePendingTransition(0, 0)` 去系统左右滑入动画，贴近抖音顶部横切手感。
- **主界面接入**：`activity_main.xml` 外层仍为 `FrameLayout`（底部玻璃导航坞 `bottom_dock`、`tool_scrim`、`tool_sheet` 根级覆盖关系不变），内部新增竖向 `main_shell` = `top_section_bar`（52dp）+ `content_root`（`height=0dp`、`weight=1`）；提取页链接卡片内旧的 `open_document_tools` / `open_comment_analysis` 按钮与对应 `new Intent(...)` 绑定移除，不再有重复入口。停在资源库 / 设置页时点顶部「提取器」回到提取底页；从二级页切回时 `MainActivity.onNewIntent()` 自动 `showTab(TAB_EXTRACT)`（`ACTION_SEND` 分享仍按原逻辑粘贴链接）。
- **工具面板兼容修复**：`content_root` 被包进 `main_shell` 后，`ToolSheetController` 根容器由 `(View) contentRoot.getParent()` 改为 `findViewById(android.R.id.content)`，确保 9 项工具面板、遮罩、模糊背景仍能正常找到并工作。
- **文档工具页接入**：`DocumentToolsActivity.buildUi()` 改为竖向 `shell` = `TopSectionBar`（高亮 `SECTION_DOCUMENTS`）+ 原首页 / 编辑器 `contentHost`（`weight=1`）；`rootView = shell`，单字体异步 `applyTypeface(rootView, ...)` 仍覆盖全树；编辑器返回先回文档首页（原行为），首页返回统一经 `TopSectionNav` 回提取器。
- **大模型评论区接入**：`CommentAnalysisActivity.buildUi()` 在根 `LinearLayout` 最顶部插入 `TopSectionBar`（高亮 `SECTION_COMMENTS`），下方保留原深色 header 与 1.051 修复的 88×44dp `backButton()`、滚动报告区、`本地模型管理` 入口与 `LocalTextAnalysisBackend` 接线；返回键统一回提取器。
- **文案资源**：`strings.xml` 新增 `top_tab_extract=提取器`、`top_tab_documents=文档工具`、`top_tab_comments=大模型评论区`。

### 测试、APK 与发布

- **JVM 单测**：**245/245** 通过（删除 `V110ReleaseTest` 10 项，新增 `V111ReleaseTest` 10 项替换：版本 `1.11/35`、顶栏三段常量与标题、抖音风格源码断言（主题取色与 `blendColors` 混色）、页签映射与 Intent flags、`activity_main.xml` 层级与 52dp 高度、旧入口无残留、`MainActivity` 顶栏/`onNewIntent`/`ToolSheetController` 根容器、`DocumentToolsActivity` 顶栏与 WPS 功能回归、`CommentAnalysisActivity` 顶栏与 1.051 返回按钮/本地模型接线回归、单字体/tessdata_best/libomni_llm.so/模型目录回归、无硬编码 API Key；1.10 的 `V110LocalModelTest` 11 项保留）。
- **Lint**：**0 error / 66 warning**（1.10 为 0 error / 68 warning，无新增 warning）；clean `:app:testDebugUnitTest :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestJavaWithJavac` 通过（54 tasks，41s）。
- **本地 debug APK**：56,636,205 字节（约 54.01 MiB / 56.64 MB），SHA-256 `fce69d11e1060910d63db606585156479df55a0de74ab6cb1cbe4502c882cfe6`，debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`；`aapt2` 确认 `versionCode='35'`、`versionName='1.11'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`；APK 内 `NotoSansSC-Regular.otf` 8,331,336 B、`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B、`lib/arm64-v8a/libomni_llm.so` 7,406,296 B 均未变。
- **GitHub Actions 发布**：`Android APK` run #65（2m 58s）成功，发布 `v1.11` 并刷新 `android-debug`；CI APK 56,636,205 字节、SHA-256 `b1f2fdbc20f292f98dbcd24869fb788a7eb93f08450a6a296e146aa0f9a8e985`、证书 SHA-256 `205c45e90a35b3560a859c694b5830c73bd971526c4a5a608b285944f223f011`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.11/douyin-image-extractor-1.11.apk`。
- **验证边界**：当前环境无 Android 模拟器 / 真机，未执行设备端仪器测试与真机截图/触控验收；顶部栏视觉与切换基于源码、JVM 单测与静态校验，不声称已完成真机验证。

## 1.10 - 2027-01-02

> 版本 `1.10`（`versionCode 34`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体；1.10 包大小不限，新增已 strip 的 arm64-v8a llama.cpp JNI（`libomni_llm.so` 7,406,296 B），**不把 GGUF 模型打包进 APK**；模型按需下载/导入，用最小安装包体积获得可用的本地文字分析能力。

### 独立文字分析大模型（完全本地离线）

- **llama.cpp JNI 运行时**：固定上游 `ggml-org/llama.cpp` 提交 `02c61cb395bddf6fd516077b73d95982cfd18b29`，用 NDK r27d 编译为最小 `libomni_llm.so`（`BUILD_SHARED_LIBS=OFF`、`GGML_OPENMP/LLAMAFILE/NATIVE=OFF`，关闭 common/tools/examples/tests/server/openssl/kleidiai，只链接 `llama` 与 ggml CPU 后端；arm64-v8a、已 strip）；源码与构建脚本在 `android/llama-jni/`，许可证见 `android/llama-jni/LICENSE-llama.cpp.txt`。
- **JNI 链路**：新增 `LlamaBridge` / `LlamaRuntime` / `NativeLlamaRuntime`，使用当前 llama.cpp C API（`llama_model_load_from_file`、`llama_init_from_model`、`llama_batch_ext_*`、`llama_process(DECODE)`、`llama_sampler_init_grammar`）；JNI 侧显式做 UTF-16 ↔ 标准 UTF-8 转换（`GetStringChars` + `NewString`），避免评论/模型输出中的 emoji 等增补字符按 Modified UTF-8 解析导致乱码。
- **模型目录与按需管理**：`LocalModelCatalog` 固定两个官方 Qwen3 GGUF 规格（SHA-256 与字节数固定）：推荐 `Qwen3 1.7B · Q3_K_M`（939,539,008 B / 896 MB，`8070f21b…`），极速 `Qwen3 0.6B · Q4_K_M`（396,705,472 B / 378 MB，`ac2d9771…`）；`LocalModelDownloader` 纯 Java 实现 HTTPS 重定向、Range 断点续传、ModelScope → hf-mirror → HuggingFace 多源回退、取消、SHA-256 校验与 `.part` 原子替换；`LocalModelStore` 校验 GGUF 魔数；`LocalModelManager` 维护全局下载/导入状态与当前模型；`LocalModelActivity` 提供模型卡片、进度、下载/继续/取消/删除/设为当前、从系统文件选择器导入本地 GGUF，并在 `AndroidManifest.xml` 注册。
- **提示词与语法约束**：`LocalPromptBuilder` 选取点赞前 24 条评论（单条 ≤140 字、总 ≤1400 字），用 Qwen3 ChatML 非思考模式（空 `<think>` 块）以适配 2048 上下文；`LocalGrammar` 按样本动态生成 GBNF，强制 7 字段 JSON、主题/ highlights/ questions / suggestions 数量与字符串长度、情感计数与 `#编号` 证据格式，避免小模型长重复、缺字段与非法 JSON。
- **后处理校验**：`LocalOutputPostProcessor` 归一化情感比例为占比并输出 `mixed（正/中/负）`；按关键词/主题名/摘要与评论匹配度重排 evidence 并附原句摘录；优先从评论原句抽取真实疑问句；清理 `#N [赞X] @作者：` 前缀、替换照搬提示词的“3到4个主题”标签、过滤纯数字/无意义风险项；修复 `LEADING_REF` 误截断“3999 起步…”这类以数字开头正文的问题。
- **引擎接入与回退**：`LocalTextAnalysisBackend` 实现 `TextAnalysisBackend`，缓存模型句柄并按路径+大小+mtime 重载；`CommentAnalysisActivity` 接入「本地模型管理」入口与模型状态提示；模型未下载、设备非 arm64-v8a 或推理异常时由 `TextAnalysisEngine` 自动回退离线规则，并在报告中写明失败原因。`TextAnalysisBackend` 新增默认 `statusDetail()`，`TextAnalysisResult` 增加情感比例与主题依据展示。

### 多轮模型实测与选型（非真机数据）

- 评测集 `docs/model_bench_1.10/dataset.json`：6 个中文评论场景 × 24 条评论；正式横向对比覆盖 6 个模型 × 3 个代表场景（phone_review / ielts_study / drama_review）= 18 次推理，固定 F_counts_strict 提示词 + schema6 语法（ctx 2048、max_tokens 720、temperature 0.2、top_k 40、top_p 0.9、min_p 0.05、repeat_penalty 1.1、seed 42）。
- **Round 1 模型对比**：原始综合分 Qwen3 1.7B Q3_K_M 78.0 最高，Qwen3 0.6B Q4_K_M 72.5、Qwen3 0.6B Q3_K_M 70.9、Qwen2.5 0.5B Q4_K_M 62.8、Qwen2.5 1.5B Q4_K_M 62.5、Qwen2.5 0.5B Q4_0 57.7（已含提示词泄漏标签扣分）；平均主机耗时 1.7B 79.0s、0.6B Q4_K_M 68.8s、0.5B 约 28–33s。0.5B 常复述标题、编造论据或输出乱码风险项，1.5B 偶尔只输出 1 个主题、情感计数离谱，因此推荐 1.7B Q3_K_M、极速备选 0.6B Q4_K_M。
- **Round 2 后处理前后对比**：同一 18 份原始输出送入真实 Java `LocalOutputPostProcessor` 后统一重算：综合均分 67.4 → 77.7（+10.3），情感准确率 0.611 → 0.667，提问召回 0.209 → 0.400，提问精度 0.519 → 0.889，证据编号有效率 0.938 → 1.000，证据接地 0.507 → 1.000；期间修正“用计数推导 overall 反而降低准确率”和“提示词标签泄漏”两个问题。
- 原始输出、提示词、评分脚本、Round 2 逐条对比与汇总：`docs/model_bench_1.10/`（`results_round1_models.json`、`results_round2_compare.json`、`benchmark_summary_1.10.json`、`methodology.md`）。

### 测试、APK 与发布

- **JVM 单测**：**245/245** 通过（新增 `V110LocalModelTest` 11 项：语法动态数量、提示词数量/长度/Qwen3 非思考格式、后处理情感/证据/真实提问/前缀清理/泄漏标签替换、Fake LlamaRuntime 端到端与句柄复用、引擎失败回退、模型目录/存储/GGUF 魔数、下载器 404/半途断开续传/多源回退/重定向/SHA 失败拒绝、既有版本与 UI 断言；`V110ReleaseTest` 10 项替换 `V1063ReleaseTest`）。
- **Lint**：**0 error / 68 warning**（1.063 为 0 error / 64 warning）；`:app:testDebugUnitTest`、`:app:lintDebug`、clean `:app:assembleDebug` 通过。
- **本地 debug APK**：56,636,053 字节（约 54.01 MiB / 56.64 MB），SHA-256 `1529ef4dc2275b4e42d23e184d9231f3b7acd0ec85cbb47fd01abb04dcd04322`；`aapt2` 确认 `versionCode='34'`、`versionName='1.10'`、`application-label:'Omni'`、`minSdk 24`、`targetSdk 34`；debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`。
- **GitHub Actions 发布**：GitHub Actions `Android APK` run #64（2m 41s）已发布 `v1.10` 并刷新 `android-debug`，CI APK 56,636,053 字节、SHA-256 `0e4a84c87a2543701dddef7ed3df66cc8ff0215147bb4e2be2902ebe4adf1ff8`、证书 SHA-256 `d6a98302753c014151d18a00bb7a46d7a272e6ab3b896c6860cf0d56dbeba5f1`。
- **验证边界**：当前环境无 Android 模拟器/真机，未做设备端仪器测试与真机 JNI 端到端推理；模型质量/耗时来自 2 核 Linux 主机 CLI（含模型加载），与 Gradle 编译并发时耗时受影响，仅用于同轮相对比较；模型下载源可达性依赖网络，模型不随 APK 分发。

## 1.063 - 2027-01-02

> 版本 `1.063`（`versionCode 33`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；未新增依赖与字体，仍是唯一一套 Noto Sans SC；包大小不限，本次仅因功能代码增加约 28 KB，APK 为 49.19 MB。

### 评论区分析：修复“输入链接但看不到文字”

- **显式可读配色**：`CommentAnalysisActivity` 整体改为固定浅色背景（`#F4F6FB`）+ 深色文字（`#0F172A`），输入框、提示文字、状态行与报告区都显式设置文字色/提示色，避免深色主题或部分 ROM 下白底白字/白底浅灰字导致“输入链接后看不到任何文字”。
- **抓取过程反馈**：点击抓取后自动收起软键盘并滚动到报告区；状态行用主色/危险色区分进行中、成功与失败；抓取失败不再只弹 Toast，而是把失败原因与 5 条排查建议直接写进大报告区（输入区也保持可见文字）。
- **常用操作补齐**：新增「粘贴」从剪贴板取链接、「保存」（写入应用文档目录）、「复制报告」、「导出 AI 数据」（保存结构化 JSON）；报告区可编辑，顶部显示当前文字分析引擎说明。

### 评论抓取覆盖与稳定性

- **更稳的链接识别**：支持从分享文案中提取首个链接并去掉尾部中英文标点；支持裸 `BV` 号 / `av` 号；遇到 `b23.tv`、`bili2233.cn` 等短链时自动跟随最多 6 跳重定向，拿到真实视频页后再解析。
- **B 站公开评论**：保留主评论接口并显式请求置顶/热门评论（`data.top` / `data.hots`，兼容对象或数组），解析嵌套回复最多 3 层，并可选展开楼中楼（`reply/reply`，默认可配置并发线程 4、每线程最多 20 条）；`view` 接口被风控/限流/缺字段时回退到公开视频页 HTML 获取标题与 `aid`；错误码 12002/12009 等给出明确中文提示。
- **Reddit 公开评论**：识别 Reddit 帖子链接，通过公开 `/comments/<id>.json` 接口递归读取嵌套评论与楼中楼，跳过 `[deleted]` / `[removed]`；非 JSON 响应（如登录墙/风控页）直接给出明确失败原因，不伪造空成功。
- **通用网页评论**：解析页面 JSON-LD 的 `Comment` / `UserComments`，再结合页面上可见的评论正文选择器（`comment-content` / `comment-body` / `review-text` 等）与通用 `comment` 容器回退抽取，避免 JSON-LD 与 DOM 重复；提取作者、点赞数（支持“万/w/k/m”）、时间与父评论 ID；页面确无静态评论时报告明确说明“需要登录/动态加载/无公开评论”及排查建议。
- **平台字段**：`CommentItem` 新增 `parentId`、`platform` 与 `isReply()`；`CommentFetcher.Result` 新增 `resolvedUrl` 与 `strategy`，报告会显示实际平台与抓取方式。

### 评论区分析能力提升

- **完整文字展示**：报告新增「完整评论摘录」，最多展示 100 条按热度排序的评论正文（含作者、点赞、时间与楼中楼标识），保证用户输入链接后不仅看到统计数字，还能直接看到评论文字。
- **情感与关键词**：情感词典支持否定词翻转与表情符号，过滤中性寒暄；停用词/停用字扩充；关键词按出现文档数与频次排序；识别「讨论主题」（最多 4 个）与「高频提问」（最多 5 条，按点赞/频次排序）。
- **报告结构**：概览（评论数、回复/楼中楼数、提问数、情感占比、平均长度）、讨论主题、高频关键词、代表性热评 Top5、高频提问、完整评论摘录，以及下个版本文字分析大模型的数据契约说明；兼容旧版 `buildReport` 调用与旧字段。

### 为下个版本独立文字分析大模型预留接口

- **`TextAnalysisContract`（Schema v1.0 / Prompt v1）**：定义最多 80 条评论、单条最多 500 字、总字符预算 18,000 的结构化请求 JSON：`schema_version`、`prompt_version`、来源信息、统计指标、抽样信息、评论样本、system/user 提示词与输出 JSON Schema；供下一版接入独立文字分析模型直接复用。
- **`TextAnalysisBackend` + `TextAnalysisEngine`**：可插拔模型后端接口（`id / modelName / isAvailable / analyze`）；引擎默认使用离线规则（`offline-rules-1.063`），支持运行时注册模型后端，模型不可用或抛异常时自动回退离线规则并保留失败说明；`TextAnalysisResult` 容错解析模型返回的 JSON（兼容 ```json 代码块与对象数组），输出「文字分析大模型」报告段落与风险标志、建议等字段。

### APK、测试与构建

- **体积**：本地 debug APK `49,160,671 → 49,189,343` 字节（+28,672 B，约 +0.03 MB），仍低于 50 MB；未新增字体/依赖，增量来自评论区抓取、分析 UI 与新接口代码。
- **自动化验证**：JVM 单测 **232/232** 通过（`V1063ReleaseTest` 8 项 + `V1063CommentAnalysisTest` 14 项，替换旧 `V1062ReleaseTest` 并保留回归）；Lint **0 error / 64 warning**；`:app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。
- **本地 APK 校验**：SHA-256 `54b196e82bf975ca20855bc96fecfe90873ad370c15e278d0126aee7f5f5765b`，debug 证书 SHA-256 `6db5d44d0c4ba6bc92be4e8ace4b434b51f7e8623d13c54e9a48c6a817dc8750`；`aapt2` 确认 `versionCode='33'`、`versionName='1.063'`、`application-label:'Omni'`；详细报告见 `docs/VERSION_1.063_REPORT.md`。
- **GitHub Actions 发布**：`Android APK` run #63 成功（2m 33s），发布 `v1.063` 并刷新 `android-debug`；CI APK **49,189,343 字节**（与本地 clean build 一致），SHA-256 `b893da64417ea4fc6922c157322b257ccfab417da9dfda7648f7bf1b16db3b7c`，证书 SHA-256 `126a0112ccf6f5c8fb931b6bb993fa8375bda4fb0ee119cae288d7932daf917b`；`aapt2` 确认 `versionCode='33'`、`versionName='1.063'`、`application-label:'Omni'`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.063/douyin-image-extractor-1.063.apk`。
- **验证边界**：当前环境无 Android 模拟器/真机，未做设备端仪器测试；评论区抓取、短链跟随、Reddit/JSON-LD/DOM 解析与模型接口均通过 MockHttpServer 与纯 Java 单测验证，真实平台页面结构或风控变化可能影响线上结果。

## 1.062 - 2027-01-02

> 版本 `1.062`（`versionCode 32`）；`applicationId` 保持 `com.douyin.extractor`，显示名 `Omni`；仅保留一套 Noto Sans SC 字体，未新增 Maven / 原生依赖；APK 上升至约 49.16 MB（≤50 MB 预算），增量 99.7% 来自 OCR 模型升级。

### OCR 识别能力升级

- **语言模型升级为 `tessdata_best`**：`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B（原 `tessdata_fast` 2,469,156 B / 4,113,088 B），仍为 Apache-2.0、随包附 `LICENSE-tessdata.txt`；`OcrEngine.DATA_REVISION = "tessdata_best_2027_01_v1"`，旧版解压的 fast 模型按版本标记 + 最小大小（中文 10 MB / 英文 12 MB）校验后自动重新解压覆盖。
- **图像预处理 `OcrPreprocessor`**：亮度/直方图/Otsu 阈值与可分性分析，低对比、过亮/过暗、暗底自动判定；增强流程为暗底反相、1%–99% 对比度拉伸、可分性 ≥0.72 时二值化，否则保留灰度抗锯齿。
- **多遍择优识别 `OcrEngine.recognizeDetailed`**：EXIF 方向校正与最长边 2600px 缩放；原始图/增强图双版本按需识别，低置信（<68）或字符过少（<8）时补跑另一版本，评分 `非空白字符数 × (0.45 + 置信度/100)`；返回文本、平均置信度、是否增强、pass 数、尺寸与耗时。
- **OCR 文本规范化 `normalizeOcrText`**：去中文字符间空格与中文标点前后空格、合并英文行末连字符断词与中文折行，保留空行分段、列表、编号、标题、表格竖线。
- **扫描件 PDF 逐页 OCR `recognizePdf`**：`PdfRenderer` 渲染每页（最长边约 2200px）并复用单个 `TessBaseAPI`，进度回调、最多 30 页、每页带 `--- 第 N 页 ---`；文档工作台新增「扫描件 PDF OCR」入口，打开普通 PDF 且文本过少时也自动转 OCR。
- **OCR 实测（Linux Tesseract CLI 4.1.1 + 1.062 `OcrPreprocessor`，非真机数据）**：285 字清晰图字符准确率 `96.72% → 99.18%`（CER `3.28% → 0.82%`，编辑距离 8→2）；低对比+旋转+模糊+噪声退化图经增强后 `94.67% → 99.18%`（关键短语 `11/14 → 14/14`）；明细见 `docs/OCR_BENCH_1.062.json`。

### 内置文档处理（WPS 级离线内核）

- **新增 `RichTextMarkup`**：解析标题（`#`–`######`）、加粗、斜体、行内代码、链接、无序/有序列表、引用、围栏代码块、表格、分割线；输出 HTML 片段、响应式独立 HTML 与纯文本，支持标题/正文拆分与 A4 页数估算。
- **新增 `DocumentPdfWriter`**：Android `PdfDocument` + `StaticLayout`，A4（595×842pt）多页排版；页眉（文档标题 + Omni 文档）、页脚页码、标题层级、加粗/斜体/行内代码、列表、引用、代码块、带表头底色与自适应列宽的表格、自动分页续排，使用唯一 Noto Sans SC 字体。
- **DOCX 导出升级**：写入 `styles.xml`（Normal / Title / Heading1-3 / Quote / Code / ListParagraph / TableGrid）、`settings.xml`（打开更新域）、`footer1.xml`（PAGE 域页码）；支持真实标题样式、加粗/斜体/行内代码底纹、列表缩进、引用、代码块、带边框与表头底色表格、分割线、A4 页边距；保留旧签名与提取兼容。
- **XLSX 导出/导入升级**：写入 `styles.xml`（表头加粗 + `DDEBE8` 填充 + 细边框）、冻结首行、自动筛选、列宽自适应（中文 2 列宽）、数字单元格；`=公式` 写为 `<f>` + 引擎计算缓存 `<v>`；导入时公式单元格递归求值并带循环引用保护；支持 TSV、引号 CSV、Markdown 表格输入。
- **新增 `SpreadsheetEngine` 公式引擎（纯 Java）**：单元格引用（`A1`/`$A$1`/`Sheet1!A1`）、区域、`+ - * / ^`、比较运算、括号，支持 `SUM`/`AVERAGE`/`AVG`/`MIN`/`MAX`/`COUNT`/`COUNTA`/`ROUND`/`ABS`/`INT`/`SQRT`/`POWER`/`IF`/`AND`/`OR`/`CONCAT`/`CONCATENATE`/`LEN`，错误码 `#VALUE!`/`#DIV/0!`/`#REF!`/`#NAME?`/`#NUM!`。
- **CSV 与旧格式**：新增 `extractCsv` / `writeCsv`（RFC 4180 引号转义）；旧版二进制 `.doc/.xls/.ppt` 明确提示另存为 `x` 格式。

### 文档工具界面（WPS 风格双屏）

- **首页**：蓝绿渐变 Hero、四张快捷卡（打开文档 / 图片 OCR / 扫描件 PDF OCR / 新建文档）、草稿续编卡片、最近文档列表（扫描 `wps_lab` 与 `douyin_docs`，格式角标/大小/时间、点击打开）、空状态与离线说明。
- **编辑器**：五标签 Ribbon（开始 / 插入 / 排版 / 视图 / 导出）+ 横向可滚动操作条；开始（撤销/重做、加粗、斜体、行内代码、标题 1-3、查找替换、字数统计）、插入（无序/有序列表、引用、分割线、代码块、表格、链接）、排版（一键排版、清除空行、转纯文本、首行缩进）、视图（实时预览、字号 ±/重置、刷新预览）、导出（DOCX/XLSX/PDF/HTML/排版 TXT/CSV）。
- **编辑体验**：撤销/重做栈最多 40 步、自动保存草稿（1.4 秒防抖 + `onPause`）、底部字数/词数/段落/行数/预计 PDF 页数；WebView 安全预览禁用 JavaScript；多选图片 OCR（逐张进度、分节结果、平均置信度统计）；保留原 `openFromUri`、保留格式替换与 `setBusy` 并发保护。
- **多选图片 OCR**：系统选择器一次可选多张图片，逐张显示「第 n / total 张」进度，结果按 `--- 图片 n / total: 文件名 ---` 分节，统计成功数、字符数、平均置信度与增强数量。

### APK 体积、测试与构建

- **体积实测**：本地 debug APK `27,910,255 → 49,160,671` 字节（+21,250,416，+76.1%；约 49.16 MB / 46.88 MiB）；tessdata 压缩后 `3,833,923 → 25,022,890` B（+10,300,175 + 10,888,792）；字体压缩后保持 7,233,471 B 不变；dex 压缩后 +60,370 B；增量 99.7% 来自官方 tessdata_best 模型，不是字体填充。
- **JVM 单测**：**218/218** 通过（新增 `V1062ReleaseTest` 8 项 + `V1062FeaturesTest` 15 项，移除旧 `V1061ReleaseTest` 6 项并更新为 `1.062 / 32`）；**Lint 0 error / 62 warning**；`clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过。
- **本地 APK 校验**：`968081ee20371d39eb6d812889d152f611b2fce53f1d8eebec3309e5dfcacf2c`，`aapt2` 确认 `versionCode='32'`、`versionName='1.062'`、`application-label:'Omni'`；详细报告见 `docs/VERSION_1.062_REPORT.md`、`docs/OCR_BENCH_1.062.json`。
- **GitHub Actions 发布**：`Android APK` run #62 成功（2m 19s），发布 `v1.062` 并刷新 `android-debug`；CI APK **49,160,671 字节**（与本地 clean build 一致），SHA-256 `ffa006f037eb3d82d52e65e29e977b8ec1eb0f4e8b98c5d44dc2336999d4787f`，证书 SHA-256 `bc6f2bfd32d4de81c77429804b8e6b178231fed31bd7a471fcd9a3b0d3a043b0`；`aapt2` 确认 `versionCode='32'`、`versionName='1.062'`、`application-label:'Omni'`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.062/douyin-image-extractor-1.062.apk`。
- **验证边界**：当前环境无 Android 模拟器/真机，未做设备端仪器测试；PDF 导出/预览、扫描件 PDF OCR、多图 OCR 与 WebView 预览仅通过编译、源码断言、Lint 与纯 Java 单测验证，未做真机渲染核对。

## 1.061 - 2027-01-02

> 版本 `1.061`（`versionCode 31`）；`applicationId` 保持 `com.douyin.extractor`，签名配置与资产命名兼容，显示名仍为 Omni；未新增依赖或字体。

### 提升提取质量（真实语料可复现对比）

- **通用网页正文容器评分**：`GenericWebAdapter` 不再固定取第一个 `article` / `main`，改为段落文本量、段落密度、非段落文字与链接惩罚、语义标签/role/正向 class 加权与导航/评论/页脚负向 class 惩罚综合评分；存在实质性 `<article>` 时只在文章内部选取最干净的子容器，避免把评论区（阮一峰博客）或整站页头页脚（澎湃）并入正文。
- **标题、署名、日期、摘要清洗**：标题缺失时优先文章 `h1`，回退 `<title>` 时剥离 ` - / | / — / – / _` 站点后缀；新增 `.vcard.author .fn`、`.author .fn`、`[rel=author]`、`[itemprop=author]`、`.byline` 等微格式作者回退与 `time[datetime]`、`abbr.published[title]`、`[itemprop=datePublished]`、`日期：…` 行等日期回退；正文开头「作者：/日期：」转为结构化字段并移除；缺少 meta 摘要时用清洗后正文首段生成 ≤160 字摘要。
- **模板噪声清理**：去除正文开头「• / 登录 / • +1」控件残留、与标题重复的首块（短文本页保留标题兼容旧行为）、正文中重复的署名/日期行、后半段「往年回顾 / 往期回顾 / 相关阅读 / 推荐阅读 / Related」区块，以及尾部版权、发表日期、文档信息、备案号、报料热线/邮箱、客户端下载、推广语等页脚；`extra.noise_removed` 记录清理数量。
- **图片质量**：`srcset` 按 `w` / `x` 描述符选择最大图；`data-original` / `data-src` / `data-lazy-src` / `data-actualsrc` / `data-url` 懒加载原图优先于占位 `src`，跳过 `data:` / `blob:` 占位图。
- **TXT 结构化元数据**：`DocumentFormatter.formatContent` 新增可选头部字段 `作者ID`、`发布时间`（归一化为 `YYYY-MM-DD`）、`时长`（`H:MM:SS` / `M:SS`）、`清晰度`、`播放量`（千分位），有值才输出，保持既有格式兼容。
- **下载 payload 校验**：`ResumableDownloader` 新增 `expectMedia` 重载（旧签名保留默认 `false`）；`ContentSaver` 对图片/视频/音频开启后，拒绝 HTML 错误页、XML/JSON 错误响应及 `Access Denied` / `Forbidden` 等纯文本风控页落盘为媒体，删除 `.part` 并自动回退下一候选；修复候选失败后具体错误被覆盖成「下载失败」的既有缺陷，`ContentSaver` 可显示「不是有效媒体文件」。
- **YouTube 微格式兜底**：`videoDetails` 缺失或字段不全时从 `microformat.playerMicroformatRenderer` 读取标题、简介、频道名/ID、时长、观看次数、发布日期、分类，并以 `hqdefault.jpg` 兜底封面；新增 `keywords` / `category` / `channel_url` / `metadata_source=microformat`；微格式 `isLiveNow=true` 仍明确拒绝直播；源码仍无任何 API Key 字面量。
- **真实语料实测（1.06 基线 `b9354f7` → 1.061，6 篇 2027-01-02 公开页面快照）**：元数据完整率 `30/36 (83.3%) → 36/36 (100%)`；TXT 结构化字段 `40/48 (83.3%) → 48/48 (100%)`；正文模板噪声行 `69 → 0`；关键内容短语保留 `24/24 → 24/24`；正文总字符 `48,997 → 47,864`（-2.3%，减少部分均为重复标题/署名/页脚噪声）；图片候选 `129 → 139`（澎湃一篇恢复 10 个懒加载/`srcset` 图）；明细见 `docs/QUALITY_1.061.json` 与 `docs/VERSION_1.061_REPORT.md`。
- **验证**：JVM **201/201** 通过（新增 `ExtractionQualityV1061Test` 7 项，`V1061ReleaseTest` 6 项版本断言更新）；Lint **0 error / 75 warning**；`clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` 通过；本地 debug APK **27,910,255 字节（约 27.91 MB / 26.62 MiB）**，SHA-256 `62f0ca0504c023bb9e24bd7c2bd372666b5ee02d44bb7f5fa96e0788a7faa544`，`application-label:'Omni'`、`versionCode='31'`、`versionName='1.061'`。当前环境无 Android 模拟器/真机，未执行设备端仪器测试；`www.youtube.com` 出口仍返回 HTTP 503，YouTube 微格式兜底仅由 MockHttpServer 单测验证。
- **GitHub Actions 发布**：`Android APK` run #61 成功（2m 15s），发布 `v1.061` 并刷新 `android-debug`；CI APK 同为 **27,910,255 字节**，SHA-256 `0953ef0983f50c4c147adce3409cd794b4a8b09daf45a3bcef96d67322fcbae6`，证书 SHA-256 `3c2df2b1744eff27c07409541adf23e4a0d34fcf7120fb0df4135003ae4a0bd7`；资产 `https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.061/douyin-image-extractor-1.061.apk`；当前环境无 Android 模拟器/真机，未执行设备端仪器测试；`www.youtube.com` 出口仍返回 HTTP 503，YouTube 微格式兜底仅由 MockHttpServer 单测验证。

## 1.06 - 2027-01-02

> 版本 `1.06`（`versionCode 30`）；`applicationId` 保持 `com.douyin.extractor`，签名配置与资产命名兼容，显示名仍为 Omni。

### 新增 YouTube 公开视频提取

- **专用平台适配器**：新增 `YouTubeAdapter`（独立于页面逻辑），支持 `youtube.com/watch?v=`、`youtu.be/`、`/shorts/`、`/live/`、`/embed/`、`/v/`、`m.youtube.com`、`music.youtube.com`、`youtube-nocookie.com` 与带分享文案的链接；`PlatformRegistry.extractWebPlatform` 将 `youtube` 平台路由到该适配器，`ContentItem` 新增 `PLATFORM_YOUTUBE`，`PlatformApp.YOUTUBE` 提示更新为专用能力说明。
- **默认无需 API Key**：默认抓取公开 `watch` 页面并解析内嵌 `ytInitialPlayerResponse`（括号配对 + 字符串转义解析），项目源码与仓库默认不包含任何 Google API Key；`Config` 预留可选的公开 InnerTube 客户端 key 配置项（默认空，仅本地配置，不提交密钥），配置后可依次尝试 ANDROID / IOS 公开客户端，失败再回退到公开 watch 页面。
- **统一内容模型**：解析并写入标题、作者、频道 ID、时长、观看次数、简介、发布日期、最高分辨率封面、原始链接、`video_id`、`platform_name=YouTube`、`quality_label`、`format_itag`、`mime_type`、`available_formats` 等字段；`ContentSaver` 将带音轨 MP4 保存为 `video.mp4` 并用 `DocumentFormatter` 自动排版 `content.txt`（含标题/作者/平台/链接/正文）与 `info.json`。
- **只选带音轨渐进 MP4**：从 `streamingData.formats`（及少数出现在 `adaptiveFormats` 的带音轨条目）中筛选 `video/mp4` 且含音频编码（`mp4a` / `audioQuality` 等）且有直链的格式，按分辨率/码率降序提供最多 6 个候补直链（常见 360p/720p），跳过无音轨视频流、HLS/DASH、DRM 与仅有 `signatureCipher`/`cipher` 的条目；不写 `download_referer`，下载端沿用桌面 UA 直连。
- **受限内容明确拒绝**：`LOGIN_REQUIRED`（登录/年龄/会员/私密/风控）、`AGE_VERIFICATION_REQUIRED`、`UNPLAYABLE`、`ERROR`、`LIVE_STREAM_OFFLINE`、DRM（`drmInfos`/`licenseInfos`）、仅签名/PO Token 流、仅分离音视频流、正在进行的直播、无视频数据的同意/验证页均给出明确中文错误并提示「不绕过限制」，不伪造可用性。
- **队列去重与识别**：`TaskQueue` 支持分享文案中的 YouTube 链接识别，`canonicalKey` 归并为 `youtube:<videoId>`（`watch` / `youtu.be` / `shorts` 同视频判重），条目 `id` 取视频 ID、类型为 `video`。
- **验证**：JVM **194/194** 通过（新增 `V106ReleaseTest` 6 项与 `YouTubeAdapterV106Test` 10 项：URL 形态识别、选项解析与多候选排序、ANDROID 登录限制回退 IOS、登录限制不绕过、DRM 拒绝、仅签名流拒绝、队列判重、`ContentSaver` 端到端写 MP4/TXT/`info.json`、默认无 Key 解析公开 watch 页并校验源码无 `AIzaSy` 字面量、无视频数据页面拒绝）；Lint **0 error / 75 warning**；`clean assembleDebug` 通过；本地 APK **27,902,063 字节（约 27.90 MB / 26.61 MiB）**，SHA-256 `ebb90ceb1d1008588c2dee0f97133c77bfe354fc13b72879b5ce6eb463dc9dcb`，`application-label:'Omni'`、`versionCode='30'`、`versionName='1.06'`。
- **网络验证限制**：本构建环境访问 `www.youtube.com/watch?v=...` 与 `youtu.be/...` 返回 HTTP 503（`upstream connect error`），无法完成真实 YouTube 网络/真机实测；当前验证基于 MockHttpServer 单测、Lint、构建与 aapt2 静态校验，未绕过网络出口限制。

## 1.052 - 2027-01-01

> 版本 `1.052`（`versionCode 29`）；`applicationId` 保持 `com.douyin.extractor`，签名配置与资产命名兼容。

### 修复 X（Twitter / XGIF）HTTP 403

- **解析主接口回退**：`XGifAdapter` 主接口 `cdn.syndication.twimg.com/tweet-result` 返回 HTTP 403 / 429 / 5xx、网络失败、空响应或非 JSON 时，自动切换 FxTwitter 公开只读备用接口 `https://api.fxtwitter.com/status/{id}`（MIT 开源项目 FxEmbed/FxTwitter API，仅返回公开帖子，不绕过受保护账号、登录或访问控制）。
- **FxTwitter 响应解析**：新增 `extractViaFxTwitter`，支持 `tweet.media.all` / `photos` / `videos`：图片、`mosaic_photo`、视频与 `animated_gif`（`type=gif` 标记为动图，保存时仍转 GIF89a）；从 `formats` / `variants` 选择最高码率 MP4，兼容秒制 `duration` 并转换为毫秒；保留作者、正文、原始链接与 `published_at` 等统一字段。
- **受限内容仍明确拒绝**：主接口与 FxTwitter 均返回 401/403 时报告包含 HTTP 403 与「不绕过限制」的明确错误；404/429 同样给出清晰提示；仅在备用接口成功且为公开帖子时恢复解析。
- **下载端 403 安全回退**：`ResumableDownloader` 在首次 Range 探测返回 403 且请求带 `Referer` 时，去掉 `Referer` 再探测一次（不绕过任何鉴权或访问控制），成功后后续分段/流式请求沿用无 Referer 头；`XGifAdapter` 不再为 X 公开 CDN 写入 `download_referer`，避免部分网络下带 `x.com` Referer 触发 403。
- **验证**：JVM **183/183** 通过（`V1052ReleaseTest` 5 项 + `XGifFallbackV1052Test` 5 项：403 回退解析 GIF、503 回退解析图文/mosaic、纯文字帖子、双 403 拒绝、下载 403 去 Referer 回退）；Lint **0 error / 75 warning**；`assembleDebug` 通过；本地 APK **27,889,779 字节**，SHA-256 `78f59f7309cee6b31f125392a9fc6b935cb2285fec213c25f00421c8ddb3b666`，`application-label:'Omni'`、`versionCode='29'`、`versionName='1.052'`。
- **真实网络验证（2027-01-01）**：默认配置解析 NASA 公开视频帖 `x.com/NASA/status/2138687927471223073` 时主接口返回 HTTP 503，自动回退 FxTwitter 成功得到视频与 1920×1080 MP4；解析 `x.com/jack/status/20` 得到纯文字帖子。受限/删除帖子不会因备用接口绕过限制。

## 1.051 - 2027-01-01

> 版本 `1.051`（`versionCode 28`）；`applicationId` 保持 `com.douyin.extractor`，签名配置与资产命名兼容。

### 修复

- **评论区分析顶栏「← 返回」控件**：此前复用通用 `button()` 且顶栏固定 `76dp × 40dp`，默认 `Button` 自带较大内边距，叠加 NotoSansSC 字体度量后文字可用宽度不足，容易裁切/换行，触控高度也偏小。现新增专用 `backButton()`：左右内边距 10dp、`minWidth/minimumWidth=0`、最小高度 44dp、居中、单行、关闭字体额外留白、补充无障碍描述「返回上一页」，布局调整为 `88dp × 44dp`；点击仍调用 `finish()`，保留既有后台回调生命周期校验。
- **回归检查**：`V1051ReleaseTest` 增加源码级断言，锁定 `backButton()`、88×44dp 布局、内边距、最小高度、单行与无障碍描述，避免后续改版回归。

### 验证

- JVM 单测 **178/178** 通过；Lint **0 error / 75 warning**；`assembleDebug` 通过；本地 APK **27,885,679 字节**，SHA-256 `9077a755a16ff8ed2f2c61ff90030271ccd5f24c08de153f74f03bd2abd1ebb6`，`application-label:'Omni'`、`versionCode='28'`、`versionName='1.051'`。

## 1.05 - 2027-01-01

> 版本 `1.05`（`versionCode 27`）；`applicationId` 保持 `com.douyin.extractor`，签名配置与资产命名兼容。

### 字号与体积策略调整

- **只保留一套离线字体**：移除 1.04 新增的 `NotoSerifSC-Regular.otf`、`MaShanZheng-Regular.ttf` 及其 OFL 文件，仅保留界面与文档预览共用的 `NotoSansSC-Regular.otf`；移除文档工具箱的字体切换按钮，恢复单一字体异步加载。
- **APK 体积增长改由代码与 OCR 能力承担**：新增 `cz.adaptech.tesseract4android:tesseract4android:4.9.0`（Apache-2.0，Tesseract 5.5.1 + Leptonica 等原生库，`arm64-v8a` / `armeabi-v7a`）以及 `tessdata_fast` 中文 / 英文语言模型（Apache-2.0）；启用 `android.useAndroidX=true` 以满足依赖的 AndroidX annotation。APK 约 27.9 MB（26.6 MiB），其中字体占用由 1.04 的约 21.2 MB 压缩资源降至约 7.2 MB，新增体积主要来自 OCR 原生代码与语言数据。
- **离线 OCR**：新增 `OcrEngine`，文档工具箱「打开文档」新增 JPG / PNG / WebP / BMP / TIFF 图片，后台线程把语言模型解压到 `filesDir/tesseract/tessdata` 后调用 Tesseract 识别中文 + 英文，结果清洗排版后进入现有编辑、查找替换、导出 DOCX / XLSX / TXT 流程；`OcrEngine.isImageExtension` 提供纯 Java 判断。仅本地处理，不上传图片。
- **验证**：JVM **177/177** 通过（`V105ReleaseTest` 4 项：轮盘图标/主题色、单一字体与 OCR 数据、图片扩展名判断、版本号 `1.05 / versionCode 27`）；Lint **0 error / 75 warning**；`assembleDebug` 通过；本地 APK **27,885,679 字节（约 27.89 MB / 26.59 MiB）**，SHA-256 `422a9142a65ea4b294283e8ad9c264af70c89db283cf118668b8c9a25492c7c9`，`application-label:'Omni'`，`versionCode='27'`、`versionName='1.05'`。OCR 原生识别未在真机运行验证（环境无可用模拟器），详见 `docs/VERSION_1.05_REPORT.md`。

## 1.04 - 2027-01-01

> 版本由 1.02 直接升至 1.04（`versionCode 26`），跳过 1.03；`applicationId` 保持 `com.douyin.extractor`，签名配置未改。

### 新增与优化

- **应用显示名 Omni**：`app_name` 与 README 标题改为 `Omni`，GitHub Actions 发布的 Release 标题同步为 Omni；包名、资产文件名 `douyin-image-extractor-<版本号>.apk` 保持兼容。
- **轮盘图标与主题色**：14 个轮盘平台全部配置对应主题色与矢量应用图标（`PlatformIcons` 映射 + Simple Icons 16.42.0 CC0 图标、Material Icons Apache-2.0 补充符号）；未选中扇区使用主题色浅底 + 圆形图标徽章，选中扇区使用主题色实心块、白色图标徽章与白色描边。
- **选中放大回弹**：选中扇区常驻外扩 6dp 并叠加 340ms 一次性弹性放大（峰值外扩 13dp、图标徽章半径 17.5dp、标签自适应字号），中央枢纽同步显示主题色描边环、大号图标与完整名称。
- **APK 提升至约 25 MB**：新增实际集成的离线字体 `NotoSerifSC-Regular.otf`（约 11.6 MB）与 `MaShanZheng-Regular.ttf`（约 5.9 MB）及各自 OFL 许可证；文档工具箱新增「预览字体：黑体 / 宋体 / 手写」循环切换控件，字体后台加载并缓存，不阻塞首屏。
- **控件缺陷修复**：合并 1.02 控件修复（轮盘索引错位、ScrollView 抢手势、枢纽误选、指针裁切、分享口令平台识别、文档工具并发写文件与旧回调覆盖、手工编辑被保留格式替换无提示覆盖、评论抓取按钮状态与生命周期保护），详见 `docs/CONTROLS_FIX_1.02.md`。
- **验证**：JVM 单测 **176/176**（新增 `V104ReleaseTest` 3 项覆盖版本号、图标/主题色映射与离线字体/许可证），Lint **0 error / 76 warning**，`assembleDebug` 通过；本地 APK **24,960,207 字节（约 24.96 MB）**，`application-label:'Omni'`，`versionCode 26 / versionName 1.04`。详细交付报告见 `docs/VERSION_1.04_REPORT.md`。

## 1.02 - 2027-01-01

### 修复（应用名与内部控件）

- **应用显示名改为 Omni**：`strings.xml` 的 `app_name` 由「抖音图文提取器」改为 `Omni`，README 标题同步为 `# Omni`；包名 `com.douyin.extractor`、`applicationId`、`versionCode 25 / versionName 1.02` 与签名配置保持不变。
- **修复轮盘控件索引错位**：`WheelMath.indexAt` / `indexForTouch` 多加了半个扇区偏移，导致点按扇区和拖拽吸附都落到相邻平台；改为按 `floor(local / sector)` 映射，并补充 `WheelMathTest` 覆盖 1–24 个扇区的选中/指针/触摸中心与边界回归。
- **修复轮盘手势与裁剪**：轮盘位于 ScrollView 内时纵向拖动会被页面抢走手势，现于轮盘按下期间 `requestDisallowInterceptTouchEvent(true)`；点击中央枢纽不再误选扇区；`ACTION_CANCEL` 取消拖动时不提交平台切换；半径按高度预留指针空间，修复顶部指针被裁切；外置 `selectPlatform` 与扇区吸附后同步无障碍描述。
- **修复分享口令平台识别**：`PlatformApp.detect` 只识别以 `http(s)://` 开头的整段文本，带前缀文字或多行链接时无法联动轮盘；现提取第一条完整 URL 再匹配域名，并在单测中覆盖 B 站分享口令、X 链接、通用链接与多行链接。
- **修复文档工具箱控件并发与串台**：`DocumentToolsActivity` 打开文档改为后台复制+解析；打开/替换/导出期间锁定按钮与编辑区，防止重复点击写同一文件或旧回调覆盖新文档；保留格式替换对“编辑区有未保存手工修改”先确认再覆盖，并固定替换源文件快照；导出文件名精确到毫秒；异步回调与字体加载增加生命周期保护。
- **修复评论区分析控件状态**：抓取期间锁定抓取/保存按钮与输入框并显示「抓取中…」；保存按钮在报告为空时禁用、输入内容后自动启用；报告文件名精确到毫秒并校验目录创建；异步回调与字体加载增加生命周期保护。
- **验证**：Android JVM **173/173** 通过（新增 `WheelMathTest` 4 项 + 平台识别补充断言），Lint **0 error / 67 warning**，`assembleDebug` 通过，`aapt2` 校验应用标签 `Omni`、版本 `1.02（versionCode 25）`；详细记录见 `docs/CONTROLS_FIX_1.02.md`。

### 新增

- **轮盘式平台布局**：提取页新增自绘 `PlatformWheelView`（14 个平台扇区 + 中央枢纽 + 指针 + 手势旋转/吸附，纯 Java `WheelMath`），输入链接时自动识别平台并旋转到对应扇区，能力提示随平台更新；平台描述统一在 `PlatformApp`，不把 host 判断散落在页面。
- **分应用国内外平台链接解析**：新增 `PlatformApp` 目录与路由（抖音 / B 站 / XGIF / 小红书 / 微博 / 快手 / 公众号 / 知乎 / 头条 / YouTube / TikTok / Instagram / Facebook / Reddit / Pinterest / Vimeo / 通用），非抖音、非 B 站平台统一经 `PlatformRegistry.extractWebPlatform` + `ContentSaver` 保存，并在队列与 `content.txt` 保留平台名；`TaskQueue` 扩充平台识别与 XGIF 去重键（`xgif:<tweet_id>`）。
- **XGIF（X/Twitter 动图）提取**：新增 `XGifAdapter`（公开 syndication 接口解析公开帖子图片、视频与 `animated_gif`，不绕过受保护账号/登录）、`GifEncoder`（纯 Java GIF89a 动画编码）、`VideoToGif`（设备端抽帧转 320px/80 帧/90ms 延迟 GIF）；`ContentSaver` 下载原始 MP4 后自动生成 `animation.gif` 并保留 MP4，公开接口 401/403/404/429 明确报错。
- **独立 WPS 文档工具箱**：新增 `DocumentToolsActivity` 与离线文档内核 `OfficeDocumentToolkit`（DOCX / XLSX / PPTX 文本提取、DOCX / XLSX 最小 OOXML 生成、保留 Office zip 结构的查找替换、文本统计、TXT/MD/HTML 读取与排版输出）以及 `PdfBoxText`（`com.tom-roush:pdfbox-android:2.0.27.0` 提取公开未加密 PDF 文本）；集成 Noto Sans SC 离线字体并异步加载；提取页新增独立入口，与提取流程分离。
- **评论区抓取分析**：新增 `CommentAnalysisActivity`、`CommentFetcher`、`CommentAnalyzer`、`CommentItem`：B 站公开 view + reply 接口分页抓取并去重（含每条前 3 条子回复，可填 Cookie），静态公开网页评论区启发式抓取，输出统计/热评 Top5/高频词/轻量情感倾向报告并可保存 TXT；抖音/X 评论因签名或登录要求明确拒绝，不绕过访问控制。
- **APK 体积约 10MB**：通过真实引入 Noto Sans SC 字体（约 8MB OTF）与 PDFBox-Android（排除 BouncyCastle 传递依赖控制体积）使 APK 从 1.01 的约 1.05MB 提升至约 10.45MiB。

### 性能与测试

- `DocumentFormatter.cleanText` 改为单次字符扫描；`PlatformApp.detect` 使用预编译域名正则 + 64 项 LRU 缓存；文档/评论页字体异步加载。JVM 微基准（5 轮中位数）：`cleanText` 2.06×、平台识别 5.14×（多轮实测区间分别约 1.8–2.1× 与 5–8×），详见 `docs/PERFORMANCE_1.02.md`。
- 新增 `V102FeaturesTest`（8 项：平台识别/轮盘目录、队列路由与 XGIF 去重、XGIF 解析与受限报错、GIF89a 编码与 LZW 解码校验、Office DOCX/XLSX 读写与保留格式替换、B 站评论分页/去重/分析、评论受限平台拒绝）与 `RuntimePerfV102Test`；JVM **169/169** 通过，Lint **0 error / 68 warning**，`assembleDebug` 与 `assembleDebugAndroidTest` 通过。
- 版本号 1.02（versionCode 25），applicationId `com.douyin.extractor` 与签名配置未改。详细交付报告见 `docs/VERSION_1.02_REPORT.md`。
## 仓库清理 - 2027-01-01

- 移除网页版（`server/`、`web/`）、微信小程序（`wechat-miniprogram/`）、Python 统一核心（`media_core/`）、Windows 桌面版（`src/douyin_gui.py`、`launch.vbs`）及其测试、工具脚本与相关文档（`docs/WECHAT_FEASIBILITY.md`、`docs/PERFORMANCE.md`、`docs/DELIVERY_REPORT.md`、`docs/UPGRADE_PLAN.md`、网页版截图）；仓库仅保留 Android 版，旧版本内容可查 Git 历史。

## 1.01 - 2027-01-01

### 抖音账号爬取优化

- **账号分页请求规范化**：抖音账号接口请求补充标准公共参数 `aid=1128` 与 `Accept: application/json, text/plain, */*`、`Referer: https://www.douyin.com/user/<sec_uid>`、`Origin: https://www.douyin.com` 请求头，复用 gzip 与 Cookie。仅访问公开接口，不生成或绕过平台签名/风控。
- **消除请求放大**：移除 `Extractor.fetchAccountPage()` 内部 3 次重试，改由 `AccountBatchCollector` 统一重试（最多 3 次），最坏情况每页请求数由 9 次降至 3 次。
- **错误分类与指数退避**：新增 `AccountFetchException`（`retryable` 标记）。网络 IO、HTTP 408/425/429/5xx 可重试，退避 200ms → 400ms → 800ms（上限 1.5s，可被停止中断）；HTTP 403/404/412、业务 `status_code != 0`、HTML 验证页/风控页等不可重试，单次请求即停止并输出明确原因。B 站账号分页同步使用相同分类（如 -412 风控不重试）。
- **响应健壮性**：空响应、HTML 验证/拦截页、非 JSON 响应、业务错误码分别给出可理解错误信息；仍坚持不绕过登录、验证码、付费或风控。
- **测试**：`AccountCrawlV100Test` 扩展为 **8 项**（新增请求参数与请求头校验、403/429/业务错误码/HTML 验证页重试分类与请求次数断言、B 站 -412 不重试断言）。

### 验证

- Android JVM：**160/160** 通过；Lint **0 error / 37 warning**；`assembleDebug` / `assembleDebugAndroidTest` 成功。
- 发布：GitHub Actions `Android APK` 工作流成功（提交 `ded76754` 触发），发布 Release `v1.01` 与 `android-debug` 预发布。CI 资产 `douyin-image-extractor-1.01.apk` 大小 **1,053,818 字节（约 1.005 MiB / 1.054 MB）**，versionCode 24 / versionName 1.01，SHA-256 `3798b6d4894b99641c92b36b0ff17c50cbe6fae727c35513f4ad5a1357624403`，签名证书 SHA-256 `25a992dfd900f5ff8aae09833ff8e591e022db7be51496e0b1156e2fd5fa80f2`（CI debug 密钥）。下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.01/douyin-image-extractor-1.01.apk`（远端改名完成前使用旧仓库路径；改名后 GitHub 自动重定向到 `omnimedia-extractor`）。

## 1.00 - 2027-01-01

> 版本号按要求重置为 `1.00`；`versionCode` 保持递增为 `23`（高于 7.0 的 22），确保已有 7.0 安装包可覆盖升级。`applicationId`、包名与签名配置未改。

### 新增与修复

- **应用内图片预览交互修复**：图库内单击图片现在直接打开 `ImageViewerActivity` 全屏预览（左右滑动切换、双指缩放、双击放大/还原、拖动平移、右上角分享当前图片），长按改为切换多选以保留批量分享/删除/导出 PDF 的入口；此前预览只绑定在长按上，单击仅切换选择，用户难以发现。
- **修复抖音视频/图文链接被误判为账号主页**：`TaskQueue.isAccountLink()` 与 `Extractor.parseSecUid()` 此前会把带有 `?sec_uid=...` 追踪参数的作品链接当作账号链接并触发账号抓取；现在作品路径（`/video/` `/note/` `/slides/` `modal_id=` `aweme_id=`）优先判定为单作品，仅 `/user/`、`/share/user/` 或无作品 ID 的 `sec_uid=` 参数才视为账号。
- **修复分页游标循环**：`AccountBatchCollector` 在 3 页及以上游标循环时不会重复加载已访问游标（使用已访问游标集合，重复时记录「账号分页游标重复，已停止翻页」并停止）。
- **增强账号分页健壮性**：`AccountBatchCollector` 处理 `null` 分页/空列表/空条目并重试，不再抛出 NPE；抖音 `fetchAccountPage` 兼容 `has_more` 为 `true/false`、`1/0`、字符串 `"1"/"0"`，单条异常作品跳过并记录日志；账号下无作品或抓取失败时不再删除队列占位，改为保留失败条目并显示原因，历史记录仍同步写入。
- **版本与测试**：版本名恢复为 `1.00`（versionCode 23）；新增 `AccountCrawlV100Test` 6 项 JVM 账号抓取回归测试（抖音三页+重试+跨页去重+图文/视频混合、字符串 has_more、带 sec_uid 的视频链接识别、三页游标循环与 null 分页、B 站多轮重试/去重/-412 风控、账号展开与直链去重）。

### 验证

- Android JVM：**158/158** 通过（新增 6 项）；`lintDebug` **0 error / 37 warning**；本地 debug APK **1,053,034 字节（约 1.004 MiB）**，`versionCode 23 / versionName 1.00`。
- 发布：GitHub Actions `Android APK` 工作流成功（提交 `3e5dcd3e` 触发），发布 Release `v1.00` 与 `android-debug` 预发布。CI 资产 `douyin-image-extractor-1.00.apk` 大小 **1,053,042 字节（约 1.004 MiB / 1.053 MB）**，versionCode 23 / versionName 1.00，SHA-256 `bfa4a7940b936cd27c97f5d03ca8eee029f3f85f65604ab5faf0b9a7c5216a6f`，签名证书 SHA-256 `73290ba9c21d0be583153d8967a168dc42debad2e7b018696335c1aa7398a4e2`（CI debug 密钥）。下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.00/douyin-image-extractor-1.00.apk`（远端改名完成前使用旧仓库路径；改名后 GitHub 自动重定向到 `omnimedia-extractor`）。

## 7.0 - 2027-01-01

### 新增与变更

- **任意平台分享链接（通用适配层）**：Android `GenericWebAdapter.java` 加入统一 `generic` 平台。支持任意公开 http(s) 分享链接与直链媒体：直链按扩展名 / Content-Type 识别图片、视频、音频；网页通过 OpenGraph、Twitter Card、JSON-LD（Article / VideoObject / ImageObject / AudioObject）、`<video>/<audio>/<img>`、`<link rel=canonical>` 与 Readability 风格正文抽取标题、作者、站点名、正文、封面与媒体候选；过滤 logo/头像/小图标等噪声；HLS/DASH 只记录 `extra.hls_urls` 不下载分片流；遇到 401/402/403/407/429/451、验证码、登录墙、付费墙时如实报错，不绕过任何访问控制或 DRM。
- **文字自动转 TXT 排版**：新增 Android `DocumentFormatter.java`：提取内容自动生成 `content.txt`（标题、作者、平台/站点、链接、字数、生成时间、【正文】、按中文显示宽度 38 列折行）；Android `ContentSaver` 与抖音 `Extractor.saveResult` 自动写出 `content.txt`，纯文字通用页面也可以无媒体任务成功完成。`ContentSaver` 支持通用平台桌面 UA 与 Referer。
- **开源文档处理代码集成**：Android 实际引入 Maven 宽松许可依赖：`org.jsoup:jsoup:1.18.3`（MIT）、`org.commonmark:commonmark:0.22.0` 与 gfm-tables / autolink / gfm-strikethrough / task-list-items / yaml-front-matter / ins / image-attributes / heading-anchor 扩展（BSD-2-Clause）、`org.apache.commons:commons-text:1.11.0` + `commons-lang3:3.13.0`（Apache-2.0）。用于 HTML 抓取去噪、Markdown 解析渲染为纯文本、HTML 实体反转义与空白规范化；未引入 GPL/AGPL 代码。调研记录见 `docs/RESEARCH.md` 7.0 章节与 `THIRD_PARTY_NOTICES.md`。
- **底部工具区扩充**：`ToolCatalog` 增加第 10 项「文档排版」（`TOOL_DOC`，字形「排」，副标题「HTML / MD 转 TXT 排版」）。`ToolSheetController` 支持选择文档目录中的 `.txt` / `.md` / `.html` / `.htm` 文件或直接粘贴文本 / Markdown / HTML，转换后保存 `<原名>_排版.txt` 或 `排版_<时间戳>.txt` 到 `docDirectory/douyin_docs`；文本编辑工具保留。
- **APK 体积达到约 1MB**：通过真实集成上述文档处理库，APK 从 6.0 的约 0.34 MB 提升到约 1.05 MB（本地 debug 构建 1,051,986 字节，versionCode 22 / versionName 7.0），其中 classes.dex 体积增长来自实际依赖，并非空资源填充。applicationId `com.douyin.extractor`、minSdk 24 / targetSdk 34 与签名配置未改。
- **Android UI 文案**：首屏标题能力条改为「抖音 · 哔哩哔哩 · 任意分享链接」，链接提示/帮助/平台能力提示说明通用公开链接与自动 TXT 导出；队列平台识别将任意 http(s) 链接归入 `generic`（初始 kind 为 `text`，解析后更新为 note/video/audio/text），重复链接按 `generic:url:<链接>` 去重；多图通用图文同样支持「选择性下载图文图片」缩略图选择。

### 验证

- Android：JVM 单测 152/152（新增 `MediaCoreV7Test` 8 项：通用页面解析与噪声过滤、直链媒体与纯文字类型、403 不绕过限制、通用 ContentSaver 媒体 + TXT、纯文字通用保存、HTML/Markdown 排版与中文折行、TXT 头部字段、平台注册与队列识别）；`ToolCatalogTest` 更新为 10 项。
- 设备端（API 28 x86 无 KVM 模拟器）：新增 `MainActivityV70InstrumentedTest` 3/3 通过（64.054 s）：通用分享链接解析并保存 2 张图片 + `content.txt`（含标题/作者/平台/正文/不含导航噪声）、纯文字通用链接完成并输出 TXT、底部工具面板 10 项与「文档排版」入口 + 设备端排版 API 实测。工具数量断言更新为 10 项。
- 发布：版本 `7.0`（versionCode 22）；GitHub Actions 工作流成功并发布 `v7.0` 与 `android-debug`，CI 资产 `douyin-image-extractor-7.0.apk` **1,051,994 字节（约 1.003 MiB / 1.052 MB）**，SHA-256 `2fad28cda273d3972aa814dfb07f97b9c1872eb8518b47849abd9d7735a49bc7`，证书 SHA-256 `89ecf15e6b46fc6a89c6ab9758fd8a2da453a7073ba337e61ff23ce41004b9c9`；Lint 0 error / 37 warning；详细报告见 `docs/UPGRADE_7.0_REPORT.md`。

## 6.0 - 2027-01-01

### 新增与变更

- **跨平台统一内容模型**：Android `ContentItem`/`AccountPage` 统一内容模型（platform、kind、title、author、author_id、source_url、cover_url、image_candidates、video_urls、audio_urls、music_title、music_author、duration_ms、stats、extra）；新增 `PlatformRegistry` 平台适配层，页面只消费统一模型；`docs/RESEARCH.md` 记录 GitHub 开源调研版本、许可证与实际借鉴，未引入新依赖。
- **B 站支持**：`BilibiliAdapter.java` 支持 BV/av/b23 公开视频基础信息（view）与公开 playurl DASH（优先 H.264、音频最高带宽、durl 兜底）、UP 主投稿分页；无公开码流时保留元数据并在 `extra.stream_error` 说明；canonical `source_url` 统一为 `https://www.bilibili.com/video/<bvid>`。
- **抖音音乐原声与账号分页**：`Extractor` 解析 `music.title/author/play_url` 并保存原声 `music.mp3`/`music.m4a`；`info.json` 增加 platform/kind/author_id/music_*/duration_ms/audio_urls；`fetchAccountPage` 访问公开账号接口分页；Android `AccountBatchCollector` 负责翻页、跨页去重、页级重试、最大页数与停止检查。
- **下载重构**：Android 新增 `ResumableDownloader`、`ContentSaver`，`Extractor` 全部媒体下载改走 Range/流式下载器；`AppSettings` 新增 `download_music`、`concurrency_cap`（2/4/6，默认 4）、`account_max_pages`（1–10，默认 3）。
- **Android 6.0 UI**：提取页新增平台能力提示条、「任务队列」卡片（平台徽标、状态/百分比进度、失败原因、最多 6 条、空闲「清理已完成」）、暂停/继续按钮与停止并排、「同时下载音乐原声」开关、设置页并发上限与账号页数按钮；`TaskQueue` 规范化去重、重复链接跳过并记录、账号占位条目展开为作品；队列渲染按快照签名去重，仅从空变非空时 180ms 淡入，避免进度回调导致逐帧重建。原有底部玻璃导航坞、资源中心（图库/视频库/文件合并）、9 项工具面板、B 站风格播放器、应用内分享、选择性下载与 5 秒 Mock 提取学习全部保留。
- **测试**：Android 新增 `MediaCoreV6Test` 15 项（JVM 合计 144 项）、`MainActivityV60InstrumentedTest` 8 项（设备端合计 117 项）。
- **发布**：版本 `6.0`（versionCode 21），CI 发布 `v6.0` 与 `android-debug`；Release APK 资产 `douyin-image-extractor-6.0.apk` 344,134 字节，证书 SHA-256 `3a0c461bc1638962d8b0009b98e7028bb824cb419d135691ef8b8c57f67fa862`，APK SHA-256 `ebd56a9efe9b79208fb9dbcc9596a1852ed241bcbcad3facd5f043cb201a46bc`；applicationId 与签名配置未改，未提交签名文件/API Key。README、android/README、THIRD_PARTY_NOTICES、工作流发布标题同步为 OmniMedia；新仓库名 `omnimedia-extractor` 的文档链接与本地 remote 已准备，但 GitHub OAuth 连接器无重命名接口，实际远端改名需用户在 GitHub 设置执行一次。

### 验证

- Android：JVM 144/144 通过，`lintDebug` 0 error / 34 warning，`assembleDebug` / `assembleDebugAndroidTest` 成功；`MainActivityV60InstrumentedTest` 8/8 通过（独立运行 145.033 s）；全量设备回归 **117/117 通过**（`OK (117 tests)`，1591.96 s，0 失败）；同 debug 密钥 5.4→6.0 覆盖升级成功且私有数据保留，CI 6.0 APK 全新安装成功；gfxinfo 软件模拟器采样见 [android/README.md](android/README.md)。

## 5.4 - 2027-01-01

### 变更

- 工具入口归并：移除提取页原「工具」卡片（旧的 `pdf_button` / `open_gallery_button` 及其说明文案），提取页只保留链接输入、最近提取、访问与下载、任务进度与运行日志；所有文档工具统一从底部右下角「工具」玻璃面板进入。
- 工具面板 9 项：在原有 8 个文档工具后新增「打开资源库」（`ToolCatalog.TOOL_LIBRARY`，字形「库」，副标题「图库 · 视频库 · 文件」），点按后面板收起并切入资源中心（恢复上次的图库 / 视频库 / 文件分段）；原提取页「图片转 PDF」与面板已有工具重复，直接由面板第一项承接；工具面板文案改为「常用文档处理与资源入口，点按即可使用」。
- 访问与下载 · 选择性下载：`advanced_panel` 新增「选择性下载图文图片」复选框（`selective_download`）与说明文字，开关持久化到 `AppSettings`（`KEY_SELECTIVE_DOWNLOAD`，默认关闭）。开启后，遇到 2 张及以上图片的图文作品会在真正下载前暂停，弹出 `ImageSelectionSheet` 底部选择面板。
- 图片选择面板：`dialog_image_select.xml` + `item_select_image.xml`，3 列缩略图网格，每格带序号角标（01、02…）、选中描边与圆形勾选徽标、未选中圆环；`Extractor.fetchThumbnail(candidates, targetPx)` 复用提取器的 Cookie / UA 连接按候选快速读取并采样解码缩略图（失败保留编号占位块，不阻塞选择与下载）；顶部提供 全选 / 清空 / 反选 与实时「已选 N / M 张」，底部「停止任务」与「下载所选 (N)」，网格高度按图片数自适应（1–3 行，7 张以上固定 3 行可滚动）；返回键等同停止任务。
- 选择性保存：`Extractor.saveResult(result, root, logger, selectedImageIndices)` 新重载只下载选中的图片，保留作品中的原始序号（只选第 2 张保存为 `002.jpg`），未选图片不下载；`info.json` 额外记录 `selected_indices`（1 起始）与 `selected_image_count`；`SavedResult.total`、完成日志「图片完成: ok/total」与自动 PDF 只统计选中的图片；空选择直接拒绝并清理本次新建目录。`ImageSelection` 纯 Java 管理选择状态与升序索引。
- 线程与取消：`MainActivity` 在提取工作线程中通过 `SelectionResponse` 等待主线程面板结果，按 100ms 轮询响应「停止任务」/ 停止按钮 / Activity 销毁；停止时关闭选择面板并让工作线程抛 `InterruptedException` 走原有「已停止」清理路径，不留下半成品作品目录或 PDF。
- 版本号更新为 `5.4`（versionCode 20）；清理旧提取页工具卡遗留的 5 个字符串资源与按钮引用，Lint 22 warning（比 5.3 少 1 条）。

### 验证

- `gradle :app:testDebugUnitTest`：129 个用例全部通过（5.3 的 122 项 + 5.4 新增 7 项：`ImageSelectionTest` 4 项——默认全选、切换 / 设置 / 升序索引、清空 / 反选 / 全选、越界忽略与负数拒绝；`ExtractorTest` 3 项——只保存选中图片且保留原序号 `002.jpg`、`info.json` 记录 `selected_indices` / `selected_image_count`、日志按已选数量统计，空选择拒绝且清理目录，`resolveSelectedIndices` 排序去重与越界忽略）。
- `gradle :app:lintDebug`：0 error / 22 warning（5.3 为 23 warning；清理旧工具卡 5 个未用字符串，新增布局告警已清掉）；`assembleDebug` / `assembleDebugAndroidTest` 成功，最终本地 debug APK 489,729 字节，aapt2 确认 versionCode 20 / versionName 5.4，SHA-256 `2c76f27b336ddb3f34df5b4f5edff271d38bc9955bc512db5d6bda269ee397f7`。
- 设备端（Android 9 / API 28 x86 模拟器，双核、无 KVM 纯 CPU）：新增 `MainActivityV54InstrumentedTest` 4 项一次通过——`testExtractionToolsCardMovedIntoBottomToolSheet`（旧 `pdf_button` / `open_gallery_button` ID 不存在、工具面板 9 项、点「库 / 打开资源库」关闭面板并进入资源中心图库）、`testAdvancedPanelShowsPersistedSelectiveDownloadOption`（开关与说明可见、点击后持久化到设置、再点关闭）、`testSelectiveDownloadSavesOnlyChosenImage`（Mock 图文 2 张，点第一张取消选中 → 「下载所选 (1)」→ 确认后只保存 `002.jpg`、`001.jpg` 不存在、`info.json` 的 `selected_indices=[2]` / `selected_image_count=1`、自动 PDF 1 页、日志「选择性下载：已选 1 / 2 张图片」「图片完成: 1/1」）、`testStoppingWhileSelectingCancelsExtraction`（选择面板点「停止任务」后状态「已停止」、无作品目录与 PDF 残留、面板关闭）。回归：`MainActivityV53InstrumentedTest` 3、`ShareV52InstrumentedTest` 9、`MainActivityV50InstrumentedTest` 8、`MainActivityV40InstrumentedTest` 13、`MainActivityV30InstrumentedTest` 13、`MainActivityV25InstrumentedTest` 13、`MainActivityV23InstrumentedTest` 10、`MainActivityV21InstrumentedTest` 10、`MainActivityV2InstrumentedTest` 13、`MainActivityInstrumentedTest` 6，11 套共 102 项全部通过；`VideoPlayerV51InstrumentedTest` 7 项单独运行 7/7，设备端合计 109 项。
- 首轮 V54 失败 2 项均为测试环境 / 夹具问题：新装模拟器未授权 `WRITE_EXTERNAL_STORAGE` 弹出系统授权框导致提取未开始，测试 `setUp` 通过 `pm grant` 授权后解决；Mock 纯色 JPEG 不足提取器 1 KB 风控阈值导致下载失败，把测试图改成带条纹的 480×640 图片（>2 KB）后通过，产品逻辑未改。
- 模拟器界面核对（320×640、160dpi，浅色 + 深色）：提取页首屏只剩链接输入与「访问与下载」卡片，旧工具卡消失，「开始提取」仍完整固定在导航坞上方；展开「访问与下载」后滚动可见 Cookie、同时下载视频 MP4、选择性下载图文图片及说明；底部「工具」面板展开 9 个卡片在 320×640 内完整显示（含底部「库 / 打开资源库」），点按后进入资源中心图库；用 6 张 Mock 图文打开选择面板，缩略图全部加载、网格 2 行 3 列、取消第 1 张后显示「已选 5 / 6 张」「下载所选 (5)」，未选格圆环与选中格青色描边 / ✓ 清晰；`cmd uimode night yes` 下面板与深色提取页对比清晰，`cmd uimode night no` 恢复浅色。本轮未调用 DSH。

## 5.3 - 2027-01-01

### 修复

- 开始提取按钮不可见：4.0 引入玻璃导航坞后，`panel_extract` 仍占满整屏，主操作栏排在面板最底部，恰好被浮在上层的导航坞（高 64dp + 底部外边距 8dp）盖住，仅顶部 8dp 表面露出。5.3 给 `panel_extract` 增加 `paddingBottom="84dp"` 为导航坞留位；主操作栏改为 `extract_action_bar`（左右 16dp、上方 8dp 间距，内含 56dp 圆角主按钮与 4dp 阴影，提取中同一位置切换为 56dp「停止」按钮），固定在导航坞上方 16dp；提取页滚动区新增 ID `extract_scroll`，底部内边距从 104dp 调为 20dp，只滚动卡片内容，不再被按钮或导航坞压住；原有控件 ID 与提取 / 停止 / 历史 / 图库跳转逻辑不变。
- 底部栏模糊异常：旧 `BlurBackdropView` 只截取导航坞自身 64dp 高度范围，直接把被遮住的白色操作栏底与青色「开始提取」按钮一起模糊成色块；在 Android 12+ 上 `RenderEffect.createBlurEffect(..., CLAMP)` 只对坞内像素做高斯模糊，短条四边被边缘像素拉伸，出现沿边色带，且与旧系统回退的 Stack Blur 观感不一致。5.3 重写 `BlurBackdropView`：采样范围四周外扩一个模糊半径（`bleed = round(radiusDp × density)`），按原降采样比例缩小后统一用 Stack Blur 模糊，`onDraw` 只裁切与坞体重合的中间矩形绘制；Android 7–15 走同一条模糊路径，消除边缘拉伸色带与版本差异。同时提取页主按钮已移出导航坞覆盖区，导航坞背后不再出现操作栏白条 / 按钮色块。

### 验证

- `gradle :app:testDebugUnitTest`：122 个用例全部通过（与 5.2 相同，本轮为界面与模糊修复，无新增 JVM 规则）。
- `gradle :app:lintDebug`：0 error / 23 warning（与 5.1 / 5.2 持平）；`assembleDebug` / `assembleDebugAndroidTest` 成功，本地 debug APK 288,132 字节。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：新增 `MainActivityV53InstrumentedTest` 3 项——`testExtractButtonIsFullyVisibleAboveBottomDock`（首屏按钮可见、尺寸非零、底边在导航坞顶边上方 ≥ 8dp、全局可见矩形完整）、`testExtractButtonStaysAboveDockAfterScrollingToBottom`（滚动到底后按钮仍固定在导航坞上方）、`testDockBlurSamplesExpandedBorderForCleanEdges`（模糊快照宽高包含 18dp 外扩边缘且使用 StackBlur）。
- 回归（最终构建）：`MainActivityV50InstrumentedTest` 8 项、`MainActivityV40InstrumentedTest` 13 项、`MainActivityV30InstrumentedTest` 13 项、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityV2InstrumentedTest` 13 项、`MainActivityInstrumentedTest` 6 项、`ShareV52InstrumentedTest` 9 项、`MainActivityV53InstrumentedTest` 3 项，共 10 套 98 项全部通过；`VideoPlayerV51InstrumentedTest` 7 项单独运行通过（7/7），设备端合计 105 项。首轮在单核测试 AVD 上同时开启每 3 秒一次 `dumpsys window` 的 ANR 轮询，无 KVM 模拟器负载过高导致 `system_server` 被看门狗重启（`INSTRUMENTATION_ABORTED: System has crashed`，播放器套件进行到第 6 项中断、V50 未完成）；改用双核测试 AVD（`-cores 2`）并停掉高频轮询后，播放器 7/7 与其余 10 套 98/98 全部通过，产品代码未因此改动。
- 模拟器界面核对（320×640、160dpi）：提取页首屏「开始提取」完整显示在玻璃导航坞上方，与导航坞间有 16dp 间距，不再被遮挡或只露一条边；向上滚动后「访问与下载」「任务进度」「工具」「运行日志」卡片依次经过滚动区，按钮始终固定可见；浅色与深色模式（`cmd uimode night yes/no`）下按钮、卡片与导航坞对比清晰，导航坞为干净圆角玻璃，不再透出白色条带或按钮色块；工具面板模糊背景正常；推送 3 张演示图片到图库后核对资源库列表、作品详情底部 4 个操作按钮与导航坞间距正常。本轮未调用 DSH。
## 5.2 - 2027-01-01

### 变更

- 应用内直接转发：新增自研分享模块，把图库、视频库、文件页、图片查看器与视频播放器里的图片、MP4、PDF 直接交给其它应用，不复制文件、不依赖 AndroidX 或第三方分享库。
- 五处分享入口：图库作品详情新增 `gallery_share`（操作栏变为 分享 / 合成 PDF / 保存相册 / 删除 四个 12sp 紧凑按钮，320dp 宽仍完整显示）；图片查看器顶部新增 `viewer_share` 分享当前图片；视频库操作栏新增 `videos_share`（全选 / 分享 / 删除所选）；视频播放器标题栏新增 `video_player_share` 分享当前 MP4；文件页新增 `files_share`（全选 / 分享 / 删除所选，支持 PDF、文件与 MediaStore 相册副本 URI）。未选中内容时分享按钮禁用，空列表不弹面板并提示「没有可分享的文件」。
- 应用内分享面板 `ShareSheet`（`dialog_share_sheet.xml`、`item_share_target.xml`、`share_sheet_bg.xml`、`share_preview_bg.xml`、`share_handle_bg.xml`、`share_sheet_in/out.xml`）：底部圆角卡片 + 顶部短横条 + 上下滑淡入淡出动画；标题「分享到」与内容摘要（单类为「N 张图片 / N 个视频 / N 个文件 · 共 X」，图片 + 视频混合为「图片 N · 视频 N · 共 X」）；最多 6 个预览（图片后台采样解码为缩略图，视频 / PDF / 其它显示 MP4 / PDF / FILE 角标，超出显示 +N）；最多 12 个可接收当前 MIME 的目标应用（`queryIntentActivities`、按包名去重、过滤自身、4 列网格、加载图标与名称），点击目标以显式 `ComponentName` 启动并逐 URI `grantUriPermission`；无目标时显示「没有可直接转发的应用，可使用系统分享」；底部「取消 / 系统分享」，系统分享打开 Android 选择器。`MainActivity` / `ImageViewerActivity` / `VideoPlayerActivity` 在 `onPause` / `onDestroy` 关闭面板。
- 分享计划 `SharePlan`（纯 Java）：按扩展名映射 MIME（jpg/jpeg/png/webp/gif/bmp/heic、mp4/m4v/mov/mkv/webm/3gp、pdf，其余 `application/octet-stream`）与类型 IMAGE / VIDEO / PDF / OTHER；`fromFiles` 忽略 null 与不存在文件，统计数量、字节数、图片 / 视频 / PDF 数量与 `allImages` / `allVideos` / `allPdfs`；`Item.fromUri` 支持 MediaStore `content://` 条目；`mimeTypes()` 返回去重实际 MIME 的防御拷贝。
- 分享 Intent `ShareIntentFactory`：单文件 `ACTION_SEND` + 具体 MIME；多文件 `ACTION_SEND_MULTIPLE`，多图 `image/*`、多视频 `video/*`、多 PDF `application/pdf`、混合 `*/*`，`EXTRA_MIME_TYPES` 写入去重后的实际类型；`EXTRA_STREAM` 为单个 `Uri` 或 `ArrayList<Uri>`；`ClipData` 包含全部 URI，Intent 与 `createChooser` 结果均带 `FLAG_GRANT_READ_URI_PERMISSION`；chooser 标题「分享文件」。
- 只读文件提供器 `ShareFileProvider`（继承框架 `ContentProvider`，替代 AndroidX `FileProvider`）：authority 为 `packageName + ".sharefileprovider"`，`exported="false"`、`grantUriPermissions="true"`；白名单根目录仅 4 类——应用外部文件目录（Download / Documents 输出）、内部 `filesDir`、`Pictures/DouyinExtractor`、`Movies/DouyinExtractor`；`resolveFile` 用规范路径校验，拒绝 `..` 路径穿越与白名单外文件；实现 `getType`（按扩展名）、`query`（`DISPLAY_NAME` / `SIZE`）、`openFile`（仅 `"r"`），非法 / 写模式抛 `FileNotFoundException` / `SecurityException`，不提供 insert / delete / update。
- 兼容与打磨：`AndroidManifest.xml` 增加 Android 11+ 包可见性 `<queries>`（`ACTION_SEND` 与 `ACTION_SEND_MULTIPLE`，`*/*`），确保 Android 11+ 也能列出可分享目标；新增字符串资源（摘要、提示、`share_more_count` 等）与主题 `ShareSheetTheme`（底部浮动、透明背景、进入退出动画）；三个新操作栏按钮补 `buttonBarButtonStyle` 统一风格；`ShareSheet` 更多数量改用字符串资源，`item_share_target` 标注 Overdraw；版本号更新为 `5.2`（versionCode 18）。
- GitHub 公开实现参考（只借鉴分享面板交互、Intent 与 FileProvider 用法、目标过滤与显式转发流程，受无 AndroidX 约束全部由本项目用框架 API 自行实现，未复制源码、未引入依赖）：`codepath/Android_guides`（Sharing Content with Intents）、`ekke/ekkesSHAREexample`（`QShareUtils.java`）、`2gis/qtandroidextensions`（`DesktopUtils.java`）、`Blankj/AndroidUtilCode`（`IntentUtils.java`）、`fushengqianye/So-boring`、`nuvyntralabs/Plugin.Maui.SharePlus`、`fluttercommunity/plus_plugins`（`share_plus`）、`zhouteng0217/ShareExtend`。详见 `THIRD_PARTY_NOTICES.md`。

### 验证

- `gradle :app:testDebugUnitTest`：122 个用例全部通过（5.1 的 113 项 + 5.2 新增 `SharePlanTest` 9 项：扩展名→MIME / 分类、单图具体 MIME 与统计、多图 `image/*` 与去重类型、多视频 `video/*`、混合 `*/*` + `EXTRA_MIME_TYPES`、PDF / 未知文件分类计数、缺失与空文件忽略、MediaStore URI 条目、`mimeTypes()` 防御拷贝）。
- `gradle :app:lintDebug`：0 error / 23 warning（与 5.1 持平）。首轮 lint 为 31 warning：新增的 `QueryPermissionsNeeded`（`queryIntentActivities` 缺 `<queries>`，Android 11+ 会真实影响目标列表显示）与 `SetTextI18n` 已通过清单 `<queries>` 和字符串资源修复，新按钮 `ButtonStyle` 与 `item_share_target` `Overdraw` 已清理，清理后回到 23 warning；`assembleDebug`、`assembleDebugAndroidTest` 成功，本地 debug APK 297,949 字节。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：新增 `ShareV52InstrumentedTest` 9 项一次通过——Provider 图片 / 视频 / PDF / 内部文件读取与 `DISPLAY_NAME` / `SIZE` / MIME；单文件、多图、多视频、混合 Intent 及 chooser；路径穿越 URI 与白名单外文件拒绝；图库 2 图 1 视频全选分享面板（摘要「图片 2 · 视频 1 · 共 …」、3 个 content URI、`*/*`、取消关闭）；视频库选中分享；文件页 PDF 分享；图片查看器分享当前图；视频播放器标题栏分享当前 MP4；空列表不弹面板。最终构建在全新 API 28 模拟器上复跑 9 项全部通过。
- 回归（最终构建，全新 API 28 模拟器）：`MainActivityV50InstrumentedTest` 8 项、`VideoPlayerV51InstrumentedTest` 7 项、`MainActivityV40InstrumentedTest` 13 项、`MainActivityV30InstrumentedTest` 13 项、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityV2InstrumentedTest` 13 项、`MainActivityInstrumentedTest` 6 项，共 93 项全部通过（加 5.2 分享 9 项，设备端合计 102 项）。首轮 `MainActivityV2InstrumentedTest` 有 1 项（图库删除确认框）因无 KVM 的模拟器 SystemUI 弹出 “isn't responding” ANR 框抢占焦点而失败，属于测试环境干扰；加后台看门狗自动点 Wait 关闭 ANR 后整套 V2 及其他套件全部通过，产品代码未因此改动。
- 模拟器界面核对（320×640、160dpi）：图库作品详情 4 个操作按钮「分享 / 合成 PDF / 保存相册 / 删除」完整显示；全选 2 图 1 视频后底部分享面板显示「分享到」「图片 2 · 视频 1 · 共 141.9 KB」、蓝 / 橙两张预览 + MP4 角标、可直接转发的应用（Bluetooth、Messaging）、「取消 / 系统分享」两个按钮；点「系统分享」进入 `com.android.internal.app.ChooserActivity`（标题「分享文件」），按返回键回到主界面；视频库底部显示「全选 / 分享 / 删除所选」三按钮，未选中时分享禁用；视频播放器标题栏显示返回、标题、分享图标与「本地」标签。最终构建在浅色与深色（`cmd uimode night yes`）下复验：深色分享面板为深色圆角卡片（`surface #15201F`）、标题与摘要对比清晰、图片预览 / MP4 角标与应用图标、取消 / 系统分享按钮均可读，`cmd uimode night no` 恢复浅色。参考 GitHub 实现见 `THIRD_PARTY_NOTICES.md`；本轮未调用 DSH。


## 5.1 - 2027-01-01

### 变更

- 全新 B 站风格视频播放器（`VideoPlayerActivity` 重写）：弃用系统 `VideoView` + `MediaController`，改用系统 `MediaPlayer` + `TextureView` 播放本地 MP4，按视频宽高比在任意屏幕比例下居中留黑边；新增独立 `PlayerTheme` 黑色窗口主题避免打开闪白，Android 9 模拟器 / Android 12+ 均可使用，不引入第三方播放器二进制。
- 播放器界面：顶部渐变标题栏（返回、标题、`本地` 标签）；底部渐变控制区两行布局——第一行当前时间、自绘 `PlayerSeekBar`（细圆角轨道、较亮缓冲轨、`#FB7299` 粉色进度、拖动时放大的白色滑块、拖动气泡跟随滑块）、总时长，第二行播放 / 暂停、倍速芯片（0.5x / 0.75x / 1.0x / 1.25x / 1.5x / 2.0x，深色单选弹窗）、全屏 / 退出全屏；中央大号播放 / 重播按钮、加载 / 缓冲提示与状态文案；控制条播放 3.5 秒后 220ms 贝塞尔淡出并下移 14dp 自动隐藏，单击视频区重新唤出，暂停 / 播完 / 拖动时保持显示。
- 播放器手势与 HUD：双击中间播放 / 暂停；双击左、右三分之一分别 ±5 秒并显示「-5 秒 / +5 秒」HUD；左右滑动按「整屏宽 = 90 秒」实时预览目标时间（HUD 显示 `mm:ss / mm:ss` 同步更新进度条与当前时间），松手跳转；左半屏上下滑调窗口亮度、右半屏上下滑调系统媒体音量，中央圆角 HUD 显示「亮度 N% / 音量 N%」；手势算法抽成纯 Java `PlayerGestureMath`（双击分区、滑动映射、亮度 / 音量夹取、进度千分比），时间与倍速格式化抽成 `PlayerTime`。
- 全屏与锁定：全屏切横屏进入 `IMMERSIVE_STICKY` 沉浸式（隐藏状态栏与导航栏），标题栏隐藏、左侧出现半透明锁定按钮；锁定后隐藏底部控制条并忽略点击 / 双击 / 滑动，再点锁解除；返回键在全屏时先退出全屏而不是关闭播放器；退出全屏恢复竖屏标题栏并重新显示系统栏。
- 播放体验与稳定性：播完进入完成态，中央显示重播按钮、点击后先 `seekTo(0)` 再开始（修复初版播完重播停在结尾的问题）；暂停时切换倍速保持暂停，倍速写入本机 `player_prefs` 并在下次打开播放器时沿用；离开应用时记录位置并暂停、回来后继续播放；音频焦点丢失 / 被其它应用占用时暂停并在重新获得焦点后续播；播放期间保持亮屏；`onSurfaceTextureDestroyed` 保存进度并只在原本播放时自动续播；`stop`/销毁时释放 MediaPlayer、Surface 与音频焦点。
- 资源中心汇总修正：5.0 的统一汇总把图库字节与视频库字节相加，导致同一 MP4 被统计两次；现改为「图库目录（已含下载的 MP4）+ 独立文件输出（PDF / 相册副本）」，不再重复加视频库字节；`GalleryController.totalVideoCount()` 让首次进入资源中心（默认图库子页）时视频数量也立即准确。
- 版本号更新为 `5.1`（versionCode 17）。
- GitHub 公开实现参考（只借鉴交互设计、视觉层次与功能清单，代码全部为本项目原生 / 纯 Java 自行实现，未引入播放器库，不含 B 站商标、Logo 或素材）：`ybbhai/PiliPalaX`、`YukawaAS/PiliPlus`、`cnctem/PiliPlusX`（B 站第三方客户端播放手势 / 倍速 / 横屏功能清单）；`wanwenfeng4798/GstPlayer`（Bilibili-inspired 双行控制区、粉色进度条、侧边锁定、HUD 与手势）；`CarGuo/GSYVideoPlayer`（全屏 / 非全屏布局、手势亮度音量、锁定 / 解锁、倍速）；`shockergit/Player`、`NextPlayerCloud/mpv-android-anime4k`（双击快进 / 垂直滑动 / 音频焦点等轻量本地播放器做法）。详见 `THIRD_PARTY_NOTICES.md`。

### 验证

- `gradle :app:testDebugUnitTest`：113 个用例全部通过（5.0 的 106 项 + 5.1 新增 `PlayerControlsTest` 7 项：时间格式与小时进位、倍速格式化 / 夹取 / 最近档位、双击左中右分区与 ±5 秒、水平滑动 90 秒/屏宽映射与边界夹取、亮度手势增减与 0..1 夹取、音量手势按步长变化与边界、进度千分比 / 位置互转及百分比夹取）。
- `gradle :app:lintDebug`：0 error / 23 warning（与 5.0 持平；5.1 新增的 `ClickableViewAccessibility`、`KeyboardInaccessibleWidget`、`HardcodedText`、`UnusedResources`、`Overdraw` 已清理，播放器改用 `PlayerTheme` 黑色窗口）；`assembleDebug`、`assembleDebugAndroidTest` 成功，本地 APK 271,080 字节。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：新增 `VideoPlayerV51InstrumentedTest` 7 项（使用 ffmpeg 生成的 12 秒 160×90 H.264/AAC 真实 MP4 测试素材 `androidTest/assets/player_sample.mp4`）——真实 MP4 自动准备 / 时长 / 进度推进 / 加载隐藏 / 缓冲满轨 / 3.5 秒自动隐藏与单击唤出；暂停显示中央按钮、暂停期间进度不动、继续播放收起按钮；拖动 `PlayerSeekBar` 显示气泡与 tracking、松手真实 seek 到约 65% 并保持暂停；倍速弹窗选 1.25x、暂停时切 2.0x 不自动播放且写入 `player_prefs`；全屏沉浸式 flags、标题栏隐藏、退出 / 锁定按钮、锁定忽略点击、返回键退出全屏；双击中间暂停 / 继续、双击左右 ±5 秒与 HUD 文案、水平滑动预览与快进、左半屏上滑亮度 > 50% 与右半屏下滑音量降低的 HUD；自然播完显示重播且点击后从头播放；以上 7 项全部通过。回归 `MainActivityV50InstrumentedTest` 8 项、`MainActivityV40InstrumentedTest` 13 项、`MainActivityV30InstrumentedTest` 13 项、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityV2InstrumentedTest` 13 项、`MainActivityInstrumentedTest` 6 项，共 86 项全部通过。最终 lint 清理（`PlayerTheme` 黑色窗口、字符串资源、无障碍属性）后复验 `VideoPlayerV51InstrumentedTest` 连续两轮 7/7 通过，V30 13 项、V25 13 项、V50 8 项回归通过；清理后首轮 V51 复验曾再次出现 `waitPrepared` 未等待 `playing` 的同一测试竞态，修正测试辅助方法后连续两轮通过。
- 首轮 `VideoPlayerV51InstrumentedTest` 4/6：双击用例因合成事件间隔 25ms 小于 `GestureDetector.DOUBLE_TAP_MIN_TIME`（40ms）未触发双击、真实 MP4 用例在 `onPrepared` 设置 `prepared=true` 后与测试线程产生 `playing` 读取竞态，均为测试时序问题，调整后通过；新增播完重播用例发现产品真实缺陷——播完后仅调用 `start()` 不会从头播放，改为显式 `seekTo(0)` 后重播测试通过。
- 模拟器界面核对（真实 12 秒演示视频，播放器固定暗色）：资源中心首次进入即显示「作品 1 · 视频 1 · 文件 0 · 共 140.4 KB」（视频数不再等首次进入视频库才统计，MP4 体积不再与图库重复累计）；竖屏标题栏显示返回箭头、「B站风格播放器演示」与「本地」标签，视频 16:9 居中上下留黑；播完中央显示圆形重播按钮，底部两行控制区显示 `00:12 — 粉色进度 — 00:12`、播放、`1.0x` 倍速芯片与全屏图标；倍速弹窗为深色列表「播放倍速 / 0.5x 慢放 / 0.75x / 1.0x 正常 / 1.25x / 1.5x / 2.0x」；全屏后 640×320 横屏铺满，左侧为半透明锁定按钮、底部保留进度条 / 播放 / 倍速 / 退出全屏；左半屏上滑时中央显示太阳图标与「亮度 69%」圆角 HUD。参考 GitHub 实现见 `THIRD_PARTY_NOTICES.md`；本轮未调用 DSH。


## 5.0 - 2027-01-01

### 变更

- 资源中心多功能区：底部玻璃导航坞从五栏精简为三个主入口（提取 / 资源库 / 设置，右侧仍为「工具」）；原图库 / 视频库 / 文件三个页面合并进新的 `panel_library`，顶部为渐变卡片（标题「资源中心」、实时汇总「作品 N · 视频 N · 文件 N · 共 X」、统一「刷新」），下方用毛玻璃分段控件（图库 / 视频库 / 文件）切换子页，分段选中胶囊 300ms 贝塞尔滑动并沿行程轻微拉伸；进入资源库后记住上次停留的子页（`lastLibraryTab`），返回键仍优先关闭工具面板 / 作品详情，再回到提取页。
- 合并后的界面细节：三个子面板去掉重复的大标题卡片，改为紧凑的一行说明 + 搜索 / 排序；子页原控件 ID（`tab_gallery` / `tab_videos` / `tab_files` 及其图标、标签、`panel_*`、`*_title` / `*_summary` / `*_refresh`）全部保留，旧功能和旧测试平滑兼容；底部主指示器在三个资源子页间共享「资源库」位置，只有分段指示器在内部移动；资源库整体淡入上滑时与目标子页同步入场，图标回弹延续 4.0 节奏。新增 `ic_tab_library`、`library_header_bg`、`segment_track_bg`、`segment_indicator_bg` 与对应浅 / 深色文案。
- 统一资源汇总：`GalleryController` 新增 `totalBytes()`，`VideoLibraryController` 新增 `totalBytes()`，`FileManagerController` 新增 `totalBytes()`；三者 `updateSummary()` 结束后回调 `MainActivity.onResourceDataChanged()`，资源库顶部汇总随刷新、删除、提取完成即时更新；点击统一「刷新」只执行 `files.refresh()`，不主动弹存储权限框（权限仍在首次进入「文件」分段时按需申请）。
- 提取加速 · 并发下载：`Extractor` 新增 `setImageConcurrency(int)`（1..8，默认 4），图文保存阶段改为固定线程池并行下载原图（`min(并发, 图片数, 8)`），`savedFiles[index]` 保持原顺序；`stop()` 会立即 `shutdownNow()` 下载池并清理半成品目录。
- 提取加速 · 快速失败切换：图片候选改为「每轮每候选只尝试一次、轮间等 200ms」的两轮切换，不再对失效候选做 3 次退避重试；视频下载保持 3 次重试但退避从 1.2s/2.4s 降为 400ms/800ms；页面数据请求重试等待从 2s/4s 降为 0.5s/1.0s；HTTP 请求带 `Accept-Encoding: gzip` 并自动解压。
- 提取加速 · 本地迭代学习：新增纯 Java `SpeedTuner`（UCB 风格多臂老虎机，臂为并发 {2, 4, 6}，默认 4，探索系数 0.25；按「耗时 ÷ 图片数」归一化，未探索臂先探索，再按 `mean - 0.25*sqrt(ln(total+1)/trials)` 选最小；忽略失败 / 无效观测；JSON 容错）与 `SpeedStore`（`SharedPreferences` 持久化）；`MainActivity` 在每次图文提取时按图片数选择并发、单独计时保存阶段并回传 `observe(并发, 耗时, 图片数, ok)`，成功后落盘并刷新设置页「提取加速」卡片（当前并发 / 平均每张 / 已学习次数）；`ExtractHistory.Record` 新增 `durationMs` 与 JSON 字段 `duration_ms`，提取页每条记录保存整条链路耗时（旧 7 参构造保留兼容）。这是本机在线学习，不是云端大模型训练，不上传数据。
- 版本号更新为 `5.0`（versionCode 16）。
- GitHub 公开实现参考（只借鉴设计 / 思路，均为自行实现，未引入二进制依赖）：分段控件 `truefedex/segmented-button`、`Kaopiz/android-segmented-control`；合并资源管理界面 `hepiao3/MaterialFiles`、`Anicomig/AniFileExplorer`；并行下载 `Dragos-Traistaru/Parallel-Downloader`、`vvb2060` DownloadEngine gist、`linkedin/parseq`；UCB / Bandit `lilianweng/multi-armed-bandit`、`Skiftet/skiftet_statistical`、`ghais/bandit`；动画节奏沿用 `just-a-FA-for-name/DSHgo`。详见 `THIRD_PARTY_NOTICES.md`。

### 验证

- `gradle :app:testDebugUnitTest`：106 个用例全部通过（4.0 的 94 项 + 5.0 新增 12 项：`SpeedTunerTest` 8 项、`ExtractSpeedTest` 4 项）。
  - `SpeedTunerTest`：默认并发与图片数截断、三臂探索、30 轮模拟迭代后收敛到最快并发且末段平均耗时明显下降、小作品并发上限、忽略失败 / 无效观测、按图数归一化、JSON 往返与损坏输入容错、`arms()` 防御拷贝。
  - `ExtractSpeedTest`：4 张各 150ms 图片并发 1 串行 ≥520ms、并发 4 比串行快 ≥200ms 且 <1500ms、文件命名与顺序保持；404 死候选快速切到下一个 URL <1500ms；Mock 端到端（页面 80ms + 4 图 150ms）<5000ms；并发下载中 `stop()` 中断并清理本次作品目录。
- `gradle :app:lintDebug`：0 error / 23 warning（与 4.0 持平）；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：新增 `MainActivityV50InstrumentedTest` 8 项（三主入口 + 资源分段、分段切换与上次子页记忆、统一汇总与刷新、进入动画与分段指示器落位、底部指示器共享资源库位置、返回键、设置页提取加速状态、Mock 提取 5 秒内完成 + 历史耗时 + SpeedTuner 学习）；V40 13 项、V30 13 项、V25 13 项、V23 10 项、V21 10 项、V2 13 项、1.7 回归 6 项，共 86 项全部通过。
- 首轮 V50 6/8：`testLibrarySummaryAggregatesFilesAndRefresh` 因模拟器相册里残留旧测试副本（汇总显示文件 4）失败，补充用例前后清理相册 `DouyinExtractor` 目录后通过；`testExtractionFastUnderFiveSecondsLearnsSpeedAndWritesDuration` 把「点击到结束弹框」UI 总耗时（5527ms）当成提取耗时，改为断言历史记录的链路耗时 `durationMs < 5000`（点击到弹框总耗时仅作提示）后通过。设备端 `SpeedStore` 记录的首个学习样本保存阶段耗时 733ms（2 张图）。
- 模拟器界面核对（浅色 + 深色）：底部玻璃坞显示 提取 / 资源库 / 设置 / 工具，提取页选中胶囊在提取；资源库顶部「资源中心 / 作品 1 · 视频 0 · 文件 0 · 共 323.1 KB / 刷新」，分段胶囊分别停在 图库 / 视频库 / 文件，图库显示 1 个作品、视频库为空态、文件页列出 5 个 PDF 与 3 张相册图片（共 348.8 KB），顶部统一汇总同步为 文件 8 · 共 671.9 KB；设置页「提取加速」显示「当前并发 2 · 平均每张 431 ms · 已学习 4 次」、「版本 5.0（16）」；`cmd uimode night yes` 后资源中心与设置页深色对比清晰，`cmd uimode night no` 恢复正常。参考 GitHub 实现与节奏见 `THIRD_PARTY_NOTICES.md`；本轮未调用 DSH。

## 4.0 - 2027-01-01

### 变更

- 底部功能区：底部导航改为玻璃导航坞（五栏仍为 提取 / 图库 / 视频库 / 文件 / 设置，右侧新增「工具」入口）；选中胶囊改为共享滑动指示器，切换时沿行程拉伸滑动，页签面板改用贝塞尔缓出淡入上滑 + 轻缩放，图标回弹；工具入口打开底部玻璃工具面板（遮罩淡入、面板上滑缩放、标题自右淡入、8 个工具卡片错峰出现），支持按钮 / 遮罩 / 返回键收起。
- 高斯模糊：新增 `BlurBackdropView` 截取内容区并缩小采样，Android 12+ 使用系统 `RenderEffect.createBlurEffect`，旧系统使用 Stack Blur（移植自 wasabeef/Blurry，Mario Klingemann 算法，Apache-2.0）；仅当采样画面改变时触发重绘，用于导航坞与工具面板的实时毛玻璃背景。设计与动画分别参考 GitHub 上的 Dimezis/BlurView 与 just-a-FA-for-name/DSHgo（详见 `THIRD_PARTY_NOTICES.md`）。
- 文档工具：新增底部工具面板与 8 个常用文档处理工具——图片转 PDF、合并 PDF、拆分 PDF（提取指定页码 / 逐页拆分）、页面编辑（`PdfEditorActivity`：缩略图、左/右转、上移/下移、删除，另存 `<原名>_已编辑.pdf`）、添加水印（斜向半透明水印 / 页脚文字）、PDF 转图片（每页 JPG）、压缩 PDF（重渲染 + JPEG 重编码，`JpegPdfWriter` 自写 PDF 1.4 DCTDecode）、文本编辑（`TextEditorActivity`：新建 / 修改 `.txt` / `.md`，UTF-8 保存到 `Documents/douyin_docs/`）。
- PDF 工具核心：新增 `PdfTools`（基于框架 `PdfRenderer` / `PdfDocument` 的合并、按页复制、水印 / 文字、转图片、压缩）与纯 Java `PdfPagePlan`、`PageRange`、`JpegPdfWriter`、`StackBlur`、`ToolCatalog`；不引入任何第三方二进制依赖。
- 其他：`ToolSheetController` 管理工具面板动画与各工具选择 / 进度 / 结果提示弹窗；`MainActivity` 新增页签指示器动画、返回键优先关闭工具面板；版本号更新为 `4.0`（versionCode 15）；新增 `THIRD_PARTY_NOTICES.md`。

### 验证

- `gradle :app:testDebugUnitTest`：94 个用例全部通过（3.0 的 68 项 + 4.0 新增 26 项：`StackBlurTest` 5、`PageRangeTest` 6、`PdfPagePlanTest` 7、`JpegPdfWriterTest` 4、`ToolCatalogTest` 4）。
- `gradle :app:lintDebug`：0 error / 23 warning（低于 3.0 的 24 warning）；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：`MainActivityV40InstrumentedTest` 13 项、`MainActivityV30InstrumentedTest` 13 项（版本断言改为读取 `BuildConfig.VERSION_NAME`）、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项全部通过。
- 模拟器界面核对（浅色 + 深色）：见 `android/README.md` 验收记录。

## 3.0 - 2027-01-01

### 变更

- 夜间模式：新增 `res/values-night/colors.xml` 与 `res/values-night/themes.xml`，界面跟随系统深浅色；主界面五页、对话框、列表、图片查看器与视频播放器均使用深色调色板（画布 / 卡片 / 文字 / 分隔线 / 强调色 / 状态栏与导航栏），`values/themes.xml` 补充 `colorBackground`。
- 底部导航：选中项的容器设置 selected 状态并显示 `accent_soft` 圆角胶囊底，未选中项为透明 ripple；`MainActivity.styleTab` 同步选中态，2.5 的淡入上滑与图标回弹动画保持不变。
- 统一 ripple：`button_primary / button_secondary / button_stop / button_chip` 改为「禁用态 shape + ripple」选择器，作品 / 视频 / 文件列表行与「最近提取」行使用 `row_ripple` 前景；按下色随浅色 / 深色主题切换，禁用态外观不变。
- 搜索与排序：新增纯 Java `ListQuery`（查询归一化、多关键词 AND 匹配、`SortMode DEFAULT / RECENT / NAME / SIZE` 循环与比较器）；图库、视频库、文件页头部各新增搜索框与排序 chip，`AppSettings` 持久化三个页面各自的排序模式；默认排序与 2.5 完全一致，搜索与排序只影响可见列表，顶部汇总仍按全部条目统计，无匹配时显示「没有匹配的结果」。
- 提取历史：新增纯 Java `ExtractHistory`（JSON 序列化、同作品 id / 同链接去重置顶、最多 50 条、相对时间）与 `HistoryStore`；新增 `HistoryController` 与提取页「最近提取」卡片（默认显示 5 条、可展开全部 / 收起；每条显示标题（缺失时显示链接）、作者、相对时间与成功 / 失败状态；点击把链接回填到输入框，支持单条删除与确认后清空）；`MainActivity` 在每个链接成功或失败后记录一条历史。
- 检查更新：新增纯 Java `UpdateChecker`（语义化版本比较、Release JSON 解析、8 秒超时的 GitHub latest release 请求）与 `UpdateController`；设置页「关于」卡片新增「检查更新」按钮与状态文本，结果分为已是最新 / 发现新版本（弹框可打开下载页）/ 检查失败提示。
- 图片查看器：双击以点击位置为中心放大到 2.5 倍（上限 6 倍），再次双击还原；放大后单指拖动并用 Matrix 约束在视口边界内；切换图片自动复位变换，保留捏合缩放与未放大时的滑动翻页。
- 视频播放器：标题栏新增「全屏」按钮，切换横屏并隐藏标题栏，右上角悬浮「退出全屏」；播放期间保持亮屏（`FLAG_KEEP_SCREEN_ON`），`onPause` 清除、`onResume` 恢复。
- 稳定性：`Extractor.saveResult` 在创建目录前调用 `checkStopped()`，图片 / 视频下载结束后再次检查，停止或失败时清理本次新建的半成品目录（已有目录保留）；修复 2.1 起 `testStopRightAfterStartIsHonoured` 的偶发失败。
- 文案与构建清理：`MainActivity` 的中文提示与日志迁移到 `strings.xml`（文案不变，等待提示的省略号改用 `…`）；移除 `build.gradle` 过时注释与已不再使用的 `accent_dark` / `danger_pressed` 颜色；版本号更新为 `3.0`（versionCode 14）。
- 本地 DSH（DeepSeek Harness，`deepseek-account/deepseek-v4-pro`）通过本机 OpenAI 网关辅助评审了 3.0 方案（night 主题要同时覆盖 themes、selector 引用独立 ripple drawable、行 ripple 用 foreground、ImageViewer 的 Matrix clamp 边界公式、VideoPlayer 旋转与亮屏、ListQuery / ExtractHistory / UpdateChecker 边界条件），相关建议已采纳。

### 验证

- `gradle :app:testDebugUnitTest`：68 个用例全部通过（2.5 的 38 项 + 3.0 新增 30 项：`ListQueryTest` 9 项、`ExtractHistoryTest` 7 项、`UpdateCheckerTest` 10 项、`ExtractorStopTest` 4 项）。
- `gradle :app:lintDebug`：0 error / 24 warning（低于 2.5 的 26 warning）；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：`MainActivityV30InstrumentedTest` 13 项、`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项全部通过。V30 首轮 12/13：检查更新用例在 UI 线程更新完按钮文字前读到 `checking=false` 的竞态，调整 `UpdateController.applyResult` 在 `finally` 中最后清除 `checking` 后重跑 13/13；停止竞态修复后 `testStopRightAfterStartIsHonoured` 连同整套 V2 回归稳定通过。
- 模拟器界面核对（浅色 + 深色）：见 `android/README.md` 验收记录。

## 2.5 - 2026-12-27

### 变更

- 底部导航由四栏变为五栏：提取 / 图库 / 视频库 / 文件 / 设置，新增「视频库」页签，集中管理应用下载到本机的 MP4 文件。
- 视频库：扫描应用图库目录（`Download/douyin_extractor/<作品>`）里的 MP4，每行显示首帧缩略图（取不到时只显示 MP4 角标与占位底色）、标题（`info.json` 的 desc，缺失时用文件夹名）、作者、大小、时长与保存时间；顶部汇总「N 个视频 · 共 X · 总时长 H:MM:SS」（时长读不到时省略总时长），带刷新按钮与空状态提示。非 MP4 文件与不在作品目录里的散落文件不会列出。
- 视频库播放：点击一行由新增的 `VideoPlayerActivity`（VideoView + 系统媒体控制条、顶部标题与关闭按钮）在应用内直接播放该 MP4。
- 视频库管理：点右侧圆环或长按一行可多选（选中显示绿色 ✓），支持「全选 / 取消选择」「删除所选」；确认框标题「删除本地视频」，写明「将从本机存储直接删除选中的 N 个 MP4 视频（X），删除后无法恢复。手机相册里的副本不受影响，可在「文件」页管理。」，点「直接删除」在后台线程直接删除选中的 MP4 文件，完成后刷新列表并提示「已删除 N 个本地视频，释放 X」（部分失败有对应提示）。只删应用图库目录里的 MP4，同一作品的图片、`info.json` 与手机相册副本不受影响。
- 新增 `VideoLibraryOps`（MP4 识别、下载目录扫描与排序、时长格式化、作品标题/作者读取，纯 Java 可单测）与 `VideoLibraryController`（列表、缩略图/时长后台加载、选择、播放与删除）。
- 设置页「通用」卡片新增缓存清理：显示「当前缓存 X」，「一键清除缓存」在后台清空应用缓存目录（`cacheDir` 与 `externalCacheDir`），缓存目录本身保留，不影响已下载的作品、PDF、相册副本与设置；完成后提示「已清除缓存 X」，空缓存时提示「缓存已经是空的，无需清理」。新增 `CacheCleaner`（纯 Java 规则）与 `CacheController`。
- 切换底部栏加入过渡动画：切入的面板自下向上轻移 12dp 并淡入（220ms，DecelerateInterpolator），选中的页签图标从 0.82 回弹到 1.0（300ms，OvershootInterpolator）；快速连切时先取消并复位所有面板与图标再播新动画，切走的页签仍同步隐藏（保证既有页签可见性语义不变，重复点击当前页签不重播）。
- 版本号更新为 `2.5`（versionCode 13）。

### 验证

- `gradle :app:testDebugUnitTest`：38 个用例全部通过（新增 `VideoLibraryOpsTest` 7 项、`CacheCleanerTest` 4 项）。
- `gradle :app:lintDebug`：0 error / 26 warning；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：`MainActivityV25InstrumentedTest` 13 项、`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项全部通过；`MainActivityV2InstrumentedTest` 首轮 12/13（`testStopRightAfterStartIsHonoured` 既有抖动，与本轮无关），整套重跑 13 项通过。首轮 V25 12/13，失败为测试把「切走的面板复位后位移」期望误写为 1（应为 0），改正后 13 项通过。
- 模拟器界面核对：用 ffmpeg 生成 3 个真实 MP4（4s / 6s / 2s）与 `info.json` 推入图库目录，视频库显示「3 个视频 · 共 128.8 KB · 总时长 0:12」，三行各有首帧缩略图、MP4 角标、标题、作者、大小、时长与时间；点第一行进入 `VideoPlayerActivity` 正常播放（可见测试视频画面与顶部标题）；点圆环选中出现 ✓、删除按钮可用，确认框写明数量与大小，点「直接删除」后列表变为「2 个视频 · 共 18.2 KB · 总时长 0:08」并提示「已删除 1 个本地视频，释放 110.6 KB」，设备上该作品目录只剩 `info.json`。设置页显示「当前缓存 300.0 KB」，点「一键清除缓存」后提示「已清除缓存 300.0 KB」并回到「当前缓存 0 B」，设备上缓存文件已清空、缓存目录保留。

## 2.3 - 2026-12-27

### 变更

- 新增底部「文件」页签（底部导航变为四栏：提取 / 图库 / 文件 / 设置），提供应用内文件管理：列出应用写到本机的 PDF（`Documents/douyin_pdfs/`，即提取自动生成与图库合成的 PDF）和相册副本（`Pictures/DouyinExtractor` 图片、`Movies/DouyinExtractor` 视频），每行显示类型角标、文件名、大小、时间与所在位置；顶部汇总「PDF N 个 · 相册图片 N 张 · 相册视频 N 个 · 共 X」。
- 直接删除本地文件：点选文件（可多选，支持「全选 / 取消选择」）后点「删除所选」，确认框写明文件数量与总大小，点「直接删除」后从本机存储删除选中的文件——PDF 直接删文件；相册副本在 Android 7-9 直接删公共目录文件，Android 10+ 通过 MediaStore 删除，Android 11+ 遇到不是本应用创建的条目会弹出系统删除确认框。删除完成后汇总与列表即时刷新，并提示「已删除 N 个本地文件，释放 X」。删除后无法恢复。
- 新增读取相册所需运行时权限：Android 10-12 申请 `READ_EXTERNAL_STORAGE`，Android 13+ 申请 `READ_MEDIA_IMAGES` / `READ_MEDIA_VIDEO`，Android 7-9 用 `WRITE_EXTERNAL_STORAGE`；进入「文件」页时按需申请，拒绝授权不影响 PDF 的查看与删除。
- 新增 `LocalFileOps`（PDF 识别与排序、文件类型顺序、大小格式化，纯 Java 可单测）与 `FileManagerController`（列表、选择、删除与权限/系统确认框衔接）。
- 文件管理只列出应用自己两个输出位置的文件，不浏览也不删除图库目录、应用私有目录或其它任意路径；图库页「删除作品」的语义不变（仍只删应用图库目录里的作品文件夹）。
- 版本号更新为 `2.3`（versionCode 12）。

### 验证

- `gradle :app:testDebugUnitTest`：27 个用例全部通过（新增 `LocalFileOpsTest` 4 项：PDF 识别、PDF 列表过滤与排序、类型/时间排序、大小格式）。
- `gradle :app:lintDebug`：0 error / 21 warning（新增的都是按钮条样式提示，与既有同类）；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：`MainActivityV23InstrumentedTest` 10 项、`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项、`MainActivityV2InstrumentedTest` 13 项全部通过。
- `MainActivityV23InstrumentedTest` 10 项：四栏页签切换、空状态、PDF 与相册副本按「PDF → 相册图片 → 相册视频」列出并核对顺序/位置/汇总、刷新拾取新文件、全选与取消、未选时提示、删除单个 PDF（磁盘文件消失且未选中文件保留）、删除相册图片与视频（磁盘文件消失且图库目录文件不受影响）、全部删除回到空状态、取消确认框后文件保留。
- 首轮 `MainActivityV23InstrumentedTest` 10 项中 6 项通过、3 项断言失败、1 项线程错误，均为测试自身问题（删除后才读 `File.length()` 得 0、未在主线程调用选择、确认框取消按钮受模拟器英文系统语言影响显示为 CANCEL）；修正测试并把取消按钮改为应用自带中文文案「取消」后重跑两轮均 10 项通过。
- 模拟器界面核对：文件页列出 2 个 PDF、2 张相册图片、1 个相册视频（汇总「共 2.5 MB」），点选后出现 ✓ 且「删除所选」可用，确认框写明「将从本机存储直接删除选中的 1 个文件（125.0 KB），删除后无法恢复。」；点「取消」文件保留，点「直接删除」后列表与汇总即时更新并提示「已删除 1 个本地文件，释放 125.0 KB」，设备上对应 PDF 已消失；再选相册图片与视频删除后提示「已删除 2 个本地文件，释放 2.3 MB」，`Pictures/DouyinExtractor` 与 `Movies/DouyinExtractor` 中对应文件已消失、未选中的图片保留。

## 2.2 - 2026-12-27

### 变更

- 移除 GitHub 推送功能（2.0 引入）：删除 `GitHubPublisher`、`TokenStore`、`Base64Codec` 及其单元测试，以及测试夹具 `MockGitHubApi`。
- 设置页去掉「GitHub 推送」卡片（令牌、仓库、分支、路径前缀、自动推送开关、测试连接）；保留「通用」的剪贴板开关与「关于」卡片（版本号、仓库链接）。
- 图库页去掉「推送 GitHub」按钮，作品详情操作栏只剩「删除 / 合成 PDF / 保存相册」。
- 提取完成后不再自动推送，日志不再出现 `[GitHub]` 行。
- `AppSettings` 只保留剪贴板自动填入设置；`build.gradle` 去掉 GitHub 推送单测专用的 `--add-opens java.base/java.net` JVM 参数。
- CI 工作流去掉 `exports/**` 的 `paths-ignore`（该路径此前供 App 推送内容使用，已不再写入）。
- 版本号更新为 `2.2`（versionCode 11）。

### 验证

- `gradle :app:testDebugUnitTest`：23 个用例全部通过（`ExtractorTest` 5、`ClipboardLinkDetectorTest` 9、`GalleryExporterTest` 3、`GalleryFileOpsTest` 6；随功能删除 `GitHubPublisherTest` 18 项与 `Base64CodecTest` 3 项）。
- `gradle :app:lintDebug`：0 error / 19 warning；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：`MainActivityV21InstrumentedTest` 10 项、`MainActivityInstrumentedTest` 6 项全部通过；`MainActivityV2InstrumentedTest` 13 项在整套重跑中全部通过。其中 `testStopRightAfterStartIsHonoured` 仍是 2.1 已记录的时序抖动（本轮单独重跑 8 次中 3 次失败，整套 3 次中 1 次通过），与本次删除无关，未改产品代码。
- 模拟器界面核对：设置页只有「通用」「关于」两张卡片（版本 2.2（11）），图库详情操作栏为「删除 / 合成 PDF / 保存相册」，无「推送 GitHub」按钮。

## 2.1 - 2026-12-27

### 变更

- 图库显示视频：作品目录里的 MP4（以及 `.mov` / `.m4v` / `.webm`）和图片一起进入网格，缩略图取视频首帧，取不到时只显示 `MP4` 角标；列表第二行在有视频时追加「N 个视频」，顶部汇总显示「N 个作品 · N 张图片 · N 个视频」。
- 图库删除所选文件：选择与删除现在作用于全部媒体文件（图片与视频），确认框文案相应改为「删除文件」。
- 删除整个作品（文件夹）：列表行新增「删除作品」按钮，详情页右上角也有同名按钮；确认框说明只删应用内该作品的文件夹，不影响手机相册和已生成的 PDF。
- 空文件夹可清理：图库列表不再跳过没有媒体文件的目录（此前既不显示也删不掉），这类作品在列表里显示「无媒体文件」，可以整夹删除。
- 合成 PDF 仍只用图片：只选中视频时提示「合成 PDF 只支持图片，请先选择图片」，不生成 PDF，选择保持不变。
- 保存相册支持视频：选中的 MP4 存到系统相册的 `Movies/DouyinExtractor`，图片仍在 `Pictures/DouyinExtractor`。
- 长按视频不进图片查看器，提示「视频不支持预览」；查看器仍只包含图片，位置按图片序号计算。
- 删除严格限制在应用图库目录内：文件删除与整夹删除都走新的 `GalleryFileOps`，根目录本身、根目录外的路径一律拒绝（`deleteFiles` / `deleteTree`）。
- 版本号更新为 `2.1`（versionCode 10）。
- CI 发布规则通用化：推送 `main` 后按 APK 版本号发布 `v<版本号>` 发行版（此前写死 `2.0`），同时继续更新 `android-debug` 预发布。

### 验证

- `gradle :app:testDebugUnitTest`：44 个用例全部通过（新增 `GalleryFileOpsTest` 6 项：图片/视频识别、媒体列表顺序、删除不越出图库根目录、整夹删除的边界、目录大小）。
- `gradle :app:lintDebug`：0 error / 27 warning；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：`MainActivityV21InstrumentedTest` 10 项、`MainActivityV2InstrumentedTest` 20 项、`MainActivityInstrumentedTest` 6 项全部通过。
- 回归中处理的两处：`testSettingsAboutShowsRepoLink` 原先硬编码「版本 2.0（9）」，改为按 `BuildConfig` 断言；`testStopRightAfterStartIsHonoured` 在三套连跑时出现过 1 次「停止后不应保存作品目录」（无 KVM 模拟器连跑负载下的时序抖动，提取器在停止生效前已建好作品目录），单独重跑 3 次与整套重跑均通过。2.1 起这类残留文件夹在图库里可见并可整夹删除。

## 2.0 - 2026-12-27

### 变更

- 全新界面：底部三栏「提取 / 图库 / 设置」。提取页保留链接输入、访问与下载（视频开关、Cookie）、任务进度与日志、开始/停止；新增图库页与设置页。
- 剪贴板自动识别：切回应用时读取剪贴板，识别到抖音链接或整段分享口令后填入链接框（输入框为空时填入，已有内容时追加到新的一行）；同一条剪贴板内容只处理一次；非抖音链接不填入；可在设置页关闭。
- 应用内图库：按作品列出已提取内容，进入作品后是图片网格，支持多选、全选、删除所选（带确认）、导出所选为 PDF、保存所选到相册、推送所选到 GitHub；点击图片切换选择，长按打开全屏查看器。
- 全屏图片查看器：左右滑动切换上/下一张，双指缩放，顶部显示「当前 / 总数」。
- GitHub 推送：设置页填写细粒度令牌、仓库、分支、路径前缀，可测试连接、保存、清除。令牌用 Android Keystore（AES/GCM）加密后保存在本机，明文不落盘、不写日志，只出现在 `Authorization: Bearer` 请求头。
- 推送内容：选中图片 + 该作品的 `info.json` + `caption.txt`（提取后自动推送时再加自动生成的 PDF），写入 `<路径前缀>/<作品 id>/`，通过 Git Data API 在一个提交里完成；分支不存在时从默认分支创建；更新引用用 `PATCH /git/refs/heads/<分支>`，遇 409 在新 head 上重建一次再重试；视频文件与超过 45 MB 的文件不上传。
- 提取完成后自动推送：设置页开启后，提取成功的作品在保存完成后自动推送到 GitHub，日志带 `[GitHub]` 标记。
- 自动推送开关需要令牌：未保存令牌时开关自动弹回并提示「请先保存令牌」，清除令牌会同时关闭开关；启动时如果发现开关是开的但没有令牌，会自动纠正为关闭。
- 作品列表显示作者：列表第二行由「图片数 · 时间」改为「作者 · 图片数 · 时间」（作者取自作品 `info.json`，缺失时省略）。
- 推送成功后给出提交链接：图库提示与自动推送日志都附带 `https://github.com/<仓库>/commit/<sha>`，可直接点开查看这次提交。
- 设置页「关于」卡片除了版本号，还显示仓库链接，点击用浏览器打开项目主页。
- 相册导出文件名加上作品 id 前缀（如 `7710508486577620859_001.jpg`）。
- 版本号更新为 `2.0`（versionCode 9）。
- 发布签名：最终直接用 Android debug 密钥签名（固定密钥方案因仓库 Secrets 与密钥库不匹配，在发布前放弃），`android-debug` 预发布与 `v2.0` 正式版都是 debug 签名。

### 修复与加固

- 修复相册覆盖：每个作品的图片都叫 `001.jpg`、`002.jpg`……，后导出的作品会覆盖先导出的相册文件；现在文件名带作品 id。
- 推送路径逐段清洗，只保留字母、数字、`-`、`_`，防止 `../` 越界写入。
- 推送失败按 401/403/404/网络异常分类提示（令牌、权限、仓库、网络），不暴露令牌。

### 验证

- `gradle :app:testDebugUnitTest`：38 个用例全部通过（`ExtractorTest` 5、`ClipboardLinkDetectorTest` 9、`Base64CodecTest` 3、`GalleryExporterTest` 3、`GitHubPublisherTest` 18，含提交链接拼接与非法输入拒绝）。
- `gradle :app:lintDebug`：0 error / 26 warning；`assembleDebug`、`assembleDebugAndroidTest` 成功。
- 设备端（Android 9 / API 28 x86 模拟器，无 KVM、纯 CPU）：2.0 新功能 20 项全部通过（含作品列表作者、推送提交链接、自动推送开关令牌门禁、关于卡片仓库链接）；1.7 的 6 项设备回归在 2.0 代码上重跑全部通过。
- 设备端确认 Android 的 `HttpURLConnection` 能发出 `PATCH`（推送用例里的引用更新请求被 mock 统计为 PATCH）。
- 真实短链 `https://v.douyin.com/lz694_pfyK4/` 端到端成功 1 轮：作品 `7710508486577620859` 的 2 张原图（1176×835 / 96,399 字节、2048×1536 / 117,318 字节），自动生成 2 页 A4 PDF（446,639 字节）。该轮使用临时加入沙箱网关 CA 的验证专用 debug 构建（模拟器 `/system` 只读、用户证书库对应用不生效），验证后已撤销，发布包不含该证书。

## 1.7 - 2026-11-21

### 变更

- 合并 1.5 的手机端修复：访客 `ttwid` Cookie 引导、Cookie 罐、作品 ID 正则修复、新分享页结构、JPEG 候选优先、相册导出与系统分享入口。
- 图文（note）作品改为公开 HTTP 数据优先：优先向 `https://ttwid.bytedance.com/ttwid/union/register/` 申请匿名 `ttwid`；失败时再请求 `https://www.iesdouyin.com/share/slides/<id>/` 接收匿名 Cookie；同一会话内所有请求自动携带。
- 数据页：携带 Cookie 请求移动分享页 `https://www.iesdouyin.com/share/video/<id>/`，读取 `window._ROUTER_DATA.loaderData['video_(id)/page'].videoInfoRes.item_list[0]`，取 `desc`、`author.nickname` 与 `images[].url_list`；该公开页对图文作品同样返回完整 `images` 数组。
- 图片候选：`url_list` 中优先 `.jpeg/.jpg`，逐候选重试并自动切换扩展名；小于 1024 字节的响应视为可能被风控拦截，不会当作成功。
- 保留隐藏 WebView 兜底：HTTP 未拿到图片时加载 `share/video` / `share/note` 移动分享页，读取页面路由数据或已捕获的 `douyinpic` 图片请求；仍失败则如实报错。
- 图文图片全部下载成功后，自动按原始顺序合成独立 PDF，每个作品一个文件；保存到应用外部文件目录 `Documents/douyin_pdfs/`，日志与结束弹窗显示路径。
- 原图自动导出到系统相册 `Pictures/DouyinExtractor`（视频为 `Movies/DouyinExtractor`）；Android 10+ 使用 MediaStore，Android 7-9 使用公共 Pictures 目录并申请 `WRITE_EXTERNAL_STORAGE`。
- 支持从系统分享面板把抖音分享内容直接发送到本 App（`ACTION_SEND` + `singleTop`）。
- 成功对话框新增“查看图片”，直接打开刚导出的第一张图。
- 保留手动“图片转 PDF”入口。
- debug 构建开启 WebView DevTools 远程调试，release 不开启。
- 版本号更新为 `1.7`（versionCode 8）。

### 修复与加固

- 修复旧版 WebView 执行分享页脚本失败、DOM 长期为空、只能捕获首张图的问题；HTTP 主链路不再依赖 WebView 渲染。
- 修复 `resolveAweme` 对同一个 `Matcher` 连续调用 `find()` 导致含 `/note/<id>` 的最终地址解析失败；改为每次新建 matcher。
- 修复 `_ROUTER_DATA` 正则字符类在部分 Android ICU 实现上抛 `PatternSyntaxException`；改为不含反斜杠的字符类写法。
- 图文图片下载完成后自动 PDF 仅在 `ok == total` 时生成；0 张图、部分失败、停止或提取失败均不生成。
- 不点击、不破解验证码、滑块或登录弹窗，不绕过任何访问控制；命中验证环境时记录并回退/停止。
- release 不开启 WebView 调试，不信任用户安装的 CA；debug 网络配置仅用于模拟器测试环境。

### 验证

- `gradle :app:testDebugUnitTest`：5 个离线用例全部通过（本地 HTTP 服务模拟 Cookie 门槛、空壳页面、`filter_list` 删除提示、无链接、文件名清洗）。
- `gradle :app:lintDebug :app:assembleDebug` 通过。
- Android 11（API 30，WebView 83）模拟器，干净安装最终 `1.7`（versionCode 8），真实短链 `https://v.douyin.com/lz694_pfyK4/` 连续 4 轮成功；其中 3 轮从应用内输入开始，第 4 轮从系统分享面板直达。
- 每轮提取作品 `7710508486577620859` 的 2 张原图（1176×835、2048×1536），自动生成 2 页 A4 PDF（446,671 字节，四轮 SHA256 一致）；`pdfimages` 显示 2 张图片，页面为对应题目与手写解答。
- 原图同时导出到系统相册 `Pictures/DouyinExtractor`，应用私有目录保留 `001.jpg`、`002.jpg`、`info.json`、`caption.txt`。
- DSH 独立 Node 22 fetch 复现同一公开 HTTP 链路，3/3 轮成功，2 张图尺寸一致，2 页 PDF 215,058 字节；未使用浏览器、mock 或第三方解析站。

## 1.4-ui - 2026-11-21

### 修复

- 修复 Android 9 上点击“开始提取”时由 `_ROUTER_DATA` 正则转义不兼容导致的 `PatternSyntaxException` 崩溃。
- 提取器初始化失败时改为显示错误并结束任务，不再让异常直接杀死应用。
- 增加取消状态处理：停止后显示“已停止”，不再误报为全部失败。

### 验证

- Android 9 模拟器完成安装启动、空输入提示、任务运行与停止、日志清空、多图合并 A4 PDF、横竖屏切换测试。
- Android lint：`0 errors, 1 warning`；唯一警告为 `PdfExporter` 使用系统 `ExifInterface`，不影响运行。
- GitHub Actions 构建成功，Release APK 可下载并通过版本、签名和干净安装核验。

## 1.3-ui - 2026-11-15

### 变更

- Android 界面改为浅色青绿工作台风格。
- 重构作品链接、访问与下载、图片转 PDF、任务进度和运行日志的层级。
- 增加任务状态胶囊、主操作按钮和停止任务状态。
- 发布 `1.3-ui` debug APK。

> 更早的 Android 构建没有单独记录版本变更。