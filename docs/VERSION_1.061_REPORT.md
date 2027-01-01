# Omni 1.061 交付报告（提取质量提升与实测数据对比）

- 应用显示名：**Omni**；版本：`1.061`（`versionCode 31`）
- 包名 / `applicationId`：`com.douyin.extractor`（未改）；签名配置、资产名 `douyin-image-extractor-1.061.apk` 与既有升级链保持兼容
- 构建配置：JDK 17、Android SDK 34、Gradle 8.7；**未新增依赖、未新增字体**，仍只保留一套 Noto Sans SC 字体与既有 OCR 能力

## 1. 改进内容

本轮聚焦「提取质量」而非新增平台：在不破坏既有 `ContentItem` 与页面逻辑的前提下，强化通用网页解析、TXT 排版元数据、媒体落盘校验与 YouTube 微格式兜底。所有改动均为独立实现，未复制第三方源码；设计参考见 `docs/RESEARCH.md` 的 1.061 小节。

### 1.1 真实网页正文与元数据提取（`GenericWebAdapter`）

- **正文容器评分**：废弃「优先第一个 `article` / `main`」的固定顺序，改为候选容器综合评分：段落文本量、段落密度（段落文字 / 容器总文字）、非段落文字惩罚、链接文字惩罚、`article` / `main` / `role=main` / 语义 class 加权、导航/评论/页脚等负向 class 惩罚；页面存在实质性 `<article>` 时只在文章内部选择最干净的子容器，避免把评论区（阮一峰博客）或整页页头页脚（澎湃新闻）并入正文。
- **标题清洗**：缺少 `og:title` / JSON-LD 标题时，优先取文章 `h1`；回退 `<title>` 时剥离 ` - 站点名` / ` | 站点名` 等后缀。例：`科技爱好者周刊（第 425 期）：数学末日 - 阮一峰的网络日志` → `科技爱好者周刊（第 425 期）：数学末日`。
- **署名与日期结构化**：
  - 除既有 `meta[name=author]` / `article:author` / JSON-LD `author` 外，新增 DOM 微格式回退：`.vcard.author .fn`、`.author .fn`、`[rel=author]`、`[itemprop=author]`、`.byline`、`.author-name` 等；
  - 日期新增 `itemprop:datePublished`、`pubdate`、JSON-LD `datePublished` / `dateModified` 回退，以及 `abbr.published[title]`、`time[datetime]`、`[itemprop=datePublished]` 等微格式与 `日期：2026年12月25日` / `Published` 文本行；
  - 正文开头独立的「作者：X」「日期：Y」段落转为结构化字段，并从正文中移除，不再在正文重复出现。
- **摘要回退**：缺少 `og:description` / JSON-LD 摘要时，用清洗后的正文首段（最多 160 字）生成 `description`，保证 `info.json` 与队列摘要字段可用。
- **开头/尾部模板噪声清理**：
  - 去掉正文开头的「• / 登录 / • +1 / 注册 / 分享」等控件残留；
  - 去掉与标题重复的首块（剩余正文不足 120 字的短文本页保留标题，兼容既有纯文字文章行为）；
  - 截断后半段出现的「往年回顾 / 往期回顾 / 相关阅读 / 推荐阅读 / Related / More from …」模板块；
  - 逐块剥离末尾版权声明、发表日期、文档信息、备案号、报料热线/邮箱、下载客户端、推广语（`Register now >`）等页脚噪声；
  - `extra.noise_removed` 记录被清理的噪声块数量（大于 0 时写入 `info.json`）。

### 1.2 图片选择质量（`GenericWebAdapter`）

- **`srcset` 取最大候选**：解析每个候选的 `w` 宽度或 `x` 像素密度描述符，选择最大者，不再固定取第一个（常见为 320w 最小图）。
- **懒加载属性优先于占位 `src`**：按 `src`（基础分 800）、`data-original` / `data-src` / `data-lazy-src` / `data-actualsrc` / `data-url`（基础分 1000）与 `srcset` 描述符（宽/密度分）综合打分，跳过 `data:` / `blob:` 占位图；保留既有 logo/avatar/icon/尺寸 < 60 等噪声过滤。

