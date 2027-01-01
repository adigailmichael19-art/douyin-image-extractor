# 阶段 1：开源项目调研与借鉴记录

检索时间：2027-01-01。以下版本号为当日通过 GitHub 仓库/标签查询到的最近标签或现行分支；星标与许可证来自 GitHub 仓库元数据。**本项目只借鉴许可兼容项目的设计思路与公开接口约定，没有复制 GPL 项目代码，也没有引入新的 Android 第三方二进制依赖。**

| 项目 | 链接 | 版本 / 状态 | 许可证 | 调研内容与本项目实际借鉴 |
| --- | --- | --- | --- | --- |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `2026.12.12`（master） | Unlicense（公有领域） | 调研其媒体信息模型（id / 标题 / 作者 / 来源链接 / 多格式候选）、下载队列、分片/Range 续传、重试与进度回调设计。本项目在 Python `media_core` 中独立实现统一 `MediaItem`、队列状态机与 Range 续传（`Accept-Ranges` / `Content-Range` 判断），Android 端用 `HttpURLConnection` 自行实现同样的 Range 逻辑；未复制源码。 |
| Evil0ctal/Douyin_TikTok_Download_API | https://github.com/Evil0ctal/Douyin_TikTok_Download_API | `v5.2.1` | Apache-2.0 | 调研其 REST API 分层、统一解析响应、异步任务与状态查询、网页控制台的交互。借鉴「解析与下载解耦 + 任务查询接口 + 统一 JSON 数据模型」的接口划分，以及下载失败重试的显式错误信息；本项目用 Python 标准库自行实现 `server/` 与 `web/`。 |
| BBDown | https://github.com/nilaoda/BBDown | 现行仓库（MIT，归档） | MIT | 调研 B 站公开视频信息（BV/av 号、cid、分 P、清晰度）与公开 playurl 返回结构的处理方式。借鉴「先取 view 元数据，再按 cid 取可用公开码流、无可用码流时保留元数据并明确说明限制」的流程；本项目用 Java / Python 从零实现适配器，不包含其代码或二进制。 |
| JoeanAmier/TikTokDownloader | https://github.com/JoeanAmier/TikTokDownloader | `5.8` | GPL-3.0 | **仅作功能边界与字段清单调研，不采用其任何代码**（GPL 与本项目 MIT 不兼容）。了解抖音作品字段（aweme_id、desc、author、images、video、music.play_url、music.title/author）与账号批量作品的分页游标思路。 |
| yutto | https://github.com/yutto-dev/yutto | `v2.3.1` | GPL-3.0 | **仅作竞品体验调研，不采用代码**。观察其队列进度、清晰度与音视频分离下载的呈现方式，用于设计本项目的队列状态文案。 |
| aria2 | https://github.com/aria2/aria2 | `release-1.9.5` | GPL-2.0 | **仅作下载器架构调研，不采用代码**。借鉴「同任务并发上限、断点续传的 `.part` 文件与已完成长度校验、重复任务判定」的通用思路；本项目 Android / Python 均用标准库自行实现。 |
| DSHgo | https://github.com/just-a-FA-for-name/DSHgo | `v1.3` | MIT | 继续沿用 4.0 起的动效节奏参考：三次贝塞尔缓出、自右向左淡入、卡片错峰出现；本轮 6.0 新增的队列卡片、平台标签与网页端过渡继续采用克制的 180–320ms 缓动。未复制代码。 |
| fastapi | https://github.com/fastapi/fastapi | 现行 `master`（MIT） | MIT | 仅作为 Python Web API 的结构参考（路由分组、自动文档、JSON 错误格式）。受离线环境依赖限制，本项目后端使用 Python 标准库 `http.server` + 线程实现等价 REST 接口，不引入额外运行依赖。 |
| Pico CSS | https://github.com/picocss/pico | `v2.1.1` | MIT | 调研响应式、语义化 HTML、自动深色模式的设计原则；本项目网页版自行编写 CSS 变量与响应式布局，兼容桌面与手机，不引入外部 CDN，保证离线可用。 |

## 明确不采用的部分

- `TikTokDownloader`、`yutto`、`aria2` 为 GPL 许可：仅记录设计思路，不复制代码、不引入其代码或构建产物。
- `SocialSisterYi/bilibili-API-collect`（仓库元数据未声明明确许可证且已归档）：不作为代码来源；本项目 B 站适配器只使用公开网页/公开 API 的基础请求方式，任何接口变动都以实际返回与错误提示为准。
- 所有平台适配器都**不实现登录绕过、验证码识别、付费内容解析、DRM 解密或平台风控绕过**；遇到风控/验证/权限错误时保留原始提示并停止该路径，保留作者、原始链接与来源平台，提示用户遵守平台规则与版权要求。


## 7.0 补充调研：任意分享链接与开源文档处理

检索时间：2027-01-01。7.0 的目标是「任意公开分享链接可解析 + 提取文字自动排版 TXT + 融入 GitHub 开源文档处理代码 + APK 达到约 1MB」。以下为本轮补充检索的项目、版本、许可证及实际采用情况：

