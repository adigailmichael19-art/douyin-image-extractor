# 阶段 1：开源项目调研与借鉴记录

检索时间：2027-01-01。以下版本号为当日通过 GitHub 仓库/标签查询到的最近标签或现行分支；星标与许可证来自 GitHub 仓库元数据。**本项目只借鉴许可兼容项目的设计思路与公开接口约定，没有复制 GPL 项目代码，也没有引入新的 Android 第三方二进制依赖。**

| 项目 | 链接 | 版本 / 状态 | 许可证 | 调研内容与本项目实际借鉴 |
| --- | --- | --- | --- | --- |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `2026.12.12`（master） | Unlicense（公有领域） | 调研其媒体信息模型（id / 标题 / 作者 / 来源链接 / 多格式候选）、下载队列、分片/Range 续传、重试与进度回调设计。Android 端用 `HttpURLConnection` 自行实现统一内容模型、队列状态机与 Range 续传（`Accept-Ranges` / `Content-Range` 判断）；未复制源码。 |
| BBDown | https://github.com/nilaoda/BBDown | 现行仓库（MIT，归档） | MIT | 调研 B 站公开视频信息（BV/av 号、cid、分 P、清晰度）与公开 playurl 返回结构的处理方式。借鉴「先取 view 元数据，再按 cid 取可用公开码流、无可用码流时保留元数据并明确说明限制」的流程；本项目用 Java 从零实现适配器，不包含其代码或二进制。 |
| JoeanAmier/TikTokDownloader | https://github.com/JoeanAmier/TikTokDownloader | `5.8` | GPL-3.0 | **仅作功能边界与字段清单调研，不采用其任何代码**（GPL 与本项目 MIT 不兼容）。了解抖音作品字段（aweme_id、desc、author、images、video、music.play_url、music.title/author）与账号批量作品的分页游标思路。 |
| yutto | https://github.com/yutto-dev/yutto | `v2.3.1` | GPL-3.0 | **仅作竞品体验调研，不采用代码**。观察其队列进度、清晰度与音视频分离下载的呈现方式，用于设计本项目的队列状态文案。 |
| aria2 | https://github.com/aria2/aria2 | `release-1.9.5` | GPL-2.0 | **仅作下载器架构调研，不采用代码**。借鉴「同任务并发上限、断点续传的 `.part` 文件与已完成长度校验、重复任务判定」的通用思路；本项目 Android 端用标准库自行实现。 |
| DSHgo | https://github.com/just-a-FA-for-name/DSHgo | `v1.3` | MIT | 继续沿用 4.0 起的动效节奏参考：三次贝塞尔缓出、自右向左淡入、卡片错峰出现；本轮 6.0 新增的队列卡片与平台标签继续采用克制的 180–320ms 缓动。未复制代码。 |

## 明确不采用的部分

- `TikTokDownloader`、`yutto`、`aria2` 为 GPL 许可：仅记录设计思路，不复制代码、不引入其代码或构建产物。
- `SocialSisterYi/bilibili-API-collect`（仓库元数据未声明明确许可证且已归档）：不作为代码来源；本项目 B 站适配器只使用公开网页/公开 API 的基础请求方式，任何接口变动都以实际返回与错误提示为准。
- 所有平台适配器都**不实现登录绕过、验证码识别、付费内容解析、DRM 解密或平台风控绕过**；遇到风控/验证/权限错误时保留原始提示并停止该路径，保留作者、原始链接与来源平台，提示用户遵守平台规则与版权要求。


## 7.0 补充调研：任意分享链接与开源文档处理

检索时间：2027-01-01。7.0 的目标是「任意公开分享链接可解析 + 提取文字自动排版 TXT + 融入 GitHub 开源文档处理代码 + APK 达到约 1MB」。以下为本轮补充检索的项目、版本、许可证及实际采用情况：