### 1.3 统一 TXT 排版（`DocumentFormatter`）

- `formatContent` 新增结构化头部字段（有值才输出，保持既有测试兼容）：
  - `作者ID`（`authorId`，如 YouTube 频道 ID / 抖音作者 ID）
  - `发布时间`（ISO / 中文日期统一整理为 `YYYY-MM-DD`，如 `2027-01-01T00:00:00-08:00` → `2027-01-01`）
  - `时长`（`H:MM:SS` / `M:SS`，来自 `durationMs` 或 `duration_seconds`）
  - `清晰度`（`quality_label`）
  - `播放量`（`view_count` / `play` / `play_count` / `view` / `read_count` / `reads`，千分位格式化）
- 字段顺序：标题 → 作者 → 作者ID → 平台 → 站点 → 链接 → 发布时间 → 时长 → 清晰度 → 播放量 → 字数 → 生成时间 → 分隔线 →【正文】。

### 1.4 下载质量校验与错误信息修复（`ResumableDownloader` / `ContentSaver`）

- 新增 `download(..., boolean expectMedia)` 重载；`ContentSaver` 对图片 / 视频 / 音频三类媒体保存启用 `expectMedia=true`，旧调用签名保留并默认 `false` 以兼容既有核心路径与测试。
- `finish()` 在落盘前检测 payload 文件头（最多 512 字节）：拒绝被当作媒体保存的 HTML（`<!doctype html` / `<html` / `<head` / `<body` / `<title>`）、XML（`<?xml` / `<Error>`）、JSON 错误对象（含 `error` / `errors` / `message` / `forbidden` / `access denied`）以及纯文本 `Access Denied` / `Forbidden` / `Error` / `Not Found` / `Invalid Request` 风控页；命中后删除 `.part`、返回「返回内容疑似网页或错误页，不是有效媒体文件」，并继续尝试下一候选直链。
- 修复既有错误传播缺陷：`finish()` 校验失败时原先会被 `lastError = candidateError` 覆盖成笼统的「下载失败」，现改为保留具体原因，候选耗尽后 `Result.error` / `ContentSaver` 日志可显示「不是有效媒体文件」等真实错误。
- 未改变 Range 探测、分段续传、暂停/继续、并发与候选回退策略；不绕过任何鉴权、DRM 或访问控制。

### 1.5 YouTube 微格式兜底（`YouTubeAdapter`）

- `videoDetails` 缺失但存在 `microformat.playerMicroformatRenderer` 时，从公开播放器微格式读取标题（`title.simpleText` / `runs`）、简介、频道名、频道 ID、时长、观看次数、发布日期、分类与频道主页，并使用默认 `hqdefault.jpg` 封面兜底；仍要求存在带音轨渐进 MP4 流，否则按原逻辑明确报错。
- `videoDetails` 存在但个别字段为空时，也用微格式补齐标题、作者、频道 ID、时长、简介、观看次数；新增 `extra.keywords`、`extra.category`、`extra.channel_url`、`extra.metadata_source=microformat`（仅兜底路径）。
- 保留直播拒绝逻辑：`videoDetails.isLive/isLiveNow` 与 `microformat.liveBroadcastDetails.isLiveNow` 均拒绝正在进行的直播，不绕过限制。
- 源码仍不包含任何 `AIzaSy` 形式 API Key 字面量，默认仍解析公开 `watch` 页面。

### 1.6 版本与兼容性

- `versionName` `1.06` → `1.061`，`versionCode` `30` → `31`；`V106ReleaseTest` 更新并重命名为 `V1061ReleaseTest`（6 项，版本断言更新为 `1.061 / 31`）。
- 新增 `ExtractionQualityV1061Test`（7 项 JVM 单测）：真实语料元数据完整率与去噪、图片 `srcset`/懒加载选择、TXT 结构化元数据、错误页识别与候选回退、`ContentSaver` 错误页拦截、YouTube 微格式兜底 + TXT 字段、微格式直播拒绝。
- 未改 `applicationId`、签名配置、`AndroidManifest` 权限、包名、资产命名与 APK 文件名规则；未新增第三方依赖或字体。