| 项目 | 链接 | 版本 | 许可证 | 与本项目的兼容性、借鉴或集成 |
| --- | --- | --- | --- | --- |
| yt-dlp | https://github.com/yt-dlp/yt-dlp | `2026.12.12` | Unlicense（公有领域） | 调研其 `generic` extractor 对 OpenGraph、Twitter Card、JSON-LD、内嵌播放器与直链媒体的优先级策略。本项目 Python `GenericAdapter` 与 Android `GenericWebAdapter` 独立实现同样的「直链优先 → 元数据 → JSON-LD → 正文」分层，不复制源码。 |
| soimort/you-get | https://github.com/soimort/you-get | `v0.4.1743` | MIT | 调研多站点适配器组织、直链媒体按扩展名/Content-Type 识别、页面标题/站点名提取。本项目用统一平台适配层和 `ContentItem` 模型独立实现。 |
| iawia002/lux | https://github.com/iawia002/lux | `v0.24.1` | MIT | 调研多平台 extractor 命名、候选媒体流列表与清晰度选择呈现；本项目只收集公开可用候选并在 UI 中如实提示，不绕过任何访问限制。 |
| streamlink/streamlink | https://github.com/streamlink/streamlink | `8.7.0` | BSD-2-Clause | 调研 HLS/DASH 流识别与限制边界。本项目只识别 `.m3u8`/`.mpd` 并保留在 `extra.hls_urls`，不下载分片流，避免误导与版权风险。 |
| mediago-dev/mediago | https://github.com/mediago-dev/mediago | `v3.6.0-beta.2` | MIT | 竞品体验调研（m3u8 嗅探、下载列表与任务状态），未复制代码。 |
| TeamNewPipe/NewPipe | https://github.com/TeamNewPipe/NewPipe | `v0.29.4` | GPL-3.0 | **仅作 Android 客户端架构与信息层级调研，不采用任何代码**（GPL 与本项目 MIT 不兼容）。 |
| mikf/gallery-dl | https://github.com/mikf/gallery-dl | `v1.32.23` | GPL-2.0 | **仅作多图站点提取流程调研，不采用任何代码**。 |
| XiaoYouChR/Ghost-Downloader-3 | https://github.com/XiaoYouChR/Ghost-Downloader-3 | `v4.7.3` | GPL-3.0 | **仅作下载队列交互与状态呈现调研，不采用任何代码**。 |
| dankito/Readability4J | https://github.com/dankito/Readability4J | `v1.0.8` | Apache-2.0 | 调研 Mozilla Readability 的「去噪声标签 + 文本块评分」正文抽取思路。因其依赖 Kotlin stdlib 体积较大，本轮未引入二进制，Android/Python 各自实现轻量评分算法。 |
| TomRoush/PdfBox-Android | https://github.com/TomRoush/PdfBox-Android | `v2.0.27.0` | Apache-2.0 | 调研 Android 端 PDF 文字抽取能力；因 AAR 约 3.2MB 会使 APK 明显超过 1MB 目标，本轮未集成，保留现有自研 PDF 工具。 |
| jhy/jsoup | https://github.com/jhy/jsoup | `1.18.3` | MIT | **实际集成（Maven `org.jsoup:jsoup:1.18.3`）**：Android `GenericWebAdapter` 的 HTML 抓取/解析（OpenGraph、Twitter Card、`video/audio/img` 标签、正文抽取）与 `DocumentFormatter` 的 HTML 转纯文本、去除脚本/导航噪声。 |
| commonmark-java | https://github.com/commonmark/commonmark-java | `0.22.0` | BSD-2-Clause | **实际集成（Maven `org.commonmark:commonmark:0.22.0` 及 gfm-tables、autolink、gfm-strikethrough、task-list-items、yaml-front-matter、ins、image-attributes、heading-anchor 扩展）**：Android `DocumentFormatter.markdownToFormattedText()` 将 Markdown 渲染为 HTML 再由 jsoup 输出排版纯文本。 |
| Apache Commons Text / Lang | https://github.com/apache/commons-text / https://github.com/apache/commons-lang | Text `1.11.0` / Lang `3.13.0` | Apache-2.0 | **实际集成（Maven `org.apache.commons:commons-text:1.11.0`，传递依赖 `commons-lang3:3.13.0`）**：HTML 实体反转义（`StringEscapeUtils.unescapeHtml4`）、空白归一化与字段截断（`StringUtils`），支撑 TXT 排版。 |
| mozilla/readability | https://github.com/mozilla/readability | 现行 | Apache-2.0 | 仅阅读其公开算法说明（去噪声标签、段落文本密度评分），用于 Android/Python 正文块抽取的设计参考，未复制代码。 |

### 7.0 许可结论

- **实际引入的二进制依赖全部为宽松许可**：jsoup（MIT）、commonmark-java 及扩展（BSD-2-Clause）、Apache Commons Text/Lang（Apache-2.0）；许可证文本与署名已记录在 `THIRD_PARTY_NOTICES.md`，未引入 GPL/AGPL 代码或二进制。
- **仅调研、未使用代码**：NewPipe、gallery-dl、Ghost-Downloader-3、yutto、TikTokDownloader、aria2（GPL/AGPL 系）。
- **安全与合规边界**：通用适配器只抓取公开可访问页面；Python 后端默认启用 SSRF 防护，拒绝 loopback、内网、链路本地与保留地址（测试环境通过配置将 `allow_private=True` 仅用于本地 Mock）。遇到 401/402/403/407/429/451、验证码、登录墙、付费墙时直接返回清晰错误，不绕过访问控制、DRM 或平台风控。