| 项目 | 链接 | 版本 | 许可证 | 与本项目的兼容性、借鉴或集成 |
| --- | --- | --- | --- | --- |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `2026.12.12` | Unlicense（公有领域） | 调研其 `generic` extractor 对 OpenGraph、Twitter Card、JSON-LD、内嵌播放器与直链媒体的优先级策略。Android `GenericWebAdapter` 独立实现同样的「直链优先 → 元数据 → JSON-LD → 正文」分层，不复制源码。 |
| soimort/you-get | https://github.com/soimort/you-get | `v0.4.1743` | MIT | 调研多站点适配器组织、直链媒体按扩展名/Content-Type 识别、页面标题/站点名提取。本项目用统一平台适配层和 `ContentItem` 模型独立实现。 |
| iawia002/lux | https://github.com/iawia002/lux | `v0.24.1` | MIT | 调研多平台 extractor 命名、候选媒体流列表与清晰度选择呈现；本项目只收集公开可用候选并在 UI 中如实提示，不绕过任何访问限制。 |
| streamlink/streamlink | https://github.com/streamlink/streamlink | `8.7.0` | BSD-2-Clause | 调研 HLS/DASH 流识别与限制边界。本项目只识别 `.m3u8`/`.mpd` 并保留在 `extra.hls_urls`，不下载分片流，避免误导与版权风险。 |
| mediago-dev/mediago | https://github.com/mediago-dev/mediago | `v3.6.0-beta.2` | MIT | 竞品体验调研（m3u8 嗅探、下载列表与任务状态），未复制代码。 |
| TeamNewPipe/NewPipe | https://github.com/TeamNewPipe/NewPipe | `v0.29.4` | GPL-3.0 | **仅作 Android 客户端架构与信息层级调研，不采用任何代码**（GPL 与本项目 MIT 不兼容）。 |
| mikf/gallery-dl | https://github.com/mikf/gallery-dl | `v1.32.23` | GPL-2.0 | **仅作多图站点提取流程调研，不采用任何代码**。 |
| XiaoYouChR/Ghost-Downloader-3 | https://github.com/XiaoYouChR/Ghost-Downloader-3 | `v4.7.3` | GPL-3.0 | **仅作下载队列交互与状态呈现调研，不采用任何代码**。 |
| dankito/Readability4J | https://github.com/dankito/Readability4J | `v1.0.8` | Apache-2.0 | 调研 Mozilla Readability 的「去噪声标签 + 文本块评分」正文抽取思路。因其依赖 Kotlin stdlib 体积较大，本轮未引入二进制，Android 自行实现轻量评分算法。 |
| TomRoush/PdfBox-Android | https://github.com/TomRoush/PdfBox-Android | `v2.0.27.0` | Apache-2.0 | 调研 Android 端 PDF 文字抽取能力；因 AAR 约 3.2MB 会使 APK 明显超过 1MB 目标，本轮未集成，保留现有自研 PDF 工具。 |
| jhy/jsoup | https://github.com/jhy/jsoup | `1.18.3` | MIT | **实际集成（Maven `org.jsoup:jsoup:1.18.3`）**：Android `GenericWebAdapter` 的 HTML 抓取/解析（OpenGraph、Twitter Card、`video/audio/img` 标签、正文抽取）与 `DocumentFormatter` 的 HTML 转纯文本、去除脚本/导航噪声。 |
| commonmark-java | https://github.com/commonmark/commonmark-java | `0.22.0` | BSD-2-Clause | **实际集成（Maven `org.commonmark:commonmark:0.22.0` 及 gfm-tables、autolink、gfm-strikethrough、task-list-items、yaml-front-matter、ins、image-attributes、heading-anchor 扩展）**：Android `DocumentFormatter.markdownToFormattedText()` 将 Markdown 渲染为 HTML 再由 jsoup 输出排版纯文本。 |
| Apache Commons Text / Lang | https://github.com/apache/commons-text / https://github.com/apache/commons-lang | Text `1.11.0` / Lang `3.13.0` | Apache-2.0 | **实际集成（Maven `org.apache.commons:commons-text:1.11.0`，传递依赖 `commons-lang3:3.13.0`）**：HTML 实体反转义（`StringEscapeUtils.unescapeHtml4`）、空白归一化与字段截断（`StringUtils`），支撑 TXT 排版。 |
| mozilla/readability | https://github.com/mozilla/readability | 现行 | Apache-2.0 | 仅阅读其公开算法说明（去噪声标签、段落文本密度评分），用于 Android 正文块抽取的设计参考，未复制代码。 |

### 7.0 许可结论

- **实际引入的二进制依赖全部为宽松许可**：jsoup（MIT）、commonmark-java 及扩展（BSD-2-Clause）、Apache Commons Text/Lang（Apache-2.0）；许可证文本与署名已记录在 `THIRD_PARTY_NOTICES.md`，未引入 GPL/AGPL 代码或二进制。
- **仅调研、未使用代码**：NewPipe、gallery-dl、Ghost-Downloader-3、yutto、TikTokDownloader、aria2（GPL/AGPL 系）。
- **安全与合规边界**：通用适配器只抓取公开可访问页面；遇到 401/402/403/407/429/451、验证码、登录墙、付费墙时直接返回清晰错误，不绕过访问控制、DRM 或平台风控。