## 2. 优化前后实际数据对比

### 2.1 对比方法（可复现）

- **基线**：1.06 发布提交 `b9354f7`（本地 `release/1.02` 分支）；**对照**：本次 1.061 工作树。
- **语料**：2027-01-02 通过桌面 UA 真实抓取的 6 篇公开文章 HTML 快照（保存在 `android/app/src/test/resources/quality1061/`，不动网络实时内容），测试时由 `MockHttpServer` 在本地回放；旧版 1.06 与新版 1.061 使用同一批快照、同一解析入口 `GenericWebAdapter.extract`、同一固定时间戳 `1735700000000L` 生成 TXT。
- **统计口径**：
  - 元数据 6 项：标题、作者、发布时间、摘要、站点、封面（图片数 > 0 视为有封面），非空即计 1 分；
  - TXT 结构化字段 8 项：标题、作者、平台、站点、链接、发布时间、字数、生成时间，存在且非「未提供」计 1 分；
  - 噪声行：正文行中与文章 `h1` 标题重复、正文开头控件残留（`•` / `登录` / `• +1`）、正文内重复的「作者：/日期：」行、模板页脚（备案号 / 版权声明 / 往年回顾 / 相关阅读 / 报料热线 / 下载客户端 / 推广语）以及「往年回顾」后的旧刊链接行（`…（#378）`）；数字小标题 `1、` 等正文结构不算噪声；
  - 关键内容：每篇人工选取 4 个来自正文的事实性短语/术语（共 24 个），统计正文保留数量；
  - 机器可读明细：`docs/QUALITY_1.061.json`。

| 语料文件 | 原始链接（2027-01-02 抓取） | SHA-256（前 16 位） |
| --- | --- | --- |
| `ruan_425.html` | https://www.ruanyifeng.com/blog/2026/12/weekly-issue-425.html | `b00d02e034815916` |
| `ruan_424.html` | https://www.ruanyifeng.com/blog/2026/12/weekly-issue-424.html | `40355f5667fb23f2` |
| `paper_34829481.html` | https://www.thepaper.cn/newsDetail_forward_34829481 | `afc625c5968a604e` |
| `paper_34833906.html` | https://www.thepaper.cn/newsDetail_forward_34833906 | `0238d6d35fd04cac` |
| `gh_ai_code.html` | https://github.blog/ai-and-ml/generative-ai/how-ai-code-generation-works/ | `709df451d47eea8b` |
| `gh_rag.html` | https://github.blog/ai-and-ml/llms/unlocking-the-power-of-unstructured-data-with-rag/ | `db8434f79938d6db` |

> 注：表中 SHA-256 前 16 位由实际快照文件计算得到；完整值可用 `sha256sum android/app/src/test/resources/quality1061/*.html` 复核。

### 2.2 总体对比

| 指标 | 1.06 基线 | 1.061 | 变化 |
| --- | --- | --- | --- |
| 真实语料元数据完整率 | 30 / 36（83.3%） | 36 / 36（100.0%） | **+16.7 个百分点**，补齐 6 个缺失字段 |
| 作者字段填充 | 4 / 6 篇 | 6 / 6 篇 | +2 篇（阮一峰两篇由 `.vcard.author` 补齐） |
| 发布时间字段填充 | 4 / 6 篇 | 6 / 6 篇 | +2 篇 |
| 摘要字段填充 | 4 / 6 篇 | 6 / 6 篇 | +2 篇（正文首段回退生成） |
| TXT 结构化字段完整率 | 40 / 48（83.3%） | 48 / 48（100.0%） | **+16.7 个百分点**，6 篇均输出发布时间 |
| 正文模板噪声行 | 69 行 | 0 行 | **-69 行（-100%）** |
| 关键内容短语保留 | 24 / 24（100%） | 24 / 24（100%） | 0 丢失，正文未被过度裁剪 |
| 正文总字符数 | 48,997 | 47,864 | -1,133（-2.3%，全部为噪声/重复标题/页脚） |
| 图片候选总数 | 129 | 139 | +10（懒加载原图与 `srcset` 最大图恢复） |
| 错误页落盘拦截（新增夹具） | 无校验（旧签名为 0 层校验） | HTML / JSON / XML / 纯文本 4 类全部识别，错误候选自动回退下一有效候选 | 4 / 4 拦截；`ContentSaver` 保存错误页视频时 `ok=0`、不生成 `video.mp4` |

### 2.3 分页面数据

| 页面 | 元数据（旧 → 新） | TXT 字段（旧 → 新） | 噪声行（旧 → 新） | 正文字符（旧 → 新） | 关键短语 | 图片候选（旧 → 新） |
| --- | --- | --- | --- | --- | --- | --- |
| 阮一峰周刊 425（`ruan_425`） | 3/6 → 6/6 | 6/8 → 8/8 | 12 → 0 | 5,579 → 5,383 | 4/4 → 4/4 | 36 → 36 |
| 阮一峰周刊 424（`ruan_424`） | 3/6 → 6/6 | 6/8 → 8/8 | 12 → 0 | 4,586 → 4,377 | 4/4 → 4/4 | 38 → 38 |
| 澎湃新闻 34833906（`paper_34833906`） | 6/6 → 6/6 | 7/8 → 8/8 | 21 → 0 | 2,733 → 2,421 | 4/4 → 4/4 | 30 → 40 |
| 澎湃新闻 34829481（`paper_34829481`） | 6/6 → 6/6 | 7/8 → 8/8 | 21 → 0 | 6,182 → 5,863 | 4/4 → 4/4 | 6 → 6 |
| GitHub Blog：AI code generation（`gh_ai_code`） | 6/6 → 6/6 | 7/8 → 8/8 | 2 → 0 | 16,420 → 16,374 | 4/4 → 4/4 | 10 → 10 |
| GitHub Blog：RAG（`gh_rag`） | 6/6 → 6/6 | 7/8 → 8/8 | 1 → 0 | 13,497 → 13,446 | 4/4 → 4/4 | 9 → 9 |
| **合计** | **30/36 → 36/36** | **40/48 → 48/48** | **69 → 0** | **48,997 → 47,864** | **24/24 → 24/24** | **129 → 139** |

### 2.4 典型页面前后差异

- **阮一峰周刊 425**：
  - 1.06：标题带站点后缀「… - 阮一峰的网络日志」；`author=""`、`published_at=""`、`description=""`；正文首行重复与文章标题相同的标题，第 2/3 块是「作者： 阮一峰」「日期： 2026年12月25日」，尾部保留「往年回顾」旧刊链接、「（完）」「文档信息」「• 版权声明…」「• 发表日期…」；
  - 1.061：标题「科技爱好者周刊（第 425 期）：数学末日」；作者「阮一峰」、发布时间 `2026-12-25T08:21:46+08:00`（TXT 展示 `2026-12-25`）；摘要由首段生成；正文直接从「这里记录每周值得分享的科技内容，周五发布。」开始，到「-- 《错过的乐趣》」结束，12 行噪声清零，关键内容与「1、」到「5、」章节结构完整保留。
- **澎湃新闻 34833906**：
  - 1.06：正文开头「• / 登录 / • +1 / 标题…」，尾部含「扫码下载澎湃新闻客户端 / Android版 / iPhone版 / iPad版 / • 澎湃新闻微博 / … / 沪ICP备… / © 2014-2027…」共 21 行噪声；图片候选 30 个；
  - 1.061：正文从「2026年的年末，在上海博物馆东馆的书画馆前…」开始，到「（本文部分内容据南京城墙博物馆）」结束；21 行噪声清零；懒加载/`srcset` 图片候选恢复为 40 个（+10）。