## 1.02 补充调研：XGIF 动图、轮盘交互与 WPS 级离线文档能力

检索时间：2027-01-01。1.02 的目标是：APK 体积提升至约 10MB、轮盘式平台布局、分应用解析国内外平台、X/Twitter 动图（XGIF）提取、独立文档处理工具箱、评论区分析与运行速度优化。以下为本轮 GitHub 调研记录；**只借鉴许可证兼容项目的设计思路，所有代码均为本项目独立实现**。

| 项目 / 资源 | 链接 | 版本 | 许可证 | 借鉴与采用情况 |
| --- | --- | --- | --- | --- |
| TomRoush/PdfBox-Android | https://github.com/TomRoush/PdfBox-Android | `2.0.27.0`（Maven `com.tom-roush:pdfbox-android`） | Apache-2.0 | **实际集成（Maven 二进制依赖）**：Android 端 PDF 文本提取（`PdfBoxText`），文档工具箱打开 PDF 转文字/编辑。为避免 APK 过度膨胀，排除了仅用于加密/PKI 的 BouncyCastle 传递依赖；普通公开未加密 PDF 的文本提取不依赖它。 |
| notofonts/noto-cjk | https://github.com/notofonts/noto-cjk | `main`（2027-01-01 获取） | SIL Open Font License 1.1（OFL.txt 随字体打包） | **实际集成资源**：`NotoSansSC-Regular.otf` 作为离线中文排版字体，用于文档工具箱与评论分析页；异步加载避免主线程阻塞。 |
| SSalem00/XFetch | https://github.com/SSalem00/XFetch | 调研时 `main`（未获取到明确 release） | 调研时未能确认仓库许可证（未复制任何代码） | 仅了解 X/Twitter 媒体的公开抓取思路（公开 syndication/tweet-result 数据）。本项目 `XGifAdapter` 独立实现：只请求公开 `cdn.syndication.twimg.com/tweet-result`，解析 `animated_gif`、图片与 MP4 变体，不访问登录态接口、不绕过受保护账号。 |
| Jaie55/XtoGIF | https://github.com/Jaie55/XtoGIF | 调研时 `main` | 调研时未能确认仓库许可证（未复制任何代码） | 参考「X GIF 实际是 MP4，需要先下载再本地转 GIF」的思路；`GifEncoder` 为纯 Java 自研 GIF89a 编码（216 色 Web 安全调色板 + LZW），`VideoToGif` 用 Android `MediaMetadataRetriever` 抽帧，不依赖 ffmpeg。 |
| Matin-B/TwiGram | https://github.com/Matin-B/TwiGram | 调研时 `main` | 调研时未能确认仓库许可证（未复制任何代码） | 仅调研 Twitter 媒体展示与下载交互，未复用代码。 |
| xgif.org | https://xgif.org/zh | 在线参考站点 | 仅产品形态参考，未复制资源 | 参考「X 动图在线转 GIF」的产品交互描述，用于验收场景设计。 |
| gawwr4v/RadialMenu | https://github.com/gawwr4v/RadialMenu | 调研时 `main`（2026-03-28 推送） | Apache-2.0 | 参考圆形/径向菜单「中心枢纽 + 扇区选择 + 手势旋转」的交互；本项目自研轻量 `PlatformWheelView` + 纯 Java `WheelMath`（不引入 Kotlin/Compose/AndroidX 大依赖）。 |
| kalinaji/WheelPicker | https://github.com/kalinaji/WheelPicker | 调研时 `main` | 调研时未能确认许可证（未复制代码） | 仅参考滚轮吸附与惯性手感，未复用代码。 |
| BCsl/CursorWheelLayout | https://github.com/BCsl/CursorWheelLayout | 调研时 `main` | 调研时未能确认许可证（未复制代码） | 仅参考触摸角度到扇区索引的几何换算思路，`WheelMath` 独立推导实现。 |
| caneryilmaz52/LuckyWheelView | https://github.com/caneryilmaz52/LuckyWheelView | 调研时 `main` | 调研时未能确认许可证（未复制代码） | 仅参考旋转动画的缓动与指针指示形态，未复制代码。 |
| yt-dlp / gallery-dl（前期调研延续） | 见 6.0 / 7.0 章节 | — | Unlicense / GPL-2.0（仅调研） | 继续沿用统一内容模型与公开页面解析边界；未新增代码复用。 |