- **GitHub Blog（RAG / AI code generation）**：
  - 1.06：正文首行重复文章标题，末尾保留「Register now >」；1.061：去掉重复标题与推广尾行，分别减少 51 / 46 字符，正文阅读列表「A RAG reading list 📚」等项目列表完整保留；`TXT` 新增 `发布时间：2024-06-13` / `2024-02-22`。

### 2.5 自动化验证补充

- `ResumableDownloader.looksLikeErrorPayload` 对 HTML 403 页、JSON 错误对象、XML `<Error>`、纯文本 `Access Denied` 四类 payload 全部返回 `true`，对 4,096 字节随机二进制媒体返回 `false`。
- `MockHttpServer` 两候选测试：第一候选返回 2 KB HTML 错误页、第二候选返回有效 4,096 字节媒体；`expectMedia=true` 时第一候选被拒绝后自动切换第二候选成功，落盘字节与有效媒体一致；仅错误页候选时返回 `ok=false`、错误信息含「不是有效媒体文件」、目标文件不存在。
- `ContentSaver` 对 HTML 错误视频页返回 `ok=0`、`videoFiles` 为空、不生成 `video.mp4`，日志显示「不是有效媒体文件」；旧签名 `download(...)`（不传 `expectMedia`）保持旧行为，既有核心调用与测试不受影响。
- YouTube 微格式兜底测试：移除 `videoDetails`、只保留 `microformat.playerMicroformatRenderer` + 带音轨 720p MP4 时，仍解析出标题「微格式兜底视频」、作者、频道 ID、时长 3,723 秒、观看次数 1,234,567、发布日期、`metadata_source=microformat`，并生成包含 `作者ID` / `发布时间` / `时长：1:02:03` / `清晰度：720p` / `播放量：1,234,567` 的 TXT；同步验证微格式 `liveBroadcastDetails.isLiveNow=true` 仍被拒绝。

### 2.6 结论与限制

- 6 篇真实公开语料上，元数据完整率与 TXT 字段完整率均由 83.3% 提升至 100%，正文模板噪声 69 行降至 0，24 个关键内容短语全部保留，正文长度仅减少 2.3%（且减少部分均可归因于重复标题/署名/页脚噪声），图片候选增加 10 个。
- 语料为 2027-01-02 的静态 HTML 快照，动态渲染站点、登录墙页面、PDF/JS 壳页仍可能无法提取；平台改版后选择器/评分表现可能变化，需要按实测迭代。
- 本环境访问 `www.youtube.com` 仍返回 HTTP 503，YouTube 侧仅以 `MockHttpServer` 单测验证微格式兜底与 TXT 输出，未完成真实 YouTube 网络与真机测试；当前环境无 Android 模拟器/真机，未执行设备端仪器测试。

## 3. 测试与构建结果

### 3.1 本地 VM 构建（2027-01-02）

- JVM 单测：**201 / 201** 通过（0 failure / 0 error / 0 skipped）
  - 新增 `ExtractionQualityV1061Test` 7 项；`V1061ReleaseTest` 6 项（版本断言更新为 `1.061 / 31`）；既有 188 项全部保持通过（含 `MediaCoreV7Test` 8 项、`MediaCoreV6Test` 15 项、`YouTubeAdapterV106Test` 10 项、`XGifFallbackV1052Test` 5 项等）。
- Lint：**0 error / 75 warning**（与 1.06 持平；未引入新 warning）。
- 命令：`cd android && gradle clean :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon -q` → 通过。
- 本地 debug APK：`android/app/build/outputs/apk/debug/app-debug.apk`
  - 大小：**27,910,255 字节（约 27.91 MB / 26.62 MiB）**，较 1.06 本地 APK 27,902,063 字节增加 8,192 字节（纯 Java 代码与测试资源变化，不涉及字体/依赖）
  - SHA-256：`62f0ca0504c023bb9e24bd7c2bd372666b5ee02d44bb7f5fa96e0788a7faa544`
  - `aapt2 dump badging`：`package name='com.douyin.extractor' versionCode='31' versionName='1.061'`、`application-label:'Omni'`、`sdkVersion:'24'`、`targetSdkVersion:'34'`