### 1.02 许可与合规结论

- **新增实际二进制/资源依赖仅两项**：`com.tom-roush:pdfbox-android:2.0.27.0`（Apache-2.0）与 Noto Sans SC 字体（SIL OFL 1.1，`assets/fonts/OFL.txt` 随包分发）。二者均与本项目 MIT 许可证兼容。
- **其余项目仅作为交互/产品形态参考**：调研时未能确认许可证或明确为 GPL/其他许可证的项目一律不复制源代码、不引入二进制；轮盘、GIF 编码、XGIF 适配器、Office 文档内核与评论分析均为独立实现。
- **平台合规**：所有平台仅访问公开页面/公开接口；X 受保护账号（401/403）、限流（429）、抖音/X 评论签名接口等均明确报错并停止，不绕过登录、付费、DRM、访问控制或平台风控；产物保留作者、来源平台与原始链接，并在 UI 中提示遵守平台规则与版权要求。


## 1.04 调研与资源记录

| 项目 | 链接 | 版本 | 许可证 | 实际借鉴 / 集成情况 |
| --- | --- | --- | --- | --- |
| Simple Icons | https://github.com/simple-icons/simple-icons | `16.42.0`（2026-12-27 发布） | CC0-1.0 | **实际集成**：将 bilibili / x / xiaohongshu / sinaweibo / kuaishou / wechat / zhihu / youtube / tiktok / instagram / facebook / reddit / pinterest / vimeo 的 SVG path 转为 Android Vector Drawable，用于轮盘扇区与中央枢纽图标；仅 tint 着色，不修改图形。平台商标归各自权利人。 |
| Material Design Icons | https://github.com/google/material-design-icons | 快照（2027-01-01 获取） | Apache-2.0 | **实际集成**：抖音音乐符号、今日头条资讯符号、通用地球三个矢量路径，补齐 Simple Icons 未覆盖的入口。 |
| Noto CJK（Noto Sans SC / Noto Serif SC） | https://github.com/notofonts/noto-cjk | `main`（2027-01-01 获取） | SIL Open Font License 1.1 | **实际集成**：`NotoSansSC-Regular.otf` 用于界面与黑体预览，`NotoSerifSC-Regular.otf` 用于宋体预览；随包附 `OFL.txt` 与 `OFL-NotoSerifSC.txt`。 |
| google/fonts（Ma Shan Zheng） | https://github.com/google/fonts/tree/main/ofl/mashanzheng | 提交 `d50d12f162efc7bde4ce60f64b03949c56c9f317` | SIL Open Font License 1.1 | **实际集成**：`MaShanZheng-Regular.ttf` 用于手写预览字体；随包附 `OFL-MaShanZheng.txt`。 |
| 轮盘选中放大交互 | 本项目 1.02 调研的 RadialMenu / WheelPicker / LuckyWheelView 设计记录（见上方 1.02 章节） | — | — | 仅借鉴“选中项放大 + 中央枢纽 + 吸附回弹”的交互思路，1.04 的图标徽章、主题色扇区、弹性 `ValueAnimator` 与自适应标签均为独立实现，未复制代码。 |


## 1.05 调研与资源记录

| 项目 | 链接 | 版本 / 快照 | 许可证 | 实际借鉴 / 集成情况 |
| --- | --- | --- | --- | --- |
| Tesseract4Android | https://github.com/adaptech-cz/Tesseract4Android | `4.9.0`（JitPack） | Apache-2.0 | **实际集成**：文档工具箱图片 OCR 的 Android 封装，内部包含 Tesseract OCR 5.5.1（Apache-2.0）、Leptonica 1.85.0（BSD-2-Clause）、libjpeg v9f、libpng 1.6.48；APK 打包 arm64-v8a / armeabi-v7a 原生库，是 1.05 APK 体积增长的主要来源。 |
| tessdata_fast | https://github.com/tesseract-ocr/tessdata_fast | `main` 快照（2027-01-01 获取） | Apache-2.0 | **实际集成**：`chi_sim.traineddata`（2.47 MB）与 `eng.traineddata`（4.11 MB）离线语言模型，随包附 `LICENSE-tessdata.txt`；首次 OCR 时解压至应用私有目录。 |
| AndroidX Annotation | https://developer.android.com/jetpack/androidx/releases/annotation | `1.3.0`（Tesseract4Android 传递依赖） | Apache-2.0 | **实际集成**：启用 `android.useAndroidX=true`，仅引入注解库，不迁移现有界面体系。 |

1.05 移除了 1.04 的两套额外字体与字体切换控件；OCR 识别、语言数据解压、图片类型分流与文档工具箱接入均为本项目独立实现，未复制第三方源码。


## 1.052 X HTTP 403 修复调研

| 项目 | 链接 | 版本 / 快照 | 许可证 | 实际参考 |
| --- | --- | --- | --- | --- |
| FxEmbed / FxTwitter | https://github.com/FxEmbed/FxEmbed | `main` 源码快照（2027-01-01 获取） | MIT | 通过其公开只读 API `https://api.fxtwitter.com/status/{id}` 作为 X 主接口 403/5xx 时的备用解析源；参考 `packages/atmosphere/src/types/api-schemas.ts` 的 `APIMediaContainerSchema` / `APIVideoSchema` 字段结构（`media.all/photos/videos`、`formats`、`variants`、`type=photo/video/gif`、`duration`、`thumbnail_url`），在 `XGifAdapter.extractViaFxTwitter` 中独立实现解析；未复制代码。 |

- 实测（2027-01-01）：主接口 `cdn.syndication.twimg.com/tweet-result` 在本环境返回 HTTP 503 / 上游超时，`api.fxtwitter.com/status/2138687927471223073` 返回 200 与公开视频元数据；`api.fxtwitter.com/status/20` 返回纯文字帖子。
- FxTwitter 是第三方公开镜像，不保证长期可用；解析失败时仍按 HTTP 状态明确报错，不尝试绕过登录、风控或受保护账号。


## 1.06 YouTube 调研与资源记录

| 项目 / 资料 | 链接 | 版本 / 快照 | 许可证 | 实际借鉴 / 集成情况 |
| --- | --- | --- | --- | --- |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `main`（协议字段调研，2027-01-02） | Unlicense | 仅作为公开协议资料，了解 YouTube 公开 watch 页内嵌 `ytInitialPlayerResponse` 与 InnerTube player 响应结构（`playabilityStatus`、`videoDetails`、`streamingData.formats/adaptiveFormats`、`microformat.playerMicroformatRenderer`、`signatureCipher`、`drmInfos` 等字段含义）。本项目 `YouTubeAdapter` 独立实现（jsoup 抓取 + `org.json` 解析 + 括号配对提取），未复制任何 yt-dlp 源码，也不调用其可执行文件。 |
| NewPipe | https://github.com/TeamNewPipe/NewPipe | `main`（仅产品/限制边界参考，2027-01-02） | GPL-3.0 | 仅参考「公开内容解析、遇到登录/年龄/DRM 限制明确拒绝」的边界思路；不复制代码、不引入依赖，与 MIT 项目无许可证冲突。 |
| YouTube 公开 watch 页面 / InnerTube 协议 | https://www.youtube.com/watch | 2027-01-02 调研 | 平台服务条款约束 | 默认路径仅 GET 公开 watch 页面并解析页面内嵌 JSON；可选路径为公开 InnerTube player 端点，不登录、不写 Cookie、不提交 API Key（默认空配置），不破解签名/PO Token，不绕过平台限制。 |

- 1.06 未新增任何 Maven / 原生二进制依赖，APK 体积变化来自实际 Java 代码。
- 本构建环境到 `www.youtube.com` 出口返回 HTTP 503，无法完成真实网络验证；解析逻辑通过 MockHttpServer 覆盖公开 watch 页、可选 InnerTube 客户端、DRM/签名/登录限制等分支。


## 1.061 提取质量优化参考

检索时间：2027-01-02。本版不新增依赖，只参考许可证兼容项目的公开算法思路并全部独立实现：

| 项目 | 链接 | 版本 / 快照 | 许可证 | 实际借鉴 / 使用情况 |
| --- | --- | --- | --- | --- |
| mozilla/readability | https://github.com/mozilla/readability | 公开算法说明（2027-01-02 查阅） | Apache-2.0 | 参考「去噪声节点 + 容器文本密度/链接密度评分 + 标题清洗 + 署名/日期元数据」的正文抽取思路；`GenericWebAdapter.pickMainArticle` 为项目自研轻量评分（段落文本、段落密度、非段落文字与链接惩罚、正负向 class 权重），未复制源码。 |
| Readability4J | https://github.com/dankito/Readability4J | `v1.0.8`（调研记录见 7.0 节） | Apache-2.0 | 仅参考其将 Readability 思路用于 JVM/Android 文本抽取的可行性；因 Kotlin 依赖体积未引入，本项目继续用 jsoup 自行实现。 |
| jhy/jsoup | https://github.com/jhy/jsoup | `1.18.3`（既有依赖） | MIT | 继续使用既有 `select` / `selectFirst` / `wholeText` API 做 DOM 微格式（`.vcard.author .fn`、`time[datetime]` 等）与 `srcset` 解析，无新增依赖。 |