### 3.2 GitHub Actions 发布验证（2027-01-02）

- 触发提交：`2f54a7cf28a885537cd84d336ac2da7aaa3b3343`（`ci(1.061): trigger Android build and release`；其前为 bootstrap workflow 推送的 1.061 功能提交 `32ce10f4afdecd475e119edcfa3b5aaf7dbcbd8e`，bootstrap run `53173540062` 耗时约 3 分 24 秒成功并自动删除 `bootstrap-omni-1.061` 分支）
- 工作流：`Android APK`，run id `53174095911`（run #61），耗时 `2m 15s`，结论成功
- Release：`v1.061`（标题「Omni 提取器 1.061」）与 `android-debug` 预发布（标题「Omni 调试版 APK」，版本 `1.061（versionCode 31）`）均已刷新
- 下载地址：`https://github.com/adigailmichael19-art/douyin-image-extractor/releases/download/v1.061/douyin-image-extractor-1.061.apk`
- CI APK：**27,910,255 字节（约 27.91 MB / 26.62 MiB）**
  - SHA-256：`0953ef0983f50c4c147adce3409cd794b4a8b09daf45a3bcef96d67322fcbae6`
  - 签名证书 SHA-256：`3c2df2b1744eff27c07409541adf23e4a0d34fcf7120fb0df4135003ae4a0bd7`（Android Debug，每次 CI 证书不同，升级前需先卸载旧版）
- 应用标签校验：`aapt2 dump badging` 确认 `application-label:'Omni'`、`versionCode='31'`、`versionName='1.061'`、`package name='com.douyin.extractor'`
- 本地验收 APK 与 CI APK 字节数一致（27,910,255 字节），因签名/构建时间戳不同 SHA-256 不同（本地 `62f0ca05…`，CI `0953ef09…`），应用代码内容一致

## 4. 已知限制与后续建议

- **静态快照与真网差异**：基准语料来自 2027-01-02 抓取的公开页面快照；真实网络中的反爬页、地区限制、动态渲染与 A/B 模板仍需真机抽样验证。建议后续在可联网真机上定期跑 20–50 条多站点样本，持续跟踪正文覆盖率与噪声率。
- **通用解析仍不做绕过**：遇到登录墙、付费墙、验证码、401/403/429/DRM 时继续明确报错；不伪造正文或媒体可用性。
- **YouTube 真网未验证**：本环境出口 503，微格式兜底仅由 MockHttpServer 单测覆盖；在可访问 YouTube 的网络中建议验证真实 watch 页面是否包含 `microformat.playerMicroformatRenderer` 及 `videoDetails` 缺失场景。
- **无真机/模拟器**：当前验证为 JVM 单测、Lint、`assembleDebug` 与 `aapt2` 静态校验，未执行设备端安装/权限/断网仪器测试。
- **CI 证书**：GitHub Actions 每次使用新的 Android debug 密钥签名，APK 证书每次不同；从旧版覆盖安装前请先卸载旧版（`applicationId` 与本地签名配置未改）。
- **合规提醒**：仅处理用户有权访问和保存的公开内容，保留作者、来源与原始链接；请遵守目标平台规则与版权要求；继续不提交签名文件、API Key 或其它密钥。

## 5. 后续建议

1. 将真实语料质量基准扩展到更多模板（新闻、博客、论坛、政府/教育站点），并记录每类站点的正文覆盖率、噪声率与解析失败率。
2. 在 Android 真机上验证 1.061 的提取质量、TXT 打开效果、视频错误页拦截与弱网重试；若设备可访问 YouTube，补充真实 YouTube 视频回归。
3. 评估把正文容器评分与模板噪声清理复用到 `DocumentFormatter.htmlToFormattedText`（文档工具箱 HTML 导入）以统一两条 HTML 清洗链路。