- 质量基准语料为 2027-01-02 抓取的 6 篇公开 HTML 快照（阮一峰周刊 425/424、澎湃新闻 34833906/34829481、GitHub Blog 两篇），仅用于离线测试与对比，原始链接保留在 `docs/VERSION_1.061_REPORT.md` 与 `docs/QUALITY_1.061.json`。
- 对比基线为 1.06 提交 `b9354f7`；本版仅优化正文抽取、元数据、TXT 结构化输出与下载 payload 校验，不改变任何平台的访问控制与合规边界。

## 1.062 OCR 与 WPS 级文档内核调研 / 资源记录

检索时间：2027-01-02。本版不新增 Maven / 原生依赖，全部算法与 OOXML 生成逻辑均为独立实现：

| 项目 / 资料 | 链接 | 版本 / 快照 | 许可证 | 实际借鉴 / 使用情况 |
| --- | --- | --- | --- | --- |
| Tesseract 官方 `tessdata_best` | https://github.com/tesseract-ocr/tessdata_best | `main` 2027-01-02 获取 | Apache-2.0 | **实际集成**：替换 1.05 引入的 `tessdata_fast`；`chi_sim.traineddata` 13,077,423 B、`eng.traineddata` 15,400,601 B；随包附 `assets/tessdata/LICENSE-tessdata.txt`；Android 端仍由 Tesseract4Android 4.9.0 加载。 |
| Otsu 自适应阈值 / 对比度拉伸 | 经典数字图像处理算法（Otsu 1979 公开方法） | — | 公有领域算法 | `OcrPreprocessor` 独立实现亮度直方图、Otsu 阈值与类间可分性、1%–99% 对比度拉伸、暗底反相与按可分性决定二值化/灰度输出；未复制第三方代码。 |
| OOXML（ECMA-376 WordprocessingML / SpreadsheetML） | https://ecma-international.org/publications-and-standards/standards/ecma-376/ | 公开标准结构参考 | 标准规范 | `OfficeDocumentToolkit` 独立用 `java.util.zip` + 字符串/XML 写出 `styles.xml`、`settings.xml`、`footer1.xml`、`workbook.xml`、`sheet1.xml`（冻结首行、自动筛选、列宽、`<f>` 公式与缓存 `<v>`）、表格 XML；未引入 Apache POI 等重依赖，也未复制代码。 |
| WPS Office 功能区（Ribbon）交互 | 产品界面形态参考 | — | — | 仅参考「首页快捷卡 + 文档编辑器 Ribbon 标签 + 实时预览 + 导出」的产品形态；`DocumentToolsActivity` 为项目独立用 Android 原生控件实现，未复制 WPS 图标/资源/代码。 |
| Tesseract CLI 4.1.1（仅基准测量） | 本机 `/usr/bin/tesseract` | 4.1.1 / leptonica 1.82.0 | Apache-2.0 | 仅用于 `docs/OCR_BENCH_1.062.json` 的离线模型对比（同一 `chi_sim+eng` 模型、同一 `OcrPreprocessor` 预处理）；应用运行时不调用 CLI。 |

- 基准夹具为 Noto Sans SC 渲染的 285 字中英混合文本（含列表与表格行）及退化版本（0.6° 旋转、低对比、0.6 高斯模糊、±6 噪声）；`OcrPreprocessor.enhance` 对其判定 `needsEnhancement=true`（mean=191.88、contrast=7.52、Otsu=172、separability=0.6766）。
- 结果：清晰图字符准确率 `96.72% → 99.18%`（CER `3.28% → 0.82%`）；退化图经增强后 `94.67% → 99.18%`（关键短语 `11/14 → 14/14`）。该实验不是 Android 真机运行结果，仅作为模型与预处理回归指标。
- 本版仍只保留一套 Noto Sans SC 字体，OCR 模型增量占 APK 体积增长的 99.7%，未用字体或空资源填充体积。

